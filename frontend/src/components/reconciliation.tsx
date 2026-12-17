import { useEffect, useMemo, useState } from "react";
import {
  AlertTriangle,
  ArrowRight,
  Building,
  Camera,
  Check,
  CheckCircle2,
  Clock,
  FileCheck,
  Filter,
  Fingerprint,
  Lock,
  MapPin,
  RefreshCw,
  ShieldAlert,
  TrendingUp,
  UserCheck,
} from "lucide-react";
import { useNotice } from "../lib/notice";
import { useI18n } from "../lib/i18n-data";
import { formatFaceVerificationBadge } from "../lib/pwa";
import { berlinDate, berlinTime, formatDurationMinutes } from "../lib/work-time";
import {
  api,
  resolveAttendanceException,
  type AttendanceChangeRequest,
  type Branch,
  type ReconciliationItem,
  type ReconciliationKpi,
} from "../lib/api";
import { Modal } from "./experience";
import {
  ConfirmModal,
  EmptyPanel,
  FilterToolbar,
  KpiCard,
  KpiStrip,
  ModalAlert,
  PageHeroBar,
  SegmentedTabs,
  StatusBadge,
} from "./ui/ops-primitives";

function formatTimeRange(startIso: string | null, endIso: string | null): string {
  if (!startIso && !endIso) return "--:--";
  const fmt = (iso: string | null) => {
    if (!iso) return "--:--";
    try {
      return berlinTime(iso);
    } catch {
      return iso.slice(11, 16);
    }
  };
  return `${fmt(startIso)} – ${fmt(endIso)}`;
}

function safeExternalUrl(raw: string | null): string | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (/^https?:\/\//i.test(trimmed)) return trimmed;
  return null;
}

