import { useEffect, useMemo, useState } from "react";
import {
  AlertTriangle,
  Calculator,
  CheckCircle2,
  ClipboardCheck,
  Database,
  Eye,
  FileCheck,
  History,
  Landmark,
  Radio,
  ShieldAlert,
  Sparkles,
  WifiOff,
} from "lucide-react";
import {
  attemptLiveElstamSync,
  calculatePayrollTax,
  getPapGoldenCases,
  getPayrollOverview,
  getTaxOverview,
  getTaxRunDetail,
  overridePayrollValidation,
  saveEmployeeTaxProfile,
  simulateElstam,
  type EmployeeTaxProfile,
  type GoldenCaseEvaluation,
  type LegalEntity,
  type PayrollEmployeeOption,
  type PayrollRun,
  type PayrollValidation,
  type TaxOverview,
  type TaxRunDetail,
  type TaxSnapshot,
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

type TaxTab = "profiles" | "calculation" | "validations" | "snapshots";

const GERMAN_STATES: Array<{ code: string; name: string }> = [
  { code: "BW", name: "Baden-Württemberg (KiSt 8%)" },
  { code: "BY", name: "Bayern (KiSt 8%)" },
  { code: "BE", name: "Berlin (KiSt 9%)" },
  { code: "BB", name: "Brandenburg (KiSt 9%)" },
  { code: "HB", name: "Bremen (KiSt 9%)" },
  { code: "HH", name: "Hamburg (KiSt 9%)" },
  { code: "HE", name: "Hessen (KiSt 9%)" },
  { code: "MV", name: "Mecklenburg-Vorpommern (KiSt 9%)" },
  { code: "NI", name: "Niedersachsen (KiSt 9%)" },
  { code: "NW", name: "Nordrhein-Westfalen (KiSt 9%)" },
  { code: "RP", name: "Rheinland-Pfalz (KiSt 9%)" },
  { code: "SL", name: "Saarland (KiSt 9%)" },
  { code: "SN", name: "Sachsen (KiSt 9%)" },
  { code: "ST", name: "Sachsen-Anhalt (KiSt 9%)" },
  { code: "SH", name: "Schleswig-Holstein (KiSt 9%)" },
  { code: "TH", name: "Thüringen (KiSt 9%)" },
];

const eurFmt = (v: number | null | undefined, vi: boolean) =>
  new Intl.NumberFormat(vi ? "vi-VN" : "de-DE", {
    style: "currency",
    currency: "EUR",
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(Number(v ?? 0));

export function TaxView({
  entities,
  canWriteTax,
}: {
  entities: LegalEntity[];
  canWriteTax: boolean;
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const setNotice = useNotice();

  const [selectedEntityId, setSelectedEntityId] = useState<string>(entities[0]?.id ?? "");
  const [payrollRuns, setPayrollRuns] = useState<PayrollRun[]>([]);
  const [employees, setEmployees] = useState<PayrollEmployeeOption[]>([]);
  const [selectedPayrollRunId, setSelectedPayrollRunId] = useState<number | null>(null);
  const [papVersion, setPapVersion] = useState<string>("PAP_2026");
  const [isRetro, setIsRetro] = useState<boolean>(false);

  const [taxOverview, setTaxOverview] = useState<TaxOverview | null>(null);
  const [selectedTaxRunId, setSelectedTaxRunId] = useState<number | null>(null);
  const [taxRunDetail, setTaxRunDetail] = useState<TaxRunDetail | null>(null);
  const [goldenCases, setGoldenCases] = useState<GoldenCaseEvaluation[]>([]);
  const [activeTab, setActiveTab] = useState<TaxTab>("profiles");
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);

  // Modals
  const [showProfileModal, setShowProfileModal] = useState(false);
  const [overrideTarget, setOverrideTarget] = useState<PayrollValidation | null>(null);
  const [inspectSnapshot, setInspectSnapshot] = useState<TaxSnapshot | null>(null);
  const [formError, setFormError] = useState<string | null>(null);

  // Profile Editor State
  const [pfEmployeeId, setPfEmployeeId] = useState<number>(0);
  const [pfValidFrom, setPfValidFrom] = useState<string>("2026-01-01");
  const [pfValidTo, setPfValidTo] = useState<string>("");
  const [pfTaxClass, setPfTaxClass] = useState<number>(1);
  const [pfChurch, setPfChurch] = useState<string>("NONE");
  const [pfChildFactor, setPfChildFactor] = useState<string>("0.00");
  const [pfTaxIdNr, setPfTaxIdNr] = useState<string>("");
  const [pfStateCode, setPfStateCode] = useState<string>("BW");
  const [pfTaxFactor, setPfTaxFactor] = useState<string>("");
  const [pfTaxFreeAnnual, setPfTaxFreeAnnual] = useState<string>("0");
  const [pfAddAnnual, setPfAddAnnual] = useState<string>("0");
  const [pfSingleParent, setPfSingleParent] = useState<boolean>(false);
  const [pfVerifStatus, setPfVerifStatus] = useState<string>("VERIFIED");
  const [pfNotes, setPfNotes] = useState<string>("");

  const [overrideReason, setOverrideReason] = useState<string>("");

  const effectiveEntityId = selectedEntityId || entities[0]?.id || "";

  async function refreshAll(preferredPayrollRunId?: number | null, preferredTaxRunId?: number | null) {
    setLoading(true);
    try {
      const pOv = await getPayrollOverview(effectiveEntityId || undefined);
      setPayrollRuns(pOv.runs);
      setEmployees(pOv.employees);
      if (pOv.employees.length > 0 && !pfEmployeeId) {
        setPfEmployeeId(pOv.employees[0].employeeId);
      }
      const nextPayrollRunId = preferredPayrollRunId ?? selectedPayrollRunId ?? pOv.runs[0]?.payrollRunId ?? null;
      setSelectedPayrollRunId(nextPayrollRunId);

      const tOv = await getTaxOverview(effectiveEntityId || undefined, nextPayrollRunId ?? undefined);
      setTaxOverview(tOv);

      const nextTaxRunId =
        preferredTaxRunId ??
        selectedTaxRunId ??
        tOv.taxRuns.find((r) => !nextPayrollRunId || r.payrollRunId === nextPayrollRunId)?.taxRunId ??
        tOv.taxRuns[0]?.taxRunId ??
        null;

      if (nextTaxRunId && tOv.taxRuns.some((r) => r.taxRunId === nextTaxRunId)) {
        setSelectedTaxRunId(nextTaxRunId);
        const detail = await getTaxRunDetail(nextTaxRunId);
        setTaxRunDetail(detail);
      } else {
        setSelectedTaxRunId(null);
        setTaxRunDetail(null);
      }

      const gc = await getPapGoldenCases();
      setGoldenCases(gc);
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

  async function handlePayrollRunSelect(runId: number | null) {
    setSelectedPayrollRunId(runId);
    const matchingTaxRun = taxOverview?.taxRuns.find((r) => r.payrollRunId === runId) ?? null;
    await refreshAll(runId, matchingTaxRun?.taxRunId ?? null);
  }

  async function handleTaxRunSelect(taxRunId: number) {
    setSelectedTaxRunId(taxRunId);
    setLoading(true);
    try {
      const detail = await getTaxRunDetail(taxRunId);
      setTaxRunDetail(detail);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setLoading(false);
    }
  }

  function openEditProfile(empId: number, existing?: EmployeeTaxProfile) {
    setFormError(null);
    setPfEmployeeId(empId);
    setPfValidFrom(existing?.validFrom ?? "2026-01-01");
    setPfValidTo(existing?.validTo ?? "");
    setPfTaxClass(existing?.taxClass ?? 1);
    setPfChurch(existing?.churchTaxIndicator ?? "NONE");
    setPfChildFactor(String(existing?.childAllowanceFactor ?? 0));
    setPfTaxIdNr(existing?.taxIdNr ?? "");
    setPfStateCode(existing?.federalStateCode ?? "BW");
    setPfTaxFactor(existing?.taxFactor != null ? String(existing.taxFactor) : "");
    setPfTaxFreeAnnual(String(existing?.taxFreeAllowanceAnnualEur ?? 0));
    setPfAddAnnual(String(existing?.additionalAnnualAmountEur ?? 0));
    setPfSingleParent(Boolean(existing?.singleParentRelief));
    setPfVerifStatus(existing?.verificationStatus === "REJECTED" ? "VERIFIED" : existing?.verificationStatus ?? "VERIFIED");
    setPfNotes(existing?.notes ?? "");
    setShowProfileModal(true);
  }

  async function handleSaveProfile(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    const cleanedTaxId = pfTaxIdNr.replace(/\s+/g, "");
    if (cleanedTaxId && !/^\d{11}$/.test(cleanedTaxId)) {
      return setFormError(vi ? "Mã số thuế cá nhân Đức (Steuer-ID) phải gồm đúng 11 chữ số." : "Steuer-ID muss aus 11 Ziffern bestehen.");
    }
    setBusy(true);
    setFormError(null);
    try {
      await saveEmployeeTaxProfile({
        employeeId: pfEmployeeId,
        validFrom: pfValidFrom,
        validTo: pfValidTo || undefined,
        taxClass: pfTaxClass,
        churchTaxIndicator: pfChurch,
        childAllowanceFactor: Number(pfChildFactor || 0),
        taxIdNr: cleanedTaxId || undefined,
        federalStateCode: pfStateCode,
        taxFactor: pfTaxClass === 4 && pfTaxFactor ? Number(pfTaxFactor) : undefined,
        taxFreeAllowanceAnnualEur: Number(pfTaxFreeAnnual || 0),
        additionalAnnualAmountEur: Number(pfAddAnnual || 0),
        singleParentRelief: pfSingleParent,
        verificationStatus: pfVerifStatus,
        notes: pfNotes || undefined,
      });
      setShowProfileModal(false);
      setNotice(vi ? "Đã lưu phiên bản hồ sơ thuế mới." : "Steuerprofil aktualisiert.");
      await refreshAll(selectedPayrollRunId, selectedTaxRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleSimulateElstam(employeeId: number) {
    setBusy(true);
    try {
      const updated = await simulateElstam({
        employeeId,
        validFrom: "2026-01-01",
      });
      setNotice(
        vi
          ? `Mô phỏng ELStAM thành công cho ${updated.employeeName} (v${updated.versionNumber} · Bậc ${updated.taxClass}).`
          : `ELStAM simuliert für ${updated.employeeName} (StKl ${updated.taxClass}).`,
      );
      await refreshAll(selectedPayrollRunId, selectedTaxRunId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleAttemptLiveElstam() {
    setBusy(true);
    try {
      await attemptLiveElstamSync({
        legalEntityId: effectiveEntityId,
        employeeId: employees[0]?.employeeId,
      });
      setNotice(vi ? "Đã đồng bộ ELStAM trực tuyến." : "ELStAM live synchronisiert.");
      await refreshAll(selectedPayrollRunId, selectedTaxRunId);
    } catch (e) {
      setNotice((e as Error).message);
      await refreshAll(selectedPayrollRunId, selectedTaxRunId);
    } finally {
      setBusy(false);
    }
  }

  async function handleCalculateTax() {
    if (!selectedPayrollRunId) {
      setNotice(vi ? "Vui lòng chọn hoặc chạy bảng lương gộp trước." : "Bitte zuerst Bruttolauf auswählen.");
      return;
    }
    setBusy(true);
    try {
      const detail = await calculatePayrollTax({
        payrollRunId: selectedPayrollRunId,
        papVersion,
        isRetroRecalculation: isRetro,
      });
      setTaxRunDetail(detail);
      setSelectedTaxRunId(detail.run.taxRunId);
      const blockerCount = detail.validations.filter((v) => v.severity === "BLOCKER" && v.status === "OPEN").length;
      if (blockerCount > 0) {
        setNotice(
          vi
            ? `Đã tính thuế với ${blockerCount} cảnh báo chặn đang mở — vui lòng kiểm tra tab Cảnh báo & Chốt kỳ.`
            : `${blockerCount} offene Steuer-Blocker gefunden.`,
        );
      } else {
        setNotice(
          vi
            ? `Đã tính xong thuế PAP (${detail.run.papVersion}): tổng Lohnsteuer ${eurFmt(detail.run.totalLohnsteuerEur, true)}.`
            : `PAP-Steuerlauf abgeschlossen (${detail.run.papVersion}).`,
        );
      }
      await refreshAll(selectedPayrollRunId, detail.run.taxRunId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleOverrideValidation(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!overrideTarget) return;
    if (overrideReason.trim().length < 10) {
      return setFormError(vi ? "Vui lòng nhập lý do xác nhận hợp lệ dài tối thiểu 10 ký tự." : "Bitte mindestens 10 Zeichen angeben.");
    }
    setBusy(true);
    setFormError(null);
    try {
      await overridePayrollValidation(overrideTarget.validationId, overrideReason.trim());
      setOverrideTarget(null);
      setOverrideReason("");
      setNotice(vi ? "Đã xác nhận bỏ qua cảnh báo với dấu vết kiểm toán." : "Blocker mit Begründung überschrieben.");
      await refreshAll(selectedPayrollRunId, selectedTaxRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const activeValidations = taxRunDetail?.validations ?? taxOverview?.validations ?? [];
  const openBlockers = activeValidations.filter((v) => v.severity === "BLOCKER" && v.status === "OPEN").length;
  const openWarnings = activeValidations.filter((v) => v.severity === "WARNING" && v.status === "OPEN").length;

  const parsedTrace = useMemo(() => {
    if (!inspectSnapshot) return null;
    try {
      const inp = JSON.parse(inspectSnapshot.inputSnapshotJson) as Record<string, unknown>;
      const tr = JSON.parse(inspectSnapshot.traceJson) as {
        grundfreibetragEur?: number;
        zvEEur?: number;
        zvEForSolzKistEur?: number;
        solzFreigrenzeAnnualEur?: number;
        basisAnnualLohnsteuerForSolzKistEur?: number;
        steps?: Array<{ step: string; formula: string; valueEur: string }>;
      };
      return { inp, tr };
    } catch {
      return null;
    }
  }, [inspectSnapshot]);

  return (
    <div className="ui-page">
      {canWriteTax && (
        <PageHeroBar
          actions={
            <div className="flex flex-wrap gap-2">
              <button type="button" className="ui-btn ui-btn-secondary" disabled={busy} onClick={handleAttemptLiveElstam}>
                <Radio size={14} />
                {vi ? "Thử đồng bộ ELStAM trực tuyến" : "ELStAM Live-Sync prüfen"}
              </button>
              <button
                type="button"
                className="ui-btn ui-btn-secondary"
                onClick={() => openEditProfile(employees[0]?.employeeId ?? 0)}
              >
                {vi ? "Cập nhật hồ sơ thuế" : "Steuerprofil erfassen"}
              </button>
              <button
                type="button"
                className="ui-btn ui-btn-primary"
                disabled={busy || !selectedPayrollRunId}
                onClick={handleCalculateTax}
              >
                <Calculator size={15} />
                {vi ? "Tính thuế theo PAP" : "Lohnsteuer nach PAP berechnen"}
              </button>
            </div>
          }
        />
      )}

      <KpiStrip columns={4}>
        <KpiCard
          label={vi ? "Trạng thái kênh ELStAM trực tuyến" : "ELStAM Live-Kanal"}
          value={taxOverview?.elstamLiveEnabled ? (vi ? "Đang bật" : "Aktiv") : (vi ? "Chưa kích hoạt" : "Deaktiviert")}
          hint={vi ? "An toàn mặc định · dùng Mô phỏng / Thủ công" : "Live-Integration gesperrt"}
          icon={WifiOff}
          tone={taxOverview?.elstamLiveEnabled ? "info" : "neutral"}
        />
        <KpiCard
          label={vi ? "Tổng thuế Lohnsteuer" : "Lohnsteuer gesamt"}
          value={taxRunDetail ? eurFmt(taxRunDetail.run.totalLohnsteuerEur, vi) : "—"}
          hint={taxRunDetail ? `${taxRunDetail.run.papVersion} · ${taxRunDetail.run.isRetroRecalculation ? "Retro" : "Chính kỳ"}` : vi ? "Chưa có đợt tính" : "Kein Steuerlauf"}
          icon={Landmark}
          tone="brand"
        />
        <KpiCard
          label={vi ? "Phụ thu SolZ + Nhà thờ KiSt" : "SolZ & Kirchensteuer"}
          value={taxRunDetail ? eurFmt(taxRunDetail.run.totalSolzEur + taxRunDetail.run.totalKistEur, vi) : "—"}
          hint={
            taxRunDetail
              ? `SolZ: ${eurFmt(taxRunDetail.run.totalSolzEur, vi)} · KiSt: ${eurFmt(taxRunDetail.run.totalKistEur, vi)}`
              : undefined
          }
          icon={Sparkles}
          tone="info"
        />
        <KpiCard
          label={vi ? "Chặn thiếu dữ liệu / Cảnh báo" : "Blocker & Hinweise"}
          value={`${openBlockers} / ${openWarnings}`}
          hint={openBlockers > 0 ? (vi ? "Bị chặn chốt kỳ cho tới khi xử lý" : "Sperre aktiv") : (vi ? "Sẵn sàng chốt kỳ lương" : "Freigabebereit")}
          icon={ShieldAlert}
          tone={openBlockers > 0 ? "danger" : openWarnings > 0 ? "warn" : "success"}
          onClick={() => setActiveTab("validations")}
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
                aria-label={vi ? "Đợt lương gộp nguồn" : "Brutto-Entgeltlauf"}
                value={selectedPayrollRunId ?? ""}
                onChange={(e) => void handlePayrollRunSelect(e.target.value ? Number(e.target.value) : null)}
              >
                {payrollRuns.length === 0 && (
                  <option value="">{vi ? "Chưa có đợt lương gộp" : "Kein Bruttolauf"}</option>
                )}
                {payrollRuns.map((r) => (
                  <option key={r.payrollRunId} value={r.payrollRunId}>
                    {`${r.periodCode} · Đợt #${r.runNumber} (${eurFmt(r.totalGrossEur, vi)})`}
                  </option>
                ))}
              </select>
              <select
                aria-label={vi ? "Phiên bản PAP theo năm" : "PAP-Version"}
                value={papVersion}
                onChange={(e) => setPapVersion(e.target.value)}
              >
                {(taxOverview?.supportedPapVersions ?? ["PAP_2025", "PAP_2026", "PAP_2027"]).map((ver) => (
                  <option key={ver} value={ver}>{ver.replace("_", " ")}</option>
                ))}
              </select>
              <label className="flex items-center gap-1.5 text-xs font-medium">
                <input type="checkbox" checked={isRetro} onChange={(e) => setIsRetro(e.target.checked)} />
                <span>{vi ? "Tái tính kỳ lịch sử (Retro)" : "Historische Nachberechnung"}</span>
              </label>
            </>
          }
          right={
            (taxOverview?.taxRuns.length ?? 0) > 0 && (
              <select
                aria-label={vi ? "Kết quả tính thuế" : "Steuerlauf-Historie"}
                value={selectedTaxRunId ?? ""}
                onChange={(e) => e.target.value && void handleTaxRunSelect(Number(e.target.value))}
              >
                {(taxOverview?.taxRuns ?? []).map((tr) => (
                  <option key={tr.taxRunId} value={tr.taxRunId}>
                    {`#${tr.taxRunId} · ${tr.periodCode} · ${tr.papVersion}${tr.isRetroRecalculation ? " (Retro)" : ""} · ${tr.status}`}
                  </option>
                ))}
              </select>
            )
          }
        />

        <div className="mb-3">
          <SegmentedTabs
            ariaLabel={vi ? "Phân mục thuế lương Đức" : "Lohnsteuer-Bereiche"}
            value={activeTab}
            onChange={setActiveTab}
            tabs={[
              { id: "profiles", label: vi ? "Hồ sơ thuế & ELStAM" : "Steuerprofile & ELStAM", icon: Database, badge: taxOverview?.profiles.length },
              { id: "calculation", label: vi ? "Kết quả PAP & Phụ thu" : "Lohnsteuer, SolZ & KiSt", icon: Calculator, badge: taxRunDetail?.items.length },
              { id: "validations", label: vi ? "Cảnh báo & Chốt kỳ" : "Blocker & Validierung", icon: AlertTriangle, badge: openBlockers + openWarnings },
              { id: "snapshots", label: vi ? "Truy vết & Bộ chuẩn PAP" : "Trace & Golden Cases", icon: History },
            ]}
          />
        </div>

        {loading && !taxOverview ? (
          <p className="text-sm text-[var(--muted)]">{vi ? "Đang tải dữ liệu thuế..." : "Lade Steuerdaten..."}</p>
        ) : activeTab === "profiles" ? (
          <div className="space-y-4">
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Hiệu lực" : "Gültigkeit"}</th>
                    <th>{vi ? "Bậc thuế" : "Steuerklasse"}</th>
                    <th>{vi ? "Nhà thờ / Bang" : "KiSt / Land"}</th>
                    <th>{vi ? "Con / Giảm trừ năm" : "Kinder / Freibetrag"}</th>
                    <th>{vi ? "Nguồn & Phiên bản" : "Quelle & Version"}</th>
                    <th>{vi ? "Xác minh ELStAM" : "Status"}</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {(taxOverview?.profiles ?? []).map((p) => (
                    <tr key={p.taxProfileId}>
                      <td>
                        <strong>{p.employeeName}</strong>
                        <div className="text-xs text-[var(--muted)]">{p.employeeCode}{p.taxIdNr ? ` · ID ${p.taxIdNr}` : ""}</div>
                      </td>
                      <td>{p.validFrom}{p.validTo ? ` → ${p.validTo}` : ""}</td>
                      <td>
                        {p.taxClass ? (
                          <StatusBadge tone="brand">{`${vi ? "Bậc" : "StKl"} ${p.taxClass}${p.taxFactor ? ` (x${p.taxFactor})` : ""}`}</StatusBadge>
                        ) : (
                          <StatusBadge tone="danger">{vi ? "Thiếu bậc thuế" : "Fehlt"}</StatusBadge>
                        )}
                      </td>
                      <td>{p.churchTaxIndicator} · {p.federalStateCode ?? "BW"}</td>
                      <td>
                        <div>{`${vi ? "Con:" : "KFB:"} ${p.childAllowanceFactor}`}</div>
                        {p.taxFreeAllowanceAnnualEur > 0 && (
                          <div className="text-xs text-[var(--muted)]">{`${vi ? "Miễn giảm:" : "Freibetrag:"} ${eurFmt(p.taxFreeAllowanceAnnualEur, vi)}`}</div>
                        )}
                      </td>
                      <td>
                        <StatusBadge tone={p.source === "ELSTAM_SIMULATOR" ? "info" : "neutral"}>
                          {`${p.source} · v${p.versionNumber}`}
                        </StatusBadge>
                      </td>
                      <td>
                        <StatusBadge tone={p.verificationStatus === "VERIFIED" ? "success" : p.verificationStatus === "REJECTED" ? "danger" : "warn"}>
                          {p.verificationStatus === "VERIFIED"
                            ? (vi ? "Đã xác minh" : "Verifiziert")
                            : p.verificationStatus === "REJECTED"
                              ? (vi ? "Từ chối" : "Abgelehnt")
                              : (vi ? "Chờ xác minh" : "Prüfung offen")}
                        </StatusBadge>
                      </td>
                      <td>
                        {canWriteTax && (
                          <div className="flex flex-wrap gap-1.5 justify-center">
                            <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => openEditProfile(p.employeeId, p)}>
                              {vi ? "Sửa" : "Bearbeiten"}
                            </button>
                            <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" disabled={busy} onClick={() => handleSimulateElstam(p.employeeId)}>
                              {vi ? "Mô phỏng ELStAM" : "Simulieren"}
                            </button>
                          </div>
                        )}
                      </td>
                    </tr>
                  ))}
                  {canWriteTax &&
                    employees
                      .filter((emp) => !(taxOverview?.profiles ?? []).some((p) => p.employeeId === emp.employeeId))
                      .map((emp) => (
                        <tr key={`missing-${emp.employeeId}`}>
                          <td>
                            <strong>{emp.displayName}</strong>
                            <div className="text-xs text-[var(--muted)]">{emp.employeeCode}</div>
                          </td>
                          <td>—</td>
                          <td><StatusBadge tone="danger">{vi ? "Chưa có hồ sơ thuế" : "Kein Profil"}</StatusBadge></td>
                          <td>—</td>
                          <td>—</td>
                          <td>—</td>
                          <td><StatusBadge tone="danger">{vi ? "Sẽ chặn khi chốt kỳ" : "Blocker"}</StatusBadge></td>
                          <td>
                            <div className="flex flex-wrap gap-1.5 justify-center">
                              <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => openEditProfile(emp.employeeId)}>
                                {vi ? "Nhập tay" : "Anlegen"}
                              </button>
                              <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" disabled={busy} onClick={() => handleSimulateElstam(emp.employeeId)}>
                                {vi ? "Mô phỏng ELStAM" : "Simulieren"}
                              </button>
                            </div>
                          </td>
                        </tr>
                      ))}
                </tbody>
              </table>
              </div>
            </div>

            <div>
              <h3 className="mb-2 text-sm font-semibold">{vi ? "Nhật ký đồng bộ & sự kiện ELStAM" : "ELStAM Ereignisprotokoll"}</h3>
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                      <th>{vi ? "Sự kiện" : "Ereignis"}</th>
                      <th>{vi ? "Kênh kết nối" : "Kanal"}</th>
                      <th>{vi ? "Trạng thái" : "Status"}</th>
                      <th>{vi ? "Thông điệp chi tiết" : "Nachricht"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {(taxOverview?.elstamEvents ?? []).map((ev) => (
                      <tr key={ev.elstamEventId}>
                        <td>{ev.employeeName}</td>
                        <td><code>{ev.eventType}</code></td>
                        <td>{ev.channelMode}</td>
                        <td>
                          <StatusBadge tone={ev.status === "APPLIED" ? "success" : "danger"}>
                            {ev.status === "APPLIED"
                              ? (vi ? "Đã áp dụng" : "Angewandt")
                              : ev.status === "BLOCKED_LIVE_NOT_ENABLED"
                                ? (vi ? "Bị chặn (chưa bật live)" : "Live deaktiviert")
                                : ev.status}
                          </StatusBadge>
                        </td>
                        <td className="text-xs">{ev.message}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            </div>
          </div>
        ) : activeTab === "calculation" ? (
          taxRunDetail && taxRunDetail.items.length > 0 ? (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Loại thuế / Phụ thu" : "Steuerart"}</th>
                    <th>{vi ? "Thu nhập chịu thuế" : "Bemessungsgrundlage"}</th>
                    <th>{vi ? "Mức tham chiếu / Tỷ lệ" : "Steuersatz / Hinweis"}</th>
                    <th>{vi ? "Bang / Nhà thờ" : "Land / Kirche"}</th>
                    <th>{vi ? "Phiên bản PAP" : "PAP"}</th>
                    <th>{vi ? "Số thuế khấu trừ" : "Betrag"}</th>
                  </tr>
                </thead>
                <tbody>
                  {taxRunDetail.items.map((it) => (
                    <tr key={it.taxItemId}>
                      <td>
                        <strong>{it.employeeName}</strong>
                        <div className="text-xs text-[var(--muted)]">{it.employeeCode}</div>
                      </td>
                      <td>
                        <StatusBadge tone={it.taxCategory === "LOHNSTEUER" ? "brand" : it.taxCategory === "KIRCHENSTEUER" ? "violet" : "info"}>
                          {it.taxCategory === "LOHNSTEUER"
                            ? (vi ? "Thuế thu nhập (Lohnsteuer)" : "Lohnsteuer")
                            : it.taxCategory === "SOLIDARITAETSZUSCHLAG"
                              ? (vi ? "Phụ thu đoàn kết (SolZ)" : "Solidaritätszuschlag")
                              : (vi ? "Thuế nhà thờ (KiSt)" : "Kirchensteuer")}
                        </StatusBadge>
                      </td>
                      <td>{eurFmt(it.taxableBasisEur, vi)}</td>
                      <td className="text-xs">{it.appliedRateInfo}</td>
                      <td>{it.federalStateCode} · {it.churchTaxIndicator}</td>
                      <td><code>{it.papVersion}</code></td>
                      <td><strong>{eurFmt(it.amountEur, vi)}</strong></td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          ) : (
            <EmptyPanel
              icon={Calculator}
              title={vi ? "Chưa có dòng thuế nào được tính" : "Noch keine Steuerpositionen"}
              description={vi ? "Chọn đợt bảng lương gộp và nhấn \"Tính thuế theo PAP\" ở thanh công cụ trên." : "Wählen Sie einen Bruttolauf und starten Sie die PAP-Berechnung."}
            />
          )
        ) : activeTab === "validations" ? (
          activeValidations.length > 0 ? (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Betroffene Person"}</th>
                    <th>{vi ? "Giai đoạn" : "Phase"}</th>
                    <th>{vi ? "Mức độ" : "Typ"}</th>
                    <th>{vi ? "Nội dung lỗi / cảnh báo" : "Beschreibung"}</th>
                    <th>{vi ? "Trạng thái" : "Status"}</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {activeValidations.map((v) => (
                    <tr key={v.validationId}>
                      <td>
                        <strong>{v.employeeName}</strong>
                        <div className="text-xs text-[var(--muted)]">{v.ruleCode}</div>
                      </td>
                      <td>{v.phase}</td>
                      <td>
                        <StatusBadge tone={v.severity === "BLOCKER" ? "danger" : "warn"}>
                          {v.severity === "BLOCKER" ? (vi ? "Chặn (Blocker)" : "Blocker") : (vi ? "Cảnh báo" : "Hinweis")}
                        </StatusBadge>
                      </td>
                      <td className="text-xs">
                        <div>{vi ? v.messageVi : v.messageDe}</div>
                        {v.overrideReason && (
                          <div className="mt-1 text-emerald-700">{`${vi ? "Lý do Override:" : "Override:"} ${v.overrideReason}`}</div>
                        )}
                      </td>
                      <td>
                        <StatusBadge tone={v.status === "OPEN" ? "danger" : "success"}>
                          {v.status === "OPEN" ? (vi ? "Đang mở" : "Offen") : v.status === "OVERRIDDEN" ? (vi ? "Đã bỏ qua có lý do" : "Überschrieben") : (vi ? "Đã xử lý" : "Gelöst")}
                        </StatusBadge>
                      </td>
                      <td>
                        {canWriteTax && v.status === "OPEN" ? (
                          v.overridable ? (
                            <button
                              type="button"
                              className="ui-btn ui-btn-secondary ui-btn-sm"
                              onClick={() => {
                                setFormError(null);
                                setOverrideTarget(v);
                                setOverrideReason("");
                              }}
                            >
                              {vi ? "Xác nhận bỏ qua" : "Override"}
                            </button>
                          ) : (
                            <span className="text-xs text-red-700">{vi ? "Bắt buộc sửa hồ sơ thuế" : "Pflichtdaten fehlen"}</span>
                          )
                        ) : "—"}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          ) : (
            <EmptyPanel
              icon={FileCheck}
              title={vi ? "Không có lỗi hay cảnh báo chặn nào" : "Keine Blocker vorhanden"}
              description={vi ? "Tất cả hồ sơ thuế trong đợt chạy đều hợp lệ và sẵn sàng chốt kỳ." : "Alle Steuerprofile sind vollständig."}
            />
          )
        ) : (
          <div className="space-y-6">
            <div>
              <h3 className="mb-2 text-sm font-semibold">{vi ? "Truy vết kết quả tính thuế từng nhân viên" : "Berechnungs-Snapshots & Trace"}</h3>
              {taxRunDetail && taxRunDetail.snapshots.length > 0 ? (
                <div className="ui-table-card">
                  <div className="ui-table-scroll">
                    <table className="ui-table">
                    <thead>
                      <tr>
                        <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                        <th>{vi ? "PAP & Hồ sơ" : "PAP / Profil"}</th>
                        <th>{vi ? "Cơ sở chịu thuế" : "Steuerbrutto"}</th>
                        <th>{vi ? "Giảm trừ năm" : "Freibetrag"}</th>
                        <th>{vi ? "Lohnsteuer" : "LSt"}</th>
                        <th>{vi ? "SolZ / KiSt" : "SolZ / KiSt"}</th>
                        <th>{vi ? "Tổng thuế" : "Gesamt"}</th>
                        <th>{vi ? "Truy vết" : "Trace"}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {taxRunDetail.snapshots.map((s) => (
                        <tr key={s.snapshotId}>
                          <td>
                            <strong>{s.employeeName}</strong>
                            <div className="text-xs text-[var(--muted)]">{s.employeeCode}</div>
                          </td>
                          <td><code>{`${s.papVersion} · v${s.taxProfileVersion}`}</code></td>
                          <td>{eurFmt(s.taxableBasisEur, vi)}</td>
                          <td>{eurFmt(s.taxFreeAllowanceEur, vi)}</td>
                          <td>{eurFmt(s.lohnsteuerEur, vi)}</td>
                          <td>{`${eurFmt(s.solzEur, vi)} / ${eurFmt(s.kistEur, vi)}`}</td>
                          <td><strong>{eurFmt(s.totalTaxEur, vi)}</strong></td>
                          <td>
                            <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => setInspectSnapshot(s)}>
                              <Eye size={13} />
                              {vi ? "Xem truy vết" : "Trace"}
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                  </div>
                </div>
              ) : (
                <EmptyPanel icon={History} title={vi ? "Chưa có snapshot tính thuế trong đợt chạy này" : "Keine Snapshots vorhanden"} />
              )}
            </div>

            <div>
              <h3 className="mb-2 flex items-center gap-2 text-sm font-semibold">
                <ClipboardCheck size={16} />
                {vi ? "Bộ kiểm chuẩn PAP của chuyên viên thuế (Golden Cases)" : "PAP Golden Cases"}
              </h3>
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Tình huống chuẩn" : "Testfall"}</th>
                      <th>{vi ? "PAP / Bậc / Bang" : "Parameter"}</th>
                      <th>{vi ? "Thu nhập chịu thuế" : "Brutto"}</th>
                      <th>{vi ? "Khoảng chuẩn LSt" : "Soll-Bereich LSt"}</th>
                      <th>{vi ? "Lohnsteuer / SolZ / KiSt thực tế" : "Ist-Ergebnis"}</th>
                      <th>{vi ? "Kết quả" : "Status"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {goldenCases.map((g) => (
                      <tr key={g.caseId}>
                        <td>
                          <strong>{g.caseId}</strong> · {g.title}
                        </td>
                        <td><code>{`${g.papVersion} · StKl ${g.taxClass} · ${g.federalStateCode} (${g.churchTaxIndicator})`}</code></td>
                        <td>{eurFmt(g.monthlyTaxableGrossEur, vi)}</td>
                        <td>{`${eurFmt(g.expectedMinLohnsteuerEur, vi)} – ${eurFmt(g.expectedMaxLohnsteuerEur, vi)}`}</td>
                        <td>{`${eurFmt(g.actualLohnsteuerEur, vi)} / ${eurFmt(g.actualSolzEur, vi)} / ${eurFmt(g.actualKistEur, vi)}`}</td>
                        <td>
                          <StatusBadge tone={g.passed ? "success" : "danger"} icon={g.passed ? CheckCircle2 : AlertTriangle}>
                            {g.passed ? (vi ? "Đạt chuẩn" : "Bestanden") : (vi ? "Sai lệch" : "Fehler")}
                          </StatusBadge>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            </div>
          </div>
        )}
      </div>

      {/* Modal: Edit Tax Profile */}
      <Modal open={showProfileModal} title={vi ? "Cập nhật hồ sơ đặc điểm thuế Đức" : "Steuerprofil erfassen"} onClose={() => setShowProfileModal(false)}>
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
                    <span>{vi ? "Bậc thuế (Steuerklasse 1–6)" : "Steuerklasse"}</span>
                    <select value={pfTaxClass} onChange={(e) => setPfTaxClass(Number(e.target.value))}>
                      <option value={1}>{vi ? "Bậc I (Độc thân)" : "Klasse I (Ledig)"}</option>
                      <option value={2}>{vi ? "Bậc II (Cha/mẹ đơn thân)" : "Klasse II (Alleinerziehend)"}</option>
                      <option value={3}>{vi ? "Bậc III (Đã kết hôn - thu nhập chính)" : "Klasse III (Verheiratet)"}</option>
                      <option value={4}>{vi ? "Bậc IV (Đã kết hôn - ngang bằng / Faktor)" : "Klasse IV (Verheiratet / Faktor)"}</option>
                      <option value={5}>{vi ? "Bậc V (Đã kết hôn - vợ/chồng bậc III)" : "Klasse V"}</option>
                      <option value={6}>{vi ? "Bậc VI (Việc làm thứ 2+)" : "Klasse VI (Zweitjob)"}</option>
                    </select>
                  </label>
                  <label>
                    <span>{vi ? "Thuế nhà thờ (Kirchensteuer)" : "Kirchensteuermerkmal"}</span>
                    <select value={pfChurch} onChange={(e) => setPfChurch(e.target.value)}>
                      <option value="NONE">{vi ? "Không nộp (NONE)" : "Keine (NONE)"}</option>
                      <option value="EV">EV (Evangelisch)</option>
                      <option value="RK">RK (Römisch-katholisch)</option>
                      <option value="AK">AK (Altkatholisch)</option>
                    </select>
                  </label>
                </div>
                <div className="grid grid-cols-2 gap-3">
                  <label>
                    <span>{vi ? "Bang làm việc (Bundesland)" : "Bundesland"}</span>
                    <select value={pfStateCode} onChange={(e) => setPfStateCode(e.target.value)}>
                      {GERMAN_STATES.map((st) => (
                        <option key={st.code} value={st.code}>{st.name}</option>
                      ))}
                    </select>
                  </label>
                  <label>
                    <span>{vi ? "Hệ số miễn giảm con (Kinderfreibetrag)" : "Kinderfreibetragszähler"}</span>
                    <input type="number" step="0.5" min="0" max="10" value={pfChildFactor} onChange={(e) => setPfChildFactor(e.target.value)} />
                  </label>
                </div>
                <div className="grid grid-cols-2 gap-3">
                  <label>
                    <span>{vi ? "Mã số thuế (Steuer-ID 11 số)" : "Steuer-ID"}</span>
                    <input value={pfTaxIdNr} onChange={(e) => setPfTaxIdNr(e.target.value)} placeholder="12345678901" />
                  </label>
                  {pfTaxClass === 4 && (
                    <label>
                      <span>{vi ? "Hệ số Faktor (Bậc IV)" : "Faktor (StKl IV)"}</span>
                      <input type="number" step="0.001" min="0.1" max="1.0" value={pfTaxFactor} onChange={(e) => setPfTaxFactor(e.target.value)} placeholder="0.950" />
                    </label>
                  )}
                </div>
                <div className="grid grid-cols-2 gap-3">
                  <label>
                    <span>{vi ? "Khoản miễn thuế năm (EUR)" : "Jahresfreibetrag (EUR)"}</span>
                    <input type="number" step="0.01" min="0" value={pfTaxFreeAnnual} onChange={(e) => setPfTaxFreeAnnual(e.target.value)} />
                  </label>
                  <label>
                    <span>{vi ? "Khoản cộng tính thuế năm (EUR)" : "Hinzurechnungsbetrag (EUR)"}</span>
                    <input type="number" step="0.01" min="0" value={pfAddAnnual} onChange={(e) => setPfAddAnnual(e.target.value)} />
                  </label>
                </div>
                <label>
                  <span>{vi ? "Trạng thái xác minh" : "Verifizierung"}</span>
                  <select value={pfVerifStatus} onChange={(e) => setPfVerifStatus(e.target.value)}>
                    <option value="VERIFIED">{vi ? "Đã xác minh (VERIFIED)" : "Verifiziert"}</option>
                    <option value="PENDING_REVIEW">{vi ? "Chờ xác minh ELStAM (PENDING_REVIEW)" : "Prüfung offen"}</option>
                  </select>
                </label>
                <label className="flex items-center gap-2 pt-1">
                  <input type="checkbox" checked={pfSingleParent} onChange={(e) => setPfSingleParent(e.target.checked)} />
                  <span>{vi ? "Áp dụng giảm trừ cha/mẹ đơn thân (Entlastungsbetrag)" : "Alleinerziehenden-Entlastung"}</span>
                </label>
                <label>
                  <span>{vi ? "Ghi chú hồ sơ" : "Notizen"}</span>
                  <input value={pfNotes} onChange={(e) => setPfNotes(e.target.value)} />
                </label>
              </fieldset>
            </div>
            <div className="modal-footer">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowProfileModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
              <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Lưu phiên bản mới" : "Speichern"}</button>
            </div>
          </form>
        </Modal>

      {/* Modal: Override Validation */}
      <Modal open={!!overrideTarget} title={vi ? "Xác nhận bỏ qua cảnh báo theo quy trình" : "Validierung mit Begründung überschreiben"} onClose={() => setOverrideTarget(null)}>
        {overrideTarget && (
          <form onSubmit={handleOverrideValidation} noValidate>
            <div className="modal-body">
              <ModalAlert message={formError} />
              <fieldset className="editor-body" disabled={busy}>
                <div className="rounded-lg border border-amber-300 bg-amber-50 p-3 text-xs">
                  <strong>{overrideTarget.employeeName} · {overrideTarget.ruleCode}</strong>
                  <p className="mt-1">{vi ? overrideTarget.messageVi : overrideTarget.messageDe}</p>
                </div>
                <label>
                  <span>{vi ? "Lý do xác nhận hợp lệ (tối thiểu 10 ký tự)" : "Begründung (mind. 10 Zeichen)"}</span>
                  <textarea
                    value={overrideReason}
                    onChange={(e) => setOverrideReason(e.target.value)}
                    rows={3}
                    required
                    placeholder={vi ? "VD: Đã đối chiếu giấy tờ thuế gốc của nhân viên ngày..." : "Begründung für Revision"}
                  />
                </label>
              </fieldset>
            </div>
            <div className="modal-footer">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setOverrideTarget(null)}>{vi ? "Đóng" : "Abbrechen"}</button>
              <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Ghi nhận Override" : "Override speichern"}</button>
            </div>
          </form>
        )}
      </Modal>

      {/* Modal: Inspect PAP Tax Snapshot Trace */}
      <Modal open={!!inspectSnapshot} title={inspectSnapshot ? `${vi ? "Truy vết tính thuế PAP" : "Steuerberechnungs-Trace"} · ${inspectSnapshot.employeeName}` : ""} onClose={() => setInspectSnapshot(null)}>
        {inspectSnapshot && (
          <>
          <div className="modal-body">
            <div className="space-y-3 text-xs">
              <div className="grid grid-cols-2 gap-2 rounded-lg border border-[var(--border)] bg-[var(--surface-soft)] p-3">
                <div><strong>PAP:</strong> {inspectSnapshot.papVersion}</div>
                <div><strong>{vi ? "Hồ sơ thuế:" : "Profil:"}</strong> v{inspectSnapshot.taxProfileVersion}</div>
                <div><strong>{vi ? "Cơ sở chịu thuế:" : "Basis:"}</strong> {eurFmt(inspectSnapshot.taxableBasisEur, vi)}</div>
                <div><strong>{vi ? "Giảm trừ miễn thuế năm:" : "Freibetrag:"}</strong> {eurFmt(inspectSnapshot.taxFreeAllowanceEur, vi)}</div>
                <div><strong>Lohnsteuer:</strong> {eurFmt(inspectSnapshot.lohnsteuerEur, vi)}</div>
                <div><strong>SolZ / KiSt:</strong> {`${eurFmt(inspectSnapshot.solzEur, vi)} / ${eurFmt(inspectSnapshot.kistEur, vi)}`}</div>
              </div>

              {parsedTrace?.tr.steps && (
                <div className="ui-table-card">
                  <div className="ui-table-scroll">
                    <table className="ui-table">
                    <thead>
                      <tr>
                        <th>{vi ? "Bước PAP" : "Schritt"}</th>
                        <th>{vi ? "Công thức / Diễn giải" : "Berechnung"}</th>
                        <th>{vi ? "Giá trị (EUR)" : "Wert"}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {parsedTrace.tr.steps.map((st, i) => (
                        <tr key={`${st.step}-${i}`}>
                          <td><code>{st.step}</code></td>
                          <td>{st.formula}</td>
                          <td><strong>{st.valueEur}</strong></td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                  </div>
                </div>
              )}

              <details className="rounded-lg border border-[var(--border)] p-2">
                <summary className="cursor-pointer font-semibold">{vi ? "Ảnh chụp tham số đầu vào (JSON)" : "Input Snapshot (JSON)"}</summary>
                <pre className="mt-2 overflow-x-auto text-[11px]">{inspectSnapshot.inputSnapshotJson}</pre>
              </details>
            </div>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-primary" onClick={() => setInspectSnapshot(null)}>{vi ? "Đóng" : "Schließen"}</button>
          </div>
          </>
        )}
      </Modal>
    </div>
  );
}
