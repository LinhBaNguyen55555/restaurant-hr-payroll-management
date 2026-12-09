import { useEffect, useState } from "react";
import {
  ArrowRight,
  BarChart3,
  Building2,
  CalendarDays,
  CalendarCheck,
  ChefHat,
  Coins,
  FileCheck,
  Fingerprint,
  HeartPulse,
  Landmark,
  MapPin,
  ReceiptText,
  Send,
  Shield,
  UserCheck,
  Users,
  Wallet,
} from "lucide-react";
import type { Page } from "../App";
import {
  api,
  getMyPayslips,
  type AttendanceStatus,
  type MyPayslipRow,
  type Shift,
  type Workspace,
} from "../lib/api";
import { formatFaceProfileStatus } from "../lib/pwa";
import { useI18n } from "../lib/i18n-data";
import { workspaceKind } from "../lib/workspace-kind";
import {
  addCalendarDays,
  berlinDate,
  berlinInstant,
  berlinTime,
} from "../lib/work-time";
import { formatPosition } from "../lib/positions";
import { PwaInstallBanner } from "./pwa-clockin";

export function ShiftAgenda({
  shifts,
  data,
  team = false,
}: {
  shifts: Shift[];
  data: Pick<Workspace, "branches" | "selfPostings">;
  team?: boolean;
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const dayLabel = new Intl.DateTimeFormat(vi ? "vi-VN" : "de-DE", {
    weekday: "short",
    day: "2-digit",
    month: "2-digit",
    timeZone: "Europe/Berlin",
  });
  return (
    <div className={`shift-agenda-wrap ${team ? "has-status" : "no-status"}`}>
      <div className="shift-agenda-head" aria-hidden="true">
        <span>{vi ? "Thời gian" : "Zeitraum"}</span>
        <span>
          {team
            ? vi
              ? "Nhân sự & Địa điểm"
              : "Person & Ort"
            : vi
              ? "Ca làm & Địa điểm"
              : "Schicht & Ort"}
        </span>
        <span>{vi ? "Nghỉ giữa ca" : "Pause"}</span>
        {team && <span>{vi ? "Trạng thái" : "Status"}</span>}
      </div>
      <ul className="shift-agenda">
        {shifts.map((s) => {
          const location =
            data.branches.find((b) => b.id === s.branchId)?.name ??
            data.selfPostings?.find((a) => a.branchId === s.branchId)
              ?.branchName ??
            s.branchId;
          return (
            <li key={s.shiftId}>
              <div className="agenda-time">
                <small>{dayLabel.format(new Date(s.plannedStartUtc))}</small>
                <b>
                  {berlinTime(s.plannedStartUtc)} – {berlinTime(s.plannedEndUtc)}
                  {berlinDate(s.plannedStartUtc) !==
                    berlinDate(s.plannedEndUtc) && <sup> +1</sup>}
                </b>
              </div>
              <div className="agenda-identity">
                <strong className="ui-cell-prose">
                  {team
                    ? s.employeeName
                    : s.templateName || formatPosition(s.positionName, lang)}
                </strong>
                <small>
                  <MapPin size={13} />
                  <span>{location}</span>
                </small>
              </div>
              <span>
                {vi ? "Nghỉ" : "Pause"} {s.plannedBreakMinutes}{" "}
                {vi ? "phút" : "Min."}
              </span>
              {team && (
                <span
                  className={
                    s.status === "DRAFT" ? "agenda-draft" : "agenda-published"
                  }
                >
                  {s.status === "DRAFT"
                    ? vi
                      ? "Nháp"
                      : "Entwurf"
                    : vi
                      ? "Đã công bố"
                      : "Veröffentlicht"}
                </span>
              )}
            </li>
          );
        })}
      </ul>
    </div>
  );
}

type Navigate = (page: Page) => void;
export function WorkspaceActions({
  data,
  navigate,
}: {
  data: Workspace;
  navigate: Navigate;
}) {
  const { lang } = useI18n();
  const kind = workspaceKind(data);
  const items = {
    branches: {
      icon: Building2,
      vi: "Chi nhánh",
      de: "Niederlassungen",
      permission: "org.read",
    },
    workforce: {
      icon: UserCheck,
      vi: "Hồ sơ & Hợp đồng",
      de: "Personal & Verträge",
      permission: "workforce.read",
    },
    allowances: {
      icon: Coins,
      vi: "Phụ cấp SFN & Ngày lễ",
      de: "SFN-Zuschläge",
      permission: "allowance.read",
    },
    payroll: {
      icon: Wallet,
      vi: "Bảng lương gộp",
      de: "Bruttolohn & Bezüge",
      permission: "payroll.read",
    },
    tax: {
      icon: Landmark,
      vi: "Thuế lương Đức & PAP",
      de: "Lohnsteuer & ELStAM",
      permission: "payroll.read",
    },
    socialInsurance: {
      icon: HeartPulse,
      vi: "Bảo hiểm xã hội & Khấu trừ",
      de: "Sozialversicherung & Abzüge",
      permission: "payroll.read",
    },
    payslips: {
      icon: ReceiptText,
      vi: data.permissions.includes("payroll.read") ? "Lương ròng & Phiếu lương" : "Phiếu lương của tôi",
      de: data.permissions.includes("payroll.read") ? "Nettolohn & Entgeltbescheinigung" : "Meine Entgeltbescheinigungen",
      permission: "",
    },
    attendanceDashboard: {
      icon: BarChart3,
      vi: "Tổng hợp giờ công",
      de: "Arbeitszeitübersicht",
      permission: "",
    },
    payrollOps: {
      icon: Send,
      vi: "Chốt kỳ, SEPA & Khai báo",
      de: "Lohnabschluss & SEPA",
      permission: "payroll.read",
    },
    governance: {
      icon: Shield,
      vi: "Cấu hình & Kiểm toán",
      de: "Regelwerke & Revision",
      permission: "audit.read",
    },
    access: {
      icon: Users,
      vi: "Tài khoản & phân quyền",
      de: "Konten & Rollen",
      permission: "iam.read",
    },
    activity: {
      icon: FileCheck,
      vi: "Nhật ký hoạt động",
      de: "Aktivitätsprotokoll",
      permission: "audit.read",
    },
    scheduling: {
      icon: CalendarDays,
      vi: kind === "manager" ? "Xếp lịch ca" : "Lịch cá nhân",
      de: kind === "manager" ? "Dienstplan erstellen" : "Mein Dienstplan",
      permission: "schedule.read",
    },
    attendance: {
      icon: Fingerprint,
      vi: "Chấm công khuôn mặt & GPS",
      de: "Gesichts- & GPS-Stempeln",
      permission: "",
    },
    reconciliation: {
      icon: FileCheck,
      vi: "Duyệt giờ công",
      de: "Arbeitszeiten prüfen",
      permission: "schedule.write",
    },
    leave: {
      icon: CalendarCheck,
      vi: kind === "manager" || kind === "office" ? "Nghỉ phép & Nghỉ bù" : "Nghỉ phép của tôi",
      de: kind === "manager" || kind === "office" ? "Urlaub & Ausgleich" : "Mein Urlaub",
      permission: "",
    },
    security: {
      icon: Fingerprint,
      vi: "Bảo mật tài khoản",
      de: "Kontosicherheit",
      permission: "",
    },
  };
  let pages: (keyof typeof items)[];
  if (kind === "admin") pages = ["branches", "workforce", "access", "governance", "activity"];
  else if (kind === "manager")
    pages = ["scheduling", "attendanceDashboard", "reconciliation", "leave", "workforce"];
  else if (kind === "office")
    pages = ["workforce", "payroll", "payrollOps", "payslips", "governance", "tax", "allowances", "leave", "branches", "activity", "security"];
  else pages = ["attendance", "scheduling", "leave", "payslips", "attendanceDashboard", "security"];

  const visiblePages = pages
    .filter(
      (p) =>
        p === "leave"
          ? data.selfEmployeeId != null ||
            data.permissions.includes("workforce.write") ||
            data.permissions.includes("schedule.write")
          : p === "payslips"
            ? data.permissions.includes("payroll.read") || data.selfEmployeeId != null
            : p === "attendanceDashboard"
              ? data.selfEmployeeId != null ||
                data.permissions.includes("schedule.write") ||
                data.permissions.includes("biometric.read") ||
                data.permissions.includes("payroll.read")
              : !items[p].permission ||
                data.permissions.includes(items[p].permission),
    )
    .slice(0, 4);

  return (
    <nav
      className="workspace-actions"
      aria-label={lang === "vi" ? "Công việc thường dùng" : "Häufige Aufgaben"}
    >
      {visiblePages.map((p) => {
        const action = items[p];
        return (
          <button key={p} onClick={() => navigate(p)}>
            <action.icon size={20} />
            <b>{action[lang]}</b>
            <ArrowRight size={15} />
          </button>
        );
      })}
    </nav>
  );
}

export function DutyHome({
  data,
  branchId,
  onBranch,
  navigate,
  openWeek,
}: {
  data: Workspace;
  branchId: string;
  onBranch: (id: string) => void;
  navigate: Navigate;
  openWeek: (day: string) => void;
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const kind = workspaceKind(data);
  const team =
    kind === "manager" && data.permissions.includes("schedule.write");
  const canLoad =
    data.permissions.includes("schedule.read") &&
    (team ? !!branchId : data.selfEmployeeId != null);
  const [day, setDay] = useState(berlinDate);
  const [retry, setRetry] = useState(0);
  const requestKey = canLoad && day ? `${branchId}|${day}|${team}|${data.selfEmployeeId}|${retry}` : "";
  const [result, setResult] = useState<{
    key: string;
    shifts: Shift[];
    error?: string;
  } | null>(null);

  useEffect(() => {
    if (!requestKey) return;
    let current = true;
    const params = new URLSearchParams({
      start: berlinInstant(day, "00:00"),
      end: berlinInstant(addCalendarDays(day, team ? 1 : 7), "00:00"),
    });
    if (team) params.set("branchId", branchId);
    api<Shift[]>("/scheduling/shifts?" + params)
      .then((shifts) => {
        if (current)
          setResult({
            key: requestKey,
            shifts: team
              ? shifts
              : shifts.filter(
                  (s) =>
                    s.employeeId === data.selfEmployeeId &&
                    s.status === "PUBLISHED",
                ),
          });
      })
      .catch((e: Error) => {
        if (current) setResult({ key: requestKey, shifts: [], error: e.message });
      });
    return () => {
      current = false;
    };
  }, [requestKey, day, branchId, team, data.selfEmployeeId]);

  const activeResult = result && result.key === requestKey ? result : null;
  const shifts = activeResult?.shifts ?? [];
  const kitchens = [
    ...new Set(
      data.selfPostings
        ?.filter((p) => p.positionCode === "KITCHEN")
        .map((p) => p.branchName),
    ),
  ];
  return (
    <>
      {!team && data.selfEmployeeId != null && (
        <div className="personal-duty space-y-3">
          <PwaInstallBanner />
          <DutyClock key={data.selfEmployeeId} navigate={navigate} />
          {kind === "kitchen" && (
            <section className="kitchen-posting">
              <ChefHat size={24} aria-hidden="true" />
              <div>
                <h2>
                  {vi ? "Bếp được phân công hôm nay" : "Kücheneinsatz heute"}
                </h2>
                <p>{kitchens.join(" · ")}</p>
              </div>
            </section>
          )}
        </div>
      )}
      <section className="ops-panel duty-panel">
        <header className="ops-panel-heading">
          <h2>
            {team
              ? vi
                ? "Ca làm theo chi nhánh"
                : "Schichten je Niederlassung"
              : kind === "kitchen"
                ? vi
                  ? "Lịch trực của tôi tại bếp"
                  : "Meine Dienste in der Küche"
                : vi
                  ? "Lịch làm việc của tôi"
                  : "Meine Schichten"}
          </h2>
          {data.permissions.includes("schedule.read") && (
            <button className="ops-link" onClick={() => openWeek(day)}>
              {vi ? "Mở lịch tuần" : "Wochenplan öffnen"}{" "}
              <ArrowRight size={15} />
            </button>
          )}
        </header>
        <div className="duty-filters">
          {team && (
            <label>
              {vi ? "Chi nhánh" : "Niederlassung"}
              <select
                value={branchId}
                onChange={(e) => onBranch(e.target.value)}
              >
                {data.branches.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name}
                  </option>
                ))}
              </select>
            </label>
          )}
          <label>
            <span>
              {team
                ? vi
                  ? "Ngày làm việc"
                  : "Arbeitstag"
                : vi
                  ? "7 ngày từ "
                  : "7 Tage ab "}
            </span>
            <input
              type="date"
              value={day}
              onChange={(e) => {
                if (e.target.value) setDay(e.target.value);
              }}
            />
          </label>
        </div>
        {!canLoad ? (
          <p className="agenda-message">
            {team
              ? vi
                ? "Chưa có chi nhánh được phân công."
                : "Keine Niederlassung zugeordnet."
              : vi
                ? "Tài khoản cần có hồ sơ nhân viên và quyền xem lịch để hiển thị ca cá nhân."
                : "Für den persönlichen Dienstplan sind ein Mitarbeiterprofil und Lesezugriff erforderlich."}
          </p>
        ) : !activeResult ? (
          <p className="agenda-message" role="status">
            {vi ? "Đang tải lịch ca…" : "Dienstplan wird geladen…"}
          </p>
        ) : activeResult.error ? (
          <div className="agenda-message" role="alert">
            {activeResult.error}{" "}
            <button className="ops-link" onClick={() => setRetry((n) => n + 1)}>
              {vi ? "Thử lại" : "Erneut laden"}
            </button>
          </div>
        ) : shifts.length ? (
          <ShiftAgenda data={data} shifts={shifts} team={team} />
        ) : (
          <p className="agenda-message">
            {team
              ? vi
                ? "Chưa có ca tại chi nhánh trong ngày đã chọn."
                : "Für diesen Tag sind keine Schichten eingetragen."
              : vi
                ? "Bạn chưa có ca được công bố trong 7 ngày này."
                : "Für diese sieben Tage sind keine Dienste veröffentlicht."}
          </p>
        )}
      </section>
      {!team && data.selfEmployeeId != null && <MyPayslipsCard />}
    </>
  );
}

