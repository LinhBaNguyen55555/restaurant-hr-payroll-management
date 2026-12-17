import { useEffect, useState, type FormEvent } from "react";
import { useDraftChanged, useDraftClose } from "../lib/draft-close";
import { findFormValidationError } from "../lib/form-validation";
import {
  Calendar,
  ChevronLeft,
  ChevronRight,
  Plus,
  Send,
  ShieldCheck,
  Clock,
  RefreshCw,
  Trash2,
  CheckCircle2,
  XCircle,
  LayoutTemplate,
  Repeat,
  History,
  Pencil,
  MapPin,
  CalendarOff,
  AlertTriangle,
} from "lucide-react";
import {
  api,
  approveClaimRequest,
  claimOpenShift,
  createRecurringShifts,
  createShiftTemplate,
  updateShiftTemplate,
  deleteShiftTemplate,
  deleteShiftWithReason,
  listBranchBusySchedules,
  listClaimRequests,
  listMyBusySchedules,
  listOpenShifts,
  listShiftRevisions,
  rejectClaimRequest,
  updateShift,
  type Branch,
  type EmployeeBusySchedule,
  type EmployeeDto,
  type Shift,
  type ShiftClaimRequest,
  type ShiftRevision,
  type ShiftTemplate,
  type ShiftSwapRequest,
  type LaborLawCheckSummary,
  type WorkLocation,
} from "../lib/api";
import { formatPosition } from "../lib/positions";
import {
  addCalendarDays,
  berlinDate,
  berlinInstant,
  berlinTime,
  formatDurationMinutes,
  getBerlinMonday,
} from "../lib/work-time";
import { useI18n } from "../lib/i18n-data";
import { useNotice } from "../lib/notice";
import { Modal } from "./experience";
import { ShiftAgenda } from "./role-home";
import {
  EmptyPanel,
  FilterToolbar,
  ModalAlert,
  PageHeroBar,
  SegmentedTabs,
  StatusBadge,
} from "./ui/ops-primitives";
import {
  AvailabilityAdvisorPanel,
  MyBusyPanel,
  TeamBusyPanel,
} from "./scheduling-busy";
import { busyAppliesOnDate, findBusyOverlapForWindow } from "../lib/busy-schedule-utils";

const SWAP_STATUS: Record<string, { vi: string; de: string; tone: "warn" | "success" | "danger" | "neutral" }> = {
  PENDING: { vi: "Chờ quản lý duyệt", de: "Ausstehend", tone: "warn" },
  APPROVED: { vi: "Đã phê duyệt", de: "Genehmigt", tone: "success" },
  REJECTED: { vi: "Đã từ chối", de: "Abgelehnt", tone: "danger" },
  CANCELLED: { vi: "Đã hủy", de: "Storniert", tone: "neutral" },
};

