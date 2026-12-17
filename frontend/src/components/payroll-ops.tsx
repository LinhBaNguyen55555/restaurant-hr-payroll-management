import { useEffect, useState } from "react";
import {
  AlertTriangle,
  Building2,
  CheckCircle2,
  CreditCard,
  Download,
  FileCheck2,
  FileSpreadsheet,
  History,
  Landmark,
  Lock,
  Plus,
  RefreshCw,
  Send,
  ShieldCheck,
  XCircle,
} from "lucide-react";
import {
  approvePaymentBatch,
  approvePayrollRunOp,
  approveRetroAdjustment,
  createAndSubmitStatutory,
  createRetroAdjustment,
  dateTimeDE,
  exportPayrollRunOp,
  generateCloseReport,
  getCloseReportDocUrl,
  getPayrollOverview,
  getPayrollOpsOverview,
  getSepaXmlUrl,
  lockPayrollRunOp,
  preparePaymentBatch,
  rejectPaymentBatch,
  rejectRetroAdjustment,
  resubmitStatutory,
  updateEmployeeBankAccount,
  validatePayrollRunForClose,
  type LegalEntity,
  type PaymentBatch,
  type PayrollEmployeeOption,
  type PayrollOpsOverview,
  type PayrollPeriod,
  type StatutorySubmission,
} from "../lib/api";
import { findFormValidationError } from "../lib/form-validation";
import { useI18n } from "../lib/i18n-data";
import { useNotice } from "../lib/notice";
import { Modal } from "./experience";
import {
  EmptyPanel,
  FilterToolbar,
  KpiCard,
  KpiStrip,
  ModalAlert,
  PageHeroBar,
  SegmentedTabs,
  StatusBadge,
} from "./ui/ops-primitives";

type OpsTab = "lifecycle" | "adjustments" | "sepa" | "closing" | "statutory";

