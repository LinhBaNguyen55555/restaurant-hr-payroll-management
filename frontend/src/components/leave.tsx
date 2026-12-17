import { useEffect, useMemo, useState } from "react";
import {
  AlertTriangle,
  CalendarDays,
  Check,
  CheckCircle2,
  Clock,
  FileText,
  Filter,
  HeartPulse,
  Pencil,
  Plus,
  RefreshCw,
  SlidersHorizontal,
  Trash2,
} from "lucide-react";
import { useNotice } from "../lib/notice";
import { useI18n } from "../lib/i18n-data";
import { addCalendarDays, berlinDate } from "../lib/work-time";
import {
  api,
  approveLeaveBalance,
  approveLeaveCancellation,
  approveLeaveRequest,
  cancelLeaveRequest,
  completeCompensatoryRest,
  createLeaveRequest,
  deleteSicknessAbsence,
  getCompensatoryRest,
  getLeaveBalances,
  getLeaveRequests,
  getLeaveTypes,
  getSicknessAbsences,
  recordSicknessAbsence,
  rejectLeaveCancellation,
  rejectLeaveRequest,
  updateSicknessAbsence,
  type CompensatoryRest,
  type EmployeeDto,
  type LeaveBalance,
  type LeaveRequest,
  type LeaveType,
  type SicknessAbsence,
} from "../lib/api";
import { DraftModal } from "./draft-close";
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

const LEAVE_TYPE_NAMES: Record<string, { vi: string; de: string }> = {
  ANNUAL: { vi: "Nghỉ phép năm", de: "Erholungsurlaub" },
  SICK: { vi: "Nghỉ ốm", de: "Krankheit" },
  CHILD_SICK: { vi: "Nghỉ chăm con ốm", de: "Kind krank" },
  COMP_REST: { vi: "Nghỉ bù", de: "Ersatzruhetag" },
  UNPAID: { vi: "Nghỉ không lương", de: "Unbezahlter Urlaub" },
  OTHER: { vi: "Nghỉ việc riêng", de: "Sonstige Abwesenheit" },
};

function formatLeaveTypeName(code: string | null | undefined, fallback: string | null | undefined, vi: boolean): string {
  if (code && LEAVE_TYPE_NAMES[code]) return LEAVE_TYPE_NAMES[code][vi ? "vi" : "de"];
  return fallback || code || "—";
}

