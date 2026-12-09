import { beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import { SocialInsuranceView } from "../components/social-insurance";
import { PayslipsView } from "../components/payslips";
import { I18nContext, roleTranslations } from "../lib/i18n-data";
import { NoticeContext } from "../lib/notice";
import * as apiModule from "../lib/api";

vi.mock("../lib/api", async (original) => ({
  ...(await original<typeof import("../lib/api")>()),
  getPayrollOverview: vi.fn(),
  getSocialInsuranceOverview: vi.fn(),
  calculateSocialInsurance: vi.fn(),
  createHealthInsuranceFund: vi.fn(),
  createSocialInsuranceRule: vi.fn(),
  saveInsuranceProfile: vi.fn(),
  createEmployeeDeduction: vi.fn(),
  approveEmployeeDeduction: vi.fn(),
  rejectEmployeeDeduction: vi.fn(),
  getPayslipsOverview: vi.fn(),
  calculateNetPayRun: vi.fn(),
  issuePayslipsForRun: vi.fn(),
  revisePayslipDoc: vi.fn(),
  getMyIssuedPayslips: vi.fn(),
  viewPayslipDoc: vi.fn(),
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
              "nav.socialInsurance": "Bảo hiểm xã hội & Khấu trừ",
              "sub.socialInsurance": "Phân loại đối tượng bảo hiểm, bảng tỷ lệ theo năm, tách đóng góp NV/DN và khấu trừ có căn cứ.",
              "nav.payslips": "Lương ròng & Phiếu lương",
              "sub.payslips": "Tổng hợp Gross-to-Net, phát hành Entgeltbescheinigung bất biến, nhật ký truy cập và bản điều chỉnh.",
              "nav.myPayslips": "Phiếu lương của tôi",
              "sub.myPayslips": "Tra cứu, xem chi tiết và tải xuống phiếu lương điện tử cá nhân theo từng kỳ lương.",
            };
            return map[key] ?? fallback ?? key;
          },
          roleName: (r) => roleTranslations[r].vi,
        }}
      >
        <NoticeContext.Provider value={setNotice}>{node}</NoticeContext.Provider>
      </I18nContext.Provider>,
    ),
  };
}

const sampleEntity: apiModule.LegalEntity = {
  id: "ent-1",
  version: 0,
  createdAt: "2026-01-01T00:00:00Z",
  code: "GS-01",
  name: "Gastro Süd GmbH",
  registrationNumber: "HRB 100",
  address: "Königstr. 10, 70173 Stuttgart",
  active: true,
};

const sampleRun: apiModule.PayrollRun = {
  payrollRunId: 201,
  periodId: 101,
  periodCode: "2026-10",
  legalEntityId: "ent-1",
  legalEntityName: "Gastro Süd GmbH",
  runNumber: 1,
  runType: "REGULAR",
  status: "GROSS_CALCULATED",
  totalGrossEur: 3500,
  notes: null,
  createdByUserId: "hr@atelier.local",
  createdAtUtc: "2026-10-31T12:00:00Z",
  lockedAtUtc: null,
  employeeCount: 1,
  minWageWarningCount: 0,
  openBlockerCount: 0,
};

const sampleRule: apiModule.SocialInsuranceRule = {
  ruleId: 1,
  ruleCode: "DE_SV_2026",
  ruleVersion: "SV_2026_V1",
  validYear: 2026,
  effectiveFrom: "2026-01-01",
  effectiveTo: null,
  kvGeneralRate: 0.146,
  kvReducedRate: 0.14,
  defaultKvAdditionalRate: 0.029,
  pvBaseRate: 0.036,
  pvChildlessSurchargeRate: 0.006,
  pvChildDiscountPerChild: 0.0025,
  rvRate: 0.186,
  avRate: 0.026,
  u1Rate: 0.011,
  u2Rate: 0.0024,
  insolvencyU3Rate: 0.0015,
  minijobKvEmployerFlatRate: 0.13,
  minijobRvEmployerFlatRate: 0.15,
  minijobRvEmployeeTopupRate: 0.036,
  bbgKvPvMonthlyEur: 5812.5,
  bbgRvAvMonthlyEur: 8450,
  minijobThresholdEur: 603,
  midijobUpperEur: 2000,
  midijobFactorF: 0.6683,
  sfnSvevHourlyCapEur: 25,
  validationStatus: "ACTIVE",
  sourceReference: "SGB IV / SvEV 2026",
  active: true,
};

