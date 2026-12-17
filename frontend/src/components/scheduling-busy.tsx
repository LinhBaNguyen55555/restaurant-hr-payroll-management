import { useEffect, useState, type FormEvent } from "react";
import {
  AlertTriangle,
  CalendarOff,
  CheckCircle2,
  Clock,
  Pencil,
  Plus,
  Repeat,
  ShieldAlert,
  Trash2,
  UserCheck,
  XCircle,
} from "lucide-react";
import {
  cancelBusySchedule,
  checkEmployeeAvailability,
  createBusySchedule,
  reviewBusySchedule,
  updateBusySchedule,
  type EmployeeAvailabilityItem,
  type EmployeeBusySchedule,
} from "../lib/api";
import { useDraftChanged, useDraftClose } from "../lib/draft-close";
import { findFormValidationError } from "../lib/form-validation";
import { useI18n } from "../lib/i18n-data";
import { useNotice } from "../lib/notice";
import { berlinDate, formatDurationMinutes } from "../lib/work-time";
import {
  WEEKDAYS_DE,
  WEEKDAYS_VI,
  formatBusyHours,
  formatBusyWhen,
  isoWeekdayFromBerlinDate,
} from "../lib/busy-schedule-utils";
import { Modal } from "./experience";
import { EmptyPanel, FilterToolbar, ModalAlert, StatusBadge } from "./ui/ops-primitives";

function PriorityBadge({ level, vi }: { level: string; vi: boolean }) {
  return level === "HARD" ? (
    <StatusBadge tone="danger">{vi ? "Bắt buộc tránh" : "Verbindlich"}</StatusBadge>
  ) : (
    <StatusBadge tone="warn">{vi ? "Ưu tiên tránh" : "Präferenz"}</StatusBadge>
  );
}

function ReviewStatusBadge({ status, vi }: { status: string; vi: boolean }) {
  if (status === "ACKNOWLEDGED") {
    return <StatusBadge tone="success">{vi ? "Đã ghi nhận" : "Bestätigt"}</StatusBadge>;
  }
  if (status === "DECLINED") {
    return <StatusBadge tone="danger">{vi ? "Không thể đáp ứng" : "Abgelehnt"}</StatusBadge>;
  }
  return <StatusBadge tone="neutral">{vi ? "Chờ xem xét" : "Ausstehend"}</StatusBadge>;
}

