import { beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ButtonHTMLAttributes, ReactNode } from "react";
import { EditorModal } from "../components/editor";
import { Accounts } from "../components/workspace";
import { WorkforceView } from "../components/workforce";
import { Login, MfaGate } from "../components/auth";
import { I18nContext, roleTranslations } from "../lib/i18n-data";
import {
  api,
  deleteContract,
  deleteWageRate,
  deleteWorkRestriction,
  updateContract,
  updateWageRate,
  updateWorkRestriction,
  type User,
  type Workspace,
} from "../lib/api";
vi.mock("../lib/api", async (original) => ({
  ...(await original<typeof import("../lib/api")>()),
  api: vi.fn(),
  updateContract: vi.fn(),
  deleteContract: vi.fn(),
  updateWageRate: vi.fn(),
  deleteWageRate: vi.fn(),
  updateWorkRestriction: vi.fn(),
  deleteWorkRestriction: vi.fn(),
}));
vi.mock("../components/experience", async (original) => ({
  ...(await original<typeof import("../components/experience")>()),
  Modal: ({
    open = true,
    children,
    title,
  }: {
    open?: boolean;
    children: ReactNode;
    title: string;
  }) =>
    open ? (
      <section role="dialog" aria-label={title}>
        {children}
      </section>
    ) : null,
  Press: (props: ButtonHTMLAttributes<HTMLButtonElement>) => (
    <button {...props} />
  ),
  Scene: () => null,
}));
const row = {
  id: "entity-1",
  version: 0,
  createdAt: "2026-11-01T00:00:00Z",
  code: "AT-01",
  name: "Atelier GmbH",
  registrationNumber: "HRB 42",
  address: "Stuttgart",
  active: true,
};
const branch = {
  ...row,
  id: "branch-1",
  name: "Atelier Stuttgart",
  legalEntityId: "entity-1",
  city: "Stuttgart",
  stateCode: "BW",
  timezone: "Europe/Berlin",
  accent: "mint",
};
const data = {
  user: { roles: ["SYSTEM_ADMIN"], legalEntityIds: [] },
  entities: [row],
  branches: [branch],
  locations: [],
  employees: [],
  assignments: [],
  managerOptions: [],
  states: { BW: "Baden-Württemberg" },
  users: [],
  permissions: ["org.write"],
  audit: [],
  managerAssignments: [],
} as unknown as Workspace;
const user: User = {
  id: "admin",
  name: "Alex Morgan",
  email: "admin@atelier.local",
  roles: ["SYSTEM_ADMIN"],
  mfaEnabled: false,
  mfaRequired: true,
  mfaVerified: false,
  legalEntityIds: [],
  branchIds: [],
};
beforeEach(() => {
  vi.clearAllMocks();
  window.history.replaceState({}, "", "/");
});
describe("F01 forms", () => {
  it("creates a branch with explicit legal entity and Berlin timezone", async () => {
    const saved = vi.fn().mockResolvedValue(undefined);
    vi.mocked(api).mockResolvedValue(branch);
    render(
      <EditorModal
        editor={{ kind: "branch" }}
        data={data}
        onClose={vi.fn()}
        onSaved={saved}
      />,
    );
    const u = userEvent.setup();
    await u.type(
      screen.getByLabelText("Name der Niederlassung"),
      "Atelier Ulm",
    );
    await u.type(screen.getByLabelText("Standortcode"), "UL-06");
    await u.type(screen.getByLabelText("Stadt"), "Ulm");
    await u.selectOptions(screen.getByLabelText("Rechtseinheit"), "entity-1");
    await u.type(
      screen.getByLabelText("Vollständige Adresse"),
      "Münsterplatz 1, Ulm",
    );
    await u.click(screen.getByRole("button", { name: "Niederlassung hinzufügen" }));
    await waitFor(() => expect(saved).toHaveBeenCalled());
    expect(api).toHaveBeenCalledWith(
      "/org/branches",
      "POST",
      expect.objectContaining({
        code: "UL-06",
        legalEntityId: "entity-1",
        timezone: "Europe/Berlin",
        active: true,
      }),
    );
  });
  it("preserves the legal entity when editing a disabled parent selector", async () => {
    vi.mocked(api).mockResolvedValue(branch);
    render(
      <EditorModal
        editor={{ kind: "branch", row: branch }}
        data={data}
        onClose={vi.fn()}
        onSaved={vi.fn().mockResolvedValue(undefined)}
      />,
    );
    await userEvent.click(
      screen.getByRole("button", { name: /Änderungen speichern/ }),
    );
    await waitFor(() =>
      expect(api).toHaveBeenCalledWith(
        "/org/branches/branch-1",
        "PUT",
        expect.objectContaining({ legalEntityId: "entity-1", version: 0 }),
      ),
    );
  });
  it("keeps the form open and announces a server validation error", async () => {
    vi.mocked(api).mockRejectedValue(
      new Error("Dieser Code ist bereits vergeben."),
    );
    const saved = vi.fn();
    render(
      <EditorModal
        editor={{ kind: "entity", row }}
        data={data}
        onClose={vi.fn()}
        onSaved={saved}
      />,
    );
    await userEvent.click(
      screen.getByRole("button", { name: /Änderungen speichern/ }),
    );
    await waitFor(() =>
      expect(screen.getByRole("alert").textContent).toContain(
        "Code ist bereits",
      ),
    );
    expect(saved).not.toHaveBeenCalled();
  });
  it("keeps unsaved input when returning from the discard prompt", async () => {
    const close = vi.fn();
    const u = userEvent.setup();
    render(<EditorModal editor={{ kind: "branch", row: branch }} data={data}
      onClose={close} onSaved={vi.fn()} />);
    const city = screen.getByLabelText("Stadt") as HTMLInputElement;
    await u.clear(city);
    await u.type(city, "Ulm");
    await u.click(screen.getByRole("button", { name: "Abbrechen" }));
    expect(close).not.toHaveBeenCalled();
    await u.click(screen.getByRole("button", { name: "Weiter bearbeiten" }));
    expect(city.value).toBe("Ulm");
    await u.click(screen.getByRole("button", { name: "Abbrechen" }));
    await u.click(screen.getByRole("button", { name: "Änderungen verwerfen" }));
    expect(close).toHaveBeenCalledOnce();
    expect(api).not.toHaveBeenCalled();
  });
  it("deactivates a branch only after an explicit save and retains its identity", async () => {
    vi.mocked(api).mockResolvedValue(branch);
    const saved = vi.fn();
    render(<EditorModal editor={{ kind: "branch", row: branch }} data={data}
      onClose={vi.fn()} onSaved={saved} />);
    await userEvent.selectOptions(screen.getByLabelText("Status"), "inactive");
    expect(api).not.toHaveBeenCalled();
    await userEvent.click(screen.getByRole("button", { name: "Speichern und deaktivieren" }));
    expect(api).toHaveBeenCalledWith("/org/branches/branch-1", "PUT",
      expect.objectContaining({ active: false, legalEntityId: "entity-1", version: 0 }));
    expect(saved).toHaveBeenCalledOnce();
  });
});
describe("F00 authentication", () => {
  it("selects the MySQL email, focuses its password and only clears it when switching accounts", async () => {
    const u = userEvent.setup();
    render(<Login onLogin={vi.fn()} />);
    const anna = screen.getByRole("button", { name: "Anna Müller" });
    const email = screen.getByLabelText<HTMLInputElement>("E-Mail oder Benutzername");
    const password = screen.getByLabelText<HTMLInputElement>("Passwort");
    await u.click(anna);
    expect(email.value).toBe("anna.mueller@restaurant.example");
    expect(document.activeElement).toBe(password);
    await u.type(password, "example-for-test");
    await u.click(anna);
    expect(password.value).toBe("example-for-test");
    await u.click(screen.getByRole("button", { name: "admin" }));
    expect(email.value).toBe("admin@restaurant.example");
    expect(password.value).toBe("");
  });

  it("submits credentials and passes the pending MFA state to the application", async () => {
    vi.mocked(api).mockResolvedValue(user);
    const onLogin = vi.fn();
    render(<Login onLogin={onLogin} />);
    const u = userEvent.setup();
    await u.type(
      screen.getByLabelText("E-Mail oder Benutzername"),
      "admin@atelier.local",
    );
    await u.type(screen.getByLabelText("Passwort"), "Atelier!2026Demo");
    await u.click(screen.getByRole("button", { name: /Zum Arbeitsbereich/ }));
    await waitFor(() => expect(onLogin).toHaveBeenCalledWith(user));
    expect(api).toHaveBeenCalledWith("/auth/login", "POST", {
      email: "admin@atelier.local",
      password: "Atelier!2026Demo",
    });
  });
  it("does not authenticate after a rejected password", async () => {
    vi.mocked(api).mockRejectedValue(new Error("Anmeldung nicht möglich."));
    const done = vi.fn();
    render(<Login onLogin={done} />);
    const u = userEvent.setup();
    await u.type(screen.getByLabelText("E-Mail oder Benutzername"), "a@b.de");
    await u.type(screen.getByLabelText("Passwort"), "invalid");
    await u.click(screen.getByRole("button", { name: /Zum Arbeitsbereich/ }));
    await waitFor(() =>
      expect(screen.getByRole("alert").textContent).toContain(
        "Anmeldung nicht möglich",
      ),
    );
    expect(done).not.toHaveBeenCalled();
  });
  it("toggles password visibility without losing input value", async () => {
    render(<Login onLogin={vi.fn()} />);
    const u = userEvent.setup();
    const password = screen.getByLabelText<HTMLInputElement>("Passwort");
    await u.type(password, "Secret12345!");
    expect(password.type).toBe("password");
    const showBtn = screen.getByRole("button", { name: "Passwort anzeigen" });
    await u.click(showBtn);
    expect(password.type).toBe("text");
    expect(password.value).toBe("Secret12345!");
    const hideBtn = screen.getByRole("button", { name: "Passwort verbergen" });
    await u.click(hideBtn);
    expect(password.type).toBe("password");
    expect(password.value).toBe("Secret12345!");
  });
  it("requires a six digit authenticator code before enrollment", async () => {
    vi.mocked(api)
      .mockResolvedValueOnce({ secret: "TESTSECRET", uri: "otpauth://test" })
      .mockResolvedValueOnce({ ...user, mfaVerified: true, mfaEnabled: true });
    const done = vi.fn();
    render(<MfaGate user={user} onComplete={done} onLogout={vi.fn()} />);
    const u = userEvent.setup();
    await u.click(
      screen.getByRole("button", { name: /Authenticator einrichten/ }),
    );
    await waitFor(() => expect(screen.getByText("TESTSECRET")).toBeTruthy());
    await u.type(screen.getByLabelText("Bestätigungscode"), "123456");
    await u.click(screen.getByRole("button", { name: /Sicher anmelden/ }));
    await waitFor(() => expect(done).toHaveBeenCalled());
    expect(api).toHaveBeenLastCalledWith("/auth/mfa/verify", "POST", {
      code: "123456",
      enroll: true,
    });
  });
  it("shows an immediate warning and blocks submit when conflicting SoD roles are checked", async () => {
    render(
      <EditorModal
        editor={{ kind: "user" }}
        data={data}
        onClose={vi.fn()}
        onSaved={vi.fn()}
      />,
    );
    const u = userEvent.setup();
    await u.type(screen.getByLabelText("Vollständiger Name"), "Max Mustermann");
    await u.type(screen.getByLabelText("E-Mail-Adresse"), "max@atelier.local");
    await u.type(screen.getByLabelText("Initiales Passwort"), "ValidPass1234!");
    await u.click(screen.getByRole("checkbox", { name: "Entgeltabrechnung" }));
    expect(screen.queryByRole("alert")).toBeNull();
    await u.click(screen.getByRole("checkbox", { name: "Finanzfreigabe" }));
    expect(screen.getByRole("alert").textContent).toContain("Entgeltabrechnung");
    await u.click(screen.getByRole("button", { name: /Konto anlegen/ }));
    expect(api).not.toHaveBeenCalled();
  });
  it("renders 'Cấp lại mật khẩu mặc định' button instead of reset link in Accounts", async () => {
    const onReset = vi.fn();
    const account = {
      id: "u-10",
      name: "Daniel Krüger",
      email: "daniel.krueger@restaurant.example",
      roles: ["HR_OFFICER", "PAYROLL_OFFICER"] as User["roles"],
      legalEntityIds: ["entity-1"],
      branchIds: ["branch-1"],
      mfaEnabled: true,
      active: true,
      version: 0,
      createdAt: "2026-11-01T00:00:00Z",
    };
    render(
      <I18nContext.Provider
        value={{
          lang: "vi",
          setLang: vi.fn(),
          toggleLang: vi.fn(),
          t: (key, fallback) => fallback || key,
          roleName: (r) => roleTranslations[r]?.vi || r,
        }}
      >
        <Accounts
          data={{ ...data, permissions: ["iam.write"], users: [account] } as unknown as Workspace}
          onEdit={vi.fn()}
          onReset={onReset}
        />
      </I18nContext.Provider>,
    );
    expect(screen.queryByText(/Liên kết đặt lại mật khẩu/i)).toBeNull();
    const btn = screen.getByRole("button", { name: /Cấp lại mật khẩu mặc định cho Daniel Krüger/i });
    expect(btn.textContent).toContain("Cấp lại mật khẩu mặc định");
    await userEvent.setup().click(btn);
    expect(onReset).toHaveBeenCalledWith(account);
  });
  it("allows deleting a contract with inline confirmation in WorkforceView", async () => {
    const emp = {
      employeeId: 21,
      employeeCode: "NV-21",
      firstName: "Linh",
      lastName: "Nguyễn Bá",
      displayName: "Linh Nguyễn Bá",
      email: "linhgatannien@gmail.com",
      hireDate: "2026-12-02",
      employmentStatus: "ACTIVE",
      branchId: "branch-1",
      branchName: "Atelier Stuttgart",
      contractType: "UNLIMITED",
      activeRestrictions: [],
    };
    const contract = {
      contractId: 77,
      employeeId: 21,
      contractNumber: "CTR-NV-21",
      contractType: "UNLIMITED",
      payType: "HOURLY",
      startDate: "2026-12-02",
      endDate: null,
      standardWeeklyMinutes: 2400,
      status: "ACTIVE",
    };
    vi.mocked(api).mockImplementation(async (path, method) => {
      if (String(path).startsWith("/workforce/positions")) return [];
      if (String(path).startsWith("/workforce/employees?")) return [emp];
      if (path === "/workforce/employees/21") {
        return { profile: emp, contracts: [contract], wageRates: [], restrictions: [] };
      }
      if (path === "/workforce/contracts/77" && method === "DELETE") return undefined;
      return undefined;
    });
    render(
      <I18nContext.Provider
        value={{
          lang: "vi",
          setLang: vi.fn(),
          toggleLang: vi.fn(),
          t: (key, fallback) => fallback || key,
          roleName: (r) => roleTranslations[r]?.vi || r,
        }}
      >
        <WorkforceView branches={[branch as never]} canEdit />
      </I18nContext.Provider>,
    );
    const u = userEvent.setup();
    await waitFor(() => expect(screen.getByText("Linh Nguyễn Bá")).toBeTruthy());
    await u.click(screen.getByText("Linh Nguyễn Bá"));
    await waitFor(() => expect(screen.getByRole("tab", { name: /Vertragsverlauf/i })).toBeTruthy());
    await u.click(screen.getByRole("tab", { name: /Vertragsverlauf/i }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Xóa hợp đồng CTR-NV-21" })).toBeTruthy());
    await u.click(screen.getByRole("button", { name: "Xóa hợp đồng CTR-NV-21" }));
    expect(screen.getByText(/Xác nhận xóa hợp đồng CTR-NV-21/)).toBeTruthy();
    await u.click(screen.getByRole("button", { name: "Xác nhận xóa" }));
    await waitFor(() => expect(deleteContract).toHaveBeenCalledWith(77));
  });
  it("allows editing and inline deleting wage rates in WorkforceView", async () => {
    const emp = {
      employeeId: 22,
      employeeCode: "E-0008",
      firstName: "Leonie",
      lastName: "Becker",
      displayName: "Leonie Becker",
      email: "leonie.becker@restaurant.example",
      hireDate: "2026-01-01",
      employmentStatus: "ACTIVE",
      branchId: "branch-1",
      branchName: "Demo Berlin Mitte",
      contractType: "UNLIMITED",
      activeRestrictions: [],
    };
    const contract = {
      contractId: 80,
      employeeId: 22,
      contractNumber: "DEMO-CT-008",
      contractType: "UNLIMITED",
      payType: "HOURLY",
      startDate: "2026-01-01",
      endDate: null,
      standardWeeklyMinutes: 2400,
      status: "ACTIVE",
    };
    const wage1 = {
      wageRateId: 88,
      contractId: 80,
      validFrom: "2026-12-16",
      validTo: null,
      grossHourlyEur: 15.5,
      grossMonthlyEur: null,
      sfnApprovedHourlyBaseEur: null,
      currencyCode: "EUR",
      approvalStatus: "APPROVED",
    };
    const wage2 = {
      wageRateId: 89,
      contractId: 80,
      validFrom: "2026-01-01",
      validTo: "2026-12-15",
      grossHourlyEur: 20.0,
      grossMonthlyEur: null,
      sfnApprovedHourlyBaseEur: 20.0,
      currencyCode: "EUR",
      approvalStatus: "APPROVED",
    };
    vi.mocked(api).mockImplementation(async (path) => {
      if (String(path).startsWith("/workforce/positions")) return [];
      if (String(path).startsWith("/workforce/employees?")) return [emp];
      if (path === "/workforce/employees/22") {
        return { profile: emp, contracts: [contract], wageRates: [wage1, wage2], restrictions: [] };
      }
      return undefined;
    });
    vi.mocked(updateWageRate).mockResolvedValue(undefined);
    vi.mocked(deleteWageRate).mockResolvedValue(undefined);
    render(
      <I18nContext.Provider
        value={{
          lang: "vi",
          setLang: vi.fn(),
          toggleLang: vi.fn(),
          t: (key, fallback) => fallback || key,
          roleName: (r) => roleTranslations[r]?.vi || r,
        }}
      >
        <WorkforceView branches={[branch as never]} canEdit />
      </I18nContext.Provider>,
    );
    const u = userEvent.setup();
    await waitFor(() => expect(screen.getByText("Leonie Becker")).toBeTruthy());
    await u.click(screen.getByText("Leonie Becker"));
    await waitFor(() => expect(screen.getByRole("tab", { name: /Entgeltstufen/i })).toBeTruthy());
    await u.click(screen.getByRole("tab", { name: /Entgeltstufen/i }));

    await waitFor(() => expect(screen.getByText("15.50 €/h")).toBeTruthy());
    const editButtons = screen.getAllByRole("button", { name: /Bearbeiten/i });
    await u.click(editButtons[0]);

    const hourlyInput = screen.getByLabelText(/Lương giờ mới/i) as HTMLInputElement;
    await u.clear(hourlyInput);
    await u.type(hourlyInput, "19.50");
    await u.click(screen.getByRole("button", { name: /ui\.save/i }));
    await waitFor(() =>
      expect(updateWageRate).toHaveBeenCalledWith(
        88,
        expect.objectContaining({
          validFrom: "2026-12-16",
          grossHourlyEur: 19.5,
        }),
      ),
    );

    const deleteButtons = screen.getAllByRole("button", { name: "Xóa mức lương" });
    await u.click(deleteButtons[1]);
    expect(screen.getByText(/Xác nhận xóa mức lương hiệu lực từ 2026-01-01/)).toBeTruthy();
    await u.click(screen.getByRole("button", { name: "Xác nhận xóa" }));
    await waitFor(() => expect(deleteWageRate).toHaveBeenCalledWith(89));
  });

  it("allows editing and inline deleting work restrictions and contracts in WorkforceView", async () => {
    const emp = {
      employeeId: 23,
      employeeCode: "E-0004",
      firstName: "Sophie",
      lastName: "Fischer",
      displayName: "Sophie Fischer",
      email: "sophie.fischer@restaurant.example",
      hireDate: "2026-01-01",
      employmentStatus: "ACTIVE",
      branchId: "branch-1",
      branchName: "Demo Stuttgart Mitte",
      contractType: "UNLIMITED",
      activeRestrictions: ["dddd"],
    };
    const contract = {
      contractId: 91,
      employeeId: 23,
      contractNumber: "DEMO-CT-004",
      contractType: "UNLIMITED",
      payType: "HOURLY",
      startDate: "2026-01-01",
      endDate: null,
      standardWeeklyMinutes: 2400,
      status: "ACTIVE",
    };
    const restriction = {
      restrictionId: 301,
      employeeId: 23,
      restrictionType: "MEDICAL_LIMIT",
      validFrom: "2026-12-16",
      validTo: null,
      maxDailyMinutes: 480,
      maxWeeklyMinutes: 2400,
      allowNightShift: true,
      allowSunday: false,
      schedulingRuleSummary: "dddd",
      confidentialNotes: null,
    };
    vi.mocked(api).mockImplementation(async (path) => {
      if (String(path).startsWith("/workforce/positions")) return [];
      if (String(path).startsWith("/workforce/employees?")) return [emp];
      if (path === "/workforce/employees/23") {
        return { profile: emp, contracts: [contract], wageRates: [], restrictions: [restriction] };
      }
      return undefined;
    });
    vi.mocked(updateWorkRestriction).mockResolvedValue(undefined);
    vi.mocked(deleteWorkRestriction).mockResolvedValue(undefined);
    vi.mocked(updateContract).mockResolvedValue(undefined);

    render(
      <I18nContext.Provider
        value={{
          lang: "vi",
          setLang: vi.fn(),
          toggleLang: vi.fn(),
          t: (key, fallback) => fallback || key,
          roleName: (r) => roleTranslations[r]?.vi || r,
        }}
      >
        <WorkforceView branches={[branch as never]} canEdit />
      </I18nContext.Provider>,
    );
    const u = userEvent.setup();
    await waitFor(() => expect(screen.getByText("Sophie Fischer")).toBeTruthy());
    await u.click(screen.getByText("Sophie Fischer"));

    // 1. Restrictions tab: edit then inline delete
    await waitFor(() => expect(screen.getByRole("tab", { name: /Schutzbedingungen/i })).toBeTruthy());
    await u.click(screen.getByRole("tab", { name: /Schutzbedingungen/i }));
    await waitFor(() => expect(screen.getAllByText("dddd").length).toBeGreaterThanOrEqual(2));

    await u.click(screen.getByRole("button", { name: "Chỉnh sửa điều kiện bảo vệ 301" }));
    const summaryInput = screen.getByLabelText(/Quy tắc hiển thị khi xếp lịch/i) as HTMLInputElement;
    await u.clear(summaryInput);
    await u.type(summaryInput, "Không ca đêm sau 22h");
    await u.click(screen.getByRole("button", { name: /ui\.save/i }));
    await waitFor(() =>
      expect(updateWorkRestriction).toHaveBeenCalledWith(
        301,
        expect.objectContaining({ schedulingRuleSummary: "Không ca đêm sau 22h" }),
      ),
    );

    await u.click(screen.getByRole("button", { name: "Xóa điều kiện bảo vệ 301" }));
    expect(screen.getByText(/Xác nhận xóa điều kiện bảo vệ "dddd"/)).toBeTruthy();
    await u.click(screen.getByRole("button", { name: "Xác nhận xóa" }));
    await waitFor(() => expect(deleteWorkRestriction).toHaveBeenCalledWith(301));

    // 2. Contracts tab: edit contract
    await u.click(screen.getByRole("tab", { name: /Vertragsverlauf/i }));
    await u.click(screen.getByRole("button", { name: "Chỉnh sửa hợp đồng DEMO-CT-004" }));
    const hoursInput = screen.getByLabelText(/Giờ chuẩn \/ tuần/i) as HTMLInputElement;
    await u.clear(hoursInput);
    await u.type(hoursInput, "32");
    await u.click(screen.getByRole("button", { name: /ui\.save/i }));
    await waitFor(() =>
      expect(updateContract).toHaveBeenCalledWith(
        91,
        expect.objectContaining({ standardWeeklyMinutes: 1920 }),
      ),
    );
  });
});