const sampleSvOverview: apiModule.SocialInsuranceOverview = {
  funds: [
    {
      fundId: 1,
      fundCode: "TK-DE",
      fundDisplayName: "Techniker Krankenkasse (TK)",
      fundType: "STATUTORY",
      approvalStatus: "ACTIVE",
      additionalContributionRate: 0.0245,
    },
  ],
  rules: [sampleRule],
  profiles: [
    {
      insuranceProfileId: 10,
      employeeId: 2,
      employeeCode: "E-0002",
      employeeName: "Anna Müller",
      legalEntityId: "ent-1",
      fundId: 1,
      fundCode: "TK-DE",
      fundDisplayName: "Techniker Krankenkasse (TK)",
      fundAdditionalRate: 0.0245,
      validFrom: "2026-01-01",
      validTo: null,
      insuranceCategory: "REGULAR_COMPULSORY",
      pensionCategory: "SUBJECT",
      unemploymentCategory: "SUBJECT",
      careInsuranceCategory: "SUBJECT",
      verificationStatus: "VERIFIED",
      legalBasis: "Hợp đồng lao động chính thức",
      isChildlessSurcharge: true,
      eligibleChildrenCount: 0,
      kvAdditionalRateOverride: null,
      rvExemptionMinijob: false,
      notes: null,
    },
  ],
  deductions: [
    {
      deductionId: 31,
      employeeId: 2,
      employeeCode: "E-0002",
      employeeName: "Anna Müller",
      deductionCode: "ADV-01",
      deductionCategory: "ADVANCE_REPAYMENT",
      description: "Hoàn trả tạm ứng",
      legalBasis: "Biên bản tạm ứng TU-01 đã ký",
      amountEur: 120,
      maxPercentOfNet: 30,
      validFrom: "2026-10-01",
      validTo: null,
      targetPeriodId: null,
      approvalStatus: "PENDING_REVIEW",
      approvedByUserId: null,
      approvedAtUtc: null,
      rejectionReason: null,
    },
  ],
  runResult: {
    payrollRunId: 201,
    periodCode: "2026-10",
    ruleVersion: "SV_2026_V1",
    totalEmployeeSvEur: 690.5,
    totalEmployerSvEur: 745.2,
    totalTaxExemptButSvSubjectEur: 45,
    employeeSummaries: [
      {
        employeeId: 2,
        employeeCode: "E-0002",
        employeeName: "Anna Müller",
        insuranceCategory: "REGULAR_COMPULSORY",
        totalEmployeeSvEur: 690.5,
        totalEmployerSvEur: 745.2,
      },
    ],
    employeeContributions: [
      {
        id: 1,
        payrollRunId: 201,
        employeeId: 2,
        employeeCode: "E-0002",
        employeeName: "Anna Müller",
        ruleVersion: "SV_2026_V1",
        branchType: "KV",
        assessmentBaseEur: 3145,
        appliedRate: 0.08525,
        amountEur: 268.11,
        capAppliedEur: 5812.5,
        calculationNote: "KV 7.3% + 1.225%",
      },
    ],
    employerContributions: [
      {
        id: 2,
        payrollRunId: 201,
        employeeId: 2,
        employeeCode: "E-0002",
        employeeName: "Anna Müller",
        ruleVersion: "SV_2026_V1",
        branchType: "UMLAGE_U1",
        assessmentBaseEur: 3145,
        appliedRate: 0.011,
        amountEur: 34.6,
        capAppliedEur: 8450,
        calculationNote: "U1",
      },
    ],
    reconciliations: [
      {
        reconId: 5,
        payrollRunId: 201,
        employeeId: 2,
        employeeCode: "E-0002",
        employeeName: "Anna Müller",
        itemCode: "NIGHT_SFN",
        grossAmountEur: 400,
        taxExemptAmountEur: 400,
        svExemptAmountEur: 355,
        taxExemptButSvSubjectEur: 45,
        svevCapEur: 25,
        explanationVi: "Tiền miễn thuế (§ 3b EStG) vượt 25 EUR/h không đồng nghĩa miễn bảo hiểm (§ 1 SvEV).",
        explanationDe: "Steuerfrei nach § 3b EStG, über 25 EUR SV-pflichtig.",
        legalBasis: "§ 3b EStG / § 1 Abs. 1 Nr. 1 SvEV",
      },
    ],
  },
};

