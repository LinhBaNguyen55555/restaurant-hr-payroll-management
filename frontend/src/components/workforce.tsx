import { useState, useEffect, type FormEvent } from "react";
import { useDraftChanged, useDraftClose } from "../lib/draft-close";
import { findFormValidationError } from "../lib/form-validation";
import {
  Users,
  UserPlus,
  Upload,
  Search,
  Building,
  ShieldAlert,
  Euro,
  Briefcase,
  FileText,
  ChevronRight,
  CheckCircle2,
  XCircle,
  AlertTriangle,
  Plus,
  Trash2,
} from "lucide-react";
import {
  api,
  addContractRevision,
  deleteContract,
  addWageRevision,
  addWorkRestriction,
  type Branch,
  type EmployeeDto,
  type EmployeeDetailDto,
  type PositionItem,
  type ImportResult,
} from "../lib/api";
import { formatPosition } from "../lib/positions";
import { berlinDate } from "../lib/work-time";
import { useI18n } from "../lib/i18n-data";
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

const STATUS_BADGES: Record<string, { vi: string; de: string; tone: "success" | "warn" | "danger" | "neutral" }> = {
  ACTIVE: { vi: "Đang làm việc", de: "Aktiv", tone: "success" },
  ON_LEAVE: { vi: "Nghỉ dài hạn", de: "Beurlaubt", tone: "warn" },
  TERMINATED: { vi: "Đã nghỉ việc", de: "Ausgeschieden", tone: "danger" },
};

const CONTRACT_LABELS: Record<string, { vi: string; de: string }> = {
  UNLIMITED: { vi: "Không xác định thời hạn", de: "Unbefristet" },
  FIXED_TERM: { vi: "Có thời hạn", de: "Befristet" },
  PROBATION: { vi: "Thử việc", de: "Probezeit" },
  MINIJOB: { vi: "Minijob", de: "Minijob" },
};

const RESTRICTION_LABELS: Record<string, { vi: string; de: string }> = {
  YOUTH_PROTECTION: { vi: "Bảo vệ vị thành niên", de: "Jugendarbeitsschutz" },
  MATERNITY_PROTECTION: { vi: "Bảo vệ thai sản", de: "Mutterschutz" },
  MEDICAL_LIMIT: { vi: "Hạn chế y tế / Giờ làm", de: "Gesundheitliche Einschränkung" },
};

const APPROVAL_BADGES: Record<string, { vi: string; de: string }> = {
  APPROVED: { vi: "Đã duyệt", de: "Genehmigt" },
  PENDING: { vi: "Chờ duyệt", de: "Ausstehend" },
  REJECTED: { vi: "Từ chối", de: "Abgelehnt" },
};

