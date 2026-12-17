import { useEffect, useState } from "react";
import {
  AlertTriangle,
  CalendarCheck,
  CheckCircle2,
  Clock,
  Download,
  FileSearch,
  History,
  RefreshCw,
  ShieldAlert,
} from "lucide-react";
import {
  acknowledgeComplianceIncident,
  getComplianceDashboard,
  getComplianceExportUrl,
  getComplianceIncidentHistory,
  justifyComplianceIncident,
  scanCompliance,
  signOffComplianceIncident,
  type Branch,
  type ComplianceDashboard,
  type ComplianceHistoryEntry,
  type ComplianceIncident,
  type LegalEntity,
} from "../lib/api";
import { addCalendarDays, berlinDate, formatDurationMinutes } from "../lib/work-time";
import { roleTranslations, useI18n } from "../lib/i18n-data";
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

const STATUS_META: Record<string, { vi: string; de: string; tone: "danger" | "warn" | "info" | "success" | "violet" | "neutral" }> = {
  OPEN: { vi: "Đang mở", de: "Offen", tone: "danger" },
  ACKNOWLEDGED: { vi: "Đã ghi nhận", de: "Bestätigt", tone: "warn" },
  IN_REVIEW: { vi: "Đang rà soát", de: "In Prüfung", tone: "info" },
  ESCALATED_HR: { vi: "Chờ HR duyệt đóng", de: "HR-Eskalation", tone: "violet" },
  RESOLVED_JUSTIFIED: { vi: "Đã giải trình", de: "Begründet gelöst", tone: "success" },
  REMEDIATED: { vi: "Đã khắc phục", de: "Behoben", tone: "success" },
};

const GROUP_META: Record<string, { vi: string; de: string }> = {
  ADULT: { vi: "Phổ thông", de: "Erwachsene" },
  YOUTH: { vi: "Vị thành niên (<18)", de: "Jugendliche" },
  MATERNITY: { vi: "Thai sản (MuSchG)", de: "Mutterschutz" },
  RESTRICTED: { vi: "Hạn chế y tế", de: "Eingeschränkt" },
  PROTECTED_GROUP: { vi: "Nhóm bảo vệ (Ẩn chi tiết)", de: "Schutzgruppe (Maskiert)" },
};

const PHASE_META: Record<string, { vi: string; de: string }> = {
  PLANNED: { vi: "Dự kiến (Xếp ca)", de: "Planung" },
  ACTUAL: { vi: "Thực tế (Chấm công)", de: "Ist-Zeit" },
};

const SEVERITY_META: Record<string, { vi: string; de: string }> = {
  BLOCKER: { vi: "Vi phạm bắt buộc", de: "Blocker" },
  WARNING: { vi: "Cảnh báo", de: "Warnung" },
  INFO: { vi: "Thông tin", de: "Hinweis" },
};

