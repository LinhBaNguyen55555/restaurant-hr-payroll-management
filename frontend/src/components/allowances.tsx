import { useEffect, useState } from "react";
import {
  AlertTriangle,
  Calculator,
  Calendar,
  Coins,
  Euro,
  Lock,
  ShieldCheck,
  Sparkles,
  Sun,
} from "lucide-react";
import {
  calculateTimesheetAllowance,
  getBranchAllowanceSummary,
  getPublicHolidays,
  type Branch,
  type BranchAllowanceSummary,
  type PublicHoliday,
  type TimesheetAllowanceBreakdown,
} from "../lib/api";
import { addCalendarDays, berlinDate } from "../lib/work-time";
import { useI18n } from "../lib/i18n-data";
import { useNotice } from "../lib/notice";
import { Modal } from "./experience";
import {
  EmptyPanel,
  FilterToolbar,
  KpiCard,
  KpiStrip,
  PageHeroBar,
  SegmentedTabs,
  StatusBadge,
} from "./ui/ops-primitives";

const GERMAN_STATES: Array<{ code: string; name: string }> = [
  { code: "BW", name: "Baden-Württemberg" },
  { code: "BY", name: "Bayern" },
  { code: "BE", name: "Berlin" },
  { code: "BB", name: "Brandenburg" },
  { code: "HB", name: "Bremen" },
  { code: "HH", name: "Hamburg" },
  { code: "HE", name: "Hessen" },
  { code: "MV", name: "Mecklenburg-Vorpommern" },
  { code: "NI", name: "Niedersachsen" },
  { code: "NW", name: "Nordrhein-Westfalen" },
  { code: "RP", name: "Rheinland-Pfalz" },
  { code: "SL", name: "Saarland" },
  { code: "SN", name: "Sachsen" },
  { code: "ST", name: "Sachsen-Anhalt" },
  { code: "SH", name: "Schleswig-Holstein" },
  { code: "TH", name: "Thüringen" },
];

import {
  type AllowancePolicy,
  type AllowanceRateConfig,
  type LegalEntity,
  getAllowancePolicies,
  saveAllowancePolicy,
} from "../lib/api";

const DEFAULT_POLICY_RATES: AllowanceRateConfig[] = [
  { allowanceCode: "NIGHT", paymentPercent: 25, stackingGroup: "NIGHT", stackingBehavior: "STACKABLE" },
  { allowanceCode: "DEEP_NIGHT", paymentPercent: 40, stackingGroup: "NIGHT", stackingBehavior: "STACKABLE" },
  { allowanceCode: "SUNDAY", paymentPercent: 50, stackingGroup: "SUNDAY_HOLIDAY", stackingBehavior: "MAX_PRIORITY" },
  { allowanceCode: "HOLIDAY", paymentPercent: 125, stackingGroup: "SUNDAY_HOLIDAY", stackingBehavior: "MAX_PRIORITY" },
  { allowanceCode: "SPECIAL_HOLIDAY", paymentPercent: 150, stackingGroup: "SUNDAY_HOLIDAY", stackingBehavior: "MAX_PRIORITY" },
];