const samplePayslipDoc: apiModule.PayslipDoc = {
  payslipId: 901,
  resultId: 501,
  payrollRunId: 201,
  periodId: 101,
  periodCode: "2026-10",
  employeeId: 2,
  employeeCodeSnapshot: "E-0002",
  employeeNameSnapshot: "Anna Müller",
  legalEntityName: "Gastro Süd GmbH",
  payslipNumber: "EB-2026-10-E-0002-V1",
  versionNumber: 1,
  issueStatus: "ISSUED",
  taxClassSnapshot: 1,
  insuranceCategorySnapshot: "REGULAR_COMPULSORY",
  grossPayEur: 3500,
  incomeTaxEur: 380,
  employeeSvEur: 690.5,
  deductionsEur: 120,
  employerSvEur: 745.2,
  netPayEur: 2309.5,
  isImmutable: true,
  supersededByPayslipId: null,
  issuedByUserId: "hr@atelier.local",
  issuedAtUtc: "2026-10-31T18:00:00Z",
  items: [
    {
      payslipItemId: 1,
      section: "EARNING",
      itemCode: "BASE",
      labelVi: "Lương cơ bản theo hợp đồng",
      labelDe: "Grundgehalt",
      quantity: 1,
      rateEur: 3100,
      amountEur: 3100,
      taxTreatment: "TAXABLE",
      svTreatment: "SUBJECT",
    },
    {
      payslipItemId: 2,
      section: "SOCIAL_INSURANCE",
      itemCode: "KV_EE",
      labelVi: "Bảo hiểm y tế (phần nhân viên)",
      labelDe: "Krankenversicherung AN",
      quantity: 1,
      rateEur: 0.08525,
      amountEur: -268.11,
      taxTreatment: "EXEMPT",
      svTreatment: "EMPLOYEE",
    },
  ],
  revisions: [
    {
      revisionId: 1,
      payslipId: 901,
      previousPayslipId: null,
      revisionType: "INITIAL_ISSUE",
      reason: "Phát hành lần đầu kỳ 2026-10",
      actorUserId: "hr@atelier.local",
      createdAtUtc: "2026-10-31T18:00:00Z",
    },
  ],
};