export function LeaveView({
  canReview,
  canRecord,
  canRequest,
  selfEmployeeId,
}: {
  canReview: boolean;
  canRecord: boolean;
  canRequest: boolean;
  selfEmployeeId?: number | null;
}) {
  const { lang } = useI18n();
  const notify = useNotice();
  const vi = lang === "vi";

  const [tab, setTab] = useState<"balances" | "requests" | "sickness" | "compensatory">("balances");
  const [year, setYear] = useState(() => Number(berlinDate().slice(0, 4)));
  const [reqStatusFilter, setReqStatusFilter] = useState<"ALL" | "PENDING" | "APPROVED" | "REJECTED" | "CANCEL_REQUESTED" | "CANCELLED">("ALL");
  const [reloadSeq, setReloadSeq] = useState(0);

  const [fetched, setFetched] = useState<{
    key: string;
    leaveTypes: LeaveType[];
    balances: LeaveBalance[];
    requests: LeaveRequest[];
    sicknessList: SicknessAbsence[];
    compensatoryList: CompensatoryRest[];
    employees: EmployeeDto[];
    error: string | null;
  }>({
    key: "",
    leaveTypes: [],
    balances: [],
    requests: [],
    sicknessList: [],
    compensatoryList: [],
    employees: [],
    error: null,
  });

  // Modals
  const [showRequestModal, setShowRequestModal] = useState(false);
  const [showSicknessModal, setShowSicknessModal] = useState(false);
  const [showBalanceModal, setShowBalanceModal] = useState(false);
  const [decisionModal, setDecisionModal] = useState<{
    request: LeaveRequest;
    action: "approve" | "reject";
  } | null>(null);
  const [modalError, setModalError] = useState<string | null>(null);

  // Leave request form
  const [reqTypeCode, setReqTypeCode] = useState<string>("ANNUAL");
  const [reqStartDate, setReqStartDate] = useState<string>("");
  const [reqEndDate, setReqEndDate] = useState<string>("");
  const [reqReason, setReqReason] = useState<string>("");

  // Leave balance approval form
  const [balEmployeeId, setBalEmployeeId] = useState<number>(0);
  const [balEntitled, setBalEntitled] = useState<string>("24");
  const [balCarried, setBalCarried] = useState<string>("0");

  // Sickness eAU form
  const [editingSicknessId, setEditingSicknessId] = useState<number | null>(null);
  const [confirmDeleteSickId, setConfirmDeleteSickId] = useState<number | null>(null);
  const [sickBusyId, setSickBusyId] = useState<number | null>(null);
  const [sickEmpId, setSickEmpId] = useState<number>(0);
  const [sickStartDate, setSickStartDate] = useState<string>("");
  const [sickEndDate, setSickEndDate] = useState<string>("");
  const [sickEauNumber, setSickEauNumber] = useState<string>("");
  const [hasMedCert, setHasMedCert] = useState<boolean>(true);
  const [childSick, setChildSick] = useState<boolean>(false);
  const [certificateDate, setCertificateDate] = useState<string>("");

  const [reqDayFraction, setReqDayFraction] = useState<"FULL_DAY" | "HALF_DAY_AM" | "HALF_DAY_PM">("FULL_DAY");
  // Decision, cancellation & compensatory state
  const [decisionNote, setDecisionNote] = useState<string>("");
  const [cancelModalReq, setCancelModalReq] = useState<LeaveRequest | null>(null);
  const [cancelReason, setCancelReason] = useState<string>("");
  const [cancelDecisionModal, setCancelDecisionModal] = useState<{ req: LeaveRequest; mode: "approve" | "reject" } | null>(null);
  const [cancelBusy, setCancelBusy] = useState(false);
  const [restDates, setRestDates] = useState<Record<number, string>>({});
  const [savingRestId, setSavingRestId] = useState<number | null>(null);

  const canAccessAny = canReview || canRecord || canRequest;
  const canViewSickness = canRecord || canRequest;
  const validYear = year >= 2000 && year <= 2200;
  const queryKey = canAccessAny && validYear ? `${canReview}|${canRecord}|${canRequest}|${year}|${reloadSeq}` : "";

  useEffect(() => {
    if (!queryKey) return;
    let active = true;

    Promise.all([
      getLeaveTypes(),
      getLeaveBalances(undefined, year),
      getLeaveRequests(),
      canViewSickness ? getSicknessAbsences() : Promise.resolve([] as SicknessAbsence[]),
      getCompensatoryRest(),
      canRecord ? api<EmployeeDto[]>("/workforce/employees") : Promise.resolve([] as EmployeeDto[]),
    ])
      .then(([leaveTypes, balances, requests, sicknessList, compensatoryList, employees]) => {
        if (!active) return;
        setFetched({
          key: queryKey,
          leaveTypes,
          balances,
          requests,
          sicknessList,
          compensatoryList,
          employees,
          error: null,
        });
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
  }, [queryKey, year, canViewSickness, canRecord]);

  const loading = Boolean(queryKey) && fetched.key !== queryKey;
  const leaveTypes = fetched.leaveTypes;
  const balances = fetched.balances;
  const requests = fetched.requests;
  const sicknessList = fetched.sicknessList;
  const compensatoryList = fetched.compensatoryList;
  const employees = fetched.employees;

  const activeTab = tab === "sickness" && !canViewSickness ? "balances" : tab;
  const effectiveBalEmpId = balEmployeeId || employees[0]?.employeeId || 0;
  const effectiveSickEmpId = sickEmpId || employees[0]?.employeeId || 0;

  const filteredRequests = useMemo(
    () => (reqStatusFilter === "ALL" ? requests : requests.filter((r) => r.status === reqStatusFilter)),
    [requests, reqStatusFilter],
  );

  const pendingRequestCount = useMemo(
    () => requests.filter((r) => r.status === "PENDING").length,
    [requests],
  );

  const overdueCompCount = useMemo(
    () => compensatoryList.filter((c) => c.status !== "COMPLETED" && c.isOverdue).length,
    [compensatoryList],
  );

  const openCompCount = useMemo(
    () => compensatoryList.filter((c) => c.status !== "COMPLETED").length,
    [compensatoryList],
  );

  const pendingDays = useMemo(() => {
    const map = new Map<string, number>();
    for (const request of requests) {
      if (request.status !== "PENDING") continue;
      const key = `${request.employeeId}/${request.leaveTypeId}/${request.startDate.slice(0, 4)}`;
      map.set(key, (map.get(key) ?? 0) + request.requestedDays);
    }
    return map;
  }, [requests]);

  const locale = vi ? "vi-VN" : "de-DE";
  const daysFmt = useMemo(() => new Intl.NumberFormat(locale), [locale]);
  const expiryFmt = useMemo(
    () => new Intl.DateTimeFormat(locale, { day: "2-digit", month: "2-digit", year: "numeric", timeZone: "UTC" }),
    [locale],
  );

  const carryOverDeadlineText = expiryFmt.format(new Date(Date.UTC(year, 2, 31)));

  const triggerReload = () => setReloadSeq((n) => n + 1);

  const openBalanceEditor = (prefill?: LeaveBalance) => {
    setModalError(null);
    if (prefill) {
      setBalEmployeeId(prefill.employeeId);
      setBalEntitled(String(prefill.entitledDays));
      setBalCarried(String(prefill.carriedDays));
    } else {
      setBalEmployeeId(employees[0]?.employeeId ?? 0);
      setBalEntitled("24");
      setBalCarried("0");
    }
    setShowBalanceModal(true);
  };

  const handleSaveBalance = async () => {
    if (!effectiveBalEmpId) {
      setModalError(vi ? "Vui lòng chọn nhân viên." : "Bitte Mitarbeiter wählen.");
      return;
    }
    const ent = Number(balEntitled);
    const car = Number(balCarried);
    if (Number.isNaN(ent) || ent < 0 || ent > 366 || Number.isNaN(car) || car < 0 || car > 366) {
      setModalError(vi ? "Số ngày phép phải nằm trong khoảng 0 đến 366." : "Urlaubstage müssen zwischen 0 und 366 liegen.");
      return;
    }
    setModalError(null);
    try {
      await approveLeaveBalance({
        employeeId: effectiveBalEmpId,
        year,
        entitledDays: ent,
        carriedDays: car,
      });
      setShowBalanceModal(false);
      notify(vi ? "Đã duyệt và lưu số dư phép năm." : "Urlaubskonto gespeichert.");
      triggerReload();
    } catch (e) {
      setModalError((e as Error).message);
    }
  };

  const handleCreateRequest = async () => {
    const leaveType = leaveTypes.find((type) => type.leaveCode === reqTypeCode);
    if (!leaveType) {
      setModalError(vi ? "Loại nghỉ phép đã chọn chưa được cấu hình." : "Diese Urlaubsart ist nicht verfügbar.");
      return;
    }
    if (!reqStartDate || !reqEndDate) {
      setModalError(vi ? "Vui lòng chọn ngày bắt đầu và kết thúc." : "Bitte Start- und Enddatum wählen.");
      return;
    }
    if (reqEndDate < reqStartDate) {
      setModalError(vi ? "Ngày kết thúc phải sau hoặc bằng ngày bắt đầu." : "Enddatum muss nach Startdatum liegen.");
      return;
    }
    setModalError(null);
    try {
      await createLeaveRequest({
        leaveTypeId: leaveType.leaveTypeId,
        startDate: reqStartDate,
        endDate: reqEndDate,
        reason: reqReason.trim(),
        dayFraction: reqStartDate && reqStartDate === reqEndDate ? reqDayFraction : "FULL_DAY",
      });
      setReqDayFraction("FULL_DAY");
      setShowRequestModal(false);
      setReqReason("");
      setReqStartDate("");
      setReqEndDate("");
      notify(vi ? "Đã gửi đơn xin nghỉ thành công!" : "Urlaubsantrag erfolgreich übermittelt!");
      triggerReload();
    } catch (e) {
      setModalError((e as Error).message);
    }
  };

  const openEditSickness = (s: SicknessAbsence) => {
    setEditingSicknessId(s.absenceId);
    setSickEmpId(s.employeeId);
    setSickStartDate(s.startDate);
    setSickEndDate(s.endDate);
    setSickEauNumber(s.confidentialDocumentRef || "");
    setHasMedCert(Boolean(s.hasMedicalCertificate));
    setChildSick(Boolean(s.isChildSickLeave));
    setCertificateDate(s.certificateDate || "");
    setModalError(null);
    setConfirmDeleteSickId(null);
    setShowSicknessModal(true);
  };

  const handleDeleteSickness = async (absenceId: number) => {
    setSickBusyId(absenceId);
    try {
      await deleteSicknessAbsence(absenceId);
      setConfirmDeleteSickId(null);
      notify(vi ? "Đã xóa hồ sơ nghỉ ốm và khôi phục ca liên quan." : "Krankmeldung gelöscht.");
      triggerReload();
    } catch (e) {
      notify((e as Error).message);
    } finally {
      setSickBusyId(null);
    }
  };

  const handleRecordSickness = async () => {
    if (!effectiveSickEmpId || !sickStartDate || !sickEndDate) {
      setModalError(vi ? "Vui lòng chọn nhân viên và khoảng thời gian." : "Bitte Mitarbeiter und Zeitraum wählen.");
      return;
    }
    if (sickEndDate < sickStartDate) {
      setModalError(vi ? "Ngày kết thúc phải sau hoặc bằng ngày bắt đầu." : "Enddatum muss nach Startdatum liegen.");
      return;
    }
    setModalError(null);
    const body = {
      employeeId: effectiveSickEmpId,
      startDate: sickStartDate,
      endDate: sickEndDate,
      documentRef: sickEauNumber.trim() || undefined,
      hasMedicalCertificate: hasMedCert || Boolean(sickEauNumber.trim() || certificateDate),
      isChildSickLeave: childSick,
      certificateDate: certificateDate || undefined,
    };
    try {
      if (editingSicknessId != null) {
        await updateSicknessAbsence(editingSicknessId, body);
        notify(vi ? "Đã cập nhật hồ sơ nghỉ ốm!" : "Krankmeldung aktualisiert!");
      } else {
        await recordSicknessAbsence(body);
        notify(vi ? "Đã ghi nhận nghỉ ốm eAU thành công!" : "Krankmeldung (eAU) erfolgreich erfasst!");
      }
      setShowSicknessModal(false);
      setEditingSicknessId(null);
      setSickEauNumber("");
      setCertificateDate("");
      setChildSick(false);
      setHasMedCert(true);
      triggerReload();
    } catch (e) {
      setModalError((e as Error).message);
    }
  };

  const handleDecision = async () => {
    if (!decisionModal) return;
    setModalError(null);
    try {
      if (decisionModal.action === "approve") {
        await approveLeaveRequest(decisionModal.request.leaveRequestId, decisionNote.trim() || undefined);
        notify(vi ? "Đã phê duyệt đơn nghỉ phép!" : "Urlaubsantrag genehmigt!");
      } else {
        await rejectLeaveRequest(decisionModal.request.leaveRequestId, decisionNote.trim() || undefined);
        notify(vi ? "Đã từ chối đơn nghỉ phép!" : "Urlaubsantrag abgelehnt!");
      }
      setDecisionModal(null);
      setDecisionNote("");
      triggerReload();
    } catch (e) {
      setModalError((e as Error).message);
    }
  };

  const handleCompleteCompensatory = async (item: CompensatoryRest) => {
    const restDate = restDates[item.restId];
    if (!restDate) {
      notify(vi ? "Vui lòng chọn ngày bố trí nghỉ bù." : "Bitte Datum für den Ersatzruhetag wählen.");
      return;
    }
    const dayOfWeek = new Date(`${restDate}T12:00:00Z`).getUTCDay();
    if (dayOfWeek === 0) {
      notify(
        vi
          ? "Ngày nghỉ bù phải là ngày làm việc trong tuần (Thứ 2 – Thứ 7), không tính Chủ nhật."
          : "Der Ersatzruhetag muss auf einen Werktag (Mo–Sa) fallen.",
      );
      return;
    }
    setSavingRestId(item.restId);
    try {
      await completeCompensatoryRest(item.restId, restDate);
      notify(vi ? "Đã xác nhận bố trí ngày nghỉ bù!" : "Ersatzruhetag bestätigt!");
      triggerReload();
    } catch (e) {
      notify((e as Error).message);
    } finally {
      setSavingRestId(null);
    }
  };

  const handleSubmitCancelRequest = async () => {
    if (!cancelModalReq || cancelBusy) return;
    setCancelBusy(true);
    try {
      await cancelLeaveRequest(cancelModalReq.leaveRequestId, cancelReason.trim() || undefined);
      notify(
        cancelModalReq.status === "APPROVED"
          ? (vi ? "Đã gửi yêu cầu hủy đơn đã duyệt tới Quản lý/HR." : "Stornierungsantrag eingereicht.")
          : (vi ? "Đã hủy đơn xin nghỉ chờ duyệt." : "Ausstehender Antrag storniert."),
      );
      setCancelModalReq(null);
      setCancelReason("");
      triggerReload();
    } catch (e) {
      notify((e as Error).message);
    } finally {
      setCancelBusy(false);
    }
  };

  const handleConfirmCancelDecision = async () => {
    if (!cancelDecisionModal || cancelBusy) return;
    setCancelBusy(true);
    try {
      const note = cancelReason.trim() || undefined;
      if (cancelDecisionModal.mode === "approve") {
        await approveLeaveCancellation(cancelDecisionModal.req.leaveRequestId, note);
        notify(vi ? "Đã duyệt hủy đơn & hoàn lại số dư phép / ca nháp." : "Stornierung genehmigt; Urlaubssaldo wiederhergestellt.");
      } else {
        await rejectLeaveCancellation(cancelDecisionModal.req.leaveRequestId, note);
        notify(vi ? "Đã từ chối yêu cầu hủy (đơn giữ nguyên trạng thái đã duyệt)." : "Stornierungsantrag abgelehnt.");
      }
      setCancelDecisionModal(null);
      setCancelReason("");
      triggerReload();
    } catch (e) {
      notify((e as Error).message);
    } finally {
      setCancelBusy(false);
    }
  };

  const tabItems = [
    {
      id: "balances" as const,
      label: vi ? "Số dư phép năm" : "Urlaubsanspruch",
      icon: CalendarDays,
    },
    {
      id: "requests" as const,
      label: vi ? "Đơn xin nghỉ & Phê duyệt" : "Anträge & Genehmigungen",
      icon: FileText,
      badge: pendingRequestCount,
    },
    ...(canViewSickness
      ? [
          {
            id: "sickness" as const,
            label: vi ? "Nghỉ ốm" : "Krankmeldungen",
            icon: HeartPulse,
          },
        ]
      : []),
    {
      id: "compensatory" as const,
      label: vi ? "Hạn nghỉ bù" : "Ersatzruhetage",
      icon: Clock,
      badge: overdueCompCount,
    },
  ];

  const VERIFY_LABELS: Record<string, { vi: string; de: string }> = {
    PENDING: { vi: "Chờ xác minh", de: "Ausstehend" },
    VERIFIED: { vi: "Đã xác minh", de: "Verifiziert" },
    REJECTED: { vi: "Từ chối", de: "Abgelehnt" },
  };

  return (
    <div className="ui-page">
      <PageHeroBar
        actions={
          <>
            {canRequest && (
              <button
                type="button"
                onClick={() => {
                  setModalError(null);
                  setShowRequestModal(true);
                }}
                className="ui-btn ui-btn-primary"
              >
                <Plus size={16} aria-hidden="true" />
                <span>{vi ? "Nộp đơn xin nghỉ" : "Urlaubsantrag stellen"}</span>
              </button>
            )}
            {canRecord && (
              <>
                <button
                  type="button"
                  onClick={() => openBalanceEditor()}
                  className="ui-btn ui-btn-secondary"
                >
                  <SlidersHorizontal size={15} aria-hidden="true" />
                  <span>{vi ? "Cấp / Duyệt phép năm" : "Urlaubskonto pflegen"}</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setEditingSicknessId(null);
                    setSickStartDate("");
                    setSickEndDate("");
                    setSickEauNumber("");
                    setCertificateDate("");
                    setChildSick(false);
                    setHasMedCert(true);
                    setModalError(null);
                    setShowSicknessModal(true);
                  }}
                  className="ui-btn ui-btn-secondary border-[var(--ops-danger)] text-[var(--ops-danger)]"
                >
                  <HeartPulse size={15} aria-hidden="true" />
                  <span>{vi ? "Ghi nhận nghỉ ốm eAU" : "Krankmeldung (eAU)"}</span>
                </button>
              </>
            )}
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

      {fetched.error && <ModalAlert tone="danger" message={fetched.error} />}

      <KpiStrip columns={4}>
        <KpiCard
          label={vi ? "Tiêu chuẩn phép tối thiểu" : "Gesetzlicher Mindesturlaub"}
          value={`20 – 24 ${vi ? "ngày" : "Tage"}`}
          hint={vi ? "24 ngày (tuần 6 ngày) / 20 ngày (tuần 5 ngày)" : "Bezogen auf Werktage"}
          icon={CalendarDays}
          tone="brand"
        />
        <KpiCard
          label={vi ? "Hạn phép chuyển tiếp" : "Übertragungsfrist"}
          value={carryOverDeadlineText}
          hint={
            vi
              ? `Phép tồn năm ${year - 1} dùng hết đến 31/03/${year}`
              : `Resturlaub aus ${year - 1} verfällt am 31.03.${year}`
          }
          icon={Clock}
          tone="warn"
        />
        <KpiCard
          label={vi ? "Đơn xin nghỉ chờ duyệt" : "Offene Urlaubsanträge"}
          value={pendingRequestCount}
          hint={`${requests.length} ${vi ? "tổng số đơn" : "Anträge gesamt"}`}
          icon={FileText}
          tone={pendingRequestCount > 0 ? "info" : "success"}
          onClick={() => setTab("requests")}
          active={activeTab === "requests"}
        />
        <KpiCard
          label={vi ? "Nghĩa vụ nghỉ bù mở" : "Offene Ersatzruhetage"}
          value={openCompCount}
          hint={
            overdueCompCount > 0
              ? (vi ? `${overdueCompCount} khoản đã quá hạn!` : `${overdueCompCount} überfällig!`)
              : (vi ? "Đúng hạn" : "Fristgerecht")
          }
          icon={AlertTriangle}
          tone={overdueCompCount > 0 ? "danger" : openCompCount > 0 ? "warn" : "success"}
          onClick={() => setTab("compensatory")}
          active={activeTab === "compensatory"}
        />
      </KpiStrip>

      <SegmentedTabs
        ariaLabel={vi ? "Mục quản lý nghỉ phép" : "Urlaubsverwaltung"}
        value={activeTab}
        onChange={setTab}
        tabs={tabItems}
      />

      {/* Tab 1: Balances */}
      {activeTab === "balances" && (
        <div className="space-y-4">
          {(canReview || canRequest || canRecord) && (
            <FilterToolbar
              left={
                <label className="flex items-center gap-2 text-xs font-semibold text-[var(--muted)]">
                  <span>{vi ? "Năm phép" : "Urlaubsjahr"}</span>
                  <input
                    type="number"
                    min={2000}
                    max={2200}
                    value={year}
                    onChange={(event) => setYear(Number(event.target.value))}
                    className="ui-input w-28 tabular-nums"
                  />
                </label>
              }
              right={
                <span className="text-xs text-[var(--muted)] tabular-nums">
                  {balances.length} {vi ? "bản ghi số dư" : "Konten"} · {leaveTypes.length} {vi ? "loại phép" : "Urlaubsarten"}
                </span>
              }
            />
          )}

          <section className="balance-panel ui-table-card">
            <header className="px-5 py-3.5 border-b border-[var(--line)] flex flex-wrap items-center justify-between gap-2 bg-[var(--surface-soft)]">
              <div>
                <h3 id="balance-table-title" className="text-sm font-bold text-[var(--ink)]">
                  {vi ? `Số dư phép nhân viên · ${year}` : `Urlaubskonten · ${year}`}
                </h3>
                <p className="text-xs text-[var(--muted)]">{vi ? "Đơn vị tính bằng ngày" : "Angaben in Tagen"}</p>
              </div>
              <span className="text-xs font-semibold text-[var(--muted)] tabular-nums">
                {balances.length} {vi ? "bản ghi" : "Einträge"}
              </span>
            </header>
            <div className="table-scroll ui-table-scroll" role="region" aria-labelledby="balance-table-title" tabIndex={0}>
              <table aria-labelledby="balance-table-title" className="balance-table ui-table">
                <thead>
                  <tr>
                    <th scope="col">{vi ? "Nhân viên" : "Mitarbeiter"}</th>
                    <th scope="col">{vi ? "Loại phép" : "Urlaubsart"}</th>
                    <th scope="col">{vi ? "Được hưởng" : "Anspruch"}</th>
                    <th scope="col">{vi ? "Chuyển sang" : "Übertrag"}</th>
                    <th scope="col">{vi ? "Đã nghỉ" : "Genommen"}</th>
                    <th scope="col">{vi ? "Đang chờ duyệt" : "Beantragt"}</th>
                    <th scope="col">{vi ? "Còn lại" : "Resturlaub"}</th>
                    <th scope="col">{vi ? "Hạn sử dụng" : "Verfall"}</th>
                    {canRecord && <th scope="col">{vi ? "Điều chỉnh" : "Aktion"}</th>}
                  </tr>
                </thead>
                <tbody>
                  {balances.length === 0 ? (
                    <tr>
                      <td colSpan={canRecord ? 9 : 8} className="py-10 text-center text-[var(--muted)]">
                        {loading
                          ? (vi ? "Đang tải số dư phép..." : "Lade Urlaubskonten...")
                          : (vi ? "Chưa có dữ liệu số dư phép cho năm đã chọn." : "Keine Urlaubskonten vorhanden.")}
                      </td>
                    </tr>
                  ) : (
                    balances.map((b) => (
                      <tr key={b.balanceId}>
                        <th scope="row" className="font-normal">
                          <span className="table-prose font-semibold text-[var(--ink)]">{b.employeeName}</span>
                          <small className="table-subline block text-xs font-mono text-[var(--muted)]">
                            {b.employeeCode}
                          </small>
                        </th>
                        <td>
                          <span className="table-prose">{formatLeaveTypeName(leaveTypes.find((lt) => lt.leaveTypeId === b.leaveTypeId)?.leaveCode, b.leaveTypeName, vi)}</span>
                        </td>
                        <td className="tabular-nums">{daysFmt.format(b.entitledDays)}</td>
                        <td className="tabular-nums">{daysFmt.format(b.carriedDays)}</td>
                        <td className="tabular-nums">{daysFmt.format(b.usedDays)}</td>
                        <td className="tabular-nums">
                          {daysFmt.format(pendingDays.get(`${b.employeeId}/${b.leaveTypeId}/${b.leaveYear}`) ?? 0)}
                        </td>
                        <td className="balance-remaining font-bold text-[var(--ops-accent)] tabular-nums">
                          {daysFmt.format(b.remainingDays)}
                        </td>
                        <td className="tabular-nums">
                          {b.expiryDate ? expiryFmt.format(new Date(`${b.expiryDate}T00:00:00Z`)) : "—"}
                        </td>
                        {canRecord && (
                          <td>
                            <button
                              type="button"
                              onClick={() => openBalanceEditor(b)}
                              className="ui-btn ui-btn-secondary ui-btn-sm whitespace-nowrap"
                            >
                              {vi ? "Cập nhật" : "Anpassen"}
                            </button>
                          </td>
                        )}
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </section>
        </div>
      )}

      {/* Tab 2: Requests & Approvals */}
      {activeTab === "requests" && (
        <div className="space-y-4">
          <FilterToolbar
            left={
              <div className="flex items-center gap-2">
                <Filter size={14} className="text-[var(--muted)]" aria-hidden="true" />
                <select
                  aria-label={vi ? "Lọc trạng thái đơn" : "Antragsstatus filtern"}
                  value={reqStatusFilter}
                  onChange={(e) => setReqStatusFilter(e.target.value as typeof reqStatusFilter)}
                  className="ui-select"
                >
                  <option value="ALL">{vi ? "Tất cả trạng thái" : "Alle Status"}</option>
                  <option value="PENDING">{vi ? "Chờ duyệt" : "Ausstehend"}</option>
                  <option value="APPROVED">{vi ? "Đã duyệt" : "Genehmigt"}</option>
                  <option value="REJECTED">{vi ? "Từ chối" : "Abgelehnt"}</option>
                  <option value="CANCEL_REQUESTED">{vi ? "Chờ duyệt hủy" : "Storno angefragt"}</option>
                  <option value="CANCELLED">{vi ? "Đã hủy" : "Storniert"}</option>
                </select>
              </div>
            }
            right={
              <span className="text-xs text-[var(--muted)] tabular-nums">
                {filteredRequests.length} {vi ? "đơn" : "Anträge"}
              </span>
            }
          />

          <div className="ui-table-card">
            <div className="ui-table-scroll">
              <table className="ui-table">
                <thead>
                  <tr>
                    <th scope="col">{vi ? "Mã đơn" : "ID"}</th>
                    <th scope="col">{vi ? "Nhân viên" : "Mitarbeiter"}</th>
                    <th scope="col">{vi ? "Loại nghỉ" : "Art"}</th>
                    <th scope="col">{vi ? "Thời gian" : "Zeitraum"}</th>
                    <th scope="col">{vi ? "Số ngày" : "Tage"}</th>
                    <th scope="col">{vi ? "Lý do & Ghi chú" : "Grund & Notiz"}</th>
                    <th scope="col">{vi ? "Trạng thái" : "Status"}</th>
                    <th scope="col">{vi ? "Thao tác" : "Aktionen"}</th>
                  </tr>
                </thead>
                <tbody>
                  {filteredRequests.length === 0 ? (
                    <tr>
                      <td colSpan={8} className="py-10 text-center text-[var(--muted)]">
                        {vi ? "Chưa có đơn xin nghỉ phép nào" : "Keine Urlaubsanträge vorhanden"}
                      </td>
                    </tr>
                  ) : (
                    filteredRequests.map((r) => {
                      const isPending = r.status === "PENDING";
                      const isCancelRequested = r.status === "CANCEL_REQUESTED";
                      const canCancelThis = r.status === "PENDING" || r.status === "APPROVED";
                      const isOwnRequest = selfEmployeeId != null && r.employeeId === selfEmployeeId;
                      return (
                        <tr key={r.leaveRequestId}>
                          <td className="font-mono text-xs">#{r.leaveRequestId}</td>
                          <td>
                            <div className="font-semibold text-[var(--ink)]">{r.employeeName}</div>
                            <div className="text-xs font-mono text-[var(--muted)]">{r.employeeCode}</div>
                          </td>
                          <td>
                            <StatusBadge tone="neutral">{formatLeaveTypeName(r.leaveTypeCode, r.leaveTypeName, vi)}</StatusBadge>
                          </td>
                          <td className="tabular-nums font-mono text-xs whitespace-nowrap">
                            <div>{r.startDate} → {r.endDate}</div>
                            {r.dayFraction && r.dayFraction !== "FULL_DAY" && (
                              <StatusBadge tone="info" className="mt-1">
                                {r.dayFraction === "HALF_DAY_AM"
                                  ? (vi ? "Nửa ngày sáng (0.5)" : "Halbtags Vormittag (0,5)")
                                  : (vi ? "Nửa ngày chiều (0.5)" : "Halbtags Nachmittag (0,5)")}
                              </StatusBadge>
                            )}
                          </td>
                          <td className="font-semibold tabular-nums">
                            {daysFmt.format(r.requestedDays)} {vi ? "ngày" : "T."}
                          </td>
                          <td className="min-w-[11rem] max-w-xs">
                            <div className="ui-cell-prose text-xs text-[var(--ink)]">{r.reason || "—"}</div>
                            {r.reviewNotes && (
                              <div className="ui-cell-prose text-xs text-[var(--muted)] mt-0.5">
                                {vi ? "Phản hồi:" : "Notiz:"} {r.reviewNotes}
                              </div>
                            )}
                          </td>
                          <td>
                            <StatusBadge
                              tone={
                                r.status === "APPROVED"
                                  ? "success"
                                  : r.status === "REJECTED"
                                    ? "danger"
                                    : r.status === "CANCEL_REQUESTED"
                                      ? "violet"
                                      : r.status === "CANCELLED"
                                        ? "neutral"
                                        : "warn"
                              }
                            >
                              {r.status === "PENDING"
                                ? (vi ? "Chờ duyệt" : "Ausstehend")
                                : r.status === "APPROVED"
                                  ? (vi ? "Đã duyệt" : "Genehmigt")
                                  : r.status === "REJECTED"
                                    ? (vi ? "Từ chối" : "Abgelehnt")
                                    : r.status === "CANCEL_REQUESTED"
                                      ? (vi ? "Chờ duyệt hủy" : "Storno angefragt")
                                      : r.status === "CANCELLED"
                                        ? (vi ? "Đã hủy" : "Storniert")
                                        : r.status}
                            </StatusBadge>
                          </td>
                          <td className="min-w-[165px]">
                            <div className="flex flex-wrap items-center justify-center gap-1.5 [&>.ui-btn]:min-w-[4.75rem]">
                              {isPending && canReview && (
                                <>
                                  <button
                                    type="button"
                                    disabled={isOwnRequest}
                                    title={
                                      isOwnRequest
                                        ? vi
                                          ? "Vi phạm SoD: Không thể tự duyệt đơn của chính mình"
                                          : "SoD: Keine Selbstgenehmigung"
                                        : ""
                                    }
                                    onClick={() => {
                                      setModalError(null);
                                      setDecisionModal({ request: r, action: "approve" });
                                    }}
                                    className="ui-btn ui-btn-primary ui-btn-sm"
                                  >
                                    <Check size={13} aria-hidden="true" />
                                    <span>{vi ? "Duyệt" : "Genehmigen"}</span>
                                  </button>
                                  <button
                                    type="button"
                                    disabled={isOwnRequest}
                                    title={
                                      isOwnRequest
                                        ? vi
                                          ? "Vi phạm SoD: Không thể tự xử lý đơn của chính mình"
                                          : "SoD: Keine Selbstentscheidung"
                                        : ""
                                    }
                                    onClick={() => {
                                      setModalError(null);
                                      setDecisionModal({ request: r, action: "reject" });
                                    }}
                                    className="ui-btn ui-btn-secondary ui-btn-sm"
                                  >
                                    {vi ? "Từ chối" : "Ablehnen"}
                                  </button>
                                </>
                              )}
                              {isCancelRequested && canReview && (
                                <>
                                  <button
                                    type="button"
                                    disabled={isOwnRequest}
                                    title={isOwnRequest ? (vi ? "Vi phạm SoD" : "SoD-Sperre") : ""}
                                    onClick={() => {
                                      setCancelReason("");
                                      setCancelDecisionModal({ req: r, mode: "approve" });
                                    }}
                                    className="ui-btn ui-btn-primary ui-btn-sm"
                                  >
                                    {vi ? "Duyệt hủy" : "Storno freigeben"}
                                  </button>
                                  <button
                                    type="button"
                                    disabled={isOwnRequest}
                                    title={isOwnRequest ? (vi ? "Vi phạm SoD" : "SoD-Sperre") : ""}
                                    onClick={() => {
                                      setCancelReason("");
                                      setCancelDecisionModal({ req: r, mode: "reject" });
                                    }}
                                    className="ui-btn ui-btn-secondary ui-btn-sm"
                                  >
                                    {vi ? "Từ chối hủy" : "Storno ablehnen"}
                                  </button>
                                </>
                              )}
                              {canCancelThis && (isOwnRequest || canReview || canRecord) && (
                                <button
                                  type="button"
                                  onClick={() => {
                                    setCancelReason("");
                                    setCancelModalReq(r);
                                  }}
                                  className="ui-btn ui-btn-secondary ui-btn-sm"
                                >
                                  {vi ? "Hủy đơn" : "Stornieren"}
                                </button>
                              )}
                              {!isPending && !isCancelRequested && !canCancelThis && (
                                <span className="text-xs text-[var(--muted)]">
                                  {r.reviewedByName ? r.reviewedByName : "—"}
                                </span>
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

      {/* Tab 3: Sickness Absences */}
      {activeTab === "sickness" && canViewSickness && (
        <div className="space-y-4">
          <div className="ui-table-card">
            <div className="ui-table-scroll">
              <table className="ui-table">
                <thead>
                  <tr>
                    <th scope="col">{vi ? "Mã hồ sơ" : "ID"}</th>
                    <th scope="col">{vi ? "Nhân viên" : "Mitarbeiter"}</th>
                    <th scope="col">{vi ? "Thời gian & Số ngày" : "Zeitraum & Dauer"}</th>
                    <th scope="col">{vi ? "Chứng từ eAU / AU" : "eAU / Nachweis"}</th>
                    <th scope="col">{vi ? "Phân loại" : "Art"}</th>
                    <th scope="col">{vi ? "Hưởng lương" : "Entgeltfortzahlung"}</th>
                    <th scope="col">{vi ? "Trạng thái" : "Status"}</th>
                    {canRecord && <th scope="col">{vi ? "Thao tác" : "Aktionen"}</th>}
                  </tr>
                </thead>
                <tbody>
                  {sicknessList.length === 0 ? (
                    <tr>
                      <td colSpan={canRecord ? 8 : 7} className="py-10 text-center text-[var(--muted)]">
                        {vi ? "Chưa có bản ghi nghỉ ốm nào" : "Keine Krankmeldungen vorhanden"}
                      </td>
                    </tr>
                  ) : (
                    sicknessList.map((s) => (
                      <tr key={s.absenceId}>
                        <td className="font-mono text-xs">#{s.absenceId}</td>
                        <td>
                          <div className="font-semibold text-[var(--ink)]">{s.employeeName}</div>
                          <div className="text-xs font-mono text-[var(--muted)]">{s.employeeCode}</div>
                        </td>
                        <td className="tabular-nums text-xs">
                          <div className="font-mono font-semibold">
                            {s.startDate} → {s.endDate}
                          </div>
                          {s.durationDays != null && (
                            <div className="text-[var(--muted)] mt-0.5">
                              {s.durationDays} {vi ? "ngày lịch" : "Kalendertage"}
                            </div>
                          )}
                        </td>
                        <td className="text-xs">
                          <div className="font-mono">{s.confidentialDocumentRef || "—"}</div>
                          {s.certificateDate && (
                            <div className="text-[var(--muted)] mt-0.5">
                              {vi ? "Ngày cấp:" : "Datum:"} {s.certificateDate}
                            </div>
                          )}
                        </td>
                        <td>
                          <StatusBadge tone={s.isChildSickLeave ? "violet" : "neutral"}>
                            {s.isChildSickLeave
                              ? (vi ? "Chăm con ốm" : "Kind krank")
                              : (vi ? "Nghỉ ốm" : "Krankheit")}
                          </StatusBadge>
                        </td>
                        <td>
                          {s.isContinuedPayEligible ? (
                            <StatusBadge tone="success" icon={CheckCircle2}>
                              {s.grossPayImpactPercent != null
                                ? `${s.grossPayImpactPercent}% EntgFG`
                                : (vi ? "100% lương" : "100 % LFZ")}
                            </StatusBadge>
                          ) : (
                            <StatusBadge tone="warn">
                              {vi ? "BHYT chi trả (Krankengeld)" : "Krankengeld"}
                            </StatusBadge>
                          )}
                          {s.notes && <div className="ui-cell-prose text-xs text-[var(--muted)] mt-1 max-w-xs mx-auto">{s.notes}</div>}
                        </td>
                        <td>
                          <StatusBadge tone={s.verificationStatus === "VERIFIED" ? "success" : s.verificationStatus === "REJECTED" ? "danger" : s.hasMedicalCertificate ? "info" : "neutral"}>
                            {VERIFY_LABELS[s.verificationStatus]?.[lang] ?? s.verificationStatus}
                          </StatusBadge>
                        </td>
                        {canRecord && (
                          <td>
                            {confirmDeleteSickId === s.absenceId ? (
                              <div className="flex flex-wrap gap-1 justify-center">
                                <button
                                  type="button"
                                  disabled={sickBusyId === s.absenceId}
                                  onClick={() => void handleDeleteSickness(s.absenceId)}
                                  className="ui-btn ui-btn-sm"
                                  style={{ background: "#b4473a", color: "#fff", border: "1px solid #9c362a" }}
                                >
                                  <Trash2 size={13} />
                                  {vi ? "Xác nhận xóa" : "Löschen"}
                                </button>
                                <button
                                  type="button"
                                  disabled={sickBusyId === s.absenceId}
                                  onClick={() => setConfirmDeleteSickId(null)}
                                  className="ui-btn ui-btn-secondary ui-btn-sm"
                                >
                                  {vi ? "Hủy" : "Nein"}
                                </button>
                              </div>
                            ) : (
                              <div className="flex flex-wrap gap-1.5 justify-center">
                                <button
                                  type="button"
                                  aria-label={vi ? `Chỉnh sửa nghỉ ốm #${s.absenceId}` : `Krankmeldung #${s.absenceId} bearbeiten`}
                                  onClick={() => openEditSickness(s)}
                                  className="ui-btn ui-btn-secondary ui-btn-sm"
                                >
                                  <Pencil size={13} />
                                  {vi ? "Chỉnh sửa" : "Bearbeiten"}
                                </button>
                                <button
                                  type="button"
                                  aria-label={vi ? `Xóa nghỉ ốm #${s.absenceId}` : `Krankmeldung #${s.absenceId} löschen`}
                                  onClick={() => setConfirmDeleteSickId(s.absenceId)}
                                  className="ui-btn ui-btn-secondary ui-btn-sm"
                                  style={{ color: "#b4473a", borderColor: "rgba(180, 71, 58, 0.28)" }}
                                >
                                  <Trash2 size={13} />
                                  {vi ? "Xóa" : "Löschen"}
                                </button>
                              </div>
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
        </div>
      )}

      {/* Tab 4: Compensatory Rest */}
      {activeTab === "compensatory" && (
        <div className="space-y-4">
          {compensatoryList.length === 0 ? (
            <EmptyPanel
              icon={Clock}
              title={vi ? "Không có nghĩa vụ nghỉ bù đang mở" : "Keine Ausgleichstage vorhanden"}
              description={
                vi
                  ? "Khi duyệt ca làm việc Chủ nhật hoặc Ngày lễ, hệ thống sẽ tự tạo nghĩa vụ nghỉ bù tại đây."
                  : "Bei Freigabe von Sonn- oder Feiertagsschichten werden Ausgleichspflichten automatisch erfasst."
              }
            />
          ) : (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                  <thead>
                    <tr>
                      <th scope="col">{vi ? "Nhân viên" : "Mitarbeiter"}</th>
                      <th scope="col">{vi ? "Ngày trực & Nguồn" : "Einsatz & Grund"}</th>
                      <th scope="col">{vi ? "Hạn chót" : "Frist"}</th>
                      <th scope="col">{vi ? "Tình trạng" : "Status"}</th>
                      <th scope="col">{vi ? "Bố trí nghỉ (T2–T7)" : "Ersatzruhetag (Mo–Sa)"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {compensatoryList.map((c) => {
                      const isDone = c.status === "COMPLETED";
                      return (
                        <tr key={c.restId}>
                          <td>
                            <div className="font-semibold text-[var(--ink)]">{c.employeeName || `EMP-${c.employeeId}`}</div>
                            <div className="font-mono text-xs text-[var(--muted)]">#{c.restId}</div>
                          </td>
                          <td className="space-y-1">
                            <div className="font-mono text-xs tabular-nums">{c.relatedWorkDate}</div>
                            <StatusBadge
                              tone={
                                c.restKind === "SUNDAY_COMPENSATION"
                                  ? "info"
                                  : c.restKind === "REST_10H_COMPENSATION"
                                    ? "warn"
                                    : "violet"
                              }
                            >
                              {c.restKind === "SUNDAY_COMPENSATION"
                                ? (vi ? "Chủ nhật (2 tuần)" : "Sonntag (2 W.)")
                                : c.restKind === "REST_10H_COMPENSATION"
                                  ? (vi ? "Bù nghỉ 12h (4 tuần)" : "Ausgleich 12h (4 W.)")
                                  : (vi ? "Ngày lễ (8 tuần)" : "Feiertag (8 W.)")}
                            </StatusBadge>
                          </td>
                          <td className="tabular-nums space-y-1">
                            <div className="font-mono text-xs">{c.deadlineDate}</div>
                            {!isDone && (
                              c.isOverdue ? (
                                <StatusBadge tone="danger" icon={AlertTriangle}>
                                  {vi ? "Quá hạn!" : "Überfällig!"}
                                </StatusBadge>
                              ) : (
                                <StatusBadge tone={c.daysUntilDeadline <= 5 ? "warn" : "success"}>
                                  {vi ? `Còn ${c.daysUntilDeadline} ngày` : `Noch ${c.daysUntilDeadline} T.`}
                                </StatusBadge>
                              )
                            )}
                          </td>
                          <td>
                            <StatusBadge tone={isDone ? "success" : "warn"} icon={isDone ? CheckCircle2 : Clock}>
                              {isDone ? (vi ? `Đã nghỉ ${c.restDate ?? ""}` : `Gewährt ${c.restDate ?? ""}`) : (vi ? "Chưa bố trí" : "Offen")}
                            </StatusBadge>
                          </td>
                          <td>
                            {canReview && !isDone ? (
                              <div className="flex flex-wrap items-center gap-2">
                                <input
                                  type="date"
                                  aria-label={vi ? "Ngày nghỉ bù" : "Ersatzruhetag"}
                                  min={addCalendarDays(c.relatedWorkDate, 1)}
                                  max={c.deadlineDate}
                                  value={restDates[c.restId] ?? ""}
                                  onChange={(e) =>
                                    setRestDates((prev) => ({ ...prev, [c.restId]: e.target.value }))
                                  }
                                  className="ui-input"
                                />
                                <button
                                  type="button"
                                  disabled={!restDates[c.restId] || savingRestId === c.restId}
                                  onClick={() => void handleCompleteCompensatory(c)}
                                  className="ui-btn ui-btn-primary ui-btn-sm whitespace-nowrap"
                                >
                                  {savingRestId === c.restId
                                    ? (vi ? "Đang lưu..." : "Speichert...")
                                    : (vi ? "Xác nhận" : "Gewähren")}
                                </button>
                              </div>
                            ) : (
                              <span className="text-xs text-[var(--muted)]">{c.restDate ?? "—"}</span>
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
      )}

      {/* Modal: Approve / Update Annual Balance (HR only) */}
      {showBalanceModal && (
        <DraftModal
          title={vi ? `Cấp & duyệt số dư phép · ${year}` : `Urlaubskonto genehmigen · ${year}`}
          action={vi ? "Duyệt số dư" : "Urlaubskonto genehmigen"}
          values={[effectiveBalEmpId, balEntitled, balCarried]}
          onSubmit={handleSaveBalance}
          onClose={() => {
            setShowBalanceModal(false);
            setModalError(null);
          }}
        >
          <div className="space-y-3 text-sm">
            <ModalAlert tone="danger" message={modalError} onDismiss={() => setModalError(null)} />
            <div>
              <label htmlFor="leave-bal-employee" className="ui-field-label">
                {vi ? "Nhân viên *" : "Mitarbeiter *"}
              </label>
              <select
                id="leave-bal-employee"
                value={effectiveBalEmpId}
                onChange={(e) => setBalEmployeeId(Number(e.target.value))}
                className="ui-select w-full"
              >
                {employees.map((emp) => (
                  <option key={emp.employeeId} value={emp.employeeId}>
                    {emp.displayName} ({emp.employeeCode})
                  </option>
                ))}
              </select>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="leave-bal-entitled" className="ui-field-label">
                  {vi ? "Ngày phép được cấp (Anspruch) *" : "Anspruch (Tage) *"}
                </label>
                <input
                  id="leave-bal-entitled"
                  type="number"
                  step="0.5"
                  min="0"
                  max="366"
                  required
                  value={balEntitled}
                  onChange={(e) => setBalEntitled(e.target.value)}
                  className="ui-input w-full"
                />
              </div>
              <div>
                <label htmlFor="leave-bal-carried" className="ui-field-label">
                  {vi ? `Chuyển sang từ ${year - 1} (Übertrag)` : `Übertrag aus ${year - 1}`}
                </label>
                <input
                  id="leave-bal-carried"
                  type="number"
                  step="0.5"
                  min="0"
                  max="366"
                  required
                  value={balCarried}
                  onChange={(e) => setBalCarried(e.target.value)}
                  className="ui-input w-full"
                />
              </div>
            </div>
            <div className="ui-field-hint">
              {vi
                ? `Số ngày chuyển sang sẽ tự động hết hạn vào ngày ${carryOverDeadlineText}.`
                : `Übertragener Resturlaub verfällt zum ${carryOverDeadlineText}.`}
            </div>
          </div>
        </DraftModal>
      )}

      {/* Modal: New Leave Request */}
      {showRequestModal && (
        <DraftModal
          title={vi ? "Tạo đơn xin nghỉ phép" : "Neuen Urlaubsantrag stellen"}
          action={vi ? "Gửi đơn" : "Antrag einreichen"}
          values={[reqTypeCode, reqStartDate, reqEndDate, reqReason]}
          onSubmit={handleCreateRequest}
          onClose={() => {
            setShowRequestModal(false);
            setModalError(null);
            setReqTypeCode("ANNUAL");
            setReqStartDate("");
            setReqEndDate("");
            setReqReason("");
          }}
        >
          <div className="space-y-3 text-sm">
            <ModalAlert tone="danger" message={modalError} onDismiss={() => setModalError(null)} />
            <div>
              <label htmlFor="leave-reqTypeCode" className="ui-field-label">
                {vi ? "Loại nghỉ" : "Urlaubsart"}
              </label>
              <select
                id="leave-reqTypeCode"
                value={reqTypeCode}
                onChange={(e) => setReqTypeCode(e.target.value)}
                className="ui-select w-full"
              >
                {(leaveTypes.length > 0
                  ? leaveTypes.filter((t) => !["SICK", "CHILD_SICK", "COMP_REST"].includes(t.leaveCode))
                  : [
                      { leaveCode: "ANNUAL", nameVi: "Nghỉ phép năm", nameDe: "Erholungsurlaub" },
                      { leaveCode: "UNPAID", nameVi: "Nghỉ không lương", nameDe: "Unbezahlter Urlaub" },
                    ]
                ).map((t) => (
                  <option key={t.leaveCode} value={t.leaveCode}>
                    {vi ? t.nameVi || t.nameDe : t.nameDe}
                  </option>
                ))}
              </select>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="leave-reqStartDate" className="ui-field-label">
                  {vi ? "Từ ngày *" : "Von *"}
                </label>
                <input
                  id="leave-reqStartDate"
                  type="date"
                  required
                  value={reqStartDate}
                  onChange={(e) => setReqStartDate(e.target.value)}
                  className="ui-input w-full"
                />
              </div>
              <div>
                <label htmlFor="leave-reqEndDate" className="ui-field-label">
                  {vi ? "Đến ngày *" : "Bis *"}
                </label>
                <input
                  id="leave-reqEndDate"
                  type="date"
                  required
                  min={reqStartDate || undefined}
                  value={reqEndDate}
                  onChange={(e) => setReqEndDate(e.target.value)}
                  className="ui-input w-full"
                />
              </div>
            </div>

            {reqStartDate && reqStartDate === reqEndDate && (
              <div>
                <label htmlFor="leave-reqDayFraction" className="ui-field-label">
                  {vi ? "Thời lượng trong ngày" : "Tagesanteil"}
                </label>
                <select
                  id="leave-reqDayFraction"
                  value={reqDayFraction}
                  onChange={(e) => setReqDayFraction(e.target.value as typeof reqDayFraction)}
                  className="ui-select w-full"
                >
                  <option value="FULL_DAY">{vi ? "Cả ngày (1.0 ngày)" : "Ganzer Tag (1,0 T.)"}</option>
                  <option value="HALF_DAY_AM">{vi ? "Nửa ngày sáng (0.5 ngày · Trước 13:00)" : "Vormittag (0,5 T. · bis 13:00)"}</option>
                  <option value="HALF_DAY_PM">{vi ? "Nửa ngày chiều (0.5 ngày · Từ 13:00)" : "Nachmittag (0,5 T. · ab 13:00)"}</option>
                </select>
              </div>
            )}

            <div>
              <label htmlFor="leave-reqReason" className="ui-field-label">
                {vi ? "Lý do xin nghỉ" : "Begründung"}
              </label>
              <textarea
                id="leave-reqReason"
                value={reqReason}
                onChange={(e) => setReqReason(e.target.value)}
                rows={2}
                placeholder={vi ? "Ví dụ: Nghỉ du lịch cùng gia đình..." : "Grund des Antrags..."}
                className="ui-textarea w-full"
              />
            </div>
          </div>
        </DraftModal>
      )}

      {/* Modal: Record / Edit Sickness Absence */}
      {showSicknessModal && (
        <DraftModal
          title={
            editingSicknessId != null
              ? (vi ? "Chỉnh sửa hồ sơ nghỉ ốm" : "Krankmeldung bearbeiten")
              : (vi ? "Ghi nhận Nghỉ ốm eAU (EntgFG)" : "Krankmeldung erfassen (eAU)")
          }
          action={vi ? "Lưu nghỉ ốm" : "Krankmeldung speichern"}
          values={[effectiveSickEmpId, sickStartDate, sickEndDate, sickEauNumber, childSick, hasMedCert, certificateDate]}
          onSubmit={handleRecordSickness}
          onClose={() => {
            setShowSicknessModal(false);
            setEditingSicknessId(null);
            setModalError(null);
            setSickEmpId(employees[0]?.employeeId ?? 0);
            setSickStartDate("");
            setSickEndDate("");
            setSickEauNumber("");
            setChildSick(false);
            setHasMedCert(true);
            setCertificateDate("");
          }}
        >
          <div className="space-y-3 text-sm">
            <ModalAlert tone="danger" message={modalError} onDismiss={() => setModalError(null)} />
            <div>
              <label htmlFor="leave-sickEmpId" className="ui-field-label">
                {vi ? "Nhân viên *" : "Mitarbeiter *"}
              </label>
              <select
                id="leave-sickEmpId"
                disabled={editingSicknessId != null}
                value={effectiveSickEmpId}
                onChange={(e) => setSickEmpId(Number(e.target.value))}
                className="ui-select w-full"
              >
                {employees.map((emp) => (
                  <option key={emp.employeeId} value={emp.employeeId}>
                    {emp.displayName} ({emp.employeeCode})
                  </option>
                ))}
              </select>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="leave-sickStartDate" className="ui-field-label">
                  {vi ? "Từ ngày *" : "Von *"}
                </label>
                <input
                  id="leave-sickStartDate"
                  type="date"
                  required
                  value={sickStartDate}
                  onChange={(e) => setSickStartDate(e.target.value)}
                  className="ui-input w-full"
                />
              </div>
              <div>
                <label htmlFor="leave-sickEndDate" className="ui-field-label">
                  {vi ? "Đến ngày *" : "Bis *"}
                </label>
                <input
                  id="leave-sickEndDate"
                  type="date"
                  required
                  min={sickStartDate || undefined}
                  value={sickEndDate}
                  onChange={(e) => setSickEndDate(e.target.value)}
                  className="ui-input w-full"
                />
              </div>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div>
                <label htmlFor="leave-sickEauNumber" className="ui-field-label">
                  {vi ? "Mã tra cứu eAU từ BHYT" : "eAU-Referenznummer"}
                </label>
                <input
                  id="leave-sickEauNumber"
                  type="text"
                  value={sickEauNumber}
                  onChange={(e) => setSickEauNumber(e.target.value)}
                  placeholder="eAU-2026-TK-..."
                  className="ui-input w-full font-mono text-xs"
                />
              </div>
              <div>
                <label htmlFor="leave-certDate" className="ui-field-label">
                  {vi ? "Ngày chứng từ y tế" : "Nachweisdatum"}
                </label>
                <input
                  id="leave-certDate"
                  type="date"
                  value={certificateDate}
                  onChange={(e) => setCertificateDate(e.target.value)}
                  className="ui-input w-full"
                />
              </div>
            </div>

            <div className="flex flex-wrap gap-4 pt-1">
              <label className="flex items-center gap-2 text-xs font-medium cursor-pointer">
                <input type="checkbox" checked={hasMedCert} onChange={(e) => setHasMedCert(e.target.checked)} />
                {vi ? "Có chứng nhận y tế (eAU / giấy AU)" : "Ärztliches Attest / eAU liegt vor"}
              </label>
              <label className="flex items-center gap-2 text-xs font-medium cursor-pointer">
                <input type="checkbox" checked={childSick} onChange={(e) => setChildSick(e.target.checked)} />
                {vi ? "Nghỉ chăm con ốm" : "Kind krank"}
              </label>
            </div>
          </div>
        </DraftModal>
      )}

      {/* Modal: Approve / Reject Leave Request */}
      {decisionModal && (
        <DraftModal
          title={
            decisionModal.action === "approve"
              ? (vi ? "Phê duyệt đơn xin nghỉ phép" : "Urlaubsantrag genehmigen")
              : (vi ? "Từ chối đơn xin nghỉ phép" : "Urlaubsantrag ablehnen")
          }
          action={
            decisionModal.action === "approve"
              ? (vi ? "Xác nhận duyệt" : "Genehmigen")
              : (vi ? "Từ chối" : "Ablehnen")
          }
          values={[decisionNote]}
          onSubmit={handleDecision}
          onClose={() => {
            setDecisionModal(null);
            setDecisionNote("");
            setModalError(null);
          }}
        >
          <div className="space-y-3 text-sm">
            <ModalAlert tone="danger" message={modalError} onDismiss={() => setModalError(null)} />
            <div className="ui-card text-xs space-y-1">
              <p>
                <strong>{vi ? "Nhân viên:" : "Mitarbeiter:"}</strong> {decisionModal.request.employeeName} (
                {decisionModal.request.employeeCode})
              </p>
              <p>
                <strong>{vi ? "Thời gian:" : "Zeitraum:"}</strong> {decisionModal.request.startDate} →{" "}
                {decisionModal.request.endDate} ({decisionModal.request.requestedDays} {vi ? "ngày" : "Tage"})
              </p>
              <p>
                <strong>{vi ? "Lý do:" : "Grund:"}</strong> {decisionModal.request.reason || "—"}
              </p>
            </div>

            <div>
              <label htmlFor="leave-decisionNote" className="ui-field-label">
                {vi ? "Ghi chú phê duyệt / lý do từ chối" : "Entscheidungsbegründung"}
              </label>
              <textarea
                id="leave-decisionNote"
                value={decisionNote}
                onChange={(e) => setDecisionNote(e.target.value)}
                rows={2}
                placeholder={vi ? "Nhập ghi chú cho nhân viên..." : "Begründung eingeben..."}
                className="ui-textarea w-full"
              />
            </div>
          </div>
        </DraftModal>
      )}

      {/* Modal: Request Leave Cancellation (2-Step D07) */}
      {cancelModalReq && (
        <DraftModal
          title={vi ? `Hủy đơn nghỉ #${cancelModalReq.leaveRequestId}` : `Antrag #${cancelModalReq.leaveRequestId} stornieren`}
          action={
            cancelModalReq.status === "APPROVED"
              ? (vi ? "Gửi yêu cầu hủy" : "Storno anfragen")
              : (vi ? "Xác nhận hủy đơn" : "Stornierung bestätigen")
          }
          values={[cancelReason]}
          onSubmit={handleSubmitCancelRequest}
          onClose={() => {
            setCancelModalReq(null);
            setCancelReason("");
          }}
        >
          <div className="space-y-3 text-sm">
            <div className="ui-alert ui-alert-warn text-xs">
              {cancelModalReq.status === "APPROVED"
                ? (vi
                    ? "Đơn đã được phê duyệt: yêu cầu hủy sẽ chuyển sang trạng thái CANCEL_REQUESTED để Quản lý/HR xác nhận hoàn số dư phép & mở lại ca (nếu kỳ công chưa khóa)."
                    : "Bereits genehmigt: Stornierung erfordert eine Freigabe durch Leitung/HR (Saldo- und Schichtwiederherstellung).")
                : (vi ? "Đơn đang chờ duyệt sẽ chuyển sang CANCELLED ngay lập tức." : "Ausstehender Antrag wird sofort auf CANCELLED gesetzt.")}
            </div>
            <div className="ui-card text-xs space-y-1">
              <p><strong>{vi ? "Nhân viên:" : "Mitarbeiter:"}</strong> {cancelModalReq.employeeName}</p>
              <p><strong>{vi ? "Thời gian:" : "Zeitraum:"}</strong> {cancelModalReq.startDate} → {cancelModalReq.endDate} ({cancelModalReq.requestedDays} {vi ? "ngày" : "T."})</p>
            </div>
            <div>
              <label htmlFor="leave-cancelReason" className="ui-field-label">
                {vi ? "Lý do hủy đơn" : "Stornierungsgrund"}
              </label>
              <textarea
                id="leave-cancelReason"
                value={cancelReason}
                onChange={(e) => setCancelReason(e.target.value)}
                rows={2}
                placeholder={vi ? "Nhập lý do..." : "Grund eingeben..."}
                className="ui-textarea w-full"
              />
            </div>
          </div>
        </DraftModal>
      )}

      {/* Modal: Manager/HR Approve or Reject Leave Cancellation */}
      {cancelDecisionModal && (
        <DraftModal
          title={
            cancelDecisionModal.mode === "approve"
              ? (vi ? "Duyệt hủy đơn đã phê duyệt" : "Stornierung genehmigen")
              : (vi ? "Từ chối yêu cầu hủy đơn" : "Stornierung ablehnen")
          }
          action={
            cancelDecisionModal.mode === "approve"
              ? (vi ? "Xác nhận duyệt hủy" : "Stornierung freigeben")
              : (vi ? "Xác nhận từ chối" : "Ablehnung bestätigen")
          }
          values={[cancelReason]}
          onSubmit={handleConfirmCancelDecision}
          onClose={() => {
            setCancelDecisionModal(null);
            setCancelReason("");
          }}
        >
          <div className="space-y-3 text-sm">
            <div className="ui-card text-xs space-y-1">
              <p><strong>{vi ? "Nhân viên:" : "Mitarbeiter:"}</strong> {cancelDecisionModal.req.employeeName}</p>
              <p><strong>{vi ? "Thời gian:" : "Zeitraum:"}</strong> {cancelDecisionModal.req.startDate} → {cancelDecisionModal.req.endDate}</p>
              {cancelDecisionModal.req.reason && (
                <p><strong>{vi ? "Ghi chú:" : "Notiz:"}</strong> {cancelDecisionModal.req.reason}</p>
              )}
            </div>
            <div>
              <label htmlFor="leave-cancelDecisionNote" className="ui-field-label">
                {vi ? "Ghi chú quyết định" : "Entscheidungsnotiz"}
              </label>
              <textarea
                id="leave-cancelDecisionNote"
                value={cancelReason}
                onChange={(e) => setCancelReason(e.target.value)}
                rows={2}
                className="ui-textarea w-full"
              />
            </div>
          </div>
        </DraftModal>
      )}
    </div>
  );
}