export function WorkforceView({
  branches,
  canEdit,
  onChanged,
}: {
  branches: Branch[];
  canEdit: boolean;
  onChanged?: () => Promise<void> | void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();
  const [employees, setEmployees] = useState<EmployeeDto[]>([]);
  const [positions, setPositions] = useState<PositionItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [searchTerm, setSearchTerm] = useState("");
  const [selectedBranch, setSelectedBranch] = useState<string>("");
  const [selectedStatus, setSelectedStatus] = useState<string>("ACTIVE");
  const [refreshTick, setRefreshTick] = useState(0);

  const [selectedEmployee, setSelectedEmployee] = useState<EmployeeDetailDto | null>(null);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [activeTab, setActiveTab] = useState<"profile" | "contracts" | "wages" | "restrictions">("profile");

  const [showAddModal, setShowAddModal] = useState(false);
  const [showImportModal, setShowImportModal] = useState(false);

  const triggerReload = async () => {
    setRefreshTick((n) => n + 1);
    await onChanged?.();
  };

  useEffect(() => {
    let active = true;
    api<PositionItem[]>("/workforce/positions")
      .then((res) => {
        if (active) setPositions(res);
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    let active = true;
    const params = new URLSearchParams();
    if (selectedBranch) params.set("branchId", selectedBranch);
    if (searchTerm.trim()) params.set("search", searchTerm.trim());
    params.set("status", selectedStatus);

    api<EmployeeDto[]>(`/workforce/employees?${params.toString()}`)
      .then((res) => {
        if (active) setEmployees(res);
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
  }, [selectedBranch, selectedStatus, searchTerm, refreshTick, notify]);

  const openDetail = async (id: number, tab: "profile" | "contracts" | "wages" | "restrictions" = "profile") => {
    if (!canEdit) return;
    setLoadingDetail(true);
    try {
      const detail = await api<EmployeeDetailDto>(`/workforce/employees/${id}`);
      setSelectedEmployee(detail);
      setActiveTab(tab);
    } catch (e) {
      notify((e as Error).message);
    } finally {
      setLoadingDetail(false);
    }
  };

  const refreshDetail = async (id: number) => {
    const detail = await api<EmployeeDetailDto>(`/workforce/employees/${id}`);
    setSelectedEmployee(detail);
    await triggerReload();
  };

  const minijobCount = employees.filter((e) => e.contractType === "MINIJOB").length;
  const protectedCount = employees.filter((e) => e.activeRestrictions && e.activeRestrictions.length > 0).length;
  const activeCount = employees.filter((e) => e.employmentStatus === "ACTIVE").length;

  const RESTRICTION_SHORT: Record<string, { vi: string; de: string }> = {
    YOUTH_PROTECTION: { vi: "Vị thành niên", de: "JArbSchG" },
    MATERNITY_PROTECTION: { vi: "Thai sản", de: "MuSchG" },
    MEDICAL_LIMIT: { vi: "Y tế", de: "Medizinisch" },
  };

  const summarizeRestriction = (raw: string) => {
    const low = raw.toLowerCase();
    if (low.includes("muschg") || low.includes("thai")) return vi ? "Thai sản (MuSchG)" : "MuSchG";
    if (low.includes("jarb") || low.includes("niên") || low.includes("jugend")) return vi ? "Vị thành niên (JArbSchG)" : "JArbSchG";
    if (low.includes("medical") || low.includes("y tế") || low.includes("gesund")) return vi ? "Y tế" : "Medizinisch";
    const key = RESTRICTION_SHORT[raw]?.[lang];
    if (key) return key;
    return raw.length > 26 ? `${raw.slice(0, 24)}…` : raw;
  };

  return (
    <div className="ui-page workforce-page">
      {canEdit && (
        <PageHeroBar
          actions={
            <>
              <button
                type="button"
                onClick={() => setShowImportModal(true)}
                className="ui-btn ui-btn-secondary"
              >
                <Upload size={15} />
                {t("wf.import_csv", "CSV-Import")}
              </button>
              <button
                type="button"
                onClick={() => setShowAddModal(true)}
                className="ui-btn ui-btn-primary"
              >
                <UserPlus size={15} />
                {t("wf.add_employee", "Mitarbeiter anlegen")}
              </button>
            </>
          }
        />
      )}

      <KpiStrip columns={4}>
        <KpiCard
          label={t("wf.total_employees", "Gesamtbelegschaft")}
          value={employees.length}
          icon={Users}
          tone="brand"
        />
        <KpiCard
          label={t("wf.active_employees", "Aktiv beschäftigt")}
          value={activeCount}
          icon={CheckCircle2}
          tone="success"
        />
        <KpiCard
          label={t("wf.minijob_count", "Minijobber")}
          value={canEdit ? minijobCount : "—"}
          hint={canEdit ? (vi ? "Trần 603 €/tháng" : "Grenze 603 €/Monat") : (vi ? "Chỉ HR/Admin xem" : "Vertraulich")}
          icon={Briefcase}
          tone="info"
        />
        <KpiCard
          label={t("wf.protected_count", "Besondere Schutzfälle")}
          value={protectedCount}
          icon={ShieldAlert}
          tone={protectedCount > 0 ? "warn" : "neutral"}
        />
      </KpiStrip>

      <FilterToolbar
        left={
          <>
            <div className="relative flex items-center">
              <Search size={15} className="absolute left-3 pointer-events-none" style={{ color: "var(--muted)" }} />
              <input
                type="search"
                value={searchTerm}
                onChange={(e) => setSearchTerm(e.target.value)}
                placeholder={vi ? "Tìm theo tên, mã NV, email…" : "Name, Nr. oder E-Mail suchen…"}
                aria-label={t("ui.search", "Suchen …")}
                className="ui-input pl-9 w-64 max-w-full"
              />
            </div>

            <select
              value={selectedBranch}
              onChange={(e) => setSelectedBranch(e.target.value)}
              aria-label={t("wf.branch", "Stammniederlassung")}
              className="ui-select"
            >
              <option value="">{vi ? "Tất cả chi nhánh" : "Alle Niederlassungen"}</option>
              {branches.map((b) => (
                <option key={b.id} value={b.id}>
                  {b.name}
                </option>
              ))}
            </select>

            <select
              value={selectedStatus}
              onChange={(e) => setSelectedStatus(e.target.value)}
              aria-label={t("wf.status", "Status")}
              className="ui-select"
            >
              <option value="ACTIVE">{t("ui.active", "Aktiv")}</option>
              <option value="ON_LEAVE">{vi ? "Nghỉ dài hạn" : "Beurlaubt"}</option>
              <option value="TERMINATED">{vi ? "Đã nghỉ việc" : "Ausgeschieden"}</option>
              <option value="ALL">{t("ui.filter_all", "Alle")}</option>
            </select>
          </>
        }
        right={
          <span className="text-xs font-medium" style={{ color: "var(--muted)" }}>
            {vi ? `${employees.length} hồ sơ hiển thị` : `${employees.length} Datensätze`}
          </span>
        }
      />

      <div className="ui-table-card">
        <div className="ui-table-scroll">
          <table className="ui-table">
            <thead>
              <tr>
                <th>{t("wf.name", "Name")}</th>
                <th>{t("wf.position", "Position")} · {t("wf.branch", "Standort")}</th>
                <th>{t("wf.contract", "Vertragsart")}</th>
                <th>{t("wf.wage", "Vergütung")}</th>
                <th>{t("wf.status", "Status")} & {t("wf.restrictions", "Schutz")}</th>
                {canEdit && <th className="w-10" aria-label={t("ui.details", "Details")} />}
              </tr>
            </thead>
            <tbody>
              {loading && employees.length === 0 ? (
                <tr>
                  <td colSpan={canEdit ? 6 : 5} className="text-center py-10" style={{ color: "var(--muted)" }}>
                    {vi ? "Đang tải danh sách nhân sự…" : "Personaldaten werden geladen…"}
                  </td>
                </tr>
              ) : employees.length === 0 ? (
                <tr>
                  <td colSpan={canEdit ? 6 : 5} className="text-center py-10" style={{ color: "var(--muted)" }}>
                    {vi ? "Chưa tìm thấy hồ sơ nhân sự phù hợp." : "Keine passenden Mitarbeitenden gefunden."}
                  </td>
                </tr>
              ) : (
                employees.map((emp) => {
                  const st = STATUS_BADGES[emp.employmentStatus] ?? { vi: emp.employmentStatus, de: emp.employmentStatus, tone: "neutral" as const };
                  return (
                    <tr
                      key={emp.employeeId}
                      onClick={() => canEdit && void openDetail(emp.employeeId)}
                      className={canEdit ? "ui-row-clickable" : ""}
                    >
                      <td>
                        {canEdit ? (
                          <button
                            type="button"
                            className="font-semibold hover:underline"
                            onClick={(ev) => {
                              ev.stopPropagation();
                              void openDetail(emp.employeeId);
                            }}
                          >
                            <div className="flex items-center gap-1.5 flex-wrap">
                              <span>{emp.displayName}</span>
                              <span className="font-mono text-xs font-normal" style={{ color: "var(--muted)" }}>{emp.employeeCode}</span>
                            </div>
                            {emp.email && (
                              <div className="text-xs font-normal" style={{ color: "var(--muted)" }}>
                                {emp.email}
                              </div>
                            )}
                          </button>
                        ) : (
                          <div>
                            <div className="flex items-center gap-1.5 flex-wrap font-semibold">
                              <span>{emp.displayName}</span>
                              <span className="font-mono text-xs font-normal" style={{ color: "var(--muted)" }}>{emp.employeeCode}</span>
                            </div>
                            {emp.email && (
                              <div className="text-xs" style={{ color: "var(--muted)" }}>
                                {emp.email}
                              </div>
                            )}
                          </div>
                        )}
                      </td>
                      <td>
                        <div className="font-medium">{formatPosition(emp.positionNameDe, lang)}</div>
                        <div className="text-xs" style={{ color: "var(--muted)" }}>{emp.branchName || emp.branchId || "—"}</div>
                      </td>
                      <td>
                        {canEdit ? (
                          <button
                            type="button"
                            className="text-left hover:underline"
                            title={vi ? "Mở tab hợp đồng" : "Verträge verwalten"}
                            onClick={(ev) => {
                              ev.stopPropagation();
                              void openDetail(emp.employeeId, "contracts");
                            }}
                          >
                            {emp.contractType ? (
                              <div className="flex items-center gap-1.5 flex-wrap">
                                <StatusBadge tone={emp.contractType === "MINIJOB" ? "info" : "neutral"}>
                                  {CONTRACT_LABELS[emp.contractType]?.[lang] ?? emp.contractType}
                                </StatusBadge>
                                {emp.weeklyHours != null && (
                                  <span className="text-xs" style={{ color: "var(--muted)" }}>
                                    {emp.weeklyHours}h/{vi ? "tuần" : "Wo."}
                                  </span>
                                )}
                              </div>
                            ) : (
                              <span style={{ color: "var(--muted)" }}>—</span>
                            )}
                          </button>
                        ) : (
                          <StatusBadge tone="neutral">{vi ? "Bảo mật" : "Vertraulich"}</StatusBadge>
                        )}
                      </td>
                      <td className="font-medium tabular-nums">
                        {!canEdit ? (
                          <span style={{ color: "var(--muted)" }}>—</span>
                        ) : emp.currentHourlyWage != null ? (
                          <span>{emp.currentHourlyWage.toFixed(2)} €/h</span>
                        ) : emp.currentMonthlyWage != null ? (
                          <span>
                            {emp.currentMonthlyWage.toFixed(2)} €/{vi ? "th" : "Mo."}
                          </span>
                        ) : (
                          <span style={{ color: "var(--muted)" }}>—</span>
                        )}
                      </td>
                      <td>
                        <div className="flex flex-wrap gap-1">
                          <StatusBadge tone={st.tone}>{st[lang]}</StatusBadge>
                          {emp.activeRestrictions?.map((r) => (
                            <span key={r} title={r}>
                              <StatusBadge tone="warn" icon={ShieldAlert}>
                                {summarizeRestriction(r)}
                              </StatusBadge>
                            </span>
                          ))}
                        </div>
                      </td>
                      {canEdit && (
                        <td>
                          <ChevronRight size={16} aria-hidden="true" style={{ color: "var(--muted)" }} />
                        </td>
                      )}
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>

      {selectedEmployee && selectedEmployee.profile && (
        <EmployeeDetailModal
          detail={selectedEmployee}
          loading={loadingDetail}
          activeTab={activeTab}
          setActiveTab={setActiveTab}
          onClose={() => setSelectedEmployee(null)}
          onRefresh={() => refreshDetail(selectedEmployee.profile!.employeeId)}
        />
      )}

      {showAddModal && (
        <AddEmployeeModal
          positions={positions}
          branches={branches}
          onClose={() => setShowAddModal(false)}
          onSuccess={async () => {
            setShowAddModal(false);
            notify(vi ? "Đã tạo hồ sơ nhân viên mới." : "Mitarbeitendenprofil angelegt.");
            await triggerReload();
          }}
        />
      )}

      {showImportModal && (
        <ImportCsvModal
          exampleBranchId={branches[0]?.id ?? ""}
          onClose={() => setShowImportModal(false)}
          onSuccess={async () => {
            await triggerReload();
          }}
        />
      )}
    </div>
  );
}

function EmployeeDetailModal({
  detail,
  loading,
  activeTab,
  setActiveTab,
  onClose,
  onRefresh,
}: {
  detail: EmployeeDetailDto;
  loading: boolean;
  activeTab: "profile" | "contracts" | "wages" | "restrictions";
  setActiveTab: (tab: "profile" | "contracts" | "wages" | "restrictions") => void;
  onClose: () => void;
  onRefresh: () => Promise<void>;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();
  const profile = detail.profile!;

  const [showContractForm, setShowContractForm] = useState(false);
  const [contractType, setContractType] = useState("FIXED_TERM");
  const [payType, setPayType] = useState("HOURLY");
  const [cStartDate, setCStartDate] = useState(berlinDate);
  const [cEndDate, setCEndDate] = useState("");
  const [weeklyHours, setWeeklyHours] = useState("40");
  const [agreementRef, setAgreementRef] = useState("");

  const [showWageForm, setShowWageForm] = useState(false);
  const [wageContractId, setWageContractId] = useState<number>(detail.contracts[0]?.contractId ?? 0);
  const [wValidFrom, setWValidFrom] = useState(berlinDate);
  const [wValidTo, setWValidTo] = useState("");
  const [wHourly, setWHourly] = useState("15.00");
  const [wMonthly, setWMonthly] = useState("");
  const [wSfnBase, setWSfnBase] = useState("");

  const [showRestrForm, setShowRestrForm] = useState(false);
  const [rType, setRType] = useState("MEDICAL_LIMIT");
  const [rValidFrom, setRValidFrom] = useState(berlinDate);
  const [rValidTo, setRValidTo] = useState("");
  const [rMaxDaily, setRMaxDaily] = useState("480");
  const [rMaxWeekly, setRMaxWeekly] = useState("2400");
  const [rAllowNight, setRAllowNight] = useState(false);
  const [rAllowSunday, setRAllowSunday] = useState(false);
  const [rSummary, setRSummary] = useState("");
  const [rNotes, setRNotes] = useState("");

  const [subBusy, setSubBusy] = useState(false);
  const [subError, setSubError] = useState("");
  const [confirmDeleteContractId, setConfirmDeleteContractId] = useState<number | null>(null);

  const selectedContractForWage = detail.contracts.find((c) => c.contractId === wageContractId) ?? detail.contracts[0];

  const handleDeleteContract = async (contractId: number) => {
    setSubBusy(true);
    setSubError("");
    try {
      await deleteContract(contractId);
      setConfirmDeleteContractId(null);
      notify(vi ? "Đã xóa hợp đồng." : "Vertrag gelöscht.");
      await onRefresh();
    } catch (err) {
      setSubError((err as Error).message);
    } finally {
      setSubBusy(false);
    }
  };

  const handleAddContract = async (e: FormEvent) => {
    e.preventDefault();
    setSubBusy(true);
    setSubError("");
    try {
      await addContractRevision(profile.employeeId, {
        contractType,
        payType,
        startDate: cStartDate,
        endDate: cEndDate || null,
        standardWeeklyMinutes: Math.round(Number(weeklyHours || 0) * 60),
        collectiveAgreementReference: agreementRef.trim() || undefined,
      });
      notify(vi ? "Đã lưu sửa đổi hợp đồng." : "Vertragsänderung gespeichert.");
      setShowContractForm(false);
      await onRefresh();
    } catch (err) {
      setSubError((err as Error).message);
    } finally {
      setSubBusy(false);
    }
  };

  const handleAddWage = async (e: FormEvent) => {
    e.preventDefault();
    if (!selectedContractForWage) return;
    setSubBusy(true);
    setSubError("");
    try {
      await addWageRevision(selectedContractForWage.contractId, {
        validFrom: wValidFrom,
        validTo: wValidTo || null,
        grossHourlyEur: selectedContractForWage.payType === "HOURLY" ? Number(wHourly) : null,
        grossMonthlyEur: selectedContractForWage.payType === "MONTHLY" ? Number(wMonthly) : null,
        sfnApprovedHourlyBaseEur: wSfnBase ? Number(wSfnBase) : null,
        currencyCode: "EUR",
      });
      notify(vi ? "Đã cập nhật bậc lương mới." : "Entgeltstufe aktualisiert.");
      setShowWageForm(false);
      await onRefresh();
    } catch (err) {
      setSubError((err as Error).message);
    } finally {
      setSubBusy(false);
    }
  };

  const handleAddRestriction = async (e: FormEvent) => {
    e.preventDefault();
    setSubBusy(true);
    setSubError("");
    try {
      await addWorkRestriction(profile.employeeId, {
        restrictionType: rType,
        validFrom: rValidFrom,
        validTo: rValidTo || null,
        maxDailyMinutes: rMaxDaily ? Number(rMaxDaily) : null,
        maxWeeklyMinutes: rMaxWeekly ? Number(rMaxWeekly) : null,
        allowNightShift: rAllowNight,
        allowSunday: rAllowSunday,
        schedulingRuleSummary: rSummary.trim(),
        confidentialNotes: rNotes.trim() || null,
      });
      notify(vi ? "Đã ghi nhận điều kiện bảo vệ lao động." : "Schutzbedingung gespeichert.");
      setShowRestrForm(false);
      setRSummary("");
      setRNotes("");
      await onRefresh();
    } catch (err) {
      setSubError((err as Error).message);
    } finally {
      setSubBusy(false);
    }
  };

  return (
    <Modal
      open
      xl
      title={profile.displayName}
      description={`${profile.employeeCode} · ${formatPosition(profile.positionNameDe, lang)} · ${profile.branchName || ""}`}
      onClose={onClose}
    >
      <div className="modal-body space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <SegmentedTabs
            ariaLabel={vi ? "Danh mục hồ sơ nhân viên" : "Mitarbeiterakte"}
            value={activeTab}
            onChange={(tab) => {
              setActiveTab(tab);
              setSubError("");
            }}
            tabs={[
              { id: "profile", label: t("wf.tab_profile", "Stammdaten") },
              { id: "contracts", label: t("wf.tab_contracts", "Vertragsverlauf"), badge: detail.contracts.length },
              { id: "wages", label: t("wf.tab_wages", "Entgeltstufen"), badge: detail.wageRates.length },
              { id: "restrictions", label: t("wf.tab_restrictions", "Schutzbedingungen"), badge: detail.restrictions.length },
            ]}
          />
        </div>

        <ModalAlert tone="danger" message={subError} onDismiss={() => setSubError("")} />

        {loading ? (
          <div className="py-8 text-center text-sm" style={{ color: "var(--muted)" }}>
            {vi ? "Đang tải chi tiết…" : "Lade Details…"}
          </div>
        ) : (
          <>
            {activeTab === "profile" && (
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-sm">
                <div className="ui-card">
                  <div className="text-xs font-semibold" style={{ color: "var(--muted)" }}>
                    {vi ? "Ngày sinh" : "Geburtsdatum"}
                  </div>
                  <div className="font-semibold mt-1">{profile.dateOfBirth || "—"}</div>
                </div>
                <div className="ui-card">
                  <div className="text-xs font-semibold" style={{ color: "var(--muted)" }}>
                    {vi ? "Ngày tuyển dụng" : "Eintrittsdatum"}
                  </div>
                  <div className="font-semibold mt-1">{profile.hireDate}</div>
                </div>
                <div className="ui-card">
                  <div className="text-xs font-semibold" style={{ color: "var(--muted)" }}>
                    {t("wf.branch", "Stammniederlassung")}
                  </div>
                  <div className="font-semibold mt-1">{profile.branchName || "—"}</div>
                </div>
                <div className="ui-card">
                  <div className="text-xs font-semibold" style={{ color: "var(--muted)" }}>
                    {t("wf.position", "Position")}
                  </div>
                  <div className="font-semibold mt-1">{formatPosition(profile.positionNameDe, lang)}</div>
                </div>
              </div>
            )}

            {activeTab === "contracts" && (
              <div className="space-y-4">
                <div className="flex justify-end">
                  <button
                    type="button"
                    onClick={() => {
                      setShowContractForm((v) => !v);
                      setSubError("");
                    }}
                    className="ui-btn ui-btn-secondary ui-btn-sm"
                  >
                    <Plus size={14} />
                    {t("wf.add_contract_btn", "Neuer Vertrag / Verlängerung")}
                  </button>
                </div>

                {showContractForm && (
                  <form onSubmit={handleAddContract} className="ui-card space-y-3" style={{ background: "var(--surface-soft)" }}>
                    <h4 className="text-sm font-bold">{t("wf.add_contract_btn")}</h4>
                    <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                      <div>
                        <label htmlFor="rev-c-type" className="ui-field-label">{t("wf.contract", "Vertragsart")}</label>
                        <select id="rev-c-type" value={contractType} onChange={(e) => {
                          setContractType(e.target.value);
                          if (e.target.value === "MINIJOB") {
                            setPayType("HOURLY");
                            setWeeklyHours("10");
                          }
                        }} className="ui-select w-full">
                          <option value="UNLIMITED">{CONTRACT_LABELS.UNLIMITED[lang]}</option>
                          <option value="FIXED_TERM">{CONTRACT_LABELS.FIXED_TERM[lang]}</option>
                          <option value="PROBATION">{CONTRACT_LABELS.PROBATION[lang]}</option>
                          <option value="MINIJOB">Minijob</option>
                        </select>
                      </div>
                      <div>
                        <label htmlFor="rev-c-pay" className="ui-field-label">{vi ? "Hình thức trả lương" : "Entgeltart"}</label>
                        <select id="rev-c-pay" value={payType} onChange={(e) => setPayType(e.target.value)} className="ui-select w-full">
                          <option value="HOURLY">{vi ? "Theo giờ" : "Stundenlohn"}</option>
                          <option value="MONTHLY">{vi ? "Theo tháng" : "Monatsgehalt"}</option>
                        </select>
                      </div>
                      <div>
                        <label htmlFor="rev-c-hours" className="ui-field-label">{vi ? "Giờ chuẩn / tuần" : "Wochenstunden"}</label>
                        <input id="rev-c-hours" type="number" step="0.5" min="1" max="60" required value={weeklyHours} onChange={(e) => setWeeklyHours(e.target.value)} className="ui-input w-full" />
                      </div>
                    </div>
                    <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                      <div>
                        <label htmlFor="rev-c-start" className="ui-field-label">{vi ? "Hiệu lực từ *" : "Gültig ab *"}</label>
                        <input id="rev-c-start" type="date" required value={cStartDate} onChange={(e) => setCStartDate(e.target.value)} className="ui-input w-full" />
                      </div>
                      <div>
                        <label htmlFor="rev-c-end" className="ui-field-label">{vi ? "Đến ngày (tùy chọn)" : "Befristet bis"}</label>
                        <input id="rev-c-end" type="date" value={cEndDate} min={cStartDate} onChange={(e) => setCEndDate(e.target.value)} className="ui-input w-full" />
                      </div>
                      <div>
                        <label htmlFor="rev-c-ref" className="ui-field-label">{vi ? "Tham chiếu hợp đồng / Phụ lục" : "Tarif-/Vertragsreferenz"}</label>
                        <input id="rev-c-ref" type="text" value={agreementRef} onChange={(e) => setAgreementRef(e.target.value)} placeholder="DEHOGA TV / Nachtrag" className="ui-input w-full" />
                      </div>
                    </div>
                    <div className="flex justify-end gap-2">
                      <button type="button" onClick={() => setShowContractForm(false)} className="ui-btn ui-btn-secondary ui-btn-sm">{t("ui.cancel")}</button>
                      <button type="submit" disabled={subBusy} className="ui-btn ui-btn-primary ui-btn-sm">{t("ui.save")}</button>
                    </div>
                  </form>
                )}

                {detail.contracts.length === 0 ? (
                  <EmptyPanel icon={FileText} title={vi ? "Chưa có hợp đồng" : "Keine Verträge"} />
                ) : (
                  <div className="space-y-2.5">
                    {detail.contracts.map((c) => (
                      <div key={c.contractId} className="ui-card space-y-2.5">
                        <div className="flex flex-wrap justify-between items-center gap-3">
                          <div>
                            <div className="flex items-center gap-2 font-semibold text-sm">
                              <span>{c.contractNumber}</span>
                              <StatusBadge tone="brand">{CONTRACT_LABELS[c.contractType]?.[lang] ?? c.contractType}</StatusBadge>
                            </div>
                            <div className="text-xs mt-1" style={{ color: "var(--muted)" }}>
                              {(c.standardWeeklyMinutes / 60).toFixed(1)}h/{vi ? "tuần" : "Wo."} · {c.payType === "HOURLY" ? (vi ? "Theo giờ" : "Stundenlohn") : (vi ? "Theo tháng" : "Monatsgehalt")}
                              {c.collectiveAgreementReference ? ` · ${c.collectiveAgreementReference}` : ""}
                            </div>
                          </div>
                          <div className="flex items-center gap-3">
                            <div className="text-right text-xs">
                              <div className="font-mono font-semibold">{c.startDate} → {c.endDate || t("ui.unlimited", "Unbefristet")}</div>
                              <div className="mt-1">
                                <StatusBadge tone={c.status === "ACTIVE" ? "success" : "neutral"}>
                                  {STATUS_BADGES[c.status]?.[lang] ?? c.status}
                                </StatusBadge>
                              </div>
                            </div>
                            <button
                              type="button"
                              disabled={subBusy}
                              aria-label={vi ? `Xóa hợp đồng ${c.contractNumber}` : `Vertrag ${c.contractNumber} löschen`}
                              onClick={() => {
                                setSubError("");
                                setConfirmDeleteContractId((cur) => (cur === c.contractId ? null : c.contractId));
                              }}
                              className="ui-btn ui-btn-secondary ui-btn-sm"
                              style={{ color: "#b4473a", borderColor: "rgba(180, 71, 58, 0.28)" }}
                            >
                              <Trash2 size={14} />
                              {vi ? "Xóa hợp đồng" : "Vertrag löschen"}
                            </button>
                          </div>
                        </div>
                        {confirmDeleteContractId === c.contractId && (
                          <div
                            className="flex flex-wrap items-center justify-between gap-2 rounded-lg px-3 py-2 text-xs"
                            style={{ background: "rgba(180, 71, 58, 0.08)", border: "1px solid rgba(180, 71, 58, 0.25)" }}
                          >
                            <span style={{ color: "#9c362a", fontWeight: 500 }}>
                              {vi
                                ? `Xác nhận xóa hợp đồng ${c.contractNumber} (cùng các bậc lương đi kèm)?`
                                : `Vertrag ${c.contractNumber} samt zugehöriger Entgeltstufen endgültig löschen?`}
                            </span>
                            <div className="flex items-center gap-2">
                              <button
                                type="button"
                                disabled={subBusy}
                                onClick={() => setConfirmDeleteContractId(null)}
                                className="ui-btn ui-btn-secondary ui-btn-sm"
                              >
                                {t("ui.cancel", "Abbrechen")}
                              </button>
                              <button
                                type="button"
                                disabled={subBusy}
                                onClick={() => handleDeleteContract(c.contractId)}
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
                    ))}
                  </div>
                )}
              </div>
            )}

            {activeTab === "wages" && (
              <div className="space-y-4">
                {detail.contracts.length > 0 && (
                  <div className="flex justify-end">
                    <button
                      type="button"
                      onClick={() => {
                        setWageContractId(detail.contracts[0]?.contractId ?? 0);
                        setShowWageForm((v) => !v);
                        setSubError("");
                      }}
                      className="ui-btn ui-btn-secondary ui-btn-sm"
                    >
                      <Plus size={14} />
                      {t("wf.add_wage_btn", "Neue Entgeltstufe")}
                    </button>
                  </div>
                )}

                {showWageForm && selectedContractForWage && (
                  <form onSubmit={handleAddWage} className="ui-card space-y-3" style={{ background: "var(--surface-soft)" }}>
                    <h4 className="text-sm font-bold">{t("wf.add_wage_btn")}</h4>
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                      <div>
                        <label htmlFor="rev-w-contract" className="ui-field-label">{t("wf.contract", "Vertrag")}</label>
                        <select id="rev-w-contract" value={selectedContractForWage.contractId} onChange={(e) => setWageContractId(Number(e.target.value))} className="ui-select w-full">
                          {detail.contracts.map((c) => (
                            <option key={c.contractId} value={c.contractId}>{c.contractNumber} ({c.payType})</option>
                          ))}
                        </select>
                      </div>
                      <div>
                        {selectedContractForWage.payType === "HOURLY" ? (
                          <>
                            <label htmlFor="rev-w-hourly" className="ui-field-label">{vi ? "Lương giờ mới (€/h) *" : "Stundenlohn (€) *"}</label>
                            <input id="rev-w-hourly" type="number" step="0.01" min="0.01" required value={wHourly} onChange={(e) => setWHourly(e.target.value)} className="ui-input w-full" />
                          </>
                        ) : (
                          <>
                            <label htmlFor="rev-w-monthly" className="ui-field-label">{vi ? "Lương tháng mới (€) *" : "Monatsgehalt (€) *"}</label>
                            <input id="rev-w-monthly" type="number" step="0.01" min="1" required value={wMonthly} onChange={(e) => setWMonthly(e.target.value)} className="ui-input w-full" />
                          </>
                        )}
                      </div>
                    </div>
                    <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                      <div>
                        <label htmlFor="rev-w-from" className="ui-field-label">{vi ? "Áp dụng từ *" : "Gültig ab *"}</label>
                        <input id="rev-w-from" type="date" required value={wValidFrom} onChange={(e) => setWValidFrom(e.target.value)} className="ui-input w-full" />
                      </div>
                      <div>
                        <label htmlFor="rev-w-to" className="ui-field-label">{vi ? "Đến ngày (tùy chọn)" : "Gültig bis"}</label>
                        <input id="rev-w-to" type="date" value={wValidTo} min={wValidFrom} onChange={(e) => setWValidTo(e.target.value)} className="ui-input w-full" />
                      </div>
                      <div>
                        <label htmlFor="rev-w-sfn" className="ui-field-label">{vi ? "Đơn giá SFN (€/h, tùy chọn)" : "SFN-Basis (€/h, optional)"}</label>
                        <input id="rev-w-sfn" type="number" step="0.01" min="13.90" value={wSfnBase} onChange={(e) => setWSfnBase(e.target.value)} placeholder=">= 13.90" className="ui-input w-full" />
                      </div>
                    </div>
                    <div className="flex justify-end gap-2">
                      <button type="button" onClick={() => setShowWageForm(false)} className="ui-btn ui-btn-secondary ui-btn-sm">{t("ui.cancel")}</button>
                      <button type="submit" disabled={subBusy} className="ui-btn ui-btn-primary ui-btn-sm">{t("ui.save")}</button>
                    </div>
                  </form>
                )}

                <div className="space-y-2.5">
                  {detail.wageRates.map((w) => (
                    <div key={w.wageRateId} className="ui-card flex flex-wrap justify-between items-center gap-3">
                      <div>
                        <div className="font-bold text-base tabular-nums">
                          {w.grossHourlyEur != null ? `${w.grossHourlyEur.toFixed(2)} €/h` : `${w.grossMonthlyEur?.toFixed(2)} €/${vi ? "th" : "Mo."}`}
                        </div>
                        <div className="text-xs mt-0.5" style={{ color: "var(--muted)" }}>
                          {w.sfnApprovedHourlyBaseEur != null ? `${vi ? "Đơn giá SFN:" : "SFN-Basis:"} ${w.sfnApprovedHourlyBaseEur.toFixed(4)} €/h · ` : ""}
                          EUR · {w.validFrom} → {w.validTo || t("ui.unlimited", "Unbefristet")}
                        </div>
                      </div>
                      <StatusBadge tone={w.approvalStatus === "APPROVED" ? "success" : "warn"}>
                        {APPROVAL_BADGES[w.approvalStatus]?.[lang] ?? w.approvalStatus}
                      </StatusBadge>
                    </div>
                  ))}
                </div>
              </div>
            )}

            {activeTab === "restrictions" && (
              <div className="space-y-4">
                <div className="flex justify-end">
                  <button
                    type="button"
                    onClick={() => {
                      setShowRestrForm((v) => !v);
                      setSubError("");
                    }}
                    className="ui-btn ui-btn-secondary ui-btn-sm"
                  >
                    <Plus size={14} />
                    {t("wf.add_restr_btn", "Schutzbedingung erfassen")}
                  </button>
                </div>

                {showRestrForm && (
                  <form onSubmit={handleAddRestriction} className="ui-card space-y-3" style={{ background: "var(--surface-soft)" }}>
                    <h4 className="text-sm font-bold">{t("wf.add_restr_btn")}</h4>
                    <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                      <div>
                        <label htmlFor="rev-r-type" className="ui-field-label">{vi ? "Loại bảo vệ *" : "Schutzart *"}</label>
                        <select id="rev-r-type" value={rType} onChange={(e) => setRType(e.target.value)} className="ui-select w-full">
                          <option value="MEDICAL_LIMIT">{RESTRICTION_LABELS.MEDICAL_LIMIT[lang]}</option>
                          <option value="MATERNITY_PROTECTION">{RESTRICTION_LABELS.MATERNITY_PROTECTION[lang]}</option>
                          <option value="YOUTH_PROTECTION">{RESTRICTION_LABELS.YOUTH_PROTECTION[lang]}</option>
                        </select>
                      </div>
                      <div>
                        <label htmlFor="rev-r-from" className="ui-field-label">{vi ? "Từ ngày *" : "Gültig ab *"}</label>
                        <input id="rev-r-from" type="date" required value={rValidFrom} onChange={(e) => setRValidFrom(e.target.value)} className="ui-input w-full" />
                      </div>
                      <div>
                        <label htmlFor="rev-r-to" className="ui-field-label">{vi ? "Đến ngày" : "Gültig bis"}</label>
                        <input id="rev-r-to" type="date" value={rValidTo} min={rValidFrom} onChange={(e) => setRValidTo(e.target.value)} className="ui-input w-full" />
                      </div>
                    </div>
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                      <div>
                        <label htmlFor="rev-r-daily" className="ui-field-label">{vi ? "Tối đa phút/ngày (VD: 480 = 8h)" : "Max. Min./Tag (z. B. 480 = 8h)"}</label>
                        <input id="rev-r-daily" type="number" min="60" max="600" value={rMaxDaily} onChange={(e) => setRMaxDaily(e.target.value)} className="ui-input w-full" />
                      </div>
                      <div>
                        <label htmlFor="rev-r-weekly" className="ui-field-label">{vi ? "Tối đa phút/tuần (VD: 2400 = 40h)" : "Max. Min./Woche (z. B. 2400 = 40h)"}</label>
                        <input id="rev-r-weekly" type="number" min="60" max="3600" value={rMaxWeekly} onChange={(e) => setRMaxWeekly(e.target.value)} className="ui-input w-full" />
                      </div>
                    </div>
                    <div className="flex flex-wrap gap-5 pt-1">
                      <label className="flex items-center gap-2 text-sm cursor-pointer">
                        <input type="checkbox" checked={rAllowNight} onChange={(e) => setRAllowNight(e.target.checked)} className="w-4 h-4 accent-emerald-700" />
                        <span>{vi ? "Cho phép ca đêm" : "Nachtschicht zulässig"}</span>
                      </label>
                      <label className="flex items-center gap-2 text-sm cursor-pointer">
                        <input type="checkbox" checked={rAllowSunday} onChange={(e) => setRAllowSunday(e.target.checked)} className="w-4 h-4 accent-emerald-700" />
                        <span>{vi ? "Cho phép Chủ nhật" : "Sonntagsarbeit zulässig"}</span>
                      </label>
                    </div>
                    <div>
                      <label htmlFor="rev-r-summary" className="ui-field-label">{vi ? "Quy tắc hiển thị khi xếp lịch *" : "Regel für Dienstplan *"}</label>
                      <input id="rev-r-summary" type="text" required value={rSummary} onChange={(e) => setRSummary(e.target.value)} placeholder={vi ? "VD: Không ca đêm 20h–6h" : "z. B. Keine Nachtarbeit 20-06 Uhr"} className="ui-input w-full" />
                    </div>
                    <div>
                      <label htmlFor="rev-r-notes" className="ui-field-label">{vi ? "Ghi chú bảo mật (Chỉ HR)" : "Vertrauliche Notiz (nur HR)"}</label>
                      <input id="rev-r-notes" type="text" value={rNotes} onChange={(e) => setRNotes(e.target.value)} className="ui-input w-full" />
                    </div>
                    <div className="flex justify-end gap-2">
                      <button type="button" onClick={() => setShowRestrForm(false)} className="ui-btn ui-btn-secondary ui-btn-sm">{t("ui.cancel")}</button>
                      <button type="submit" disabled={subBusy} className="ui-btn ui-btn-primary ui-btn-sm">{t("ui.save")}</button>
                    </div>
                  </form>
                )}

                {detail.restrictions.length === 0 ? (
                  <EmptyPanel
                    icon={ShieldAlert}
                    title={vi ? "Không có ràng buộc bảo vệ đặc biệt" : "Keine besonderen Schutzbedingungen hinterlegt"}
                  />
                ) : (
                  detail.restrictions.map((r) => (
                    <div key={r.restrictionId} className="ui-card space-y-1.5" style={{ borderColor: "color-mix(in srgb, var(--ops-warn) 35%, var(--line))" }}>
                      <div className="flex flex-wrap justify-between items-center gap-2">
                        <StatusBadge tone="warn" icon={ShieldAlert}>
                          {RESTRICTION_LABELS[r.restrictionType]?.[lang] ?? r.restrictionType}
                        </StatusBadge>
                        <span className="text-xs font-mono" style={{ color: "var(--muted)" }}>
                          {r.validFrom} → {r.validTo || t("ui.unlimited", "Unbefristet")}
                        </span>
                      </div>
                      <p className="text-sm font-medium">{r.schedulingRuleSummary}</p>
                      <div className="flex flex-wrap gap-4 text-xs pt-1" style={{ color: "var(--muted)" }}>
                        <span className="inline-flex items-center gap-1">
                          {r.allowNightShift ? <CheckCircle2 size={13} className="text-emerald-600" /> : <XCircle size={13} className="text-red-500" />}
                          {vi ? "Làm đêm" : "Nachtarbeit"}
                        </span>
                        <span className="inline-flex items-center gap-1">
                          {r.allowSunday ? <CheckCircle2 size={13} className="text-emerald-600" /> : <XCircle size={13} className="text-red-500" />}
                          {vi ? "Chủ nhật" : "Sonntag"}
                        </span>
                        {r.maxDailyMinutes && <span>Max {(r.maxDailyMinutes / 60).toFixed(1)}h/{vi ? "ngày" : "Tag"}</span>}
                        {r.maxWeeklyMinutes && <span>Max {(r.maxWeeklyMinutes / 60).toFixed(1)}h/{vi ? "tuần" : "Wo."}</span>}
                      </div>
                    </div>
                  ))
                )}
              </div>
            )}
          </>
        )}
      </div>
      <div className="modal-footer">
        <button type="button" onClick={onClose} className="ui-btn ui-btn-secondary">
          {t("ui.close", "Schließen")}
        </button>
      </div>
    </Modal>
  );
}

function AddEmployeeModal({
  positions,
  branches,
  onClose,
  onSuccess,
}: {
  positions: PositionItem[];
  branches: Branch[];
  onClose: () => void;
  onSuccess: () => Promise<void> | void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const [code, setCode] = useState("");
  const [firstName, setFirstName] = useState("");
  const [lastName, setLastName] = useState("");
  const [email, setEmail] = useState("");
  const [dob, setDob] = useState("");
  const [hireDate, setHireDate] = useState(berlinDate);
  const [branchId, setBranchId] = useState(branches[0]?.id ?? "");
  const [positionId, setPositionId] = useState(positions[0]?.positionId ?? 0);
  const [contractType, setContractType] = useState("UNLIMITED");
  const [payType, setPayType] = useState("HOURLY");
  const [weeklyHours, setWeeklyHours] = useState(40);
  const [hourlyWage, setHourlyWage] = useState("16.00");
  const [monthlyWage, setMonthlyWage] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const changed = useDraftChanged([code, firstName, lastName, email, dob, hireDate, branchId, positionId, contractType, payType, weeklyHours, hourlyWage, monthlyWage]);
  const { requestClose, confirmation } = useDraftClose(onClose, busy, () => changed);

  const estimatedMonthly =
    payType === "HOURLY"
      ? ((Number(hourlyWage) || 0) * (Number(weeklyHours) || 0) * 13) / 3
      : Number(monthlyWage) || 0;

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
      await api("/workforce/employees", "POST", {
        employeeCode: code.trim(),
        firstName: firstName.trim(),
        lastName: lastName.trim(),
        email: email.trim() || null,
        dateOfBirth: dob || null,
        hireDate,
        branchId,
        legalEntityId: branches.find((branch) => branch.id === branchId)?.legalEntityId,
        positionId: positionId || null,
        contractType,
        payType,
        weeklyMinutes: Math.round(Number(weeklyHours) * 60),
        hourlyWage: payType === "HOURLY" ? Number(hourlyWage) : null,
        monthlyWage: payType === "MONTHLY" ? Number(monthlyWage) : null,
      });
      await onSuccess();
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
      title={vi ? "Thêm nhân viên mới" : "Neuen Mitarbeiter anlegen"}
      description={
        vi
          ? "Nhập hồ sơ cá nhân, phân công vị trí và thiết lập hợp đồng lao động."
          : "Stammdaten, Einsatzort und Vertragsdaten erfassen."
      }
      onClose={requestClose}
    >
      <form onSubmit={submit} noValidate>
        <div className="modal-body space-y-5">
          <ModalAlert tone="danger" message={error} onDismiss={() => setError("")} />

          <section className="ui-card space-y-4">
            <h3 className="text-xs font-bold uppercase tracking-wider flex items-center gap-1.5" style={{ color: "var(--ops-accent)" }}>
              <Users size={14} />
              <span>{vi ? "1. Thông tin cá nhân & Liên lạc" : "1. Persönliche Stammdaten"}</span>
            </h3>
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
              <div>
                <label htmlFor="workforce-code" className="ui-field-label">{vi ? "Mã nhân sự *" : "Personalnummer *"}</label>
                <input id="workforce-code" type="text" placeholder="AT-021" required value={code} onChange={(e) => setCode(e.target.value)} className="ui-input w-full" />
              </div>
              <div>
                <label htmlFor="workforce-firstName" className="ui-field-label">{vi ? "Tên *" : "Vorname *"}</label>
                <input id="workforce-firstName" type="text" placeholder="Max" required value={firstName} onChange={(e) => setFirstName(e.target.value)} className="ui-input w-full" />
              </div>
              <div>
                <label htmlFor="workforce-lastName" className="ui-field-label">{vi ? "Họ *" : "Nachname *"}</label>
                <input id="workforce-lastName" type="text" placeholder="Mustermann" required value={lastName} onChange={(e) => setLastName(e.target.value)} className="ui-input w-full" />
              </div>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="workforce-email" className="ui-field-label">{vi ? "Email liên lạc" : "E-Mail-Adresse"}</label>
                <input id="workforce-email" type="email" placeholder="max@atelier.local" value={email} onChange={(e) => setEmail(e.target.value)} className="ui-input w-full" />
              </div>
              <div>
                <label htmlFor="workforce-dob" className="ui-field-label">{vi ? "Ngày sinh" : "Geburtsdatum"}</label>
                <input id="workforce-dob" type="date" value={dob} onChange={(e) => setDob(e.target.value)} className="ui-input w-full" />
              </div>
            </div>
          </section>

          <section className="ui-card space-y-4">
            <h3 className="text-xs font-bold uppercase tracking-wider flex items-center gap-1.5" style={{ color: "var(--ops-accent)" }}>
              <Building size={14} />
              <span>{vi ? "2. Chi nhánh & Vị trí đảm nhiệm" : "2. Einsatzort & Rolle"}</span>
            </h3>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="workforce-branchId" className="ui-field-label">{vi ? "Chi nhánh làm việc *" : "Stammniederlassung *"}</label>
                <select id="workforce-branchId" value={branchId} onChange={(e) => setBranchId(e.target.value)} className="ui-select w-full">
                  {branches.map((b) => (
                    <option key={b.id} value={b.id}>{b.name} ({b.city})</option>
                  ))}
                </select>
              </div>
              <div>
                <label htmlFor="workforce-positionId" className="ui-field-label">{vi ? "Vị trí đảm nhận *" : "Position *"}</label>
                <select id="workforce-positionId" value={positionId} onChange={(e) => setPositionId(Number(e.target.value))} className="ui-select w-full">
                  {!positions.length && <option value={0}>{vi ? "Chưa có vị trí" : "Keine Position verfügbar"}</option>}
                  {positions.map((p) => (
                    <option key={p.positionId} value={p.positionId}>{formatPosition(p.positionNameDe, lang)}</option>
                  ))}
                </select>
              </div>
            </div>
          </section>

          <section className="ui-card space-y-4">
            <h3 className="text-xs font-bold uppercase tracking-wider flex items-center gap-1.5" style={{ color: "var(--ops-accent)" }}>
              <Euro size={14} />
              <span>{vi ? "3. Hợp đồng lao động & Tiền lương" : "3. Arbeitsvertrag & Vergütung"}</span>
            </h3>
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
              <div>
                <label htmlFor="workforce-contractType" className="ui-field-label">{vi ? "Loại hợp đồng *" : "Vertragsart *"}</label>
                <select
                  id="workforce-contractType"
                  value={contractType}
                  onChange={(e) => {
                    const next = e.target.value;
                    setContractType(next);
                    if (next === "MINIJOB") {
                      setPayType("HOURLY");
                      setWeeklyHours(9);
                    }
                  }}
                  className="ui-select w-full"
                >
                  <option value="UNLIMITED">{CONTRACT_LABELS.UNLIMITED[lang]}</option>
                  <option value="FIXED_TERM">{CONTRACT_LABELS.FIXED_TERM[lang]}</option>
                  <option value="PROBATION">{CONTRACT_LABELS.PROBATION[lang]}</option>
                  <option value="MINIJOB">Minijob (Max 603 €/mo)</option>
                </select>
              </div>
              <div>
                <label htmlFor="workforce-payType" className="ui-field-label">{vi ? "Hình thức trả lương *" : "Vergütungsart *"}</label>
                <select id="workforce-payType" value={payType} onChange={(e) => setPayType(e.target.value)} className="ui-select w-full">
                  <option value="HOURLY">{vi ? "Theo giờ" : "Stundenlohn"}</option>
                  <option value="MONTHLY">{vi ? "Theo tháng" : "Monatsgehalt"}</option>
                </select>
              </div>
              <div>
                <label htmlFor="workforce-wage" className="ui-field-label">
                  {payType === "HOURLY" ? (vi ? "Lương giờ (€/h) *" : "Stundenlohn (€) *") : (vi ? "Lương tháng (€) *" : "Monatsgehalt (€) *")}
                </label>
                {payType === "HOURLY" ? (
                  <input id="workforce-wage" type="number" step="0.01" min="13.90" required value={hourlyWage} onChange={(e) => setHourlyWage(e.target.value)} className="ui-input w-full" />
                ) : (
                  <input id="workforce-wage" type="number" step="0.01" min="1" required value={monthlyWage} onChange={(e) => setMonthlyWage(e.target.value)} className="ui-input w-full" />
                )}
              </div>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="workforce-hireDate" className="ui-field-label">{vi ? "Ngày vào làm *" : "Eintrittsdatum *"}</label>
                <input id="workforce-hireDate" type="date" required value={hireDate} onChange={(e) => setHireDate(e.target.value)} className="ui-input w-full" />
              </div>
              <div>
                <label htmlFor="workforce-weeklyHours" className="ui-field-label">{vi ? "Giờ làm / tuần *" : "Wochenstunden *"}</label>
                <input id="workforce-weeklyHours" type="number" min="1" max="60" step="0.5" value={weeklyHours} onChange={(e) => setWeeklyHours(Number(e.target.value))} className="ui-input w-full" />
              </div>
            </div>
            <p className="ui-field-hint">
              {t("wf.milog_notice")}
              {contractType === "MINIJOB" && (
                <> · {vi ? `Dự kiến: ~${estimatedMonthly.toFixed(2)} €/tháng (Trần 603 €)` : `Prognose: ~${estimatedMonthly.toFixed(2)} €/Monat (Grenze 603 €)`}</>
              )}
            </p>
          </section>
        </div>
        <div className="modal-footer">
          <button type="button" onClick={requestClose} disabled={busy} className="ui-btn ui-btn-secondary">
            {t("ui.cancel", "Abbrechen")}
          </button>
          <button type="submit" disabled={busy} className="ui-btn ui-btn-primary">
            <UserPlus size={15} />
            <span>{busy ? t("ui.saving", "Wird gespeichert …") : (vi ? "Tạo hồ sơ nhân viên" : "Mitarbeiter anlegen")}</span>
          </button>
        </div>
      </form>
      {confirmation}
    </Modal>
  );
}

function ImportCsvModal({
  onClose,
  onSuccess,
  exampleBranchId,
}: {
  onClose: () => void;
  onSuccess: () => Promise<void> | void;
  exampleBranchId: string;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();
  const example = `employee_code,first_name,last_name,email,date_of_birth,hire_date,branch_id,position_id,contract_type,pay_type,weekly_hours,hourly_wage,monthly_wage\nAT-201,Johannes,Klein,johannes.klein@atelier.local,1995-04-12,2026-03-01,${exampleBranchId},,UNLIMITED,HOURLY,40,14.60,\nAT-202,Clara,Schulz,clara.schulz@atelier.local,2002-08-25,2026-03-01,${exampleBranchId},,MINIJOB,HOURLY,8,14.60,`;
  const [csvText, setCsvText] = useState("");
  const [error, setError] = useState("");
  const [result, setResult] = useState<ImportResult | null>(null);
  const [busy, setBusy] = useState(false);
  const [dryRun, setDryRun] = useState(true);
  const [submitted, setSubmitted] = useState(false);

  const changed = useDraftChanged([csvText]);
  const { requestClose, confirmation } = useDraftClose(onClose, busy, () => changed && !submitted);

  const runImport = async (isDry: boolean) => {
    setBusy(true);
    setDryRun(isDry);
    setError("");
    try {
      const res = await api<ImportResult>("/workforce/import", "POST", { csv: csvText, dryRun: isDry });
      setResult(res);
      if (!isDry && res.errorRows === 0) {
        setSubmitted(true);
        notify(vi ? `Đã nhập thành công ${res.successRows} nhân viên.` : `${res.successRows} Datensätze importiert.`);
        await onSuccess();
        onClose();
      } else if (!isDry && res.successRows > 0) {
        await onSuccess();
      }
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
      title={vi ? "Nhập hàng loạt nhân sự (CSV)" : "Massenimport Personaldaten (CSV)"}
      description={
        vi
          ? "Chạy kiểm tra thử (Dry-Run) để phát hiện lỗi hợp đồng, MiLoG hoặc trần Minijob trước khi lưu vào hệ thống."
          : "Prüfen Sie Daten vorab per Dry-Run auf MiLoG-, Minijob- oder Pflichtfeld-Fehler."
      }
      onClose={requestClose}
    >
      <div className="modal-body space-y-4">
        <ModalAlert tone="danger" message={error} onDismiss={() => setError("")} />
        <div className="flex flex-wrap justify-between items-center gap-2">
          <span className="text-xs font-medium" style={{ color: "var(--muted)" }}>
            {vi ? "Hỗ trợ tiêu đề cột tiếng Anh hoặc tiếng Đức" : "Unterstützt deutsche & englische CSV-Spalten"}
          </span>
          <button
            type="button"
            onClick={() => setCsvText(example)}
            className="ui-btn ui-btn-secondary ui-btn-sm"
          >
            {vi ? "Chèn dữ liệu mẫu" : "Beispieldaten einfügen"}
          </button>
        </div>
        <label className="block">
          <span className="sr-only">{vi ? "Nội dung CSV" : "CSV-Daten"}</span>
          <textarea
            rows={7}
            value={csvText}
            onChange={(e) => {
              setCsvText(e.target.value);
              setResult(null);
              setSubmitted(false);
            }}
            placeholder={example}
            className="ui-textarea w-full font-mono text-xs"
          />
        </label>

        {result && (
          <div role="status" className={`ui-alert ${result.errorRows > 0 ? "ui-alert-warn" : "ui-alert-success"} flex-col items-stretch`}>
            <div className="flex items-center gap-2 font-bold">
              {result.errorRows === 0 ? <CheckCircle2 size={17} /> : <AlertTriangle size={17} />}
              <span>
                {dryRun
                  ? (vi ? "Kết quả kiểm tra trước khi nhập" : "Prüfergebnis (Dry-Run)")
                  : (vi ? "Kết quả nhập dữ liệu" : "Importergebnis")}
              </span>
            </div>
            <div className="text-xs font-medium">
              {vi
                ? `Tổng số dòng: ${result.totalRows} · Hợp lệ: ${result.successRows} · Lỗi: ${result.errorRows}`
                : `Gesamtzeilen: ${result.totalRows} · Gültig: ${result.successRows} · Fehler: ${result.errorRows}`}
            </div>
            {result.errors.length > 0 && (
              <div className="max-h-40 overflow-y-auto space-y-1.5 text-xs pt-1">
                {result.errors.map((err, i) => (
                  <div key={i} className="p-2 rounded border" style={{ background: "var(--surface)", borderColor: "var(--line)" }}>
                    <b>{vi ? `Dòng ${err.lineNumber}` : `Zeile ${err.lineNumber}`} [{err.fieldName}]:</b>{" "}
                    {vi ? err.errorMessageVi : err.errorMessageDe}
                    {err.rawValue ? ` ("${err.rawValue}")` : ""}
                  </div>
                ))}
              </div>
            )}
          </div>
        )}
      </div>
      <div className="modal-footer justify-between">
        <button
          type="button"
          disabled={busy || !csvText.trim() || submitted}
          onClick={() => void runImport(true)}
          className="ui-btn ui-btn-secondary"
        >
          {busy && dryRun ? (vi ? "Đang kiểm tra…" : "Wird geprüft…") : (vi ? "Kiểm tra thử" : "Vorabprüfung (Dry-Run)")}
        </button>
        <div className="flex items-center gap-2">
          <button type="button" onClick={requestClose} disabled={busy} className="ui-btn ui-btn-secondary">
            {t("ui.close", "Schließen")}
          </button>
          <button
            type="button"
            disabled={busy || !csvText.trim() || submitted}
            onClick={() => void runImport(false)}
            className="ui-btn ui-btn-primary"
          >
            {busy && !dryRun ? t("ui.saving", "Wird importiert…") : (vi ? "Xác nhận nhập dữ liệu" : "Daten importieren")}
          </button>
        </div>
      </div>
      {confirmation}
    </Modal>
  );
}