export function ReconciliationView({
  branches,
  currentUserId,
  selfEmployeeId,
  userRoles = [],
}: {
  branches: Branch[];
  currentUserId?: string;
  selfEmployeeId?: number | null;
  userRoles?: string[];
}) {
  const { lang } = useI18n();
  const notify = useNotice();
  const vi = lang === "vi";

  const [selectedBranchId, setSelectedBranchId] = useState<string>(branches[0]?.id ?? "");
  const effectiveBranchId = branches.some((b) => b.id === selectedBranchId)
    ? selectedBranchId
    : (branches[0]?.id ?? "");

  const [activeTab, setActiveTab] = useState<"reconcile" | "requests" | "lock">("reconcile");
  const [statusFilter, setStatusFilter] = useState<string>("ALL");
  const [reqStatusFilter, setReqStatusFilter] = useState<string>("ALL");
  const [fromDate, setFromDate] = useState<string>("");
  const [toDate, setToDate] = useState<string>("");
  const [reloadSeq, setReloadSeq] = useState(0);

  const [fetched, setFetched] = useState<{
    key: string;
    kpis: ReconciliationKpi | null;
    items: ReconciliationItem[];
    changeRequests: AttendanceChangeRequest[];
    error: string | null;
  }>({ key: "", kpis: null, items: [], changeRequests: [], error: null });

  const [selectedRequestToDecide, setSelectedRequestToDecide] = useState<AttendanceChangeRequest | null>(null);
  const [selectedDetailId, setSelectedDetailId] = useState<number | null>(null);
  const [approvingId, setApprovingId] = useState<number | null>(null);

  const isHrOrAdmin = useMemo(
    () => userRoles.some((r) => r === "HR_OFFICER" || r === "SYSTEM_ADMIN"),
    [userRoles],
  );

  const queryKey = effectiveBranchId
    ? `${effectiveBranchId}|${statusFilter}|${fromDate}|${toDate}|${reloadSeq}`
    : "";

  const invalidDateRange = Boolean(fromDate && toDate && toDate < fromDate);

  useEffect(() => {
    if (!effectiveBranchId || invalidDateRange) return;
    let active = true;
    const params = new URLSearchParams({ branchId: effectiveBranchId });
    if (fromDate) params.set("fromDate", fromDate);
    if (toDate) params.set("toDate", toDate);

    const itemParams = new URLSearchParams(params);
    itemParams.set("filterStatus", statusFilter);

    Promise.all([
      api<ReconciliationKpi>(`/reconciliation/kpis?${params.toString()}`),
      api<ReconciliationItem[]>(`/reconciliation/items?${itemParams.toString()}`),
      api<AttendanceChangeRequest[]>(
        `/reconciliation/change-requests?branchId=${encodeURIComponent(effectiveBranchId)}&statusFilter=ALL`,
      ),
    ])
      .then(([kpis, items, changeRequests]) => {
        if (!active) return;
        setFetched({ key: queryKey, kpis, items, changeRequests, error: null });
      })
      .catch((err) => {
        if (!active) return;
        setFetched((prev) => ({
          ...prev,
          key: queryKey,
          error: (err as Error).message,
        }));
      });

    return () => {
      active = false;
    };
  }, [effectiveBranchId, statusFilter, fromDate, toDate, reloadSeq, queryKey, invalidDateRange]);

  const loading = Boolean(effectiveBranchId) && !invalidDateRange && fetched.key !== queryKey;
  const kpis = fetched.kpis;
  const items = fetched.items;
  const changeRequests = fetched.changeRequests;

  const selectedItemDetail = useMemo(
    () => (selectedDetailId != null ? items.find((i) => i.timesheetId === selectedDetailId) ?? null : null),
    [items, selectedDetailId],
  );

  const filteredRequests = useMemo(() => {
    if (reqStatusFilter === "ALL") return changeRequests;
    return changeRequests.filter((r) => r.status === reqStatusFilter);
  }, [changeRequests, reqStatusFilter]);

  const pendingReqCount = useMemo(
    () => changeRequests.filter((r) => r.status === "PENDING" || r.status === "HR_ESCALATED").length,
    [changeRequests],
  );

  const isOwnRecord = (employeeId: number, employeeCode?: string) =>
    (selfEmployeeId != null && employeeId === selfEmployeeId) ||
    Boolean(currentUserId && (employeeId.toString() === currentUserId || employeeCode === currentUserId));

  const triggerReload = () => setReloadSeq((n) => n + 1);

  const handleApproveDirect = async (timesheetId: number) => {
    setApprovingId(timesheetId);
    try {
      await api(`/reconciliation/timesheets/${timesheetId}/approve`, "POST", {});
      notify(vi ? "Đã phê duyệt bảng công." : "Stundenzettel freigegeben.");
      triggerReload();
    } catch (e) {
      notify((e as Error).message);
    } finally {
      setApprovingId(null);
    }
  };

  if (branches.length === 0) {
    return (
      <div className="ui-page">
        <EmptyPanel
          icon={FileCheck}
          title={vi ? "Chưa có chi nhánh để đối soát" : "Keine Niederlassung für den Abgleich"}
          description={vi ? "Tạo ít nhất một chi nhánh trong Cơ cấu tổ chức trước." : "Legen Sie zuerst eine Niederlassung an."}
        />
      </div>
    );
  }

  return (
    <div className="ui-page">
      <PageHeroBar
        actions={
          <>
            <label className="sr-only" htmlFor="rec-branch-select">
              {vi ? "Chi nhánh" : "Niederlassung"}
            </label>
            <div className="flex items-center gap-2">
              <Building size={16} className="text-[var(--muted)]" aria-hidden="true" />
              <select
                id="rec-branch-select"
                aria-label={vi ? "Chi nhánh" : "Niederlassung"}
                value={effectiveBranchId}
                onChange={(e) => setSelectedBranchId(e.target.value)}
                className="ui-select"
              >
                {branches.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name} ({b.city})
                  </option>
                ))}
              </select>
            </div>
            <button
              type="button"
              onClick={triggerReload}
              className="ui-btn ui-btn-secondary"
              title={vi ? "Tải lại dữ liệu" : "Aktualisieren"}
            >
              <RefreshCw size={15} className={loading ? "animate-spin" : ""} aria-hidden="true" />
              <span>{vi ? "Tải lại" : "Aktualisieren"}</span>
            </button>
          </>
        }
      />

      {(fetched.error || invalidDateRange) && (
        <ModalAlert
          tone="danger"
          message={
            invalidDateRange
              ? (vi ? "Ngày kết thúc phải sau hoặc bằng ngày bắt đầu." : "Das Enddatum muss nach dem Startdatum liegen.")
              : fetched.error
          }
        />
      )}

      <KpiStrip columns={4}>
        <KpiCard
          label={vi ? "Tổng giờ công thực tế" : "Gesamtarbeitszeit"}
          value={formatDurationMinutes(kpis?.totalWorkedMinutes ?? 0)}
          hint={`${kpis?.totalTimesheets ?? 0} ${vi ? "ca làm việc" : "Einsätze"}`}
          icon={Clock}
          tone="brand"
        />
        <KpiCard
          label={vi ? "Tổng giờ làm thêm (OT)" : "Überstunden"}
          value={`+${formatDurationMinutes(kpis?.totalOvertimeMinutes ?? 0)}`}
          hint={`${vi ? "Đi muộn:" : "Verspätung:"} ${formatDurationMinutes(kpis?.totalLateMinutes ?? 0)}`}
          icon={TrendingUp}
          tone="info"
        />
        <KpiCard
          label={vi ? "Bất thường chờ xử lý" : "Offene Abweichungen"}
          value={kpis?.openExceptionsCount ?? 0}
          hint={vi ? "Cảnh báo giờ làm hoặc chênh lệch ca" : "Arbeitszeit- & Zeithinweise"}
          icon={AlertTriangle}
          tone={(kpis?.openExceptionsCount ?? 0) > 0 ? "warn" : "success"}
        />
        <KpiCard
          label={vi ? "Đơn xin sửa giờ" : "Korrekturanträge"}
          value={kpis?.pendingRequestsCount ?? 0}
          hint={vi ? "Yêu cầu từ nhân viên chờ xét duyệt" : "Anträge ausstehend"}
          icon={ShieldAlert}
          tone={(kpis?.pendingRequestsCount ?? 0) > 0 ? "violet" : "neutral"}
          onClick={() => setActiveTab("requests")}
          active={activeTab === "requests"}
        />
      </KpiStrip>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <SegmentedTabs
          ariaLabel={vi ? "Chế độ đối soát" : "Abgleich-Ansichten"}
          value={activeTab}
          onChange={setActiveTab}
          tabs={[
            {
              id: "reconcile",
              label: vi ? "Bảng đối soát ca" : "Soll-Ist-Vergleich",
              icon: FileCheck,
              badge: items.length,
            },
            {
              id: "requests",
              label: vi ? "Đơn xin sửa giờ" : "Korrekturanträge",
              icon: UserCheck,
              badge: pendingReqCount,
            },
            {
              id: "lock",
              label: vi ? "Khóa kỳ chấm công" : "Periodenabschluss",
              icon: Lock,
            },
          ]}
        />
      </div>

      {activeTab === "reconcile" && (
        <>
          <FilterToolbar
            left={
              <>
                <div className="flex items-center gap-2">
                  <Filter size={14} className="text-[var(--muted)]" aria-hidden="true" />
                  <select
                    aria-label={vi ? "Lọc theo trạng thái đối soát" : "Nach Prüfstatus filtern"}
                    value={statusFilter}
                    onChange={(e) => setStatusFilter(e.target.value)}
                    className="ui-select"
                  >
                    <option value="ALL">{vi ? "Tất cả trạng thái" : "Alle Status"}</option>
                    <option value="PENDING_APPROVAL">{vi ? "Chờ duyệt" : "Ausstehend"}</option>
                    <option value="APPROVED">{vi ? "Đã duyệt" : "Genehmigt"}</option>
                    <option value="LOCKED">{vi ? "Đã khóa" : "Gesperrt"}</option>
                  </select>
                </div>
                <label className="flex items-center gap-1.5 text-xs text-[var(--muted)]">
                  <span>{vi ? "Từ" : "Von"}</span>
                  <input
                    type="date"
                    aria-label={vi ? "Từ ngày" : "Von Datum"}
                    value={fromDate}
                    onChange={(e) => setFromDate(e.target.value)}
                    className="ui-input"
                  />
                </label>
                <label className="flex items-center gap-1.5 text-xs text-[var(--muted)]">
                  <span>{vi ? "Đến" : "Bis"}</span>
                  <input
                    type="date"
                    aria-label={vi ? "Đến ngày" : "Bis Datum"}
                    value={toDate}
                    min={fromDate || undefined}
                    onChange={(e) => setToDate(e.target.value)}
                    className="ui-input"
                  />
                </label>
              </>
            }
            right={
              (fromDate || toDate || statusFilter !== "ALL") && (
                <button
                  type="button"
                  onClick={() => {
                    setFromDate("");
                    setToDate("");
                    setStatusFilter("ALL");
                  }}
                  className="ui-btn ui-btn-ghost ui-btn-sm"
                >
                  {vi ? "Xóa bộ lọc" : "Filter zurücksetzen"}
                </button>
              )
            }
          />

          <div className="ui-table-card">
            <div className="ui-table-scroll">
              <table className="ui-table">
                <thead>
                  <tr>
                    <th scope="col">{vi ? "Nhân viên & Ngày" : "Mitarbeiter & Tag"}</th>
                    <th scope="col">{vi ? "Kế hoạch / Thực tế" : "Soll / Ist-Zeit"}</th>
                    <th scope="col">{vi ? "Chênh lệch" : "Delta"}</th>
                    <th scope="col">{vi ? "Cảnh báo giờ làm" : "Hinweise"}</th>
                    <th scope="col">{vi ? "Trạng thái" : "Status"}</th>
                    <th scope="col">{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {loading ? (
                    <tr>
                      <td colSpan={6} className="py-10 text-center text-[var(--muted)]">
                        {vi ? "Đang tải dữ liệu đối soát..." : "Lade Abgleichdaten..."}
                      </td>
                    </tr>
                  ) : items.length === 0 ? (
                    <tr>
                      <td colSpan={6} className="py-10 text-center text-[var(--muted)]">
                        {vi ? "Không có ca làm việc nào trong kỳ đối soát." : "Keine Einträge vorhanden."}
                      </td>
                    </tr>
                  ) : (
                    items.map((item) => {
                      const isSelfItem = isOwnRecord(item.employeeId, item.employeeCode);
                      const openExceptionCount = item.exceptions?.filter((e) => e.status === "OPEN").length ?? 0;
                      const blockedByException = item.hasException || openExceptionCount > 0;
                      const missingCheckOut = !item.actualEndUtc;
                      const canDirectApprove =
                        item.status !== "APPROVED" &&
                        item.status !== "LOCKED" &&
                        !isSelfItem &&
                        !blockedByException &&
                        !missingCheckOut;

                      const approveReason = isSelfItem
                        ? vi
                          ? "Vi phạm SoD: Không thể tự duyệt ca của chính mình"
                          : "SoD: Keine Selbstgenehmigung"
                        : blockedByException
                          ? vi
                            ? "Cần giải quyết các bất thường OPEN trong Chi tiết trước khi duyệt"
                            : "Bitte zuerst offene Abweichungen unter Details klären"
                          : missingCheckOut
                            ? vi
                              ? "Chưa có giờ kết thúc ca (Checkout)"
                              : "Ausstempeln fehlt"
                            : "";

                      return (
                        <tr key={item.timesheetId}>
                          <td>
                            <div className="font-semibold text-[var(--ink)]">{item.employeeName}</div>
                            <div className="text-xs text-[var(--muted)] flex items-center justify-center gap-1.5 mt-0.5 tabular-nums whitespace-nowrap">
                              <span className="font-mono text-[var(--ops-accent)] font-semibold">{item.employeeCode}</span>
                              <span>•</span>
                              <span>{item.workDate}</span>
                            </div>
                          </td>
                          <td className="tabular-nums text-xs space-y-1">
                            <div className="whitespace-nowrap">
                              <span className="text-[var(--muted)] mr-1">{vi ? "Kế hoạch:" : "Soll:"}</span>
                              {item.plannedStartUtc ? (
                                <span className="font-mono font-medium">
                                  {formatTimeRange(item.plannedStartUtc, item.plannedEndUtc)} ({item.plannedBreakMinutes}m)
                                </span>
                              ) : (
                                <span className="italic text-[var(--muted)]">{vi ? "Ngoài lịch" : "Ungeplant"}</span>
                              )}
                            </div>
                            <div className="whitespace-nowrap">
                              <span className="text-[var(--muted)] mr-1">{vi ? "Thực tế:" : "Ist:"}</span>
                              {item.actualStartUtc ? (
                                <div className="inline-flex flex-col items-center gap-1">
                                  <span className="font-mono font-bold text-[var(--ink)]">
                                    {formatTimeRange(item.actualStartUtc, item.actualEndUtc)} · {formatDurationMinutes(item.workedMinutes)} ({item.actualBreakMinutes}m)
                                  </span>
                                  {(item.checkinGeofenceStatus || item.checkinFaceStatus) && (
                                    <div className="flex flex-wrap justify-center gap-1 text-[10px]">
                                      {item.checkinGeofenceStatus && item.checkinGeofenceStatus !== "NO_LOCATION_COORDS" && (
                                        <StatusBadge tone={item.checkinGeofenceStatus === "IN_RANGE" ? "success" : "warn"} icon={MapPin}>
                                          {item.checkinDistanceMeters != null ? `${Math.round(item.checkinDistanceMeters)}m` : item.checkinGeofenceStatus}
                                        </StatusBadge>
                                      )}
                                      {item.checkinFaceStatus && item.checkinFaceStatus !== "NOT_ENROLLED" && (() => {
                                        const badge = formatFaceVerificationBadge(item.checkinFaceStatus, vi);
                                        const isPasskey = item.checkinFaceStatus === "PASSKEY_VERIFIED";
                                        return (
                                          <StatusBadge tone={badge.tone} icon={isPasskey ? Fingerprint : Camera}>
                                            {badge.label}
                                            {!isPasskey && item.checkinFaceScore != null ? ` ${Math.round(item.checkinFaceScore * 100)}%` : ""}
                                          </StatusBadge>
                                        );
                                      })()}
                                    </div>
                                  )}
                                </div>
                              ) : (
                                <StatusBadge tone="danger">{vi ? "Chưa chấm công" : "Keine Buchung"}</StatusBadge>
                              )}
                            </div>
                          </td>
                          <td className="tabular-nums">
                            <span
                              className={`font-bold ${
                                item.deltaMinutes > 0
                                  ? "text-[var(--ops-info)]"
                                  : item.deltaMinutes < 0
                                    ? "text-[var(--ops-warn)]"
                                    : "text-[var(--ops-accent)]"
                              }`}
                            >
                              {item.deltaMinutes > 0 ? `+${item.deltaMinutes}m` : `${item.deltaMinutes}m`}
                            </span>
                            {item.lateMinutes > 0 && (
                              <div className="text-xs text-[var(--ops-danger)] font-semibold mt-0.5">
                                {vi ? `Trễ ${item.lateMinutes}m` : `Verspätung ${item.lateMinutes}m`}
                              </div>
                            )}
                          </td>
                          <td>
                            {item.exceptions && item.exceptions.length > 0 ? (
                              <div className="flex flex-col items-center gap-1 max-w-[230px] mx-auto">
                                {item.exceptions.map((ex) => (
                                  <StatusBadge
                                    key={ex.exceptionId}
                                    tone={
                                      ex.status === "RESOLVED"
                                        ? "success"
                                        : ex.exceptionType === "MISSING_CHECK_OUT" || ex.severity === "CRITICAL"
                                          ? "danger"
                                          : "warn"
                                    }
                                    icon={ex.status === "RESOLVED" ? CheckCircle2 : AlertTriangle}
                                    className="whitespace-normal rounded-lg py-1"
                                  >
                                    <span className="ui-cell-prose">
                                      {vi ? ex.descriptionVi : ex.descriptionDe}
                                      {ex.status === "RESOLVED" ? (vi ? " (Đã xử lý)" : " (Geklärt)") : ""}
                                    </span>
                                  </StatusBadge>
                                ))}
                              </div>
                            ) : (
                              <StatusBadge tone="success" icon={CheckCircle2}>
                                {vi ? "Đạt chuẩn" : "Konform"}
                              </StatusBadge>
                            )}
                          </td>
                          <td>
                            <StatusBadge
                              tone={
                                item.status === "APPROVED"
                                  ? "success"
                                  : item.status === "LOCKED"
                                    ? "neutral"
                                    : item.status === "REJECTED"
                                      ? "danger"
                                      : "warn"
                              }
                            >
                              {item.status === "APPROVED"
                                ? (vi ? "Đã duyệt" : "Genehmigt")
                                : item.status === "LOCKED"
                                  ? (vi ? "Đã khóa" : "Gesperrt")
                                  : item.status === "REJECTED"
                                    ? (vi ? "Từ chối" : "Abgelehnt")
                                    : (vi ? "Chờ duyệt" : "Ausstehend")}
                            </StatusBadge>
                          </td>
                          <td>
                            <div className="inline-flex flex-wrap items-center justify-end gap-1.5">
                              {item.status !== "APPROVED" && item.status !== "LOCKED" && (
                                <button
                                  type="button"
                                  disabled={!canDirectApprove || approvingId === item.timesheetId}
                                  title={approveReason}
                                  onClick={() => handleApproveDirect(item.timesheetId)}
                                  className="ui-btn ui-btn-primary ui-btn-sm"
                                >
                                  <Check size={14} aria-hidden="true" />
                                  <span>{vi ? "Duyệt" : "Freigeben"}</span>
                                </button>
                              )}
                              <button
                                type="button"
                                onClick={() => setSelectedDetailId(item.timesheetId)}
                                className={
                                  openExceptionCount > 0 && !item.isLocked
                                    ? "ui-btn ui-btn-secondary ui-btn-sm border-[var(--ops-warn)] text-[var(--ops-warn)]"
                                    : "ui-btn ui-btn-secondary ui-btn-sm"
                                }
                              >
                                {openExceptionCount > 0 && !item.isLocked
                                  ? (vi ? `Xử lý (${openExceptionCount})` : `Klären (${openExceptionCount})`)
                                  : (vi ? "Chi tiết" : "Details")}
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

      {activeTab === "requests" && (
        <>
          <FilterToolbar
            left={
              <div className="flex items-center gap-2">
                <Filter size={14} className="text-[var(--muted)]" aria-hidden="true" />
                <select
                  aria-label={vi ? "Lọc trạng thái đơn" : "Antragsstatus filtern"}
                  value={reqStatusFilter}
                  onChange={(e) => setReqStatusFilter(e.target.value)}
                  className="ui-select"
                >
                  <option value="ALL">{vi ? "Tất cả đơn" : "Alle Anträge"}</option>
                  <option value="PENDING">{vi ? "Chờ Quản lý duyệt" : "Ausstehend (Leitung)"}</option>
                  <option value="HR_ESCALATED">{vi ? "Chuyển HR (>60 phút)" : "HR-Eskalation (>60m)"}</option>
                  <option value="APPROVED">{vi ? "Đã duyệt" : "Genehmigt"}</option>
                  <option value="REJECTED">{vi ? "Đã từ chối" : "Abgelehnt"}</option>
                </select>
              </div>
            }
          />

          {filteredRequests.length === 0 ? (
            <EmptyPanel
              icon={UserCheck}
              title={vi ? "Không có yêu cầu điều chỉnh" : "Keine Korrekturanträge"}
              description={
                vi
                  ? "Các yêu cầu sửa giờ vào/ra hoặc thời gian nghỉ từ nhân viên sẽ xuất hiện tại đây."
                  : "Eingereichte Zeitkorrekturen der Mitarbeitenden erscheinen hier."
              }
            />
          ) : (
            <div className="space-y-3">
              {filteredRequests.map((req) => {
                const isSelfReq = isOwnRecord(req.employeeId, req.employeeCode);
                const isOpen = req.status === "PENDING" || req.status === "HR_ESCALATED";
                const needsHrOnly = (req.requiresHrEscalation || req.status === "HR_ESCALATED") && !isHrOrAdmin;
                const canDecide = isOpen && !isSelfReq && !needsHrOnly;
                const evidenceHref = safeExternalUrl(req.evidenceUrl);

                const breakOnly =
                  !req.requestedStartUtc &&
                  !req.requestedEndUtc &&
                  req.requestedBreakMinutes != null;

                return (
                  <div
                    key={req.requestId}
                    className="ui-card flex flex-col md:flex-row md:items-center justify-between gap-4"
                  >
                    <div className="space-y-1.5">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-bold text-[var(--ink)]">{req.employeeName}</span>
                        <span className="font-mono text-xs text-[var(--muted)]">({req.employeeCode})</span>
                        {req.requiresHrEscalation && (
                          <StatusBadge tone="warn" icon={ShieldAlert}>
                            {vi
                              ? `Lệch ${req.deltaMinutes}m · Cần HR duyệt`
                              : `Abweichung ${req.deltaMinutes}m · HR-Freigabe`}
                          </StatusBadge>
                        )}
                      </div>

                      <div className="text-xs text-[var(--muted)] flex flex-wrap items-center gap-2.5 tabular-nums">
                        <div>
                          <span>{vi ? "Gốc:" : "Bisher:"} </span>
                          <span className="font-mono font-semibold text-[var(--ink)]">
                            {formatTimeRange(req.currentStartUtc, req.currentEndUtc)} ({req.currentBreakMinutes}m)
                          </span>
                        </div>
                        <ArrowRight size={13} className="text-[var(--ops-accent)]" aria-hidden="true" />
                        <div>
                          <span>{vi ? "Xin sửa:" : "Beantragt:"} </span>
                          <span className="font-mono font-bold text-[var(--ops-accent)]">
                            {breakOnly
                              ? (vi
                                  ? `Chỉ điều chỉnh giờ nghỉ → ${req.requestedBreakMinutes}m`
                                  : `Nur Pause → ${req.requestedBreakMinutes}m`)
                              : `${formatTimeRange(req.requestedStartUtc, req.requestedEndUtc)}${
                                  req.requestedBreakMinutes != null
                                    ? ` (${req.requestedBreakMinutes}m ${vi ? "nghỉ" : "Pause"})`
                                    : ""
                                }`}
                          </span>
                        </div>
                      </div>

                      <div className="text-xs text-[var(--muted)]">
                        <span className="font-semibold text-[var(--ink)]">
                          {vi ? "Lý do:" : "Begründung:"}{" "}
                        </span>
                        <span className="italic">"{req.reason}"</span>
                        {req.evidenceUrl && (
                          <span className="ml-2">
                            •{" "}
                            {evidenceHref ? (
                              <a
                                href={evidenceHref}
                                target="_blank"
                                rel="noreferrer"
                                className="underline text-[var(--ops-info)]"
                              >
                                {vi ? "Chứng từ" : "Nachweis"}
                              </a>
                            ) : (
                              <span className="font-mono">{req.evidenceUrl}</span>
                            )}
                          </span>
                        )}
                      </div>

                      {req.decisionNotes && (
                        <div className="text-xs text-[var(--muted)]">
                          <span className="font-semibold">{vi ? "Ghi chú xét duyệt:" : "Entscheidungsnotiz:"} </span>
                          {req.decisionNotes}
                        </div>
                      )}
                    </div>

                    <div className="flex items-center gap-2 self-end md:self-center">
                      {isOpen ? (
                        <button
                          type="button"
                          disabled={!canDecide}
                          title={
                            isSelfReq
                              ? vi
                                ? "Vi phạm SoD: Không thể tự xét duyệt yêu cầu của chính mình"
                                : "SoD: Keine Selbstentscheidung"
                              : needsHrOnly
                                ? vi
                                  ? "Chênh lệch > 60 phút: Chỉ Nhân sự (HR) hoặc Quản trị viên mới được duyệt"
                                  : "Abweichung > 60 Min.: Nur HR oder Systemadmin"
                                : ""
                          }
                          onClick={() => setSelectedRequestToDecide(req)}
                          className="ui-btn ui-btn-primary ui-btn-sm"
                        >
                          <Check size={14} aria-hidden="true" />
                          <span>
                            {needsHrOnly
                              ? (vi ? "Chờ HR duyệt" : "Wartet auf HR")
                              : (vi ? "Xem xét & Duyệt" : "Prüfen & Entscheiden")}
                          </span>
                        </button>
                      ) : (
                        <StatusBadge tone={req.status === "APPROVED" ? "success" : "danger"}>
                          {req.status === "APPROVED"
                            ? (vi ? "Đã duyệt" : "Genehmigt")
                            : (vi ? "Đã từ chối" : "Abgelehnt")}
                        </StatusBadge>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </>
      )}

      {activeTab === "lock" && (
        <PeriodLockingCard branchId={effectiveBranchId} onSuccess={triggerReload} />
      )}

      {selectedRequestToDecide && (
        <DecideRequestModal
          request={selectedRequestToDecide}
          canDecide={
            !isOwnRecord(selectedRequestToDecide.employeeId, selectedRequestToDecide.employeeCode) &&
            !((selectedRequestToDecide.requiresHrEscalation || selectedRequestToDecide.status === "HR_ESCALATED") && !isHrOrAdmin)
          }
          onClose={() => setSelectedRequestToDecide(null)}
          onSuccess={() => {
            setSelectedRequestToDecide(null);
            triggerReload();
          }}
        />
      )}

      {selectedItemDetail && (
        <TimesheetDetailModal
          item={selectedItemDetail}
          isSelf={isOwnRecord(selectedItemDetail.employeeId, selectedItemDetail.employeeCode)}
          onClose={() => setSelectedDetailId(null)}
          onResolved={triggerReload}
        />
      )}
    </div>
  );
}

function DecideRequestModal({
  request,
  canDecide,
  onClose,
  onSuccess,
}: {
  request: AttendanceChangeRequest;
  canDecide: boolean;
  onClose: () => void;
  onSuccess: () => void;
}) {
  const { lang } = useI18n();
  const notify = useNotice();
  const vi = lang === "vi";
  const [notes, setNotes] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submitDecision = async (decision: "approve" | "reject") => {
    if (!canDecide || busy) return;
    setBusy(true);
    setError(null);
    try {
      await api(`/reconciliation/change-requests/${request.requestId}/${decision}`, "POST", { notes });
      notify(
        decision === "approve"
          ? (vi ? "Đã phê duyệt điều chỉnh giờ công!" : "Korrekturantrag genehmigt!")
          : (vi ? "Đã từ chối yêu cầu điều chỉnh giờ công." : "Korrekturantrag abgelehnt."),
      );
      onSuccess();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      wide
      busy={busy}
      title={vi ? "Xét duyệt đơn điều chỉnh giờ công" : "Korrekturantrag entscheiden"}
      description={
        vi
          ? "Kiểm tra tính hợp lệ, nguyên tắc SoD và mốc chênh lệch 60 phút."
          : "Prüfung auf Funktionstrennung (SoD) und Eskalationsschwelle."
      }
      onClose={onClose}
    >
      <div className="modal-body space-y-4">
        <ModalAlert tone="danger" message={error} onDismiss={() => setError(null)} />

        <div className="ui-card space-y-2 text-sm">
          <div className="flex flex-wrap items-center justify-between gap-2 font-bold">
            <span>
              {request.employeeName} ({request.employeeCode})
            </span>
            {request.requiresHrEscalation && (
              <StatusBadge tone="warn">
                {vi ? `Lệch ${request.deltaMinutes}m · Cần quyền HR` : `Abw. ${request.deltaMinutes}m · HR-Rolle`}
              </StatusBadge>
            )}
          </div>
          <div className="text-xs text-[var(--muted)]">
            {vi ? "Lý do nhân viên gửi:" : "Begründung:"}{" "}
            <span className="font-medium text-[var(--ink)]">"{request.reason}"</span>
          </div>
        </div>

        <div>
          <label htmlFor="reconciliation-notes" className="ui-field-label">
            {vi ? "Ghi chú phê duyệt / Căn cứ xét duyệt" : "Entscheidungsbegründung"}
          </label>
          <textarea
            id="reconciliation-notes"
            rows={2}
            value={notes}
            onChange={(e) => setNotes(e.target.value)}
            placeholder={vi ? "Đã xác nhận với trưởng ca / đúng thực tế..." : "Bestätigung liegt vor..."}
            className="ui-textarea w-full"
          />
        </div>
      </div>

      <div className="modal-footer">
        <button type="button" onClick={onClose} disabled={busy} className="ui-btn ui-btn-secondary">
          {vi ? "Đóng" : "Schließen"}
        </button>
        <button
          type="button"
          disabled={busy || !canDecide}
          onClick={() => void submitDecision("reject")}
          className="ui-btn ui-btn-danger"
        >
          {vi ? "Từ chối" : "Ablehnen"}
        </button>
        <button
          type="button"
          disabled={busy || !canDecide}
          onClick={() => void submitDecision("approve")}
          className="ui-btn ui-btn-primary"
        >
          <Check size={15} aria-hidden="true" />
          <span>{vi ? "Phê duyệt" : "Genehmigen"}</span>
        </button>
      </div>
    </Modal>
  );
}

function PeriodLockingCard({
  branchId,
  onSuccess,
}: {
  branchId: string;
  onSuccess: () => void;
}) {
  const { lang } = useI18n();
  const notify = useNotice();
  const vi = lang === "vi";
  const [lockDate, setLockDate] = useState(berlinDate);
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleLock = async () => {
    if (busy || !lockDate || !branchId) return;
    setBusy(true);
    setError(null);
    try {
      await api("/reconciliation/lock-period", "POST", { branchId, lockUpToDate: lockDate });
      notify(vi ? "Đã chốt và khóa kỳ công thành công!" : "Periode erfolgreich gesperrt!");
      setConfirming(false);
      onSuccess();
    } catch (e) {
      setError((e as Error).message);
      setConfirming(false);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="ui-card max-w-xl space-y-4">
      <div className="flex items-start gap-3">
        <div className="p-2.5 rounded-xl bg-[var(--surface-subtle)] border border-[var(--line)] text-[var(--ink)]">
          <Lock size={20} aria-hidden="true" />
        </div>
        <div>
          <h3 className="font-bold text-base text-[var(--ink)]">
            {vi ? "Khóa kỳ chấm công (Period Lock)" : "Monatsabschluss / Sperrung"}
          </h3>
          <p className="text-xs text-[var(--muted)] mt-1 leading-relaxed">
            {vi
              ? "Bảo vệ toàn vẹn dữ liệu trước khi tính bảng lương. Mọi bảng công phải được duyệt và không còn đơn sửa giờ chờ xử lý trước khi khóa."
              : "Schützt abgerechnete Stundenzettel vor Änderungen. Alle Einträge müssen vorab freigegeben sein."}
          </p>
        </div>
      </div>

      <ModalAlert tone="danger" message={error} onDismiss={() => setError(null)} />

      <div>
        <label htmlFor="reconciliation-lockDate" className="ui-field-label">
          {vi ? "Khóa đến hết ngày *" : "Stichtag *"}
        </label>
        <input
          id="reconciliation-lockDate"
          type="date"
          value={lockDate}
          onChange={(e) => setLockDate(e.target.value)}
          className="ui-input w-full"
        />
      </div>

      <div>
        <button
          type="button"
          disabled={busy || !lockDate || !branchId}
          onClick={() => setConfirming(true)}
          className="ui-btn ui-btn-primary"
        >
          <Lock size={15} aria-hidden="true" />
          <span>
            {busy ? (vi ? "Đang xử lý..." : "Wird gesperrt...") : (vi ? "Xác nhận khóa kỳ công" : "Periode sperren")}
          </span>
        </button>
      </div>

      <ConfirmModal
        open={confirming}
        busy={busy}
        onClose={() => setConfirming(false)}
        onConfirm={handleLock}
        title={vi ? "Khóa kỳ chấm công?" : "Periode sperren?"}
        description={
          vi
            ? `Các bảng công đã duyệt đến hết ngày ${lockDate} sẽ bị khóa vĩnh viễn cho kỳ lương.`
            : `Alle freigegebenen Stundenzettel bis einschließlich ${lockDate} werden gesperrt.`
        }
        confirmLabel={vi ? "Khóa kỳ công" : "Periode sperren"}
      />
    </div>
  );
}

function TimesheetDetailModal({
  item,
  isSelf,
  onClose,
  onResolved,
}: {
  item: ReconciliationItem;
  isSelf: boolean;
  onClose: () => void;
  onResolved: () => void;
}) {
  const { lang } = useI18n();
  const notify = useNotice();
  const vi = lang === "vi";
  const [notesById, setNotesById] = useState<Record<number, string>>({});
  const [busyExcId, setBusyExcId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);

  const handleResolve = async (exceptionId: number) => {
    setBusyExcId(exceptionId);
    setError(null);
    try {
      await resolveAttendanceException(exceptionId, notesById[exceptionId]?.trim() || undefined);
      notify(vi ? "Đã giải quyết bất thường chấm công." : "Abweichung geklärt.");
      onResolved();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusyExcId(null);
    }
  };

  return (
    <Modal
      open
      wide
      title={vi ? `Chi tiết đối soát: ${item.employeeName}` : `Abgleichdetails: ${item.employeeName}`}
      description={`${item.employeeCode} • ${item.workDate} • ${item.positionName}`}
      onClose={onClose}
    >
      <div className="modal-body space-y-4">
        <ModalAlert tone="danger" message={error} onDismiss={() => setError(null)} />

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
          <div className="ui-card">
            <span className="text-[var(--muted)] block font-semibold mb-1">
              {vi ? "Ca kế hoạch (Dienstplan)" : "Soll-Plan"}
            </span>
            <div className="font-mono text-sm font-bold text-[var(--ink)]">
              {item.plannedStartUtc
                ? formatTimeRange(item.plannedStartUtc, item.plannedEndUtc)
                : (vi ? "Ngoài lịch" : "Ungeplant")}
            </div>
            <div className="text-[var(--muted)] mt-1">
              {item.plannedBreakMinutes}m {vi ? "nghỉ quy định" : "Soll-Pause"}
            </div>
          </div>

          <div className="ui-card">
            <span className="text-[var(--muted)] block font-semibold mb-1">
              {vi ? "Thực tế chấm công" : "Ist-Erfassung"}
            </span>
            <div className="font-mono text-sm font-bold text-[var(--ink)]">
              {item.actualStartUtc
                ? formatTimeRange(item.actualStartUtc, item.actualEndUtc)
                : (vi ? "Chưa có dữ liệu" : "Keine Daten")}
            </div>
            <div className="text-[var(--muted)] mt-1">
              {formatDurationMinutes(item.workedMinutes)} ({item.actualBreakMinutes}m {vi ? "nghỉ" : "Pause"})
            </div>
          </div>
        </div>

        {item.exceptions && item.exceptions.length > 0 && (
          <div className="space-y-2.5">
            <h4 className="text-xs font-bold text-[var(--muted)] uppercase tracking-wider">
              {vi ? "Danh sách cảnh báo" : "Abweichungen"}
            </h4>
            <div className="space-y-2">
              {item.exceptions.map((ex) => {
                const isOpen = ex.status === "OPEN";
                const canResolve = isOpen && !item.isLocked && !isSelf;
                return (
                  <div
                    key={ex.exceptionId}
                    className="ui-card space-y-2 text-xs border-l-4"
                    style={{
                      borderLeftColor: isOpen ? "var(--ops-warn)" : "var(--ops-accent)",
                    }}
                  >
                    <div className="flex flex-wrap items-start justify-between gap-2">
                      <div className="flex items-start gap-2">
                        {isOpen ? (
                          <AlertTriangle size={15} className="text-[var(--ops-warn)] shrink-0 mt-0.5" aria-hidden="true" />
                        ) : (
                          <CheckCircle2 size={15} className="text-[var(--ops-accent)] shrink-0 mt-0.5" aria-hidden="true" />
                        )}
                        <div>
                          <div className="font-bold text-[var(--ink)]">
                            {vi ? ex.descriptionVi : ex.descriptionDe}
                          </div>
                          <div className="text-[var(--muted)] mt-0.5">
                            {ex.exceptionType === "MISSING_CHECK_OUT"
                              ? (vi ? "Thiếu chấm công ra ca" : "Fehlender Check-out")
                              : ex.exceptionType === "OFFLINE_SYNC"
                                ? (vi ? "Đồng bộ ngoại tuyến" : "Offline-Synchronisation")
                                : ex.exceptionType === "GEOFENCE_OUT_OF_RANGE"
                                  ? (vi ? "Ngoài bán kính GPS" : "Außerhalb Geofence")
                                  : ex.exceptionType === "GPS_UNAVAILABLE"
                                    ? (vi ? "Không có tín hiệu GPS chính xác" : "GPS nicht verfügbar")
                                    : ex.exceptionType === "FACE_VERIFICATION_FAILED"
                                      ? (vi ? "Khuôn mặt không khớp" : "Gesichtsprüfung fehlgeschlagen")
                                      : ex.exceptionType === "BIOMETRIC_FALLBACK"
                                        ? (vi ? "Dự phòng sinh trắc" : "Biometrie-Fallback")
                                        : ex.exceptionType}{" "}
                            • {ex.severity} • {ex.status}
                          </div>
                        </div>
                      </div>
                      <StatusBadge
                        tone={
                          !isOpen
                            ? "success"
                            : ex.exceptionType === "MISSING_CHECK_OUT" || ex.severity === "CRITICAL"
                              ? "danger"
                              : "warn"
                        }
                      >
                        {isOpen ? (vi ? "Đang mở" : "Offen") : (vi ? "Đã xử lý" : "Geklärt")}
                      </StatusBadge>
                    </div>

                    {ex.resolutionNotes && (
                      <div className="text-[var(--muted)] bg-[var(--surface-soft)] rounded-lg px-2.5 py-1.5">
                        <span className="font-semibold">{vi ? "Ghi chú xử lý:" : "Klärungsnotiz:"} </span>
                        {ex.resolutionNotes}
                      </div>
                    )}

                    {isOpen && !item.isLocked && (
                      <div className="flex flex-wrap items-center gap-2 pt-1">
                        <input
                          type="text"
                          aria-label={vi ? "Ghi chú xử lý bất thường" : "Klärungsnotiz"}
                          disabled={!canResolve || busyExcId === ex.exceptionId}
                          value={notesById[ex.exceptionId] ?? ""}
                          onChange={(e) =>
                            setNotesById((prev) => ({ ...prev, [ex.exceptionId]: e.target.value }))
                          }
                          placeholder={
                            vi
                              ? "Ghi chú xác minh (ví dụ: Đã bổ sung nghỉ bù / trưởng ca xác nhận)..."
                              : "Bestätigungsnotiz eingeben..."
                          }
                          className="ui-input flex-1 min-w-[200px]"
                        />
                        <button
                          type="button"
                          disabled={!canResolve || busyExcId === ex.exceptionId}
                          title={
                            isSelf
                              ? vi
                                ? "Vi phạm SoD: Không thể tự xử lý bất thường của chính mình"
                                : "SoD: Keine Selbstklärung"
                              : ""
                          }
                          onClick={() => void handleResolve(ex.exceptionId)}
                          className="ui-btn ui-btn-primary ui-btn-sm"
                        >
                          <Check size={14} aria-hidden="true" />
                          <span>
                            {busyExcId === ex.exceptionId
                              ? (vi ? "Đang lưu..." : "Speichert...")
                              : (vi ? "Xác nhận giải quyết" : "Als geklärt markieren")}
                          </span>
                        </button>
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          </div>
        )}
      </div>

      <div className="modal-footer">
        <button type="button" onClick={onClose} className="ui-btn ui-btn-secondary">
          {vi ? "Đóng" : "Schließen"}
        </button>
      </div>
    </Modal>
  );
}
