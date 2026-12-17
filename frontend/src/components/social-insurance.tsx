import { useEffect, useMemo, useState } from "react";
import {
  Building2,
  Calculator,
  CheckCircle2,
  HeartPulse,
  Pencil,
  Percent,
  Plus,
  Scale,
  ShieldCheck,
  Sliders,
  Trash2,
  XCircle,
} from "lucide-react";
import {
  approveEmployeeDeduction,
  calculateSocialInsurance,
  createEmployeeDeduction,
  createHealthInsuranceFund,
  createSocialInsuranceRule,
  deleteHealthInsuranceFund,
  getPayrollOverview,
  getSocialInsuranceOverview,
  rejectEmployeeDeduction,
  saveInsuranceProfile,
  updateHealthInsuranceFund,
  type EmployeeDeduction,
  type EmployeeInsuranceProfile,
  type HealthInsuranceFund,
  type LegalEntity,
  type PayrollEmployeeOption,
  type PayrollRun,
  type SocialInsuranceOverview,
  type SvRunResult,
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

type SvTab = "profiles" | "contributions" | "taxSvDiff" | "rules" | "deductions";

const eurFmt = (v: number | null | undefined, vi: boolean) =>
  new Intl.NumberFormat(vi ? "vi-VN" : "de-DE", {
    style: "currency",
    currency: "EUR",
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(Number(v ?? 0));

const pctFmt = (rate: number | null | undefined) => `${(Number(rate ?? 0) * 100).toFixed(2)}%`;

export function SocialInsuranceView({
  entities,
  canWrite,
}: {
  entities: LegalEntity[];
  canWrite: boolean;
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const setNotice = useNotice();

  const [selectedEntityId, setSelectedEntityId] = useState<string>(entities[0]?.id ?? "");
  const [runs, setRuns] = useState<PayrollRun[]>([]);
  const [employees, setEmployees] = useState<PayrollEmployeeOption[]>([]);
  const [selectedRunId, setSelectedRunId] = useState<number | null>(null);
  const [selectedRuleVer, setSelectedRuleVer] = useState<string>("SV_2026_V1");
  const [overview, setOverview] = useState<SocialInsuranceOverview | null>(null);
  const [activeTab, setActiveTab] = useState<SvTab>("profiles");
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);

  // Modals
  const [showProfileModal, setShowProfileModal] = useState(false);
  const [showFundModal, setShowFundModal] = useState(false);
  const [showRuleModal, setShowRuleModal] = useState(false);
  const [showDeductionModal, setShowDeductionModal] = useState(false);
  const [rejectTarget, setRejectTarget] = useState<EmployeeDeduction | null>(null);
  const [confirmApproveId, setConfirmApproveId] = useState<number | null>(null);
  const [formError, setFormError] = useState<string | null>(null);

  // Insurance Profile editor state
  const [pfEmployeeId, setPfEmployeeId] = useState<number>(0);
  const [pfFundId, setPfFundId] = useState<string>("");
  const [pfValidFrom, setPfValidFrom] = useState("2026-01-01");
  const [pfValidTo, setPfValidTo] = useState("");
  const [pfCategory, setPfCategory] = useState("REGULAR_COMPULSORY");
  const [pfPensionCat, setPfPensionCat] = useState("SUBJECT");
  const [pfUnempCat, setPfUnempCat] = useState("SUBJECT");
  const [pfCareCat, setPfCareCat] = useState("SUBJECT");
  const [pfLegalBasis, setPfLegalBasis] = useState("Hợp đồng lao động chính thức");
  const [pfChildless, setPfChildless] = useState(false);
  const [pfChildrenCount, setPfChildrenCount] = useState("0");
  const [pfRvExMinijob, setPfRvExMinijob] = useState(false);
  const [pfVerifStatus, setPfVerifStatus] = useState("VERIFIED");

  // Fund modal state
  const [editingFundId, setEditingFundId] = useState<number | null>(null);
  const [confirmDeleteFundId, setConfirmDeleteFundId] = useState<number | null>(null);
  const [fundCode, setFundCode] = useState("");
  const [fundName, setFundName] = useState("");
  const [fundType, setFundType] = useState("STATUTORY");
  const [fundAddRate, setFundAddRate] = useState("0.0250");

  // Rule modal state
  const [ruleCode, setRuleCode] = useState("DE_SV_2026");
  const [ruleVer, setRuleVer] = useState("SV_2026_V2");
  const [ruleYear, setRuleYear] = useState("2026");
  const [ruleEffFrom, setRuleEffFrom] = useState("2026-01-01");
  const [ruleKvGen, setRuleKvGen] = useState("0.1460");
  const [ruleKvAdd, setRuleKvAdd] = useState("0.0290");
  const [rulePvBase, setRulePvBase] = useState("0.0360");
  const [ruleRvRate, setRuleRvRate] = useState("0.1860");
  const [ruleAvRate, setRuleAvRate] = useState("0.0260");
  const [ruleBbgKvPv, setRuleBbgKvPv] = useState("5812.50");
  const [ruleBbgRvAv, setRuleBbgRvAv] = useState("8450.00");
  const [ruleMiniThresh, setRuleMiniThresh] = useState("603.00");
  const [ruleMidiUpper, setRuleMidiUpper] = useState("2000.00");
  const [ruleSvevCap, setRuleSvevCap] = useState("25.00");
  const [ruleSourceRef, setRuleSourceRef] = useState("SGB IV / § 1 SvEV");

  // Deduction modal state
  const [dedEmpId, setDedEmpId] = useState<number>(0);
  const [dedCode, setDedCode] = useState("");
  const [dedCategory, setDedCategory] = useState("ADVANCE_REPAYMENT");
  const [dedDesc, setDedDesc] = useState("");
  const [dedLegalBasis, setDedLegalBasis] = useState("");
  const [dedAmount, setDedAmount] = useState("50.00");
  const [dedMaxPct, setDedMaxPct] = useState("30");
  const [dedValidFrom, setDedValidFrom] = useState("2026-12-01");
  const [rejectReason, setRejectReason] = useState("");

  const effectiveEntityId = selectedEntityId || entities[0]?.id || "";

  async function refreshAll(preferredRunId?: number | null) {
    setLoading(true);
    try {
      const pOv = await getPayrollOverview(effectiveEntityId || undefined);
      setRuns(pOv.runs);
      setEmployees(pOv.employees);
      if (pOv.employees.length > 0 && !pfEmployeeId) setPfEmployeeId(pOv.employees[0].employeeId);
      if (pOv.employees.length > 0 && !dedEmpId) setDedEmpId(pOv.employees[0].employeeId);

      const nextRunId = preferredRunId ?? selectedRunId ?? pOv.runs[0]?.payrollRunId ?? null;
      setSelectedRunId(nextRunId);

      const svOv = await getSocialInsuranceOverview(effectiveEntityId || undefined, nextRunId ?? undefined);
      setOverview(svOv);
      if (svOv.funds.length > 0 && !pfFundId) setPfFundId(String(svOv.funds[0].fundId));
      if (svOv.rules.length > 0 && !svOv.rules.some((r) => r.ruleVersion === selectedRuleVer)) {
        setSelectedRuleVer(svOv.rules[0].ruleVersion);
      }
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

  const runResult = useMemo<SvRunResult | null>(() => {
    if (!overview?.runResult || !("payrollRunId" in overview.runResult)) return null;
    return overview.runResult as SvRunResult;
  }, [overview]);

  async function handleCalculateSv() {
    if (!selectedRunId) {
      setNotice(vi ? "Vui lòng chạy bảng lương gộp trước." : "Bitte zuerst Bruttolauf berechnen.");
      return;
    }
    setBusy(true);
    try {
      const res = await calculateSocialInsurance(selectedRunId, selectedRuleVer);
      setNotice(
        vi
          ? `Đã tính BHXH (${res.ruleVersion}): Nhân viên ${eurFmt(res.totalEmployeeSvEur, true)} · Doanh nghiệp ${eurFmt(res.totalEmployerSvEur, true)}.`
          : `SV-Beiträge berechnet (${res.ruleVersion}).`,
      );
      await refreshAll(selectedRunId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  function openEditProfile(empId: number, existing?: EmployeeInsuranceProfile) {
    setFormError(null);
    setPfEmployeeId(empId);
    setPfFundId(existing?.fundId ? String(existing.fundId) : String(overview?.funds[0]?.fundId ?? ""));
    setPfValidFrom(existing?.validFrom ?? "2026-01-01");
    setPfValidTo(existing?.validTo ?? "");
    setPfCategory(existing?.insuranceCategory && existing.insuranceCategory !== "NOT_DETERMINED" ? existing.insuranceCategory : "REGULAR_COMPULSORY");
    setPfPensionCat(existing?.pensionCategory && existing.pensionCategory !== "REVIEW_REQUIRED" ? existing.pensionCategory : "SUBJECT");
    setPfUnempCat(existing?.unemploymentCategory && existing.unemploymentCategory !== "REVIEW_REQUIRED" ? existing.unemploymentCategory : "SUBJECT");
    setPfCareCat(existing?.careInsuranceCategory && existing.careInsuranceCategory !== "REVIEW_REQUIRED" ? existing.careInsuranceCategory : "SUBJECT");
    setPfLegalBasis(existing?.legalBasis ?? "Hợp đồng lao động chính thức");
    setPfChildless(Boolean(existing?.isChildlessSurcharge));
    setPfChildrenCount(String(existing?.eligibleChildrenCount ?? 0));
    setPfRvExMinijob(Boolean(existing?.rvExemptionMinijob));
    setPfVerifStatus(existing?.verificationStatus === "REJECTED" ? "VERIFIED" : existing?.verificationStatus ?? "VERIFIED");
    setShowProfileModal(true);
  }

  async function handleSaveProfile(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    if (pfLegalBasis.trim().length < 3) {
      return setFormError(vi ? "Vui lòng nhập căn cứ phân loại đối tượng BHXH (tối thiểu 3 ký tự)." : "Begründung erforderlich.");
    }
    setBusy(true);
    setFormError(null);
    try {
      await saveInsuranceProfile({
        employeeId: pfEmployeeId,
        fundId: pfFundId ? Number(pfFundId) : null,
        validFrom: pfValidFrom,
        validTo: pfValidTo || null,
        insuranceCategory: pfCategory,
        pensionCategory: pfPensionCat,
        unemploymentCategory: pfUnempCat,
        careInsuranceCategory: pfCareCat,
        verificationStatus: pfVerifStatus,
        legalBasis: pfLegalBasis.trim(),
        isChildlessSurcharge: pfChildless,
        eligibleChildrenCount: Number(pfChildrenCount || 0),
        rvExemptionMinijob: pfRvExMinijob,
      });
      setShowProfileModal(false);
      setNotice(vi ? "Đã lưu phân loại bảo hiểm xã hội." : "SV-Profil gespeichert.");
      await refreshAll(selectedRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  function openAddFundModal() {
    setEditingFundId(null);
    setFundCode("");
    setFundName("");
    setFundType("STATUTORY");
    setFundAddRate("0.0250");
    setFormError(null);
    setShowFundModal(true);
  }

  function openEditFundModal(f: HealthInsuranceFund) {
    setEditingFundId(f.fundId);
    setFundCode(f.fundCode);
    setFundName(f.fundDisplayName);
    setFundType(f.fundType);
    setFundAddRate(String(f.additionalContributionRate));
    setFormError(null);
    setConfirmDeleteFundId(null);
    setShowFundModal(true);
  }

  async function handleSaveFund(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    setBusy(true);
    setFormError(null);
    const body = {
      fundCode: fundCode.trim().toUpperCase(),
      fundDisplayName: fundName.trim(),
      fundType,
      additionalContributionRate: Number(fundAddRate || 0),
    };
    try {
      if (editingFundId != null) {
        await updateHealthInsuranceFund(editingFundId, body);
        setNotice(vi ? "Đã cập nhật quỹ bảo hiểm y tế." : "Krankenkasse aktualisiert.");
      } else {
        await createHealthInsuranceFund(body);
        setNotice(vi ? "Đã thêm quỹ bảo hiểm y tế mới." : "Krankenkasse angelegt.");
      }
      setShowFundModal(false);
      setEditingFundId(null);
      setFundCode("");
      setFundName("");
      await refreshAll(selectedRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleDeleteFund(fundId: number) {
    setBusy(true);
    try {
      await deleteHealthInsuranceFund(fundId);
      setConfirmDeleteFundId(null);
      setNotice(vi ? "Đã xóa quỹ bảo hiểm y tế." : "Krankenkasse gelöscht.");
      await refreshAll(selectedRunId);
    } catch (e) {
      setConfirmDeleteFundId(null);
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleSaveRule(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    setBusy(true);
    setFormError(null);
    try {
      await createSocialInsuranceRule({
        ruleCode: ruleCode.trim().toUpperCase(),
        ruleVersion: ruleVer.trim().toUpperCase(),
        validYear: Number(ruleYear),
        effectiveFrom: ruleEffFrom,
        kvGeneralRate: Number(ruleKvGen),
        kvReducedRate: 0.14,
        defaultKvAdditionalRate: Number(ruleKvAdd),
        pvBaseRate: Number(rulePvBase),
        pvChildlessSurchargeRate: 0.006,
        pvChildDiscountPerChild: 0.0025,
        rvRate: Number(ruleRvRate),
        avRate: Number(ruleAvRate),
        u1Rate: 0.011,
        u2Rate: 0.0024,
        insolvencyU3Rate: 0.0015,
        minijobKvEmployerFlatRate: 0.13,
        minijobRvEmployerFlatRate: 0.15,
        minijobRvEmployeeTopupRate: 0.036,
        bbgKvPvMonthlyEur: Number(ruleBbgKvPv),
        bbgRvAvMonthlyEur: Number(ruleBbgRvAv),
        minijobThresholdEur: Number(ruleMiniThresh),
        midijobUpperEur: Number(ruleMidiUpper),
        midijobFactorF: 0.6683,
        sfnSvevHourlyCapEur: Number(ruleSvevCap),
        sourceReference: ruleSourceRef,
      });
      setShowRuleModal(false);
      setSelectedRuleVer(ruleVer.trim().toUpperCase());
      setNotice(vi ? "Đã phát hành phiên bản quy tắc bảo hiểm mới." : "SV-Regelversion erstellt.");
      await refreshAll(selectedRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleSaveDeduction(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    if (dedLegalBasis.trim().length < 5) {
      return setFormError(vi ? "Khoản khấu trừ bắt buộc phải có căn cứ rõ ràng (tối thiểu 5 ký tự)." : "Rechtsgrundlage mindestens 5 Zeichen.");
    }
    setBusy(true);
    setFormError(null);
    try {
      await createEmployeeDeduction({
        employeeId: dedEmpId,
        deductionCode: dedCode.trim().toUpperCase(),
        deductionCategory: dedCategory,
        description: dedDesc.trim(),
        legalBasis: dedLegalBasis.trim(),
        amountEur: Number(dedAmount),
        maxPercentOfNet: dedMaxPct ? Number(dedMaxPct) : undefined,
        validFrom: dedValidFrom,
      });
      setShowDeductionModal(false);
      setDedCode("");
      setDedDesc("");
      setDedLegalBasis("");
      setNotice(vi ? "Đã tạo yêu cầu khấu trừ (đang chờ phê duyệt trước khi áp dụng)." : "Abzug zur Freigabe erfasst.");
      await refreshAll(selectedRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleApproveDeduction(id: number) {
    setBusy(true);
    try {
      await approveEmployeeDeduction(id);
      setConfirmApproveId(null);
      setNotice(vi ? "Đã phê duyệt khoản khấu trừ." : "Abzug freigegeben.");
      await refreshAll(selectedRunId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleRejectDeduction(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!rejectTarget) return;
    if (rejectReason.trim().length < 5) {
      return setFormError(vi ? "Vui lòng nhập lý do từ chối (tối thiểu 5 ký tự)." : "Ablehnungsgrund mindestens 5 Zeichen.");
    }
    setBusy(true);
    setFormError(null);
    try {
      await rejectEmployeeDeduction(rejectTarget.deductionId, rejectReason.trim());
      setRejectTarget(null);
      setRejectReason("");
      setNotice(vi ? "Đã từ chối khoản khấu trừ." : "Abzug abgelehnt.");
      await refreshAll(selectedRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const pendingDeductionsCount = useMemo(
    () => (overview?.deductions ?? []).filter((d) => d.approvalStatus === "PENDING_REVIEW").length,
    [overview],
  );

  const categoryLabel = (cat: string) => {
    switch (cat) {
      case "REGULAR_COMPULSORY": return vi ? "Bắt buộc thông thường" : "Regulär pflichtversichert";
      case "MIDIJOB": return vi ? "Midijob (vùng chuyển tiếp)" : "Midijob (Übergangsbereich)";
      case "MINIJOB": return vi ? "Minijob (thu nhập thấp)" : "Minijob (Geringfügig)";
      case "VOLUNTARY_STATUTORY": return vi ? "Tự nguyện công lập" : "Freiwillig gesetzlich";
      case "PRIVATE_EXEMPT": return vi ? "Bảo hiểm tư nhân (PKV)" : "Privat versichert (PKV)";
      default: return vi ? "Chưa phân loại" : "Nicht festgelegt";
    }
  };

  return (
    <div className="ui-page">
      {canWrite && (
        <PageHeroBar
          actions={
            <div className="flex flex-wrap gap-2">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => openEditProfile(employees[0]?.employeeId ?? 0)}>
                {vi ? "Phân loại bảo hiểm" : "SV-Status zuweisen"}
              </button>
              <button type="button" className="ui-btn ui-btn-primary" disabled={busy || !selectedRunId} onClick={handleCalculateSv}>
                <Calculator size={15} />
                {vi ? "Tính bảo hiểm xã hội" : "SV-Beiträge berechnen"}
              </button>
            </div>
          }
        />
      )}

      <KpiStrip columns={4}>
        <KpiCard
          label={vi ? "Phần nhân viên đóng (EE)" : "AN-Anteil gesamt"}
          value={runResult ? eurFmt(runResult.totalEmployeeSvEur, vi) : "—"}
          hint={runResult ? `${runResult.periodCode} · ${runResult.ruleVersion}` : undefined}
          icon={HeartPulse}
          tone="brand"
          onClick={() => setActiveTab("contributions")}
        />
        <KpiCard
          label={vi ? "Phần doanh nghiệp đóng (ER)" : "AG-Anteil gesamt"}
          value={runResult ? eurFmt(runResult.totalEmployerSvEur, vi) : "—"}
          hint={vi ? "Không trừ vào lương ròng nhân viên" : "Nur Arbeitgeberkosten"}
          icon={Building2}
          tone="info"
          onClick={() => setActiveTab("contributions")}
        />
        <KpiCard
          label={vi ? "Miễn thuế nhưng tính BHXH" : "Steuerfrei, SV-pflichtig"}
          value={runResult ? eurFmt(runResult.totalTaxExemptButSvSubjectEur, vi) : "—"}
          hint={vi ? "Đánh giá tách biệt § 3b EStG & § 1 SvEV" : "§ 3b EStG vs. § 1 SvEV"}
          icon={Scale}
          tone={runResult && runResult.totalTaxExemptButSvSubjectEur > 0 ? "warn" : "success"}
          onClick={() => setActiveTab("taxSvDiff")}
        />
        <KpiCard
          label={vi ? "Khấu trừ chờ duyệt" : "Offene Abzüge"}
          value={pendingDeductionsCount}
          hint={vi ? "Chặn trừ lương khi chưa được phê duyệt" : "Nur freigegebene Abzüge aktiv"}
          icon={ShieldCheck}
          tone={pendingDeductionsCount > 0 ? "warn" : "success"}
          onClick={() => setActiveTab("deductions")}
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
                aria-label={vi ? "Đợt lương gộp" : "Entgeltlauf"}
                value={selectedRunId ?? ""}
                onChange={(e) => {
                  const id = e.target.value ? Number(e.target.value) : null;
                  setSelectedRunId(id);
                  void refreshAll(id);
                }}
              >
                {runs.length === 0 && <option value="">{vi ? "Chưa có đợt lương" : "Kein Lauf"}</option>}
                {runs.map((r) => (
                  <option key={r.payrollRunId} value={r.payrollRunId}>
                    {`${r.periodCode} · Đợt #${r.runNumber} (${eurFmt(r.totalGrossEur, vi)})`}
                  </option>
                ))}
              </select>
              <select
                aria-label={vi ? "Phiên bản quy tắc BHXH" : "SV-Regelversion"}
                value={selectedRuleVer}
                onChange={(e) => setSelectedRuleVer(e.target.value)}
              >
                {(overview?.rules ?? []).map((rl) => (
                  <option key={rl.ruleId} value={rl.ruleVersion}>
                    {`${rl.ruleVersion} (${rl.validYear} · trần ${eurFmt(rl.bbgRvAvMonthlyEur, vi)})`}
                  </option>
                ))}
              </select>
            </>
          }
        />

        <div className="mb-3">
          <SegmentedTabs
            ariaLabel={vi ? "Phân mục bảo hiểm xã hội" : "SV-Bereiche"}
            value={activeTab}
            onChange={setActiveTab}
            tabs={[
              { id: "profiles", label: vi ? "Phân loại đối tượng" : "SV-Profile", icon: HeartPulse, badge: overview?.profiles.length },
              { id: "contributions", label: vi ? "Đóng góp NV / Doanh nghiệp" : "AN / AG Beiträge", icon: Calculator, badge: runResult?.employeeSummaries.length },
              { id: "taxSvDiff", label: vi ? "Phân biệt Thuế / BHXH" : "Steuer vs. SV", icon: Scale, badge: runResult?.reconciliations.length },
              { id: "rules", label: vi ? "Bảng tỷ lệ & Trần theo năm" : "Jahresregeln & Kassen", icon: Percent, badge: overview?.rules.length },
              { id: "deductions", label: vi ? "Khấu trừ có căn cứ" : "Abzüge & Pfändung", icon: Sliders, badge: pendingDeductionsCount },
            ]}
          />
        </div>

        {loading && !overview ? (
          <p className="text-sm text-[var(--muted)]">{vi ? "Đang tải dữ liệu bảo hiểm..." : "Lade SV-Daten..."}</p>
        ) : activeTab === "profiles" ? (
          <div className="ui-table-card">
            <div className="ui-table-scroll">
              <table className="ui-table">
              <thead>
                <tr>
                  <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                  <th>{vi ? "Nhóm đối tượng" : "SV-Gruppe"}</th>
                  <th>{vi ? "Quỹ BHYT (Zusatz)" : "Krankenkasse"}</th>
                  <th>{vi ? "Hưu trí / Thất nghiệp / Chăm sóc" : "Zweige"}</th>
                  <th>{vi ? "Không con / Số con" : "PV Kinder"}</th>
                  <th>{vi ? "Căn cứ pháp lý" : "Rechtsgrundlage"}</th>
                  <th>{vi ? "Trạng thái" : "Status"}</th>
                  <th>{vi ? "Thao tác" : "Aktion"}</th>
                </tr>
              </thead>
              <tbody>
                {(overview?.profiles ?? []).map((p) => (
                  <tr key={p.insuranceProfileId}>
                    <td>
                      <strong>{p.employeeName}</strong>
                      <div className="text-xs text-[var(--muted)]">{p.employeeCode}</div>
                    </td>
                    <td>
                      <StatusBadge tone={p.insuranceCategory === "NOT_DETERMINED" ? "danger" : p.insuranceCategory === "MINIJOB" || p.insuranceCategory === "MIDIJOB" ? "info" : "brand"}>
                        {categoryLabel(p.insuranceCategory)}
                      </StatusBadge>
                    </td>
                    <td>
                      <div>{p.fundDisplayName ?? "—"}</div>
                      {p.fundAdditionalRate != null && (
                        <div className="text-xs text-[var(--muted)]">{`Zusatz: ${pctFmt(p.fundAdditionalRate)}`}</div>
                      )}
                    </td>
                    <td className="text-xs">{`RV: ${p.pensionCategory} · AV: ${p.unemploymentCategory} · PV: ${p.careInsuranceCategory}`}</td>
                    <td className="text-xs">
                      {p.eligibleChildrenCount > 0
                        ? `${p.eligibleChildrenCount} ${vi ? "con" : "Kinder"}`
                        : p.isChildlessSurcharge
                          ? (vi ? "Phụ thu +0,60%" : "Zuschlag +0,60%")
                          : "—"}
                    </td>
                    <td className="text-xs">{p.legalBasis ?? "—"}</td>
                    <td>
                      <StatusBadge tone={p.verificationStatus === "VERIFIED" ? "success" : "warn"}>
                        {p.verificationStatus === "VERIFIED" ? (vi ? "Đã xác minh" : "Verifiziert") : (vi ? "Chờ xác minh" : "Offen")}
                      </StatusBadge>
                    </td>
                    <td>
                      {canWrite && (
                        <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => openEditProfile(p.employeeId, p)}>
                          {vi ? "Cập nhật" : "Bearbeiten"}
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
                {canWrite &&
                  employees
                    .filter((emp) => !(overview?.profiles ?? []).some((p) => p.employeeId === emp.employeeId))
                    .map((emp) => (
                      <tr key={`missing-sv-${emp.employeeId}`}>
                        <td>
                          <strong>{emp.displayName}</strong>
                          <div className="text-xs text-[var(--muted)]">{emp.employeeCode}</div>
                        </td>
                        <td><StatusBadge tone="danger">{vi ? "Chưa có hồ sơ BHXH" : "Fehlt"}</StatusBadge></td>
                        <td>—</td>
                        <td>—</td>
                        <td>—</td>
                        <td>—</td>
                        <td><StatusBadge tone="danger">{vi ? "Cần bổ sung" : "Offen"}</StatusBadge></td>
                        <td>
                          <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" onClick={() => openEditProfile(emp.employeeId)}>
                            {vi ? "Phân loại" : "Anlegen"}
                          </button>
                        </td>
                      </tr>
                    ))}
              </tbody>
            </table>
            </div>
          </div>
        ) : activeTab === "contributions" ? (
          runResult && runResult.employeeSummaries.length > 0 ? (
            <div className="space-y-4">
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                      <th>{vi ? "Nhóm đối tượng" : "SV-Gruppe"}</th>
                      <th>{vi ? "Nhân viên đóng (trừ Net)" : "AN-Anteil"}</th>
                      <th>{vi ? "Doanh nghiệp đóng (kế toán)" : "AG-Anteil (Kosten)"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {runResult.employeeSummaries.map((s) => (
                      <tr key={s.employeeId}>
                        <td>
                          <strong>{s.employeeName}</strong>
                          <div className="text-xs text-[var(--muted)]">{s.employeeCode}</div>
                        </td>
                        <td>{categoryLabel(s.insuranceCategory)}</td>
                        <td><strong>{eurFmt(s.totalEmployeeSvEur, vi)}</strong></td>
                        <td><strong>{eurFmt(s.totalEmployerSvEur, vi)}</strong></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>

              <div className="grid gap-4 lg:grid-cols-2">
                <div>
                  <h3 className="mb-2 text-sm font-semibold">{vi ? "Chi tiết trích đóng của Nhân viên" : "AN-Beiträge nach Zweig"}</h3>
                  <div className="ui-table-card">
                    <div className="ui-table-scroll">
                      <table className="ui-table">
                      <thead>
                        <tr>
                          <th>{vi ? "Nhân viên" : "Person"}</th>
                          <th>{vi ? "Quỹ" : "Zweig"}</th>
                          <th>{vi ? "Cơ sở" : "Basis"}</th>
                          <th>{vi ? "Tỷ lệ" : "Satz"}</th>
                          <th>{vi ? "Số tiền" : "Betrag"}</th>
                        </tr>
                      </thead>
                      <tbody>
                        {runResult.employeeContributions.map((c) => (
                          <tr key={c.id}>
                            <td>{c.employeeName}</td>
                            <td><code>{c.branchType}</code></td>
                            <td>{eurFmt(c.assessmentBaseEur, vi)}</td>
                            <td>{pctFmt(c.appliedRate)}</td>
                            <td><strong>{eurFmt(c.amountEur, vi)}</strong></td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                    </div>
                  </div>
                </div>

                <div>
                  <h3 className="mb-2 text-sm font-semibold">{vi ? "Chi tiết đóng góp của Doanh nghiệp (+ U1/U2/U3)" : "AG-Beiträge & Umlagen"}</h3>
                  <div className="ui-table-card">
                    <div className="ui-table-scroll">
                      <table className="ui-table">
                      <thead>
                        <tr>
                          <th>{vi ? "Nhân viên" : "Person"}</th>
                          <th>{vi ? "Quỹ / Nghĩa vụ" : "Zweig"}</th>
                          <th>{vi ? "Cơ sở" : "Basis"}</th>
                          <th>{vi ? "Tỷ lệ" : "Satz"}</th>
                          <th>{vi ? "Chi phí DN" : "AG-Betrag"}</th>
                        </tr>
                      </thead>
                      <tbody>
                        {runResult.employerContributions.map((c) => (
                          <tr key={c.id}>
                            <td>{c.employeeName}</td>
                            <td><code>{c.branchType}</code></td>
                            <td>{eurFmt(c.assessmentBaseEur, vi)}</td>
                            <td>{pctFmt(c.appliedRate)}</td>
                            <td><strong>{eurFmt(c.amountEur, vi)}</strong></td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          ) : (
            <EmptyPanel
              icon={Calculator}
              title={vi ? "Chưa có kết quả tính bảo hiểm xã hội" : "Noch keine SV-Berechnung"}
              description={vi ? "Nhấn \"Tính bảo hiểm xã hội\" để phân tách rõ phần nhân viên đóng và phần doanh nghiệp chịu." : "Starten Sie die SV-Berechnung für den ausgewählten Lauf."}
            />
          )
        ) : activeTab === "taxSvDiff" ? (
          <div className="space-y-3">
            <div className="rounded-xl border border-amber-300 bg-amber-50 p-3 text-xs text-amber-950">
              <strong>{vi ? "Nguyên tắc tách biệt miễn thuế (§ 3b EStG) và miễn BHXH (§ 1 SvEV):" : "Steuerfreiheit ≠ SV-Freiheit:"}</strong>{" "}
              {vi
                ? "Tiền phụ cấp ca đêm / Chủ nhật / lễ được miễn thuế TNCN theo § 3b EStG (trần lương cơ sở 50 EUR/giờ), NHƯNG chỉ được miễn đóng bảo hiểm xã hội tối đa tới mức 25,00 EUR/giờ theo § 1 SvEV — phần vượt ngưỡng vẫn phải tính đóng BHXH."
                : "SFN-Zuschläge sind nach § 3b EStG bis 50 EUR/Std steuerfrei, nach § 1 SvEV jedoch nur bis 25 EUR/Std SV-frei."}
            </div>
            {runResult && runResult.reconciliations.length > 0 ? (
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Nhân viên" : "Person"}</th>
                      <th>{vi ? "Khoản mục" : "Position"}</th>
                      <th>{vi ? "Miễn thuế" : "Steuerfrei"}</th>
                      <th>{vi ? "Miễn BHXH" : "SV-frei"}</th>
                      <th>{vi ? "Chênh lệch vẫn chịu BHXH" : "SV-pflichtige Differenz"}</th>
                      <th>{vi ? "Giải thích & Căn cứ" : "Erklärung"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {runResult.reconciliations.map((rec) => (
                      <tr key={rec.reconId}>
                        <td>
                          <strong>{rec.employeeName}</strong>
                          <div className="text-xs text-[var(--muted)]">{rec.employeeCode}</div>
                        </td>
                        <td><code>{rec.itemCode}</code></td>
                        <td>{eurFmt(rec.taxExemptAmountEur, vi)}</td>
                        <td>{eurFmt(rec.svExemptAmountEur, vi)}</td>
                        <td>
                          <StatusBadge tone={rec.taxExemptButSvSubjectEur > 0 ? "warn" : "success"}>
                            {eurFmt(rec.taxExemptButSvSubjectEur, vi)}
                          </StatusBadge>
                        </td>
                        <td className="text-xs">
                          <div>{vi ? rec.explanationVi : rec.explanationDe}</div>
                          <div className="text-[var(--muted)]">{rec.legalBasis}</div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            ) : (
              <EmptyPanel icon={Scale} title={vi ? "Chưa phát sinh chênh lệch miễn thuế / miễn bảo hiểm trong kỳ" : "Keine Steuer-/SV-Abweichungen"} />
            )}
          </div>
        ) : activeTab === "rules" ? (
          <div className="space-y-4">
            {canWrite && (
              <div className="flex flex-wrap gap-2">
                <button type="button" className="ui-btn ui-btn-secondary" onClick={openAddFundModal}>
                  <Plus size={14} />
                  {vi ? "Thêm quỹ bảo hiểm y tế" : "Krankenkasse hinzufügen"}
                </button>
                <button type="button" className="ui-btn ui-btn-primary" onClick={() => { setFormError(null); setShowRuleModal(true); }}>
                  <Plus size={14} />
                  {vi ? "Tạo phiên bản tỷ lệ & trần theo năm" : "Neue SV-Regelversion"}
                </button>
              </div>
            )}

            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Phiên bản quy tắc" : "Regelversion"}</th>
                    <th>{vi ? "Năm / Hiệu lực" : "Jahr / Gültig"}</th>
                    <th>{vi ? "KV / Zusatz" : "KV / Zusatz"}</th>
                    <th>{vi ? "PV (không con / giảm con)" : "PV"}</th>
                    <th>{vi ? "RV / AV" : "RV / AV"}</th>
                    <th>{vi ? "Trần BBG KV / RV" : "BBG KV / RV"}</th>
                    <th>{vi ? "Minijob / Midijob / SvEV" : "Schwellenwerte"}</th>
                  </tr>
                </thead>
                <tbody>
                  {(overview?.rules ?? []).map((rl) => (
                    <tr key={rl.ruleId}>
                      <td>
                        <strong>{rl.ruleVersion}</strong>
                        <div className="text-xs text-[var(--muted)]">{rl.sourceReference}</div>
                      </td>
                      <td>{`${rl.validYear} · ${rl.effectiveFrom}`}</td>
                      <td>{`${pctFmt(rl.kvGeneralRate)} / +${pctFmt(rl.defaultKvAdditionalRate)}`}</td>
                      <td>{`${pctFmt(rl.pvBaseRate)} (+${pctFmt(rl.pvChildlessSurchargeRate)} / -${pctFmt(rl.pvChildDiscountPerChild)})`}</td>
                      <td>{`${pctFmt(rl.rvRate)} / ${pctFmt(rl.avRate)}`}</td>
                      <td>{`${eurFmt(rl.bbgKvPvMonthlyEur, vi)} / ${eurFmt(rl.bbgRvAvMonthlyEur, vi)}`}</td>
                      <td className="text-xs">{`${eurFmt(rl.minijobThresholdEur, vi)} / ${eurFmt(rl.midijobUpperEur, vi)} / ${eurFmt(rl.sfnSvevHourlyCapEur, vi)}`}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>

            <div>
              <h3 className="mb-2 text-sm font-semibold">{vi ? "Danh mục quỹ bảo hiểm y tế (Krankenkassen)" : "Konfigurierte Krankenkassen"}</h3>
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Mã quỹ" : "Code"}</th>
                      <th>{vi ? "Tên quỹ bảo hiểm" : "Name"}</th>
                      <th>{vi ? "Phân loại" : "Typ"}</th>
                      <th>{vi ? "Tỷ lệ phụ thu riêng (Zusatzbeitrag)" : "Zusatzbeitrag"}</th>
                      {canWrite && <th>{vi ? "Thao tác" : "Aktionen"}</th>}
                    </tr>
                  </thead>
                  <tbody>
                    {(overview?.funds ?? []).map((f) => (
                      <tr key={f.fundId}>
                        <td><code>{f.fundCode}</code></td>
                        <td><strong>{f.fundDisplayName}</strong></td>
                        <td>{f.fundType}</td>
                        <td><strong>{pctFmt(f.additionalContributionRate)}</strong></td>
                        {canWrite && (
                          <td>
                            {confirmDeleteFundId === f.fundId ? (
                              <div className="flex flex-wrap gap-1 justify-center">
                                <button
                                  type="button"
                                  disabled={busy}
                                  onClick={() => void handleDeleteFund(f.fundId)}
                                  className="ui-btn ui-btn-sm"
                                  style={{ background: "#b4473a", color: "#fff", border: "1px solid #9c362a" }}
                                >
                                  <Trash2 size={13} />
                                  {vi ? "Xác nhận xóa" : "Löschen"}
                                </button>
                                <button
                                  type="button"
                                  disabled={busy}
                                  onClick={() => setConfirmDeleteFundId(null)}
                                  className="ui-btn ui-btn-secondary ui-btn-sm"
                                >
                                  {vi ? "Hủy" : "Nein"}
                                </button>
                              </div>
                            ) : (
                              <div className="flex flex-wrap gap-1.5 justify-center">
                                <button
                                  type="button"
                                  onClick={() => openEditFundModal(f)}
                                  className="ui-btn ui-btn-secondary ui-btn-sm"
                                >
                                  <Pencil size={13} />
                                  {vi ? "Chỉnh sửa" : "Bearbeiten"}
                                </button>
                                <button
                                  type="button"
                                  onClick={() => setConfirmDeleteFundId(f.fundId)}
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
        ) : (
          <div className="space-y-4">
            {canWrite && (
              <div className="flex justify-end">
                <button type="button" className="ui-btn ui-btn-primary" onClick={() => { setFormError(null); setShowDeductionModal(true); }}>
                  <Plus size={14} />
                  {vi ? "Thêm khoản khấu trừ có căn cứ" : "Begründeten Abzug anlegen"}
                </button>
              </div>
            )}

            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Khoản khấu trừ" : "Abzug"}</th>
                    <th>{vi ? "Căn cứ pháp lý / Thỏa thuận" : "Rechtsgrundlage"}</th>
                    <th>{vi ? "Số tiền / Trần % Net" : "Betrag / Max %"}</th>
                    <th>{vi ? "Phê duyệt" : "Status"}</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {(overview?.deductions ?? []).map((d) => (
                    <tr key={d.deductionId}>
                      <td>
                        <strong>{d.employeeName}</strong>
                        <div className="text-xs text-[var(--muted)]">{d.employeeCode}</div>
                      </td>
                      <td>
                        <strong>{d.description}</strong>
                        <div className="text-xs text-[var(--muted)]">{`${d.deductionCode} · ${d.deductionCategory}`}</div>
                      </td>
                      <td className="text-xs">{d.legalBasis || <span className="text-red-700">{vi ? "Thiếu căn cứ" : "Fehlt"}</span>}</td>
                      <td>
                        <strong>{eurFmt(d.amountEur, vi)}</strong>
                        {d.maxPercentOfNet != null && (
                          <div className="text-xs text-[var(--muted)]">{`${vi ? "Tối đa" : "Max"} ${d.maxPercentOfNet}% Net`}</div>
                        )}
                      </td>
                      <td>
                        <StatusBadge tone={d.approvalStatus === "APPROVED" ? "success" : d.approvalStatus === "REJECTED" ? "danger" : "warn"}>
                          {d.approvalStatus === "APPROVED"
                            ? (vi ? "Đã duyệt áp dụng" : "Genehmigt")
                            : d.approvalStatus === "REJECTED"
                              ? (vi ? "Từ chối" : "Abgelehnt")
                              : (vi ? "Chờ phê duyệt" : "Offen")}
                        </StatusBadge>
                        {d.rejectionReason && <div className="text-xs text-red-700">{d.rejectionReason}</div>}
                      </td>
                      <td>
                        {canWrite && d.approvalStatus === "PENDING_REVIEW" ? (
                          confirmApproveId === d.deductionId ? (
                            <div className="flex flex-wrap gap-1 justify-center">
                              <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" disabled={busy} onClick={() => handleApproveDeduction(d.deductionId)}>
                                {vi ? "Xác nhận duyệt" : "Bestätigen"}
                              </button>
                              <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => setConfirmApproveId(null)}>
                                {vi ? "Hủy" : "Nein"}
                              </button>
                            </div>
                          ) : (
                            <div className="flex flex-wrap gap-1 justify-center">
                              <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => setConfirmApproveId(d.deductionId)}>
                                <CheckCircle2 size={12} />
                                {vi ? "Duyệt" : "Freigeben"}
                              </button>
                              <button
                                type="button"
                                className="ui-btn ui-btn-secondary ui-btn-sm"
                                onClick={() => {
                                  setFormError(null);
                                  setRejectTarget(d);
                                  setRejectReason("");
                                }}
                              >
                                <XCircle size={12} />
                                {vi ? "Từ chối" : "Ablehnen"}
                              </button>
                            </div>
                          )
                        ) : "—"}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          </div>
        )}
      </div>

      {/* Modal: Edit Insurance Profile */}
      <Modal open={showProfileModal} title={vi ? "Phân loại đối tượng bảo hiểm xã hội" : "SV-Status konfigurieren"} onClose={() => setShowProfileModal(false)}>
        <form onSubmit={handleSaveProfile} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label>
                <span>{vi ? "Nhân viên" : "Mitarbeitende"}</span>
                <select value={pfEmployeeId} onChange={(e) => setPfEmployeeId(Number(e.target.value))} required>
                  {employees.map((emp) => (
                    <option key={emp.employeeId} value={emp.employeeId}>{`${emp.displayName} (${emp.employeeCode})`}</option>
                  ))}
                </select>
              </label>
              <div className="grid grid-cols-2 gap-3">
                <label>
                  <span>{vi ? "Nhóm bảo hiểm (KV / Status)" : "SV-Gruppe"}</span>
                  <select value={pfCategory} onChange={(e) => setPfCategory(e.target.value)}>
                    <option value="REGULAR_COMPULSORY">{vi ? "Bắt buộc thông thường" : "Regulär pflichtversichert"}</option>
                    <option value="MIDIJOB">{vi ? "Midijob (§ 20 SGB IV)" : "Midijob (Übergangsbereich)"}</option>
                    <option value="MINIJOB">{vi ? "Minijob (§ 8 SGB IV)" : "Minijob"}</option>
                    <option value="VOLUNTARY_STATUTORY">{vi ? "Tự nguyện công lập" : "Freiwillig gesetzlich"}</option>
                    <option value="PRIVATE_EXEMPT">{vi ? "Bảo hiểm tư nhân (PKV)" : "Privat versichert"}</option>
                  </select>
                </label>
                <label>
                  <span>{vi ? "Quỹ bảo hiểm y tế (Krankenkasse)" : "Krankenkasse"}</span>
                  <select value={pfFundId} onChange={(e) => setPfFundId(e.target.value)}>
                    {(overview?.funds ?? []).map((f) => (
                      <option key={f.fundId} value={f.fundId}>{`${f.fundDisplayName} (+${pctFmt(f.additionalContributionRate)})`}</option>
                    ))}
                  </select>
                </label>
              </div>
              <div className="grid grid-cols-3 gap-2">
                <label>
                  <span>{vi ? "Hưu trí (RV)" : "RV"}</span>
                  <select value={pfPensionCat} onChange={(e) => setPfPensionCat(e.target.value)}>
                    <option value="SUBJECT">SUBJECT</option>
                    <option value="MINIJOB_TOPUP">MINIJOB_TOPUP</option>
                    <option value="EXEMPT">EXEMPT</option>
                  </select>
                </label>
                <label>
                  <span>{vi ? "Thất nghiệp (AV)" : "AV"}</span>
                  <select value={pfUnempCat} onChange={(e) => setPfUnempCat(e.target.value)}>
                    <option value="SUBJECT">SUBJECT</option>
                    <option value="EXEMPT">EXEMPT</option>
                  </select>
                </label>
                <label>
                  <span>{vi ? "Chăm sóc (PV)" : "PV"}</span>
                  <select value={pfCareCat} onChange={(e) => setPfCareCat(e.target.value)}>
                    <option value="SUBJECT">SUBJECT</option>
                    <option value="EXEMPT">EXEMPT</option>
                  </select>
                </label>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <label>
                  <span>{vi ? "Hiệu lực từ" : "Gültig ab"}</span>
                  <input type="date" value={pfValidFrom} onChange={(e) => setPfValidFrom(e.target.value)} required />
                </label>
                <label>
                  <span>{vi ? "Đến ngày (tùy chọn)" : "Gültig bis"}</span>
                  <input type="date" value={pfValidTo} onChange={(e) => setPfValidTo(e.target.value)} />
                </label>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <label>
                  <span>{vi ? "Số con hợp lệ (giảm PV)" : "Kinderanzahl"}</span>
                  <input type="number" min="0" max="20" value={pfChildrenCount} onChange={(e) => setPfChildrenCount(e.target.value)} />
                </label>
                <label>
                  <span>{vi ? "Xác minh hồ sơ" : "Status"}</span>
                  <select value={pfVerifStatus} onChange={(e) => setPfVerifStatus(e.target.value)}>
                    <option value="VERIFIED">{vi ? "Đã xác minh" : "Verifiziert"}</option>
                    <option value="PENDING_REVIEW">{vi ? "Chờ xác minh" : "Prüfung offen"}</option>
                  </select>
                </label>
              </div>
              <label>
                <span>{vi ? "Căn cứ pháp lý / hồ sơ chứng minh" : "Rechtsgrundlage"}</span>
                <input value={pfLegalBasis} onChange={(e) => setPfLegalBasis(e.target.value)} required />
              </label>
              <label className="flex items-center gap-2 pt-1">
                <input type="checkbox" checked={pfChildless} onChange={(e) => setPfChildless(e.target.checked)} />
                <span>{vi ? "Áp dụng phụ thu không có con (trên 23 tuổi)" : "Beitragszuschlag für Kinderlose"}</span>
              </label>
              <label className="flex items-center gap-2">
                <input type="checkbox" checked={pfRvExMinijob} onChange={(e) => setPfRvExMinijob(e.target.checked)} />
                <span>{vi ? "Đã nộp đơn xin miễn đóng hưu trí Minijob" : "RV-Befreiung Minijob liegt vor"}</span>
              </label>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowProfileModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Lưu phân loại" : "Speichern"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: Add / Edit Health Insurance Fund */}
      <Modal
        open={showFundModal}
        title={
          editingFundId != null
            ? (vi ? "Chỉnh sửa quỹ bảo hiểm y tế" : "Krankenkasse bearbeiten")
            : (vi ? "Thêm quỹ bảo hiểm y tế" : "Neue Krankenkasse")
        }
        onClose={() => {
          setShowFundModal(false);
          setEditingFundId(null);
        }}
      >
        <form onSubmit={handleSaveFund} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label>
                <span>{vi ? "Mã quỹ" : "Code"}</span>
                <input value={fundCode} onChange={(e) => setFundCode(e.target.value)} required placeholder="IKK-CLASSIC" />
              </label>
              <label>
                <span>{vi ? "Tên hiển thị quỹ" : "Bezeichnung"}</span>
                <input value={fundName} onChange={(e) => setFundName(e.target.value)} required placeholder="IKK classic" />
              </label>
              <div className="grid grid-cols-2 gap-3">
                <label>
                  <span>{vi ? "Loại quỹ" : "Typ"}</span>
                  <select value={fundType} onChange={(e) => setFundType(e.target.value)}>
                    <option value="STATUTORY">STATUTORY</option>
                    <option value="PRIVATE">PRIVATE</option>
                    <option value="MINIJOB_CENTRAL">MINIJOB_CENTRAL</option>
                  </select>
                </label>
                <label>
                  <span>{vi ? "Tỷ lệ Zusatzbeitrag (vd 0.0290)" : "Zusatzbeitrag"}</span>
                  <input type="number" step="0.0001" min="0" max="0.2" value={fundAddRate} onChange={(e) => setFundAddRate(e.target.value)} required />
                </label>
              </div>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowFundModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Lưu quỹ" : "Speichern"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: Create Yearly SV Rule Version */}
      <Modal open={showRuleModal} title={vi ? "Phát hành phiên bản quy tắc BHXH theo năm" : "Neue SV-Regelversion"} onClose={() => setShowRuleModal(false)}>
        <form onSubmit={handleSaveRule} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <div className="grid grid-cols-2 gap-3">
                <label>
                  <span>{vi ? "Mã quy tắc" : "Regelcode"}</span>
                  <input value={ruleCode} onChange={(e) => setRuleCode(e.target.value)} required />
                </label>
                <label>
                  <span>{vi ? "Phiên bản (Version)" : "Version"}</span>
                  <input value={ruleVer} onChange={(e) => setRuleVer(e.target.value)} required />
                </label>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <label>
                  <span>{vi ? "Năm áp dụng" : "Jahr"}</span>
                  <input type="number" value={ruleYear} onChange={(e) => setRuleYear(e.target.value)} required />
                </label>
                <label>
                  <span>{vi ? "Hiệu lực từ" : "Gültig ab"}</span>
                  <input type="date" value={ruleEffFrom} onChange={(e) => setRuleEffFrom(e.target.value)} required />
                </label>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <label><span>KV chung (vd 0.1460)</span><input type="number" step="0.0001" value={ruleKvGen} onChange={(e) => setRuleKvGen(e.target.value)} required /></label>
                <label><span>Zusatzbeitrag mặc định</span><input type="number" step="0.0001" value={ruleKvAdd} onChange={(e) => setRuleKvAdd(e.target.value)} required /></label>
              </div>
              <div className="grid grid-cols-3 gap-2">
                <label><span>PV</span><input type="number" step="0.0001" value={rulePvBase} onChange={(e) => setRulePvBase(e.target.value)} required /></label>
                <label><span>RV</span><input type="number" step="0.0001" value={ruleRvRate} onChange={(e) => setRuleRvRate(e.target.value)} required /></label>
                <label><span>AV</span><input type="number" step="0.0001" value={ruleAvRate} onChange={(e) => setRuleAvRate(e.target.value)} required /></label>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <label><span>BBG KV/PV (EUR)</span><input type="number" step="0.01" value={ruleBbgKvPv} onChange={(e) => setRuleBbgKvPv(e.target.value)} required /></label>
                <label><span>BBG RV/AV (EUR)</span><input type="number" step="0.01" value={ruleBbgRvAv} onChange={(e) => setRuleBbgRvAv(e.target.value)} required /></label>
              </div>
              <div className="grid grid-cols-3 gap-2">
                <label><span>Minijob EUR</span><input type="number" step="0.01" value={ruleMiniThresh} onChange={(e) => setRuleMiniThresh(e.target.value)} required /></label>
                <label><span>Midijob EUR</span><input type="number" step="0.01" value={ruleMidiUpper} onChange={(e) => setRuleMidiUpper(e.target.value)} required /></label>
                <label><span>SvEV cap EUR/h</span><input type="number" step="0.01" value={ruleSvevCap} onChange={(e) => setRuleSvevCap(e.target.value)} required /></label>
              </div>
              <label>
                <span>{vi ? "Nguồn tham chiếu văn bản" : "Quelle"}</span>
                <input value={ruleSourceRef} onChange={(e) => setRuleSourceRef(e.target.value)} />
              </label>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowRuleModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Lưu quy tắc" : "Speichern"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: Create Deduction */}
      <Modal open={showDeductionModal} title={vi ? "Thêm khoản khấu trừ có căn cứ" : "Begründeten Abzug anlegen"} onClose={() => setShowDeductionModal(false)}>
        <form onSubmit={handleSaveDeduction} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label>
                <span>{vi ? "Nhân viên" : "Mitarbeitende"}</span>
                <select value={dedEmpId} onChange={(e) => setDedEmpId(Number(e.target.value))} required>
                  {employees.map((emp) => (
                    <option key={emp.employeeId} value={emp.employeeId}>{`${emp.displayName} (${emp.employeeCode})`}</option>
                  ))}
                </select>
              </label>
              <div className="grid grid-cols-2 gap-3">
                <label>
                  <span>{vi ? "Mã khoản trừ" : "Code"}</span>
                  <input value={dedCode} onChange={(e) => setDedCode(e.target.value)} required placeholder="ADV-12" />
                </label>
                <label>
                  <span>{vi ? "Nhóm khấu trừ" : "Kategorie"}</span>
                  <select value={dedCategory} onChange={(e) => setDedCategory(e.target.value)}>
                    <option value="ADVANCE_REPAYMENT">{vi ? "Hoàn trả tạm ứng lương" : "Vorschuss-Tilgung"}</option>
                    <option value="MEAL_CO_PAY">{vi ? "Đồng chi trả ăn uống / đồng phục" : "Sachbezug / Verpflegung"}</option>
                    <option value="GARNISHMENT">{vi ? "Khấu trừ theo quyết định (Pfändung)" : "Pfändung"}</option>
                    <option value="UNION_DUES">{vi ? "Đoàn phí / Quỹ nội bộ" : "Beitrag"}</option>
                    <option value="OTHER">{vi ? "Khoản hợp lệ khác" : "Sonstiges"}</option>
                  </select>
                </label>
              </div>
              <label>
                <span>{vi ? "Nội dung diễn giải" : "Bezeichnung"}</span>
                <input value={dedDesc} onChange={(e) => setDedDesc(e.target.value)} required placeholder="Hoàn trả tạm ứng lương đợt 1" />
              </label>
              <label>
                <span>{vi ? "Căn cứ pháp lý / Biên bản thỏa thuận (bắt buộc)" : "Rechtsgrundlage (Pflicht)"}</span>
                <input value={dedLegalBasis} onChange={(e) => setDedLegalBasis(e.target.value)} required placeholder="Thỏa thuận khấu trừ số..." />
              </label>
              <div className="grid grid-cols-3 gap-2">
                <label><span>{vi ? "Số tiền (EUR)" : "Betrag"}</span><input type="number" step="0.01" min="0.01" value={dedAmount} onChange={(e) => setDedAmount(e.target.value)} required /></label>
                <label><span>{vi ? "Trần % lương ròng" : "Max % Netto"}</span><input type="number" step="1" min="1" max="100" value={dedMaxPct} onChange={(e) => setDedMaxPct(e.target.value)} /></label>
                <label><span>{vi ? "Hiệu lực từ" : "Gültig ab"}</span><input type="date" value={dedValidFrom} onChange={(e) => setDedValidFrom(e.target.value)} required /></label>
              </div>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowDeductionModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Gửi chờ duyệt" : "Erfassen"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: Reject Deduction */}
      <Modal open={!!rejectTarget} title={vi ? "Từ chối khoản khấu trừ" : "Abzug ablehnen"} onClose={() => setRejectTarget(null)}>
        {rejectTarget && (
          <form onSubmit={handleRejectDeduction} noValidate>
            <div className="modal-body">
              <ModalAlert message={formError} />
              <fieldset className="editor-body" disabled={busy}>
                <p className="text-xs">{`${rejectTarget.employeeName} · ${rejectTarget.description} (${eurFmt(rejectTarget.amountEur, vi)})`}</p>
                <label>
                  <span>{vi ? "Lý do từ chối (tối thiểu 5 ký tự)" : "Begründung"}</span>
                  <textarea rows={3} value={rejectReason} onChange={(e) => setRejectReason(e.target.value)} required />
                </label>
              </fieldset>
            </div>
            <div className="modal-footer">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setRejectTarget(null)}>{vi ? "Đóng" : "Abbrechen"}</button>
              <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Xác nhận từ chối" : "Ablehnen"}</button>
            </div>
          </form>
        )}
      </Modal>
    </div>
  );
}
