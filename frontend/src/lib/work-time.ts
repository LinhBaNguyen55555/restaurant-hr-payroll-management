const zone = "Europe/Berlin";

const dateFormat = new Intl.DateTimeFormat("sv-SE", {
  timeZone: zone,
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
});

const timeFormat = new Intl.DateTimeFormat("de-DE", {
  timeZone: zone,
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});

export const berlinDate = (date: Date | string = new Date()) => dateFormat.format(new Date(date));
export const berlinTime = (date: Date | string) => timeFormat.format(new Date(date));
export const berlinHourMinuteInput = (iso: string | null | undefined) => (iso ? berlinTime(iso) : "");
export const nowTimestamp = () => Date.now();

export function formatDurationMinutes(minutes: number | null | undefined): string {
  const safe = Math.max(0, Math.round(minutes ?? 0));
  const h = Math.floor(safe / 60);
  const m = safe % 60;
  return `${h}h ${m.toString().padStart(2, "0")}m`;
}

export function addCalendarDays(date: string, days: number) {
  const utc = new Date(date + "T00:00:00Z");
  utc.setUTCDate(utc.getUTCDate() + days);
  return utc.toISOString().slice(0, 10);
}

export function getBerlinMonday(date: string = berlinDate()): string {
  const utc = new Date(date + "T12:00:00Z");
  const day = utc.getUTCDay();
  const diff = day === 0 ? -6 : 1 - day;
  return addCalendarDays(date, diff);
}

export function berlinInstant(date: string, time: string) {
  const wanted = date + "T" + time;
  const wallClock = Date.parse(wanted + ":00Z");
  // Try both German UTC offsets. Reject skipped and repeated wall-clock times.
  const candidates = [1, 2]
    .map((hours) => new Date(wallClock - hours * 3_600_000))
    .filter((value) => !Number.isNaN(value.getTime()) && berlinDate(value) + "T" + berlinTime(value) === wanted);
  if (candidates.length !== 1) {
    throw new Error("Europe/Berlin · " + wanted + " · DST time is missing or ambiguous.");
  }
  return candidates[0].toISOString();
}
