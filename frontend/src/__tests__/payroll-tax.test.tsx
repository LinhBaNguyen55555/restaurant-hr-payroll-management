import { beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import { PayrollView } from "../components/payroll";
import { TaxView } from "../components/tax";
import { I18nContext, roleTranslations } from "../lib/i18n-data";
import { NoticeContext } from "../lib/notice";
import * as apiModule from "../lib/api";

vi.mock("../lib/api", async (original) => ({
  ...(await original<typeof import("../lib/api")>()),
  getPayrollOverview: vi.fn(),
  getPayrollRunDetail: vi.fn(),
  reviewMinimumWageCheck: vi.fn(),
  getTaxOverview: vi.fn(),
  getTaxRunDetail: vi.fn(),
  getPapGoldenCases: vi.fn(),
  overridePayrollValidation: vi.fn(),
  attemptLiveElstamSync: vi.fn(),
  translateError: (m: string) => m,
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
        <h2>{title}</h2>
        {children}
      </section>
    ) : null,
}));

function renderVi(node: ReactNode) {
  const setNotice = vi.fn();
  return {
    setNotice,
    ...render(
      <I18nContext.Provider
        value={{
          lang: "vi",
          setLang: vi.fn(),
          toggleLang: vi.fn(),
          t: (key, fallback) => {
            const map: Record<string, string> = {
              "nav.payroll": "Bảng lương gộp",
              "sub.payroll": "Ghép giờ công duyệt, lương hợp đồng và phân bổ chi phí.",
              "nav.tax": "Thuế lương Đức & PAP",
              "sub.tax": "Hồ sơ thuế ELStAM, động cơ PAP và truy vết tính thuế.",
            };
            return map[key] ?? fallback ?? key;
          },
          roleName: (r) => roleTranslations[r].vi,
        }}
      >
        <NoticeContext.Provider value={setNotice}>
          {node}
        </NoticeContext.Provider>
      </I18nContext.Provider>,
    ),
  };
}

const entities: apiModule.LegalEntity[] = [
  {
    id: "ent-1",
    version: 0,
    createdAt: "2026-01-01T00:00:00Z",
    code: "GS-01",
    name: "Gastro Süd GmbH",
    registrationNumber: "HRB 100",
    address: "Stuttgart",
    active: true,
  },
];

const branches: apiModule.Branch[] = [
  {
    id: "br-1",
    version: 0,
    createdAt: "2026-01-01T00:00:00Z",
    code: "STR-01",
    name: "Demo Stuttgart Mitte",
    legalEntityId: "ent-1",
    city: "Stuttgart",
    address: "Königstraße 26",
    stateCode: "BW",
    timezone: "Europe/Berlin",
    active: true,
    accent: "mint",
  },
];

