import { beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { addCalendarDays, berlinDate } from "../lib/work-time";
import type { ButtonHTMLAttributes, ReactNode } from "react";
import { ComplianceView } from "../components/compliance";
import { AllowancesView } from "../components/allowances";
import { LeaveView } from "../components/leave";
import { SchedulingView } from "../components/scheduling";
import {
  api,
  cancelLeaveRequest,
  getAllowancePolicies,
  getCompensatoryRest,
  getComplianceDashboard,
  getComplianceIncidentHistory,
  getLeaveBalances,
  getLeaveRequests,
  getLeaveTypes,
  getSicknessAbsences,
  listClaimRequests,
  listOpenShifts,
  saveAllowancePolicy,
  signOffComplianceIncident,
  type Branch,
  type LegalEntity,
} from "../lib/api";

vi.mock("../lib/api", async (original) => ({
  ...(await original<typeof import("../lib/api")>()),
  api: vi.fn(),
  getComplianceDashboard: vi.fn(),
  getComplianceIncidentHistory: vi.fn(),
  signOffComplianceIncident: vi.fn(),
  getAllowancePolicies: vi.fn(),
  saveAllowancePolicy: vi.fn(),
  getLeaveTypes: vi.fn(),
  getLeaveBalances: vi.fn(),
  getLeaveRequests: vi.fn(),
  getSicknessAbsences: vi.fn(),
  getCompensatoryRest: vi.fn(),
  cancelLeaveRequest: vi.fn(),
  listOpenShifts: vi.fn(),
  listClaimRequests: vi.fn(),
}));

vi.mock("../components/experience", () => ({
  Modal: ({
    open,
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
  Press: (props: ButtonHTMLAttributes<HTMLButtonElement>) => <button {...props} />,
  Scene: () => null,
}));

const branch: Branch = {
  id: "branch-1",
  version: 0,
  createdAt: "2026-01-01T00:00:00Z",
  code: "STR-01",
  name: "Atelier Stuttgart",
  legalEntityId: "entity-1",
  address: "Königstraße 1",
  city: "Stuttgart",
  stateCode: "BW",
  timezone: "Europe/Berlin",
  active: true,
  accent: "#0f766e",
};

const entity: LegalEntity = {
  id: "entity-1",
  version: 0,
  createdAt: "2026-01-01T00:00:00Z",
  code: "AT-01",
  name: "Atelier GmbH",
  registrationNumber: "HRB 42",
  address: "Stuttgart",
  active: true,
  restaurantRestExceptionEnabled: true,
  minFreeSundaysPerYear: 15,
};

beforeEach(() => {
  vi.resetAllMocks();
});

describe("F08 ComplianceView & F03–F07 gap UI workflows", () => {
  it("enforces F08.04 masking display & F08.05 HR blocker signoff gate", async () => {
    vi.mocked(getComplianceDashboard).mockResolvedValue({
      kpis: {
        totalIncidents: 1,
        openCount: 0,
        inReviewCount: 1,
        blockerCount: 1,
        warningCount: 0,
        resolvedCount: 0,
        overdueRestCount: 0,
        avgWindowBreaches: 0,
        freeSundayAlerts: 1,
      },
      incidents: [
        {
          incidentId: 901,
          employeeId: 12,
          employeeName: "Anna Bảo vệ",
          employeeCode: "E-012",
          branchId: "branch-1",
          branchName: "Atelier Stuttgart",
          shiftId: null,
          timesheetId: null,
          sourcePhase: "ACTUAL",
          ruleCode: "SUNDAY_COMP_REST",
          legalReference: "ArbZG §11 Abs. 1",
          ruleVersion: "ARBZG_2026_V1",
          employeeGroup: "PROTECTED_GROUP",
          workDate: "2026-10-11",
          severity: "BLOCKER",
          status: "ESCALATED_HR",
          detailsVi: "Thiếu số Chủ nhật nghỉ tối thiểu",
          detailsDe: "Mindestzahl freier Sonntage unterschritten",
          justificationNotes: "Đang sắp xếp nghỉ tháng sau",
          evidenceUrl: null,
          resolutionOutcome: null,
          requiresHrSignoff: true,
          resolvedByUserId: null,
          resolvedAtUtc: null,
          createdAtUtc: "2026-10-12T08:00:00Z",
        },
      ],
      employeeMonitoring: [],
      rules: [],
      restaurantRestExceptionEnabled: true,
      minFreeSundaysPerYear: 15,
    });
    vi.mocked(getComplianceIncidentHistory).mockResolvedValue([
      {
        historyId: 1,
        incidentId: 901,
        actionType: "JUSTIFY_ESCALATED",
        previousStatus: "OPEN",
        newStatus: "ESCALATED_HR",
        actorUserId: "manager-1",
        actorRole: "RESTAURANT_MANAGER",
        justificationNotes: "Đang sắp xếp nghỉ tháng sau",
        evidenceUrl: null,
        createdAtUtc: "2026-10-12T08:30:00Z",
      },
    ]);
    vi.mocked(signOffComplianceIncident).mockResolvedValue({ success: true, status: "RESOLVED_JUSTIFIED" });

    const u = userEvent.setup();
    const { rerender } = render(<ComplianceView branches={[branch]} entities={[entity]} canSignOff={false} />);
    await screen.findByText("Anna Bảo vệ");

    await u.click(screen.getByRole("button", { name: /^Klären$|^Xử lý$/ }));
    await screen.findByRole("dialog");
    expect(screen.queryByRole("button", { name: /Phê duyệt & Đóng|Genehmigen & Schließen/ })).toBeNull();

    rerender(<ComplianceView branches={[branch]} entities={[entity]} canSignOff />);
    await waitFor(() => expect(screen.getByRole("button", { name: /Phê duyệt & Đóng|Genehmigen & Schließen/ })).toBeTruthy());
    await u.click(screen.getByRole("button", { name: /Phê duyệt & Đóng|Genehmigen & Schließen/ }));
    await waitFor(() =>
      expect(signOffComplianceIncident).toHaveBeenCalledWith(901, expect.objectContaining({ approve: true })),
    );
  });

  it("loads and saves allowance stacking policies on AllowancesView policies tab", async () => {
    vi.mocked(api).mockImplementation(async (path: string) => {
      if (path.startsWith("/allowances/summary")) {
        return {
          totalPaidEur: 0,
          totalTaxExemptEur: 0,
          totalTaxableEur: 0,
          totalSvExemptEur: 0,
          totalTimesheetsCount: 0,
          timesheets: [],
        };
      }
      if (path.startsWith("/org/holidays")) return { stateCode: "BW", holidays: [] };
      return [];
    });
    vi.mocked(getAllowancePolicies).mockResolvedValue([
      {
        policyId: 10,
        legalEntityId: "entity-1",
        policyCode: "SFN_DE_HOSPITALITY",
        validFrom: "2026-01-01",
        validTo: null,
        approvalStatus: "APPROVED",
        approvedByUserId: "hr-1",
        referenceDocument: "DEHOGA Manteltarif",
        stackingMode: "PRIORITY_MAX",
        versionNumber: 1,
        description: "Baseline",
        rates: [{ allowanceCode: "HOLIDAY", paymentPercent: 125 }],
      },
    ]);
    vi.mocked(saveAllowancePolicy).mockResolvedValue({
      policyId: 11,
      legalEntityId: "entity-1",
      policyCode: "SFN_DE_HOSPITALITY",
      validFrom: "2026-06-01",
      validTo: null,
      approvalStatus: "APPROVED",
      approvedByUserId: "hr-1",
      referenceDocument: "DEHOGA",
      stackingMode: "ADDITIVE",
      versionNumber: 2,
      description: null,
      rates: [],
    });

    const u = userEvent.setup();
    render(<AllowancesView branches={[branch]} entities={[entity]} canManagePolicy />);
    await u.click(screen.getByRole("tab", { name: /Chính sách & Xếp chồng|Richtlinien & Kumulierung/ }));
    await screen.findByText("SFN_DE_HOSPITALITY");
    await u.selectOptions(screen.getByLabelText(/Chế độ xếp chồng|Kumulierungsmodus/), "ADDITIVE");
    await u.click(screen.getByRole("button", { name: /Lưu & ban hành|Richtlinienversion speichern/ }));
    await waitFor(() =>
      expect(saveAllowancePolicy).toHaveBeenCalledWith(
        expect.objectContaining({ legalEntityId: "entity-1", stackingMode: "ADDITIVE" }),
      ),
    );
  });

  it("supports D07 half-day leave selector & 2-step cancellation in LeaveView", async () => {
    vi.mocked(getLeaveTypes).mockResolvedValue([
      { leaveTypeId: 1, leaveCode: "ANNUAL", nameDe: "Jahresurlaub", isPaid: true, deductsBalance: true, legalBasis: "BUrlG", active: true } as never,
    ]);
    vi.mocked(getLeaveBalances).mockResolvedValue([]);
    vi.mocked(getLeaveRequests).mockResolvedValue([
      {
        leaveRequestId: 77,
        employeeId: 5,
        employeeName: "Lan Tran",
        employeeCode: "E-005",
        leaveTypeId: 1,
        leaveTypeCode: "ANNUAL",
        leaveTypeName: "Jahresurlaub",
        startDate: "2026-07-08",
        endDate: "2026-07-08",
        requestedDays: 0.5,
        dayFraction: "HALF_DAY_AM",
        status: "APPROVED",
        reason: "Bác sĩ buổi sáng",
        reviewedByName: "Manager",
        reviewNotes: null,
        reviewedAtUtc: null,
        createdAtUtc: "2026-07-01T08:00:00Z",
      },
    ]);
    vi.mocked(getSicknessAbsences).mockResolvedValue([]);
    vi.mocked(getCompensatoryRest).mockResolvedValue([]);
    vi.mocked(cancelLeaveRequest).mockResolvedValue({} as never);

    const u = userEvent.setup();
    render(<LeaveView canReview={false} canRecord={false} canRequest selfEmployeeId={5} />);
    await u.click(screen.getByRole("tab", { name: /Đơn xin nghỉ|Anträge/ }));
    await screen.findByText("Lan Tran");
    expect(screen.getByText(/Halbtags Vormittag|Nửa ngày sáng/)).toBeTruthy();
    await u.click(screen.getByRole("button", { name: /Hủy đơn|Stornieren/ }));
    const cancelBtn = await screen.findByRole("button", { name: /Gửi yêu cầu hủy|Storno anfragen/ });
    await u.click(cancelBtn);
    await waitFor(() => expect(cancelLeaveRequest).toHaveBeenCalledWith(77, undefined));
  });

  it("displays OPEN shifts & work location on SchedulingView calendar", async () => {
    vi.mocked(api).mockImplementation(async (path: string) => {
      if (path.startsWith("/scheduling/shifts?")) {
        return [
          {
            shiftId: 301,
            branchId: "branch-1",
            employeeId: null,
            employeeName: null,
            positionName: "SERVICE",
            templateName: "Ca Sáng",
            workLocationId: "loc-1",
            workLocationName: "Sân vườn München",
            plannedStartUtc: "2026-12-02T09:00:00Z",
            plannedEndUtc: "2026-12-02T15:00:00Z",
            plannedBreakMinutes: 0,
            durationMinutes: 360,
            status: "OPEN",
            notes: null,
          },
        ];
      }
      return [];
    });
    vi.mocked(listOpenShifts).mockResolvedValue([]);
    vi.mocked(listClaimRequests).mockResolvedValue([]);

    render(
      <SchedulingView
        branches={[branch]}
        locations={[{ id: "loc-1", branchId: "branch-1", name: "Sân vườn München", address: "München", stateCode: "BY", active: true } as never]}
        canManage
        selfEmployeeId={5}
        initialDay="2026-12-02"
      />,
    );
    await screen.findByText(/CA TRỐNG|OFFENE SCHICHT/);
    expect(screen.getByText(/Sân vườn München/)).toBeTruthy();
  });

  it("blocks creating shifts over 6 hours without at least 30 minutes break in UI", async () => {
    vi.mocked(api).mockImplementation(async (path: string) => {
      if (path.startsWith("/scheduling/shifts") && !path.includes("POST")) return [];
      return [];
    });
    vi.mocked(listOpenShifts).mockResolvedValue([]);
    vi.mocked(listClaimRequests).mockResolvedValue([]);

    const u = userEvent.setup();
    render(
      <SchedulingView
        branches={[branch]}
        locations={[{ id: "loc-1", branchId: "branch-1", name: "Küche", address: "Stuttgart", stateCode: "BW", active: true } as never]}
        canManage
        selfEmployeeId={5}
        initialDay={berlinDate()}
      />,
    );

    const addBtn = await screen.findByRole("button", { name: /Thêm ca trực|Schicht anlegen/i });
    await u.click(addBtn);

    const dateInput = await screen.findByLabelText(/^(Ngày|Datum)/i);
    const startInput = screen.getByLabelText(/^(Bắt đầu|Beginn)/i);
    const endInput = screen.getByLabelText(/^(Kết thúc|Ende)/i);
    const breakInput = screen.getByLabelText(/^(Nghỉ giải lao|Pause)/i);

    await u.clear(startInput);
    await u.type(startInput, "08:00");
    await u.clear(endInput);
    await u.type(endInput, "14:30");
    await u.clear(breakInput);
    await u.type(breakInput, "0");

    const alert = await screen.findByRole("alert");
    expect(alert.textContent).toMatch(/tối thiểu 30 phút|mind\. 30 Min\. Pause/i);

    const submitButtons = screen.getAllByRole("button", { name: /Thêm ca trực|Schicht anlegen|Tạo ca trống/i });
    const modalSubmit = submitButtons[submitButtons.length - 1] as HTMLButtonElement;
    expect(modalSubmit.disabled).toBe(true);

    // Increasing break to 30m clears blocker and enables submit cleanly
    await u.clear(breakInput);
    await u.type(breakInput, "30");
    await waitFor(() => expect(screen.queryByRole("alert")).toBeNull());
    expect(modalSubmit.disabled).toBe(false);

    // Setting a past Europe/Berlin date triggers past-date blocker and disables submit
    const yesterday = addCalendarDays(berlinDate(), -1);
    await u.clear(dateInput);
    await u.type(dateInput, yesterday);
    const pastAlert = await screen.findByRole("alert");
    expect(pastAlert.textContent).toMatch(/Europe\/Berlin|ngày đã qua|vergangene Tage/i);
    expect(modalSubmit.disabled).toBe(true);
  });
});
