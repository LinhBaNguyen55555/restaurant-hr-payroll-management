import type { EmployeeBusySchedule } from "./api";
import { berlinDate, berlinTime } from "./work-time";

export const WEEKDAYS_VI: Record<number, string> = {
  1: "Thứ 2",
  2: "Thứ 3",
  3: "Thứ 4",
  4: "Thứ 5",
  5: "Thứ 6",
  6: "Thứ 7",
  7: "Chủ nhật",
};

export const WEEKDAYS_DE: Record<number, string> = {
  1: "Montag",
  2: "Dienstag",
  3: "Mittwoch",
  4: "Donnerstag",
  5: "Freitag",
  6: "Samstag",
  7: "Sonntag",
};

export function formatDateDisplay(isoDate: string | null | undefined): string {
  if (!isoDate || isoDate.length < 10) return "—";
  const [y, m, d] = isoDate.slice(0, 10).split("-");
  return `${d}.${m}.${y}`;
}

export function formatBusyWhen(b: EmployeeBusySchedule, vi: boolean): string {
  if (b.scheduleKind === "RECURRING_WEEKDAY" && b.dayOfWeek != null) {
    const dayLabel = (vi ? WEEKDAYS_VI : WEEKDAYS_DE)[b.dayOfWeek] ?? `#${b.dayOfWeek}`;
    const span = b.endDate
      ? `${formatDateDisplay(b.startDate)} – ${formatDateDisplay(b.endDate)}`
      : vi
        ? `Từ ${formatDateDisplay(b.startDate)}`
        : `Ab ${formatDateDisplay(b.startDate)}`;
    return `${vi ? "Hằng tuần" : "Jeden"} ${dayLabel} (${span})`;
  }
  if (b.endDate && b.endDate !== b.startDate) {
    return `${formatDateDisplay(b.startDate)} – ${formatDateDisplay(b.endDate)}`;
  }
  return formatDateDisplay(b.startDate);
}

export function formatBusyHours(b: EmployeeBusySchedule, vi: boolean): string {
  if (b.isAllDay) return vi ? "Cả ngày" : "Ganztägig";
  return `${b.localStartTime?.slice(0, 5) ?? "—"} – ${b.localEndTime?.slice(0, 5) ?? "—"}`;
}

export function isoWeekdayFromBerlinDate(isoDate: string): number {
  const dt = new Date(`${isoDate}T12:00:00Z`);
  const u = dt.getUTCDay();
  return u === 0 ? 7 : u;
}

function timeMinutes(hhmm: string | null | undefined, isEnd = false): number {
  if (!hhmm) return isEnd ? 1440 : 0;
  const [h, m] = hhmm.slice(0, 5).split(":").map(Number);
  if (Number.isNaN(h) || Number.isNaN(m)) return isEnd ? 1440 : 0;
  if (isEnd && h === 23 && m === 59) return 1440;
  return h * 60 + m;
}

export function busyAppliesOnDate(b: EmployeeBusySchedule, isoDate: string): boolean {
  if (b.status !== "ACTIVE" || b.reviewStatus === "DECLINED") return false;
  if (isoDate < b.startDate) return false;
  if (b.endDate && isoDate > b.endDate) return false;
  if (b.scheduleKind === "RECURRING_WEEKDAY") {
    return b.dayOfWeek === isoWeekdayFromBerlinDate(isoDate);
  }
  return true;
}

export function findBusyOverlapForWindow(
  busyList: EmployeeBusySchedule[],
  employeeId: number | null,
  plannedStartUtc: string,
  plannedEndUtc: string,
): EmployeeBusySchedule[] {
  if (!employeeId || busyList.length === 0) return [];
  const startDay = berlinDate(plannedStartUtc);
  const endDayRaw = berlinDate(plannedEndUtc);
  const endTimeStr = berlinTime(plannedEndUtc);
  const startMin = timeMinutes(berlinTime(plannedStartUtc), false);
  const overnight = endDayRaw > startDay;
  const hits: EmployeeBusySchedule[] = [];

  for (const b of busyList) {
    if (b.employeeId !== employeeId) continue;
    const busyStartMin = b.isAllDay ? 0 : timeMinutes(b.localStartTime, false);
    const busyEndMin = b.isAllDay ? 1440 : timeMinutes(b.localEndTime, true);

    const hitStartDay =
      busyAppliesOnDate(b, startDay) &&
      startMin < busyEndMin &&
      busyStartMin < (overnight ? 1440 : timeMinutes(endTimeStr, true));

    const hitEndDay =
      overnight &&
      endTimeStr > "00:00" &&
      busyAppliesOnDate(b, endDayRaw) &&
      0 < busyEndMin &&
      busyStartMin < timeMinutes(endTimeStr, true);

    if (hitStartDay || hitEndDay) hits.push(b);
  }
  return hits;
}
