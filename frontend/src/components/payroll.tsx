import { useEffect, useMemo, useState } from "react";
import {
  AlertTriangle,
  Building2,
  Calculator,
  CalendarPlus,
  CheckCircle2,
  Coins,
  Euro,
  FileSpreadsheet,
  Lock,
  Pencil,
  Plus,
  RefreshCw,
  Scale,
  Trash2,
  Users,
  Wallet,
} from "lucide-react";
import {
  cancelEmployeeEarning,
  createAndComputePayrollRun,
  createCostCenter,
  createEarningType,
  createEmployeeEarning,
  createPayrollPeriod,
  deleteCostCenter,
  deleteEarningType,
  getPayrollOverview,
  getPayrollRunDetail,
  lockPayrollRun,
  recomputePayrollRun,
  reviewMinimumWageCheck,
  updateCostCenter,
  updateEarningType,
  type Branch,
  type CostCenter,
  type EarningType,
  type LegalEntity,
  type MinimumWageCheck,
  type PayrollEmployeeResult,
  type PayrollOverview,
  type PayrollRunDetail,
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

type PayrollTab = "results" | "earnings" | "absences" | "minwage" | "costcenters";

const eurFmt = (v: number | null | undefined, vi: boolean) =>
  new Intl.NumberFormat(vi ? "vi-VN" : "de-DE", {
    style: "currency",
    currency: "EUR",
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(Number(v ?? 0));

export function PayrollView({
  entities,
  branches,
  canWrite,
}: {
  entities: LegalEntity[];
  branches: Branch[];
  canWrite: boolean;
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const setNotice = useNotice();

  const [selectedEntityId, setSelectedEntityId] = useState<string>(entities[0]?.id ?? "");
  const [overview, setOverview] = useState<PayrollOverview | null>(null);
  const [selectedRunId, setSelectedRunId] = useState<number | null>(null);
  const [runDetail, setRunDetail] = useState<PayrollRunDetail | null>(null);
  const [activeTab, setActiveTab] = useState<PayrollTab>("results");
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);

  // Modals & confirmations
  const [showPeriodModal, setShowPeriodModal] = useState(false);
  const [showRunModal, setShowRunModal] = useState(false);
  const [showEarningTypeModal, setShowEarningTypeModal] = useState(false);
  const [showEmployeeEarningModal, setShowEmployeeEarningModal] = useState(false);
  const [showCostCenterModal, setShowCostCenterModal] = useState(false);
  const [inspectResult, setInspectResult] = useState<PayrollEmployeeResult | null>(null);
  const [reviewTarget, setReviewTarget] = useState<MinimumWageCheck | null>(null);
  const [confirmLockRun, setConfirmLockRun] = useState(false);
  const [confirmCancelEarningId, setConfirmCancelEarningId] = useState<number | null>(null);
  const [editingEarningTypeId, setEditingEarningTypeId] = useState<number | null>(null);
  const [confirmDeleteEarningTypeId, setConfirmDeleteEarningTypeId] = useState<number | null>(null);
  const [editingCostCenterId, setEditingCostCenterId] = useState<number | null>(null);
  const [confirmDeleteCostCenterId, setConfirmDeleteCostCenterId] = useState<number | null>(null);
  const [formError, setFormError] = useState<string | null>(null);

  // Form states
  const [periodCode, setPeriodCode] = useState("2026-12");
  const [periodStart, setPeriodStart] = useState("2026-12-01");
  const [periodEnd, setPeriodEnd] = useState("2026-12-31");
  const [paymentDueDate, setPaymentDueDate] = useState("2027-01-05");

  const [runPeriodId, setRunPeriodId] = useState<number>(0);
  const [runType, setRunType] = useState<"REGULAR" | "RETRO">("REGULAR");
  const [runNotes, setRunNotes] = useState("");

  const [etCode, setEtCode] = useState("");
  const [etNameVi, setEtNameVi] = useState("");
  const [etNameDe, setEtNameDe] = useState("");
  const [etFreq, setEtFreq] = useState<"RECURRING" | "ONE_TIME">("RECURRING");
  const [etDefaultAmt, setEtDefaultAmt] = useState("50");
  const [etTaxTreat, setEtTaxTreat] = useState("TAXABLE");
  const [etSvTreat, setEtSvTreat] = useState("SV_SUBJECT");
  const [etMinWage, setEtMinWage] = useState(true);

  const [eeEmployeeId, setEeEmployeeId] = useState<number>(0);
  const [eeTypeId, setEeTypeId] = useState<number>(0);
  const [eeAmount, setEeAmount] = useState("100");
  const [eeValidFrom, setEeValidFrom] = useState("2026-12-01");
  const [eeValidTo, setEeValidTo] = useState("");
  const [eeTargetPeriodId, setEeTargetPeriodId] = useState<string>("");
  const [eeBranchId, setEeBranchId] = useState<string>("");
  const [eeNotes, setEeNotes] = useState("");

  const [ccCode, setCcCode] = useState("");
  const [ccNameVi, setCcNameVi] = useState("");
  const [ccNameDe, setCcNameDe] = useState("");
  const [ccBranchId, setCcBranchId] = useState("");
  const [ccDept, setCcDept] = useState("KITCHEN");

  const [reviewStatus, setReviewStatus] = useState<"RESOLVED" | "ACKNOWLEDGED">("RESOLVED");
  const [reviewNotes, setReviewNotes] = useState("");

  const effectiveEntityId = selectedEntityId || entities[0]?.id || "";
  const entityBranches = useMemo(
    () => branches.filter((b) => !effectiveEntityId || b.legalEntityId === effectiveEntityId),
    [branches, effectiveEntityId],
  );

  async function refreshOverview(preferredRunId?: number | null) {
    setLoading(true);
    try {
      const ov = await getPayrollOverview(effectiveEntityId || undefined);
      setOverview(ov);
      if (ov.periods.length > 0 && !runPeriodId) {
        setRunPeriodId(ov.periods[0].periodId);
      }
      if (ov.employees.length > 0 && !eeEmployeeId) {
        setEeEmployeeId(ov.employees[0].employeeId);
      }
      if (ov.earningTypes.length > 0 && !eeTypeId) {
        setEeTypeId(ov.earningTypes[0].earningTypeId);
      }
      const nextRunId = preferredRunId ?? selectedRunId ?? ov.runs[0]?.payrollRunId ?? null;
      if (nextRunId && ov.runs.some((r) => r.payrollRunId === nextRunId)) {
        setSelectedRunId(nextRunId);
        const detail = await getPayrollRunDetail(nextRunId);
        setRunDetail(detail);
      } else if (ov.runs.length > 0) {
        setSelectedRunId(ov.runs[0].payrollRunId);
        const detail = await getPayrollRunDetail(ov.runs[0].payrollRunId);
        setRunDetail(detail);
      } else {
        setSelectedRunId(null);
        setRunDetail(null);
      }
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void refreshOverview();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [effectiveEntityId]);

  async function selectRun(id: number) {
    setSelectedRunId(id);
    setConfirmLockRun(false);
    setLoading(true);
    try {
      const detail = await getPayrollRunDetail(id);
      setRunDetail(detail);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setLoading(false);
    }
  }

  async function handleCreatePeriod(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    if (!effectiveEntityId) return setFormError(vi ? "Vui lòng chọn pháp nhân." : "Bitte Rechtseinheit wählen.");
    setBusy(true);
    setFormError(null);
    try {
      const created = await createPayrollPeriod({
        legalEntityId: effectiveEntityId,
        periodCode,
        periodStart,
        periodEnd,
        paymentDueDate: paymentDueDate || undefined,
      });
      setShowPeriodModal(false);
      setRunPeriodId(created.periodId);
      setNotice(vi ? `Đã mở kỳ tính lương ${created.periodCode}.` : `Periode ${created.periodCode} angelegt.`);
      await refreshOverview();
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleCreateRun(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    const targetPeriod = runPeriodId || overview?.periods[0]?.periodId;
    if (!targetPeriod) return setFormError(vi ? "Chưa có kỳ lương để tính." : "Keine Abrechnungsperiode gewählt.");
    setBusy(true);
    setFormError(null);
    try {
      const detail = await createAndComputePayrollRun({
        periodId: targetPeriod,
        runType,
        notes: runNotes || undefined,
      });
      setShowRunModal(false);
      setRunNotes("");
      setNotice(
        vi
          ? `Đã tạo & tính tổng thu nhập gộp cho kỳ ${detail.period.periodCode} (${eurFmt(detail.run.totalGrossEur, true)}).`
          : `Bruttolauf berechnet (${eurFmt(detail.run.totalGrossEur, false)}).`,
      );
      await refreshOverview(detail.run.payrollRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleRecomputeRun() {
    if (!selectedRunId) return;
    setBusy(true);
    try {
      const detail = await recomputePayrollRun(selectedRunId);
      setRunDetail(detail);
      setNotice(vi ? "Đã tính lại tổng thu nhập gộp." : "Bruttolauf neu berechnet.");
      await refreshOverview(selectedRunId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleLockRun() {
    if (!selectedRunId) return;
    setBusy(true);
    try {
      await lockPayrollRun(selectedRunId);
      setConfirmLockRun(false);
      setNotice(vi ? "Đã chốt khóa kỳ lương chính thức." : "Entgeltlauf gesperrt.");
      await refreshOverview(selectedRunId);
    } catch (e) {
      setConfirmLockRun(false);
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  function openCreateEarningType() {
    setEditingEarningTypeId(null);
    setEtCode("");
    setEtNameVi("");
    setEtNameDe("");
    setEtFreq("RECURRING");
    setEtDefaultAmt("50");
    setEtTaxTreat("TAXABLE");
    setEtSvTreat("SV_SUBJECT");
    setEtMinWage(true);
    setFormError(null);
    setShowEarningTypeModal(true);
  }

  function openEditEarningType(et: EarningType) {
    setEditingEarningTypeId(et.earningTypeId);
    setEtCode(et.code);
    setEtNameVi(et.nameVi);
    setEtNameDe(et.nameDe || "");
    setEtFreq(et.frequency);
    setEtDefaultAmt(String(et.defaultAmountEur));
    setEtTaxTreat(et.incomeTaxTreatment);
    setEtSvTreat(et.socialInsuranceTreatment);
    setEtMinWage(Boolean(et.countsForMinWage));
    setFormError(null);
    setConfirmDeleteEarningTypeId(null);
    setShowEarningTypeModal(true);
  }

  async function handleSaveEarningType(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    setBusy(true);
    setFormError(null);
    const body = {
      legalEntityId: effectiveEntityId,
      code: etCode.trim().toUpperCase(),
      nameVi: etNameVi.trim(),
      nameDe: (etNameDe || etNameVi).trim(),
      frequency: etFreq,
      defaultAmountEur: Number(etDefaultAmt || 0),
      incomeTaxTreatment: etTaxTreat,
      socialInsuranceTreatment: etSvTreat,
      countsForMinWage: etMinWage,
    };
    try {
      if (editingEarningTypeId != null) {
        await updateEarningType(editingEarningTypeId, body);
        setNotice(vi ? "Đã cập nhật loại thu nhập." : "Vergütungsart aktualisiert.");
      } else {
        await createEarningType(body);
        setNotice(vi ? "Đã thêm danh mục khoản thu nhập." : "Vergütungsart erstellt.");
      }
      setShowEarningTypeModal(false);
      setEditingEarningTypeId(null);
      setEtCode("");
      setEtNameVi("");
      setEtNameDe("");
      await refreshOverview(selectedRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleDeleteEarningType(id: number) {
    setBusy(true);
    try {
      await deleteEarningType(id);
      setConfirmDeleteEarningTypeId(null);
      setNotice(vi ? "Đã xóa loại thu nhập." : "Vergütungsart gelöscht.");
      await refreshOverview(selectedRunId);
    } catch (e) {
      setConfirmDeleteEarningTypeId(null);
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleCreateEmployeeEarning(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    setBusy(true);
    setFormError(null);
    try {
      await createEmployeeEarning({
        employeeId: eeEmployeeId,
        earningTypeId: eeTypeId,
        amountEur: Number(eeAmount),
        validFrom: eeValidFrom,
        validTo: eeValidTo || undefined,
        targetPeriodId: eeTargetPeriodId ? Number(eeTargetPeriodId) : undefined,
        branchId: eeBranchId || undefined,
        notes: eeNotes || undefined,
      });
      setShowEmployeeEarningModal(false);
      setEeNotes("");
      setNotice(vi ? "Đã gán khoản thưởng / phụ cấp cho nhân viên." : "Bezug für Mitarbeitenden erfasst.");
      await refreshOverview(selectedRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleCancelEmployeeEarning(id: number) {
    setBusy(true);
    try {
      await cancelEmployeeEarning(id);
      setConfirmCancelEarningId(null);
      setNotice(vi ? "Đã hủy khoản thu nhập khỏi kỳ sau." : "Bezug storniert.");
      await refreshOverview(selectedRunId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  function openCreateCostCenter() {
    setEditingCostCenterId(null);
    setCcCode("");
    setCcNameVi("");
    setCcNameDe("");
    setCcBranchId("");
    setCcDept("KITCHEN");
    setFormError(null);
    setShowCostCenterModal(true);
  }

  function openEditCostCenter(cc: CostCenter) {
    setEditingCostCenterId(cc.costCenterId);
    setCcCode(cc.code);
    setCcNameVi(cc.nameVi);
    setCcNameDe(cc.nameDe || "");
    setCcBranchId(cc.branchId || "");
    setCcDept(cc.departmentCode || "");
    setFormError(null);
    setConfirmDeleteCostCenterId(null);
    setShowCostCenterModal(true);
  }

  async function handleSaveCostCenter(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    setBusy(true);
    setFormError(null);
    const body = {
      legalEntityId: effectiveEntityId,
      branchId: ccBranchId || undefined,
      code: ccCode.trim().toUpperCase(),
      nameVi: ccNameVi.trim(),
      nameDe: (ccNameDe || ccNameVi).trim(),
      departmentCode: ccDept || undefined,
    };
    try {
      if (editingCostCenterId != null) {
        await updateCostCenter(editingCostCenterId, body);
        setNotice(vi ? "Đã cập nhật trung tâm chi phí." : "Kostenstelle aktualisiert.");
      } else {
        await createCostCenter(body);
        setNotice(vi ? "Đã tạo trung tâm chi phí mới." : "Kostenstelle angelegt.");
      }
      setShowCostCenterModal(false);
      setEditingCostCenterId(null);
      setCcCode("");
      setCcNameVi("");
      setCcNameDe("");
      await refreshOverview(selectedRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleDeleteCostCenter(id: number) {
    setBusy(true);
    try {
      await deleteCostCenter(id);
      setConfirmDeleteCostCenterId(null);
      setNotice(vi ? "Đã xóa trung tâm chi phí." : "Kostenstelle gelöscht.");
      await refreshOverview(selectedRunId);
    } catch (e) {
      setConfirmDeleteCostCenterId(null);
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleReviewMinWage(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!reviewTarget) return;
    setBusy(true);
    setFormError(null);
    try {
      await reviewMinimumWageCheck(reviewTarget.checkId, reviewStatus, reviewNotes || undefined);
      setReviewTarget(null);
      setReviewNotes("");
      setNotice(vi ? "Đã cập nhật kết quả rà soát lương tối thiểu." : "Mindestlohnprüfung aktualisiert.");
      await refreshOverview(selectedRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const minWageIssueCount = useMemo(
    () => (runDetail?.minimumWageChecks ?? []).filter((m) => m.severity !== "OK" && m.reviewStatus === "PENDING_REVIEW").length,
    [runDetail],
  );

  const runStatusBadge = (status: string) => {
    switch (status) {
      case "LOCKED":
        return <StatusBadge tone="success" icon={Lock}>{vi ? "Đã chốt khóa" : "Gesperrt"}</StatusBadge>;
      case "TAX_CALCULATED":
        return <StatusBadge tone="info" icon={CheckCircle2}>{vi ? "Đã tính thuế PAP" : "Steuer berechnet"}</StatusBadge>;
      case "GROSS_CALCULATED":
        return <StatusBadge tone="brand" icon={Calculator}>{vi ? "Đã tính lương gộp" : "Brutto berechnet"}</StatusBadge>;
      default:
        return <StatusBadge tone="neutral">{vi ? "Bản nháp" : "Entwurf"}</StatusBadge>;
    }
  };

  const taxTreatLabel = (val: string) => {
    switch (val) {
      case "TAX_EXEMPT": return vi ? "Miễn thuế" : "Steuerfrei";
      case "FLAT_TAX": return vi ? "Thuế khoán" : "Pauschal";
      case "REVIEW_REQUIRED": return vi ? "Cần kiểm tra" : "Prüfung nötig";
      default: return vi ? "Chịu thuế TNCN" : "Steuerpflichtig";
    }
  };

  const svTreatLabel = (val: string) => {
    switch (val) {
      case "SV_EXEMPT": return vi ? "Miễn BHXH" : "SV-frei";
      case "REVIEW_REQUIRED": return vi ? "Cần kiểm tra" : "Prüfung nötig";
      default: return vi ? "Đóng BHXH" : "SV-pflichtig";
    }
  };

  const absenceStatusBadge = (status: string) => {
    switch (status) {
      case "PAID":
        return <StatusBadge tone="success">{vi ? "Trả lương" : "Vergütet"}</StatusBadge>;
      case "SKIPPED_WORKED_SAME_DAY":
        return <StatusBadge tone="info">{vi ? "Trùng ngày đi làm (không trả trùng)" : "Gearbeitet am selben Tag"}</StatusBadge>;
      case "SKIPPED_INCLUDED_IN_MONTHLY":
        return <StatusBadge tone="neutral">{vi ? "Đã gồm trong lương tháng" : "Im Monatsgehalt enthalten"}</StatusBadge>;
      case "SKIPPED_DUPLICATE_ABSENCE":
        return <StatusBadge tone="neutral">{vi ? "Chống trùng ngày nghỉ" : "Duplikat vermieden"}</StatusBadge>;
      default:
        return <StatusBadge tone="warn">{vi ? "Không hưởng lương" : "Unbezahlt"}</StatusBadge>;
    }
  };

  return (
    <div className="ui-page">
      {canWrite && (
        <PageHeroBar
          actions={
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                className="ui-btn ui-btn-secondary"
                onClick={() => {
                  setFormError(null);
                  setShowPeriodModal(true);
                }}
              >
                <CalendarPlus size={15} />
                {vi ? "Mở kỳ lương" : "Periode anlegen"}
              </button>
              <button
                type="button"
                className="ui-btn ui-btn-primary"
                onClick={() => {
                  setFormError(null);
                  if (overview?.periods[0]) setRunPeriodId(overview.periods[0].periodId);
                  setShowRunModal(true);
                }}
              >
                <Calculator size={15} />
                {vi ? "Chạy bảng lương gộp" : "Bruttolauf starten"}
              </button>
            </div>
          }
        />
      )}

      <KpiStrip columns={4}>
        <KpiCard
          label={vi ? "Tổng thu nhập gộp kỳ chọn" : "Gesamtbrutto"}
          value={runDetail ? eurFmt(runDetail.run.totalGrossEur, vi) : "—"}
          hint={runDetail ? `${runDetail.period.periodCode} · #${runDetail.run.runNumber}` : vi ? "Chưa có đợt chạy" : "Kein Lauf"}
          icon={Euro}
          tone="brand"
        />
        <KpiCard
          label={vi ? "Nhân sự trong bảng lương" : "Abgerechnete Personen"}
          value={runDetail ? runDetail.employeeResults.length : 0}
          hint={runDetail ? `${runDetail.reconciliation.costCenterSummaries.length} ${vi ? "trung tâm chi phí" : "Kostenstellen"}` : undefined}
          icon={Users}
          tone="info"
        />
        <KpiCard
          label={vi ? "Cảnh báo lương tối thiểu" : "Mindestlohn-Hinweise"}
          value={minWageIssueCount}
          hint={minWageIssueCount > 0 ? (vi ? "Cần HR/Kế toán xem xét" : "Prüfung offen") : (vi ? "Đạt chuẩn quy định" : "Konform")}
          icon={AlertTriangle}
          tone={minWageIssueCount > 0 ? "warn" : "success"}
          onClick={() => setActiveTab("minwage")}
        />
        <KpiCard
          label={vi ? "Đối soát phân bổ chi phí" : "Kostenabgleich"}
          value={
            runDetail
              ? runDetail.reconciliation.balanced
                ? vi ? "Khớp 100%" : "Ausgeglichen"
                : eurFmt(runDetail.reconciliation.varianceEur, vi)
              : "—"
          }
          hint={runDetail ? `${vi ? "Trạng thái:" : "Status:"} ${runDetail.run.status}` : undefined}
          icon={Scale}
          tone={runDetail?.reconciliation.balanced ? "success" : "warn"}
          onClick={() => setActiveTab("costcenters")}
        />
      </KpiStrip>

      <div className="ui-card space-y-4">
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
                aria-label={vi ? "Đợt chạy bảng lương" : "Entgeltlauf"}
                value={selectedRunId ?? ""}
                onChange={(e) => e.target.value && selectRun(Number(e.target.value))}
              >
                {(overview?.runs ?? []).length === 0 && (
                  <option value="">{vi ? "Chưa có đợt chạy lương nào" : "Noch keine Läufe"}</option>
                )}
                {(overview?.runs ?? []).map((r) => (
                  <option key={r.payrollRunId} value={r.payrollRunId}>
                    {`${r.periodCode} · Lần #${r.runNumber} (${r.runType === "RETRO" ? (vi ? "Truy lĩnh" : "Retro") : (vi ? "Chính kỳ" : "Regulär")}) · ${eurFmt(r.totalGrossEur, vi)}`}
                  </option>
                ))}
              </select>
              {runDetail && runStatusBadge(runDetail.run.status)}
            </>
          }
          right={
            runDetail && (
              <div className="flex flex-wrap items-center gap-2">
                {canWrite && runDetail.run.status !== "LOCKED" && (
                  <>
                    <button type="button" className="ui-btn ui-btn-secondary" disabled={busy} onClick={handleRecomputeRun}>
                      <RefreshCw size={14} />
                      {vi ? "Tính lại lương gộp" : "Neu berechnen"}
                    </button>
                    {!confirmLockRun ? (
                      <button type="button" className="ui-btn ui-btn-primary" disabled={busy} onClick={() => setConfirmLockRun(true)}>
                        <Lock size={14} />
                        {vi ? "Chốt khóa kỳ lương" : "Lauf sperren"}
                      </button>
                    ) : (
                      <div className="flex items-center gap-2 rounded-lg border border-amber-300 bg-amber-50 px-2.5 py-1 text-xs">
                        <span>{vi ? "Chốt khóa kỳ này?" : "Wirklich sperren?"}</span>
                        <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" disabled={busy} onClick={handleLockRun}>
                          {vi ? "Xác nhận chốt" : "Bestätigen"}
                        </button>
                        <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" disabled={busy} onClick={() => setConfirmLockRun(false)}>
                          {vi ? "Hủy" : "Abbrechen"}
                        </button>
                      </div>
                    )}
                  </>
                )}
              </div>
            )
          }
        />

        <div className="mb-3">
          <SegmentedTabs
            ariaLabel={vi ? "Phân mục bảng lương gộp" : "Bruttolohn-Bereiche"}
            value={activeTab}
            onChange={setActiveTab}
            tabs={[
              { id: "results", label: vi ? "Bảng lương nhân viên" : "Mitarbeiter-Ergebnisse", icon: Wallet, badge: runDetail?.employeeResults.length },
              { id: "earnings", label: vi ? "Khoản thu nhập & Thưởng" : "Zulagen & Boni", icon: Coins, badge: overview?.employeeEarnings.filter((e) => e.status === "ACTIVE").length },
              { id: "absences", label: vi ? "Nghỉ phép & Lễ có lương" : "Entgeltfortzahlung", icon: FileSpreadsheet, badge: runDetail?.absencePayCalculations.length },
              { id: "minwage", label: vi ? "Kiểm tra lương tối thiểu" : "Mindestlohn", icon: Scale, badge: minWageIssueCount },
              { id: "costcenters", label: vi ? "Phân bổ chi phí" : "Kostenstellen", icon: Building2 },
            ]}
          />
        </div>

        {loading && !overview ? (
          <p className="text-sm text-[var(--muted)]">{vi ? "Đang tải dữ liệu bảng lương..." : "Lade Entgeltdaten..."}</p>
        ) : activeTab === "results" ? (
          runDetail && runDetail.employeeResults.length > 0 ? (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Hợp đồng" : "Vertrag"}</th>
                    <th>{vi ? "Lương cơ bản" : "Grundlohn"}</th>
                    <th>{vi ? "Phụ cấp SFN" : "SFN-Zuschlag"}</th>
                    <th>{vi ? "Nghỉ & Lễ có lương" : "Ausfall/Feiertag"}</th>
                    <th>{vi ? "Thưởng & Khác" : "Sonstige Bezüge"}</th>
                    <th>{vi ? "Tổng Gross" : "Brutto gesamt"}</th>
                    <th>{vi ? "Thuế đã trừ" : "Steuern"}</th>
                    <th>{vi ? "Chi tiết" : "Details"}</th>
                  </tr>
                </thead>
                <tbody>
                  {runDetail.employeeResults.map((r) => (
                    <tr key={r.resultId}>
                      <td>
                        <strong>{r.employeeName}</strong>
                        <div className="text-xs text-[var(--muted)]">{r.employeeCode}</div>
                      </td>
                      <td>
                        <StatusBadge tone="neutral">{r.payType === "MONTHLY" ? (vi ? "Lương tháng" : "Monatsgehalt") : (vi ? "Theo giờ" : "Stundenlohn")}</StatusBadge>
                      </td>
                      <td>{eurFmt(r.basePayEur, vi)}</td>
                      <td>{eurFmt(r.allowancesEur, vi)}</td>
                      <td>{eurFmt(r.paidAbsenceEur, vi)}</td>
                      <td>{eurFmt(r.otherEarningsEur, vi)}</td>
                      <td><strong>{eurFmt(r.grossPayEur, vi)}</strong></td>
                      <td>{r.incomeTaxEur > 0 ? eurFmt(r.incomeTaxEur, vi) : "—"}</td>
                      <td>
                        <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => setInspectResult(r)}>
                          {vi ? `Xem ${r.items.length} dòng` : `${r.items.length} Positionen`}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          ) : (
            <EmptyPanel
              icon={Wallet}
              title={vi ? "Chưa có dữ liệu tính lương gộp" : "Noch keine Bruttoergebnisse"}
              description={vi ? "Nhấn \"Chạy bảng lương gộp\" để tổng hợp công duyệt, lương hợp đồng, phụ cấp SFN và nghỉ có lương." : "Starten Sie einen Bruttolauf zur Berechnung."}
            />
          )
        ) : activeTab === "earnings" ? (
          <div className="space-y-4">
            {canWrite && (
              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  className="ui-btn ui-btn-secondary"
                  onClick={openCreateEarningType}
                >
                  <Plus size={14} />
                  {vi ? "Thêm loại thu nhập" : "Vergütungsart anlegen"}
                </button>
                <button
                  type="button"
                  className="ui-btn ui-btn-primary"
                  onClick={() => {
                    setFormError(null);
                    setShowEmployeeEarningModal(true);
                  }}
                >
                  <Plus size={14} />
                  {vi ? "Gán thưởng / trợ cấp cho nhân viên" : "Zulage / Bonus zuweisen"}
                </button>
              </div>
            )}

            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Khoản thu nhập" : "Vergütungsart"}</th>
                    <th>{vi ? "Tần suất" : "Turnus"}</th>
                    <th>{vi ? "Tính chất Thuế / BHXH" : "Steuer & SV"}</th>
                    <th>{vi ? "Số tiền" : "Betrag"}</th>
                    <th>{vi ? "Hiệu lực" : "Gültigkeit"}</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {(overview?.employeeEarnings ?? []).map((ee) => (
                    <tr key={ee.employeeEarningId}>
                      <td>
                        <strong>{ee.employeeName}</strong>
                        <div className="text-xs text-[var(--muted)]">{ee.employeeCode}</div>
                      </td>
                      <td>
                        <strong>{vi ? ee.earningNameVi : ee.earningNameDe}</strong>
                        <div className="text-xs text-[var(--muted)]">{ee.earningCode}</div>
                      </td>
                      <td>{ee.frequency === "ONE_TIME" ? (vi ? "Một lần" : "Einmalig") : (vi ? "Định kỳ hàng tháng" : "Wiederkehrend")}</td>
                      <td>
                        <div className="flex flex-wrap gap-1 justify-center">
                          <StatusBadge tone={ee.incomeTaxTreatment === "TAX_EXEMPT" ? "success" : "info"}>{taxTreatLabel(ee.incomeTaxTreatment)}</StatusBadge>
                          <StatusBadge tone={ee.socialInsuranceTreatment === "SV_EXEMPT" ? "success" : "neutral"}>{svTreatLabel(ee.socialInsuranceTreatment)}</StatusBadge>
                        </div>
                      </td>
                      <td><strong>{eurFmt(ee.amountEur, vi)}</strong></td>
                      <td>{ee.validFrom}{ee.validTo ? ` → ${ee.validTo}` : ""}</td>
                      <td>
                        {ee.status === "ACTIVE" ? (
                          canWrite ? (
                            confirmCancelEarningId === ee.employeeEarningId ? (
                              <div className="flex flex-wrap gap-1 justify-center">
                                <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" disabled={busy} onClick={() => handleCancelEmployeeEarning(ee.employeeEarningId)}>
                                  {vi ? "Xác nhận hủy" : "Ja"}
                                </button>
                                <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => setConfirmCancelEarningId(null)}>
                                  {vi ? "Thôi" : "Nein"}
                                </button>
                              </div>
                            ) : (
                              <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => setConfirmCancelEarningId(ee.employeeEarningId)}>
                                {vi ? "Ngừng chi trả" : "Beenden"}
                              </button>
                            )
                          ) : <StatusBadge tone="success">{vi ? "Đang áp dụng" : "Aktiv"}</StatusBadge>
                        ) : (
                          <StatusBadge tone="neutral">{vi ? "Đã hủy" : "Storniert"}</StatusBadge>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>

            <div className="pt-2">
              <h3 className="mb-2 text-sm font-semibold">{vi ? "Danh mục loại thu nhập đang cấu hình" : "Konfigurierte Vergütungsarten"}</h3>
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Mã" : "Code"}</th>
                      <th>{vi ? "Tên khoản" : "Bezeichnung"}</th>
                      <th>{vi ? "Loại" : "Turnus"}</th>
                      <th>{vi ? "Thuế TNCN" : "Steuer"}</th>
                      <th>{vi ? "Bảo hiểm" : "SV"}</th>
                      <th>{vi ? "Tính vào lương tối thiểu" : "MiLoG-relevant"}</th>
                      <th>{vi ? "Mặc định" : "Standard"}</th>
                      {canWrite && <th>{vi ? "Thao tác" : "Aktionen"}</th>}
                    </tr>
                  </thead>
                  <tbody>
                    {(overview?.earningTypes ?? []).map((et) => (
                      <tr key={et.earningTypeId}>
                        <td><code>{et.code}</code></td>
                        <td><strong>{vi ? et.nameVi : et.nameDe}</strong></td>
                        <td>{et.frequency === "ONE_TIME" ? (vi ? "Một lần" : "Einmalig") : (vi ? "Định kỳ" : "Monatlich")}</td>
                        <td>{taxTreatLabel(et.incomeTaxTreatment)}</td>
                        <td>{svTreatLabel(et.socialInsuranceTreatment)}</td>
                        <td>{et.countsForMinWage ? (vi ? "Có" : "Ja") : (vi ? "Không" : "Nein")}</td>
                        <td>{eurFmt(et.defaultAmountEur, vi)}</td>
                        {canWrite && (
                          <td>
                            {confirmDeleteEarningTypeId === et.earningTypeId ? (
                              <div className="flex flex-wrap gap-1 justify-center">
                                <button
                                  type="button"
                                  disabled={busy}
                                  onClick={() => void handleDeleteEarningType(et.earningTypeId)}
                                  className="ui-btn ui-btn-sm"
                                  style={{ background: "#b4473a", color: "#fff", border: "1px solid #9c362a" }}
                                >
                                  <Trash2 size={13} />
                                  {vi ? "Xác nhận xóa" : "Löschen"}
                                </button>
                                <button
                                  type="button"
                                  disabled={busy}
                                  onClick={() => setConfirmDeleteEarningTypeId(null)}
                                  className="ui-btn ui-btn-secondary ui-btn-sm"
                                >
                                  {vi ? "Hủy" : "Nein"}
                                </button>
                              </div>
                            ) : (
                              <div className="flex flex-wrap gap-1.5 justify-center">
                                <button
                                  type="button"
                                  onClick={() => openEditEarningType(et)}
                                  className="ui-btn ui-btn-secondary ui-btn-sm"
                                >
                                  <Pencil size={13} />
                                  {vi ? "Chỉnh sửa" : "Bearbeiten"}
                                </button>
                                <button
                                  type="button"
                                  onClick={() => setConfirmDeleteEarningTypeId(et.earningTypeId)}
                                  className="ui-btn ui-btn-secondary ui-btn-sm"
                                  style={{ color: "#b4473a", borderColor: "rgba(180, 71, 58, 0.28)" }}
                                >
                                  <Trash2 size={13} />
                                  {vi ? "Xóa" : "Löschen"}
                                </button>
                              </div>
                            )}
                          </td>
                        )}
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            </div>
          </div>
        ) : activeTab === "absences" ? (
          runDetail && runDetail.absencePayCalculations.length > 0 ? (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Nguồn phát sinh" : "Quelle"}</th>
                    <th>{vi ? "Ngày" : "Datum"}</th>
                    <th>{vi ? "Thời lượng" : "Minuten"}</th>
                    <th>{vi ? "Đơn giá" : "Stundensatz"}</th>
                    <th>{vi ? "Thành tiền" : "Betrag"}</th>
                    <th>{vi ? "Xử lý chống trùng" : "Status / Abgleich"}</th>
                    <th>{vi ? "Ghi chú nghiệp vụ" : "Hinweis"}</th>
                  </tr>
                </thead>
                <tbody>
                  {runDetail.absencePayCalculations.map((ap) => (
                    <tr key={ap.calcId}>
                      <td>
                        <strong>{ap.employeeName}</strong>
                        <div className="text-xs text-[var(--muted)]">{ap.employeeCode}</div>
                      </td>
                      <td>
                        {ap.sourceType === "LEAVE"
                          ? vi ? "Nghỉ phép / bù" : "Urlaub"
                          : ap.sourceType === "SICKNESS"
                            ? vi ? "Nghỉ ốm (EntgFG)" : "Krankheit"
                            : vi ? "Ngày lễ luật định" : "Feiertag"}
                      </td>
                      <td>{ap.absenceDate}</td>
                      <td>{ap.paidMinutes}p</td>
                      <td>{eurFmt(ap.hourlyRateEur, vi)}/h</td>
                      <td><strong>{eurFmt(ap.grossAmountEur, vi)}</strong></td>
                      <td>{absenceStatusBadge(ap.status)}</td>
                      <td className="text-xs text-[var(--muted)]">{ap.dedupReason ?? "—"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          ) : (
            <EmptyPanel
              icon={FileSpreadsheet}
              title={vi ? "Không có ngày nghỉ hoặc ngày lễ cần tính bổ sung trong kỳ" : "Keine Ausfalltage berechnet"}
              description={vi ? "Các ngày nghỉ phép duyệt, nghỉ ốm eAU và ngày lễ trùng với công thực tế sẽ được kiểm tra và hiển thị ở đây." : "Genehmigte Abwesenheiten und Feiertage erscheinen hier."}
            />
          )
        ) : activeTab === "minwage" ? (
          runDetail && runDetail.minimumWageChecks.length > 0 ? (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Sàn tối thiểu" : "Gesetzl. MiLoG"}</th>
                    <th>{vi ? "Mức quy đổi thực tế" : "Effektiver Satz"}</th>
                    <th>{vi ? "Thu nhập tính chuẩn" : "Relevantes Brutto"}</th>
                    <th>{vi ? "Tổng giờ" : "Stunden"}</th>
                    <th>{vi ? "Chênh lệch bù" : "Fehlbetrag"}</th>
                    <th>{vi ? "Mức độ" : "Einstufung"}</th>
                    <th>{vi ? "Trạng thái rà soát" : "Prüfung"}</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {runDetail.minimumWageChecks.map((m) => (
                    <tr key={m.checkId}>
                      <td>
                        <strong>{m.employeeName}</strong>
                        <div className="text-xs text-[var(--muted)]">{m.employeeCode}</div>
                      </td>
                      <td>{eurFmt(m.statutoryMinWageEur, vi)}/h</td>
                      <td><strong>{eurFmt(m.effectiveHourlyRateEur, vi)}/h</strong></td>
                      <td>{eurFmt(m.qualifyingGrossEur, vi)}</td>
                      <td>{Number(m.totalHours).toFixed(2)}h</td>
                      <td>{m.shortfallEur > 0 ? <span className="font-semibold text-red-700">{eurFmt(m.shortfallEur, vi)}</span> : "0,00 €"}</td>
                      <td>
                        <StatusBadge tone={m.severity === "RISK" ? "danger" : m.severity === "WARNING" ? "warn" : "success"}>
                          {m.severity === "RISK" ? (vi ? "Nguy cơ vi phạm" : "Risiko") : m.severity === "WARNING" ? (vi ? "Cần theo dõi" : "Warnung") : (vi ? "Đạt chuẩn" : "OK")}
                        </StatusBadge>
                      </td>
                      <td>
                        <StatusBadge tone={m.reviewStatus === "OK" || m.reviewStatus === "RESOLVED" || m.reviewStatus === "ACKNOWLEDGED" ? "success" : "warn"}>
                          {m.reviewStatus === "PENDING_REVIEW"
                            ? (vi ? "Chờ HR/Kế toán duyệt" : "Offen")
                            : m.reviewStatus === "RESOLVED"
                              ? (vi ? "Đã xử lý" : "Geklärt")
                              : m.reviewStatus === "ACKNOWLEDGED"
                                ? (vi ? "Đã ghi nhận" : "Bestätigt")
                                : (vi ? "Đạt chuẩn" : "OK")}
                        </StatusBadge>
                        {m.resolutionNotes && <div className="text-xs text-[var(--muted)]">{m.resolutionNotes}</div>}
                      </td>
                      <td>
                        {canWrite && m.severity !== "OK" && (
                          <button
                            type="button"
                            className="ui-btn ui-btn-secondary ui-btn-sm"
                            onClick={() => {
                              setFormError(null);
                              setReviewTarget(m);
                              setReviewStatus("RESOLVED");
                              setReviewNotes(m.resolutionNotes ?? "");
                            }}
                          >
                            {vi ? "Xử lý" : "Prüfen"}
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
            <EmptyPanel icon={Scale} title={vi ? "Chưa có dữ liệu rà soát lương tối thiểu" : "Keine Prüfdaten vorhanden"} />
          )
        ) : (
          <div className="space-y-4">
            {canWrite && (
              <div className="flex justify-end">
                <button
                  type="button"
                  className="ui-btn ui-btn-secondary"
                  onClick={openCreateCostCenter}
                >
                  <Plus size={14} />
                  {vi ? "Thêm trung tâm chi phí" : "Kostenstelle anlegen"}
                </button>
              </div>
            )}

            {runDetail && (
              <>
                <div className="ui-table-card">
                  <div className="ui-table-scroll">
                    <table className="ui-table">
                    <thead>
                      <tr>
                        <th>{vi ? "Trung tâm chi phí" : "Kostenstelle"}</th>
                        <th>{vi ? "Chi nhánh thực tế" : "Standort"}</th>
                        <th>{vi ? "Số nhân viên" : "Personen"}</th>
                        <th>{vi ? "Giờ làm" : "Stunden"}</th>
                        <th>{vi ? "Lương cơ bản" : "Grundlohn"}</th>
                        <th>{vi ? "Nghỉ có lương" : "Ausfallzeit"}</th>
                        <th>{vi ? "Phụ cấp SFN" : "Zuschläge"}</th>
                        <th>{vi ? "Khác" : "Sonstiges"}</th>
                        <th>{vi ? "Tổng Gross phân bổ" : "Gesamtbrutto"}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {runDetail.reconciliation.costCenterSummaries.map((cs, idx) => (
                        <tr key={`${cs.costCenterCode}-${cs.branchId}-${idx}`}>
                          <td>
                            <strong>{cs.costCenterCode}</strong>
                            <div className="text-xs text-[var(--muted)]">{cs.costCenterName}</div>
                          </td>
                          <td>{cs.branchName}</td>
                          <td>{cs.employeeCount}</td>
                          <td>{Number(cs.workedHours).toFixed(2)}h</td>
                          <td>{eurFmt(cs.baseGrossEur, vi)}</td>
                          <td>{eurFmt(cs.absencePayEur, vi)}</td>
                          <td>{eurFmt(cs.allowancesEur, vi)}</td>
                          <td>{eurFmt(cs.otherEarningsEur, vi)}</td>
                          <td><strong>{eurFmt(cs.totalGrossEur, vi)}</strong></td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                  </div>
                </div>

                <div className="rounded-xl border border-[var(--border)] bg-[var(--surface-soft)] p-3 text-xs">
                  <strong>{vi ? "Đối soát tổng bảng lương:" : "Abstimmungsbericht:"}</strong>{" "}
                  {vi ? "Tổng bảng lương nhân viên" : "Summe Ergebnisse"} = <strong>{eurFmt(runDetail.reconciliation.employeeResultsTotalGrossEur, vi)}</strong> ·{" "}
                  {vi ? "Tổng phân bổ trung tâm chi phí" : "Summe Kostenstellen"} = <strong>{eurFmt(runDetail.reconciliation.allocatedTotalGrossEur, vi)}</strong> ·{" "}
                  {vi ? "Chênh lệch" : "Differenz"} = <strong>{eurFmt(runDetail.reconciliation.varianceEur, vi)}</strong>
                </div>
              </>
            )}

            {(overview?.costCenters?.length ?? 0) > 0 && (
              <div>
                <h3 className="mb-2 text-sm font-semibold">{vi ? "Danh mục trung tâm chi phí" : "Kostenstellen-Verzeichnis"}</h3>
                <div className="ui-table-card">
                  <div className="ui-table-scroll">
                    <table className="ui-table">
                    <thead>
                      <tr>
                        <th>{vi ? "Mã" : "Code"}</th>
                        <th>{vi ? "Tên trung tâm chi phí" : "Bezeichnung"}</th>
                        <th>{vi ? "Bộ phận" : "Abteilung"}</th>
                        <th>{vi ? "Trạng thái" : "Status"}</th>
                        {canWrite && <th>{vi ? "Thao tác" : "Aktionen"}</th>}
                      </tr>
                    </thead>
                    <tbody>
                      {(overview?.costCenters ?? []).map((cc) => (
                        <tr key={cc.costCenterId}>
                          <td><code>{cc.code}</code></td>
                          <td><strong>{vi ? cc.nameVi : cc.nameDe}</strong></td>
                          <td>{cc.departmentCode ?? "—"}</td>
                          <td>
                            <StatusBadge tone={cc.active ? "success" : "neutral"}>
                              {cc.active ? (vi ? "Hoạt động" : "Aktiv") : (vi ? "Ngừng" : "Inaktiv")}
                            </StatusBadge>
                          </td>
                          {canWrite && (
                            <td>
                              {confirmDeleteCostCenterId === cc.costCenterId ? (
                                <div className="flex flex-wrap gap-1 justify-center">
                                  <button
                                    type="button"
                                    disabled={busy}
                                    onClick={() => void handleDeleteCostCenter(cc.costCenterId)}
                                    className="ui-btn ui-btn-sm"
                                    style={{ background: "#b4473a", color: "#fff", border: "1px solid #9c362a" }}
                                  >
                                    <Trash2 size={13} />
                                    {vi ? "Xác nhận xóa" : "Löschen"}
                                  </button>
                                  <button
                                    type="button"
                                    disabled={busy}
                                    onClick={() => setConfirmDeleteCostCenterId(null)}
                                    className="ui-btn ui-btn-secondary ui-btn-sm"
                                  >
                                    {vi ? "Hủy" : "Nein"}
                                  </button>
                                </div>
                              ) : (
                                <div className="flex flex-wrap gap-1.5 justify-center">
                                  <button
                                    type="button"
                                    onClick={() => openEditCostCenter(cc)}
                                    className="ui-btn ui-btn-secondary ui-btn-sm"
                                  >
                                    <Pencil size={13} />
                                    {vi ? "Chỉnh sửa" : "Bearbeiten"}
                                  </button>
                                  <button
                                    type="button"
                                    onClick={() => setConfirmDeleteCostCenterId(cc.costCenterId)}
                                    className="ui-btn ui-btn-secondary ui-btn-sm"
                                    style={{ color: "#b4473a", borderColor: "rgba(180, 71, 58, 0.28)" }}
                                  >
                                    <Trash2 size={13} />
                                    {vi ? "Xóa" : "Löschen"}
                                  </button>
                                </div>
                              )}
                            </td>
                          )}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                  </div>
                </div>
              </div>
            )}
          </div>
        )}
      </div>

      {/* Modal: Open Payroll Period */}
      <Modal open={showPeriodModal} title={vi ? "Mở kỳ tính lương mới" : "Neue Abrechnungsperiode"} onClose={() => setShowPeriodModal(false)}>
          <form onSubmit={handleCreatePeriod} noValidate>
            <div className="modal-body">
              <ModalAlert message={formError} />
              <fieldset className="editor-body" disabled={busy}>
                <label>
                  <span>{vi ? "Mã kỳ lương (YYYY-MM)" : "Periode (YYYY-MM)"}</span>
                  <input value={periodCode} onChange={(e) => setPeriodCode(e.target.value)} required placeholder="2026-12" />
                </label>
                <div className="grid grid-cols-2 gap-3">
                  <label>
                    <span>{vi ? "Từ ngày" : "Beginn"}</span>
                    <input type="date" value={periodStart} onChange={(e) => setPeriodStart(e.target.value)} required />
                  </label>
                  <label>
                    <span>{vi ? "Đến ngày" : "Ende"}</span>
                    <input type="date" value={periodEnd} onChange={(e) => setPeriodEnd(e.target.value)} required />
                  </label>
                </div>
                <label>
                  <span>{vi ? "Ngày dự kiến chi trả" : "Zahlungsfälligkeit"}</span>
                  <input type="date" value={paymentDueDate} onChange={(e) => setPaymentDueDate(e.target.value)} />
                </label>
              </fieldset>
            </div>
            <div className="modal-footer">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowPeriodModal(false)}>{vi ? "Đóng" : "Schließen"}</button>
              <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Tạo kỳ lương" : "Anlegen"}</button>
            </div>
          </form>
        </Modal>

      {/* Modal: Run Gross Payroll */}
      <Modal open={showRunModal} title={vi ? "Khởi tạo & chạy bảng lương gộp" : "Bruttolauf starten"} onClose={() => setShowRunModal(false)}>
          <form onSubmit={handleCreateRun} noValidate>
            <div className="modal-body">
              <ModalAlert message={formError} />
              <fieldset className="editor-body" disabled={busy}>
                <label>
                  <span>{vi ? "Kỳ tính lương" : "Abrechnungsperiode"}</span>
                  <select value={runPeriodId} onChange={(e) => setRunPeriodId(Number(e.target.value))} required>
                    {(overview?.periods ?? []).map((p) => (
                      <option key={p.periodId} value={p.periodId}>
                        {`${p.periodCode} (${p.periodStart} → ${p.periodEnd}) · ${p.status}`}
                      </option>
                    ))}
                  </select>
                </label>
                <label>
                  <span>{vi ? "Loại đợt chạy" : "Lauf-Typ"}</span>
                  <select value={runType} onChange={(e) => setRunType(e.target.value as "REGULAR" | "RETRO")}>
                    <option value="REGULAR">{vi ? "Chạy chính kỳ (REGULAR)" : "Regulärer Lauf"}</option>
                    <option value="RETRO">{vi ? "Truy lĩnh / Tính lại lịch sử (RETRO)" : "Nachberechnung (Retro)"}</option>
                  </select>
                </label>
                <label>
                  <span>{vi ? "Ghi chú đợt chạy" : "Notizen"}</span>
                  <input value={runNotes} onChange={(e) => setRunNotes(e.target.value)} placeholder={vi ? "VD: Tổng hợp công cuối tháng" : "Optionale Notiz"} />
                </label>
              </fieldset>
            </div>
            <div className="modal-footer">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowRunModal(false)}>{vi ? "Đóng" : "Schließen"}</button>
              <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Tính bảng lương gộp" : "Berechnen"}</button>
            </div>
          </form>
        </Modal>

      {/* Modal: Itemized Result Detail */}
      <Modal open={!!inspectResult} title={inspectResult ? `${vi ? "Chi tiết thu nhập" : "Entgeltnachweis"} · ${inspectResult.employeeName}` : ""} onClose={() => setInspectResult(null)}>
        {inspectResult && (
          <>
          <div className="modal-body">
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Khoản mục" : "Position"}</th>
                    <th>{vi ? "Số lượng" : "Menge"}</th>
                    <th>{vi ? "Đơn giá" : "Satz"}</th>
                    <th>{vi ? "Thuế / BHXH" : "Steuer / SV"}</th>
                    <th>{vi ? "Miễn thuế" : "Steuerfrei"}</th>
                    <th>{vi ? "Thành tiền" : "Betrag"}</th>
                  </tr>
                </thead>
                <tbody>
                  {inspectResult.items.map((it) => (
                    <tr key={it.itemId}>
                      <td>
                        <strong>{it.description}</strong>
                        <div className="text-xs text-[var(--muted)]">{it.itemCode}{it.costCenterCode ? ` · ${it.costCenterCode}` : ""}</div>
                      </td>
                      <td>{Number(it.quantity ?? 1).toFixed(2)}</td>
                      <td>{eurFmt(it.rateEur, vi)}</td>
                      <td className="text-xs">{taxTreatLabel(it.incomeTaxTreatment)} / {svTreatLabel(it.socialInsuranceTreatment)}</td>
                      <td>{eurFmt(it.taxExemptAmountEur, vi)}</td>
                      <td><strong>{eurFmt(it.amountEur, vi)}</strong></td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-primary" onClick={() => setInspectResult(null)}>{vi ? "Đóng" : "Schließen"}</button>
          </div>
          </>
        )}
      </Modal>

      {/* Modal: Earning Type */}
      <Modal
        open={showEarningTypeModal}
        title={
          editingEarningTypeId != null
            ? (vi ? "Chỉnh sửa loại thu nhập" : "Vergütungsart bearbeiten")
            : (vi ? "Thêm loại thu nhập mới" : "Neue Vergütungsart")
        }
        onClose={() => {
          setShowEarningTypeModal(false);
          setEditingEarningTypeId(null);
        }}
      >
          <form onSubmit={handleSaveEarningType} noValidate>
            <div className="modal-body">
              <ModalAlert message={formError} />
              <fieldset className="editor-body" disabled={busy}>
                <label>
                  <span>{vi ? "Mã khoản thu nhập" : "Code"}</span>
                  <input value={etCode} onChange={(e) => setEtCode(e.target.value)} required placeholder="MEAL_VOUCHER" />
                </label>
                <label>
                  <span>{vi ? "Tên tiếng Việt" : "Name (VI)"}</span>
                  <input value={etNameVi} onChange={(e) => setEtNameVi(e.target.value)} required placeholder="Phiếu ăn trưa điện tử" />
                </label>
                <label>
                  <span>{vi ? "Tên tiếng Đức" : "Bezeichnung (DE)"}</span>
                  <input value={etNameDe} onChange={(e) => setEtNameDe(e.target.value)} placeholder="Essenszuschuss" />
                </label>
                <div className="grid grid-cols-2 gap-3">
                  <label>
                    <span>{vi ? "Tần suất" : "Turnus"}</span>
                    <select value={etFreq} onChange={(e) => setEtFreq(e.target.value as "RECURRING" | "ONE_TIME")}>
                      <option value="RECURRING">{vi ? "Định kỳ hàng tháng" : "Wiederkehrend"}</option>
                      <option value="ONE_TIME">{vi ? "Một lần" : "Einmalig"}</option>
                    </select>
                  </label>
                  <label>
                    <span>{vi ? "Mức mặc định (EUR)" : "Standardbetrag"}</span>
                    <input type="number" step="0.01" min="0" value={etDefaultAmt} onChange={(e) => setEtDefaultAmt(e.target.value)} required />
                  </label>
                </div>
                <div className="grid grid-cols-2 gap-3">
                  <label>
                    <span>{vi ? "Quy tắc thuế TNCN" : "Steuerbehandlung"}</span>
                    <select value={etTaxTreat} onChange={(e) => setEtTaxTreat(e.target.value)}>
                      <option value="TAXABLE">{vi ? "Chịu thuế TNCN" : "Steuerpflichtig"}</option>
                      <option value="TAX_EXEMPT">{vi ? "Miễn thuế" : "Steuerfrei"}</option>
                      <option value="FLAT_TAX">{vi ? "Thuế khoán" : "Pauschal"}</option>
                      <option value="REVIEW_REQUIRED">{vi ? "Cần kiểm tra" : "Prüfung nötig"}</option>
                    </select>
                  </label>
                  <label>
                    <span>{vi ? "Quy tắc BHXH" : "SV-Behandlung"}</span>
                    <select value={etSvTreat} onChange={(e) => setEtSvTreat(e.target.value)}>
                      <option value="SV_SUBJECT">{vi ? "Đóng BHXH" : "SV-pflichtig"}</option>
                      <option value="SV_EXEMPT">{vi ? "Miễn BHXH" : "SV-frei"}</option>
                      <option value="REVIEW_REQUIRED">{vi ? "Cần kiểm tra" : "Prüfung nötig"}</option>
                    </select>
                  </label>
                </div>
                <label className="flex items-center gap-2 pt-1">
                  <input type="checkbox" checked={etMinWage} onChange={(e) => setEtMinWage(e.target.checked)} />
                  <span>{vi ? "Tính vào tổng thu nhập xét lương tối thiểu" : "Auf Mindestlohn anrechenbar"}</span>
                </label>
              </fieldset>
            </div>
            <div className="modal-footer">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowEarningTypeModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
              <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Lưu loại thu nhập" : "Speichern"}</button>
            </div>
          </form>
        </Modal>

      {/* Modal: Assign Employee Earning */}
      <Modal open={showEmployeeEarningModal} title={vi ? "Gán khoản thưởng / phụ cấp cho nhân viên" : "Zulage / Bonus zuweisen"} onClose={() => setShowEmployeeEarningModal(false)}>
          <form onSubmit={handleCreateEmployeeEarning} noValidate>
            <div className="modal-body">
              <ModalAlert message={formError} />
              <fieldset className="editor-body" disabled={busy}>
                <label>
                  <span>{vi ? "Nhân viên" : "Mitarbeitende"}</span>
                  <select value={eeEmployeeId} onChange={(e) => setEeEmployeeId(Number(e.target.value))} required>
                    {(overview?.employees ?? []).map((emp) => (
                      <option key={emp.employeeId} value={emp.employeeId}>{`${emp.displayName} (${emp.employeeCode})`}</option>
                    ))}
                  </select>
                </label>
                <label>
                  <span>{vi ? "Loại khoản thu nhập" : "Vergütungsart"}</span>
                  <select value={eeTypeId} onChange={(e) => setEeTypeId(Number(e.target.value))} required>
                    {(overview?.earningTypes ?? []).map((et) => (
                      <option key={et.earningTypeId} value={et.earningTypeId}>{`${vi ? et.nameVi : et.nameDe} (${et.frequency})`}</option>
                    ))}
                  </select>
                </label>
                <div className="grid grid-cols-2 gap-3">
                  <label>
                    <span>{vi ? "Số tiền (EUR)" : "Betrag (EUR)"}</span>
                    <input type="number" step="0.01" min="0.01" value={eeAmount} onChange={(e) => setEeAmount(e.target.value)} required />
                  </label>
                  <label>
                    <span>{vi ? "Chi nhánh phân bổ" : "Niederlassung"}</span>
                    <select value={eeBranchId} onChange={(e) => setEeBranchId(e.target.value)}>
                      <option value="">{vi ? "Theo phân công chính" : "Hauptstandort"}</option>
                      {entityBranches.map((b) => (
                        <option key={b.id} value={b.id}>{b.name}</option>
                      ))}
                    </select>
                  </label>
                </div>
                <div className="grid grid-cols-2 gap-3">
                  <label>
                    <span>{vi ? "Hiệu lực từ" : "Gültig ab"}</span>
                    <input type="date" value={eeValidFrom} onChange={(e) => setEeValidFrom(e.target.value)} required />
                  </label>
                  <label>
                    <span>{vi ? "Đến ngày (tùy chọn)" : "Gültig bis"}</span>
                    <input type="date" value={eeValidTo} onChange={(e) => setEeValidTo(e.target.value)} />
                  </label>
                </div>
                <label>
                  <span>{vi ? "Áp dụng riêng cho kỳ (với khoản 1 lần)" : "Zielperiode"}</span>
                  <select value={eeTargetPeriodId} onChange={(e) => setEeTargetPeriodId(e.target.value)}>
                    <option value="">{vi ? "Tự khớp theo ngày hiệu lực" : "Nach Gültigkeitsdatum"}</option>
                    {(overview?.periods ?? []).map((p) => (
                      <option key={p.periodId} value={p.periodId}>{p.periodCode}</option>
                    ))}
                  </select>
                </label>
                <label>
                  <span>{vi ? "Ghi chú" : "Notiz"}</span>
                  <input value={eeNotes} onChange={(e) => setEeNotes(e.target.value)} />
                </label>
              </fieldset>
            </div>
            <div className="modal-footer">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowEmployeeEarningModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
              <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Lưu khoản thu nhập" : "Zuweisen"}</button>
            </div>
          </form>
        </Modal>

      {/* Modal: Review Minimum Wage Check */}
      <Modal open={!!reviewTarget} title={reviewTarget ? `${vi ? "Xử lý cảnh báo lương tối thiểu" : "Mindestlohn prüfen"} · ${reviewTarget.employeeName}` : ""} onClose={() => setReviewTarget(null)}>
        {reviewTarget && (
          <form onSubmit={handleReviewMinWage} noValidate>
            <div className="modal-body">
              <ModalAlert message={formError} />
              <fieldset className="editor-body" disabled={busy}>
                <p className="text-sm">
                  {vi ? "Đơn giá quy đổi:" : "Effektiver Satz:"} <strong>{eurFmt(reviewTarget.effectiveHourlyRateEur, vi)}/h</strong> ·{" "}
                  {vi ? "Sàn luật định:" : "Mindestlohn:"} <strong>{eurFmt(reviewTarget.statutoryMinWageEur, vi)}/h</strong>
                </p>
                <label>
                  <span>{vi ? "Kết luận rà soát" : "Ergebnis"}</span>
                  <select value={reviewStatus} onChange={(e) => setReviewStatus(e.target.value as "RESOLVED" | "ACKNOWLEDGED")}>
                    <option value="RESOLVED">{vi ? "Đã xử lý / điều chỉnh bổ sung" : "Geklärt / Behoben"}</option>
                    <option value="ACKNOWLEDGED">{vi ? "Đã ghi nhận giải trình" : "Zur Kenntnis genommen"}</option>
                  </select>
                </label>
                <label>
                  <span>{vi ? "Ghi chú giải trình (HR / Kế toán)" : "Begründung"}</span>
                  <textarea value={reviewNotes} onChange={(e) => setReviewNotes(e.target.value)} rows={3} required />
                </label>
              </fieldset>
            </div>
            <div className="modal-footer">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setReviewTarget(null)}>{vi ? "Đóng" : "Abbrechen"}</button>
              <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Lưu rà soát" : "Speichern"}</button>
            </div>
          </form>
        )}
      </Modal>

      {/* Modal: Cost Center */}
      <Modal
        open={showCostCenterModal}
        title={
          editingCostCenterId != null
            ? (vi ? "Chỉnh sửa trung tâm chi phí" : "Kostenstelle bearbeiten")
            : (vi ? "Thêm trung tâm chi phí" : "Neue Kostenstelle")
        }
        onClose={() => {
          setShowCostCenterModal(false);
          setEditingCostCenterId(null);
        }}
      >
          <form onSubmit={handleSaveCostCenter} noValidate>
            <div className="modal-body">
              <ModalAlert message={formError} />
              <fieldset className="editor-body" disabled={busy}>
                <label>
                  <span>{vi ? "Mã trung tâm chi phí" : "Code"}</span>
                  <input value={ccCode} onChange={(e) => setCcCode(e.target.value)} required placeholder="CC-KITCHEN-01" />
                </label>
                <label>
                  <span>{vi ? "Tên tiếng Việt" : "Name"}</span>
                  <input value={ccNameVi} onChange={(e) => setCcNameVi(e.target.value)} required placeholder="Bếp trung tâm Stuttgart" />
                </label>
                <label>
                  <span>{vi ? "Chi nhánh liên kết" : "Niederlassung"}</span>
                  <select value={ccBranchId} onChange={(e) => setCcBranchId(e.target.value)}>
                    <option value="">{vi ? "Toàn pháp nhân" : "Rechtseinheitweit"}</option>
                    {entityBranches.map((b) => (
                      <option key={b.id} value={b.id}>{b.name}</option>
                    ))}
                  </select>
                </label>
                <label>
                  <span>{vi ? "Bộ phận" : "Abteilung"}</span>
                  <input value={ccDept} onChange={(e) => setCcDept(e.target.value)} placeholder="KITCHEN / SERVICE" />
                </label>
              </fieldset>
            </div>
            <div className="modal-footer">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowCostCenterModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
              <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Tạo mới" : "Anlegen"}</button>
            </div>
          </form>
        </Modal>
    </div>
  );
}