describe("SocialInsuranceView & PayslipsView", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(apiModule.getPayrollOverview).mockResolvedValue({
      periods: [],
      runs: [sampleRun],
      earningTypes: [],
      employeeEarnings: [],
      costCenters: [],
      employees: [
        {
          employeeId: 2,
          employeeCode: "E-0002",
          displayName: "Anna Müller",
          legalEntityId: "ent-1",
          contractType: "UNLIMITED",
          payType: "MONTHLY",
        },
      ],
    });
    vi.mocked(apiModule.getSocialInsuranceOverview).mockResolvedValue(sampleSvOverview);
    vi.mocked(apiModule.calculateSocialInsurance).mockResolvedValue(sampleSvOverview.runResult as apiModule.SvRunResult);
    vi.mocked(apiModule.approveEmployeeDeduction).mockResolvedValue({
      ...sampleSvOverview.deductions[0],
      approvalStatus: "APPROVED",
    });

    vi.mocked(apiModule.getPayslipsOverview).mockResolvedValue({
      netResults: [
        {
          netResultId: 501,
          payrollRunId: 201,
          periodId: 101,
          periodCode: "2026-10",
          employeeId: 2,
          employeeCode: "E-0002",
          employeeName: "Anna Müller",
          grossPayEur: 3500,
          incomeTaxEur: 380,
          employeeSvEur: 690.5,
          approvedDeductionsEur: 120,
          employerSvEur: 745.2,
          netPayEur: 2309.5,
          totalEmployerCostEur: 4245.2,
          balanceVarianceEur: 0,
          isBalanced: true,
          anomalyFlag: "OK",
          anomalyNotes: null,
          calculatedAtUtc: "2026-10-31T17:00:00Z",
        },
      ],
      payslips: [samplePayslipDoc],
      accessLogs: [
        {
          accessLogId: 77,
          payslipId: 901,
          employeeId: 2,
          employeeName: "Anna Müller",
          actorUserId: "employee@atelier.local",
          actionType: "VIEW",
          ipAddress: "127.0.0.1",
          accessedAtUtc: "2026-10-31T19:00:00Z",
        },
      ],
      payslipNotifications: [
        {
          notificationId: 88,
          recipientEmployeeId: 2,
          employeeName: "Anna Müller",
          notificationType: "PAYSLIP_PUBLISHED",
          title: "Phiếu lương kỳ 2026-10 đã sẵn sàng",
          message: "Bạn có phiếu lương điện tử mới cho kỳ 2026-10. Vui lòng đăng nhập cổng nhân viên để xem chi tiết.",
          status: "UNREAD",
          containsSensitiveAmount: false,
          createdAtUtc: "2026-10-31T18:01:00Z",
        },
      ],
    });
    vi.mocked(apiModule.getMyIssuedPayslips).mockResolvedValue([samplePayslipDoc]);
    vi.mocked(apiModule.viewPayslipDoc).mockResolvedValue(samplePayslipDoc);
  });

  it("renders separated employee/employer SV contributions, § 1 SvEV reconciliation, rules catalog and inline deduction approval", async () => {
    const user = userEvent.setup();
    renderVi(<SocialInsuranceView entities={[sampleEntity]} canWrite />);

    await waitFor(() => {
      expect(screen.getByText("Anna Müller")).toBeTruthy();
      expect(screen.getByText("Techniker Krankenkasse (TK)")).toBeTruthy();
    });

    // Trigger SV calculation
    await user.click(screen.getByRole("button", { name: /Tính bảo hiểm xã hội/i }));
    await waitFor(() => expect(apiModule.calculateSocialInsurance).toHaveBeenCalledWith(201, "SV_2026_V1"));

    // Switch to Đóng góp NV / Doanh nghiệp tab
    await user.click(screen.getByRole("tab", { name: /Đóng góp NV \/ Doanh nghiệp/i }));
    expect(screen.getByText("KV")).toBeTruthy();
    expect(screen.getByText(/268,11/)).toBeTruthy();
    expect(screen.getByText("UMLAGE_U1")).toBeTruthy();

    // Switch to Phân biệt Thuế / BHXH (§ 3b EStG vs § 1 SvEV) tab
    await user.click(screen.getByRole("tab", { name: /Phân biệt Thuế \/ BHXH/i }));
    expect(screen.getByText(/không đồng nghĩa miễn bảo hiểm/i)).toBeTruthy();
    expect(screen.getByText(/§ 3b EStG \/ § 1 Abs\. 1 Nr\. 1 SvEV/i)).toBeTruthy();

    // Switch to Bảng tỷ lệ & Trần theo năm tab
    await user.click(screen.getByRole("tab", { name: /Bảng tỷ lệ & Trần theo năm/i }));
    expect(screen.getAllByText(/SV_2026_V1/).length).toBeGreaterThanOrEqual(2);

    // Switch to Khấu trừ có căn cứ tab and test inline 2-step approval
    await user.click(screen.getByRole("tab", { name: /Khấu trừ có căn cứ/i }));
    expect(screen.getByText("Biên bản tạm ứng TU-01 đã ký")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: /^Duyệt$/i }));
    await user.click(screen.getByRole("button", { name: /Xác nhận duyệt/i }));
    await waitFor(() => expect(apiModule.approveEmployeeDeduction).toHaveBeenCalledWith(31));

    // Verify no leaked internal spec IDs in visible UI
    expect(document.body.textContent).not.toMatch(/\b(F0[0-9]|F1[0-2]|US-\d{2,3})\b/);
  });

  it("renders manager Net-to-Payslip dashboard with privacy-verified notifications & access logs, and private employee portal", async () => {
    const user = userEvent.setup();
    const { unmount } = renderVi(<PayslipsView entities={[sampleEntity]} canManage canWrite />);

    await waitFor(() => {
      expect(screen.getByText("Anna Müller")).toBeTruthy();
      expect(screen.getByText(/Cân bằng chuẩn/i)).toBeTruthy();
    });

    // Switch to Phiếu lương & Phiên bản tab and inspect Entgeltbescheinigung
    await user.click(screen.getByRole("tab", { name: /Phiếu lương & Phiên bản/i }));
    expect(screen.getByText("EB-2026-10-E-0002-V1")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: /^Xem$/i }));
    await waitFor(() => expect(apiModule.viewPayslipDoc).toHaveBeenCalledWith(901));
    expect(screen.getByText(/Lương cơ bản theo hợp đồng/i)).toBeTruthy();
    await user.click(screen.getByRole("button", { name: /^Đóng$/i }));

    // Notifications tab shows privacy-safe content without EUR amounts
    await user.click(screen.getByRole("tab", { name: /Thông báo bảo mật/i }));
    expect(screen.getByText(/An toàn \(không chứa số tiền\)/i)).toBeTruthy();

    // Access logs tab shows VIEW/DOWNLOAD audit trail
    await user.click(screen.getByRole("tab", { name: /Nhật ký truy cập nhạy cảm/i }));
    expect(screen.getByText("employee@atelier.local")).toBeTruthy();

    unmount();

    // Also test Private Employee Portal mode (canManage = false)
    renderVi(<PayslipsView entities={[sampleEntity]} canManage={false} canWrite={false} />);
    await waitFor(() => expect(apiModule.getMyIssuedPayslips).toHaveBeenCalled());
    expect(screen.getByRole("heading", { name: "Phiếu lương của tôi" })).toBeTruthy();
  });
});
