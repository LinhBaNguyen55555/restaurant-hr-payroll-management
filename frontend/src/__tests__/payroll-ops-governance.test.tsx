import { beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import { AttendanceDashboardView } from "../components/attendance-dashboard";
import { PayrollOpsView } from "../components/payroll-ops";
import { GovernanceView } from "../components/governance";
import { I18nContext, roleTranslations } from "../lib/i18n-data";
import { NoticeContext } from "../lib/notice";
import * as apiModule from "../lib/api";

vi.mock("../lib/api", async (original) => ({
  ...(await original<typeof import("../lib/api")>()),
  getAttendanceDashboard: vi.fn(),
  getPayrollOverview: vi.fn(),
  getPayrollOpsOverview: vi.fn(),
  validatePayrollRunForClose: vi.fn(),
  approvePayrollRunOp: vi.fn(),
  lockPayrollRunOp: vi.fn(),
  exportPayrollRunOp: vi.fn(),
  approvePaymentBatch: vi.fn(),
  resubmitStatutory: vi.fn(),
  getGovernanceOverview: vi.fn(),
  approveRuleSet: vi.fn(),
  reviewPrivacyRequest: vi.fn(),
  executeRetentionEvaluation: vi.fn(),
  retryIntegrationIncident: vi.fn(),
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
              "nav.attendanceDashboard": "Tổng hợp giờ công & phụ cấp",
              "sub.attendanceDashboard": "Thống kê giờ công đã duyệt, ngoại lệ còn mở và phụ cấp SFN theo vai trò phụ trách.",
              "nav.payrollOps": "Kỳ lương, SEPA & Khai báo",
              "sub.payrollOps": "Kiểm tra điều kiện khóa kỳ, vòng đời duyệt, điều chỉnh kỳ cũ, SEPA và khai báo pháp định.",
              "nav.governance": "Cấu hình, Dữ liệu & Kiểm toán",
              "sub.governance": "Phiên bản quy tắc, nhật ký kiểm toán bất biến, bảo vệ dữ liệu, lưu trữ và giám sát tích hợp.",
              "nav.myPrivacy": "Quyền dữ liệu cá nhân",
              "sub.myPrivacy": "Gửi và theo dõi yêu cầu truy cập, chỉnh sửa hoặc xóa dữ liệu cá nhân theo luật định.",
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

const entity: apiModule.LegalEntity = {
  id: "ent-1",
  version: 0,
  createdAt: "2026-01-01T00:00:00Z",
  code: "GS-01",
  name: "Gastro Süd GmbH",
  registrationNumber: "HRB 100",
  address: "Königstr. 10, Stuttgart",
  active: true,
};

const branch: apiModule.Branch = {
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
};

describe("Payroll Operations, Attendance Dashboard & Governance Views", () => {
  beforeEach(() => {
    vi.clearAllMocks();

    vi.mocked(apiModule.getAttendanceDashboard).mockResolvedValue({
      scopeRole: "HR_CHAIN",
      fromDate: "2026-12-01",
      toDate: "2026-12-09",
      totalApprovedMinutes: 960,
      totalPendingUnapprovedMinutes: 120,
      totalExceptionTimesheets: 1,
      totalOpenExceptions: 1,
      totalNightMinutes: 180,
      totalSundayMinutes: 60,
      totalHolidayMinutes: 0,
      totalAllowanceEur: 82.5,
      readyForPayroll: false,
      branches: [
        {
          branchId: "br-1",
          branchName: "Demo Stuttgart Mitte",
          approvedMinutes: 960,
          pendingUnapprovedMinutes: 120,
          exceptionTimesheetCount: 1,
          openExceptionsCount: 1,
          allowanceTotalEur: 82.5,
          readyForPayroll: false,
        },
      ],
      employees: [
        {
          employeeId: 2,
          employeeCode: "E-0002",
          employeeName: "Anna Müller",
          branchId: "br-1",
          branchName: "Demo Stuttgart Mitte",
          approvedMinutes: 960,
          pendingUnapprovedMinutes: 120,
          exceptionTimesheetCount: 1,
          nightMinutes: 180,
          sundayMinutes: 60,
          holidayMinutes: 0,
          allowanceTotalEur: 82.5,
        },
      ],
    });

    vi.mocked(apiModule.getPayrollOverview).mockResolvedValue({
      periods: [
        {
          periodId: 101,
          legalEntityId: "ent-1",
          legalEntityName: "Gastro Süd GmbH",
          periodCode: "2026-11",
          periodStart: "2026-11-01",
          periodEnd: "2026-11-30",
          paymentDueDate: "2026-12-05",
          status: "OPEN",
        },
      ],
      runs: [],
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

    vi.mocked(apiModule.getPayrollOpsOverview).mockResolvedValue({
      runs: [
        {
          payrollRunId: 501,
          periodId: 101,
          periodCode: "2026-11",
          legalEntityId: "ent-1",
          legalEntityName: "Gastro Süd GmbH",
          runNumber: 1,
          runType: "REGULAR",
          status: "APPROVED",
          totalGrossEur: 3500,
          totalNetPayEur: 2400,
          totalEmployerCostEur: 4200,
          openBlockerCount: 0,
          warningCount: 0,
          inputSnapshotJson: '{"scopedEmployeeCount":1}',
          ruleVersionsJson: '{"papVersion":"PAP_2026_V1"}',
          validatedByUserId: "payroll@atelier.local",
          validatedAtUtc: "2026-11-30T14:00:00Z",
          approvedByUserId: "payroll@atelier.local",
          approvedAtUtc: "2026-11-30T15:00:00Z",
          lockedAtUtc: null,
          exportedByUserId: null,
          exportedAtUtc: null,
        },
      ],
      selectedRunId: 501,
      validations: [],
      adjustments: [
        {
          payrollAdjustmentId: 81,
          employeeId: 2,
          employeeCode: "E-0002",
          employeeName: "Anna Müller",
          sourcePeriodId: 100,
          sourcePeriodCode: "2026-10",
          targetPeriodId: 101,
          targetPeriodCode: "2026-11",
          sourceRunId: 500,
          adjustmentType: "RETRO_CORRECTION",
          reason: "Bổ sung phụ cấp đêm tháng 10 đã duyệt muộn",
          originalGrossEur: 3200,
          recalculatedGrossEur: 3350,
          originalNetEur: 2150,
          recalculatedNetEur: 2245,
          adjustmentAmountEur: 150,
          netVarianceEur: 95,
          status: "PENDING_REVIEW",
          requestedByUserId: "payroll@atelier.local",
          approvedByActorId: null,
          approvedAtUtc: null,
          rejectedReason: null,
          createdAtUtc: "2026-11-30T16:00:00Z",
        },
      ],
      paymentBatches: [
        {
          paymentBatchId: 91,
          payrollRunId: 501,
          legalEntityId: "ent-1",
          periodCode: "2026-11",
          batchReference: "SEPA-202611-R1",
          status: "PENDING_FINANCE_APPROVAL",
          totalAmountEur: 2400,
          instructionCount: 1,
          bankChannel: "SEPA_EBICS_DE",
          preparedByUserId: "payroll@atelier.local",
          approvedByUserId: null,
          approvedAtUtc: null,
          exportedByUserId: null,
          exportedAtUtc: null,
          sepaXmlChecksum: null,
          rejectionReason: null,
          createdAtUtc: "2026-11-30T17:00:00Z",
          instructions: [],
        },
      ],
      closeReports: [
        {
          reportId: 61,
          payrollRunId: 501,
          legalEntityId: "ent-1",
          periodId: 101,
          periodCode: "2026-11",
          totalGrossEur: 3500,
          totalIncomeTaxEur: 400,
          totalEmployeeSvEur: 700,
          totalApprovedDeductionsEur: 0,
          totalNetPayEur: 2400,
          totalEmployerSvEur: 700,
          totalEmployerCostEur: 4200,
          payableTaxFinanzamtEur: 400,
          payableSvTotalEur: 1400,
          journalVarianceEur: 0,
          isBalanced: true,
          reportStatus: "FINAL",
          reconciliationJson: "{}",
          generatedByUserId: "payroll@atelier.local",
          generatedAtUtc: "2026-11-30T18:00:00Z",
        },
      ],
      statutorySubmissions: [
        {
          submissionId: 71,
          payrollRunId: 501,
          submissionKind: "LOHNSTEUER_ANMELDUNG",
          externalReference: null,
          status: "REJECTED",
          channel: "ELSTER_ERIC_SANDBOX",
          responseSummary: "ERR_ERIC_4012",
          legalEntityId: "ent-1",
          periodCode: "2026-11",
          requestPayloadJson: "{}",
          responsePayloadJson: "{}",
          rejectionCode: "ERR_ERIC_4012",
          rejectionReason: "Lỗi chứng thư ELSTER tạm thời",
          attemptCount: 1,
          lastAttemptByUserId: "payroll@atelier.local",
          lastAttemptAtUtc: "2026-11-30T18:30:00Z",
          createdAtUtc: "2026-11-30T18:30:00Z",
        },
      ],
      bankAccounts: [
        {
          employeeId: 2,
          employeeCode: "E-0002",
          displayName: "Anna Müller",
          ibanMasked: "DE89 •••• •••• 3000",
          bic: "COBADEFFXXX",
          hasIban: true,
        },
      ],
      canWritePayroll: true,
      canApproveFinance: true,
      canExportPayroll: true,
      canSubmitStatutory: true,
    });

    vi.mocked(apiModule.lockPayrollRunOp).mockResolvedValue({
      reportId: 61,
      payrollRunId: 501,
      legalEntityId: "ent-1",
      periodId: 101,
      periodCode: "2026-11",
      totalGrossEur: 3500,
      totalIncomeTaxEur: 400,
      totalEmployeeSvEur: 700,
      totalApprovedDeductionsEur: 0,
      totalNetPayEur: 2400,
      totalEmployerSvEur: 700,
      totalEmployerCostEur: 4200,
      payableTaxFinanzamtEur: 400,
      payableSvTotalEur: 1400,
      journalVarianceEur: 0,
      isBalanced: true,
      reportStatus: "FINAL",
      reconciliationJson: "{}",
      generatedByUserId: "payroll@atelier.local",
      generatedAtUtc: "2026-11-30T18:00:00Z",
    });

    vi.mocked(apiModule.approvePaymentBatch).mockResolvedValue({} as apiModule.PaymentBatch);
    vi.mocked(apiModule.resubmitStatutory).mockResolvedValue({} as apiModule.StatutorySubmission);

    vi.mocked(apiModule.getGovernanceOverview).mockResolvedValue({
      ruleSets: [
        {
          ruleSetId: 1,
          ruleSetCode: "DE_PAYROLL_2026_V1",
          ruleCategory: "INCOME_TAX",
          effectiveFrom: "2026-01-01",
          effectiveTo: null,
          engineVersion: "PAP_2026_V1",
          validationStatus: "APPROVED_ACTIVE",
          sourceReference: "BMF Programmablaufplan 2026",
          versionNumber: 1,
          approvedByUserId: "system",
          approvedAtUtc: "2026-01-01T00:00:00Z",
          notes: null,
        },
      ],
      allowancePolicies: [],
      auditLogs: [
        {
          auditId: 401,
          actorEmail: "finance@atelier.local",
          actorRole: "FINANCE_APPROVER",
          moduleCategory: "PAYROLL",
          entityName: "payment_batches",
          entityIdentifier: "91",
          actionName: "SEPA_BATCH_APPROVED",
          legalEntityId: "ent-1",
          summaryVi: "Duyệt chi tài chính phê duyệt độc lập lô SEPA",
          summaryDe: "SEPA-Lauf freigegeben",
          oldValueJson: null,
          newValueJson: null,
          occurredAtUtc: "2026-11-30T18:00:00Z",
        },
      ],
      canViewAudit: true,
      privacyRequests: [
        {
          requestId: 15,
          employeeId: 2,
          employeeCode: "E-0002",
          employeeName: "Anna Müller",
          requestType: "ERASURE",
          dataCategory: "PAYROLL_TAX",
          subjectReason: "Đề nghị xóa hồ sơ bảng lương",
          status: "SUBMITTED",
          statutoryHoldReason: null,
          dpoDecisionNotes: null,
          exportedPackageJson: null,
          reviewedByUserId: null,
          requestedAtUtc: "2026-12-01T09:00:00Z",
          reviewedAtUtc: null,
        },
      ],
      canManagePrivacy: true,
      retentionPolicies: [
        {
          retentionPolicyId: 2,
          recordCategory: "PAYROLL",
          retentionMonths: 120,
          legalBasisReference: "§ 147 AO / § 41 EStG",
          approvalStatus: "APPROVED",
          deletionMethod: "ARCHIVE_THEN_ANONYMIZE",
          legalHoldActive: true,
          legalHoldReason: "Thanh tra thuế kỳ 2026",
          pseudonymizeAfterMonths: 120,
          lastReviewedByUserId: "dpo@atelier.local",
          lastReviewedAtUtc: "2026-12-01T08:00:00Z",
        },
      ],
      retentionLogs: [],
      canManageRetention: true,
      localizationResources: [
        {
          resourceId: 1,
          resourceKey: "locale.primary",
          category: "LOCALE_CONFIG",
          labelDe: "Deutsch (Deutschland) · DD.MM.YYYY · 24h",
          labelVi: "Tiếng Đức chuẩn Đức · DD.MM.YYYY · 24h",
          dateFormatPattern: "DD.MM.YYYY",
          timeFormatPattern: "24h (HH:mm)",
          decimalSeparator: ",",
          currencyCode: "EUR",
          updatedByUserId: "system",
          updatedAtUtc: "2026-12-01T00:00:00Z",
        },
      ],
      canManageConfig: true,
      integrations: {
        channels: [
          {
            channel: "ELSTER",
            labelVi: "Khai báo thuế ELSTER",
            labelDe: "ELSTER",
            mode: "SANDBOX_CONTROLLED",
            healthy: false,
            detailVi: "Có hồ sơ khai báo bị từ chối cần kiểm tra và gửi lại",
          },
        ],
        importJobs: [],
        importErrors: [],
        incidents: [
          {
            incidentId: 99,
            channel: "ELSTER",
            severity: "CRITICAL",
            idempotencyKey: "SUB-71-ATT1",
            summaryVi: "Khai báo LOHNSTEUER_ANMELDUNG bị từ chối",
            summaryDe: "ELSTER Ablehnung",
            technicalDetail: "{}",
            status: "OPEN",
            retryCount: 0,
            resolvedByUserId: null,
            createdAtUtc: "2026-12-01T10:00:00Z",
            resolvedAtUtc: null,
          },
        ],
        idempotencyKeysProcessed: 12,
        elstamEventsCount: 4,
        statutorySubmissionsCount: 1,
      },
      canManageIntegrations: true,
      dataClassificationMatrix: [],
    });

    vi.mocked(apiModule.retryIntegrationIncident).mockResolvedValue({} as apiModule.IntegrationIncident);
  });

  it("renders role-scoped attendance dashboard distinguishing approved hours from open exceptions", async () => {
    renderVi(<AttendanceDashboardView entities={[entity]} branches={[branch]} />);
    await waitFor(() => expect(screen.getByText("Anna Müller")).toBeTruthy());
    expect(screen.getByText(/Còn công chưa duyệt \/ ngoại lệ mở/i)).toBeTruthy();
    expect(screen.getAllByText("16h 00m").length).toBeGreaterThanOrEqual(2);
    expect(screen.getAllByText(/2h 00m/).length).toBeGreaterThanOrEqual(2);
    expect(document.body.textContent).not.toMatch(/\b(F1[0-4]|F0[0-9]|US-\d{2,3})\b/);
  });

  it("supports inline payroll run locking, retro adjustment view, independent Finance SEPA approval & statutory resubmission", async () => {
    const user = userEvent.setup();
    renderVi(<PayrollOpsView entities={[entity]} />);

    await waitFor(() => expect(screen.getByRole("button", { name: /Khóa chốt kỳ & Lập đối soát/i })).toBeTruthy());

    // Inline 2-step lock confirm without window.confirm
    await user.click(screen.getByRole("button", { name: /Khóa chốt kỳ & Lập đối soát/i }));
    await user.click(screen.getByRole("button", { name: /Xác nhận khóa/i }));
    await waitFor(() => expect(apiModule.lockPayrollRunOp).toHaveBeenCalledWith(501));

    // Adjustments tab
    await user.click(screen.getByRole("tab", { name: /Điều chỉnh kỳ cũ/i }));
    expect(screen.getByText(/Bổ sung phụ cấp đêm tháng 10/i)).toBeTruthy();

    // SEPA Batch independent approval
    await user.click(screen.getByRole("tab", { name: /Thanh toán SEPA/i }));
    expect(screen.getByText("SEPA-202611-R1")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: /^Duyệt chi$/i }));
    await user.click(screen.getByRole("button", { name: /Xác nhận chi trả/i }));
    await waitFor(() => expect(apiModule.approvePaymentBatch).toHaveBeenCalledWith(91));

    // Closing Reconciliation
    await user.click(screen.getByRole("tab", { name: /Đối soát kế toán/i }));
    expect(screen.getAllByText(/0,00/).length).toBeGreaterThanOrEqual(1);

    // Statutory resubmission
    await user.click(screen.getByRole("tab", { name: /Khai báo pháp định/i }));
    await user.click(screen.getByRole("button", { name: /Gửi lại có kiểm soát/i }));
    await waitFor(() => expect(apiModule.resubmitStatutory).toHaveBeenCalledWith(71, false));
  });

  it("renders Governance tabs for Admin/DPO/Auditor and Privacy Portal mode for Employee", async () => {
    const user = userEvent.setup();
    const { unmount } = renderVi(<GovernanceView entities={[entity]} selfEmployeeId={2} hasAdminAccess />);

    await waitFor(() => expect(screen.getByText("DE_PAYROLL_2026_V1")).toBeTruthy());

    // Audit Log tab
    await user.click(screen.getByRole("tab", { name: /Nhật ký kiểm toán/i }));
    expect(screen.getByText(/SEPA_BATCH_APPROVED/i)).toBeTruthy();

    // Privacy DPO Review tab
    await user.click(screen.getByRole("tab", { name: /Bảo vệ dữ liệu & DSGVO/i }));
    expect(screen.getByText(/Đề nghị xóa hồ sơ bảng lương/i)).toBeTruthy();

    // Retention & Legal Hold tab
    await user.click(screen.getByRole("tab", { name: /Lưu trữ & Legal Hold/i }));
    expect(screen.getByText(/Thanh tra thuế kỳ 2026/i)).toBeTruthy();

    // German Localization tab
    await user.click(screen.getByRole("tab", { name: /Bản địa hóa Đức/i }));
    expect(screen.getByText("locale.primary")).toBeTruthy();

    // Integration Incidents tab + retry
    await user.click(screen.getByRole("tab", { name: /Giám sát tích hợp & Sự cố/i }));
    await user.click(screen.getByRole("button", { name: /Thử lại/i }));
    await waitFor(() => expect(apiModule.retryIntegrationIncident).toHaveBeenCalledWith(99));

    unmount();

    // Restricted Employee view renders only personal privacy requests without admin audit tabs
    renderVi(<GovernanceView entities={[entity]} selfEmployeeId={2} hasAdminAccess={false} />);
    await waitFor(() => expect(screen.getByRole("button", { name: /Gửi yêu cầu quyền dữ liệu/i })).toBeTruthy());
    expect(screen.getByText(/Đề nghị xóa hồ sơ bảng lương/i)).toBeTruthy();
    expect(screen.queryByRole("tab", { name: /Nhật ký kiểm toán/i })).toBeNull();
    expect(document.body.textContent).not.toMatch(/\b(F1[0-4]|F0[0-9]|US-\d{2,3})\b/);
  });
});