function MyPayslipsCard() {
  const vi = useI18n().lang === "vi";
  const [rows, setRows] = useState<MyPayslipRow[]>([]);
  useEffect(() => {
    let active = true;
    getMyPayslips()
      .then((res) => {
        if (active) setRows(res);
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, []);
  const latest = rows[0];
  return (
    <section className="ops-panel mt-3">
      <header className="ops-panel-heading">
        <h2>{vi ? "Thu nhập & phiếu lương của tôi" : "Meine Entgeltübersicht"}</h2>
        {latest && (
          <span className="text-xs font-medium text-[var(--muted)]">
            {`${latest.periodCode} · ${latest.items.length} ${vi ? "khoản mục" : "Positionen"}`}
          </span>
        )}
      </header>
      {!latest ? (
        <p className="agenda-message">
          {vi ? "Chưa có kỳ lương nào được chốt hoặc tính cho bạn." : "Noch keine Entgeltabrechnung vorhanden."}
        </p>
      ) : (
        <div className="grid gap-3 sm:grid-cols-3 text-sm">
          <div className="rounded-lg border border-[var(--border)] bg-[var(--surface-soft)] p-3">
            <div className="text-xs text-[var(--muted)]">{vi ? "Tổng thu nhập gộp (Gross)" : "Brutto gesamt"}</div>
            <strong className="text-base">{`${Number(latest.grossPayEur ?? 0).toFixed(2)} €`}</strong>
          </div>
          <div className="rounded-lg border border-[var(--border)] bg-[var(--surface-soft)] p-3">
            <div className="text-xs text-[var(--muted)]">{vi ? "Thuế TNCN tạm tính" : "Steuern"}</div>
            <strong className="text-base">{`${Number(latest.incomeTaxEur ?? 0).toFixed(2)} €`}</strong>
          </div>
          <div className="rounded-lg border border-[var(--border)] bg-[var(--surface-soft)] p-3">
            <div className="text-xs text-[var(--muted)]">{vi ? "Còn lại sau thuế" : "Nach Steuern"}</div>
            <strong className="text-base">{`${Number(latest.netPayEur ?? 0).toFixed(2)} €`}</strong>
          </div>
        </div>
      )}
    </section>
  );
}

function DutyClock({ navigate }: { navigate: Navigate }) {
  const vi = useI18n().lang === "vi";
  const [status, setStatus] = useState<AttendanceStatus | null>(null);
  const [error, setError] = useState("");
  useEffect(() => {
    let current = true;
    api<AttendanceStatus>("/attendance/status")
      .then((s) => {
        if (current) setStatus(s);
      })
      .catch((e: Error) => {
        if (current) setError(e.message);
      });
    return () => {
      current = false;
    };
  }, []);
  const state = !status
    ? vi
      ? "Đang tải…"
      : "Wird geladen…"
    : status.isOnBreak
      ? vi
        ? "Đang nghỉ giữa ca"
        : "In der Pause"
      : status.isCheckedIn
        ? vi
          ? "Đang trong ca"
          : "Im Dienst"
        : vi
          ? "Chưa vào ca"
          : "Nicht eingestempelt";
  return (
    <section className="duty-clock">
      <div>
        <h2>{vi ? "Chấm công khuôn mặt & GPS" : "Gesichts- & GPS-Zeiterfassung"}</h2>
        <p role="status">
          {error || state}
          {status?.actualStartUtc && (
            <> · {berlinTime(status.actualStartUtc)}</>
          )}
          {status?.geofenceTarget && (
            <> · {status.geofenceTarget.branchName} ({status.geofenceTarget.radiusMeters}m)</>
          )}
          {status?.faceProfileStatus && (
            <> · {vi ? "Khuôn mặt" : "Gesicht"}: {formatFaceProfileStatus(status.faceProfileStatus, vi)}</>
          )}
        </p>
      </div>
      <button onClick={() => navigate("attendance")}>
        {vi ? "Chấm công ngay (khuôn mặt & GPS)" : "Jetzt stempeln"}
      </button>
    </section>
  );
}
