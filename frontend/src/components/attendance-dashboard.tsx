import { useEffect, useState } from "react";
import {
  AlertTriangle,
  Building2,
  CheckCircle2,
  Clock,
  Coins,
  Filter,
  Moon,
  Sun,
  Users,
} from "lucide-react";
import {
  dateDE,
  getAttendanceDashboard,
  type AttendanceDashboardData,
  type Branch,
  type LegalEntity,
} from "../lib/api";
import { useI18n } from "../lib/i18n-data";
import { useNotice } from "../lib/notice";
import { berlinDate, formatDurationMinutes } from "../lib/work-time";
import {
  EmptyPanel,
  FilterToolbar,
  KpiCard,
  KpiStrip,
  PageHeroBar,
  StatusBadge,
} from "./ui/ops-primitives";

const eurFmt = (v: number | null | undefined, vi: boolean) =>
  new Intl.NumberFormat(vi ? "vi-VN" : "de-DE", {
    style: "currency",
    currency: "EUR",
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(Number(v ?? 0));

export function AttendanceDashboardView({
  entities,
  branches,
}: {
  entities: LegalEntity[];
  branches: Branch[];
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const setNotice = useNotice();

  const today = berlinDate();
  const [fromDate, setFromDate] = useState(`${today.slice(0, 7)}-01`);
  const [toDate, setToDate] = useState(today);
  const [entityId, setEntityId] = useState("");
  const [branchId, setBranchId] = useState("");
  const [data, setData] = useState<AttendanceDashboardData | null>(null);
  const [loading, setLoading] = useState(false);

  async function refresh() {
    setLoading(true);
    try {
      const next = await getAttendanceDashboard({
        fromDate,
        toDate,
        legalEntityId: entityId || undefined,
        branchId: branchId || undefined,
      });
      setData(next);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void refresh();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [fromDate, toDate, entityId, branchId]);

  const scopeBadgeText =
    data?.scopeRole === "EMPLOYEE"
      ? (vi ? "Phạm vi cá nhân" : "Eigene Stunden")
      : data?.scopeRole === "BRANCH_MANAGER"
        ? (vi ? "Phạm vi chi nhánh phụ trách" : "Filialleitung-Bereich")
        : (vi ? "Phạm vi toàn chuỗi được cấp" : "Gesamtkette (HR / Abrechnung)");

  return (
    <div className="ui-page">
      <PageHeroBar
        title={t("nav.attendanceDashboard")}
        subtitle={t("sub.attendanceDashboard")}
        actions={
          <StatusBadge tone={data?.readyForPayroll ? "success" : "warn"}>
            {data?.readyForPayroll
              ? (vi ? "Dữ liệu công sẵn sàng tính lương" : "Freigabe-bereit")
              : (vi ? "Còn công chưa duyệt / ngoại lệ mở" : "Offene Klärungen vorhanden")}
          </StatusBadge>
        }
      />

      <KpiStrip columns={4}>
        <KpiCard
          label={vi ? "Giờ công đã duyệt sạch" : "Geprüfte Arbeitszeit"}
          value={data ? formatDurationMinutes(data.totalApprovedMinutes) : "—"}
          hint={scopeBadgeText}
          icon={CheckCircle2}
          tone="success"
        />
        <KpiCard
          label={vi ? "Giờ chưa duyệt / Ngoại lệ" : "Offene Stunden / Ausnahmen"}
          value={data ? formatDurationMinutes(data.totalPendingUnapprovedMinutes) : "—"}
          hint={data ? `${data.totalExceptionTimesheets} ${vi ? "bảng công ngoại lệ" : "Ausnahmen"}` : ""}
          icon={AlertTriangle}
          tone={data && (data.totalPendingUnapprovedMinutes > 0 || data.totalOpenExceptions > 0) ? "warn" : "success"}
        />
        <KpiCard
          label={vi ? "Giờ phụ cấp Đêm / CN / Lễ" : "SFN-Stunden (Nacht/So/Fei)"}
          value={data ? formatDurationMinutes(data.totalNightMinutes + data.totalSundayMinutes + data.totalHolidayMinutes) : "—"}
          hint={
            data
              ? `${vi ? "Đêm" : "Nacht"}: ${formatDurationMinutes(data.totalNightMinutes)} · ${vi ? "CN" : "So"}: ${formatDurationMinutes(data.totalSundayMinutes)}`
              : ""
          }
          icon={Moon}
          tone="info"
        />
        <KpiCard
          label={vi ? "Tổng phụ cấp SFN ước tính" : "SFN-Zuschläge gesamt"}
          value={data ? eurFmt(data.totalAllowanceEur, vi) : "—"}
          hint={data ? `${dateDE(data.fromDate, lang)} — ${dateDE(data.toDate, lang)}` : ""}
          icon={Coins}
          tone="brand"
        />
      </KpiStrip>

      <div className="ui-card space-y-4">
        <FilterToolbar
          left={
            <>
              <input
                type="date"
                aria-label={vi ? "Từ ngày" : "Von"}
                value={fromDate}
                onChange={(e) => setFromDate(e.target.value)}
              />
              <input
                type="date"
                aria-label={vi ? "Đến ngày" : "Bis"}
                value={toDate}
                onChange={(e) => setToDate(e.target.value)}
              />
              {entities.length > 0 && data?.scopeRole === "HR_CHAIN" && (
                <select
                  aria-label={vi ? "Pháp nhân" : "Rechtseinheit"}
                  value={entityId}
                  onChange={(e) => {
                    setEntityId(e.target.value);
                    setBranchId("");
                  }}
                >
                  <option value="">{vi ? "Tất cả pháp nhân" : "Alle Rechtseinheiten"}</option>
                  {entities.map((ent) => (
                    <option key={ent.id} value={ent.id}>{ent.name}</option>
                  ))}
                </select>
              )}
              {branches.length > 0 && data?.scopeRole !== "EMPLOYEE" && (
                <select
                  aria-label={vi ? "Chi nhánh" : "Niederlassung"}
                  value={branchId}
                  onChange={(e) => setBranchId(e.target.value)}
                >
                  <option value="">{vi ? "Tất cả chi nhánh được cấp" : "Alle Standorte"}</option>
                  {branches
                    .filter((b) => !entityId || b.legalEntityId === entityId)
                    .map((b) => (
                      <option key={b.id} value={b.id}>{`${b.name} (${b.code})`}</option>
                    ))}
                </select>
              )}
              <button type="button" className="ui-btn ui-btn-secondary" disabled={loading} onClick={refresh}>
                <Filter size={14} />
                {vi ? "Cập nhật" : "Aktualisieren"}
              </button>
            </>
          }
        />

        {data && data.scopeRole !== "EMPLOYEE" && (
          <div className="space-y-2">
            <h3 className="flex items-center gap-2 text-sm font-semibold">
              <Building2 size={15} />
              {vi ? "Phân bổ giờ công theo chi nhánh" : "Standort-Zusammenfassung"}
            </h3>
            {data.branches.length > 0 ? (
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Chi nhánh" : "Niederlassung"}</th>
                      <th>{vi ? "Công đã duyệt" : "Freigegeben"}</th>
                      <th>{vi ? "Công chờ duyệt / Chưa sạch" : "Offene Stunden"}</th>
                      <th>{vi ? "Ngoại lệ mở" : "Offene Ausnahmen"}</th>
                      <th>{vi ? "Phụ cấp SFN" : "Zuschläge"}</th>
                      <th>{vi ? "Điều kiện chốt" : "Status"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.branches.map((b) => (
                      <tr key={b.branchId}>
                        <td><strong>{b.branchName}</strong></td>
                        <td>{formatDurationMinutes(b.approvedMinutes)}</td>
                        <td>{formatDurationMinutes(b.pendingUnapprovedMinutes)}</td>
                        <td>{b.openExceptionsCount}</td>
                        <td><strong>{eurFmt(b.allowanceTotalEur, vi)}</strong></td>
                        <td>
                          <StatusBadge tone={b.readyForPayroll ? "success" : "warn"}>
                            {b.readyForPayroll ? (vi ? "Đạt chuẩn" : "Bereit") : (vi ? "Còn ngoại lệ" : "Prüfung nötig")}
                          </StatusBadge>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            ) : (
              <EmptyPanel icon={Clock} title={vi ? "Chưa có dữ liệu công chi nhánh trong kỳ này" : "Keine Standortdaten"} />
            )}
          </div>
        )}

        <div className="space-y-2">
          <h3 className="flex items-center gap-2 text-sm font-semibold">
            <Users size={15} />
            {data?.scopeRole === "EMPLOYEE"
              ? (vi ? "Chi tiết giờ công & phụ cấp cá nhân" : "Meine Stunden- und Zuschlagsdetails")
              : (vi ? "Chi tiết giờ công & phụ cấp từng nhân sự" : "Mitarbeiterdetails")}
          </h3>
          {data && data.employees.length > 0 ? (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Chi nhánh" : "Standort"}</th>
                    <th>{vi ? "Công đã duyệt" : "Geprüft"}</th>
                    <th>{vi ? "Chưa duyệt / Ngoại lệ" : "Offen / Ausnahmen"}</th>
                    <th>
                      <span className="inline-flex items-center gap-1"><Moon size={12} /> {vi ? "Đêm" : "Nacht"}</span>
                    </th>
                    <th>
                      <span className="inline-flex items-center gap-1"><Sun size={12} /> {vi ? "CN & Lễ" : "So & Fei"}</span>
                    </th>
                    <th>{vi ? "Phụ cấp SFN" : "SFN-Betrag"}</th>
                  </tr>
                </thead>
                <tbody>
                  {data.employees.map((e) => (
                    <tr key={`${e.employeeId}-${e.branchId}`}>
                      <td>
                        <strong>{e.employeeName}</strong>
                        <div className="text-xs text-[var(--muted)]">{e.employeeCode}</div>
                      </td>
                      <td>{e.branchName}</td>
                      <td><strong>{formatDurationMinutes(e.approvedMinutes)}</strong></td>
                      <td>
                        <StatusBadge tone={e.pendingUnapprovedMinutes > 0 || e.exceptionTimesheetCount > 0 ? "warn" : "success"}>
                          {`${formatDurationMinutes(e.pendingUnapprovedMinutes)} (${e.exceptionTimesheetCount})`}
                        </StatusBadge>
                      </td>
                      <td>{formatDurationMinutes(e.nightMinutes)}</td>
                      <td>{formatDurationMinutes(e.sundayMinutes + e.holidayMinutes)}</td>
                      <td><strong>{eurFmt(e.allowanceTotalEur, vi)}</strong></td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          ) : (
            <EmptyPanel icon={Clock} title={vi ? "Không có bản ghi công trong khoảng thời gian đã chọn" : "Keine Zeitnachweise"} />
          )}
        </div>
      </div>
    </div>
  );
}
