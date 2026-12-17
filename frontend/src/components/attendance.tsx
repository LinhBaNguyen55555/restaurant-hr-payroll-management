import { useState, useEffect, type FormEvent } from "react";
import { useDraftChanged, useDraftClose } from "../lib/draft-close";
import { findFormValidationError } from "../lib/form-validation";
import {
  Clock,
  Play,
  Square,
  Coffee,
  History,
  AlertTriangle,
  Plus,
  Edit3,
  CheckCircle2,
  FileText,
  Users,
  Camera,
  Fingerprint,
  MapPin,
  ShieldCheck,
} from "lucide-react";
import {
  api,
  approveBiometricProfile,
  listBiometricProfiles,
  rejectBiometricProfile,
  revokeBiometricProfile,
  scanMissingCheckouts,
  getMyChangeRequests,
  type AttendanceStatus,
  type AttendanceChangeRequest,
  type Branch,
  type EmployeeDto,
  type FaceProfile,
  type Timesheet,
} from "../lib/api";
import {
  BiometricConsentAndEnrollCard,
  PwaFaceGpsModal,
  PwaInstallBanner,
  type ClockVerificationPayload,
} from "./pwa-clockin";
import { formatFaceProfileStatus, formatFaceVerificationBadge, formatGeofenceMode } from "../lib/pwa";
import {
  addCalendarDays,
  berlinDate,
  berlinInstant,
  berlinTime,
  formatDurationMinutes,
  nowTimestamp,
} from "../lib/work-time";
import { useI18n } from "../lib/i18n-data";
import { useNotice } from "../lib/notice";
import { Modal } from "./experience";
import {
  FilterToolbar,
  KpiCard,
  KpiStrip,
  ModalAlert,
  PageHeroBar,
  SegmentedTabs,
  StatusBadge,
} from "./ui/ops-primitives";

const TS_STATUS_LABELS: Record<string, { vi: string; de: string }> = {
  OPEN: { vi: "Đang mở", de: "Offen" },
  PENDING_APPROVAL: { vi: "Chờ duyệt", de: "Ausstehend" },
  APPROVED: { vi: "Đã duyệt", de: "Genehmigt" },
  REJECTED: { vi: "Từ chối", de: "Abgelehnt" },
  LOCKED: { vi: "Đã khóa", de: "Gesperrt" },
};

const FACE_STATUS_LABELS: Record<string, { vi: string; de: string }> = {
  ACTIVE: { vi: "Đang hoạt động", de: "Aktiv" },
  PENDING_APPROVAL: { vi: "Chờ duyệt", de: "Prüfung offen" },
  REJECTED: { vi: "Từ chối", de: "Abgelehnt" },
  REVOKED: { vi: "Đã thu hồi", de: "Widerrufen" },
  NOT_ENROLLED: { vi: "Chưa đăng ký", de: "Nicht registriert" },
};

const EXCEPTION_LABELS: Record<string, { vi: string; de: string }> = {
  MISSING_CHECK_OUT: { vi: "Thiếu chấm công ra ca (>4h/12h)", de: "Fehlender Check-out (>4h/12h)" },
  OFFLINE_SYNC: { vi: "Đồng bộ ngoại tuyến (Lệch giờ)", de: "Offline-Synchronisation (Zeitabweichung)" },
  GEOFENCE_OUT_OF_RANGE: { vi: "Ngoài bán kính GPS", de: "Außerhalb Geofence" },
  GPS_UNAVAILABLE: { vi: "Không có GPS chính xác", de: "GPS nicht verfügbar" },
  FACE_VERIFICATION_FAILED: { vi: "Khuôn mặt không khớp / chưa chớp mắt", de: "Gesichtsprüfung fehlgeschlagen" },
  BIOMETRIC_FALLBACK: { vi: "Chấm công dự phòng", de: "Biometrie-Fallback" },
  LATE_CHECKIN: { vi: "Đi muộn", de: "Verspätung" },
  EARLY_CHECKOUT: { vi: "Về sớm", de: "Vorzeitig" },
  UNSCHEDULED_WORK: { vi: "Làm ngoài lịch", de: "Außerplanmäßig" },
  MISSED_BREAK: { vi: "Thiếu giờ nghỉ", de: "Fehlende Pause" },
  INSUFFICIENT_BREAK: { vi: "Nghỉ chưa đủ", de: "Kurze Pause" },
  DAILY_LIMIT_EXCEEDED: { vi: "Vượt giới hạn ngày", de: "Tageslimit > 10h" },
  REST_PERIOD_VIOLATION: { vi: "Thiếu nghỉ bù 11h", de: "Ruhezeit < 11h" },
  MANUAL_ENTRY: { vi: "Nhập thủ công", de: "Manuell erfasst" },
};

const CHANGE_REQ_LABELS: Record<string, { vi: string; de: string }> = {
  PENDING: { vi: "Chờ quản lý", de: "Ausstehend" },
  HR_ESCALATED: { vi: "Chờ HR (>60m)", de: "HR-Eskalation" },
  APPROVED: { vi: "Đã duyệt", de: "Genehmigt" },
  REJECTED: { vi: "Đã từ chối", de: "Abgelehnt" },
};