describe("Gross Payroll & German Payroll Tax Views", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("renders Gross Payroll overview, itemized modal, absence dedup, MiLoG review & cost center reconciliation without spec IDs", async () => {
    vi.mocked(apiModule.getPayrollOverview).mockResolvedValue({
      periods: [
        {
          periodId: 10,
          legalEntityId: "ent-1",
          legalEntityName: "Gastro Süd GmbH",
          periodCode: "2026-12",
          periodStart: "2026-12-01",
          periodEnd: "2026-12-31",
          paymentDueDate: "2027-01-05",
          status: "OPEN",
        },
      ],
      runs: [
        {
          payrollRunId: 20,
          periodId: 10,
          periodCode: "2026-12",
          legalEntityId: "ent-1",
          legalEntityName: "Gastro Süd GmbH",
          runNumber: 1,
          runType: "REGULAR",
          status: "GROSS_CALCULATED",
          totalGrossEur: 2800.0,
          notes: null,
          createdByUserId: "user-1",
          createdAtUtc: "2026-12-09T09:00:00Z",
          lockedAtUtc: null,
          employeeCount: 1,
          minWageWarningCount: 1,
          openBlockerCount: 0,
        },
      ],
      earningTypes: [
        {
          earningTypeId: 1,
          legalEntityId: "ent-1",
          code: "TRANSIT_PASS",
          nameVi: "Vé giao thông công cộng",
          nameDe: "Deutschlandticket",
          frequency: "RECURRING",
          defaultAmountEur: 49,
          incomeTaxTreatment: "TAX_EXEMPT",
          socialInsuranceTreatment: "SV_EXEMPT",
          countsForMinWage: false,
          active: true,
        },
      ],
      employeeEarnings: [],
      costCenters: [],
      employees: [
        {
          employeeId: 1,
          employeeCode: "E-0002",
          displayName: "Anna Müller",
          legalEntityId: "ent-1",
          contractType: "UNLIMITED",
          payType: "HOURLY",
        },
      ],
    });

    vi.mocked(apiModule.getPayrollRunDetail).mockResolvedValue({
      run: {
        payrollRunId: 20,
        periodId: 10,
        periodCode: "2026-12",
        legalEntityId: "ent-1",
        legalEntityName: "Gastro Süd GmbH",
        runNumber: 1,
        runType: "REGULAR",
        status: "GROSS_CALCULATED",
        totalGrossEur: 2800.0,
        notes: null,
        createdByUserId: "user-1",
        createdAtUtc: "2026-12-09T09:00:00Z",
        lockedAtUtc: null,
        employeeCount: 1,
        minWageWarningCount: 1,
        openBlockerCount: 0,
      },
      period: {
        periodId: 10,
        legalEntityId: "ent-1",
        legalEntityName: "Gastro Süd GmbH",
        periodCode: "2026-12",
        periodStart: "2026-12-01",
        periodEnd: "2026-12-31",
        paymentDueDate: "2027-01-05",
        status: "OPEN",
      },
      employeeResults: [
        {
          resultId: 30,
          payrollRunId: 20,
          employeeId: 1,
          employeeCode: "E-0002",
          employeeName: "Anna Müller",
          contractType: "UNLIMITED",
          payType: "HOURLY",
          grossPayEur: 2800.0,
          basePayEur: 2500.0,
          paidAbsenceEur: 128.0,
          allowancesEur: 123.0,
          otherEarningsEur: 49.0,
          incomeTaxEur: 0,
          netPayEur: 2800.0,
          resultStatus: "GROSS_CALCULATED",
          items: [
            {
              itemId: 101,
              resultId: 30,
              employeeId: 1,
              itemCode: "BASE_HOURLY",
              itemType: "BASE_PAY",
              description: "Lương cơ bản theo giờ công duyệt",
              quantity: 160,
              rateEur: 15.625,
              amountEur: 2500.0,
              incomeTaxTreatment: "TAXABLE",
              socialInsuranceTreatment: "SV_SUBJECT",
              sourceReference: "TIMESHEETS:2026-12",
              branchId: "br-1",
              branchName: "Demo Stuttgart Mitte",
              costCenterId: 1,
              costCenterCode: "CC-STR-01",
              taxExemptAmountEur: 0,
              svExemptAmountEur: 0,
            },
          ],
        },
      ],
      absencePayCalculations: [
        {
          calcId: 40,
          payrollRunId: 20,
          employeeId: 1,
          employeeCode: "E-0002",
          employeeName: "Anna Müller",
          sourceType: "LEAVE",
          sourceRefId: 9,
          absenceDate: "2026-12-04",
          paidMinutes: 0,
          hourlyRateEur: 16.0,
          grossAmountEur: 0,
          dedupReason: "Đã chấm công làm việc thực tế cùng ngày — chống tính trùng",
          status: "SKIPPED_WORKED_SAME_DAY",
        },
      ],
      minimumWageChecks: [
        {
          checkId: 50,
          payrollRunId: 20,
          employeeId: 1,
          employeeCode: "E-0002",
          employeeName: "Anna Müller",
          periodCode: "2026-12",
          statutoryMinWageEur: 13.9,
          effectiveHourlyRateEur: 12.85,
          qualifyingGrossEur: 2056.0,
          totalHours: 160,
          shortfallEur: 168.0,
          severity: "RISK",
          reviewStatus: "PENDING_REVIEW",
          resolutionNotes: null,
          reviewedByUserId: null,
          reviewedAtUtc: null,
        },
      ],
      reconciliation: {
        payrollRunId: 20,
        periodCode: "2026-12",
        legalEntityId: "ent-1",
        legalEntityName: "Gastro Süd GmbH",
        employeeResultsTotalGrossEur: 2800.0,
        allocatedTotalGrossEur: 2800.0,
        varianceEur: 0,
        balanced: true,
        costCenterSummaries: [
          {
            costCenterId: 1,
            costCenterCode: "CC-STR-01",
            costCenterName: "Chi nhánh Demo Stuttgart Mitte",
            legalEntityId: "ent-1",
            legalEntityName: "Gastro Süd GmbH",
            branchId: "br-1",
            branchName: "Demo Stuttgart Mitte",
            employeeCount: 1,
            workedHours: 160,
            baseGrossEur: 2500.0,
            absencePayEur: 128.0,
            allowancesEur: 123.0,
            otherEarningsEur: 49.0,
            totalGrossEur: 2800.0,
          },
        ],
        rows: [],
      },
    });

    const user = userEvent.setup();
    const { container } = renderVi(<PayrollView entities={entities} branches={branches} canWrite={true} />);

    expect(await screen.findByText("Anna Müller")).toBeTruthy();
    expect(container.textContent).not.toMatch(/F0[0-9]|F10|US-\d+/);

    await user.click(screen.getByRole("button", { name: /Xem 1 dòng/i }));
    expect(await screen.findByRole("dialog", { name: /Chi tiết thu nhập/i })).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Đóng" }));

    await user.click(screen.getByRole("tab", { name: /Nghỉ phép & Lễ có lương/i }));
    expect(await screen.findByText(/Trùng ngày đi làm/i)).toBeTruthy();

    await user.click(screen.getByRole("tab", { name: /Kiểm tra lương tối thiểu/i }));
    expect(await screen.findByText(/Nguy cơ vi phạm/i)).toBeTruthy();

    await user.click(screen.getByRole("tab", { name: /Phân bổ chi phí/i }));
    expect(await screen.findByText("CC-STR-01")).toBeTruthy();
  });

  it("renders TaxView with ELStAM live-off notice, blocker override validation, trace & golden cases", async () => {
    vi.mocked(apiModule.getPayrollOverview).mockResolvedValue({
      periods: [],
      runs: [
        {
          payrollRunId: 20,
          periodId: 10,
          periodCode: "2026-12",
          legalEntityId: "ent-1",
          legalEntityName: "Gastro Süd GmbH",
          runNumber: 1,
          runType: "REGULAR",
          status: "GROSS_CALCULATED",
          totalGrossEur: 3200,
          notes: null,
          createdByUserId: "u1",
          createdAtUtc: "2026-12-09T09:00:00Z",
          lockedAtUtc: null,
          employeeCount: 1,
          minWageWarningCount: 0,
          openBlockerCount: 1,
        },
      ],
      earningTypes: [],
      employeeEarnings: [],
      costCenters: [],
      employees: [
        {
          employeeId: 1,
          employeeCode: "E-0002",
          displayName: "Anna Müller",
          legalEntityId: "ent-1",
          contractType: "UNLIMITED",
          payType: "MONTHLY",
        },
      ],
    });

    vi.mocked(apiModule.getTaxOverview).mockResolvedValue({
      elstamLiveEnabled: false,
      supportedPapVersions: ["PAP_2025", "PAP_2026", "PAP_2027"],
      profiles: [
        {
          taxProfileId: 11,
          employeeId: 1,
          employeeCode: "E-0002",
          employeeName: "Anna Müller",
          legalEntityId: "ent-1",
          validFrom: "2026-01-01",
          validTo: null,
          taxClass: 1,
          churchTaxIndicator: "EV",
          childAllowanceFactor: 0,
          elstamStatus: "SIMULATED",
          verificationStatus: "VERIFIED",
          taxIdNr: "12345678901",
          federalStateCode: "BW",
          source: "ELSTAM_SIMULATOR",
          versionNumber: 2,
          taxFactor: null,
          taxFreeAllowanceAnnualEur: 0,
          additionalAnnualAmountEur: 0,
          singleParentRelief: false,
          notes: null,
        },
      ],
      elstamEvents: [],
      taxRuns: [
        {
          taxRunId: 99,
          payrollRunId: 20,
          periodId: 10,
          periodCode: "2026-12",
          legalEntityId: "ent-1",
          papVersion: "PAP_2026",
          taxYear: 2026,
          isRetroRecalculation: false,
          status: "BLOCKED",
          totalTaxableBasisEur: 3200,
          totalLohnsteuerEur: 355.66,
          totalSolzEur: 0,
          totalKistEur: 28.45,
          calculatedByUserId: "u1",
          calculatedAtUtc: "2026-12-09T09:10:00Z",
        },
      ],
      validations: [],
    });

    vi.mocked(apiModule.getTaxRunDetail).mockResolvedValue({
      run: {
        taxRunId: 99,
        payrollRunId: 20,
        periodId: 10,
        periodCode: "2026-12",
        legalEntityId: "ent-1",
        papVersion: "PAP_2026",
        taxYear: 2026,
        isRetroRecalculation: false,
        status: "BLOCKED",
        totalTaxableBasisEur: 3200,
        totalLohnsteuerEur: 355.66,
        totalSolzEur: 0,
        totalKistEur: 28.45,
        calculatedByUserId: "u1",
        calculatedAtUtc: "2026-12-09T09:10:00Z",
      },
      items: [],
      validations: [
        {
          validationId: 77,
          payrollRunId: 20,
          taxRunId: 99,
          employeeId: 1,
          employeeCode: "E-0002",
          employeeName: "Anna Müller",
          phase: "TAX",
          ruleCode: "TAX_PROFILE_DATE_CONFLICT",
          severity: "BLOCKER",
          overridable: true,
          messageVi: "Anna Müller: Xung đột 2 hồ sơ thuế trùng ngày hiệu lực trong kỳ.",
          messageDe: "Konflikt",
          status: "OPEN",
          overrideReason: null,
          overriddenByUserId: null,
          overriddenAtUtc: null,
          createdAtUtc: "2026-12-09T09:10:00Z",
        },
      ],
      snapshots: [
        {
          snapshotId: 55,
          taxRunId: 99,
          employeeId: 1,
          employeeCode: "E-0002",
          employeeName: "Anna Müller",
          papVersion: "PAP_2026",
          taxProfileVersion: 2,
          taxableBasisEur: 3200,
          taxFreeAllowanceEur: 0,
          lohnsteuerEur: 355.66,
          solzEur: 0,
          kistEur: 28.45,
          totalTaxEur: 384.11,
          inputSnapshotJson: "{\"taxClass\":1,\"papVersion\":\"PAP_2026\"}",
          traceJson: "{\"steps\":[{\"step\":\"ZVE\",\"formula\":\"Thu nhập tính thuế năm\",\"valueEur\":\"31450.00\"}]}",
          createdAtUtc: "2026-12-09T09:10:00Z",
        },
      ],
    });

    vi.mocked(apiModule.getPapGoldenCases).mockResolvedValue([
      {
        caseId: "GC-01",
        title: "Nhân viên độc thân Bậc I · Berlin KiSt 9%",
        papVersion: "PAP_2026",
        taxClass: 1,
        monthlyTaxableGrossEur: 3200,
        federalStateCode: "BE",
        churchTaxIndicator: "EV",
        actualLohnsteuerEur: 355.66,
        actualSolzEur: 0,
        actualKistEur: 32.01,
        actualTotalTaxEur: 387.67,
        expectedMinLohnsteuerEur: 280,
        expectedMaxLohnsteuerEur: 430,
        passed: true,
      },
    ]);

    const user = userEvent.setup();
    const { container } = renderVi(<TaxView entities={entities} canWriteTax={true} />);

    expect(await screen.findByText("Chưa kích hoạt")).toBeTruthy();
    expect(container.textContent).not.toMatch(/F0[0-9]|F10|US-\d+/);

    await user.click(screen.getByRole("tab", { name: /Cảnh báo & Chốt kỳ/i }));
    await user.click(await screen.findByRole("button", { name: /Xác nhận bỏ qua/i }));

    await user.type(screen.getByPlaceholderText(/VD: Đã đối chiếu/i), "Quá ngắn");
    await user.click(screen.getByRole("button", { name: /Ghi nhận Override/i }));
    expect((await screen.findByRole("alert")).textContent).toMatch(/tối thiểu 10 ký tự/i);

    await user.click(screen.getByRole("button", { name: "Đóng" }));
    await user.click(screen.getByRole("tab", { name: /Truy vết & Bộ chuẩn PAP/i }));
    expect(await screen.findByText(/GC-01/)).toBeTruthy();

    await user.click(screen.getByRole("button", { name: /Xem truy vết/i }));
    await waitFor(() => {
      expect(screen.getByText("ZVE")).toBeTruthy();
    });
  });
});