const eurFmt = (v: number | null | undefined, vi: boolean) =>
  new Intl.NumberFormat(vi ? "vi-VN" : "de-DE", {
    style: "currency",
    currency: "EUR",
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(Number(v ?? 0));

export function PayrollOpsView({
  entities,
}: {
  entities: LegalEntity[];
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const setNotice = useNotice();

  const [selectedEntityId, setSelectedEntityId] = useState(entities[0]?.id ?? "");
  const [selectedRunId, setSelectedRunId] = useState<number | null>(null);
  const [activeTab, setActiveTab] = useState<OpsTab>("lifecycle");
  const [overview, setOverview] = useState<PayrollOpsOverview | null>(null);
  const [periods, setPeriods] = useState<PayrollPeriod[]>([]);
  const [employees, setEmployees] = useState<PayrollEmployeeOption[]>([]);
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  // Confirmations (no window.confirm!)
  const [confirmLockRunId, setConfirmLockRunId] = useState<number | null>(null);
  const [confirmApproveBatchId, setConfirmApproveBatchId] = useState<number | null>(null);

  // Modals
  const [showAdjModal, setShowAdjModal] = useState(false);
  const [adjEmpId, setAdjEmpId] = useState<number>(0);
  const [adjTargetPeriodId, setAdjTargetPeriodId] = useState<number>(0);
  const [adjType, setAdjType] = useState("RETRO_CORRECTION");
  const [adjRecalcGross, setAdjRecalcGross] = useState("");
  const [adjRecalcNet, setAdjRecalcNet] = useState("");
  const [adjReason, setAdjReason] = useState("");

  const [showSepaModal, setShowSepaModal] = useState(false);
  const [bankChannel, setBankChannel] = useState("SEPA_EBICS_DE");

  const [bankModalEmpId, setBankModalEmpId] = useState<number | null>(null);
  const [ibanInput, setIbanInput] = useState("DE89370400440532013000");
  const [bicInput, setBicInput] = useState("COBADEFFXXX");

  const [rejectBatchTarget, setRejectBatchTarget] = useState<PaymentBatch | null>(null);
  const [rejectAdjId, setRejectAdjId] = useState<number | null>(null);
  const [rejectReason, setRejectReason] = useState("");

  const [showSubModal, setShowSubModal] = useState(false);
  const [subKind, setSubKind] = useState("LOHNSTEUER_ANMELDUNG");
  const [subChannel, setSubChannel] = useState("ELSTER_ERIC_SANDBOX");
  const [simulateRej, setSimulateRej] = useState(false);

  const effectiveEntityId = selectedEntityId || entities[0]?.id || "";

  async function refreshAll(preferredRunId?: number | null) {
    setLoading(true);
    try {
      const [opsData, payrollData] = await Promise.all([
        getPayrollOpsOverview(effectiveEntityId || undefined, preferredRunId ?? selectedRunId ?? undefined),
        getPayrollOverview(effectiveEntityId || undefined),
      ]);
      setOverview(opsData);
      setPeriods(payrollData.periods);
      setEmployees(payrollData.employees);
      const nextRunId = preferredRunId ?? selectedRunId ?? opsData.selectedRunId ?? opsData.runs[0]?.payrollRunId ?? null;
      setSelectedRunId(nextRunId);
      if (payrollData.employees.length > 0 && !adjEmpId) setAdjEmpId(payrollData.employees[0].employeeId);
      if (payrollData.periods.length > 0 && !adjTargetPeriodId) setAdjTargetPeriodId(payrollData.periods[0].periodId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void refreshAll();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [effectiveEntityId]);

  const currentRun = overview?.runs.find((r) => r.payrollRunId === selectedRunId) ?? overview?.runs[0] ?? null;

  async function handleValidate() {
    if (!currentRun) return;
    setBusy(true);
    try {
      const res = await validatePayrollRunForClose(currentRun.payrollRunId);
      setNotice(
        res.canClose
          ? (vi ? "Đã kiểm tra hợp lệ 100%, đợt lương sẵn sàng phê duyệt." : "Entgeltlauf erfolgreich validiert.")
          : (vi ? `Phát hiện ${res.blockerCount} lỗi chặn khóa kỳ. Vui lòng xử lý.` : `${res.blockerCount} Blocker gefunden.`),
      );
      await refreshAll(currentRun.payrollRunId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleApproveRun() {
    if (!currentRun) return;
    setBusy(true);
    try {
      await approvePayrollRunOp(currentRun.payrollRunId);
      setNotice(vi ? "Đã phê duyệt đợt chạy bảng lương." : "Entgeltlauf freigegeben.");
      await refreshAll(currentRun.payrollRunId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleLockRun(runId: number) {
    setBusy(true);
    try {
      await lockPayrollRunOp(runId);
      setConfirmLockRunId(null);
      setNotice(vi ? "Đã khóa chốt kỳ lương và lập chứng từ đối soát kế toán." : "Periode gesperrt & Abschluss erstellt.");
      await refreshAll(runId);
    } catch (e) {
      setConfirmLockRunId(null);
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleExportRun() {
    if (!currentRun) return;
    setBusy(true);
    try {
      await exportPayrollRunOp(currentRun.payrollRunId);
      setNotice(vi ? "Đã chuyển đợt lương sang trạng thái Đã xuất chứng từ." : "Entgeltlauf exportiert.");
      await refreshAll(currentRun.payrollRunId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleCreateAdj(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!currentRun) return;
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    setBusy(true);
    setFormError(null);
    try {
      await createRetroAdjustment({
        sourceRunId: currentRun.payrollRunId,
        targetPeriodId: adjTargetPeriodId,
        employeeId: adjEmpId,
        adjustmentType: adjType,
        recalculatedGrossEur: adjRecalcGross ? Number(adjRecalcGross) : undefined,
        recalculatedNetEur: adjRecalcNet ? Number(adjRecalcNet) : undefined,
        reason: adjReason.trim(),
      });
      setShowAdjModal(false);
      setAdjReason("");
      setNotice(vi ? "Đã tạo phiếu điều chỉnh kỳ cũ và tính chênh lệch." : "Nachberechnung erstellt.");
      await refreshAll(currentRun.payrollRunId);
    } catch (e2) {
      setFormError((e2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handlePrepareBatch(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!currentRun) return;
    setBusy(true);
    setFormError(null);
    try {
      const b = await preparePaymentBatch(currentRun.payrollRunId, bankChannel);
      setShowSepaModal(false);
      setNotice(
        b.status === "DRAFT_BLOCKED"
          ? (vi ? `Đã tạo lô ${b.batchReference} nhưng bị chặn do còn nhân viên thiếu IBAN.` : "Zahlungslauf erstellt (Fehlende IBAN).")
          : (vi ? `Đã tạo lô chi trả SEPA ${b.batchReference} chờ Duyệt chi tài chính phê duyệt.` : "SEPA-Lauf zur Finanzfreigabe bereit."),
      );
      await refreshAll(currentRun.payrollRunId);
    } catch (e2) {
      setFormError((e2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleSaveBank(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!bankModalEmpId) return;
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    setBusy(true);
    setFormError(null);
    try {
      await updateEmployeeBankAccount(bankModalEmpId, ibanInput, bicInput);
      setBankModalEmpId(null);
      setNotice(vi ? "Đã cập nhật IBAN chi trả SEPA." : "IBAN gespeichert.");
      await refreshAll(currentRun?.payrollRunId);
    } catch (e2) {
      setFormError((e2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleSubmitStatutory(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!currentRun) return;
    setBusy(true);
    setFormError(null);
    try {
      const s = await createAndSubmitStatutory({
        payrollRunId: currentRun.payrollRunId,
        submissionKind: subKind,
        channel: subChannel,
        simulateRejection: simulateRej,
      });
      setShowSubModal(false);
      setNotice(
        s.status === "ACCEPTED"
          ? (vi ? `Đã gửi thành công ${s.submissionKind} (${s.externalReference}).` : "Meldung akzeptiert.")
          : (vi ? `Khai báo bị từ chối (${s.rejectionCode}) và đã ghi log sự cố.` : "Meldung abgelehnt."),
      );
      await refreshAll(currentRun.payrollRunId);
    } catch (e2) {
      setFormError((e2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const runBadge = (status: string) => {
    switch (status) {
      case "VALIDATED": return <StatusBadge tone="info" icon={ShieldCheck}>{vi ? "Đã kiểm tra hợp lệ" : "Validiert"}</StatusBadge>;
      case "APPROVED": return <StatusBadge tone="success" icon={CheckCircle2}>{vi ? "Đã phê duyệt" : "Freigegeben"}</StatusBadge>;
      case "LOCKED": return <StatusBadge tone="brand" icon={Lock}>{vi ? "Đã khóa chốt" : "Gesperrt"}</StatusBadge>;
      case "EXPORTED": return <StatusBadge tone="success" icon={FileCheck2}>{vi ? "Đã xuất chứng từ" : "Exportiert"}</StatusBadge>;
      default: return <StatusBadge tone="warn">{status}</StatusBadge>;
    }
  };

  const batchBadge = (status: string) => {
    switch (status) {
      case "FINANCE_APPROVED": return <StatusBadge tone="success" icon={CheckCircle2}>{vi ? "Tài chính đã duyệt" : "Freigegeben"}</StatusBadge>;
      case "EXPORTED": return <StatusBadge tone="brand" icon={Download}>{vi ? "Đã xuất SEPA XML" : "Exportiert"}</StatusBadge>;
      case "PENDING_FINANCE_APPROVAL": return <StatusBadge tone="warn">{vi ? "Chờ Duyệt chi tài chính" : "Offen (Finanzfreigabe)"}</StatusBadge>;
      case "REJECTED":
      case "DRAFT_BLOCKED": return <StatusBadge tone="danger" icon={XCircle}>{status === "REJECTED" ? (vi ? "Bị từ chối" : "Abgelehnt") : (vi ? "Chặn thiếu IBAN" : "Blockiert")}</StatusBadge>;
      default: return <StatusBadge tone="neutral">{status}</StatusBadge>;
    }
  };

  const subBadge = (s: StatutorySubmission) => {
    switch (s.status) {
      case "ACCEPTED": return <StatusBadge tone="success">{vi ? "Đã tiếp nhận" : "Akzeptiert"}</StatusBadge>;
      case "REJECTED": return <StatusBadge tone="danger">{vi ? "Bị từ chối" : "Abgelehnt"}</StatusBadge>;
      default: return <StatusBadge tone="neutral">{s.status}</StatusBadge>;
    }
  };

  const hasTopActions = Boolean(
    currentRun &&
      ((overview?.canWritePayroll &&
        (!["LOCKED", "EXPORTED"].includes(currentRun.status) ||
          currentRun.status === "VALIDATED" ||
          currentRun.status === "APPROVED")) ||
        (overview?.canExportPayroll && currentRun.status === "LOCKED")),
  );

  return (
    <div className="ui-page">
      {currentRun && hasTopActions && (
        <PageHeroBar
          actions={
            <div className="flex flex-wrap gap-2">
              {overview?.canWritePayroll && !["LOCKED", "EXPORTED"].includes(currentRun.status) && (
                <button type="button" className="ui-btn ui-btn-secondary" disabled={busy} onClick={handleValidate}>
                  <ShieldCheck size={15} />
                  {vi ? "Kiểm tra điều kiện khóa kỳ" : "Prüfen"}
                </button>
              )}
              {overview?.canWritePayroll && currentRun.status === "VALIDATED" && (
                <button type="button" className="ui-btn ui-btn-primary" disabled={busy} onClick={handleApproveRun}>
                  <CheckCircle2 size={15} />
                  {vi ? "Phê duyệt đợt lương" : "Freigeben"}
                </button>
              )}
              {overview?.canWritePayroll && currentRun.status === "APPROVED" && (
                confirmLockRunId === currentRun.payrollRunId ? (
                  <div className="flex items-center gap-1.5 rounded-lg border border-amber-300 bg-amber-50 px-2.5 py-1 text-xs">
                    <span>{vi ? "Khóa vĩnh viễn kỳ lương?" : "Endgültig sperren?"}</span>
                    <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" disabled={busy} onClick={() => handleLockRun(currentRun.payrollRunId)}>
                      {vi ? "Xác nhận khóa" : "Bestätigen"}
                    </button>
                    <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => setConfirmLockRunId(null)}>
                      {vi ? "Hủy" : "Nein"}
                    </button>
                  </div>
                ) : (
                  <button type="button" className="ui-btn ui-btn-primary" disabled={busy} onClick={() => setConfirmLockRunId(currentRun.payrollRunId)}>
                    <Lock size={15} />
                    {vi ? "Khóa chốt kỳ & Lập đối soát" : "Abschließen & Sperren"}
                  </button>
                )
              )}
              {overview?.canExportPayroll && currentRun.status === "LOCKED" && (
                <button type="button" className="ui-btn ui-btn-secondary" disabled={busy} onClick={handleExportRun}>
                  <FileSpreadsheet size={15} />
                  {vi ? "Đánh dấu đã xuất chứng từ" : "Als exportiert markieren"}
                </button>
              )}
            </div>
          }
        />
      )}

      <KpiStrip columns={4}>
        <KpiCard
          label={vi ? "Trạng thái lần chạy đang chọn" : "Aktueller Laufstatus"}
          value={currentRun ? currentRun.status : "—"}
          hint={currentRun ? `${currentRun.periodCode} · Đợt #${currentRun.runNumber}` : ""}
          icon={ShieldCheck}
          tone="brand"
        />
        <KpiCard
          label={vi ? "Lỗi chặn / Cảnh báo" : "Blocker / Warnungen"}
          value={currentRun ? `${currentRun.openBlockerCount} / ${currentRun.warningCount}` : "0 / 0"}
          hint={currentRun && currentRun.openBlockerCount > 0 ? (vi ? "Cần xử lý trước khi khóa" : "Prüfung erforderlich") : (vi ? "Không có lỗi chặn" : "Frei von Blockern")}
          icon={AlertTriangle}
          tone={currentRun && currentRun.openBlockerCount > 0 ? "danger" : "success"}
          onClick={() => setActiveTab("lifecycle")}
        />
        <KpiCard
          label={vi ? "Lô thanh toán SEPA" : "SEPA-Zahlungsläufe"}
          value={overview?.paymentBatches.length ?? 0}
          hint={overview?.canApproveFinance ? (vi ? "Bạn có quyền Duyệt chi tài chính độc lập" : "Finanzfreigabe aktiv") : (vi ? "Cần Duyệt chi tài chính duyệt độc lập" : "Vier-Augen-Prinzip")}
          icon={CreditCard}
          tone="info"
          onClick={() => setActiveTab("sepa")}
        />
        <KpiCard
          label={vi ? "Tờ khai ELSTER & DEÜV" : "Gesetzliche Meldungen"}
          value={overview?.statutorySubmissions.length ?? 0}
          hint={`${overview?.closeReports.length ?? 0} ${vi ? "bộ chứng từ đối soát" : "Abschlussberichte"}`}
          icon={Landmark}
          tone="success"
          onClick={() => setActiveTab("statutory")}
        />
      </KpiStrip>

      <div className="ui-card space-y-3">
        <FilterToolbar
          left={
            <>
              <select
                aria-label={vi ? "Pháp nhân" : "Rechtseinheit"}
                value={effectiveEntityId}
                onChange={(e) => setSelectedEntityId(e.target.value)}
              >
                {entities.map((ent) => (
                  <option key={ent.id} value={ent.id}>{ent.name}</option>
                ))}
              </select>
              <select
                aria-label={vi ? "Lần chạy bảng lương" : "Entgeltlauf"}
                value={selectedRunId ?? ""}
                onChange={(e) => {
                  const id = e.target.value ? Number(e.target.value) : null;
                  setSelectedRunId(id);
                  void refreshAll(id);
                }}
              >
                {(!overview || overview.runs.length === 0) && <option value="">{vi ? "Chưa có đợt lương" : "Kein Lauf"}</option>}
                {(overview?.runs ?? []).map((r) => (
                  <option key={r.payrollRunId} value={r.payrollRunId}>
                    {`${r.periodCode} · Đợt #${r.runNumber} · ${r.status}`}
                  </option>
                ))}
              </select>
            </>
          }
        />

        <SegmentedTabs
          ariaLabel={vi ? "Nghiệp vụ chốt kỳ & khai báo" : "Abschlussbereiche"}
          value={activeTab}
          onChange={setActiveTab}
          tabs={[
            { id: "lifecycle", label: vi ? "Vòng đời & Chốt kỳ" : "Lebenszyklus & Prüfung", icon: ShieldCheck, badge: overview?.validations.filter((v) => v.status === "OPEN").length },
            { id: "adjustments", label: vi ? "Điều chỉnh kỳ cũ" : "Nachberechnungen", icon: History, badge: overview?.adjustments.length },
            { id: "sepa", label: vi ? "Thanh toán SEPA" : "SEPA & Bank", icon: CreditCard, badge: overview?.paymentBatches.length },
            { id: "closing", label: vi ? "Đối soát kế toán" : "Buchhaltungsabstimmung", icon: FileSpreadsheet, badge: overview?.closeReports.length },
            { id: "statutory", label: vi ? "Khai báo pháp định" : "ELSTER & DEÜV", icon: Send, badge: overview?.statutorySubmissions.length },
          ]}
        />

        {loading && !overview ? (
          <p className="text-sm text-[var(--muted)]">{vi ? "Đang tải nghiệp vụ chốt kỳ..." : "Lade Daten..."}</p>
        ) : activeTab === "lifecycle" ? (
          <div className="space-y-4">
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Kỳ / Đợt chạy" : "Periode / Lauf"}</th>
                    <th>{vi ? "Luồng trạng thái" : "Status"}</th>
                    <th>{vi ? "Gross / Net / Chi phí DN" : "Brutto / Netto / AG-Kosten"}</th>
                    <th>{vi ? "Dấu vết duyệt" : "Freigabe-Spur"}</th>
                    <th>{vi ? "Snapshot quy tắc" : "Regelversionen"}</th>
                  </tr>
                </thead>
                <tbody>
                  {(overview?.runs ?? []).map((r) => (
                    <tr key={r.payrollRunId} className={r.payrollRunId === currentRun?.payrollRunId ? "bg-emerald-50/40" : ""}>
                      <td>
                        <button type="button" className="font-semibold underline" onClick={() => { setSelectedRunId(r.payrollRunId); void refreshAll(r.payrollRunId); }}>
                          {`${r.periodCode} · #${r.runNumber} (${r.runType})`}
                        </button>
                      </td>
                      <td>{runBadge(r.status)}</td>
                      <td className="text-xs">
                        <div>{`${eurFmt(r.totalGrossEur, vi)} / ${eurFmt(r.totalNetPayEur, vi)}`}</div>
                        <div className="text-[var(--muted)]">{`${vi ? "Tổng phí DN:" : "AG:"} ${eurFmt(r.totalEmployerCostEur, vi)}`}</div>
                      </td>
                      <td className="text-xs">
                        {r.validatedByUserId && <div>{`Kiểm tra: ${r.validatedByUserId}`}</div>}
                        {r.approvedByUserId && <div>{`Duyệt: ${r.approvedByUserId}`}</div>}
                        {r.lockedAtUtc && <div>{`Khóa: ${dateTimeDE(r.lockedAtUtc, lang)}`}</div>}
                      </td>
                      <td className="text-xs font-mono">{r.ruleVersionsJson ?? "—"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>

            {overview && overview.validations.length > 0 ? (
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Mức độ" : "Schweregrad"}</th>
                      <th>{vi ? "Giai đoạn / Mã kiểm tra" : "Phase / Code"}</th>
                      <th>{vi ? "Nội dung chi tiết" : "Meldung"}</th>
                      <th>{vi ? "Trạng thái" : "Status"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {overview.validations.map((v) => (
                      <tr key={v.validationId}>
                        <td>
                          <StatusBadge tone={v.severity === "BLOCKER" ? "danger" : "warn"}>
                            {v.severity === "BLOCKER" ? (vi ? "Chặn khóa" : "Blocker") : (vi ? "Cảnh báo" : "Warnung")}
                          </StatusBadge>
                        </td>
                        <td className="text-xs"><code>{`${v.phase} · ${v.ruleCode}`}</code></td>
                        <td className="text-xs">{vi ? v.messageVi : v.messageDe}</td>
                        <td>
                          <StatusBadge tone={v.status === "OPEN" ? "warn" : "success"}>
                            {v.status === "OPEN" ? (vi ? "Đang mở" : "Offen") : (vi ? "Đã xử lý" : "Gelöst")}
                          </StatusBadge>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            ) : (
              <EmptyPanel icon={ShieldCheck} title={vi ? "Chưa ghi nhận lỗi kiểm tra điều kiện khóa kỳ" : "Keine Prüfungsfehler"} />
            )}
          </div>
        ) : activeTab === "adjustments" ? (
          <div className="space-y-3">
            {overview?.canWritePayroll && currentRun && (
              <div className="flex justify-end">
                <button type="button" className="ui-btn ui-btn-primary" onClick={() => { setFormError(null); setShowAdjModal(true); }}>
                  <Plus size={14} />
                  {vi ? "Tạo điều chỉnh hồi tố kỳ cũ" : "Nachberechnung anlegen"}
                </button>
              </div>
            )}
            {overview && overview.adjustments.length > 0 ? (
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                      <th>{vi ? "Kỳ gốc -> Kỳ áp dụng" : "Quelle -> Ziel"}</th>
                      <th>{vi ? "Gốc / Tái tính / Chênh lệch" : "Alt / Neu / Differenz"}</th>
                      <th>{vi ? "Lý do điều chỉnh" : "Begründung"}</th>
                      <th>{vi ? "Trạng thái" : "Status"}</th>
                      <th>{vi ? "Thao tác" : "Aktion"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {overview.adjustments.map((a) => (
                      <tr key={a.payrollAdjustmentId}>
                        <td><strong>{a.employeeName}</strong><div className="text-xs text-[var(--muted)]">{a.employeeCode}</div></td>
                        <td className="text-xs">{`${a.sourcePeriodCode} → ${a.targetPeriodCode}`}</td>
                        <td className="text-xs">
                          <div>{`${eurFmt(a.originalNetEur ?? 0, vi)} → ${eurFmt(a.recalculatedNetEur ?? a.adjustmentAmountEur, vi)}`}</div>
                          <strong>{`${vi ? "Chênh lệch:" : "Diff:"} ${eurFmt(a.netVarianceEur ?? a.adjustmentAmountEur, vi)}`}</strong>
                        </td>
                        <td className="text-xs">{a.reason}</td>
                        <td>
                          <StatusBadge tone={a.status === "APPROVED" ? "success" : a.status === "REJECTED" ? "danger" : "warn"}>
                            {a.status === "APPROVED" ? (vi ? "Đã duyệt" : "Freigegeben") : a.status === "REJECTED" ? (vi ? "Từ chối" : "Abgelehnt") : (vi ? "Chờ duyệt" : "Offen")}
                          </StatusBadge>
                        </td>
                        <td>
                          {(overview.canWritePayroll || overview.canApproveFinance) && a.status === "PENDING_REVIEW" ? (
                            <div className="flex flex-wrap gap-1 justify-center">
                              <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" disabled={busy} onClick={async () => { await approveRetroAdjustment(a.payrollAdjustmentId); await refreshAll(selectedRunId); }}>
                                {vi ? "Duyệt" : "Freigeben"}
                              </button>
                              <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => { setFormError(null); setRejectAdjId(a.payrollAdjustmentId); setRejectReason(""); }}>
                                {vi ? "Từ chối" : "Ablehnen"}
                              </button>
                            </div>
                          ) : "—"}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            ) : (
              <EmptyPanel icon={History} title={vi ? "Chưa có yêu cầu điều chỉnh kỳ cũ" : "Keine Nachberechnungen"} />
            )}
          </div>
        ) : activeTab === "sepa" ? (
          <div className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="text-xs text-[var(--muted)]">
                {vi
                  ? "Chuẩn bị lô chi từ lương ròng đã duyệt; yêu cầu tài khoản Duyệt chi tài chính phê duyệt độc lập (SoD) trước khi xuất XML pain.001."
                  : "SEPA-Vorbereitung erfordert unabhängige Finanzfreigabe (SoD)."}
              </div>
              {overview?.canWritePayroll && currentRun && (
                <button type="button" className="ui-btn ui-btn-primary" onClick={() => { setFormError(null); setShowSepaModal(true); }}>
                  <Plus size={14} />
                  {vi ? "Chuẩn bị lô thanh toán SEPA" : "SEPA-Lauf vorbereiten"}
                </button>
              )}
            </div>

            {overview && overview.paymentBatches.length > 0 && (
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Mã lô & Kênh ngân hàng" : "Referenz & Kanal"}</th>
                      <th>{vi ? "Kỳ / Số lệnh / Tổng chi" : "Periode / Anzahl / Summe"}</th>
                      <th>{vi ? "Chuẩn bị / Phê duyệt độc lập" : "Erstellt / Geprüft"}</th>
                      <th>{vi ? "Trạng thái" : "Status"}</th>
                      <th>{vi ? "Thao tác" : "Aktion"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {overview.paymentBatches.map((b) => (
                      <tr key={b.paymentBatchId}>
                        <td>
                          <strong><code>{b.batchReference}</code></strong>
                          <div className="text-xs text-[var(--muted)]">{b.bankChannel ?? "—"}</div>
                        </td>
                        <td className="text-xs">
                          <div>{`${b.periodCode ?? "—"} · ${b.instructionCount} ${vi ? "lệnh" : "Aufträge"}`}</div>
                          <strong>{eurFmt(b.totalAmountEur, vi)}</strong>
                        </td>
                        <td className="text-xs">
                          <div>{`Lập: ${b.preparedByUserId ?? "—"}`}</div>
                          {b.approvedByUserId && <div>{`Duyệt: ${b.approvedByUserId}`}</div>}
                        </td>
                        <td>{batchBadge(b.status)}</td>
                        <td>
                          <div className="flex flex-wrap gap-1.5 justify-center">
                            {overview.canApproveFinance && b.status === "PENDING_FINANCE_APPROVAL" && (
                              confirmApproveBatchId === b.paymentBatchId ? (
                                <>
                                  <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" disabled={busy} onClick={async () => { try { await approvePaymentBatch(b.paymentBatchId); setConfirmApproveBatchId(null); await refreshAll(selectedRunId); } catch (e) { setNotice((e as Error).message); } }}>
                                    {vi ? "Xác nhận chi trả" : "Freigeben"}
                                  </button>
                                  <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => setConfirmApproveBatchId(null)}>
                                    {vi ? "Hủy" : "Nein"}
                                  </button>
                                </>
                              ) : (
                                <>
                                  <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" onClick={() => setConfirmApproveBatchId(b.paymentBatchId)}>
                                    {vi ? "Duyệt chi" : "Freigeben"}
                                  </button>
                                  <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => { setFormError(null); setRejectBatchTarget(b); setRejectReason(""); }}>
                                    {vi ? "Từ chối" : "Ablehnen"}
                                  </button>
                                </>
                              )
                            )}
                            {(b.status === "FINANCE_APPROVED" || b.status === "EXPORTED") && (overview.canExportPayroll || overview.canApproveFinance) && (
                              <a href={getSepaXmlUrl(b.paymentBatchId)} className="ui-btn ui-btn-primary ui-btn-sm">
                                <Download size={12} />
                                {vi ? "Xuất SEPA XML" : "SEPA-XML"}
                              </a>
                            )}
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            )}

            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "IBAN nhận lương (đã che)" : "IBAN (maskiert)"}</th>
                    <th>BIC</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {(overview?.bankAccounts ?? []).map((ba) => (
                    <tr key={ba.employeeId}>
                      <td><strong>{ba.displayName}</strong> ({ba.employeeCode})</td>
                      <td><code>{ba.hasIban ? ba.ibanMasked : (vi ? "Chưa khai báo" : "Fehlt")}</code></td>
                      <td className="text-xs">{ba.bic ?? "—"}</td>
                      <td>
                        {overview?.canWritePayroll && (
                          <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => { setFormError(null); setBankModalEmpId(ba.employeeId); }}>
                            {vi ? "Cập nhật IBAN" : "IBAN bearbeiten"}
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          </div>
        ) : activeTab === "closing" ? (
          <div className="space-y-3">
            {currentRun && (
              <div className="flex justify-end">
                <button type="button" className="ui-btn ui-btn-secondary" disabled={busy} onClick={async () => { await generateCloseReport(currentRun.payrollRunId); await refreshAll(currentRun.payrollRunId); }}>
                  <RefreshCw size={14} />
                  {vi ? "Cập nhật đối soát kế toán" : "Abstimmung aktualisieren"}
                </button>
              </div>
            )}
            {overview && overview.closeReports.length > 0 ? (
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Kỳ lương & Trạng thái" : "Periode & Status"}</th>
                      <th>{vi ? "Gross / Net trả NV" : "Brutto / Netto"}</th>
                      <th>{vi ? "Phải nộp Thuế (Finanzamt)" : "Finanzamt"}</th>
                      <th>{vi ? "Phải nộp BHXH (NV + DN)" : "Krankenkassen"}</th>
                      <th>{vi ? "Tổng chi phí DN / Chênh lệch" : "AG-Kosten / Diff"}</th>
                      <th>{vi ? "Chứng từ" : "Dokument"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {overview.closeReports.map((r) => (
                      <tr key={r.reportId}>
                        <td>
                          <strong>{r.periodCode}</strong>
                          <div className="text-xs text-[var(--muted)]">{r.reportStatus}</div>
                        </td>
                        <td className="text-xs">
                          <div>{eurFmt(r.totalGrossEur, vi)}</div>
                          <strong>{eurFmt(r.totalNetPayEur, vi)}</strong>
                        </td>
                        <td>{eurFmt(r.payableTaxFinanzamtEur, vi)}</td>
                        <td>{eurFmt(r.payableSvTotalEur, vi)}</td>
                        <td className="text-xs">
                          <strong>{eurFmt(r.totalEmployerCostEur, vi)}</strong>
                          <div>
                            <StatusBadge tone={r.isBalanced ? "success" : "danger"}>
                              {`${vi ? "Lệch:" : "Diff:"} ${eurFmt(r.journalVarianceEur, vi)}`}
                            </StatusBadge>
                          </div>
                        </td>
                        <td>
                          <a href={getCloseReportDocUrl(r.payrollRunId)} target="_blank" rel="noreferrer" className="ui-btn ui-btn-secondary ui-btn-sm">
                            <Building2 size={12} />
                            {vi ? "Xem chứng từ" : "Bericht öffnen"}
                          </a>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            ) : (
              <EmptyPanel icon={FileSpreadsheet} title={vi ? "Chưa có chứng từ đối soát kế toán" : "Keine Abschlussberichte"} />
            )}
          </div>
        ) : (
          <div className="space-y-3">
            {overview?.canSubmitStatutory && currentRun && (
              <div className="flex justify-end">
                <button type="button" className="ui-btn ui-btn-primary" onClick={() => { setFormError(null); setShowSubModal(true); }}>
                  <Send size={14} />
                  {vi ? "Chuẩn bị & Gửi khai báo pháp định" : "Gesetzliche Meldung senden"}
                </button>
              </div>
            )}
            {overview && overview.statutorySubmissions.length > 0 ? (
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Loại tờ khai & Kỳ" : "Meldung & Periode"}</th>
                      <th>{vi ? "Kênh truyền & Số tham chiếu" : "Kanal & Referenz"}</th>
                      <th>{vi ? "Số lần gửi & Trạng thái" : "Versuche & Status"}</th>
                      <th>{vi ? "Phản hồi / Lý do từ chối" : "Rückmeldung"}</th>
                      <th>{vi ? "Thao tác" : "Aktion"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {overview.statutorySubmissions.map((s) => (
                      <tr key={s.submissionId}>
                        <td><strong>{s.submissionKind}</strong><div className="text-xs text-[var(--muted)]">{s.periodCode ?? "—"}</div></td>
                        <td className="text-xs"><div>{s.channel ?? "—"}</div><code>{s.externalReference ?? "—"}</code></td>
                        <td>
                          {subBadge(s)}
                          <div className="text-xs text-[var(--muted)]">{`${vi ? "Lần:" : "Versuche:"} ${s.attemptCount}`}</div>
                        </td>
                        <td className="text-xs">{s.rejectionReason ?? s.responseSummary ?? "—"}</td>
                        <td>
                          {overview.canSubmitStatutory && (s.status === "REJECTED" || s.status === "DRAFT_NOT_SUBMITTED") && (
                            <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" disabled={busy} onClick={async () => { await resubmitStatutory(s.submissionId, false); await refreshAll(selectedRunId); }}>
                              <RefreshCw size={12} />
                              {vi ? "Gửi lại có kiểm soát" : "Erneut senden"}
                            </button>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            ) : (
              <EmptyPanel icon={Send} title={vi ? "Chưa có hồ sơ khai báo pháp định" : "Keine Meldungen"} />
            )}
          </div>
        )}
      </div>

      {/* Modal: Retro Adjustment */}
      <Modal open={showAdjModal} title={vi ? "Lập bản điều chỉnh kỳ cũ" : "Nachberechnung anlegen"} onClose={() => setShowAdjModal(false)}>
        <form onSubmit={handleCreateAdj} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label>
                <span>{vi ? "Nhân viên" : "Mitarbeitende"}</span>
                <select value={adjEmpId} onChange={(e) => setAdjEmpId(Number(e.target.value))} required>
                  {employees.map((e) => <option key={e.employeeId} value={e.employeeId}>{`${e.displayName} (${e.employeeCode})`}</option>)}
                </select>
              </label>
              <div className="grid grid-cols-2 gap-3">
                <label>
                  <span>{vi ? "Kỳ lương hạch toán chênh lệch" : "Zielperiode"}</span>
                  <select value={adjTargetPeriodId} onChange={(e) => setAdjTargetPeriodId(Number(e.target.value))} required>
                    {periods.map((p) => <option key={p.periodId} value={p.periodId}>{p.periodCode}</option>)}
                  </select>
                </label>
                <label>
                  <span>{vi ? "Loại điều chỉnh" : "Typ"}</span>
                  <select value={adjType} onChange={(e) => setAdjType(e.target.value)}>
                    <option value="RETRO_CORRECTION">{vi ? "Tái tính kỳ cũ" : "Nachberechnung"}</option>
                    <option value="MANUAL_CORRECTION">{vi ? "Điều chỉnh bổ sung" : "Korrektur"}</option>
                  </select>
                </label>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <label>
                  <span>{vi ? "Thu nhập gộp tính lại (EUR)" : "Neues Brutto (EUR)"}</span>
                  <input type="number" step="0.01" value={adjRecalcGross} onChange={(e) => setAdjRecalcGross(e.target.value)} required />
                </label>
                <label>
                  <span>{vi ? "Thực nhận tính lại (EUR)" : "Neues Netto (EUR)"}</span>
                  <input type="number" step="0.01" value={adjRecalcNet} onChange={(e) => setAdjRecalcNet(e.target.value)} required />
                </label>
              </div>
              <label>
                <span>{vi ? "Lý do điều chỉnh kỳ cũ (tối thiểu 8 ký tự)" : "Begründung"}</span>
                <textarea rows={2} value={adjReason} onChange={(e) => setAdjReason(e.target.value)} required />
              </label>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowAdjModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Lưu điều chỉnh" : "Speichern"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: SEPA Batch Preparation */}
      <Modal open={showSepaModal} title={vi ? "Chuẩn bị lô thanh toán SEPA" : "SEPA-Zahlungslauf vorbereiten"} onClose={() => setShowSepaModal(false)}>
        <form onSubmit={handlePrepareBatch} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label>
                <span>{vi ? "Kênh ngân hàng được phép" : "Zugelassener Bankkanal"}</span>
                <select value={bankChannel} onChange={(e) => setBankChannel(e.target.value)}>
                  <option value="SEPA_EBICS_DE">SEPA EBICS (Đức)</option>
                  <option value="FINTS_HBCI">FinTS / HBCI</option>
                  <option value="ISO20022_HOST_TO_HOST">ISO 20022 Host-to-Host</option>
                </select>
              </label>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowSepaModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Tạo lô chi trả" : "Erstellen"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: Bank Account */}
      <Modal open={bankModalEmpId !== null} title={vi ? "Cập nhật IBAN nhận lương" : "IBAN bearbeiten"} onClose={() => setBankModalEmpId(null)}>
        <form onSubmit={handleSaveBank} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label>
                <span>IBAN</span>
                <input type="text" value={ibanInput} onChange={(e) => setIbanInput(e.target.value)} required placeholder="DE89370400440532013000" />
              </label>
              <label>
                <span>BIC</span>
                <input type="text" value={bicInput} onChange={(e) => setBicInput(e.target.value)} placeholder="COBADEFFXXX" />
              </label>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setBankModalEmpId(null)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Lưu IBAN" : "Speichern"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: Reject Adj/Batch */}
      <Modal open={!!rejectBatchTarget || rejectAdjId !== null} title={vi ? "Từ chối xử lý" : "Ablehnung begründen"} onClose={() => { setRejectBatchTarget(null); setRejectAdjId(null); }}>
        <form onSubmit={async (e) => {
          e.preventDefault();
          const err = findFormValidationError(e.currentTarget, vi);
          if (err) return setFormError(err);
          setBusy(true);
          try {
            if (rejectBatchTarget) await rejectPaymentBatch(rejectBatchTarget.paymentBatchId, rejectReason);
            else if (rejectAdjId !== null) await rejectRetroAdjustment(rejectAdjId, rejectReason);
            setRejectBatchTarget(null);
            setRejectAdjId(null);
            await refreshAll(selectedRunId);
          } catch (e2) {
            setFormError((e2 as Error).message);
          } finally {
            setBusy(false);
          }
        }} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label>
                <span>{vi ? "Lý do từ chối (tối thiểu 5 ký tự)" : "Begründung"}</span>
                <textarea rows={3} value={rejectReason} onChange={(e) => setRejectReason(e.target.value)} required />
              </label>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => { setRejectBatchTarget(null); setRejectAdjId(null); }}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Xác nhận từ chối" : "Ablehnen"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: Statutory Submission */}
      <Modal open={showSubModal} title={vi ? "Gửi khai báo pháp định" : "Gesetzliche Meldung senden"} onClose={() => setShowSubModal(false)}>
        <form onSubmit={handleSubmitStatutory} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label>
                <span>{vi ? "Loại tờ khai" : "Meldungsart"}</span>
                <select value={subKind} onChange={(e) => { setSubKind(e.target.value); setSubChannel(e.target.value === "LOHNSTEUER_ANMELDUNG" ? "ELSTER_ERIC_SANDBOX" : "SV_MELDEPORTAL_SANDBOX"); }}>
                  <option value="LOHNSTEUER_ANMELDUNG">Lohnsteuer-Anmeldung (Thuế lương ELSTER)</option>
                  <option value="DEUEV">DEÜV (Khai báo BHXH nhân sự)</option>
                  <option value="BEITRAGSNACHWEIS">Beitragsnachweis (Báo cáo đóng góp quỹ GKV)</option>
                </select>
              </label>
              <label>
                <span>{vi ? "Kênh truyền dẫn" : "Übertragungsweg"}</span>
                <select value={subChannel} onChange={(e) => setSubChannel(e.target.value)}>
                  <option value="ELSTER_ERIC_SANDBOX">ELSTER ERiC Sandbox</option>
                  <option value="SV_MELDEPORTAL_SANDBOX">SV-Meldeportal Sandbox</option>
                  <option value="GKV_DAKOSY_SANDBOX">GKV / DAKOSY Sandbox</option>
                </select>
              </label>
              <label className="flex items-center gap-2">
                <input type="checkbox" checked={simulateRej} onChange={(e) => setSimulateRej(e.target.checked)} />
                <span className="text-xs">{vi ? "Mô phỏng lỗi từ chối để kiểm tra quy trình ghi log & gửi lại" : "Ablehnung zum Retry-Test simulieren"}</span>
              </label>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowSubModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Thực hiện gửi" : "Übermitteln"}</button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