export function AttendanceView({
  branches,
  canManage,
  canReviewBiometrics = false,
  selfEmployeeId,
}: {
  branches: Branch[];
  canManage: boolean;
  canReviewBiometrics?: boolean;
  selfEmployeeId?: number | null;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();
  const hasSelf = selfEmployeeId != null;

  const [activeTab, setActiveTab] = useState<"my" | "biometrics" | "requests" | "team" | "biometricReview">(
    hasSelf ? "my" : canManage ? "team" : "biometricReview",
  );
  const [status, setStatus] = useState<AttendanceStatus | null>(null);
  const [timesheets, setTimesheets] = useState<Timesheet[]>([]);
  const [myRequests, setMyRequests] = useState<AttendanceChangeRequest[]>([]);
  const [branchTimesheets, setBranchTimesheets] = useState<Timesheet[]>([]);
  const [bioProfiles, setBioProfiles] = useState<FaceProfile[]>([]);
  const [selectedBranchId, setSelectedBranchId] = useState(branches[0]?.id ?? "");
  const [teamFromDate, setTeamFromDate] = useState(() => addCalendarDays(berlinDate(), -7));
  const [teamToDate, setTeamToDate] = useState(berlinDate);

  const [actionBusy, setActionBusy] = useState(false);
  const [faceModalMode, setFaceModalMode] = useState<"CHECK_IN" | "CHECK_OUT" | null>(null);
  const [bioBusyId, setBioBusyId] = useState<number | null>(null);
  const [nowTs, setNowTs] = useState(nowTimestamp);
  const [refreshTick, setRefreshTick] = useState(0);

  const [selectedTimesheetForEdit, setSelectedTimesheetForEdit] = useState<Timesheet | null>(null);
  const [showManualEntryModal, setShowManualEntryModal] = useState(false);

  const currentTab =
    !hasSelf && (activeTab === "my" || activeTab === "biometrics" || activeTab === "requests")
      ? (canManage ? "team" : "biometricReview")
      : activeTab;

  // Live minute ticker while checked in
  useEffect(() => {
    const id = setInterval(() => {
      setNowTs(nowTimestamp());
    }, 15000);
    return () => clearInterval(id);
  }, []);

  useEffect(() => {
    if (!hasSelf) return;
    let active = true;
    Promise.all([
      api<AttendanceStatus>("/attendance/status"),
      api<Timesheet[]>("/attendance/my-timesheet"),
      getMyChangeRequests().catch(() => []),
    ])
      .then(([stData, tsData, reqData]) => {
        if (!active) return;
        setStatus(stData);
        setTimesheets(tsData);
        setMyRequests(reqData);
      })
      .catch((e) => {
        if (active) notify((e as Error).message);
      });
    return () => {
      active = false;
    };
  }, [hasSelf, selfEmployeeId, refreshTick, notify]);

  useEffect(() => {
    if (!canManage || !selectedBranchId) return;
    let active = true;
    api<Timesheet[]>(
      `/attendance/branch-timesheets?branchId=${encodeURIComponent(selectedBranchId)}&fromDate=${teamFromDate}&toDate=${teamToDate}`,
    )
      .then((res) => {
        if (active) setBranchTimesheets(res);
      })
      .catch((e) => {
        if (active) notify((e as Error).message);
      });
    return () => {
      active = false;
    };
  }, [canManage, selectedBranchId, teamFromDate, teamToDate, refreshTick, notify]);

  useEffect(() => {
    if (!canReviewBiometrics) return;
    let active = true;
    listBiometricProfiles(selectedBranchId || undefined)
      .then((res) => {
        if (active) setBioProfiles(res);
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, [canReviewBiometrics, selectedBranchId, refreshTick]);

  const reloadAll = () => {
    setNowTs(nowTimestamp());
    setRefreshTick((n) => n + 1);
  };

  const genRequestId = () =>
    typeof crypto !== "undefined" && typeof crypto.randomUUID === "function"
      ? crypto.randomUUID()
      : `att-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;

  const OFFLINE_KEY = "atelier_offline_punches";
  type OfflinePunch = {
    clientRequestId: string;
    endpoint: string;
    payload: Record<string, unknown>;
    queuedAtUtc: string;
    successVi: string;
    successDe: string;
  };
  const readOfflineQueue = (): OfflinePunch[] => {
    try {
      const raw = localStorage.getItem(OFFLINE_KEY);
      return raw ? (JSON.parse(raw) as OfflinePunch[]) : [];
    } catch {
      return [];
    }
  };
  const [offlineQueue, setOfflineQueue] = useState<OfflinePunch[]>(readOfflineQueue);
  const [syncingOffline, setSyncingOffline] = useState(false);

  const persistOfflineQueue = (next: OfflinePunch[]) => {
    setOfflineQueue(next);
    try {
      localStorage.setItem(OFFLINE_KEY, JSON.stringify(next));
    } catch {
      // ignore storage quota failures
    }
  };

  const syncOfflinePunches = async () => {
    const queue = readOfflineQueue();
    if (queue.length === 0) return;
    setSyncingOffline(true);
    const remaining: OfflinePunch[] = [];
    let synced = 0;
    for (const item of queue) {
      try {
        await api(item.endpoint, "POST", { ...item.payload, isOfflineSync: true });
        synced += 1;
      } catch (err) {
        const status = err && typeof err === "object" && "status" in err ? Number((err as { status: unknown }).status) : 0;
        if (status === 0 || (typeof navigator !== "undefined" && !navigator.onLine)) {
          remaining.push(item);
        } else {
          notify((err as Error).message);
        }
      }
    }
    persistOfflineQueue(remaining);
    setSyncingOffline(false);
    if (synced > 0) {
      notify(
        vi
          ? `Đã đồng bộ ${synced} lượt chấm công ngoại tuyến (chống trùng UUID).`
          : `${synced} Offline-Buchung(en) idempotent synchronisiert.`,
      );
      reloadAll();
    }
  };

  useEffect(() => {
    const onOnline = () => {
      const queue = readOfflineQueue();
      if (queue.length > 0) {
        const event = new CustomEvent("atelier-offline-sync");
        window.dispatchEvent(event);
      }
    };
    window.addEventListener("online", onOnline);
    return () => window.removeEventListener("online", onOnline);
  }, []);

  useEffect(() => {
    const handler = () => {
      void syncOfflinePunches();
    };
    window.addEventListener("atelier-offline-sync", handler);
    return () => window.removeEventListener("atelier-offline-sync", handler);
  });

  const handleClock = async (
    endpoint: string,
    successVi: string,
    successDe: string,
    extraPayload?: ClockVerificationPayload,
  ) => {
    setActionBusy(true);
    const clientRequestId = genRequestId();
    const clientEventTimeUtc = new Date().toISOString();
    const basePayload: Record<string, unknown> = endpoint.includes("breaks/start")
      ? { breakType: "STATUTORY_BREAK", clientRequestId, clientEventTimeUtc, isOfflineSync: false }
      : { clientRequestId, clientEventTimeUtc, isOfflineSync: false, ...(extraPayload ?? {}) };
    try {
      await api(endpoint, "POST", basePayload);
      notify(vi ? successVi : successDe);
      setFaceModalMode(null);
      reloadAll();
    } catch (e) {
      const errStatus = e && typeof e === "object" && "status" in e ? Number((e as { status: unknown }).status) : 0;
      const isOffline = errStatus === 0 || (typeof navigator !== "undefined" && !navigator.onLine);
      if (isOffline) {
        const item: OfflinePunch = {
          clientRequestId,
          endpoint,
          payload: { ...basePayload, isOfflineSync: true },
          queuedAtUtc: clientEventTimeUtc,
          successVi,
          successDe,
        };
        persistOfflineQueue([...readOfflineQueue(), item]);
        setFaceModalMode(null);
        notify(
          vi
            ? "Mất kết nối mạng: đã lưu tạm chấm công khuôn mặt & GPS ngoại tuyến và sẽ đồng bộ khi trực tuyến."
            : "Offline-Modus: Gesichts-/GPS-Buchung zwischengespeichert.",
        );
      } else {
        notify((e as Error).message);
        throw e;
      }
    } finally {
      setActionBusy(false);
    }
  };

  const liveBreakMins = (() => {
    if (!status?.isCheckedIn) return 0;
    const baseBreak = status.currentBreakMinutes ?? 0;
    if (status.isOnBreak && status.breakStartUtc) {
      return Math.max(0, Math.floor((nowTs - Date.parse(status.breakStartUtc)) / 60000));
    }
    return baseBreak;
  })();

  const liveWorkedMins = (() => {
    if (!status?.isCheckedIn || !status.actualStartUtc) return 0;
    const grossSinceStart = Math.max(0, Math.floor((nowTs - Date.parse(status.actualStartUtc)) / 60000));
    if (status.isOnBreak && status.breakStartUtc) {
      const openBreak = Math.max(0, Math.floor((nowTs - Date.parse(status.breakStartUtc)) / 60000));
      return Math.max(0, grossSinceStart - (status.currentBreakMinutes ?? 0) - openBreak);
    }
    return Math.max(status.workedMinutes ?? 0, Math.max(0, grossSinceStart - (status.currentBreakMinutes ?? 0)));
  })();

  const [scanningMissing, setScanningMissing] = useState(false);

  const handleScanMissingCheckouts = async () => {
    if (!selectedBranchId || scanningMissing) return;
    setScanningMissing(true);
    try {
      const res = await scanMissingCheckouts(selectedBranchId);
      notify(
        vi
          ? `Đã quét thiếu chấm công ra ca: phát hiện ${res.flaggedCount} phiên bất thường (>4h sau ca / >12h mở).`
          : `Check-out-Prüfung abgeschlossen: ${res.flaggedCount} Auffälligkeit(en) markiert.`,
      );
      reloadAll();
    } catch (e) {
      notify((e as Error).message);
    } finally {
      setScanningMissing(false);
    }
  };

  const displayedTimesheets = currentTab === "team" ? branchTimesheets : timesheets;

  return (
    <div className="ui-page attendance-page">
      {offlineQueue.length > 0 && (
        <div className="ui-alert ui-alert-warn flex flex-wrap items-center justify-between gap-2 text-xs">
          <span>
            {vi
              ? `Có ${offlineQueue.length} lượt chấm công đang chờ đồng bộ ngoại tuyến.`
              : `${offlineQueue.length} Offline-Stempelbuchung(en) warten auf Synchronisation.`}
          </span>
          <button
            type="button"
            disabled={syncingOffline}
            onClick={() => void syncOfflinePunches()}
            className="ui-btn ui-btn-primary ui-btn-sm"
          >
            {syncingOffline ? "…" : (vi ? "Đồng bộ ngay" : "Jetzt synchronisieren")}
          </button>
        </div>
      )}
      {canManage && (
        <PageHeroBar
          actions={
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                disabled={scanningMissing || !selectedBranchId}
                onClick={() => void handleScanMissingCheckouts()}
                className="ui-btn ui-btn-secondary"
              >
                <AlertTriangle size={15} />
                {scanningMissing
                  ? (vi ? "Đang quét…" : "Prüft…")
                  : (vi ? "Quét thiếu chấm công ra ca" : "Fehlende Check-outs prüfen")}
              </button>
              <button
                type="button"
                onClick={() => setShowManualEntryModal(true)}
                className="ui-btn ui-btn-primary"
              >
                <Plus size={15} />
                {vi ? "Bổ sung giờ công thủ công" : "Zeit manuell erfassen"}
              </button>
            </div>
          }
        />
      )}

      {(hasSelf || canManage || canReviewBiometrics) && (
        <div className="flex flex-wrap items-center justify-between gap-3">
          <SegmentedTabs
            ariaLabel={t("nav.attendance")}
            value={currentTab}
            onChange={setActiveTab}
            tabs={[
              ...(hasSelf
                ? [
                    { id: "my" as const, label: vi ? "Chấm công của tôi" : "Meine Zeiterfassung", icon: Clock },
                    { id: "biometrics" as const, label: vi ? "Khuôn mặt & Quyền riêng tư" : "Gesicht & Datenschutz", icon: Camera },
                    { id: "requests" as const, label: vi ? "Đơn sửa giờ đã gửi" : "Meine Anträge", icon: FileText, badge: myRequests.filter((r) => r.status === "PENDING" || r.status === "HR_ESCALATED").length },
                  ]
                : []),
              ...(canManage
                ? [{ id: "team" as const, label: vi ? "Bảng công chi nhánh" : "Team-Stundennachweise", icon: Users }]
                : []),
              ...(canReviewBiometrics
                ? [{
                    id: "biometricReview" as const,
                    label: vi ? "Duyệt hồ sơ khuôn mặt" : "Biometrie-Prüfung",
                    icon: ShieldCheck,
                    badge: bioProfiles.filter((p) => p.status === "PENDING_APPROVAL").length || undefined,
                  }]
                : []),
            ]}
          />
        </div>
      )}

      {currentTab === "biometrics" && hasSelf && (
        <div className="space-y-4">
          <PwaInstallBanner />
          <BiometricConsentAndEnrollCard />
        </div>
      )}

      {currentTab === "biometricReview" && canReviewBiometrics && (
        <div className="space-y-4">
          <FilterToolbar
            left={
              branches.length > 0 ? (
                <select value={selectedBranchId} onChange={(e) => setSelectedBranchId(e.target.value)} className="ui-select">
                  <option value="">{vi ? "Tất cả chi nhánh" : "Alle Niederlassungen"}</option>
                  {branches.map((b) => (
                    <option key={b.id} value={b.id}>{b.name}</option>
                  ))}
                </select>
              ) : null
            }
            right={
              <span className="text-xs font-medium" style={{ color: "var(--muted)" }}>
                {vi ? `${bioProfiles.length} hồ sơ` : `${bioProfiles.length} Profile`}
              </span>
            }
          />
          <div className="ui-table-card">
            <div className="ui-table-scroll">
              <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Chi nhánh" : "Standort"}</th>
                    <th>{vi ? "Chấp thuận sinh trắc" : "Einwilligung"}</th>
                    <th>{vi ? "Trạng thái khuôn mặt" : "Gesichtsprofil"}</th>
                    <th>{vi ? "Thao tác" : "Aktionen"}</th>
                  </tr>
                </thead>
                <tbody>
                  {bioProfiles.length === 0 ? (
                    <tr>
                      <td colSpan={5} className="text-center py-8" style={{ color: "var(--muted)" }}>
                        {vi ? "Chưa có hồ sơ nhân sự nào trong phạm vi." : "Keine Profile im Bereich."}
                      </td>
                    </tr>
                  ) : (
                    bioProfiles.map((p) => {
                      const isOwn = selfEmployeeId != null && selfEmployeeId === p.employeeId;
                      return (
                        <tr key={p.employeeId}>
                          <td>
                            <div className="font-semibold">{p.employeeName}</div>
                            <div className="text-xs font-mono" style={{ color: "var(--muted)" }}>{p.employeeCode}</div>
                          </td>
                          <td className="text-xs">{p.branchName || p.branchId || "—"}</td>
                          <td>
                            <StatusBadge tone={p.consentGranted ? "success" : "neutral"}>
                              {p.consentGranted ? (vi ? "Đã đồng ý" : "Erteilt") : (vi ? "Chưa / Đã rút" : "Keine / Widerrufen")}
                            </StatusBadge>
                          </td>
                          <td>
                            <StatusBadge
                              tone={
                                p.status === "ACTIVE"
                                  ? "success"
                                  : p.status === "PENDING_APPROVAL"
                                    ? "warn"
                                    : p.status === "REJECTED" || p.status === "REVOKED"
                                      ? "danger"
                                      : "neutral"
                              }
                            >
                              {FACE_STATUS_LABELS[p.status]?.[lang] ?? p.status}
                              {p.sampleCount > 0 ? ` (${p.sampleCount})` : ""}
                            </StatusBadge>
                          </td>
                          <td>
                            <div className="flex flex-wrap items-center justify-center gap-1.5">
                              {p.status === "PENDING_APPROVAL" && (
                                <>
                                  <button
                                    type="button"
                                    disabled={isOwn || bioBusyId === p.employeeId}
                                    title={isOwn ? (vi ? "Vi phạm SoD: Không thể tự duyệt hồ sơ của mình" : "SoD-Sperre") : ""}
                                    onClick={async () => {
                                      setBioBusyId(p.employeeId);
                                      try {
                                        await approveBiometricProfile(p.employeeId);
                                        notify(vi ? "Đã kích hoạt hồ sơ khuôn mặt!" : "Profil aktiviert!");
                                        reloadAll();
                                      } catch (err) {
                                        notify((err as Error).message);
                                      } finally {
                                        setBioBusyId(null);
                                      }
                                    }}
                                    className="ui-btn ui-btn-primary ui-btn-sm"
                                  >
                                    {vi ? "Duyệt kích hoạt" : "Aktivieren"}
                                  </button>
                                  <button
                                    type="button"
                                    disabled={isOwn || bioBusyId === p.employeeId}
                                    onClick={async () => {
                                      setBioBusyId(p.employeeId);
                                      try {
                                        await rejectBiometricProfile(p.employeeId);
                                        notify(vi ? "Đã từ chối mẫu khuôn mặt." : "Profil abgelehnt.");
                                        reloadAll();
                                      } catch (err) {
                                        notify((err as Error).message);
                                      } finally {
                                        setBioBusyId(null);
                                      }
                                    }}
                                    className="ui-btn ui-btn-secondary ui-btn-sm"
                                  >
                                    {vi ? "Từ chối" : "Ablehnen"}
                                  </button>
                                </>
                              )}
                              {p.consentGranted && (
                                <button
                                  type="button"
                                  disabled={bioBusyId === p.employeeId}
                                  onClick={async () => {
                                    setBioBusyId(p.employeeId);
                                    try {
                                      await revokeBiometricProfile(p.employeeId);
                                      notify(vi ? "Đã thu hồi & xóa dữ liệu khuôn mặt." : "Biometrie widerrufen.");
                                      reloadAll();
                                    } catch (err) {
                                      notify((err as Error).message);
                                    } finally {
                                      setBioBusyId(null);
                                    }
                                  }}
                                  className="ui-btn ui-btn-danger ui-btn-sm"
                                >
                                  {vi ? "Thu hồi & Xóa" : "Widerrufen"}
                                </button>
                              )}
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
        </div>
      )}

      {currentTab === "my" && hasSelf && (
        <>
          <PwaInstallBanner />
          <div className="ui-card flex flex-col lg:flex-row items-start lg:items-center justify-between gap-5">
            <div className="space-y-2 min-w-0 max-w-full">
              <div className="flex flex-wrap items-center gap-2">
                <StatusBadge
                  tone={status?.isOnBreak ? "warn" : status?.isCheckedIn ? "success" : "neutral"}
                  icon={Clock}
                >
                  {status?.isOnBreak
                    ? (vi ? "Đang nghỉ giải lao" : "In der Pause")
                    : status?.isCheckedIn
                      ? (vi ? "Đang trong ca làm việc" : "Im Dienst (eingestempelt)")
                      : (vi ? "Chưa vào ca" : "Ausgestempelt")}
                </StatusBadge>
                {status?.shiftInfo && (
                  <StatusBadge tone="info">
                    {vi ? `Ca phân công: ${status.shiftInfo}` : `Dienstplan: ${status.shiftInfo}`}
                  </StatusBadge>
                )}
                {status?.geofenceTarget && (
                  <StatusBadge tone="info" icon={MapPin}>
                    {status.geofenceTarget.branchName} · {vi ? "Vùng GPS" : "Geofence"} {status.geofenceTarget.radiusMeters}m ({formatGeofenceMode(status.geofenceTarget.mode, vi)})
                  </StatusBadge>
                )}
                <StatusBadge
                  tone={status?.faceProfileStatus === "ACTIVE" ? "success" : "warn"}
                  icon={Camera}
                >
                  {vi ? `Khuôn mặt: ${formatFaceProfileStatus(status?.faceProfileStatus, true)}` : `Gesicht: ${formatFaceProfileStatus(status?.faceProfileStatus, false)}`}
                </StatusBadge>
              </div>
              <div className="text-3xl font-bold font-mono tabular-nums tracking-tight">
                {berlinTime(new Date(nowTs))} <span className="text-sm font-normal" style={{ color: "var(--muted)" }}>Europe/Berlin · {berlinDate(new Date(nowTs))}</span>
              </div>
              {status?.isCheckedIn && status.actualStartUtc && (
                <p className="text-xs font-medium" style={{ color: "var(--muted)" }}>
                  {vi ? `Vào ca lúc ${berlinTime(status.actualStartUtc)} · Làm thực tế: ${formatDurationMinutes(liveWorkedMins)} · Nghỉ: ${liveBreakMins}m` : `Beginn ${berlinTime(status.actualStartUtc)} · Arbeitszeit: ${formatDurationMinutes(liveWorkedMins)} · Pause: ${liveBreakMins}m`}
                </p>
              )}
            </div>

            <div className="flex flex-wrap items-center gap-2.5">
              {!status?.isCheckedIn ? (
                <button
                  type="button"
                  disabled={actionBusy}
                  onClick={() => setFaceModalMode("CHECK_IN")}
                  className="ui-btn ui-btn-primary"
                >
                  <Play size={15} />
                  {vi ? "Vào ca (khuôn mặt & GPS)" : "Gesichts- & GPS-Check-in"}
                </button>
              ) : (
                <>
                  {!status.isOnBreak ? (
                    <button
                      type="button"
                      disabled={actionBusy}
                      onClick={() => void handleClock("/attendance/breaks/start", "Bắt đầu giờ nghỉ giải lao.", "Pause gestartet.")}
                      className="ui-btn ui-btn-secondary"
                    >
                      <Coffee size={15} />
                      {vi ? "Bắt đầu nghỉ" : "Pause starten"}
                    </button>
                  ) : (
                    <button
                      type="button"
                      disabled={actionBusy}
                      onClick={() => void handleClock("/attendance/breaks/end", "Đã kết thúc giờ nghỉ.", "Pause beendet.")}
                      className="ui-btn ui-btn-secondary"
                    >
                      <CheckCircle2 size={15} />
                      {vi ? "Kết thúc nghỉ" : "Pause beenden"}
                    </button>
                  )}
                  <button
                    type="button"
                    disabled={actionBusy}
                    onClick={() => setFaceModalMode("CHECK_OUT")}
                    className="ui-btn ui-btn-danger"
                  >
                    <Square size={14} />
                    {vi ? "Ra ca (khuôn mặt & GPS)" : "Gesichts- & GPS-Check-out"}
                  </button>
                </>
              )}
              {status?.faceProfileStatus !== "ACTIVE" && (
                <button
                  type="button"
                  onClick={() => setActiveTab("biometrics")}
                  className="ui-btn ui-btn-secondary"
                >
                  <Camera size={15} />
                  {vi ? "Đăng ký khuôn mặt" : "Gesicht registrieren"}
                </button>
              )}
            </div>
          </div>

          <PwaFaceGpsModal
            open={faceModalMode !== null}
            mode={faceModalMode ?? "CHECK_IN"}
            status={status}
            busy={actionBusy}
            onClose={() => setFaceModalMode(null)}
            onConfirm={async (verificationPayload) => {
              if (faceModalMode === "CHECK_IN") {
                await handleClock("/attendance/check-in", "Đã vào ca xác thực khuôn mặt & GPS!", "Eingestempelt (Gesicht & GPS).", verificationPayload);
              } else {
                await handleClock("/attendance/check-out", "Đã ra ca xác thực khuôn mặt & GPS!", "Ausgestempelt (Gesicht & GPS).", verificationPayload);
              }
            }}
          />

          <KpiStrip columns={3}>
            <KpiCard label={vi ? "Giờ công hôm nay" : "Arbeitszeit heute"} value={status?.isCheckedIn ? formatDurationMinutes(liveWorkedMins) : "—"} icon={Clock} tone="brand" />
            <KpiCard label={vi ? "Tổng giờ tháng gần nhất" : "Erfasste Nachweise (30T)"} value={timesheets.length} icon={History} tone="info" />
            <KpiCard
              label={vi ? "Cảnh báo chấm công" : "Ausnahmen"}
              value={timesheets.filter((ts) => ts.hasException).length}
              icon={AlertTriangle}
              tone={timesheets.some((ts) => ts.hasException) ? "warn" : "success"}
            />
          </KpiStrip>
        </>
      )}

      {currentTab === "team" && canManage && (
        <FilterToolbar
          left={
            <>
              <select value={selectedBranchId} onChange={(e) => setSelectedBranchId(e.target.value)} className="ui-select">
                {branches.map((b) => (
                  <option key={b.id} value={b.id}>{b.name}</option>
                ))}
              </select>
              <input type="date" value={teamFromDate} max={teamToDate} onChange={(e) => e.target.value && setTeamFromDate(e.target.value)} className="ui-input" />
              <input type="date" value={teamToDate} min={teamFromDate} onChange={(e) => e.target.value && setTeamToDate(e.target.value)} className="ui-input" />
            </>
          }
          right={
            <span className="text-xs font-medium" style={{ color: "var(--muted)" }}>
              {vi ? `${branchTimesheets.length} bảng công` : `${branchTimesheets.length} Nachweise`}
            </span>
          }
        />
      )}

      {currentTab === "requests" ? (
        <div className="ui-table-card">
          <div className="ui-table-scroll">
            <table className="ui-table">
              <thead>
                <tr>
                  <th>{vi ? "Bảng công" : "Nachweis"}</th>
                  <th>{vi ? "Giờ đề nghị" : "Beantragte Zeit"}</th>
                  <th>{vi ? "Chênh lệch" : "Delta"}</th>
                  <th>{vi ? "Lý do" : "Begründung"}</th>
                  <th>{vi ? "Trạng thái" : "Status"}</th>
                  <th>{vi ? "Phản hồi" : "Entscheidung"}</th>
                </tr>
              </thead>
              <tbody>
                {myRequests.length === 0 ? (
                  <tr>
                    <td colSpan={6} className="text-center py-10" style={{ color: "var(--muted)" }}>
                      {vi ? "Bạn chưa gửi yêu cầu điều chỉnh giờ công nào." : "Keine Änderungsanträge eingereicht."}
                    </td>
                  </tr>
                ) : (
                  myRequests.map((req) => (
                    <tr key={req.requestId}>
                      <td className="font-mono text-xs">#{req.timesheetId}</td>
                      <td className="font-mono text-xs">
                        {req.requestedStartUtc ? berlinTime(req.requestedStartUtc) : "—"} – {req.requestedEndUtc ? berlinTime(req.requestedEndUtc) : "—"}
                        {req.requestedBreakMinutes != null ? ` (${req.requestedBreakMinutes}m)` : ""}
                      </td>
                      <td>
                        <StatusBadge tone={req.requiresHrEscalation ? "violet" : "info"}>
                          {req.deltaMinutes}m {req.requiresHrEscalation ? "(HR)" : ""}
                        </StatusBadge>
                      </td>
                      <td>
                        <div className="ui-cell-prose max-w-[260px] mx-auto text-xs">{req.reason}</div>
                      </td>
                      <td>
                        <StatusBadge
                          tone={req.status === "APPROVED" ? "success" : req.status === "REJECTED" ? "danger" : req.status === "HR_ESCALATED" ? "violet" : "warn"}
                        >
                          {CHANGE_REQ_LABELS[req.status]?.[lang] ?? req.status}
                        </StatusBadge>
                      </td>
                      <td className="text-xs" style={{ color: "var(--muted)" }}>
                        <div className="ui-cell-prose max-w-[240px] mx-auto">{req.decisionNotes || "—"}</div>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      ) : (
        <div className="ui-table-card">
          <div className="ui-table-scroll">
            <table className="ui-table">
              <thead>
                <tr>
                  {currentTab === "team" && <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>}
                  <th>{vi ? "Ngày công" : "Datum"}</th>
                  <th>{vi ? "Giờ thực tế" : "Ist-Zeit"}</th>
                  <th>{vi ? "Nghỉ giải lao" : "Pausen"}</th>
                  <th>{vi ? "Thực làm" : "Netto"}</th>
                  <th>{vi ? "Trạng thái & Cảnh báo" : "Status & Hinweise"}</th>
                  {currentTab === "my" && <th scope="col">{t("ui.actions")}</th>}
                </tr>
              </thead>
              <tbody>
                {displayedTimesheets.length === 0 ? (
                  <tr>
                    <td colSpan={currentTab === "team" ? 6 : 6} className="text-center py-10" style={{ color: "var(--muted)" }}>
                      {vi ? "Chưa có dữ liệu bảng chấm công." : "Keine Stundennachweise vorhanden."}
                    </td>
                  </tr>
                ) : (
                  displayedTimesheets.map((ts) => (
                    <tr key={ts.timesheetId}>
                      {currentTab === "team" && (
                        <td>
                          <div className="font-semibold">{ts.employeeName}</div>
                          <div className="text-xs" style={{ color: "var(--muted)" }}>{ts.employeeCode}</div>
                        </td>
                      )}
                      <td className="font-mono text-xs font-semibold">{ts.workDate}</td>
                      <td className="font-mono text-xs tabular-nums">
                        {ts.actualStartUtc ? berlinTime(ts.actualStartUtc) : "—"} – {ts.actualEndUtc ? berlinTime(ts.actualEndUtc) : "..."}
                      </td>
                      <td className="text-xs">
                        <div className="font-semibold">{ts.actualBreakMinutes}m</div>
                        {ts.breaks && ts.breaks.length > 0 && (
                          <div style={{ color: "var(--muted)" }}>
                            {ts.breaks.map((b) => `${berlinTime(b.startTimeUtc)}–${b.endTimeUtc ? berlinTime(b.endTimeUtc) : "…"}`).join(", ")}
                          </div>
                        )}
                      </td>
                      <td className="font-bold tabular-nums">{formatDurationMinutes(ts.workedMinutes)}</td>
                      <td>
                        <div className="flex flex-wrap gap-1.5 items-center">
                          <StatusBadge tone={ts.status === "APPROVED" || ts.isLocked ? "success" : ts.status === "REJECTED" ? "danger" : "warn"}>
                            {ts.isLocked ? (vi ? "Đã khóa" : "Gesperrt") : (TS_STATUS_LABELS[ts.status]?.[lang] ?? ts.status)}
                          </StatusBadge>
                          {ts.checkinGeofenceStatus && ts.checkinGeofenceStatus !== "NO_LOCATION_COORDS" && (
                            <StatusBadge tone={ts.checkinGeofenceStatus === "IN_RANGE" ? "success" : "warn"} icon={MapPin}>
                              {ts.checkinDistanceMeters != null ? `${Math.round(ts.checkinDistanceMeters)}m` : ts.checkinGeofenceStatus}
                            </StatusBadge>
                          )}
                          {ts.checkinFaceStatus && ts.checkinFaceStatus !== "NOT_ENROLLED" && (() => {
                            const badge = formatFaceVerificationBadge(ts.checkinFaceStatus, vi);
                            const isPasskey = ts.checkinFaceStatus === "PASSKEY_VERIFIED";
                            return (
                              <StatusBadge tone={badge.tone} icon={isPasskey ? Fingerprint : Camera}>
                                {badge.label}
                                {!isPasskey && ts.checkinFaceScore != null ? ` (${Math.round(ts.checkinFaceScore * 100)}%)` : ""}
                              </StatusBadge>
                            );
                          })()}
                          {ts.exceptions?.map((exc) => (
                            <StatusBadge key={exc.exceptionId} tone={exc.status === "OPEN" ? "danger" : "neutral"}>
                              {EXCEPTION_LABELS[exc.exceptionType]?.[lang] ?? exc.exceptionType}
                            </StatusBadge>
                          ))}
                        </div>
                      </td>
                      {currentTab === "my" && (
                        <td>
                          {ts.actualEndUtc && !ts.isLocked ? (
                            <button
                              type="button"
                              onClick={() => setSelectedTimesheetForEdit(ts)}
                              className="ui-btn ui-btn-secondary ui-btn-sm"
                            >
                              <Edit3 size={13} />
                              {vi ? "Đề nghị sửa giờ" : "Korrektur"}
                            </button>
                          ) : (
                            <span className="text-xs" style={{ color: "var(--muted)" }}>—</span>
                          )}
                        </td>
                      )}
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {selectedTimesheetForEdit && (
        <ChangeRequestModal
          timesheet={selectedTimesheetForEdit}
          onClose={() => setSelectedTimesheetForEdit(null)}
          onSuccess={() => {
            setSelectedTimesheetForEdit(null);
            notify(vi ? "Đã gửi yêu cầu điều chỉnh giờ công." : "Änderungsantrag übermittelt.");
            reloadAll();
          }}
        />
      )}

      {showManualEntryModal && (
        <ManualEntryModal
          branches={branches}
          initialBranchId={selectedBranchId}
          onClose={() => setShowManualEntryModal(false)}
          onSuccess={() => {
            setShowManualEntryModal(false);
            notify(vi ? "Đã lưu bản ghi giờ công thủ công." : "Manuelle Arbeitszeit gespeichert.");
            reloadAll();
          }}
        />
      )}
    </div>
  );
}

function ChangeRequestModal({
  timesheet,
  onClose,
  onSuccess,
}: {
  timesheet: Timesheet;
  onClose: () => void;
  onSuccess: () => void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const initialStart = timesheet.actualStartUtc ? berlinTime(timesheet.actualStartUtc) : "09:00";
  const initialEnd = timesheet.actualEndUtc ? berlinTime(timesheet.actualEndUtc) : "17:00";
  const initialBreak = timesheet.actualBreakMinutes ?? 30;

  const [reqStart, setReqStart] = useState(initialStart);
  const [reqEnd, setReqEnd] = useState(initialEnd);
  const [reqBreak, setReqBreak] = useState(initialBreak);
  const [reason, setReason] = useState("");
  const [evidenceUrl, setEvidenceUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const changed = useDraftChanged([reqStart, reqEnd, reqBreak, reason, evidenceUrl]);
  const { requestClose, confirmation } = useDraftClose(onClose, busy, () => changed);

  const origDate = timesheet.workDate;
  const origStartMs = timesheet.actualStartUtc ? Date.parse(timesheet.actualStartUtc) : 0;
  const origEndMs = timesheet.actualEndUtc ? Date.parse(timesheet.actualEndUtc) : 0;

  // Match backend ReconciliationService endpoint delta: |startDiff| + |endDiff| + |breakDiff|
  const previewDelta = (() => {
    try {
      const nextStartMs = Date.parse(berlinInstant(origDate, reqStart));
      const nextEndDate = reqEnd < reqStart ? addCalendarDays(origDate, 1) : origDate;
      const nextEndMs = Date.parse(berlinInstant(nextEndDate, reqEnd));
      const startDiff = origStartMs ? Math.abs(Math.round((nextStartMs - origStartMs) / 60000)) : 0;
      const endDiff = origEndMs ? Math.abs(Math.round((nextEndMs - origEndMs) / 60000)) : 0;
      const breakDiff = Math.abs((Number(reqBreak) || 0) - initialBreak);
      return startDiff + endDiff + breakDiff;
    } catch {
      return 0;
    }
  })();

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError("");
    const validationErr = findFormValidationError(e.currentTarget, vi);
    if (validationErr) {
      setError(validationErr);
      return;
    }
    setBusy(true);
    try {
      const startIso = berlinInstant(origDate, reqStart);
      const endIso = berlinInstant(reqEnd < reqStart ? addCalendarDays(origDate, 1) : origDate, reqEnd);
      await api("/reconciliation/change-requests", "POST", {
        timesheetId: timesheet.timesheetId,
        employeeId: timesheet.employeeId,
        requestedStartUtc: startIso,
        requestedEndUtc: endIso,
        requestedBreakMinutes: Number(reqBreak),
        reason: reason.trim(),
        evidenceUrl: evidenceUrl.trim() || null,
      });
      onSuccess();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      wide
      busy={busy}
      title={vi ? "Đề nghị điều chỉnh giờ chấm công" : "Korrektur der Arbeitszeit beantragen"}
      description={`${timesheet.workDate} · ${vi ? "Gốc" : "Original"}: ${initialStart}–${initialEnd} (${initialBreak}m)`}
      onClose={requestClose}
    >
      <form onSubmit={submit} noValidate>
        <div className="modal-body space-y-4">
          <ModalAlert tone="danger" message={error} onDismiss={() => setError("")} />

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            <div>
              <label htmlFor="attendance-reqStart" className="ui-field-label">{vi ? "Giờ vào mới *" : "Neuer Beginn *"}</label>
              <input id="attendance-reqStart" type="time" required value={reqStart} onChange={(e) => setReqStart(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label htmlFor="attendance-reqEnd" className="ui-field-label">{vi ? "Giờ ra mới *" : "Neues Ende *"}</label>
              <input id="attendance-reqEnd" type="time" required value={reqEnd} onChange={(e) => setReqEnd(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label htmlFor="attendance-reqBreak" className="ui-field-label">{vi ? "Nghỉ giải lao (phút)" : "Pause (Min.)"}</label>
              <input id="attendance-reqBreak" type="number" min="0" value={reqBreak} onChange={(e) => setReqBreak(Number(e.target.value))} className="ui-input w-full" />
            </div>
          </div>

          <div className={`ui-alert ${previewDelta > 60 ? "ui-alert-warn" : "ui-alert-info"}`}>
            <AlertTriangle size={16} className="shrink-0 mt-0.5" />
            <span>
              {vi
                ? `Tổng chênh lệch điều chỉnh: ${previewDelta} phút.${previewDelta > 60 ? " Vượt 60 phút → yêu cầu HR/Admin phê duyệt." : " Trong phạm vi quản lý trực tiếp duyệt."}`
                : `Gesamtabweichung: ${previewDelta} Min.${previewDelta > 60 ? " Über 60 Min. → HR-/Admin-Freigabe erforderlich." : " Im Rahmen der Standortleitung."}`}
            </span>
          </div>

          <div>
            <label htmlFor="attendance-reason" className="ui-field-label">{vi ? "Lý do chi tiết (tối thiểu 5 ký tự) *" : "Begründung (mind. 5 Zeichen) *"}</label>
            <textarea id="attendance-reason" rows={3} required minLength={5} value={reason} onChange={(e) => setReason(e.target.value)} className="ui-textarea w-full" />
          </div>

          <div>
            <label htmlFor="attendance-evidence" className="ui-field-label">{vi ? "Liên kết minh chứng (tùy chọn)" : "Nachweis-URL (optional)"}</label>
            <input id="attendance-evidence" type="url" value={evidenceUrl} onChange={(e) => setEvidenceUrl(e.target.value)} placeholder="https://…" className="ui-input w-full" />
          </div>
        </div>
        <div className="modal-footer">
          <button type="button" onClick={requestClose} disabled={busy} className="ui-btn ui-btn-secondary">
            {t("ui.cancel")}
          </button>
          <button type="submit" disabled={busy} className="ui-btn ui-btn-primary">
            {busy ? t("ui.saving") : (vi ? "Gửi đề nghị điều chỉnh" : "Antrag absenden")}
          </button>
        </div>
      </form>
      {confirmation}
    </Modal>
  );
}

function ManualEntryModal({
  branches,
  initialBranchId,
  onClose,
  onSuccess,
}: {
  branches: Branch[];
  initialBranchId: string;
  onClose: () => void;
  onSuccess: () => void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const [branchId, setBranchId] = useState(initialBranchId || branches[0]?.id || "");
  const [employees, setEmployees] = useState<EmployeeDto[]>([]);
  const [employeeId, setEmployeeId] = useState<number>(0);
  const [workDate, setWorkDate] = useState(berlinDate);
  const [startTime, setStartTime] = useState("09:00");
  const [endTime, setEndTime] = useState("17:30");
  const [breakMinutes, setBreakMinutes] = useState(30);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const changed = useDraftChanged([branchId, employeeId, workDate, startTime, endTime, breakMinutes, reason]);
  const { requestClose, confirmation } = useDraftClose(onClose, busy, () => changed);

  useEffect(() => {
    if (!branchId) return;
    let active = true;
    api<EmployeeDto[]>(`/workforce/employees?branchId=${encodeURIComponent(branchId)}&status=ACTIVE`)
      .then((res) => {
        if (!active) return;
        setEmployees(res);
        setEmployeeId(res[0]?.employeeId ?? 0);
      })
      .catch(() => {
        if (active) {
          setEmployees([]);
          setEmployeeId(0);
        }
      });
    return () => {
      active = false;
    };
  }, [branchId]);

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError("");
    const validationErr = findFormValidationError(e.currentTarget, vi);
    if (validationErr) {
      setError(validationErr);
      return;
    }
    setBusy(true);
    try {
      const startIso = berlinInstant(workDate, startTime);
      const endIso = berlinInstant(endTime < startTime ? addCalendarDays(workDate, 1) : workDate, endTime);
      await api("/attendance/manual-entry", "POST", {
        branchId,
        employeeId,
        workDate,
        startUtc: startIso,
        endUtc: endIso,
        breakMinutes: Number(breakMinutes),
        reason: reason.trim(),
      });
      onSuccess();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      wide
      busy={busy}
      title={vi ? "Bổ sung giờ công thủ công" : "Manuelle Arbeitszeiterfassung"}
      description={vi ? "Dành cho Quản lý ghi nhận giờ làm bù khi nhân viên quên bấm thẻ." : "Nachträgliche Zeiterfassung durch die Leitung."}
      onClose={requestClose}
    >
      <form onSubmit={submit} noValidate>
        <div className="modal-body space-y-4">
          <ModalAlert tone="danger" message={error} onDismiss={() => setError("")} />

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label htmlFor="attendance-branchId" className="ui-field-label">{vi ? "Chi nhánh *" : "Niederlassung *"}</label>
              <select id="attendance-branchId" value={branchId} onChange={(e) => setBranchId(e.target.value)} className="ui-select w-full">
                {branches.map((b) => (
                  <option key={b.id} value={b.id}>{b.name}</option>
                ))}
              </select>
            </div>
            <div>
              <label htmlFor="attendance-employeeId" className="ui-field-label">{vi ? "Nhân viên *" : "Mitarbeitende Person *"}</label>
              <select id="attendance-employeeId" value={employeeId} onChange={(e) => setEmployeeId(Number(e.target.value))} className="ui-select w-full">
                {employees.length === 0 ? (
                  <option value={0}>{vi ? "Đang tải nhân viên…" : "Mitarbeitende laden…"}</option>
                ) : (
                  employees.map((emp) => (
                    <option key={emp.employeeId} value={emp.employeeId}>{emp.displayName} ({emp.employeeCode})</option>
                  ))
                )}
              </select>
            </div>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-4 gap-3">
            <div>
              <label htmlFor="attendance-workDate" className="ui-field-label">{vi ? "Ngày công *" : "Datum *"}</label>
              <input id="attendance-workDate" type="date" required value={workDate} onChange={(e) => setWorkDate(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label htmlFor="attendance-startTime" className="ui-field-label">{vi ? "Giờ vào *" : "Beginn *"}</label>
              <input id="attendance-startTime" type="time" required value={startTime} onChange={(e) => setStartTime(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label htmlFor="attendance-endTime" className="ui-field-label">{vi ? "Giờ ra *" : "Ende *"}</label>
              <input id="attendance-endTime" type="time" required value={endTime} onChange={(e) => setEndTime(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label htmlFor="attendance-breakMins" className="ui-field-label">{vi ? "Nghỉ (phút)" : "Pause (Min.)"}</label>
              <input id="attendance-breakMins" type="number" min="0" step="5" value={breakMinutes} onChange={(e) => setBreakMinutes(Number(e.target.value))} className="ui-input w-full" />
            </div>
          </div>

          <div>
            <label htmlFor="attendance-reason-2" className="ui-field-label">{vi ? "Lý do bổ sung (tối thiểu 5 ký tự) *" : "Begründung (mind. 5 Zeichen) *"}</label>
            <textarea id="attendance-reason-2" rows={3} required minLength={5} value={reason} onChange={(e) => setReason(e.target.value)} className="ui-textarea w-full" />
          </div>
        </div>
        <div className="modal-footer">
          <button type="button" onClick={requestClose} disabled={busy} className="ui-btn ui-btn-secondary">
            {t("ui.cancel")}
          </button>
          <button type="submit" disabled={busy || !employeeId} className="ui-btn ui-btn-primary">
            <Plus size={15} />
            {busy ? t("ui.saving") : (vi ? "Lưu giờ công" : "Speichern")}
          </button>
        </div>
      </form>
      {confirmation}
    </Modal>
  );
}