export function AllowancesView({
  branches,
  entities = [],
  canManagePolicy = false,
}: {
  branches: Branch[];
  entities?: LegalEntity[];
  canManagePolicy?: boolean;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();
  const [activeTab, setActiveTab] = useState<"summary" | "holidays" | "policies">("summary");
  const entityOptions = entities.length > 0
    ? entities.map((e) => ({ id: e.id, name: e.name, code: e.code }))
    : Array.from(
        new Map(branches.map((b) => [b.legalEntityId, { id: b.legalEntityId, name: b.legalEntityId, code: b.legalEntityId }])).values(),
      );
  const [policyEntityId, setPolicyEntityId] = useState(() => entityOptions[0]?.id ?? "");
  const [policyState, setPolicyState] = useState<{ key: string; list: AllowancePolicy[] }>({ key: "", list: [] });
  const [policyTick, setPolicyTick] = useState(0);
  const [policyBusy, setPolicyBusy] = useState(false);
  const [policyCode, setPolicyCode] = useState("SFN_DE_HOSPITALITY");
  const [policyValidFrom, setPolicyValidFrom] = useState(() => new Intl.DateTimeFormat("en-CA", { timeZone: "Europe/Berlin" }).format(new Date()));
  const [policyValidTo, setPolicyValidTo] = useState("");
  const [stackingMode, setStackingMode] = useState<"ADDITIVE" | "PRIORITY_MAX">("PRIORITY_MAX");
  const [referenceDocument, setReferenceDocument] = useState("DEHOGA Manteltarif / § 3b EStG");
  const [policyDesc, setPolicyDesc] = useState("");
  const [policyRates, setPolicyRates] = useState<AllowanceRateConfig[]>(() => DEFAULT_POLICY_RATES.map((r) => ({ ...r })));

  const effectivePolicyEntityId = entityOptions.some((e) => e.id === policyEntityId) ? policyEntityId : (entityOptions[0]?.id ?? "");
  const policyQueryKey = activeTab === "policies" ? `${effectivePolicyEntityId}|${policyTick}` : "";
  const policies = policyState.list;
  const policiesLoading = Boolean(policyQueryKey) && policyState.key !== policyQueryKey;

  useEffect(() => {
    if (!policyQueryKey) return;
    let active = true;
    getAllowancePolicies(effectivePolicyEntityId || undefined)
      .then((list) => {
        if (active) setPolicyState({ key: policyQueryKey, list });
      })
      .catch((e) => {
        if (active) {
          setPolicyState((prev) => ({ ...prev, key: policyQueryKey }));
          notify((e as Error).message);
        }
      });
    return () => {
      active = false;
    };
  }, [policyQueryKey, effectivePolicyEntityId, notify]);

  const handleSavePolicy = async (e: { preventDefault: () => void }) => {
    e.preventDefault();
    if (!effectivePolicyEntityId) {
      notify(vi ? "Vui lòng chọn pháp nhân." : "Bitte eine Rechtseinheit wählen.");
      return;
    }
    setPolicyBusy(true);
    try {
      await saveAllowancePolicy({
        legalEntityId: effectivePolicyEntityId,
        policyCode: policyCode.trim() || "SFN_DE_HOSPITALITY",
        validFrom: policyValidFrom,
        validTo: policyValidTo.trim() ? policyValidTo.trim() : null,
        stackingMode,
        referenceDocument: referenceDocument.trim() || undefined,
        description: policyDesc.trim() || undefined,
        rates: policyRates,
      });
      notify(vi ? "Đã lưu phiên bản chính sách phụ cấp mới." : "Neue Zuschlagsrichtlinie gespeichert.");
      setPolicyDesc("");
      setPolicyTick((n) => n + 1);
    } catch (err) {
      notify((err as Error).message);
    } finally {
      setPolicyBusy(false);
    }
  };
  const [selectedBranchId, setSelectedBranchId] = useState(branches[0]?.id ?? "");
  const [fromDate, setFromDate] = useState(() => addCalendarDays(berlinDate(), -30));
  const [toDate, setToDate] = useState(berlinDate);
  const [holidayStateOverride, setHolidayStateOverride] = useState<string>("");
  const [holidayYear, setHolidayYear] = useState(() => Number(berlinDate().slice(0, 4)));

  const [summary, setSummary] = useState<BranchAllowanceSummary | null>(null);
  const [holidays, setHolidays] = useState<PublicHoliday[]>([]);
  const [loading, setLoading] = useState(false);
  const [holidaysLoading, setHolidaysLoading] = useState(false);
  const [calcBusyId, setCalcBusyId] = useState<number | null>(null);
  const [selectedBreakdown, setSelectedBreakdown] = useState<TimesheetAllowanceBreakdown | null>(null);
  const [refreshTick, setRefreshTick] = useState(0);

  const activeBranch = branches.find((b) => b.id === selectedBranchId) ?? branches[0] ?? null;
  const activeBranchId = activeBranch?.id ?? "";
  const activeHolidayState = holidayStateOverride || activeBranch?.stateCode || "BW";

  useEffect(() => {
    if (!activeBranchId) return;
    let active = true;

    getBranchAllowanceSummary(activeBranchId, fromDate, toDate)
      .then((sumRes) => {
        if (active) setSummary(sumRes);
      })
      .catch((err) => {
        if (active) notify((err as Error).message);
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, [activeBranchId, fromDate, toDate, refreshTick, notify]);

  useEffect(() => {
    if (!activeHolidayState) return;
    let active = true;
    getPublicHolidays(undefined, holidayYear, activeHolidayState)
      .then((list) => {
        if (active) setHolidays(list);
      })
      .catch((err) => {
        if (active) notify((err as Error).message);
      })
      .finally(() => {
        if (active) setHolidaysLoading(false);
      });

    return () => {
      active = false;
    };
  }, [activeHolidayState, holidayYear, notify]);

  const handleCalculate = async (timesheetId: number) => {
    setCalcBusyId(timesheetId);
    try {
      const updated = await calculateTimesheetAllowance(timesheetId);
      setSelectedBreakdown(updated);
      setRefreshTick((n) => n + 1);
      notify(vi ? "Đã tính toán và lưu kết quả SFN." : "SFN-Zuschläge erfolgreich berechnet.");
    } catch (e) {
      notify((e as Error).message);
    } finally {
      setCalcBusyId(null);
    }
  };

  return (
    <div className="ui-page allowances-page">
      <PageHeroBar
        actions={
          <StatusBadge tone="brand" icon={ShieldCheck}>
            {vi ? "Chính sách: Đêm 25%/40% · CN 50% · Lễ 100%" : "Sätze: Nacht 25%/40% · So 50% · Feiertag 100%"}
          </StatusBadge>
        }
      />

      <SegmentedTabs
        ariaLabel={vi ? "Phân hệ phụ cấp" : "Zuschläge"}
        value={activeTab}
        onChange={setActiveTab}
        tabs={[
          {
            id: "summary",
            label: vi ? "Tổng hợp & Tính SFN" : "SFN-Übersicht & Berechnung",
            icon: Calculator,
            badge: summary?.totalTimesheetsCount,
          },
          {
            id: "holidays",
            label: vi ? "Lịch ngày lễ 16 Bang" : "Feiertagskalender (16 Länder)",
            icon: Sun,
            badge: holidays.length,
          },
          {
            id: "policies",
            label: vi ? "Chính sách & Xếp chồng" : "Richtlinien & Kumulierung",
            icon: ShieldCheck,
            badge: policies.length > 0 ? policies.length : undefined,
          },
        ]}
      />

      {activeTab === "summary" && (
        <>
          <FilterToolbar
            left={
              <>
                <label className="text-xs font-semibold flex items-center gap-2">
                  <span style={{ color: "var(--muted)" }}>{vi ? "Chi nhánh" : "Niederlassung"}</span>
                  <select
                    value={activeBranchId}
                    onChange={(e) => {
                      setLoading(true);
                      setSelectedBranchId(e.target.value);
                      setHolidayStateOverride("");
                    }}
                    className="ui-select"
                  >
                    {branches.map((b) => (
                      <option key={b.id} value={b.id}>
                        {b.name} ({b.stateCode})
                      </option>
                    ))}
                  </select>
                </label>
                <label className="text-xs font-semibold flex items-center gap-2">
                  <span style={{ color: "var(--muted)" }}>{vi ? "Từ ngày" : "Von"}</span>
                  <input
                    type="date"
                    value={fromDate}
                    max={toDate}
                    onChange={(e) => {
                      if (e.target.value) {
                        setLoading(true);
                        setFromDate(e.target.value);
                      }
                    }}
                    className="ui-input"
                  />
                </label>
                <label className="text-xs font-semibold flex items-center gap-2">
                  <span style={{ color: "var(--muted)" }}>{vi ? "Đến ngày" : "Bis"}</span>
                  <input
                    type="date"
                    value={toDate}
                    min={fromDate}
                    onChange={(e) => {
                      if (e.target.value) {
                        setLoading(true);
                        setToDate(e.target.value);
                      }
                    }}
                    className="ui-input"
                  />
                </label>
              </>
            }
            right={
              <button
                type="button"
                onClick={() => {
                  setLoading(true);
                  setRefreshTick((n) => n + 1);
                }}
                className="ui-btn ui-btn-secondary ui-btn-sm"
              >
                <Calculator size={14} />
                {t("ui.reload", "Neu laden")}
              </button>
            }
          />

          <KpiStrip columns={4}>
            <KpiCard
              label={vi ? "Tổng phụ cấp SFN" : "Gesamtzuschläge (Brutto)"}
              value={`${(summary?.totalPaidAllowancesEur ?? 0).toFixed(2)} €`}
              hint={vi ? `${summary?.totalTimesheetsCount ?? 0} bảng công` : `${summary?.totalTimesheetsCount ?? 0} Nachweise`}
              icon={Euro}
              tone="brand"
            />
            <KpiCard
              label={vi ? "Miễn thuế (§3b EStG)" : "Steuerfrei (§ 3b EStG)"}
              value={`${(summary?.totalTaxExemptEur ?? 0).toFixed(2)} €`}
              hint={vi ? "Tối đa 50 €/h cơ sở" : "Basislohn-Cap 50 €/h"}
              icon={Sparkles}
              tone="success"
            />
            <KpiCard
              label={vi ? "Chịu thuế TNCN" : "Steuerpflichtig"}
              value={`${(summary?.totalTaxableEur ?? 0).toFixed(2)} €`}
              hint={vi ? "Phần vượt định mức" : "Über § 3b-Grenze"}
              icon={Coins}
              tone="warn"
            />
            <KpiCard
              label={vi ? "Miễn BHXH (§1 SvEV)" : "SV-frei (§ 1 SvEV)"}
              value={`${(summary?.totalSvExemptEur ?? 0).toFixed(2)} €`}
              hint={vi ? "Tối đa 25 €/h cơ sở" : "Basislohn-Cap 25 €/h"}
              icon={ShieldCheck}
              tone="info"
            />
          </KpiStrip>

          <div className="ui-table-card">
            <div className="px-5 py-3.5 border-b flex items-center justify-between gap-2" style={{ borderColor: "var(--line)" }}>
              <h3 className="font-bold text-sm flex items-center gap-2">
                <Calculator size={16} style={{ color: "var(--ops-accent)" }} />
                {vi ? "Bảng công đủ điều kiện tính phụ cấp SFN" : "Zuschlagspflichtige Stundennachweise"}
              </h3>
              {loading && (
                <span className="text-xs" style={{ color: "var(--muted)" }}>
                  {vi ? "Đang tải…" : "Wird geladen…"}
                </span>
              )}
            </div>
            <div className="ui-table-scroll">
              <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Ngày & Giờ làm" : "Datum & Zeit"}</th>
                    <th>{vi ? "Trả SFN" : "Brutto SFN"}</th>
                    <th>{vi ? "Miễn / Chịu thuế" : "Steuerfrei / -pfl."}</th>
                    <th>{vi ? "Miễn BH (§1 SvEV)" : "SV-frei"}</th>
                    <th scope="col">{t("ui.actions", "Aktionen")}</th>
                  </tr>
                </thead>
                <tbody>
                  {!summary || summary.timesheets.length === 0 ? (
                    <tr>
                      <td colSpan={6} className="text-center py-10" style={{ color: "var(--muted)" }}>
                        {vi
                          ? "Không có bảng công đã duyệt trong khoảng thời gian đã chọn."
                          : "Keine genehmigten Nachweise im gewählten Zeitraum."}
                      </td>
                    </tr>
                  ) : (
                    summary.timesheets.map((ts) => (
                      <tr
                        key={ts.timesheetId}
                        onClick={() => !ts.calculationIssue && setSelectedBreakdown(ts)}
                        className={!ts.calculationIssue ? "ui-row-clickable" : ""}
                      >
                        <td>
                          <div className="font-semibold">{ts.employeeName}</div>
                          <div className="text-xs font-mono" style={{ color: "var(--muted)" }}>{ts.employeeCode}</div>
                        </td>
                        <td>
                          <div className="font-semibold font-mono text-xs">{ts.workDate}</div>
                          <div className="text-xs tabular-nums" style={{ color: "var(--muted)" }}>
                            {(ts.workedMinutes / 60).toFixed(1)}h · {ts.baseWageEur.toFixed(2)} €/h
                          </div>
                        </td>
                        <td className="font-bold tabular-nums">{ts.totalPaidAmountEur.toFixed(2)} €</td>
                        <td className="tabular-nums text-xs">
                          <div className="font-semibold" style={{ color: "var(--ops-accent)" }}>
                            {ts.totalTaxExemptAmountEur.toFixed(2)} € {vi ? "miễn" : "frei"}
                          </div>
                          {ts.totalTaxableAmountEur > 0 && (
                            <div style={{ color: "var(--ops-warn)" }}>
                              {ts.totalTaxableAmountEur.toFixed(2)} € {vi ? "chịu" : "pfl."}
                            </div>
                          )}
                        </td>
                        <td className="font-semibold tabular-nums" style={{ color: "var(--ops-info)" }}>
                          {ts.totalSvExemptAmountEur.toFixed(2)} €
                        </td>
                        <td>
                          <div className="inline-flex items-center justify-end gap-2">
                            {ts.calculationIssue && (
                              <StatusBadge tone="danger" icon={AlertTriangle}>
                                {vi ? "Cần xử lý" : "Hinweis"}
                              </StatusBadge>
                            )}
                            {ts.locked ? (
                              <StatusBadge tone="neutral" icon={Lock}>
                                {vi ? "Đã chốt" : "Gesperrt"}
                              </StatusBadge>
                            ) : (
                              <button
                                type="button"
                                disabled={calcBusyId === ts.timesheetId}
                                onClick={(e) => {
                                  e.stopPropagation();
                                  void handleCalculate(ts.timesheetId);
                                }}
                                className="ui-btn ui-btn-secondary ui-btn-sm"
                                title={ts.calculationIssue || undefined}
                              >
                                {calcBusyId === ts.timesheetId ? "…" : (vi ? "Tính lại SFN" : "Berechnen")}
                              </button>
                            )}
                          </div>
                          {ts.calculationIssue && (
                            <div className="text-[11px] mt-1 ui-cell-prose" style={{ color: "var(--ops-danger)" }}>
                              {ts.calculationIssue}
                            </div>
                          )}
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </>
      )}

      {activeTab === "holidays" && (
        <>
          <div className="ui-alert ui-alert-info text-xs mb-3">
            {vi
              ? "Quy tắc AC12: Phụ cấp ngày lễ chỉ được tính dựa trên ngày lễ đã xác minh của tiểu bang gắn với Địa điểm làm việc (WorkLocation.stateCode / mặc định theo Chi nhánh). Nếu thiếu dữ liệu ngày lễ năm tương ứng, hệ thống chặn tính tự động (409 CONFLICT)."
              : "AC12: Feiertagszuschläge werden strikt anhand des Bundeslands des Arbeitsorts (WorkLocation.stateCode) ermittelt und bei fehlendem verifiziertem Kalender blockiert (409 CONFLICT)."}
          </div>
          <FilterToolbar
            left={
              <>
                <label className="text-xs font-semibold flex items-center gap-2">
                  <span style={{ color: "var(--muted)" }}>{vi ? "Tiểu bang" : "Bundesland"}</span>
                  <select
                    aria-label={vi ? "Chọn tiểu bang Đức" : "Bundesland wählen"}
                    value={activeHolidayState}
                    onChange={(e) => {
                      setHolidaysLoading(true);
                      setHolidayStateOverride(e.target.value);
                    }}
                    className="ui-select"
                  >
                    {GERMAN_STATES.map((s) => (
                      <option key={s.code} value={s.code}>
                        {s.code} — {s.name}
                      </option>
                    ))}
                  </select>
                </label>
                <label className="text-xs font-semibold flex items-center gap-2">
                  <span style={{ color: "var(--muted)" }}>{vi ? "Năm" : "Jahr"}</span>
                  <select
                    aria-label={vi ? "Chọn năm ngày lễ" : "Jahr wählen"}
                    value={holidayYear}
                    onChange={(e) => {
                      setHolidaysLoading(true);
                      setHolidayYear(Number(e.target.value));
                    }}
                    className="ui-select"
                  >
                    {[2025, 2026, 2027, 2028].map((y) => (
                      <option key={y} value={y}>
                        {y}
                      </option>
                    ))}
                  </select>
                </label>
              </>
            }
            right={
              <div className="flex items-center gap-2">
                {holidaysLoading && (
                  <span className="text-xs" style={{ color: "var(--muted)" }}>
                    {vi ? "Đang tải…" : "Wird geladen…"}
                  </span>
                )}
                <StatusBadge tone="warn">
                  {activeHolidayState} · {holidayYear} ({holidays.length})
                </StatusBadge>
              </div>
            }
          />

          {holidays.length === 0 ? (
            <EmptyPanel
              icon={Calendar}
              title={vi ? "Chưa có dữ liệu ngày lễ" : "Keine Feiertage gefunden"}
            />
          ) : (
            <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-3">
              {holidays.map((h) => (
                <div key={h.holidayId} className="ui-card flex items-center justify-between gap-3">
                  <div>
                    <div className="font-semibold text-sm">
                      {vi ? h.holidayNameVi || h.holidayNameDe : h.holidayNameDe}
                    </div>
                    {vi && h.holidayNameVi && h.holidayNameVi !== h.holidayNameDe && (
                      <div className="text-xs mt-0.5" style={{ color: "var(--muted)" }}>
                        {h.holidayNameDe}
                      </div>
                    )}
                    <div className="text-[11px] font-mono mt-1" style={{ color: "var(--muted)" }}>
                      {h.holidayCode} · {h.stateCode}
                    </div>
                  </div>
                  <StatusBadge tone="brand" className="font-mono">
                    {h.holidayDate}
                  </StatusBadge>
                </div>
              ))}
            </div>
          )}
        </>
      )}

      {activeTab === "policies" && (
        <div className="space-y-4">
          <div className="ui-alert ui-alert-info text-xs">
            {vi
              ? "Nguyên tắc § 3b EStG & § 1 SvEV: Miễn thuế tối đa 50 €/giờ cơ sở và miễn BHXH tối đa 25 €/giờ cơ sở luôn được tách độc lập khỏi chính sách trả phụ cấp hợp đồng. Chế độ PRIORITY_MAX chọn mức % Chủ nhật/Lễ cao nhất trong khung giờ giao nhau và cộng phần đêm hợp lệ; ADDITIVE cộng gộp toàn bộ."
              : "§ 3b EStG (50 €/h Cap) und § 1 SvEV (25 €/h Cap) bleiben stets unabhängig. Im Modus PRIORITY_MAX gilt bei Überschneidung von Sonntag und Feiertag der höchste Satz plus gültige Nachtzuschläge; ADDITIVE addiert alle Sätze."}
          </div>

          <FilterToolbar
            left={
              <label className="text-xs font-semibold flex items-center gap-2">
                <span style={{ color: "var(--muted)" }}>{vi ? "Pháp nhân" : "Rechtseinheit"}</span>
                <select
                  aria-label={vi ? "Chọn pháp nhân cho chính sách phụ cấp" : "Rechtseinheit wählen"}
                  value={effectivePolicyEntityId}
                  onChange={(e) => setPolicyEntityId(e.target.value)}
                  className="ui-select"
                >
                  {entityOptions.map((ent) => (
                    <option key={ent.id} value={ent.id}>
                      {ent.name} ({ent.code})
                    </option>
                  ))}
                </select>
              </label>
            }
          />

          <div className="ui-table-card">
            <div className="px-5 py-3.5 border-b flex items-center justify-between gap-2" style={{ borderColor: "var(--line)" }}>
              <h3 className="font-bold text-sm flex items-center gap-2">
                <ShieldCheck size={16} style={{ color: "var(--ops-accent)" }} />
                {vi ? "Các phiên bản chính sách phụ cấp (AC14)" : "Versionierte Zuschlagsrichtlinien (AC14)"}
              </h3>
              {policiesLoading && (
                <span className="text-xs" style={{ color: "var(--muted)" }}>
                  {vi ? "Đang tải…" : "Wird geladen…"}
                </span>
              )}
            </div>
            <div className="ui-table-scroll">
              <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Mã & Phiên bản" : "Code & Version"}</th>
                    <th>{vi ? "Hiệu lực" : "Gültigkeit"}</th>
                    <th>{vi ? "Chế độ xếp chồng" : "Kumulierung"}</th>
                    <th>{vi ? "Tham chiếu & Mô tả" : "Referenz & Beschreibung"}</th>
                    <th>{vi ? "Biểu mức %" : "Sätze"}</th>
                    <th>{vi ? "Phê duyệt" : "Status"}</th>
                  </tr>
                </thead>
                <tbody>
                  {policies.length === 0 ? (
                    <tr>
                      <td colSpan={6} className="text-center py-8" style={{ color: "var(--muted)" }}>
                        {vi
                          ? "Chưa có chính sách tùy biến cho pháp nhân này (hệ thống đang áp dụng chuẩn § 3b EStG / PRIORITY_MAX mặc định)."
                          : "Keine benutzerdefinierte Richtlinie vorhanden (Standard: § 3b EStG / PRIORITY_MAX)."}
                      </td>
                    </tr>
                  ) : (
                    policies.map((p) => (
                      <tr key={p.policyId}>
                        <td>
                          <div className="font-mono font-bold text-xs whitespace-nowrap">{p.policyCode}</div>
                          <div className="text-xs" style={{ color: "var(--muted)" }}>v{p.versionNumber}</div>
                        </td>
                        <td className="font-mono text-xs tabular-nums whitespace-nowrap">
                          {p.validFrom} → {p.validTo || "∞"}
                        </td>
                        <td>
                          <StatusBadge tone={p.stackingMode === "PRIORITY_MAX" ? "info" : "warn"}>
                            {p.stackingMode}
                          </StatusBadge>
                        </td>
                        <td className="ui-cell-prose text-xs">
                          <div className="font-semibold">{p.referenceDocument}</div>
                          {p.description && <div style={{ color: "var(--muted)" }}>{p.description}</div>}
                        </td>
                        <td className="text-xs">
                          <div className="flex flex-wrap gap-1 justify-center">
                            {p.rates.map((r) => (
                              <span
                                key={`${p.policyId}-${r.allowanceCode}`}
                                className="px-1.5 py-0.5 rounded border font-mono text-[11px]"
                                style={{ borderColor: "var(--line)" }}
                              >
                                {r.allowanceCode}: {r.paymentPercent}%
                              </span>
                            ))}
                          </div>
                        </td>
                        <td>
                          <StatusBadge tone={p.approvalStatus === "APPROVED" ? "success" : "warn"}>
                            {p.approvalStatus}
                          </StatusBadge>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </div>

          {canManagePolicy && (
            <form onSubmit={handleSavePolicy} className="ui-card space-y-4">
              <h3 className="font-bold text-sm">
                {vi ? "Ban hành phiên bản chính sách mới" : "Neue Richtlinienversion anlegen"}
              </h3>
              <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
                <div>
                  <label className="ui-field-label">{vi ? "Mã chính sách" : "Richtlinien-Code"}</label>
                  <input
                    value={policyCode}
                    onChange={(e) => setPolicyCode(e.target.value)}
                    required
                    className="ui-input w-full"
                  />
                </div>
                <div>
                  <label className="ui-field-label">{vi ? "Hiệu lực từ" : "Gültig ab"}</label>
                  <input
                    type="date"
                    value={policyValidFrom}
                    onChange={(e) => setPolicyValidFrom(e.target.value)}
                    required
                    className="ui-input w-full"
                  />
                </div>
                <div>
                  <label className="ui-field-label">{vi ? "Hết hạn (tùy chọn)" : "Gültig bis (optional)"}</label>
                  <input
                    type="date"
                    value={policyValidTo}
                    onChange={(e) => setPolicyValidTo(e.target.value)}
                    className="ui-input w-full"
                  />
                </div>
                <div>
                  <label className="ui-field-label">{vi ? "Chế độ xếp chồng" : "Kumulierungsmodus"}</label>
                  <select
                    aria-label={vi ? "Chế độ xếp chồng" : "Kumulierungsmodus"}
                    value={stackingMode}
                    onChange={(e) => setStackingMode(e.target.value as "ADDITIVE" | "PRIORITY_MAX")}
                    className="ui-select w-full"
                  >
                    <option value="PRIORITY_MAX">PRIORITY_MAX ({vi ? "Cao nhất CN/Lễ + Đêm" : "Höchstsatz + Nacht"})</option>
                    <option value="ADDITIVE">ADDITIVE ({vi ? "Cộng dồn toàn bộ" : "Alle additiv"})</option>
                  </select>
                </div>
                <div>
                  <label className="ui-field-label">{vi ? "Tài liệu căn cứ" : "Referenzdokument"}</label>
                  <input
                    value={referenceDocument}
                    onChange={(e) => setReferenceDocument(e.target.value)}
                    className="ui-input w-full"
                  />
                </div>
                <div>
                  <label className="ui-field-label">{vi ? "Ghi chú phiên bản" : "Beschreibung"}</label>
                  <input
                    value={policyDesc}
                    onChange={(e) => setPolicyDesc(e.target.value)}
                    placeholder={vi ? "Lý do cập nhật..." : "Änderungsgrund..."}
                    className="ui-input w-full"
                  />
                </div>
              </div>

              <div className="ui-table-scroll">
                <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Loại phụ cấp" : "Zuschlagsart"}</th>
                      <th>{vi ? "Tỷ lệ trả (%)" : "Satz (%)"}</th>
                      <th>{vi ? "Nhóm xếp chồng" : "Gruppe"}</th>
                      <th>{vi ? "Hành vi" : "Verhalten"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {policyRates.map((rate, idx) => (
                      <tr key={rate.allowanceCode}>
                        <td className="font-mono text-xs font-bold">{rate.allowanceCode}</td>
                        <td>
                          <input
                            type="number"
                            min={0}
                            max={200}
                            step={5}
                            value={rate.paymentPercent}
                            onChange={(e) => {
                              const next = Number(e.target.value || 0);
                              setPolicyRates((prev) =>
                                prev.map((r, i) => (i === idx ? { ...r, paymentPercent: next } : r)),
                              );
                            }}
                            className="ui-input w-24 text-center"
                          />
                        </td>
                        <td className="font-mono text-xs">{rate.stackingGroup}</td>
                        <td>
                          <select
                            value={rate.stackingBehavior || "STACKABLE"}
                            onChange={(e) => {
                              const val = e.target.value;
                              setPolicyRates((prev) =>
                                prev.map((r, i) => (i === idx ? { ...r, stackingBehavior: val } : r)),
                              );
                            }}
                            className="ui-select"
                          >
                            <option value="MAX_PRIORITY">MAX_PRIORITY</option>
                            <option value="STACKABLE">STACKABLE</option>
                          </select>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              <div className="flex justify-end">
                <button type="submit" disabled={policyBusy} className="ui-btn ui-btn-primary">
                  {policyBusy
                    ? (vi ? "Đang lưu..." : "Speichert...")
                    : (vi ? "Lưu & ban hành phiên bản" : "Richtlinienversion speichern")}
                </button>
              </div>
            </form>
          )}
        </div>
      )}

      {selectedBreakdown && (
        <Modal
          open
          xl
          title={vi ? `Chi tiết phân đoạn SFN — ${selectedBreakdown.employeeName}` : `SFN-Segmente — ${selectedBreakdown.employeeName}`}
          description={`${selectedBreakdown.workDate} · ${(selectedBreakdown.workedMinutes / 60).toFixed(2)}h · ${vi ? "Đơn giá cơ sở" : "Grundlohn"}: ${selectedBreakdown.baseWageEur.toFixed(2)} €/h`}
          onClose={() => setSelectedBreakdown(null)}
        >
          <div className="modal-body space-y-4">
            <KpiStrip columns={4}>
              <KpiCard label={vi ? "Tổng phụ cấp" : "Ausgezahlt"} value={`${selectedBreakdown.totalPaidAmountEur.toFixed(2)} €`} />
              <KpiCard label={vi ? "Miễn thuế §3b" : "Steuerfrei"} value={`${selectedBreakdown.totalTaxExemptAmountEur.toFixed(2)} €`} tone="success" />
              <KpiCard label={vi ? "Chịu thuế" : "Steuerpfl."} value={`${selectedBreakdown.totalTaxableAmountEur.toFixed(2)} €`} tone="warn" />
              <KpiCard label={vi ? "Miễn BH SvEV" : "SV-frei"} value={`${selectedBreakdown.totalSvExemptAmountEur.toFixed(2)} €`} tone="info" />
            </KpiStrip>

            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Khung giờ (Berlin)" : "Zeitraum"}</th>
                      <th>{vi ? "Loại phân đoạn" : "Segment"}</th>
                      <th>{vi ? "Phút" : "Min."}</th>
                      <th>%</th>
                      <th>{vi ? "Chi trả" : "Brutto"}</th>
                      <th>{vi ? "Miễn thuế" : "St.-frei"}</th>
                      <th>{vi ? "Miễn BH" : "SV-frei"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {selectedBreakdown.segments.map((seg, idx) => (
                      <tr key={seg.segmentId ?? idx}>
                        <td className="font-mono text-xs">
                          {seg.segmentStartBerlin.slice(11, 16)} – {seg.segmentEndBerlin.slice(11, 16)}
                        </td>
                        <td>
                          <StatusBadge tone={seg.isHoliday || seg.isSpecialDay ? "warn" : seg.isSunday ? "violet" : "info"}>
                            {seg.segmentType}
                          </StatusBadge>
                        </td>
                        <td className="tabular-nums">{seg.payableMinutes}</td>
                        <td className="tabular-nums font-semibold">{seg.payableRatePercent}%</td>
                        <td className="tabular-nums font-bold">{seg.paidAmountEur.toFixed(2)} €</td>
                        <td className="tabular-nums" style={{ color: "var(--ops-accent)" }}>{seg.taxExemptAmountEur.toFixed(2)} €</td>
                        <td className="tabular-nums" style={{ color: "var(--ops-info)" }}>{seg.socialInsuranceExemptAmountEur.toFixed(2)} €</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          </div>
          <div className="modal-footer">
            <button type="button" onClick={() => setSelectedBreakdown(null)} className="ui-btn ui-btn-secondary">
              {t("ui.close", "Schließen")}
            </button>
          </div>
        </Modal>
      )}
    </div>
  );
}