export function ComplianceView({
  branches,
  entities = [],
  selfEmployeeId,
  canSignOff,
}: {
  branches: Branch[];
  entities?: LegalEntity[];
  userRoles?: string[];
  selfEmployeeId?: number | null;
  canSignOff: boolean;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();

  const [tab, setTab] = useState<"incidents" | "monitoring" | "rules">("incidents");
  const [branchId, setBranchId] = useState<string>("ALL");
  const [fromDate, setFromDate] = useState(() => addCalendarDays(berlinDate(), -30));
  const [toDate, setToDate] = useState(berlinDate);
  const [severityFilter, setSeverityFilter] = useState("ALL");
  const [phaseFilter, setPhaseFilter] = useState("ALL");
  const [groupFilter, setGroupFilter] = useState("ALL");
  const [statusFilter, setStatusFilter] = useState("ALL");
  const [onlyHrQueue, setOnlyHrQueue] = useState(false);

  const [dashState, setDashState] = useState<{ key: string; data: ComplianceDashboard | null }>({ key: "", data: null });
  const [scanning, setScanning] = useState(false);
  const [reloadTick, setReloadTick] = useState(0);

  const [activeIncident, setActiveIncident] = useState<ComplianceIncident | null>(null);
  const [history, setHistory] = useState<ComplianceHistoryEntry[]>([]);
  const [justNotes, setJustNotes] = useState("");
  const [evidenceUrl, setEvidenceUrl] = useState("");
  const [outcome, setOutcome] = useState<"RESOLVED_JUSTIFIED" | "REMEDIATED">("RESOLVED_JUSTIFIED");
  const [modalError, setModalError] = useState("");
  const [modalBusy, setModalBusy] = useState(false);

  const queryKey = `${branchId}|${fromDate}|${toDate}|${severityFilter}|${phaseFilter}|${groupFilter}|${statusFilter}|${reloadTick}`;
  const loading = dashState.key !== queryKey;
  const dashboard = dashState.data;

  useEffect(() => {
    let active = true;
    getComplianceDashboard({
      branchId,
      fromDate,
      toDate,
      severity: severityFilter,
      sourcePhase: phaseFilter,
      employeeGroup: groupFilter,
      status: statusFilter,
    })
      .then((res) => {
        if (active) setDashState({ key: queryKey, data: res });
      })
      .catch((e) => {
        if (active) {
          setDashState((prev) => ({ ...prev, key: queryKey }));
          notify((e as Error).message);
        }
      });
    return () => {
      active = false;
    };
  }, [queryKey, branchId, fromDate, toDate, severityFilter, phaseFilter, groupFilter, statusFilter, notify]);

  const handleScan = async () => {
    setScanning(true);
    try {
      await scanCompliance(branchId, fromDate, toDate);
      notify(vi ? "Đã quét đồng bộ cảnh báo tuân thủ." : "Compliance-Prüfung abgeschlossen.");
      setReloadTick((n) => n + 1);
    } catch (e) {
      notify((e as Error).message);
    } finally {
      setScanning(false);
    }
  };

  const openIncidentModal = async (inc: ComplianceIncident) => {
    setActiveIncident(inc);
    setJustNotes(inc.justificationNotes || "");
    setEvidenceUrl(inc.evidenceUrl || "");
    setModalError("");
    try {
      const h = await getComplianceIncidentHistory(inc.incidentId);
      setHistory(h);
    } catch {
      setHistory([]);
    }
  };

  const handleAck = async (inc: ComplianceIncident) => {
    try {
      await acknowledgeComplianceIncident(inc.incidentId);
      notify(vi ? "Đã ghi nhận cảnh báo." : "Hinweis bestätigt.");
      setReloadTick((n) => n + 1);
    } catch (e) {
      notify((e as Error).message);
    }
  };

  const handleJustify = async (closeIncident: boolean) => {
    if (!activeIncident) return;
    setModalBusy(true);
    setModalError("");
    try {
      await justifyComplianceIncident(activeIncident.incidentId, {
        justificationNotes: justNotes.trim(),
        evidenceUrl: evidenceUrl.trim() || undefined,
        outcome,
        closeIncident,
      });
      notify(
        closeIncident
          ? (vi ? "Đã giải trình và đóng cảnh báo tuân thủ." : "Compliance-Fall gelöst.")
          : (vi ? "Đã lưu giải trình (chuyển HR rà soát)." : "Erklärung gespeichert."),
      );
      setActiveIncident(null);
      setReloadTick((n) => n + 1);
    } catch (e) {
      setModalError((e as Error).message);
    } finally {
      setModalBusy(false);
    }
  };

  const handleSignOff = async (approve: boolean) => {
    if (!activeIncident) return;
    setModalBusy(true);
    setModalError("");
    try {
      await signOffComplianceIncident(activeIncident.incidentId, {
        approve,
        notes: justNotes.trim() || undefined,
        outcome,
      });
      notify(approve ? (vi ? "HR đã phê duyệt đóng vi phạm." : "Durch HR geschlossen.") : (vi ? "Đã yêu cầu bổ sung giải trình." : "Zur Nachbesserung zurückgegeben."));
      setActiveIncident(null);
      setReloadTick((n) => n + 1);
    } catch (e) {
      setModalError((e as Error).message);
    } finally {
      setModalBusy(false);
    }
  };

  const exportUrl = getComplianceExportUrl({
    branchId,
    fromDate,
    toDate,
    severity: severityFilter,
    sourcePhase: phaseFilter,
    employeeGroup: groupFilter,
    status: statusFilter,
  });

  const visibleIncidents = (dashboard?.incidents ?? []).filter((i) =>
    !onlyHrQueue ? true : i.status === "ESCALATED_HR" || (i.severity === "BLOCKER" && i.status !== "RESOLVED_JUSTIFIED" && i.status !== "REMEDIATED"),
  );

  return (
    <div className="ui-page space-y-5">
      <PageHeroBar
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <button type="button" onClick={() => void handleScan()} disabled={scanning} className="ui-btn ui-btn-secondary">
              <RefreshCw size={15} className={scanning ? "animate-spin" : ""} />
              {vi ? "Quét kiểm tra lại" : "Jetzt prüfen"}
            </button>
            <a href={exportUrl} download="compliance-report.csv" className="ui-btn ui-btn-primary">
              <Download size={15} />
              {vi ? "Xuất báo cáo CSV" : "CSV-Export"}
            </a>
          </div>
        }
      />

      <KpiStrip columns={5}>
        <KpiCard
          label={vi ? "Đang mở / Cần xử lý" : "Offen / Bestätigt"}
          value={dashboard?.kpis.openCount ?? 0}
          icon={AlertTriangle}
          tone={(dashboard?.kpis.openCount ?? 0) > 0 ? "warn" : "success"}
        />
        <KpiCard
          label={vi ? "Chờ nhân sự duyệt (Nghiêm trọng)" : "HR-Prüfung (Blocker)"}
          value={dashboard?.kpis.blockerCount ?? 0}
          hint={`${dashboard?.kpis.inReviewCount ?? 0} ${vi ? "đang rà soát" : "in Prüfung"}`}
          icon={ShieldAlert}
          tone={(dashboard?.kpis.blockerCount ?? 0) > 0 ? "danger" : "success"}
        />
        <KpiCard
          label={vi ? "Vượt bình quân 24 tuần" : "24W-Schnitt (>8h)"}
          value={dashboard?.kpis.avgWindowBreaches ?? 0}
          hint={vi ? "Giới hạn 8 giờ/ngày" : "Max. 8 Std./Werktag"}
          icon={Clock}
          tone={(dashboard?.kpis.avgWindowBreaches ?? 0) > 0 ? "warn" : "info"}
        />
        <KpiCard
          label={vi ? "Cảnh báo Chủ nhật nghỉ" : "Freie Sonntage"}
          value={dashboard?.kpis.freeSundayAlerts ?? 0}
          hint={`${vi ? "Tối thiểu" : "Min."} ${dashboard?.minFreeSundaysPerYear ?? 15}/${vi ? "năm" : "Jahr"}`}
          icon={CalendarCheck}
          tone={(dashboard?.kpis.freeSundayAlerts ?? 0) > 0 ? "danger" : "info"}
        />
        <KpiCard
          label={vi ? "Quá hạn nghỉ bù" : "Überfällige Ausgleiche"}
          value={dashboard?.kpis.overdueRestCount ?? 0}
          hint={`${dashboard?.kpis.resolvedCount ?? 0} ${vi ? "đã đóng" : "gelöst"}`}
          icon={CheckCircle2}
          tone={(dashboard?.kpis.overdueRestCount ?? 0) > 0 ? "danger" : "success"}
        />
      </KpiStrip>

      <SegmentedTabs
        ariaLabel={t("nav.compliance")}
        value={tab}
        onChange={setTab}
        tabs={[
          { id: "incidents", label: vi ? "Cảnh báo & Giải trình" : "Hinweise & Klärung", icon: ShieldAlert, badge: visibleIncidents.length },
          { id: "monitoring", label: vi ? "Kỳ bình quân 24 tuần & Chủ nhật" : "24W-Schnitt & Sonntage", icon: Clock, badge: dashboard?.employeeMonitoring.length },
          { id: "rules", label: vi ? "Quy tắc & Ngoại lệ nhà hàng" : "Regelwerk & Ausnahmen", icon: FileSearch, badge: dashboard?.rules.length },
        ]}
      />

      {tab === "incidents" && (
        <>
          <FilterToolbar
            left={
              <>
                <select value={branchId} onChange={(e) => setBranchId(e.target.value)} className="ui-select">
                  <option value="ALL">{vi ? "Tất cả chi nhánh" : "Alle Niederlassungen"}</option>
                  {branches.map((b) => (
                    <option key={b.id} value={b.id}>{b.name}</option>
                  ))}
                </select>
                <input type="date" value={fromDate} max={toDate} onChange={(e) => e.target.value && setFromDate(e.target.value)} className="ui-input" />
                <input type="date" value={toDate} min={fromDate} onChange={(e) => e.target.value && setToDate(e.target.value)} className="ui-input" />
                <select value={phaseFilter} onChange={(e) => setPhaseFilter(e.target.value)} className="ui-select">
                  <option value="ALL">{vi ? "Cả Lịch ca & Công thực" : "Plan + Ist"}</option>
                  <option value="PLANNED">{vi ? "Dự kiến (Xếp ca)" : "Planung (PLANNED)"}</option>
                  <option value="ACTUAL">{vi ? "Công thực tế" : "Ist-Zeit (ACTUAL)"}</option>
                </select>
                <select value={severityFilter} onChange={(e) => setSeverityFilter(e.target.value)} className="ui-select">
                  <option value="ALL">{vi ? "Mọi mức độ" : "Alle Schweregrade"}</option>
                  <option value="BLOCKER">{SEVERITY_META.BLOCKER[lang]}</option>
                  <option value="WARNING">{SEVERITY_META.WARNING[lang]}</option>
                  <option value="INFO">{SEVERITY_META.INFO[lang]}</option>
                </select>
                <select value={groupFilter} onChange={(e) => setGroupFilter(e.target.value)} className="ui-select">
                  <option value="ALL">{vi ? "Mọi nhóm lao động" : "Alle Gruppen"}</option>
                  <option value="ADULT">{GROUP_META.ADULT[lang]}</option>
                  <option value="YOUTH">{GROUP_META.YOUTH[lang]}</option>
                  <option value="MATERNITY">{GROUP_META.MATERNITY[lang]}</option>
                  <option value="RESTRICTED">{GROUP_META.RESTRICTED[lang]}</option>
                </select>
                <select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)} className="ui-select">
                  <option value="ALL">{vi ? "Mọi trạng thái" : "Alle Status"}</option>
                  {Object.entries(STATUS_META).map(([k, v]) => (
                    <option key={k} value={k}>{v[lang]}</option>
                  ))}
                </select>
              </>
            }
            right={
              <label className="flex items-center gap-2 text-xs font-semibold cursor-pointer">
                <input type="checkbox" checked={onlyHrQueue} onChange={(e) => setOnlyHrQueue(e.target.checked)} className="w-4 h-4" />
                <span>{vi ? "Hàng đợi nhân sự / Cần duyệt gấp" : "Nur Blocker / HR-Warteschlange"}</span>
              </label>
            }
          />

          <div className="ui-table-card">
            <div className="ui-table-scroll">
              <table className="ui-table">
                <thead>
                  <tr>
                    <th>ID</th>
                    <th>{vi ? "Ngày / Chi nhánh" : "Datum / Filiale"}</th>
                    <th>{vi ? "Nhân viên & Nhóm" : "Person & Gruppe"}</th>
                    <th>{vi ? "Nguồn / Mức" : "Phase / Grad"}</th>
                    <th>{vi ? "Quy tắc & Chi tiết cảnh báo" : "Regel & Hinweis"}</th>
                    <th>{vi ? "Trạng thái & Giải trình" : "Status & Erklärung"}</th>
                    <th>{t("ui.actions")}</th>
                  </tr>
                </thead>
                <tbody>
                  {visibleIncidents.length === 0 ? (
                    <tr>
                      <td colSpan={7} className="text-center py-10" style={{ color: "var(--muted)" }}>
                        {loading ? (vi ? "Đang tải..." : "Lädt...") : (vi ? "Không có cảnh báo tuân thủ nào trong bộ lọc." : "Keine Hinweise im Zeitraum.")}
                      </td>
                    </tr>
                  ) : (
                    visibleIncidents.map((inc) => {
                      const st = STATUS_META[inc.status] ?? { vi: inc.status, de: inc.status, tone: "neutral" as const };
                      const grp = GROUP_META[inc.employeeGroup] ?? { vi: inc.employeeGroup, de: inc.employeeGroup };
                      const isClosed = inc.status === "RESOLVED_JUSTIFIED" || inc.status === "REMEDIATED";
                      const isSelf = selfEmployeeId != null && selfEmployeeId === inc.employeeId;
                      return (
                        <tr key={inc.incidentId}>
                          <td className="font-mono text-xs">#{inc.incidentId}</td>
                          <td className="text-xs">
                            <div className="font-mono font-semibold">{inc.workDate || "—"}</div>
                            <div style={{ color: "var(--muted)" }}>{inc.branchName}</div>
                          </td>
                          <td>
                            <div className="font-semibold text-xs">{inc.employeeName}</div>
                            <StatusBadge tone={inc.employeeGroup === "ADULT" ? "neutral" : "violet"} className="mt-1">
                              {grp[lang]}
                            </StatusBadge>
                          </td>
                          <td>
                            <div className="flex flex-col items-center gap-1">
                              <StatusBadge tone={inc.sourcePhase === "PLANNED" ? "info" : "neutral"}>
                                {PHASE_META[inc.sourcePhase]?.[lang] ?? inc.sourcePhase}
                              </StatusBadge>
                              <StatusBadge tone={inc.severity === "BLOCKER" ? "danger" : inc.severity === "WARNING" ? "warn" : "neutral"}>
                                {SEVERITY_META[inc.severity]?.[lang] ?? inc.severity}
                              </StatusBadge>
                            </div>
                          </td>
                          <td className="max-w-sm">
                            <div className="text-[11px] font-mono font-bold" style={{ color: "var(--muted)" }}>
                              {inc.ruleCode} · {inc.legalReference || "ArbZG"} ({inc.ruleVersion})
                            </div>
                            <div className="ui-cell-prose text-xs mt-1">{vi ? inc.detailsVi : inc.detailsDe}</div>
                          </td>
                          <td className="max-w-xs">
                            <StatusBadge tone={st.tone}>{st[lang]}</StatusBadge>
                            {inc.justificationNotes && (
                              <div className="ui-cell-prose text-xs mt-1" style={{ color: "var(--muted)" }}>
                                {inc.justificationNotes}
                              </div>
                            )}
                          </td>
                          <td>
                            <div className="flex flex-wrap items-center justify-center gap-1.5">
                              {!isClosed && inc.status === "OPEN" && !isSelf && (
                                <button type="button" onClick={() => void handleAck(inc)} className="ui-btn ui-btn-secondary ui-btn-sm">
                                  {vi ? "Ghi nhận" : "Bestätigen"}
                                </button>
                              )}
                              <button type="button" onClick={() => void openIncidentModal(inc)} className="ui-btn ui-btn-primary ui-btn-sm">
                                <History size={13} />
                                {isClosed ? (vi ? "Lịch sử" : "Historie") : (vi ? "Giải trình" : "Klären")}
                              </button>
                            </div>
                          </td>
                        </tr>
                      );
                    })
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </>
      )}

      {tab === "monitoring" && (
        <div className="ui-table-card">
          <div className="ui-table-scroll">
            <table className="ui-table">
              <thead>
                <tr>
                  <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                  <th>{vi ? "Chi nhánh & Nhóm" : "Filiale & Gruppe"}</th>
                  <th>{vi ? "Giờ công thực 24 tuần" : "24W-Ist-Arbeitszeit"}</th>
                  <th>{vi ? "TB / Ngày làm (<= 8h)" : "Ø Std./Werktag (<= 8h)"}</th>
                  <th>{vi ? "Chủ nhật đã làm / Còn nghỉ" : "Sonntage / Verbleibend frei"}</th>
                  <th>{vi ? "Nghỉ bù đang mở / Quá hạn" : "Ersatzruhetage"}</th>
                </tr>
              </thead>
              <tbody>
                {(dashboard?.employeeMonitoring ?? []).length === 0 ? (
                  <tr>
                    <td colSpan={6} className="text-center py-10" style={{ color: "var(--muted)" }}>
                      {vi ? "Chưa có dữ liệu giám sát nhân sự." : "Keine Überwachungsdaten vorhanden."}
                    </td>
                  </tr>
                ) : (
                  (dashboard?.employeeMonitoring ?? []).map((m) => (
                    <tr key={m.employeeId}>
                      <td>
                        <div className="font-semibold text-sm">{m.employeeName}</div>
                        <div className="text-xs font-mono" style={{ color: "var(--muted)" }}>{m.employeeCode}</div>
                      </td>
                      <td>
                        <div className="text-xs font-medium">{m.branchName}</div>
                        <StatusBadge tone={m.employeeGroup === "ADULT" ? "neutral" : "violet"} className="mt-1">
                          {GROUP_META[m.employeeGroup]?.[lang] ?? m.employeeGroup}
                        </StatusBadge>
                      </td>
                      <td className="font-mono text-xs tabular-nums">
                        <div>{formatDurationMinutes(m.avgWindowMinutes)} / {formatDurationMinutes(m.avgMaxAllowedMinutes)}</div>
                        <div style={{ color: "var(--muted)" }}>{m.avgWindowStart} → {m.avgWindowEnd}</div>
                      </td>
                      <td>
                        <StatusBadge tone={m.exceedsAverage8h ? "danger" : "success"}>
                          {m.avgHoursPerWorkday.toFixed(2)} h/d
                        </StatusBadge>
                      </td>
                      <td>
                        <div className="flex flex-col items-center gap-1">
                          <StatusBadge tone={m.freeSundayRisk ? "danger" : "success"}>
                            {m.freeSundaysRemaining} {vi ? "CN nghỉ" : "frei"} ({vi ? "Min" : "Min."} {m.minRequiredFreeSundays})
                          </StatusBadge>
                          <span className="text-[11px]" style={{ color: "var(--muted)" }}>
                            {vi ? `Đã làm ${m.workedSundaysYear} CN` : `${m.workedSundaysYear} Sonntage gearbeitet`}
                          </span>
                        </div>
                      </td>
                      <td>
                        <div className="flex items-center justify-center gap-1.5">
                          <StatusBadge tone={m.openCompensatoryRestCount > 0 ? "warn" : "neutral"}>
                            {m.openCompensatoryRestCount} {vi ? "mở" : "offen"}
                          </StatusBadge>
                          {m.overdueCompensatoryRestCount > 0 && (
                            <StatusBadge tone="danger">
                              {m.overdueCompensatoryRestCount} {vi ? "quá hạn" : "überfällig"}
                            </StatusBadge>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {tab === "rules" && (
        <div className="space-y-4">
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            {entities.map((e) => (
              <div key={e.id} className="ui-card space-y-1.5">
                <div className="flex items-center justify-between gap-2">
                  <b>{e.name} ({e.code})</b>
                  <StatusBadge tone={e.restaurantRestExceptionEnabled ? "warn" : "info"}>
                    {e.restaurantRestExceptionEnabled
                      ? (vi ? "Ngoại lệ nghỉ 10h nhà hàng: BẬT" : "Gaststätten-Ruhezeit 10h: AKTIV")
                      : (vi ? "Nghỉ giữa 2 ca tiêu chuẩn 11h" : "Standard-Ruhezeit 11h")}
                  </StatusBadge>
                </div>
                <div className="text-xs" style={{ color: "var(--muted)" }}>
                  {vi
                    ? `Chủ nhật nghỉ tối thiểu/năm: ${e.minFreeSundaysPerYear ?? 15} Chủ nhật · Điều chỉnh tại mục Pháp nhân.`
                    : `Mindestzahl freier Sonntage/Jahr: ${e.minFreeSundaysPerYear ?? 15} · Anpassung unter Rechtseinheiten.`}
                </div>
              </div>
            ))}
          </div>

          {(dashboard?.rules ?? []).length === 0 ? (
            <EmptyPanel icon={FileSearch} title={vi ? "Chưa có quy tắc" : "Keine Regeln"} />
          ) : (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                  <thead>
                    <tr>
                      <th>Rule Code</th>
                      <th>{vi ? "Tên quy tắc" : "Regel"}</th>
                      <th>{vi ? "Căn cứ luật" : "Rechtsgrundlage"}</th>
                      <th>{vi ? "Phiên bản" : "Version"}</th>
                      <th>{vi ? "Mức mặc định" : "Schweregrad"}</th>
                      <th>{vi ? "Trạng thái thẩm định" : "Review-Status"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {dashboard!.rules.map((r) => (
                      <tr key={r.complianceRuleId}>
                        <td className="font-mono text-xs font-bold">{r.ruleCode}</td>
                        <td className="ui-cell-prose text-xs">{vi ? (r.titleVi || r.titleDe) : (r.titleDe || r.titleVi)}</td>
                        <td className="font-mono text-xs">{r.legalReference}</td>
                        <td className="font-mono text-xs">{r.ruleVersion}</td>
                        <td>
                          <StatusBadge tone={r.defaultSeverity === "BLOCKER" ? "danger" : "warn"}>
                            {SEVERITY_META[r.defaultSeverity]?.[lang] ?? r.defaultSeverity}
                          </StatusBadge>
                        </td>
                        <td>
                          <StatusBadge tone={r.reviewStatus === "APPROVED" ? "success" : "warn"}>
                            {r.reviewStatus === "APPROVED" ? (vi ? "Đã duyệt" : "Freigegeben") : (vi ? "Chờ thẩm định" : "Prüfung offen")}
                          </StatusBadge>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          )}
        </div>
      )}

      {activeIncident && (
        <Modal
          open
          wide
          busy={modalBusy}
          title={`${vi ? "Hồ sơ cảnh báo tuân thủ" : "Compliance-Fall"} #${activeIncident.incidentId}`}
          description={`${activeIncident.employeeName} · ${activeIncident.ruleCode} (${activeIncident.legalReference || "ArbZG"})`}
          onClose={() => setActiveIncident(null)}
        >
          <div className="modal-body space-y-4 text-sm">
            <ModalAlert tone="danger" message={modalError} onDismiss={() => setModalError("")} />
            <div className="ui-card space-y-1.5" style={{ background: "var(--surface-soft)" }}>
              <div className="flex flex-wrap gap-2">
                <StatusBadge tone={activeIncident.severity === "BLOCKER" ? "danger" : "warn"}>
                  {SEVERITY_META[activeIncident.severity]?.[lang] ?? activeIncident.severity}
                </StatusBadge>
                <StatusBadge tone="info">
                  {PHASE_META[activeIncident.sourcePhase]?.[lang] ?? activeIncident.sourcePhase}
                </StatusBadge>
                <StatusBadge tone={STATUS_META[activeIncident.status]?.tone ?? "neutral"}>
                  {STATUS_META[activeIncident.status]?.[lang] ?? activeIncident.status}
                </StatusBadge>
              </div>
              <p className="text-sm">{vi ? activeIncident.detailsVi : activeIncident.detailsDe}</p>
            </div>

            {activeIncident.status !== "RESOLVED_JUSTIFIED" && activeIncident.status !== "REMEDIATED" && (
              <div className="space-y-3">
                {activeIncident.requiresHrSignoff && !canSignOff && (
                  <div className="ui-alert ui-alert-warn text-xs">
                    {vi
                      ? `Cảnh báo vi phạm bắt buộc: Quản lý chi nhánh chỉ được ghi giải trình & đính kèm chứng từ (${STATUS_META.ESCALATED_HR.vi}). Chỉ ${roleTranslations.HR_OFFICER.vi} / ${roleTranslations.SYSTEM_ADMIN.vi} mới có quyền duyệt đóng.`
                      : `BLOCKER-Hinweis: Filialleitung kann nur eine Erklärung einreichen (${STATUS_META.ESCALATED_HR.de}). Abschluss erfolgt durch ${roleTranslations.HR_OFFICER.de} / ${roleTranslations.SYSTEM_ADMIN.de}.`}
                  </div>
                )}

                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                  <div>
                    <label htmlFor="comp-outcome" className="ui-field-label">{vi ? "Hướng xử lý" : "Ergebnis"}</label>
                    <select id="comp-outcome" value={outcome} onChange={(e) => setOutcome(e.target.value as typeof outcome)} className="ui-select w-full">
                      <option value="RESOLVED_JUSTIFIED">{vi ? "Giải trình hợp lệ (RESOLVED_JUSTIFIED)" : "Begründet gelöst"}</option>
                      <option value="REMEDIATED">{vi ? "Đã điều chỉnh lịch/biện pháp (REMEDIATED)" : "Behoben"}</option>
                    </select>
                  </div>
                  <div>
                    <label htmlFor="comp-evidence" className="ui-field-label">{vi ? "Liên kết bằng chứng (URL)" : "Nachweis-URL (optional)"}</label>
                    <input id="comp-evidence" value={evidenceUrl} onChange={(e) => setEvidenceUrl(e.target.value)} placeholder="https://..." className="ui-input w-full" />
                  </div>
                </div>
                <div>
                  <label htmlFor="comp-notes" className="ui-field-label">{vi ? "Nội dung giải trình & căn cứ *" : "Begründung & Nachweis *"}</label>
                  <textarea
                    id="comp-notes"
                    rows={3}
                    value={justNotes}
                    onChange={(e) => setJustNotes(e.target.value)}
                    placeholder={vi ? "Nhập giải trình (không xóa cảnh báo gốc)..." : "Sachliche Erklärung eingeben..."}
                    className="ui-textarea w-full"
                  />
                </div>
              </div>
            )}

            <div className="space-y-2">
              <h4 className="text-xs font-bold uppercase tracking-wide" style={{ color: "var(--muted)" }}>
                {vi ? "Lịch sử xử lý bất biến" : "Unveränderliche Bearbeitungshistorie"}
              </h4>
              <div className="space-y-2 max-h-48 overflow-y-auto">
                {history.map((h) => (
                  <div key={h.historyId} className="ui-card text-xs space-y-1" style={{ padding: "0.6rem 0.85rem" }}>
                    <div className="flex justify-between gap-2">
                      <strong>{h.actionType}: {h.previousStatus || "—"} → {h.newStatus}</strong>
                      <span className="font-mono" style={{ color: "var(--muted)" }}>{h.createdAtUtc.slice(0, 19).replace("T", " ")}</span>
                    </div>
                    {h.justificationNotes && <p>{h.justificationNotes}</p>}
                  </div>
                ))}
              </div>
            </div>
          </div>
          <div className="modal-footer flex-wrap gap-2">
            <button type="button" onClick={() => setActiveIncident(null)} disabled={modalBusy} className="ui-btn ui-btn-secondary">
              {t("ui.close")}
            </button>
            {activeIncident.status !== "RESOLVED_JUSTIFIED" && activeIncident.status !== "REMEDIATED" && (
              <>
                <button type="button" onClick={() => void handleJustify(false)} disabled={modalBusy} className="ui-btn ui-btn-secondary">
                  {vi ? "Gửi giải trình" : "Erklärung einreichen"}
                </button>
                {(!activeIncident.requiresHrSignoff || canSignOff) && (
                  <button
                    type="button"
                    onClick={() => void (canSignOff && activeIncident.requiresHrSignoff ? handleSignOff(true) : handleJustify(true))}
                    disabled={modalBusy}
                    className="ui-btn ui-btn-primary"
                  >
                    {vi ? "Phê duyệt & Đóng" : "Genehmigen & Schließen"}
                  </button>
                )}
                {canSignOff && activeIncident.status === "ESCALATED_HR" && (
                  <button type="button" onClick={() => void handleSignOff(false)} disabled={modalBusy} className="ui-btn ui-btn-danger">
                    {vi ? "Trả lại bổ sung" : "Zurückweisen"}
                  </button>
                )}
              </>
            )}
          </div>
        </Modal>
      )}
    </div>
  );
}