export function SchedulingView({
  branches,
  locations = [],
  canManage,
  canSignOffHardBusy = false,
  selfEmployeeId,
  selfPostings = [],
  selectedBranchId: externalBranchId,
  setSelectedBranchId: onBranchChange,
  initialDay,
}: {
  branches: Branch[];
  locations?: WorkLocation[];
  canManage: boolean;
  canSignOffHardBusy?: boolean;
  selfEmployeeId?: number | null;
  selfPostings?: { branchId: string; branchName: string; positionCode: string | null }[];
  selectedBranchId?: string;
  setSelectedBranchId?: (id: string) => void;
  initialDay?: string;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();

  const [localBranchId, setLocalBranchId] = useState<string>(branches[0]?.id ?? selfPostings[0]?.branchId ?? "");
  const selectedBranchId = externalBranchId && (branches.some((b) => b.id === externalBranchId) || selfPostings.some((p) => p.branchId === externalBranchId))
    ? externalBranchId
    : (branches[0]?.id ?? selfPostings[0]?.branchId ?? localBranchId);

  const canManageBranch = canManage && branches.some((b) => b.id === selectedBranchId);

  const [activeTab, setActiveTab] = useState<"schedule" | "teamBusy" | "myBusy">("schedule");
  const [currentMonday, setCurrentMonday] = useState<string>(() => getBerlinMonday(initialDay || berlinDate()));
  const [shifts, setShifts] = useState<Shift[]>([]);
  const [templates, setTemplates] = useState<ShiftTemplate[]>([]);
  const [employees, setEmployees] = useState<EmployeeDto[]>([]);
  const [teamBusySchedules, setTeamBusySchedules] = useState<EmployeeBusySchedule[]>([]);
  const [myBusySchedules, setMyBusySchedules] = useState<EmployeeBusySchedule[]>([]);
  const [loading, setLoading] = useState(false);
  const [refreshTick, setRefreshTick] = useState(0);

  const [showAddModal, setShowAddModal] = useState(false);
  const [showTemplatesModal, setShowTemplatesModal] = useState(false);
  const [showRecurringModal, setShowRecurringModal] = useState(false);
  const [showRevisionsModal, setShowRevisionsModal] = useState(false);
  const [shiftToEdit, setShiftToEdit] = useState<Shift | null>(null);
  const [showPublishModal, setShowPublishModal] = useState(false);
  const [lawCheckSummary, setLawCheckSummary] = useState<LaborLawCheckSummary | null>(null);
  const [checkingLaw, setCheckingLaw] = useState(false);
  const [publishReason, setPublishReason] = useState("");
  const [publishBusy, setPublishBusy] = useState(false);
  const [publishError, setPublishError] = useState("");

  const [showSwapModal, setShowSwapModal] = useState(false);
  const [shiftToDelete, setShiftToDelete] = useState<Shift | null>(null);
  const [deleteError, setDeleteError] = useState("");
  const [deleting, setDeleting] = useState(false);

  const setBranch = (id: string) => {
    setLocalBranchId(id);
    onBranchChange?.(id);
  };

  useEffect(() => {
    if (!selectedBranchId && !selfEmployeeId) return;
    let active = true;
    const startUtc = berlinInstant(currentMonday, "00:00");
    const endUtc = berlinInstant(addCalendarDays(currentMonday, 7), "00:00");

    Promise.all([
      api<Shift[]>(
        `/scheduling/shifts?${selectedBranchId ? `branchId=${encodeURIComponent(selectedBranchId)}&` : ""}start=${encodeURIComponent(startUtc)}&end=${encodeURIComponent(endUtc)}`,
      ),
      canManageBranch ? api<ShiftTemplate[]>(`/scheduling/templates?branchId=${encodeURIComponent(selectedBranchId)}`) : Promise.resolve([]),
      canManageBranch ? api<EmployeeDto[]>(`/workforce/employees?branchId=${encodeURIComponent(selectedBranchId)}&status=ACTIVE`) : Promise.resolve([]),
      canManageBranch
        ? listBranchBusySchedules({
            branchId: selectedBranchId,
            from: currentMonday,
            to: addCalendarDays(currentMonday, 6),
          }).catch(() => [])
        : Promise.resolve([]),
      selfEmployeeId != null ? listMyBusySchedules().catch(() => []) : Promise.resolve([]),
    ])
      .then(([sData, tData, eData, tbData, mbData]) => {
        if (!active) return;
        setShifts(sData);
        setTemplates(tData);
        setEmployees(eData);
        setTeamBusySchedules(Array.isArray(tbData) ? tbData : []);
        setMyBusySchedules(Array.isArray(mbData) ? mbData : []);
      })
      .catch((e) => {
        if (active) notify((e as Error).message);
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, [selectedBranchId, currentMonday, selfEmployeeId, canManageBranch, refreshTick, notify]);

  const reloadAll = () => {
    setLoading(true);
    setRefreshTick((n) => n + 1);
  };

  const handleOpenPublish = async () => {
    if (!selectedBranchId) return;
    setShowPublishModal(true);
    setCheckingLaw(true);
    setPublishError("");
    setLawCheckSummary(null);
    try {
      const summary = await api<LaborLawCheckSummary>("/scheduling/check", "POST", {
        branchId: selectedBranchId,
        start: berlinInstant(currentMonday, "00:00"),
        end: berlinInstant(addCalendarDays(currentMonday, 7), "00:00"),
      });
      setLawCheckSummary(summary);
    } catch (e) {
      setPublishError((e as Error).message);
    } finally {
      setCheckingLaw(false);
    }
  };

  const executePublish = async () => {
    setPublishBusy(true);
    setPublishError("");
    try {
      const res = await api<{ messageVi: string; messageDe: string }>("/scheduling/publish", "POST", {
        branchId: selectedBranchId,
        start: berlinInstant(currentMonday, "00:00"),
        end: berlinInstant(addCalendarDays(currentMonday, 7), "00:00"),
        changeReason: publishReason,
      });
      setShowPublishModal(false);
      setPublishReason("");
      notify(vi ? res.messageVi : res.messageDe);
      reloadAll();
    } catch (e) {
      setPublishError((e as Error).message);
    } finally {
      setPublishBusy(false);
    }
  };

  const executeDeleteShift = async () => {
    if (!shiftToDelete) return;
    setDeleting(true);
    setDeleteError("");
    try {
      await api(`/scheduling/shifts/${shiftToDelete.shiftId}`, "DELETE");
      setShiftToDelete(null);
      notify(vi ? "Đã xóa ca nháp." : "Entwurfsschicht gelöscht.");
      reloadAll();
    } catch (e) {
      setDeleteError((e as Error).message);
    } finally {
      setDeleting(false);
    }
  };

  const days = Array.from({ length: 7 }, (_, i) => addCalendarDays(currentMonday, i));
  const weekToday = berlinDate();
  const draftCount = shifts.filter((s) => s.status === "DRAFT").length;

  const pendingTeamBusyCount = teamBusySchedules.filter((b) => b.reviewStatus === "PENDING_REVIEW").length;
  const navTabs: Array<{ id: "schedule" | "teamBusy" | "myBusy"; label: string; badge?: number }> = [
    {
      id: "schedule",
      label: canManageBranch ? (vi ? "Lịch trực tuần" : "Wochendienstplan") : (vi ? "Lịch trực của tôi" : "Mein Dienstplan"),
    },
    ...(canManageBranch
      ? [
          {
            id: "teamBusy" as const,
            label: vi ? "Lịch bận nhân viên" : "Sperrzeiten Team",
            badge: pendingTeamBusyCount,
          },
        ]
      : []),
    ...(selfEmployeeId != null
      ? [
          {
            id: "myBusy" as const,
            label: vi ? "Lịch bận cá nhân" : "Meine Sperrzeiten",
            badge: myBusySchedules.length,
          },
        ]
      : []),
  ];
  const currentViewTab = navTabs.some((tabItem) => tabItem.id === activeTab) ? activeTab : "schedule";

  return (
    <div className="ui-page scheduling-page">
      <PageHeroBar
        actions={
          <>
            <button
              type="button"
              onClick={() => setShowSwapModal(true)}
              className="ui-btn ui-btn-secondary ui-btn-sm"
            >
              <RefreshCw size={14} />
              {t("sched.swaps", "Tausch & Anträge")}
            </button>
            {canManageBranch && (
              <>
                <button
                  type="button"
                  onClick={() => setShowTemplatesModal(true)}
                  className="ui-btn ui-btn-secondary ui-btn-sm"
                >
                  <LayoutTemplate size={14} />
                  {t("sched.templates", "Schichtvorlagen")} ({templates.length})
                </button>
                <button
                  type="button"
                  onClick={() => setShowRecurringModal(true)}
                  className="ui-btn ui-btn-secondary ui-btn-sm"
                >
                  <Repeat size={14} />
                  {vi ? "Tạo ca lặp" : "Serienschichten"}
                </button>
                <button
                  type="button"
                  onClick={() => setShowRevisionsModal(true)}
                  className="ui-btn ui-btn-secondary ui-btn-sm"
                >
                  <History size={14} />
                  {vi ? "Lịch sử phiên bản" : "Änderungsverlauf"}
                </button>
                <button
                  type="button"
                  onClick={() => setShowAddModal(true)}
                  className="ui-btn ui-btn-secondary ui-btn-sm"
                >
                  <Plus size={14} />
                  {t("sched.add_shift", "Schicht anlegen")}
                </button>
                <button
                  type="button"
                  onClick={() => void handleOpenPublish()}
                  className="ui-btn ui-btn-primary ui-btn-sm"
                >
                  <Send size={14} />
                  {t("sched.publish", "Veröffentlichen")}
                  {draftCount > 0 ? ` (${draftCount})` : ""}
                </button>
              </>
            )}
          </>
        }
      />

      <FilterToolbar
        left={
          <>
            {branches.length > 0 && (
              <select
                value={selectedBranchId}
                onChange={(e) => {
                  setLoading(true);
                  setBranch(e.target.value);
                }}
                aria-label={vi ? "Chi nhánh" : "Niederlassung"}
                className="ui-select"
              >
                {branches.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name}
                  </option>
                ))}
              </select>
            )}
            <div className="inline-flex items-center rounded-lg border" style={{ borderColor: "var(--line)", background: "var(--surface)" }}>
              <button
                type="button"
                aria-label={t("sched.prev_week")}
                onClick={() => {
                  setLoading(true);
                  setCurrentMonday(addCalendarDays(currentMonday, -7));
                }}
                className="p-2 hover:opacity-75"
              >
                <ChevronLeft size={16} />
              </button>
              <span className="px-3 text-xs font-semibold font-mono">
                {days[0]} → {days[6]}
              </span>
              <button
                type="button"
                aria-label={t("sched.next_week")}
                onClick={() => {
                  setLoading(true);
                  setCurrentMonday(addCalendarDays(currentMonday, 7));
                }}
                className="p-2 hover:opacity-75"
              >
                <ChevronRight size={16} />
              </button>
            </div>
            <button
              type="button"
              onClick={() => {
                setLoading(true);
                setCurrentMonday(getBerlinMonday());
              }}
              className="ui-btn ui-btn-secondary ui-btn-sm"
            >
              <Calendar size={14} />
              {t("sched.today", "Heute")}
            </button>
          </>
        }
        right={
          <div className="flex items-center gap-2 text-xs">
            <StatusBadge tone="success">{vi ? "Đã công bố" : "Veröffentlicht"}</StatusBadge>
            <StatusBadge tone="warn">{vi ? "Bản nháp" : "Entwurf"}</StatusBadge>
            <StatusBadge tone="info">{vi ? "Ca trống" : "Offene Schicht"}</StatusBadge>
          </div>
        }
      />

      {navTabs.length > 1 && (
        <SegmentedTabs
          tabs={navTabs}
          value={currentViewTab}
          onChange={setActiveTab}
          ariaLabel={vi ? "Phân mục lịch ca và lịch bận" : "Dienstplan- und Sperrzeitenansicht"}
        />
      )}

      {currentViewTab === "myBusy" && selfEmployeeId != null ? (
        <MyBusyPanel
          items={myBusySchedules}
          loading={loading}
          selfEmployeeId={selfEmployeeId}
          onChanged={reloadAll}
        />
      ) : currentViewTab === "teamBusy" && canManageBranch ? (
        <TeamBusyPanel
          items={teamBusySchedules}
          loading={loading}
          selfEmployeeId={selfEmployeeId}
          canSignOffHardBusy={canSignOffHardBusy}
          onChanged={reloadAll}
          onJumpToAddShift={() => {
            setActiveTab("schedule");
            setShowAddModal(true);
          }}
        />
      ) : !canManageBranch ? (
        <div className="ui-card space-y-4">
          <div className="flex items-center justify-between">
            <h3 className="font-bold text-sm">{vi ? "Lịch trực trong tuần của tôi" : "Mein Wochendienstplan"}</h3>
            {loading && <span className="text-xs" style={{ color: "var(--muted)" }}>{vi ? "Đang tải…" : "Laden…"}</span>}
          </div>
          {shifts.length === 0 ? (
            <EmptyPanel
              icon={Calendar}
              title={vi ? "Tuần này chưa có ca được công bố" : "Keine veröffentlichten Schichten"}
            />
          ) : (
            <ShiftAgenda
              shifts={shifts}
              data={{ branches, selfPostings }}
            />
          )}
        </div>
      ) : (
        <div className="ui-table-card">
          <div className="ui-table-scroll">
            <div className="sched-grid">
              {days.map((dayIso) => {
                const dateObj = new Date(dayIso + "T12:00:00Z");
                const isSunday = dateObj.getUTCDay() === 0;
                const isToday = dayIso === weekToday;
                const dayName = new Intl.DateTimeFormat(vi ? "vi-VN" : "de-DE", {
                  weekday: "short",
                  timeZone: "UTC",
                }).format(dateObj);
                const dayShifts = shifts.filter((s) => berlinDate(s.plannedStartUtc) === dayIso);
                const dayBusy = teamBusySchedules.filter((b) => busyAppliesOnDate(b, dayIso));

                return (
                  <div
                    key={dayIso}
                    className={`sched-day-col ${isToday ? "is-today" : isSunday ? "is-sunday" : ""}`}
                  >
                    <div className={`sched-day-head ${isToday ? "is-today" : isSunday ? "is-sunday" : ""}`}>
                      <div className="text-xs font-bold uppercase tracking-wider" style={{ color: isSunday ? "var(--ops-warn)" : "var(--muted)" }}>
                        {dayName}
                      </div>
                      <div className="text-sm font-bold font-mono mt-0.5">{dayIso.slice(5)}</div>
                      {dayBusy.length > 0 && (
                        <button
                          type="button"
                          onClick={() => setActiveTab("teamBusy")}
                          className="mt-1 inline-flex items-center gap-1 text-[10px] font-semibold px-1.5 py-0.5 rounded"
                          style={{ background: "rgba(217, 119, 6, 0.12)", color: "var(--ops-warn)" }}
                          title={dayBusy.map((b) => `${b.employeeName}: ${b.reason}`).join(" | ")}
                        >
                          <CalendarOff size={10} />
                          {vi ? `${dayBusy.length} bận` : `${dayBusy.length} gesp.`}
                        </button>
                      )}
                    </div>
                    <div className="sched-day-slots">
                      {dayShifts.map((s) => {
                        const overnight = berlinDate(s.plannedStartUtc) !== berlinDate(s.plannedEndUtc);
                        const isOpen = s.status === "OPEN";
                        const busyHits = findBusyOverlapForWindow(
                          teamBusySchedules,
                          s.employeeId,
                          s.plannedStartUtc,
                          s.plannedEndUtc,
                        );
                        const hasHardBusyHit = busyHits.some((h) => h.priorityLevel === "HARD");
                        return (
                          <div key={s.shiftId} className="sched-slot">
                            <div className={`sched-shift-card ${s.status === "DRAFT" || isOpen ? "is-draft" : "is-published"}`}>
                              <div className="sched-shift-card-head">
                                <div className="flex w-full items-center justify-center gap-1">
                                  <b className="ui-cell-prose text-xs leading-tight flex-1">
                                    {s.employeeName || (vi ? "CA TRỐNG" : "OFFENE SCHICHT")}
                                  </b>
                                  <button
                                    type="button"
                                    aria-label={vi ? `Chỉnh sửa ca #${s.shiftId}` : `Schicht #${s.shiftId} bearbeiten`}
                                    onClick={() => setShiftToEdit(s)}
                                    className="p-0.5 rounded hover:bg-black/10 shrink-0"
                                    style={{ color: "var(--muted)" }}
                                  >
                                    <Pencil size={12} />
                                  </button>
                                  {(s.status === "DRAFT" || isOpen) && (
                                    <button
                                      type="button"
                                      aria-label={vi ? `Xóa ca #${s.shiftId}` : `Schicht #${s.shiftId} löschen`}
                                      onClick={() => {
                                        setDeleteError("");
                                        setShiftToDelete(s);
                                      }}
                                      className="p-0.5 rounded hover:bg-red-500/15 shrink-0"
                                      style={{ color: "var(--ops-danger)" }}
                                    >
                                      <Trash2 size={13} />
                                    </button>
                                  )}
                                </div>
                                <div className="font-mono font-bold text-xs tabular-nums">
                                  {berlinTime(s.plannedStartUtc)} – {berlinTime(s.plannedEndUtc)}
                                  {overnight && <sup className="ml-0.5 font-extrabold" style={{ color: "var(--ops-warn)" }}>+1</sup>}
                                </div>
                              </div>
                              <div className="sched-shift-card-body">
                                <span className="ui-cell-prose text-[11px]" style={{ color: "var(--muted)" }}>
                                  {s.templateName || formatPosition(s.positionName, lang)} · {s.plannedBreakMinutes}m
                                </span>
                                {s.workLocationName && (
                                  <div className="text-[10px] inline-flex items-center justify-center gap-0.5 mt-0.5" style={{ color: "var(--muted)" }}>
                                    <MapPin size={10} /> {s.workLocationName}
                                  </div>
                                )}
                                {busyHits.length > 0 && (
                                  <div className="mt-1">
                                    <StatusBadge tone={hasHardBusyHit ? "danger" : "warn"}>
                                      <AlertTriangle size={10} />
                                      {hasHardBusyHit
                                        ? (vi ? "Trùng lịch bận" : "Sperrzeit")
                                        : (vi ? "Ưu tiên tránh" : "Präferenz")}
                                    </StatusBadge>
                                  </div>
                                )}
                              </div>
                              <div className="sched-shift-card-foot text-[10px]">
                                <span
                                  style={{
                                    color: isOpen
                                      ? "var(--ops-info)"
                                      : s.status === "DRAFT"
                                        ? "var(--ops-warn)"
                                        : "var(--ops-accent)",
                                  }}
                                  className="font-bold"
                                >
                                  {isOpen
                                    ? (vi ? "Ca trống" : "Offen")
                                    : s.status === "DRAFT"
                                      ? (vi ? "Nháp" : "Entwurf")
                                      : (vi ? "Công bố" : "Veröffentlicht")}
                                </span>
                                <span style={{ color: "var(--muted)" }}>·</span>
                                <span style={{ color: "var(--muted)" }}>{formatDurationMinutes(s.durationMinutes - (s.plannedBreakMinutes || 0))}</span>
                              </div>
                            </div>
                          </div>
                        );
                      })}
                      {dayShifts.length === 0 && (
                        <div className="flex-1 min-h-[120px] flex items-center justify-center text-xs" style={{ color: "var(--muted)" }}>
                          —
                        </div>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          </div>
        </div>
      )}

      {showAddModal && (
        <AddShiftModal
          branchId={selectedBranchId}
          weekStart={currentMonday}
          templates={templates}
          employees={employees}
          locations={locations.filter((l) => l.branchId === selectedBranchId && l.active)}
          onClose={() => setShowAddModal(false)}
          onSuccess={() => {
            setShowAddModal(false);
            notify(vi ? "Đã tạo ca làm việc nháp." : "Entwurfsschicht angelegt.");
            reloadAll();
          }}
        />
      )}

      {showRecurringModal && (
        <RecurringShiftsModal
          branchId={selectedBranchId}
          weekStart={currentMonday}
          templates={templates}
          employees={employees}
          locations={locations.filter((l) => l.branchId === selectedBranchId && l.active)}
          onClose={() => setShowRecurringModal(false)}
          onSuccess={(count) => {
            setShowRecurringModal(false);
            notify(vi ? `Đã tạo ${count} ca lặp theo mẫu.` : `${count} Serienschichten erstellt.`);
            reloadAll();
          }}
        />
      )}

      {showRevisionsModal && (
        <ShiftRevisionsModal
          branchId={selectedBranchId}
          onClose={() => setShowRevisionsModal(false)}
        />
      )}

      {shiftToEdit && (
        <EditShiftModal
          shift={shiftToEdit}
          employees={employees}
          locations={locations.filter((l) => l.branchId === selectedBranchId && l.active)}
          onClose={() => setShiftToEdit(null)}
          onSuccess={(msg) => {
            setShiftToEdit(null);
            notify(msg);
            reloadAll();
          }}
        />
      )}

      {showTemplatesModal && (
        <ShiftTemplatesModal
          branchId={selectedBranchId}
          templates={templates}
          onClose={() => setShowTemplatesModal(false)}
          onCreated={() => {
            reloadAll();
          }}
        />
      )}

      {showPublishModal && (
        <PublishAuditModal
          checking={checkingLaw}
          summary={lawCheckSummary}
          changeReason={publishReason}
          setChangeReason={setPublishReason}
          error={publishError}
          busy={publishBusy}
          onClose={() => setShowPublishModal(false)}
          onConfirm={() => void executePublish()}
        />
      )}

      {showSwapModal && (
        <ShiftSwapCenterModal
          branchId={selectedBranchId}
          shifts={shifts.filter((shift) => shift.employeeId === selfEmployeeId && shift.status === "PUBLISHED")}
          selfEmployeeId={selfEmployeeId}
          myBusySchedules={myBusySchedules}
          canReview={canManageBranch}
          onClose={() => setShowSwapModal(false)}
          onSuccess={() => {
            reloadAll();
          }}
        />
      )}

      {shiftToDelete && (
        <Modal
          open
          title={vi ? "Xác nhận xóa ca nháp" : "Entwurfsschicht löschen"}
          description={vi ? "Ca trực sẽ bị gỡ bỏ khỏi lịch tuần." : "Diese Aktion entfernt die Schicht aus dem Dienstplan."}
          onClose={() => setShiftToDelete(null)}
          busy={deleting}
        >
          <div className="modal-body space-y-4">
            <ModalAlert tone="danger" message={deleteError} />
            <div className="ui-card space-y-1">
              <div className="font-bold">{shiftToDelete.employeeName}</div>
              <div className="text-xs font-mono" style={{ color: "var(--muted)" }}>
                {berlinDate(shiftToDelete.plannedStartUtc)} · {berlinTime(shiftToDelete.plannedStartUtc)} – {berlinTime(shiftToDelete.plannedEndUtc)} ({shiftToDelete.plannedBreakMinutes}m)
              </div>
            </div>
          </div>
          <div className="modal-footer">
            <button type="button" onClick={() => setShiftToDelete(null)} disabled={deleting} className="ui-btn ui-btn-secondary">
              {t("ui.cancel")}
            </button>
            <button type="button" onClick={() => void executeDeleteShift()} disabled={deleting} className="ui-btn ui-btn-danger">
              <Trash2 size={14} />
              {deleting ? t("ui.saving") : (vi ? "Xóa ca" : "Löschen")}
            </button>
          </div>
        </Modal>
      )}
    </div>
  );
}

function computeShiftClockMinutes(startHHmm: string, endHHmm: string, endsNextDay?: boolean): number {
  if (!startHHmm || !endHHmm) return 0;
  const [sh, sm] = startHHmm.split(":").map(Number);
  const [eh, em] = endHHmm.split(":").map(Number);
  if ([sh, sm, eh, em].some((n) => Number.isNaN(n))) return 0;
  const startM = sh * 60 + sm;
  let endM = eh * 60 + em;
  if (endsNextDay || endM <= startM) endM += 1440;
  return Math.max(0, endM - startM);
}

function isEmployeeMinorOnDate(dateOfBirth: string | null | undefined, workDate: string): boolean {
  if (!dateOfBirth || !workDate) return false;
  const [by, bm, bd] = dateOfBirth.slice(0, 10).split("-").map(Number);
  const [wy, wm, wd] = workDate.slice(0, 10).split("-").map(Number);
  if ([by, bm, bd, wy, wm, wd].some((n) => Number.isNaN(n))) return false;
  let age = wy - by;
  if (wm < bm || (wm === bm && wd < bd)) age -= 1;
  return age < 18;
}

function findPastBerlinDateViolation(dateStr: string, vi: boolean): string | null {
  if (!dateStr) return null;
  const todayBerlin = berlinDate();
  if (dateStr < todayBerlin) {
    return vi
      ? `Không thể xếp lịch cho ngày đã qua theo giờ Đức (${dateStr}; hôm nay tại Đức là ${todayBerlin}).`
      : `Schichtplanung für vergangene Tage nicht möglich (${dateStr}; heute in Deutschland: ${todayBerlin}).`;
  }
  return null;
}

function findRecurringPastDateViolation(
  startDate: string,
  endDate: string,
  daysOfWeek: number[],
  vi: boolean,
): string | null {
  if (!startDate || !endDate || daysOfWeek.length === 0) return null;
  const todayBerlin = berlinDate();
  if (endDate < todayBerlin) return findPastBerlinDateViolation(endDate, vi);
  let cur = startDate;
  for (let i = 0; i < 95 && cur <= endDate; i += 1) {
    const jsDay = new Date(`${cur}T12:00:00Z`).getUTCDay();
    const isoDay = jsDay === 0 ? 7 : jsDay;
    if (daysOfWeek.includes(isoDay) && cur < todayBerlin) {
      return findPastBerlinDateViolation(cur, vi);
    }
    cur = addCalendarDays(cur, 1);
  }
  return null;
}

function findShiftBreakViolation(
  durationMinutes: number,
  breakMinutes: number,
  isYouth: boolean,
  vi: boolean,
): string | null {
  if (durationMinutes <= 0) return null;
  if (!Number.isFinite(breakMinutes) || breakMinutes < 0 || breakMinutes >= durationMinutes) {
    return vi ? "Thời lượng nghỉ giải lao không hợp lệ so với tổng giờ ca." : "Ungültige Pausenzeit für diese Schichtdauer.";
  }
  const net = Math.max(0, durationMinutes - breakMinutes);
  if (isYouth) {
    if (net > 360 && breakMinutes < 60) {
      return vi
        ? `Lao động vị thành niên làm việc trên 6 giờ bắt buộc nghỉ tối thiểu 60 phút (hiện tại: ${breakMinutes} phút).`
        : `Jugendliche benötigen bei über 6 Std. Arbeitszeit mind. 60 Min. Pause (aktuell: ${breakMinutes} Min.).`;
    }
    if (net > 270 && breakMinutes < 30) {
      return vi
        ? `Lao động vị thành niên làm việc trên 4,5 giờ bắt buộc nghỉ tối thiểu 30 phút (hiện tại: ${breakMinutes} phút).`
        : `Jugendliche benötigen bei über 4,5 Std. Arbeitszeit mind. 30 Min. Pause (aktuell: ${breakMinutes} Min.).`;
    }
    return null;
  }
  if (net > 540 && breakMinutes < 45) {
    return vi
      ? `Ca làm việc trên 9 giờ bắt buộc nghỉ tối thiểu 45 phút (hiện tại: ${breakMinutes} phút).`
      : `Bei über 9 Std. Arbeitszeit sind mind. 45 Min. Pause vorgeschrieben (aktuell: ${breakMinutes} Min.).`;
  }
  if (net > 360 && breakMinutes < 30) {
    return vi
      ? `Ca làm việc trên 6 đến 9 giờ bắt buộc nghỉ tối thiểu 30 phút (hiện tại: ${breakMinutes} phút).`
      : `Bei über 6 bis 9 Std. Arbeitszeit sind mind. 30 Min. Pause vorgeschrieben (aktuell: ${breakMinutes} Min.).`;
  }
  return null;
}

function ShiftTemplatesModal({
  branchId,
  templates,
  onClose,
  onCreated,
}: {
  branchId: string;
  templates: ShiftTemplate[];
  onClose: () => void;
  onCreated: () => void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();
  const [templateCode, setTemplateCode] = useState("");
  const [templateName, setTemplateName] = useState("");
  const [startTime, setStartTime] = useState("10:00");
  const [endTime, setEndTime] = useState("18:00");
  const [endsNextDay, setEndsNextDay] = useState(false);
  const [breakMins, setBreakMins] = useState(30);
  const [requiredHeadcount, setRequiredHeadcount] = useState(1);
  const [editingTemplateId, setEditingTemplateId] = useState<number | null>(null);
  const [confirmDeleteTemplateId, setConfirmDeleteTemplateId] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const resetTemplateForm = () => {
    setEditingTemplateId(null);
    setTemplateCode("");
    setTemplateName("");
    setStartTime("10:00");
    setEndTime("18:00");
    setEndsNextDay(false);
    setBreakMins(30);
    setRequiredHeadcount(1);
  };

  const startEditTemplate = (tmpl: ShiftTemplate) => {
    setEditingTemplateId(tmpl.templateId);
    setTemplateCode(tmpl.templateCode);
    setTemplateName(tmpl.templateName);
    setStartTime(tmpl.localStartTime.slice(0, 5));
    setEndTime(tmpl.localEndTime.slice(0, 5));
    setEndsNextDay(Boolean(tmpl.endsNextDay));
    setBreakMins(tmpl.defaultBreakMinutes ?? 0);
    setRequiredHeadcount(tmpl.requiredHeadcount ?? 1);
    setConfirmDeleteTemplateId(null);
    setError("");
  };

  const handleDeleteTemplate = async (templateId: number) => {
    setBusy(true);
    setError("");
    try {
      await deleteShiftTemplate(templateId);
      setConfirmDeleteTemplateId(null);
      if (editingTemplateId === templateId) {
        resetTemplateForm();
      }
      notify(vi ? "Đã xóa mẫu ca." : "Schichtvorlage gelöscht.");
      onCreated();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const templateBreakViolation = findShiftBreakViolation(
    computeShiftClockMinutes(startTime, endTime, endsNextDay),
    Number(breakMins),
    false,
    vi,
  );

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError("");
    const formErr = findFormValidationError(e.currentTarget, vi);
    if (formErr) {
      setError(formErr);
      return;
    }
    if (templateBreakViolation) {
      setError(templateBreakViolation);
      return;
    }
    setBusy(true);
    const body = {
      templateCode: templateCode.trim().toUpperCase(),
      templateName: templateName.trim(),
      localStartTime: startTime.length === 5 ? `${startTime}:00` : startTime,
      localEndTime: endTime.length === 5 ? `${endTime}:00` : endTime,
      endsNextDay,
      defaultBreakMinutes: Number(breakMins),
      requiredHeadcount: Number(requiredHeadcount) || 1,
    };
    try {
      if (editingTemplateId != null) {
        await updateShiftTemplate(editingTemplateId, body);
        notify(vi ? "Đã cập nhật mẫu ca." : "Schichtvorlage aktualisiert.");
      } else {
        await createShiftTemplate({ branchId, ...body });
        notify(vi ? "Đã tạo mẫu ca mới." : "Schichtvorlage angelegt.");
      }
      resetTemplateForm();
      onCreated();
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
      title={t("sched.templates", "Schichtvorlagen")}
      description={vi ? "Quản lý mẫu ca chuẩn để xếp lịch nhanh cho chi nhánh." : "Standard-Schichtvorlagen für schnelle Wochenplanung verwalten."}
      onClose={onClose}
    >
      <div className="modal-body space-y-5">
        <ModalAlert tone="danger" message={error} onDismiss={() => setError("")} />
        <form onSubmit={submit} noValidate className="ui-card space-y-3" style={{ background: "var(--surface-soft)" }}>
          <h4 className="text-sm font-bold">
            {editingTemplateId != null
              ? (vi ? "Chỉnh sửa mẫu ca" : "Schichtvorlage bearbeiten")
              : (vi ? "Tạo mẫu ca mới" : "Neue Vorlage anlegen")}
          </h4>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label htmlFor="tmpl-code" className="ui-field-label">{vi ? "Mã mẫu ca *" : "Kürzel *"}</label>
              <input id="tmpl-code" required value={templateCode} onChange={(e) => setTemplateCode(e.target.value)} placeholder="FRUEH-01" className="ui-input w-full" />
            </div>
            <div>
              <label htmlFor="tmpl-name" className="ui-field-label">{vi ? "Tên mẫu ca *" : "Bezeichnung *"}</label>
              <input id="tmpl-name" required value={templateName} onChange={(e) => setTemplateName(e.target.value)} placeholder={vi ? "Ca sáng / Ca tối" : "Frühdienst"} className="ui-input w-full" />
            </div>
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            <div>
              <label htmlFor="tmpl-start" className="ui-field-label">{vi ? "Giờ bắt đầu *" : "Beginn *"}</label>
              <input id="tmpl-start" type="time" required value={startTime} onChange={(e) => setStartTime(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label htmlFor="tmpl-end" className="ui-field-label">{vi ? "Giờ kết thúc *" : "Ende *"}</label>
              <input id="tmpl-end" type="time" required value={endTime} onChange={(e) => {
                setEndTime(e.target.value);
                if (e.target.value < startTime) setEndsNextDay(true);
              }} className="ui-input w-full" />
            </div>
            <div>
              <label htmlFor="tmpl-break" className="ui-field-label">{vi ? "Nghỉ mặc định (phút)" : "Pause (Min.)"}</label>
              <input id="tmpl-break" type="number" min="0" step="5" value={breakMins} onChange={(e) => setBreakMins(Number(e.target.value))} className="ui-input w-full" />
            </div>
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 items-center">
            <div>
              <label htmlFor="tmpl-headcount" className="ui-field-label">{vi ? "Định biên tối thiểu (người/ca)" : "Mindestbesetzung (Pers.)"}</label>
              <input id="tmpl-headcount" type="number" min="1" max="50" value={requiredHeadcount} onChange={(e) => setRequiredHeadcount(Number(e.target.value))} className="ui-input w-full" />
            </div>
            <label className="flex items-center gap-2 text-xs font-medium cursor-pointer sm:pt-5">
              <input type="checkbox" checked={endsNextDay} onChange={(e) => setEndsNextDay(e.target.checked)} className="w-4 h-4 accent-emerald-700" />
              <span>{vi ? "Ca qua đêm (kết thúc vào ngày hôm sau)" : "Über Nacht (endet am Folgetag)"}</span>
            </label>
          </div>
          <div className="flex justify-end gap-2">
            {editingTemplateId != null && (
              <button type="button" disabled={busy} onClick={resetTemplateForm} className="ui-btn ui-btn-secondary ui-btn-sm">
                {t("ui.cancel", "Abbrechen")}
              </button>
            )}
            <button type="submit" disabled={busy || Boolean(templateBreakViolation)} className="ui-btn ui-btn-primary ui-btn-sm">
              {editingTemplateId != null ? <Pencil size={13} /> : <Plus size={14} />}
              {editingTemplateId != null ? t("ui.save", "Speichern") : (vi ? "Lưu mẫu ca" : "Vorlage speichern")}
            </button>
          </div>
          {templateBreakViolation && (
            <div role="alert" className="ui-alert ui-alert-danger text-xs">
              {templateBreakViolation}
            </div>
          )}
        </form>

        <div className="space-y-2">
          {templates.length === 0 ? (
            <EmptyPanel icon={Clock} title={vi ? "Chưa có mẫu ca nào" : "Noch keine Schichtvorlagen"} />
          ) : (
            templates.map((tmpl) => (
              <div key={tmpl.templateId} className="ui-card space-y-2.5">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div>
                    <div className="font-bold text-sm">
                      {tmpl.templateName} <span className="font-mono text-xs ml-1" style={{ color: "var(--muted)" }}>({tmpl.templateCode})</span>
                    </div>
                    <div className="text-xs mt-0.5 font-mono" style={{ color: "var(--muted)" }}>
                      {tmpl.localStartTime.slice(0, 5)} – {tmpl.localEndTime.slice(0, 5)}
                      {tmpl.endsNextDay ? " (+1)" : ""} · {tmpl.defaultBreakMinutes}m {vi ? "nghỉ" : "Pause"} · Min. {tmpl.requiredHeadcount ?? 1} {vi ? "người" : "Pers."}
                    </div>
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    <button
                      type="button"
                      disabled={busy}
                      aria-label={vi ? `Chỉnh sửa mẫu ca ${tmpl.templateCode}` : `Vorlage ${tmpl.templateCode} bearbeiten`}
                      onClick={() => startEditTemplate(tmpl)}
                      className="ui-btn ui-btn-secondary ui-btn-sm"
                    >
                      <Pencil size={13} />
                      {t("ui.edit", "Bearbeiten")}
                    </button>
                    <button
                      type="button"
                      disabled={busy}
                      aria-label={vi ? `Xóa mẫu ca ${tmpl.templateCode}` : `Vorlage ${tmpl.templateCode} löschen`}
                      onClick={() => {
                        setError("");
                        setConfirmDeleteTemplateId((cur) => (cur === tmpl.templateId ? null : tmpl.templateId));
                      }}
                      className="ui-btn ui-btn-secondary ui-btn-sm"
                      style={{ color: "#b4473a", borderColor: "rgba(180, 71, 58, 0.28)" }}
                    >
                      <Trash2 size={14} />
                      {vi ? "Xóa" : "Löschen"}
                    </button>
                  </div>
                </div>
                {confirmDeleteTemplateId === tmpl.templateId && (
                  <div
                    className="flex flex-wrap items-center justify-between gap-2 rounded-lg px-3 py-2 text-xs"
                    style={{ background: "rgba(180, 71, 58, 0.08)", border: "1px solid rgba(180, 71, 58, 0.25)" }}
                  >
                    <span style={{ color: "#9c362a", fontWeight: 500 }}>
                      {vi
                        ? `Xác nhận xóa mẫu ca ${tmpl.templateName} (${tmpl.templateCode})? Các ca đã xếp theo mẫu vẫn được giữ nguyên.`
                        : `Schichtvorlage ${tmpl.templateName} (${tmpl.templateCode}) löschen?`}
                    </span>
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => setConfirmDeleteTemplateId(null)}
                        className="ui-btn ui-btn-secondary ui-btn-sm"
                      >
                        {t("ui.cancel", "Abbrechen")}
                      </button>
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void handleDeleteTemplate(tmpl.templateId)}
                        className="ui-btn ui-btn-sm"
                        style={{ background: "#b4473a", color: "#fff", border: "1px solid #9c362a" }}
                      >
                        <Trash2 size={14} />
                        {vi ? "Xác nhận xóa" : "Endgültig löschen"}
                      </button>
                    </div>
                  </div>
                )}
              </div>
            ))
          )}
        </div>
      </div>
      <div className="modal-footer">
        <button type="button" onClick={onClose} className="ui-btn ui-btn-secondary">
          {t("ui.close")}
        </button>
      </div>
    </Modal>
  );
}

function AddShiftModal({
  branchId,
  weekStart,
  templates,
  employees,
  locations,
  onClose,
  onSuccess,
}: {
  branchId: string;
  weekStart: string;
  templates: ShiftTemplate[];
  employees: EmployeeDto[];
  locations: WorkLocation[];
  onClose: () => void;
  onSuccess: () => void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const [employeeId, setEmployeeId] = useState<number>(employees[0]?.employeeId ?? 0);
  const [workLocationId, setWorkLocationId] = useState<string>(locations[0]?.id ?? "");
  const [templateId, setTemplateId] = useState<number | null>(templates[0]?.templateId || null);
  const [shiftDate, setShiftDate] = useState(() => {
    const today = berlinDate();
    return today >= weekStart && today < addCalendarDays(weekStart, 7) ? today : weekStart;
  });
  const [startTime, setStartTime] = useState(templates[0]?.localStartTime.slice(0, 5) ?? "10:00");
  const [endTime, setEndTime] = useState(templates[0]?.localEndTime.slice(0, 5) ?? "18:00");
  const [breakMinutes, setBreakMinutes] = useState(templates[0]?.defaultBreakMinutes ?? 30);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const changed = useDraftChanged([employeeId, workLocationId, templateId, shiftDate, startTime, endTime, breakMinutes]);
  const { requestClose, confirmation } = useDraftClose(onClose, busy, () => changed);

  const handleTemplateSelect = (tId: number) => {
    setTemplateId(tId);
    const tmpl = templates.find((x) => x.templateId === tId);
    if (tmpl) {
      setStartTime(tmpl.localStartTime.slice(0, 5));
      setEndTime(tmpl.localEndTime.slice(0, 5));
      setBreakMinutes(tmpl.defaultBreakMinutes);
    }
  };

  const selectedEmp = employees.find((emp) => emp.employeeId === employeeId);
  const pastDateViolation = findPastBerlinDateViolation(shiftDate, vi);
  const breakViolation = findShiftBreakViolation(
    computeShiftClockMinutes(startTime, endTime, endTime < startTime),
    Number(breakMinutes),
    isEmployeeMinorOnDate(selectedEmp?.dateOfBirth, shiftDate),
    vi,
  );
  const candidateStartIso =
    shiftDate && startTime && !pastDateViolation ? berlinInstant(shiftDate, startTime) : null;
  const candidateEndIso =
    candidateStartIso && endTime
      ? berlinInstant(endTime < startTime ? addCalendarDays(shiftDate, 1) : shiftDate, endTime)
      : null;

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError("");
    const validationErr = findFormValidationError(e.currentTarget, vi);
    if (validationErr) {
      setError(validationErr);
      return;
    }
    if (pastDateViolation) {
      setError(pastDateViolation);
      return;
    }
    if (breakViolation) {
      setError(breakViolation);
      return;
    }
    setBusy(true);
    try {
      const startIso = berlinInstant(shiftDate, startTime);
      const endIso = berlinInstant(endTime < startTime ? addCalendarDays(shiftDate, 1) : shiftDate, endTime);
      await api("/scheduling/shifts", "POST", {
        branchId,
        employeeId: employeeId > 0 ? employeeId : null,
        workLocationId: workLocationId || null,
        templateId: templateId || null,
        start: startIso,
        end: endIso,
        breakMinutes,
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
      title={vi ? "Thêm ca làm việc mới" : "Neue Schicht anlegen"}
      description={vi ? "Phân công nhân sự theo mẫu ca hoặc giờ tùy chỉnh." : "Einsatz nach Schichtvorlage oder individuellen Zeiten planen."}
      onClose={requestClose}
    >
      <form onSubmit={submit} noValidate>
        <div className="modal-body space-y-4">
          <ModalAlert tone="danger" message={error} onDismiss={() => setError("")} />

          {templates.length > 0 && (
            <div className="space-y-2">
              <span className="ui-field-label">{vi ? "Chọn nhanh từ mẫu ca" : "Schichtvorlage"}</span>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                {templates.map((tmpl) => (
                  <button
                    type="button"
                    key={tmpl.templateId}
                    onClick={() => handleTemplateSelect(tmpl.templateId)}
                    className={`ui-card text-left transition ${templateId === tmpl.templateId ? "ui-stat-active" : ""}`}
                    style={{ padding: "0.7rem 0.9rem" }}
                  >
                    <div className="font-bold text-sm">{tmpl.templateName}</div>
                    <div className="text-xs font-mono mt-0.5" style={{ color: "var(--muted)" }}>
                      {tmpl.localStartTime.slice(0, 5)} – {tmpl.localEndTime.slice(0, 5)} · {tmpl.defaultBreakMinutes}m
                    </div>
                  </button>
                ))}
              </div>
            </div>
          )}

          <div>
            <label htmlFor="shift-employeeId" className="ui-field-label">{vi ? "Nhân viên / Ca trống" : "Mitarbeitende Person / Offene Schicht"}</label>
            <select id="shift-employeeId" value={employeeId} onChange={(e) => setEmployeeId(Number(e.target.value))} className="ui-select w-full">
              <option value={0}>{vi ? "— Ca trống (chờ nhân viên đăng ký) —" : "— Offene Schicht (OPEN Shift) —"}</option>
              {employees.map((emp) => (
                <option key={emp.employeeId} value={emp.employeeId}>
                  {emp.displayName} ({emp.employeeCode}) · {formatPosition(emp.positionNameDe, lang)}
                </option>
              ))}
            </select>
          </div>

          <AvailabilityAdvisorPanel
            branchId={branchId}
            startIso={candidateStartIso}
            endIso={candidateEndIso}
            selectedEmployeeId={employeeId > 0 ? employeeId : null}
            onPickEmployee={(empId) => setEmployeeId(empId)}
          />

          {locations.length > 0 && (
            <div>
              <label htmlFor="shift-workLocationId" className="ui-field-label">{vi ? "Địa điểm làm việc (tính ngày lễ theo bang)" : "Arbeitsort (Bundesland-Kalender)"}</label>
              <select id="shift-workLocationId" value={workLocationId} onChange={(e) => setWorkLocationId(e.target.value)} className="ui-select w-full">
                {locations.map((loc) => (
                  <option key={loc.id} value={loc.id}>
                    {loc.name} ({loc.stateCode})
                  </option>
                ))}
              </select>
            </div>
          )}

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            <div>
              <label htmlFor="shift-shiftDate" className="ui-field-label">{vi ? "Ngày *" : "Datum *"}</label>
              <input id="shift-shiftDate" type="date" required min={berlinDate()} value={shiftDate} onChange={(e) => setShiftDate(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label htmlFor="shift-startTime" className="ui-field-label">{vi ? "Bắt đầu *" : "Beginn *"}</label>
              <input id="shift-startTime" type="time" required value={startTime} onChange={(e) => setStartTime(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label htmlFor="shift-endTime" className="ui-field-label">{vi ? "Kết thúc *" : "Ende *"}</label>
              <input id="shift-endTime" type="time" required value={endTime} onChange={(e) => setEndTime(e.target.value)} className="ui-input w-full" />
            </div>
          </div>

          <div>
            <label htmlFor="shift-breakMinutes" className="ui-field-label">{vi ? "Nghỉ giải lao (phút)" : "Pause (Minuten)"}</label>
            <input id="shift-breakMinutes" type="number" min="0" step="5" value={breakMinutes} onChange={(e) => setBreakMinutes(Number(e.target.value))} className="ui-input w-full" />
            <p className="ui-field-hint">
              {vi ? "Ca >6h bắt buộc nghỉ tối thiểu 30m; >9h bắt buộc nghỉ tối thiểu 45m." : ">6 Std. mind. 30 Min., >9 Std. mind. 45 Min. Pause Pflicht."}
            </p>
            {(pastDateViolation || breakViolation) && (
              <div role="alert" className="ui-alert ui-alert-danger text-xs mt-2">
                {pastDateViolation || breakViolation}
              </div>
            )}
          </div>
        </div>
        <div className="modal-footer">
          <button type="button" onClick={requestClose} disabled={busy} className="ui-btn ui-btn-secondary">
            {t("ui.cancel")}
          </button>
          <button type="submit" disabled={busy || Boolean(breakViolation) || Boolean(pastDateViolation)} className="ui-btn ui-btn-primary">
            <Plus size={15} />
            {busy ? t("ui.saving") : (employeeId === 0 ? (vi ? "Tạo ca trống" : "Offene Schicht anlegen") : t("sched.add_shift"))}
          </button>
        </div>
      </form>
      {confirmation}
    </Modal>
  );
}

function PublishAuditModal({
  checking,
  summary,
  changeReason,
  setChangeReason,
  error,
  busy,
  onClose,
  onConfirm,
}: {
  checking: boolean;
  summary: LaborLawCheckSummary | null;
  changeReason: string;
  setChangeReason: (s: string) => void;
  error: string;
  busy: boolean;
  onClose: () => void;
  onConfirm: () => void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const hasBlockers = Boolean(summary && summary.blockerCount > 0);

  return (
    <Modal
      open
      wide
      busy={busy}
      title={t("sched.check_title", "ArbZG-Prüfung & Veröffentlichung")}
      description={vi ? "Kiểm tra điều kiện giờ làm & nghỉ ngơi trước khi phát hành." : "Prüfung vor der Veröffentlichung."}
      onClose={onClose}
    >
      <div className="modal-body space-y-4">
        <ModalAlert tone="danger" message={error} />
        {checking ? (
          <div className="py-10 text-center text-sm" style={{ color: "var(--muted)" }}>
            {vi ? "Đang kiểm tra toàn bộ ca trực tuần theo luật Đức…" : "Prüfe Arbeitszeitgesetz…"}
          </div>
        ) : summary ? (
          <>
            <div className={`ui-alert ${hasBlockers ? "ui-alert-danger" : summary.warningCount > 0 ? "ui-alert-warn" : "ui-alert-success"}`}>
              <ShieldCheck size={18} className="shrink-0 mt-0.5" />
              <div>
                <div className="font-bold">
                  {hasBlockers
                    ? (vi ? `Phát hiện ${summary.blockerCount} vi phạm bắt buộc` : `${summary.blockerCount} Blocker gefunden`)
                    : (vi ? "Lịch đủ điều kiện công bố hợp lệ" : "Dienstplan ist zur Veröffentlichung freigegeben")}
                </div>
                <div className="text-xs mt-0.5">
                  Blockers: {summary.blockerCount} · Warnings: {summary.warningCount}
                </div>
              </div>
            </div>

            {summary.violations.length > 0 && (
              <div className="space-y-2 max-h-60 overflow-y-auto">
                {summary.violations.map((v, i) => (
                  <div key={i} className={`ui-alert ${v.severity === "BLOCKER" ? "ui-alert-danger" : "ui-alert-warn"} flex-col items-stretch`}>
                    <div className="font-bold text-xs">
                      [{v.severity}] {v.legalBasis}{v.employeeId != null ? ` · #${v.employeeId}` : ""}
                    </div>
                    <div className="text-xs">{vi ? v.messageVi : v.messageDe}</div>
                  </div>
                ))}
              </div>
            )}

            {!hasBlockers && (
              <div>
                <label htmlFor="pub-reason" className="ui-field-label">{t("sched.reason_change")}</label>
                <input
                  id="pub-reason"
                  type="text"
                  value={changeReason}
                  onChange={(e) => setChangeReason(e.target.value)}
                  placeholder={vi ? "VD: Lịch chuẩn tuần mới / Điều chỉnh nhân sự…" : "z. B. Regulärer Wochenplan…"}
                  className="ui-input w-full"
                />
              </div>
            )}
          </>
        ) : null}
      </div>
      <div className="modal-footer">
        <button type="button" onClick={onClose} disabled={busy} className="ui-btn ui-btn-secondary">
          {t("ui.cancel")}
        </button>
        <button type="button" disabled={busy || checking || hasBlockers || !summary} onClick={onConfirm} className="ui-btn ui-btn-primary">
          <Send size={15} />
          {busy ? t("ui.saving") : t("sched.publish")}
        </button>
      </div>
    </Modal>
  );
}

function ShiftSwapCenterModal({
  branchId,
  shifts,
  selfEmployeeId,
  myBusySchedules = [],
  canReview,
  onClose,
  onSuccess,
}: {
  branchId: string;
  shifts: Shift[];
  selfEmployeeId?: number | null;
  myBusySchedules?: EmployeeBusySchedule[];
  canReview: boolean;
  onClose: () => void;
  onSuccess: () => void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();

  const [requests, setRequests] = useState<ShiftSwapRequest[]>([]);
  const [modalTab, setModalTab] = useState<"swaps" | "open">("swaps");
  const [openShifts, setOpenShifts] = useState<Shift[]>([]);
  const [claimRequests, setClaimRequests] = useState<ShiftClaimRequest[]>([]);
  const [claimNote, setClaimNote] = useState("");
  const [offeredShiftId, setOfferedShiftId] = useState<number>(0);
  const [sourceShiftId, setSourceShiftId] = useState<number>(shifts[0]?.shiftId ?? 0);
  const [targetEmployeeId, setTargetEmployeeId] = useState<number>(0);
  const [colleagues, setColleagues] = useState<Array<{ employeeId: number; displayName: string }>>([]);
  const [reason, setReason] = useState("");
  const [decisionNotes, setDecisionNotes] = useState<Record<number, string>>({});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [reloadTick, setReloadTick] = useState(0);

  useEffect(() => {
    let active = true;
    const url = branchId
      ? `/scheduling/swap-requests?branchId=${encodeURIComponent(branchId)}`
      : "/scheduling/swap-requests";
    const openStart = berlinInstant(berlinDate(), "00:00");
    const openEnd = berlinInstant(addCalendarDays(berlinDate(), 21), "00:00");
    Promise.all([
      api<ShiftSwapRequest[]>(url),
      listOpenShifts(openStart, openEnd, branchId || undefined),
      listClaimRequests(branchId || undefined),
    ])
      .then(([res, openRes, claimRes]) => {
        if (!active) return;
        setRequests(res);
        setOpenShifts(openRes);
        setClaimRequests(claimRes);
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, [branchId, reloadTick]);

  useEffect(() => {
    if (!sourceShiftId) return;
    let active = true;
    api<Array<{ employeeId: number; displayName: string }>>(`/scheduling/shifts/${sourceShiftId}/colleagues`)
      .then((res) => {
        if (!active) return;
        setColleagues(res);
        setTargetEmployeeId(res[0]?.employeeId ?? 0);
      })
      .catch(() => {
        if (active) {
          setColleagues([]);
          setTargetEmployeeId(0);
        }
      });
    return () => {
      active = false;
    };
  }, [sourceShiftId]);

  const handleRequestSwap = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const validationErr = findFormValidationError(e.currentTarget, vi);
    if (validationErr) {
      setError(validationErr);
      return;
    }
    if (!sourceShiftId || !targetEmployeeId) {
      setError(vi ? "Vui lòng chọn ca làm việc và đồng nghiệp muốn đổi." : "Bitte Schicht und Tauschpartner wählen.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      await api("/scheduling/swap-requests", "POST", { sourceShiftId, targetEmployeeId, reason: reason.trim() });
      setReason("");
      setReloadTick((n) => n + 1);
      notify(vi ? "Đã gửi yêu cầu đổi ca." : "Tauschanfrage gesendet.");
      onSuccess();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const handleDecision = async (reqId: number, approve: boolean) => {
    setBusy(true);
    setError("");
    try {
      await api(`/scheduling/swap-requests/${reqId}/${approve ? "approve" : "reject"}`, "POST", {
        reason: decisionNotes[reqId]?.trim() || undefined,
      });
      setReloadTick((n) => n + 1);
      notify(approve ? (vi ? "Đã phê duyệt đổi ca." : "Tausch genehmigt.") : (vi ? "Đã từ chối yêu cầu." : "Tausch abgelehnt."));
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
      title={t("sched.swaps")}
      description={vi ? "Nhân viên đề nghị đổi ca với đồng nghiệp; quản lý phê duyệt theo quy định ca làm." : "Schichttausch beantragen und prüfen."}
      onClose={onClose}
    >
      <div className="modal-body space-y-5">
        <ModalAlert tone="danger" message={error} onDismiss={() => setError("")} />

        <div className="flex gap-2 border-b pb-3" style={{ borderColor: "var(--line)" }}>
          <button
            type="button"
            onClick={() => setModalTab("swaps")}
            className={modalTab === "swaps" ? "ui-btn ui-btn-primary ui-btn-sm" : "ui-btn ui-btn-secondary ui-btn-sm"}
          >
            {vi ? `Đổi ca đồng nghiệp (${requests.length})` : `Schichttausch (${requests.length})`}
          </button>
          <button
            type="button"
            onClick={() => setModalTab("open")}
            className={modalTab === "open" ? "ui-btn ui-btn-primary ui-btn-sm" : "ui-btn ui-btn-secondary ui-btn-sm"}
          >
            {vi ? `Sàn ca trống & Duyệt nhận ca (${openShifts.length})` : `Offene Schichten & Anträge (${openShifts.length})`}
          </button>
        </div>

        {modalTab === "open" ? (
          <div className="space-y-4">
            {selfEmployeeId != null && (
              <div className="space-y-2.5">
                <h4 className="text-sm font-bold">{vi ? "Ca trống đang mở (nhận thêm hoặc đổi ca)" : "Verfügbare offene Schichten"}</h4>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                  <div>
                    <label htmlFor="claim-offered-shift" className="ui-field-label">
                      {vi ? "Đổi từ ca của bạn (nếu muốn trả ca cũ về sàn)" : "Eigene Schicht zum Tausch (optional)"}
                    </label>
                    <select
                      id="claim-offered-shift"
                      value={offeredShiftId}
                      onChange={(e) => setOfferedShiftId(Number(e.target.value))}
                      className="ui-select w-full text-xs"
                    >
                      <option value={0}>
                        {vi ? "Nhận thêm ca (không trả ca nào)" : "Zusätzlich übernehmen (kein Tausch)"}
                      </option>
                      {shifts
                        .filter((s) => s.status === "PUBLISHED" && berlinDate(s.plannedStartUtc) >= berlinDate())
                        .map((s) => (
                          <option key={s.shiftId} value={s.shiftId}>
                            {vi ? "Đổi ca:" : "Tauschen gegen:"} {berlinDate(s.plannedStartUtc)} ({berlinTime(s.plannedStartUtc)}–{berlinTime(s.plannedEndUtc)})
                          </option>
                        ))}
                    </select>
                  </div>
                  <div>
                    <label htmlFor="claim-note-input" className="ui-field-label">
                      {vi ? "Ghi chú đăng ký / đổi ca (tùy chọn)" : "Notiz (optional)"}
                    </label>
                    <input
                      id="claim-note-input"
                      type="text"
                      value={claimNote}
                      onChange={(e) => setClaimNote(e.target.value)}
                      placeholder={vi ? "VD: Xin đổi ca Chủ nhật sang Thứ 7..." : "Notiz zur Übernahme (optional)..."}
                      className="ui-input w-full text-xs"
                    />
                  </div>
                </div>
                {openShifts.length === 0 ? (
                  <EmptyPanel icon={Clock} title={vi ? "Hiện không có ca trống nào" : "Aktuell keine offenen Schichten"} />
                ) : (
                  openShifts.map((os) => {
                    const selfBusyHits = findBusyOverlapForWindow(
                      myBusySchedules,
                      selfEmployeeId ?? null,
                      os.plannedStartUtc,
                      os.plannedEndUtc,
                    );
                    const hasHardSelfBusy = selfBusyHits.some((h) => h.priorityLevel === "HARD");
                    return (
                    <div key={os.shiftId} className="ui-card flex flex-wrap items-center justify-between gap-2">
                      <div className="text-xs space-y-1">
                        <div className="font-bold">
                          {berlinDate(os.plannedStartUtc)} · {berlinTime(os.plannedStartUtc)}–{berlinTime(os.plannedEndUtc)}
                        </div>
                        <div style={{ color: "var(--muted)" }}>
                          {os.branchId} {os.workLocationName ? `· ${os.workLocationName}` : ""} · {os.plannedBreakMinutes}m
                        </div>
                        {selfBusyHits.length > 0 && (
                          <div>
                            <StatusBadge tone={hasHardSelfBusy ? "danger" : "warn"}>
                              <AlertTriangle size={11} />
                              {hasHardSelfBusy
                                ? (vi ? "Trùng lịch bận bắt buộc của bạn" : "Konflikt mit verbindlicher Sperrzeit")
                                : (vi ? "Trùng khung ưu tiên tránh của bạn" : "Konflikt mit Wunschfrei-Zeit")}
                            </StatusBadge>
                          </div>
                        )}
                      </div>
                      <button
                        type="button"
                        disabled={busy || hasHardSelfBusy}
                        onClick={async () => {
                          setBusy(true);
                          setError("");
                          try {
                            await claimOpenShift(os.shiftId, claimNote.trim() || undefined, offeredShiftId || null);
                            notify(
                              offeredShiftId > 0
                                ? (vi ? "Đã gửi yêu cầu đổi sang ca trống (chờ Quản lý duyệt)." : "Tauschanfrage auf offene Schicht gesendet.")
                                : (vi ? "Đã gửi yêu cầu nhận ca trống (chờ Quản lý duyệt)." : "Übernahmeanfrage gesendet."),
                            );
                            setClaimNote("");
                            setOfferedShiftId(0);
                            setReloadTick((n) => n + 1);
                            onSuccess();
                          } catch (err) {
                            setError((err as Error).message);
                          } finally {
                            setBusy(false);
                          }
                        }}
                        className="ui-btn ui-btn-primary ui-btn-sm"
                      >
                        {offeredShiftId > 0
                          ? (vi ? "Xin đổi sang ca này" : "Gegen diese Schicht tauschen")
                          : (vi ? "Đăng ký nhận ca" : "Schicht übernehmen")}
                      </button>
                    </div>
                  );
                  })
                )}
              </div>
            )}

            <div className="space-y-2">
              <h4 className="text-sm font-bold">{vi ? "Danh sách yêu cầu nhận / đổi ca trống" : "Übernahme- & Tauschanfragen"}</h4>
              {claimRequests.length === 0 ? (
                <EmptyPanel icon={RefreshCw} title={vi ? "Chưa có yêu cầu nhận ca" : "Keine Übernahmeanfragen"} />
              ) : (
                claimRequests.map((cr) => {
                  const isSelfClaim = selfEmployeeId != null && selfEmployeeId === cr.employeeId;
                  return (
                    <div key={cr.claimId} className="ui-card space-y-2">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <b className="text-sm">
                          {cr.employeeName || `#${cr.employeeId}`} → {vi ? `Ca #${cr.shiftId}` : `Schicht #${cr.shiftId}`}
                          {cr.plannedStartUtc && cr.plannedEndUtc
                            ? ` (${berlinDate(cr.plannedStartUtc)} · ${berlinTime(cr.plannedStartUtc)}–${berlinTime(cr.plannedEndUtc)})`
                            : ""}
                        </b>
                        <StatusBadge tone={cr.status === "APPROVED" ? "success" : cr.status === "REJECTED" ? "danger" : "warn"}>
                          {cr.status}
                        </StatusBadge>
                      </div>
                      {cr.offeredShiftId != null && (
                        <div
                          className="rounded-lg px-2.5 py-1.5 text-xs"
                          style={{ background: "rgba(31, 92, 68, 0.08)", border: "1px solid rgba(31, 92, 68, 0.22)" }}
                        >
                          {vi ? "Đổi từ ca:" : "Tausch gegen:"}{" "}
                          <strong>
                            #{cr.offeredShiftId}
                            {cr.offeredStartUtc && cr.offeredEndUtc
                              ? ` (${berlinDate(cr.offeredStartUtc)} · ${berlinTime(cr.offeredStartUtc)}–${berlinTime(cr.offeredEndUtc)})`
                              : ""}
                          </strong>{" "}
                          — {vi ? "nếu duyệt sẽ trả ca này về sàn ca trống." : "wird bei Genehmigung wieder freigegeben."}
                        </div>
                      )}
                      {cr.note && <div className="text-xs" style={{ color: "var(--muted)" }}>{cr.note}</div>}
                      {canReview && cr.status === "PENDING_MANAGER" && !isSelfClaim && (
                        <div className="flex flex-wrap items-center gap-2 pt-2 border-t" style={{ borderColor: "var(--line)" }}>
                          <button
                            type="button"
                            disabled={busy}
                            onClick={async () => {
                              setBusy(true);
                              setError("");
                              try {
                                await approveClaimRequest(cr.claimId, vi ? "Đủ điều kiện nhận ca" : "Geprüft");
                                notify(
                                  cr.offeredShiftId != null
                                    ? (vi ? "Đã duyệt đổi ca & trả ca cũ về sàn ca trống." : "Schichttausch genehmigt.")
                                    : (vi ? "Đã duyệt nhận ca & tự động từ chối yêu cầu cạnh tranh." : "Übernahme genehmigt."),
                                );
                                setReloadTick((n) => n + 1);
                                onSuccess();
                              } catch (err) {
                                setError((err as Error).message);
                              } finally {
                                setBusy(false);
                              }
                            }}
                            className="ui-btn ui-btn-primary ui-btn-sm"
                          >
                            <CheckCircle2 size={14} /> {cr.offeredShiftId != null ? (vi ? "Duyệt đổi ca" : "Tausch genehmigen") : (vi ? "Duyệt giao ca" : "Genehmigen")}
                          </button>
                          <button
                            type="button"
                            disabled={busy}
                            onClick={async () => {
                              setBusy(true);
                              setError("");
                              try {
                                await rejectClaimRequest(cr.claimId, vi ? "Không phù hợp" : "Abgelehnt");
                                notify(vi ? "Đã từ chối yêu cầu nhận ca." : "Anfrage abgelehnt.");
                                setReloadTick((n) => n + 1);
                              } catch (err) {
                                setError((err as Error).message);
                              } finally {
                                setBusy(false);
                              }
                            }}
                            className="ui-btn ui-btn-danger ui-btn-sm"
                          >
                            <XCircle size={14} /> {vi ? "Từ chối" : "Ablehnen"}
                          </button>
                        </div>
                      )}
                    </div>
                  );
                })
              )}
            </div>
          </div>
        ) : (
        <>
        {shifts.length > 0 && (
          <form noValidate onSubmit={handleRequestSwap} className="ui-card space-y-3" style={{ background: "var(--surface-soft)" }}>
            <h4 className="text-sm font-bold">{t("sched.swap_request")}</h4>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="swap-shift" className="ui-field-label">{vi ? "Ca muốn đổi *" : "Eigene Schicht *"}</label>
                <select id="swap-shift" value={sourceShiftId} onChange={(e) => setSourceShiftId(Number(e.target.value))} className="ui-select w-full">
                  {shifts.map((s) => (
                    <option key={s.shiftId} value={s.shiftId}>
                      {berlinDate(s.plannedStartUtc)} ({berlinTime(s.plannedStartUtc)}–{berlinTime(s.plannedEndUtc)})
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label htmlFor="swap-target" className="ui-field-label">{vi ? "Đồng nghiệp nhận ca *" : "Tauschpartner *"}</label>
                <select id="swap-target" value={targetEmployeeId} onChange={(e) => setTargetEmployeeId(Number(e.target.value))} className="ui-select w-full">
                  {colleagues.length === 0 ? (
                    <option value={0}>{vi ? "Chưa có đồng nghiệp khả dụng" : "Keine Kollegen verfügbar"}</option>
                  ) : (
                    colleagues.map((c) => (
                      <option key={c.employeeId} value={c.employeeId}>{c.displayName}</option>
                    ))
                  )}
                </select>
              </div>
            </div>
            <div>
              <label htmlFor="swap-reason" className="ui-field-label">{vi ? "Lý do đổi ca" : "Begründung"}</label>
              <input id="swap-reason" type="text" value={reason} onChange={(e) => setReason(e.target.value)} placeholder={vi ? "VD: Bận lịch học / Việc gia đình…" : "Grund…"} className="ui-input w-full" />
            </div>
            <div className="flex justify-end">
              <button type="submit" disabled={busy || !targetEmployeeId} className="ui-btn ui-btn-primary ui-btn-sm">
                <Send size={14} />
                {t("sched.swap_request")}
              </button>
            </div>
          </form>
        )}

        <div className="space-y-3">
          <h4 className="text-sm font-bold">{vi ? "Danh sách yêu cầu đổi ca" : "Tauschanfragen"}</h4>
          {requests.length === 0 ? (
            <EmptyPanel icon={RefreshCw} title={vi ? "Chưa có yêu cầu đổi ca nào" : "Keine Tauschanfragen vorhanden"} />
          ) : (
            requests.map((r) => {
              const st = SWAP_STATUS[r.status] ?? { vi: r.status, de: r.status, tone: "neutral" as const };
              const isSelfInvolved = selfEmployeeId != null && (selfEmployeeId === r.requestedByEmployeeId || selfEmployeeId === r.targetEmployeeId);
              return (
                <div key={r.swapRequestId} className="ui-card space-y-2.5">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="text-sm font-bold">
                      {r.requestedByEmployeeName || `#${r.requestedByEmployeeId}`} → {r.targetEmployeeName || `#${r.targetEmployeeId}`}
                    </div>
                    <StatusBadge tone={st.tone}>{st[lang]}</StatusBadge>
                  </div>
                  <div className="text-xs" style={{ color: "var(--muted)" }}>
                    {vi ? `Ca #${r.sourceShiftId}` : `Schicht #${r.sourceShiftId}`} · {r.reason || "—"}
                  </div>

                  {canReview && r.status === "PENDING" && !isSelfInvolved && (
                    <div className="flex flex-wrap items-center gap-2 pt-2 border-t" style={{ borderColor: "var(--line)" }}>
                      <input
                        type="text"
                        value={decisionNotes[r.swapRequestId] ?? ""}
                        onChange={(e) => setDecisionNotes((prev) => ({ ...prev, [r.swapRequestId]: e.target.value }))}
                        placeholder={vi ? "Ghi chú quyết định (tùy chọn)…" : "Entscheidungsgrund…"}
                        className="ui-input flex-1 min-w-[180px]"
                      />
                      <button type="button" disabled={busy} onClick={() => void handleDecision(r.swapRequestId, true)} className="ui-btn ui-btn-primary ui-btn-sm">
                        <CheckCircle2 size={14} /> {t("sched.swap_approve")}
                      </button>
                      <button type="button" disabled={busy} onClick={() => void handleDecision(r.swapRequestId, false)} className="ui-btn ui-btn-danger ui-btn-sm">
                        <XCircle size={14} /> {t("sched.swap_reject")}
                      </button>
                    </div>
                  )}
                </div>
              );
            })
          )}
        </div>
        </>
        )}
      </div>
      <div className="modal-footer">
        <button type="button" onClick={onClose} className="ui-btn ui-btn-secondary">
          {t("ui.close")}
        </button>
      </div>
    </Modal>
  );
}

function RecurringShiftsModal({
  branchId,
  weekStart,
  templates,
  employees,
  locations,
  onClose,
  onSuccess,
}: {
  branchId: string;
  weekStart: string;
  templates: ShiftTemplate[];
  employees: EmployeeDto[];
  locations: WorkLocation[];
  onClose: () => void;
  onSuccess: (count: number) => void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const [templateId, setTemplateId] = useState<number>(templates[0]?.templateId ?? 0);
  const [employeeId, setEmployeeId] = useState<number>(employees[0]?.employeeId ?? 0);
  const [workLocationId, setWorkLocationId] = useState<string>(locations[0]?.id ?? "");
  const berlinToday = berlinDate();
  const [startDate, setStartDate] = useState(() => {
    const weekEnd = addCalendarDays(weekStart, 6);
    return weekStart < berlinToday && weekEnd >= berlinToday ? berlinToday : weekStart;
  });
  const [endDate, setEndDate] = useState(() => {
    const defaultEnd = addCalendarDays(weekStart, 13);
    const minStart = weekStart < berlinToday && addCalendarDays(weekStart, 6) >= berlinToday ? berlinToday : weekStart;
    return defaultEnd < minStart ? minStart : defaultEnd;
  });
  const [daysOfWeek, setDaysOfWeek] = useState<number[]>([1, 3, 5]);
  const [headcount, setHeadcount] = useState(1);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const recurringPastViolation = findRecurringPastDateViolation(startDate, endDate, daysOfWeek, vi);

  const dayLabels = vi
    ? [
        [1, "T2"], [2, "T3"], [3, "T4"], [4, "T5"], [5, "T6"], [6, "T7"], [7, "CN"],
      ]
    : [
        [1, "Mo"], [2, "Di"], [3, "Mi"], [4, "Do"], [5, "Fr"], [6, "Sa"], [7, "So"],
      ];

  const toggleDay = (d: number) => {
    setDaysOfWeek((prev) => (prev.includes(d) ? prev.filter((x) => x !== d) : [...prev, d].sort()));
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!templateId || daysOfWeek.length === 0) return;
    if (recurringPastViolation) {
      setError(recurringPastViolation);
      return;
    }
    setBusy(true);
    setError("");
    try {
      const created = await createRecurringShifts({
        branchId,
        employeeId: employeeId > 0 ? employeeId : null,
        templateId,
        workLocationId: workLocationId || null,
        startDate,
        endDate,
        daysOfWeek,
        headcount: Math.max(1, Number(headcount) || 1),
      });
      onSuccess(created.length);
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal open wide busy={busy} title={vi ? "Tạo lịch ca lặp theo mẫu" : "Serienschichten erstellen"} onClose={onClose}>
      <form onSubmit={submit} noValidate>
        <div className="modal-body space-y-4">
          <ModalAlert tone="danger" message={error} onDismiss={() => setError("")} />
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label className="ui-field-label">{vi ? "Mẫu ca *" : "Schichtvorlage *"}</label>
              <select value={templateId} onChange={(e) => setTemplateId(Number(e.target.value))} className="ui-select w-full">
                {templates.map((tmpl) => (
                  <option key={tmpl.templateId} value={tmpl.templateId}>
                    {tmpl.templateName} ({tmpl.localStartTime.slice(0, 5)}–{tmpl.localEndTime.slice(0, 5)})
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className="ui-field-label">{vi ? "Nhân viên / Ca trống" : "Mitarbeitende Person"}</label>
              <select value={employeeId} onChange={(e) => setEmployeeId(Number(e.target.value))} className="ui-select w-full">
                <option value={0}>{vi ? "— Ca trống —" : "— Offene Schicht —"}</option>
                {employees.map((emp) => (
                  <option key={emp.employeeId} value={emp.employeeId}>{emp.displayName} ({emp.employeeCode})</option>
                ))}
              </select>
            </div>
          </div>
          {locations.length > 0 && (
            <div>
              <label className="ui-field-label">{vi ? "Địa điểm làm việc" : "Arbeitsort"}</label>
              <select value={workLocationId} onChange={(e) => setWorkLocationId(e.target.value)} className="ui-select w-full">
                {locations.map((loc) => (
                  <option key={loc.id} value={loc.id}>{loc.name} ({loc.stateCode})</option>
                ))}
              </select>
            </div>
          )}
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            <div>
              <label className="ui-field-label">{vi ? "Từ ngày" : "Von"}</label>
              <input type="date" required min={berlinToday} value={startDate} onChange={(e) => setStartDate(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label className="ui-field-label">{vi ? "Đến ngày" : "Bis"}</label>
              <input type="date" required min={startDate >= berlinToday ? startDate : berlinToday} value={endDate} onChange={(e) => setEndDate(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label className="ui-field-label">{vi ? "Số suất/ngày (nếu ca trống)" : "Anzahl je Tag"}</label>
              <input type="number" min={1} max={20} value={headcount} onChange={(e) => setHeadcount(Number(e.target.value))} className="ui-input w-full" />
            </div>
          </div>
          <div>
            <span className="ui-field-label">{vi ? "Các ngày trong tuần" : "Wochentage"}</span>
            <div className="flex flex-wrap gap-2 mt-1">
              {dayLabels.map(([num, lbl]) => {
                const active = daysOfWeek.includes(Number(num));
                return (
                  <button
                    key={num}
                    type="button"
                    onClick={() => toggleDay(Number(num))}
                    className={active ? "ui-btn ui-btn-primary ui-btn-sm" : "ui-btn ui-btn-secondary ui-btn-sm"}
                  >
                    {lbl}
                  </button>
                );
              })}
            </div>
          </div>
          {recurringPastViolation && (
            <div role="alert" className="ui-alert ui-alert-danger text-xs">
              {recurringPastViolation}
            </div>
          )}
        </div>
        <div className="modal-footer">
          <button type="button" onClick={onClose} className="ui-btn ui-btn-secondary">{t("ui.cancel")}</button>
          <button type="submit" disabled={busy || !templateId || daysOfWeek.length === 0 || Boolean(recurringPastViolation)} className="ui-btn ui-btn-primary">
            {busy ? t("ui.saving") : (vi ? "Sinh lịch ca lặp" : "Serienschichten anlegen")}
          </button>
        </div>
      </form>
    </Modal>
  );
}

function EditShiftModal({
  shift,
  employees,
  locations,
  onClose,
  onSuccess,
}: {
  shift: Shift;
  employees: EmployeeDto[];
  locations: WorkLocation[];
  onClose: () => void;
  onSuccess: (msg: string) => void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const [workDate, setWorkDate] = useState(() => berlinDate(shift.plannedStartUtc));
  const [startTime, setStartTime] = useState(() => berlinTime(shift.plannedStartUtc));
  const [endTime, setEndTime] = useState(() => berlinTime(shift.plannedEndUtc));
  const [breakMinutes, setBreakMinutes] = useState(shift.plannedBreakMinutes);
  const [workLocationId, setWorkLocationId] = useState(shift.workLocationId ?? "");
  const [changeReason, setChangeReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const isPublished = shift.status === "PUBLISHED";
  const shiftEmp = employees.find((emp) => emp.employeeId === shift.employeeId);
  const pastDateViolation = findPastBerlinDateViolation(workDate, vi);
  const breakViolation = findShiftBreakViolation(
    computeShiftClockMinutes(startTime, endTime, endTime < startTime),
    Number(breakMinutes),
    isEmployeeMinorOnDate(shiftEmp?.dateOfBirth, workDate),
    vi,
  );

  const handleSave = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const validationErr = findFormValidationError(e.currentTarget, vi);
    if (validationErr) {
      setError(validationErr);
      return;
    }
    if (pastDateViolation) {
      setError(pastDateViolation);
      return;
    }
    if (breakViolation) {
      setError(breakViolation);
      return;
    }
    if (isPublished && changeReason.trim().length < 5) {
      setError(vi ? "Sửa ca đã công bố bắt buộc nhập lý do >= 5 ký tự." : "Bei veröffentlichten Schichten ist eine Begründung (mind. 5 Zeichen) Pflicht.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const startIso = berlinInstant(workDate, startTime);
      const endIso = berlinInstant(endTime < startTime ? addCalendarDays(workDate, 1) : workDate, endTime);
      await updateShift(shift.shiftId, {
        start: startIso,
        end: endIso,
        breakMinutes: Number(breakMinutes),
        workLocationId: workLocationId || undefined,
        changeReason: changeReason.trim() || undefined,
      });
      onSuccess(vi ? "Đã cập nhật ca làm việc & lưu lịch sử phiên bản." : "Schicht aktualisiert & protokolliert.");
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const handleCancelShift = async () => {
    if (isPublished && changeReason.trim().length < 5) {
      setError(vi ? "Hủy ca đã công bố bắt buộc nhập lý do >= 5 ký tự." : "Begründung (mind. 5 Zeichen) für Stornierung erforderlich.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      await deleteShiftWithReason(shift.shiftId, changeReason.trim() || undefined);
      onSuccess(vi ? "Đã hủy ca làm việc & thông báo nhân sự." : "Schicht storniert.");
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const editStartIso =
    workDate && startTime && !pastDateViolation ? berlinInstant(workDate, startTime) : null;
  const editEndIso =
    editStartIso && endTime
      ? berlinInstant(endTime < startTime ? addCalendarDays(workDate, 1) : workDate, endTime)
      : null;

  return (
    <Modal open wide busy={busy} title={`${vi ? "Chỉnh sửa ca" : "Schicht bearbeiten"} #${shift.shiftId}`} onClose={onClose}>
      <form onSubmit={handleSave} noValidate>
        <div className="modal-body space-y-4">
          <ModalAlert tone="danger" message={error} onDismiss={() => setError("")} />
          <AvailabilityAdvisorPanel
            branchId={shift.branchId}
            startIso={editStartIso}
            endIso={editEndIso}
            selectedEmployeeId={shift.employeeId}
            excludeShiftId={shift.shiftId}
            allowPick={false}
          />
          {isPublished && (
            <div className="ui-alert ui-alert-warn text-xs">
              {vi
                ? "Ca đã công bố: mọi thay đổi hoặc hủy ca phải ghi rõ lý do (>=5 ký tự), lưu vào lịch sử và gửi thông báo tới nhân viên."
                : "Veröffentlichte Schicht: Änderung/Stornierung erfordert Begründung (>=5 Zeichen) und wird im Verlauf gespeichert."}
            </div>
          )}
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            <div>
              <label className="ui-field-label">{vi ? "Ngày" : "Datum"}</label>
              <input type="date" required min={berlinDate()} value={workDate} onChange={(e) => setWorkDate(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label className="ui-field-label">{vi ? "Bắt đầu" : "Beginn"}</label>
              <input type="time" required value={startTime} onChange={(e) => setStartTime(e.target.value)} className="ui-input w-full" />
            </div>
            <div>
              <label className="ui-field-label">{vi ? "Kết thúc" : "Ende"}</label>
              <input type="time" required value={endTime} onChange={(e) => setEndTime(e.target.value)} className="ui-input w-full" />
            </div>
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label className="ui-field-label">{vi ? "Nghỉ giải lao (phút)" : "Pause (Min.)"}</label>
              <input type="number" min={0} step={5} value={breakMinutes} onChange={(e) => setBreakMinutes(Number(e.target.value))} className="ui-input w-full" />
            </div>
            {locations.length > 0 && (
              <div>
                <label className="ui-field-label">{vi ? "Địa điểm" : "Arbeitsort"}</label>
                <select value={workLocationId} onChange={(e) => setWorkLocationId(e.target.value)} className="ui-select w-full">
                  <option value="">—</option>
                  {locations.map((loc) => (
                    <option key={loc.id} value={loc.id}>{loc.name} ({loc.stateCode})</option>
                  ))}
                </select>
              </div>
            )}
          </div>
          {(pastDateViolation || breakViolation) && (
            <div role="alert" className="ui-alert ui-alert-danger text-xs">
              {pastDateViolation || breakViolation}
            </div>
          )}
          <div>
            <label className="ui-field-label">
              {isPublished ? (vi ? "Lý do thay đổi/hủy *" : "Änderungsgrund *") : (vi ? "Lý do (tùy chọn)" : "Notiz (optional)")}
            </label>
            <textarea
              rows={2}
              value={changeReason}
              onChange={(e) => setChangeReason(e.target.value)}
              placeholder={vi ? "Tối thiểu 5 ký tự khi sửa/hủy ca đã công bố..." : "Mind. 5 Zeichen bei veröffentlichten Schichten..."}
              className="ui-textarea w-full"
            />
          </div>
        </div>
        <div className="modal-footer flex-wrap gap-2">
          <button type="button" onClick={onClose} className="ui-btn ui-btn-secondary">{t("ui.cancel")}</button>
          <button type="button" disabled={busy} onClick={() => void handleCancelShift()} className="ui-btn ui-btn-danger">
            {vi ? "Hủy ca này" : "Schicht stornieren"}
          </button>
          <button type="submit" disabled={busy || Boolean(breakViolation) || Boolean(pastDateViolation)} className="ui-btn ui-btn-primary">
            {busy ? t("ui.saving") : (vi ? "Lưu cập nhật" : "Änderung speichern")}
          </button>
        </div>
      </form>
    </Modal>
  );
}

function ShiftRevisionsModal({ branchId, onClose }: { branchId: string; onClose: () => void }) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const [revs, setRevs] = useState<ShiftRevision[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let active = true;
    listShiftRevisions(branchId)
      .then((res) => {
        if (active) setRevs(res);
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [branchId]);

  return (
    <Modal open wide title={vi ? "Lịch sử thay đổi & phiên bản lịch ca" : "Schicht-Änderungshistorie"} onClose={onClose}>
      <div className="modal-body space-y-2 max-h-96 overflow-y-auto">
        {loading ? (
          <p className="text-xs" style={{ color: "var(--muted)" }}>{vi ? "Đang tải..." : "Lädt..."}</p>
        ) : revs.length === 0 ? (
          <EmptyPanel icon={History} title={vi ? "Chưa có thay đổi phiên bản nào" : "Keine Änderungen protokolliert"} />
        ) : (
          revs.map((rv) => (
            <div key={rv.revisionId} className="ui-card text-xs space-y-1">
              <div className="flex justify-between gap-2">
                <b>#{rv.shiftId} · v{rv.versionNumber} · {rv.actionType}</b>
                <span className="font-mono" style={{ color: "var(--muted)" }}>{rv.createdAtUtc.slice(0, 19).replace("T", " ")}</span>
              </div>
              {rv.changeReason && <p>{rv.changeReason}</p>}
            </div>
          ))
        )}
      </div>
      <div className="modal-footer">
        <button type="button" onClick={onClose} className="ui-btn ui-btn-secondary">{t("ui.close")}</button>
      </div>
    </Modal>
  );
}