export function MyBusyPanel({
  items,
  loading,
  selfEmployeeId,
  onChanged,
}: {
  items: EmployeeBusySchedule[];
  loading: boolean;
  selfEmployeeId: number;
  onChanged: () => void;
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();
  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<EmployeeBusySchedule | null>(null);
  const [confirmCancelId, setConfirmCancelId] = useState<number | null>(null);
  const [busyIdAction, setBusyIdAction] = useState<number | null>(null);

  const handleConfirmCancel = async (busyId: number) => {
    setBusyIdAction(busyId);
    try {
      await cancelBusySchedule(busyId);
      setConfirmCancelId(null);
      notify(vi ? "Đã hủy đăng ký lịch bận." : "Sperrzeit storniert.");
      onChanged();
    } catch (err) {
      notify((err as Error).message);
    } finally {
      setBusyIdAction(null);
    }
  };

  return (
    <div className="space-y-4">
      <div className="ui-alert ui-alert-info text-xs">
        <CalendarOff size={16} className="shrink-0 mt-0.5" />
        <span className="flex-1">
          {vi
            ? "Đăng ký khung giờ bận cá nhân (theo ngày cụ thể hoặc lặp hằng tuần). Quản lý nhà hàng sẽ dựa vào đây để phân ca phù hợp. Nếu bạn đã có ca được công bố trùng giờ, vui lòng sử dụng Đổi ca thay cho lịch bận bắt buộc."
            : "Registrieren Sie persönliche Sperrzeiten (einmalig oder wöchentlich). Für bereits veröffentlichte Schichten nutzen Sie bitte den Schichttausch."}
        </span>
      </div>

      <FilterToolbar
        left={
          <div className="text-sm font-bold flex items-center gap-2">
            <span>{vi ? "Danh sách lịch bận cá nhân" : "Meine eingetragenen Sperrzeiten"}</span>
            {loading && (
              <span className="text-xs font-normal" style={{ color: "var(--muted)" }}>
                {vi ? "Đang tải…" : "Laden…"}
              </span>
            )}
          </div>
        }
        right={
          <button
            type="button"
            onClick={() => {
              setEditing(null);
              setEditorOpen(true);
            }}
            className="ui-btn ui-btn-primary ui-btn-sm"
          >
            <Plus size={14} />
            {vi ? "Đăng ký lịch bận" : "Sperrzeit eintragen"}
          </button>
        }
      />

      {items.length === 0 ? (
        <div className="ui-card">
          <EmptyPanel
            icon={CalendarOff}
            title={vi ? "Bạn chưa đăng ký lịch bận nào" : "Keine Sperrzeiten hinterlegt"}
            description={
              vi
                ? "Thêm lịch học, lịch hẹn cá nhân hoặc ngày không thể nhận ca để quản lý xếp ca chuẩn xác hơn."
                : "Hinterlegen Sie feste Termine oder Wunschfrei-Zeiten für eine bessere Einsatzplanung."
            }
          />
        </div>
      ) : (
        <div className="ui-table-card">
          <div className="ui-table-scroll">
            <table className="ui-table">
              <thead>
                <tr>
                  <th>{vi ? "Loại & Ngày áp dụng" : "Zeitraum & Turnus"}</th>
                  <th>{vi ? "Khung giờ" : "Uhrzeit"}</th>
                  <th>{vi ? "Mức độ" : "Priorität"}</th>
                  <th>{vi ? "Lý do" : "Begründung"}</th>
                  <th>{vi ? "Phản hồi của quản lý" : "Prüfstatus"}</th>
                  <th>{vi ? "Thao tác" : "Aktionen"}</th>
                </tr>
              </thead>
              <tbody>
                {items.map((item) => {
                  const isConfirming = confirmCancelId === item.busyId;
                  const rowBusy = busyIdAction === item.busyId;
                  return (
                    <tr key={item.busyId}>
                      <td>
                        <div className="font-semibold text-sm flex items-center gap-1.5">
                          {item.scheduleKind === "RECURRING_WEEKDAY" && (
                            <Repeat size={13} style={{ color: "var(--muted)" }} aria-hidden="true" />
                          )}
                          <span>{formatBusyWhen(item, vi)}</span>
                        </div>
                      </td>
                      <td className="font-mono text-xs whitespace-nowrap">{formatBusyHours(item, vi)}</td>
                      <td>
                        <PriorityBadge level={item.priorityLevel} vi={vi} />
                      </td>
                      <td className="ui-cell-prose text-xs">{item.reason}</td>
                      <td>
                        <div className="space-y-1">
                          <ReviewStatusBadge status={item.reviewStatus} vi={vi} />
                          {item.reviewNote && (
                            <div className="text-xs ui-cell-prose" style={{ color: "var(--muted)" }}>
                              {item.reviewNote}
                            </div>
                          )}
                        </div>
                      </td>
                      <td>
                        {isConfirming ? (
                          <div className="flex flex-wrap items-center gap-1.5">
                            <button
                              type="button"
                              disabled={rowBusy}
                              onClick={() => void handleConfirmCancel(item.busyId)}
                              className="ui-btn ui-btn-danger ui-btn-sm"
                            >
                              {vi ? "Xác nhận hủy" : "Bestätigen"}
                            </button>
                            <button
                              type="button"
                              disabled={rowBusy}
                              onClick={() => setConfirmCancelId(null)}
                              className="ui-btn ui-btn-secondary ui-btn-sm"
                            >
                              {vi ? "Hủy bỏ" : "Abbrechen"}
                            </button>
                          </div>
                        ) : (
                          <div className="flex flex-wrap items-center gap-1.5">
                            <button
                              type="button"
                              onClick={() => {
                                setEditing(item);
                                setEditorOpen(true);
                              }}
                              className="ui-btn ui-btn-secondary ui-btn-sm"
                            >
                              <Pencil size={13} />
                              {vi ? "Sửa" : "Bearbeiten"}
                            </button>
                            <button
                              type="button"
                              onClick={() => setConfirmCancelId(item.busyId)}
                              className="ui-btn ui-btn-danger ui-btn-sm"
                            >
                              <Trash2 size={13} />
                              {vi ? "Hủy lịch" : "Löschen"}
                            </button>
                          </div>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {editorOpen && (
        <BusyScheduleEditorModal
          selfEmployeeId={selfEmployeeId}
          initial={editing}
          onClose={() => {
            setEditorOpen(false);
            setEditing(null);
          }}
          onSuccess={() => {
            setEditorOpen(false);
            setEditing(null);
            notify(
              editing
                ? vi
                  ? "Đã cập nhật lịch bận và gửi quản lý xem xét lại."
                  : "Sperrzeit aktualisiert."
                : vi
                  ? "Đã đăng ký lịch bận cá nhân thành công."
                  : "Sperrzeit erfolgreich eingetragen.",
            );
            onChanged();
          }}
        />
      )}
    </div>
  );
}

function BusyScheduleEditorModal({
  selfEmployeeId,
  initial,
  onClose,
  onSuccess,
}: {
  selfEmployeeId: number;
  initial: EmployeeBusySchedule | null;
  onClose: () => void;
  onSuccess: () => void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const todayBerlin = berlinDate();

  const [scheduleKind, setScheduleKind] = useState<"ONE_TIME" | "RECURRING_WEEKDAY">(
    initial?.scheduleKind ?? "ONE_TIME",
  );
  const [startDate, setStartDate] = useState(initial?.startDate ?? todayBerlin);
  const [endDate, setEndDate] = useState(initial?.endDate ?? (initial ? "" : todayBerlin));
  const [dayOfWeek, setDayOfWeek] = useState<number>(initial?.dayOfWeek ?? isoWeekdayFromBerlinDate(todayBerlin));
  const [isAllDay, setIsAllDay] = useState<boolean>(initial?.isAllDay ?? false);
  const [localStartTime, setLocalStartTime] = useState(initial?.localStartTime?.slice(0, 5) ?? "18:00");
  const [localEndTime, setLocalEndTime] = useState(initial?.localEndTime?.slice(0, 5) ?? "22:00");
  const [priorityLevel, setPriorityLevel] = useState<"HARD" | "PREFERRED">(
    initial?.priorityLevel ?? "PREFERRED",
  );
  const [reason, setReason] = useState(initial?.reason ?? "");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const changed = useDraftChanged([
    scheduleKind,
    startDate,
    endDate,
    dayOfWeek,
    isAllDay,
    localStartTime,
    localEndTime,
    priorityLevel,
    reason,
  ]);
  const { requestClose, confirmation } = useDraftClose(onClose, busy, () => changed);

  const clientError = (() => {
    if (!startDate) return null;
    if (!initial && startDate < todayBerlin) {
      return vi ? "Không thể đăng ký lịch bận cho ngày đã qua theo giờ Đức." : "Vergangene Daten nicht zulässig.";
    }
    if (endDate && endDate < startDate) {
      return vi ? "Ngày kết thúc không được trước ngày bắt đầu." : "Enddatum liegt vor Startdatum.";
    }
    if (!isAllDay && localStartTime && localEndTime && localEndTime <= localStartTime) {
      return vi ? "Giờ kết thúc bận phải sau giờ bắt đầu." : "Endzeit muss nach Beginn liegen.";
    }
    return null;
  })();

  const handleSubmit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError("");
    const validationErr = findFormValidationError(e.currentTarget, vi);
    if (validationErr) {
      setError(validationErr);
      return;
    }
    if (clientError) {
      setError(clientError);
      return;
    }
    if (reason.trim().length < 3) {
      setError(vi ? "Vui lòng nhập lý do rõ ràng (tối thiểu 3 ký tự)." : "Bitte Begründung (mind. 3 Zeichen) angeben.");
      return;
    }

    setBusy(true);
    try {
      const payload = {
        employeeId: selfEmployeeId,
        scheduleKind,
        startDate,
        endDate: scheduleKind === "ONE_TIME" ? endDate || startDate : endDate || null,
        dayOfWeek: scheduleKind === "RECURRING_WEEKDAY" ? dayOfWeek : null,
        isAllDay,
        localStartTime: isAllDay ? null : localStartTime,
        localEndTime: isAllDay ? null : localEndTime,
        priorityLevel,
        reason: reason.trim(),
      };
      if (initial) {
        await updateBusySchedule(initial.busyId, payload);
      } else {
        await createBusySchedule(payload);
      }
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
      title={
        initial
          ? vi
            ? "Cập nhật đăng ký lịch bận"
            : "Sperrzeit bearbeiten"
          : vi
            ? "Đăng ký lịch bận cá nhân"
            : "Neue Sperrzeit eintragen"
      }
      description={
        vi
          ? "Thông tin sẽ được gửi tới quản lý chi nhánh để cân đối phân công ca hợp lý."
          : "Wird der Restaurantleitung für die Dienstplanung angezeigt."
      }
      onClose={requestClose}
    >
      <form onSubmit={handleSubmit} noValidate>
        <div className="modal-body space-y-4">
          <ModalAlert tone="danger" message={error || clientError} onDismiss={() => setError("")} />
          <fieldset className="editor-body space-y-4" disabled={busy}>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <label>
                <span>{vi ? "Hình thức lặp *" : "Art der Sperrzeit *"}</span>
                <select
                  value={scheduleKind}
                  onChange={(e) => {
                    const next = e.target.value as "ONE_TIME" | "RECURRING_WEEKDAY";
                    setScheduleKind(next);
                    if (next === "RECURRING_WEEKDAY" && endDate === startDate) {
                      setEndDate("");
                    }
                  }}
                >
                  <option value="ONE_TIME">{vi ? "Một lần (ngày cụ thể / khoảng ngày)" : "Einmalig (Datum)"}</option>
                  <option value="RECURRING_WEEKDAY">{vi ? "Lặp định kỳ theo thứ hằng tuần" : "Wöchentlich wiederkehrend"}</option>
                </select>
              </label>

              <label>
                <span>{vi ? "Mức độ ưu tiên *" : "Priorität *"}</span>
                <select
                  value={priorityLevel}
                  onChange={(e) => setPriorityLevel(e.target.value as "HARD" | "PREFERRED")}
                >
                  <option value="PREFERRED">{vi ? "Ưu tiên tránh (linh hoạt nếu cần)" : "Präferenz (wenn möglich frei)"}</option>
                  <option value="HARD">{vi ? "Bắt buộc tránh (không thể đi làm)" : "Verbindlich (nicht verfügbar)"}</option>
                </select>
              </label>
            </div>

            {scheduleKind === "RECURRING_WEEKDAY" && (
              <label>
                <span>{vi ? "Thứ lặp lại hằng tuần *" : "Wochentag *"}</span>
                <select value={dayOfWeek} onChange={(e) => setDayOfWeek(Number(e.target.value))}>
                  {[1, 2, 3, 4, 5, 6, 7].map((d) => (
                    <option key={d} value={d}>
                      {(vi ? WEEKDAYS_VI : WEEKDAYS_DE)[d]}
                    </option>
                  ))}
                </select>
              </label>
            )}

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <label>
                <span>
                  {scheduleKind === "ONE_TIME"
                    ? vi
                      ? "Từ ngày *"
                      : "Von Datum *"
                    : vi
                      ? "Hiệu lực từ ngày *"
                      : "Gültig ab *"}
                </span>
                <input
                  type="date"
                  required
                  min={initial ? undefined : todayBerlin}
                  value={startDate}
                  onChange={(e) => {
                    setStartDate(e.target.value);
                    if (scheduleKind === "ONE_TIME" && (!endDate || endDate < e.target.value)) {
                      setEndDate(e.target.value);
                    }
                  }}
                />
              </label>

              <label>
                <span>
                  {scheduleKind === "ONE_TIME"
                    ? vi
                      ? "Đến ngày (để trống nếu chỉ 1 ngày)"
                      : "Bis Datum"
                    : vi
                      ? "Hiệu lực đến ngày (tùy chọn)"
                      : "Gültig bis (optional)"}
                </span>
                <input
                  type="date"
                  min={startDate || todayBerlin}
                  value={endDate}
                  onChange={(e) => setEndDate(e.target.value)}
                />
              </label>
            </div>

            <label className="check-row">
              <input
                type="checkbox"
                checked={isAllDay}
                onChange={(e) => setIsAllDay(e.target.checked)}
              />
              <span>{vi ? "Bận cả ngày (00:00 – 24:00)" : "Ganztägig nicht verfügbar (00:00 – 24:00)"}</span>
            </label>

            {!isAllDay && (
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <label>
                  <span>{vi ? "Từ giờ *" : "Von Uhrzeit *"}</span>
                  <input
                    type="time"
                    required
                    value={localStartTime}
                    onChange={(e) => setLocalStartTime(e.target.value)}
                  />
                </label>
                <label>
                  <span>{vi ? "Đến giờ *" : "Bis Uhrzeit *"}</span>
                  <input
                    type="time"
                    required
                    value={localEndTime}
                    onChange={(e) => setLocalEndTime(e.target.value)}
                  />
                </label>
              </div>
            )}

            <label>
              <span>{vi ? "Lý do cụ thể *" : "Begründung *"}</span>
              <textarea
                rows={3}
                required
                minLength={3}
                value={reason}
                onChange={(e) => setReason(e.target.value)}
                placeholder={
                  vi
                    ? "VD: Lịch học tối thứ 3 hàng tuần / Khám sức khỏe định kỳ..."
                    : "z. B. Vorlesung jeden Dienstagabend / Arzttermin..."
                }
              />
            </label>
          </fieldset>
        </div>
        <div className="modal-footer">
          <button type="button" onClick={requestClose} disabled={busy} className="ui-btn ui-btn-secondary">
            {t("ui.cancel")}
          </button>
          <button type="submit" disabled={busy || Boolean(clientError)} className="ui-btn ui-btn-primary">
            {busy ? t("ui.saving") : initial ? t("ui.save") : vi ? "Lưu lịch bận" : "Sperrzeit speichern"}
          </button>
        </div>
      </form>
      {confirmation}
    </Modal>
  );
}

export function TeamBusyPanel({
  items,
  loading,
  selfEmployeeId,
  canSignOffHardBusy,
  onChanged,
  onJumpToAddShift,
}: {
  items: EmployeeBusySchedule[];
  loading: boolean;
  selfEmployeeId?: number | null;
  canSignOffHardBusy: boolean;
  onChanged: () => void;
  onJumpToAddShift: () => void;
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();
  const [priorityFilter, setPriorityFilter] = useState("ALL");
  const [statusFilter, setStatusFilter] = useState("ALL");
  const [search, setSearch] = useState("");
  const [reviewingId, setReviewingId] = useState<number | null>(null);
  const [reviewDecision, setReviewDecision] = useState<"ACKNOWLEDGED" | "DECLINED">("ACKNOWLEDGED");
  const [reviewNote, setReviewNote] = useState("");
  const [busyId, setBusyId] = useState<number | null>(null);

  const filtered = items.filter((b) => {
    if (priorityFilter !== "ALL" && b.priorityLevel !== priorityFilter) return false;
    if (statusFilter !== "ALL" && b.reviewStatus !== statusFilter) return false;
    if (search.trim()) {
      const q = search.trim().toLowerCase();
      return (
        b.employeeName.toLowerCase().includes(q) ||
        b.employeeCode.toLowerCase().includes(q) ||
        b.reason.toLowerCase().includes(q)
      );
    }
    return true;
  });

  const handleReview = async (
    busyIdTarget: number,
    decision: "ACKNOWLEDGED" | "DECLINED",
    noteValue?: string,
  ) => {
    if (decision === "DECLINED" && (!noteValue || noteValue.trim().length < 5)) {
      notify(vi ? "Khi từ chối lịch bận, vui lòng nhập lý do tối thiểu 5 ký tự." : "Bitte Begründung (mind. 5 Zeichen) angeben.");
      return;
    }
    setBusyId(busyIdTarget);
    try {
      await reviewBusySchedule(busyIdTarget, decision, noteValue);
      setReviewingId(null);
      setReviewNote("");
      notify(
        decision === "ACKNOWLEDGED"
          ? vi
            ? "Đã ghi nhận lịch bận của nhân viên để xếp ca."
            : "Sperrzeit bestätigt."
          : vi
            ? "Đã phản hồi không thể đáp ứng lịch bận."
            : "Sperrzeit abgelehnt.",
      );
      onChanged();
    } catch (err) {
      notify((err as Error).message);
    } finally {
      setBusyId(null);
    }
  };

  return (
    <div className="space-y-4">
      <div className="ui-alert ui-alert-info text-xs">
        <ShieldAlert size={16} className="shrink-0 mt-0.5" />
        <span className="flex-1">
          {vi
            ? "Ràng buộc phân quyền: Quản lý chỉ xem và xem xét lịch bận của nhân sự thuộc chi nhánh mình phụ trách; không thể chỉnh sửa/xóa khai báo gốc của nhân viên hay tự duyệt cho chính mình. Riêng mức Bắt buộc tránh chỉ Quản lý nhân sự hoặc Quản trị hệ thống mới có quyền từ chối ngoại lệ."
            : "Rollenbeschränkung: Führungskräfte sehen nur ihren Standort und können eigene Einträge nicht selbst bestätigen. Verbindliche Sperrzeiten kann nur Personalverwaltung/Systemadministration ablehnen."}
        </span>
      </div>

      <FilterToolbar
        left={
          <>
            <input
              type="search"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder={vi ? "Tìm nhân viên hoặc lý do…" : "Mitarbeitende oder Grund suchen…"}
              className="ui-input"
            />
            <select
              value={priorityFilter}
              onChange={(e) => setPriorityFilter(e.target.value)}
              aria-label={vi ? "Lọc theo mức độ" : "Nach Priorität filtern"}
              className="ui-select"
            >
              <option value="ALL">{vi ? "Tất cả mức độ" : "Alle Prioritäten"}</option>
              <option value="HARD">{vi ? "Bắt buộc tránh" : "Verbindlich"}</option>
              <option value="PREFERRED">{vi ? "Ưu tiên tránh" : "Präferenz"}</option>
            </select>
            <select
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value)}
              aria-label={vi ? "Lọc theo trạng thái xem xét" : "Nach Status filtern"}
              className="ui-select"
            >
              <option value="ALL">{vi ? "Tất cả trạng thái" : "Alle Status"}</option>
              <option value="PENDING_REVIEW">{vi ? "Chờ xem xét" : "Ausstehend"}</option>
              <option value="ACKNOWLEDGED">{vi ? "Đã ghi nhận" : "Bestätigt"}</option>
              <option value="DECLINED">{vi ? "Không thể đáp ứng" : "Abgelehnt"}</option>
            </select>
          </>
        }
        right={
          <button type="button" onClick={onJumpToAddShift} className="ui-btn ui-btn-primary ui-btn-sm">
            <Plus size={14} />
            {vi ? "Xếp ca theo độ rảnh" : "Schicht mit Verfügbarkeit planen"}
          </button>
        }
      />

      {loading && items.length === 0 ? (
        <div className="ui-card py-8 text-center text-sm" style={{ color: "var(--muted)" }}>
          {vi ? "Đang tải danh sách lịch bận…" : "Lade Sperrzeiten…"}
        </div>
      ) : filtered.length === 0 ? (
        <div className="ui-card">
          <EmptyPanel
            icon={UserCheck}
            title={vi ? "Không có lịch bận nào trong chi nhánh" : "Keine Sperrzeiten in dieser Niederlassung"}
            description={
              vi
                ? "Tất cả nhân sự đang sẵn sàng nhận ca theo lịch chuẩn và điều kiện luật lao động."
                : "Alle Mitarbeitenden stehen im gewählten Zeitraum grundsätzlich zur Verfügung."
            }
          />
        </div>
      ) : (
        <div className="ui-table-card">
          <div className="ui-table-scroll">
            <table className="ui-table">
              <thead>
                <tr>
                  <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                  <th>{vi ? "Thời gian bận" : "Zeitraum"}</th>
                  <th>{vi ? "Khung giờ" : "Uhrzeit"}</th>
                  <th>{vi ? "Mức độ" : "Priorität"}</th>
                  <th>{vi ? "Lý do" : "Begründung"}</th>
                  <th>{vi ? "Trạng thái xem xét" : "Status"}</th>
                  <th>{vi ? "Thao tác xem xét" : "Prüfung"}</th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((item) => {
                  const isSelf = selfEmployeeId != null && item.employeeId === selfEmployeeId;
                  const canDecline = canSignOffHardBusy || item.priorityLevel !== "HARD";
                  const isReviewing = reviewingId === item.busyId;
                  const rowBusy = busyId === item.busyId;
                  return (
                    <tr key={item.busyId}>
                      <td>
                        <div className="font-semibold text-sm">{item.employeeName}</div>
                        <div className="text-xs font-mono" style={{ color: "var(--muted)" }}>
                          {item.employeeCode}
                          {isSelf ? ` · ${vi ? "Hồ sơ của bạn" : "Eigenes Profil"}` : ""}
                        </div>
                      </td>
                      <td className="text-xs font-medium">{formatBusyWhen(item, vi)}</td>
                      <td className="font-mono text-xs whitespace-nowrap">{formatBusyHours(item, vi)}</td>
                      <td>
                        <PriorityBadge level={item.priorityLevel} vi={vi} />
                      </td>
                      <td className="ui-cell-prose text-xs">{item.reason}</td>
                      <td>
                        <div className="space-y-1">
                          <ReviewStatusBadge status={item.reviewStatus} vi={vi} />
                          {item.reviewNote && (
                            <div className="text-xs ui-cell-prose" style={{ color: "var(--muted)" }}>
                              {item.reviewNote}
                            </div>
                          )}
                        </div>
                      </td>
                      <td>
                        {isSelf ? (
                          <StatusBadge tone="neutral">
                            {vi ? "Không thể tự duyệt" : "Keine Selbstprüfung"}
                          </StatusBadge>
                        ) : isReviewing ? (
                          <div className="space-y-2 min-w-[220px]">
                            <input
                              type="text"
                              value={reviewNote}
                              onChange={(e) => setReviewNote(e.target.value)}
                              placeholder={
                                reviewDecision === "DECLINED"
                                  ? vi
                                    ? "Bắt buộc nhập lý do (>=5 ký tự)..."
                                    : "Begründung Pflicht (mind. 5 Zeichen)..."
                                  : vi
                                    ? "Ghi chú thêm (tùy chọn)..."
                                    : "Notiz (optional)..."
                              }
                              className="ui-input w-full text-xs"
                            />
                            <div className="flex flex-wrap gap-1.5">
                              <button
                                type="button"
                                disabled={rowBusy}
                                onClick={() => void handleReview(item.busyId, reviewDecision, reviewNote)}
                                className={`ui-btn ui-btn-sm ${
                                  reviewDecision === "DECLINED" ? "ui-btn-danger" : "ui-btn-primary"
                                }`}
                              >
                                {reviewDecision === "DECLINED"
                                  ? vi
                                    ? "Xác nhận từ chối"
                                    : "Ablehnung senden"
                                  : vi
                                    ? "Xác nhận ghi nhận"
                                    : "Bestätigen"}
                              </button>
                              <button
                                type="button"
                                disabled={rowBusy}
                                onClick={() => {
                                  setReviewingId(null);
                                  setReviewNote("");
                                }}
                                className="ui-btn ui-btn-secondary ui-btn-sm"
                              >
                                {vi ? "Hủy" : "Abbrechen"}
                              </button>
                            </div>
                          </div>
                        ) : (
                          <div className="flex flex-wrap items-center gap-1.5">
                            <button
                              type="button"
                              disabled={rowBusy || item.reviewStatus === "ACKNOWLEDGED"}
                              onClick={() => void handleReview(item.busyId, "ACKNOWLEDGED")}
                              className="ui-btn ui-btn-secondary ui-btn-sm"
                            >
                              <CheckCircle2 size={13} />
                              {vi ? "Ghi nhận" : "Bestätigen"}
                            </button>
                            <button
                              type="button"
                              disabled={rowBusy || !canDecline}
                              title={
                                !canDecline
                                  ? vi
                                    ? "Chỉ Quản lý nhân sự hoặc Quản trị hệ thống được từ chối lịch bận mức Bắt buộc"
                                    : "Nur Personalverwaltung/Systemadministration darf verbindliche Sperrzeiten ablehnen"
                                  : undefined
                              }
                              onClick={() => {
                                setReviewingId(item.busyId);
                                setReviewDecision("DECLINED");
                                setReviewNote("");
                              }}
                              className="ui-btn ui-btn-danger ui-btn-sm"
                            >
                              <XCircle size={13} />
                              {vi ? "Không đáp ứng" : "Ablehnen"}
                            </button>
                          </div>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}

export function AvailabilityAdvisorPanel({
  branchId,
  startIso,
  endIso,
  selectedEmployeeId,
  excludeShiftId,
  onPickEmployee,
  allowPick = true,
}: {
  branchId: string;
  startIso: string | null;
  endIso: string | null;
  selectedEmployeeId: number | null;
  excludeShiftId?: number | null;
  onPickEmployee?: (empId: number) => void;
  allowPick?: boolean;
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const requestKey = branchId && startIso && endIso ? `${branchId}|${startIso}|${endIso}|${excludeShiftId ?? ""}` : "";
  const [state, setState] = useState<{ key: string; items: EmployeeAvailabilityItem[] }>({
    key: "",
    items: [],
  });

  useEffect(() => {
    if (!branchId || !startIso || !endIso) return;
    let active = true;
    const key = `${branchId}|${startIso}|${endIso}|${excludeShiftId ?? ""}`;
    checkEmployeeAvailability(branchId, startIso, endIso, excludeShiftId)
      .then((res) => {
        if (active) {
          setState({ key, items: Array.isArray(res) ? res : [] });
        }
      })
      .catch(() => {
        if (active) {
          setState({ key, items: [] });
        }
      });
    return () => {
      active = false;
    };
  }, [branchId, startIso, endIso, excludeShiftId]);

  const items = state.key === requestKey ? state.items : [];
  if (!requestKey || items.length === 0) return null;

  const selected = selectedEmployeeId ? items.find((i) => i.employeeId === selectedEmployeeId) : undefined;
  const availableList = items.filter((i) => i.availabilityStatus === "AVAILABLE");

  return (
    <div className="space-y-2">
      {selected && (
        <div
          role={selected.availabilityStatus === "BUSY_HARD" || selected.availabilityStatus === "SHIFT_CONFLICT" || selected.availabilityStatus === "LEAVE_OR_SICK" ? "alert" : undefined}
          className={`ui-alert text-xs ${
            selected.availabilityStatus === "AVAILABLE"
              ? "ui-alert-success"
              : selected.availabilityStatus === "BUSY_PREFERRED"
                ? "ui-alert-warn"
                : "ui-alert-danger"
          }`}
        >
          {selected.availabilityStatus === "AVAILABLE" ? (
            <UserCheck size={15} className="shrink-0 mt-0.5" />
          ) : (
            <AlertTriangle size={15} className="shrink-0 mt-0.5" />
          )}
          <div className="flex-1 space-y-1">
            <div className="font-bold">
              {vi ? selected.summaryVi : selected.summaryDe}
            </div>
            <div style={{ color: "inherit", opacity: 0.88 }}>
              {vi
                ? `Quỹ giờ đã xếp trong tuần: ${formatDurationMinutes(selected.scheduledMinutesInWeek)}`
                : `Bereits geplante Wochenstunden: ${formatDurationMinutes(selected.scheduledMinutesInWeek)}`}
            </div>
          </div>
        </div>
      )}

      {allowPick && onPickEmployee && availableList.length > 0 && (!selected || selected.availabilityStatus !== "AVAILABLE") && (
        <div className="ui-card space-y-2" style={{ padding: "0.65rem 0.85rem", background: "var(--surface-soft)" }}>
          <div className="text-xs font-bold flex items-center gap-1.5" style={{ color: "var(--muted)" }}>
            <Clock size={13} />
            {vi
              ? `Gợi ý nhân sự sẵn sàng trong khung giờ này (${availableList.length}/${items.length}):`
              : `Verfügbare Mitarbeitende für diesen Zeitraum (${availableList.length}/${items.length}):`}
          </div>
          <div className="flex flex-wrap gap-1.5">
            {availableList.slice(0, 6).map((emp) => (
              <button
                key={emp.employeeId}
                type="button"
                onClick={() => onPickEmployee(emp.employeeId)}
                className="ui-btn ui-btn-secondary ui-btn-sm"
              >
                {emp.employeeName} · {formatDurationMinutes(emp.scheduledMinutesInWeek)}
              </button>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
