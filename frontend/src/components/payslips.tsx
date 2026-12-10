import { useEffect, useMemo, useState } from "react";
import {
  AlertTriangle,
  Bell,
  Calculator,
  CheckCircle2,
  Download,
  Eye,
  FileCheck,
  FileText,
  History,
  Lock,
  RefreshCw,
  Send,
  ShieldAlert,
  Wallet,
} from "lucide-react";
import {
  calculateNetPayRun,
  getPayrollOverview,
  getPayslipDocumentUrl,
  getPayslipsOverview,
  getMyIssuedPayslips,
  issuePayslipsForRun,
  revisePayslipDoc,
  viewPayslipDoc,
  type LegalEntity,
  type PayrollRun,
  type PayslipDoc,
  type PayslipsOverview,
} from "../lib/api";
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

type PayslipTab = "net" | "payslips" | "notifications" | "accessLogs";

const eurFmt = (v: number | null | undefined, vi: boolean) =>
  new Intl.NumberFormat(vi ? "vi-VN" : "de-DE", {
    style: "currency",
    currency: "EUR",
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(Number(v ?? 0));

export function PayslipsView({
  entities,
  canManage,
  canWrite,
}: {
  entities: LegalEntity[];
  canManage: boolean;
  canWrite: boolean;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const setNotice = useNotice();

  const [selectedEntityId, setSelectedEntityId] = useState<string>(entities[0]?.id ?? "");
  const [runs, setRuns] = useState<PayrollRun[]>([]);
  const [selectedRunId, setSelectedRunId] = useState<number | null>(null);
  const [overview, setOverview] = useState<PayslipsOverview | null>(null);
  const [myPayslips, setMyPayslips] = useState<PayslipDoc[]>([]);
  const [activeTab, setActiveTab] = useState<PayslipTab>(canManage ? "net" : "payslips");
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);

  const [inspectDoc, setInspectDoc] = useState<PayslipDoc | null>(null);
  const [reviseTarget, setReviseTarget] = useState<PayslipDoc | null>(null);
  const [reviseType, setReviseType] = useState<"CORRECTION_REISSUE" | "VOID_CANCEL">("CORRECTION_REISSUE");
  const [reviseReason, setReviseReason] = useState("");
  const [confirmIssue, setConfirmIssue] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const effectiveEntityId = selectedEntityId || entities[0]?.id || "";

  async function refreshAll(preferredRunId?: number | null) {
    setLoading(true);
    try {
      if (!canManage) {
        const mine = await getMyIssuedPayslips();
        setMyPayslips(mine);
        return;
      }
      const pOv = await getPayrollOverview(effectiveEntityId || undefined);
      setRuns(pOv.runs);
      const nextRunId = preferredRunId ?? selectedRunId ?? pOv.runs[0]?.payrollRunId ?? null;
      setSelectedRunId(nextRunId);
      const ov = await getPayslipsOverview(effectiveEntityId || undefined, nextRunId ?? undefined);
      setOverview(ov);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void refreshAll();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [effectiveEntityId, canManage]);

  async function handleCalculateNet() {
    if (!selectedRunId) return;
    setBusy(true);
    try {
      const results = await calculateNetPayRun(selectedRunId);
      setNotice(vi ? `Đã tổng hợp lương ròng cho ${results.length} nhân viên.` : `Nettolöhne für ${results.length} Mitarbeitende berechnet.`);
      await refreshAll(selectedRunId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleIssuePayslips() {
    if (!selectedRunId) return;
    setBusy(true);
    try {
      const issued = await issuePayslipsForRun(selectedRunId, true);
      setConfirmIssue(false);
      setNotice(
        vi
          ? `Đã phát hành ${issued.length} phiếu lương bất biến và gửi thông báo bảo mật (không đính kèm số tiền).`
          : `${issued.length} Entgeltbescheinigungen erstellt.`,
      );
      await refreshAll(selectedRunId);
    } catch (e) {
      setConfirmIssue(false);
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleInspectPayslip(ps: PayslipDoc) {
    setBusy(true);
    try {
      const fresh = await viewPayslipDoc(ps.payslipId);
      setInspectDoc(fresh);
      await refreshAll(selectedRunId);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleReviseSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!reviseTarget) return;
    if (reviseReason.trim().length < 10) {
      return setFormError(vi ? "Vui lòng nhập lý do điều chỉnh hoặc hủy tối thiểu 10 ký tự." : "Begründung mindestens 10 Zeichen.");
    }
    setBusy(true);
    setFormError(null);
    try {
      const updated = await revisePayslipDoc(reviseTarget.payslipId, reviseType, reviseReason.trim());
      setReviseTarget(null);
      setReviseReason("");
      setNotice(
        reviseType === "VOID_CANCEL"
          ? (vi ? `Đã hủy phiếu lương ${updated.payslipNumber}.` : "Entgeltnachweis storniert.")
          : (vi ? `Đã phát hành bản điều chỉnh ${updated.payslipNumber} (v${updated.versionNumber}).` : `Korrekturversion v${updated.versionNumber} erstellt.`),
      );
      await refreshAll(selectedRunId);
    } catch (err2) {
      setFormError((err2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const totalNetEur = useMemo(
    () => (overview?.netResults ?? []).reduce((sum, r) => sum + Number(r.netPayEur ?? 0), 0),
    [overview],
  );
  const totalEmployerCostEur = useMemo(
    () => (overview?.netResults ?? []).reduce((sum, r) => sum + Number(r.totalEmployerCostEur ?? 0), 0),
    [overview],
  );
  const anomalyCount = useMemo(
    () => (overview?.netResults ?? []).filter((r) => r.anomalyFlag !== "OK" || !r.isBalanced).length,
    [overview],
  );

  const issueStatusBadge = (status: string) => {
    switch (status) {
      case "ISSUED": return <StatusBadge tone="success" icon={Lock}>{vi ? "Đã phát hành" : "Ausgestellt"}</StatusBadge>;
      case "SUPERSEDED": return <StatusBadge tone="info" icon={History}>{vi ? "Đã thay thế" : "Ersetzt"}</StatusBadge>;
      case "CANCELLED": return <StatusBadge tone="danger">{vi ? "Đã hủy" : "Storniert"}</StatusBadge>;
      default: return <StatusBadge tone="neutral">{vi ? "Chưa phát hành" : "Offen"}</StatusBadge>;
    }
  };

  const sectionLabel = (section: string) => {
    switch (section) {
      case "EARNING": return vi ? "Thu nhập gộp" : "Bezüge";
      case "TAX": return vi ? "Thuế thu nhập" : "Steuern";
      case "SOCIAL_INSURANCE": return vi ? "BHXH Nhân viên" : "SV Arbeitnehmer";
      case "DEDUCTION": return vi ? "Khấu trừ hợp lệ" : "Abzüge";
      case "EMPLOYER_CONTRIBUTION": return vi ? "BHXH Doanh nghiệp (thông tin)" : "SV Arbeitgeber";
      default: return section;
    }
  };

  const anomalyBadge = (flag: string) => {
    switch (flag) {
      case "OK": return <StatusBadge tone="success" icon={CheckCircle2}>{vi ? "Cân bằng chuẩn" : "Ausgeglichen"}</StatusBadge>;
      case "NEGATIVE_NET": return <StatusBadge tone="danger" icon={AlertTriangle}>{vi ? "Âm thực nhận" : "Negatives Netto"}</StatusBadge>;
      case "HIGH_DEDUCTION": return <StatusBadge tone="warn">{vi ? "Khấu trừ cao (>40%)" : "Hoher Abzug"}</StatusBadge>;
      case "ZERO_GROSS": return <StatusBadge tone="warn">{vi ? "Gross bằng 0" : "Null Brutto"}</StatusBadge>;
      default: return <StatusBadge tone="danger">{vi ? "Thiếu dữ liệu thuế/SV" : "Ungeprüft"}</StatusBadge>;
    }
  };

  if (!canManage) {
    return (
      <div className="ui-page">
        <PageHeroBar title={t("nav.myPayslips")} subtitle={t("sub.myPayslips")} />
        <div className="ui-card space-y-4">
          {loading ? (
            <p className="text-sm text-[var(--muted)]">{vi ? "Đang tải phiếu lương..." : "Lade Entgeltabrechnungen..."}</p>
          ) : myPayslips.length === 0 ? (
            <EmptyPanel
              icon={FileText}
              title={vi ? "Chưa có phiếu lương nào được phát hành" : "Noch keine Entgeltbescheinigungen"}
              description={vi ? "Khi phòng nhân sự và kế toán phát hành phiếu lương chính thức, bạn có thể xem và tải bản chứng từ điện tử tại đây." : "Ausgestellte Entgeltbescheinigungen erscheinen hier."}
            />
          ) : (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Kỳ lương" : "Periode"}</th>
                    <th>{vi ? "Số chứng từ & Phiên bản" : "Beleg & Version"}</th>
                    <th>{vi ? "Thu nhập gộp" : "Brutto"}</th>
                    <th>{vi ? "Thuế & BHXH" : "Steuer & SV"}</th>
                    <th>{vi ? "Thực nhận (Net Pay)" : "Netto"}</th>
                    <th>{vi ? "Trạng thái" : "Status"}</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {myPayslips.map((ps) => (
                    <tr key={ps.payslipId}>
                      <td><strong>{ps.periodCode}</strong></td>
                      <td><code>{ps.payslipNumber}</code> · v{ps.versionNumber}</td>
                      <td>{eurFmt(ps.grossPayEur, vi)}</td>
                      <td>{eurFmt(ps.incomeTaxEur + ps.employeeSvEur + ps.deductionsEur, vi)}</td>
                      <td><strong className="text-emerald-700">{eurFmt(ps.netPayEur, vi)}</strong></td>
                      <td>{issueStatusBadge(ps.issueStatus)}</td>
                      <td>
                        <div className="flex flex-wrap gap-1.5">
                          <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" disabled={busy} onClick={() => handleInspectPayslip(ps)}>
                            <Eye size={12} />
                            {vi ? "Xem chi tiết" : "Ansehen"}
                          </button>
                          <a href={getPayslipDocumentUrl(ps.payslipId)} className="ui-btn ui-btn-primary ui-btn-sm">
                            <Download size={12} />
                            {vi ? "Tải xuống" : "Download"}
                          </a>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          )}
        </div>
        <PayslipInspectModal doc={inspectDoc} onClose={() => setInspectDoc(null)} sectionLabel={sectionLabel} issueStatusBadge={issueStatusBadge} vi={vi} />
      </div>
    );
  }

  return (
    <div className="ui-page">
      <PageHeroBar
        title={t("nav.payslips")}
        subtitle={t("sub.payslips")}
        actions={
          canWrite && (
            <div className="flex flex-wrap gap-2">
              <button type="button" className="ui-btn ui-btn-secondary" disabled={busy || !selectedRunId} onClick={handleCalculateNet}>
                <Calculator size={15} />
                {vi ? "Tính Gross-to-Net" : "Netto berechnen"}
              </button>
              {!confirmIssue ? (
                <button type="button" className="ui-btn ui-btn-primary" disabled={busy || !selectedRunId} onClick={() => setConfirmIssue(true)}>
                  <Send size={15} />
                  {vi ? "Phát hành phiếu lương" : "Entgeltbescheinigung ausstellen"}
                </button>
              ) : (
                <div className="flex items-center gap-2 rounded-lg border border-emerald-300 bg-emerald-50 px-2.5 py-1 text-xs">
                  <span>{vi ? "Phát hành bản bất biến & gửi thông báo?" : "Wirklich ausstellen?"}</span>
                  <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" disabled={busy} onClick={handleIssuePayslips}>
                    {vi ? "Xác nhận phát hành" : "Bestätigen"}
                  </button>
                  <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => setConfirmIssue(false)}>
                    {vi ? "Hủy" : "Abbrechen"}
                  </button>
                </div>
              )}
            </div>
          )
        }
      />

      <KpiStrip columns={4}>
        <KpiCard
          label={vi ? "Tổng thực nhận (Net Pay)" : "Gesamt-Netto"}
          value={overview ? eurFmt(totalNetEur, vi) : "—"}
          hint={`${overview?.netResults.length ?? 0} ${vi ? "nhân sự" : "Mitarbeitende"}`}
          icon={Wallet}
          tone="brand"
          onClick={() => setActiveTab("net")}
        />
        <KpiCard
          label={vi ? "Tổng chi phí doanh nghiệp" : "Arbeitgeber-Gesamtkosten"}
          value={overview ? eurFmt(totalEmployerCostEur, vi) : "—"}
          hint={vi ? "Bao gồm Gross + phần BHXH doanh nghiệp" : "Brutto + AG-Anteil"}
          icon={FileCheck}
          tone="info"
        />
        <KpiCard
          label={vi ? "Bất thường / Lệch tổng" : "Auffälligkeiten"}
          value={anomalyCount}
          hint={anomalyCount > 0 ? (vi ? "Kiểm tra mục âm lương ròng / khấu trừ cao" : "Prüfung nötig") : (vi ? "Khớp cân bằng 100%" : "Ausgeglichen")}
          icon={ShieldAlert}
          tone={anomalyCount > 0 ? "danger" : "success"}
          onClick={() => setActiveTab("net")}
        />
        <KpiCard
          label={vi ? "Phiếu lương đã phát hành" : "Ausgestellte Belege"}
          value={overview?.payslips.filter((p) => p.issueStatus === "ISSUED").length ?? 0}
          hint={`${overview?.accessLogs.length ?? 0} ${vi ? "lượt xem / tải" : "Zugriffe"}`}
          icon={FileText}
          tone="success"
          onClick={() => setActiveTab("payslips")}
        />
      </KpiStrip>

      <div className="ui-card space-y-4">
        <FilterToolbar
          left={
            <>
              <select
                aria-label={vi ? "Pháp nhân" : "Rechtseinheit"}
                value={effectiveEntityId}
                onChange={(e) => setSelectedEntityId(e.target.value)}
              >
                {entities.map((ent) => (
                  <option key={ent.id} value={ent.id}>{ent.name}</option>
                ))}
              </select>
              <select
                aria-label={vi ? "Đợt chạy bảng lương" : "Entgeltlauf"}
                value={selectedRunId ?? ""}
                onChange={(e) => {
                  const id = e.target.value ? Number(e.target.value) : null;
                  setSelectedRunId(id);
                  void refreshAll(id);
                }}
              >
                {runs.length === 0 && <option value="">{vi ? "Chưa có đợt lương" : "Kein Lauf"}</option>}
                {runs.map((r) => (
                  <option key={r.payrollRunId} value={r.payrollRunId}>
                    {`${r.periodCode} · Đợt #${r.runNumber} (${eurFmt(r.totalGrossEur, vi)})`}
                  </option>
                ))}
              </select>
            </>
          }
        />

        <div className="mb-3">
          <SegmentedTabs
            ariaLabel={vi ? "Phân mục lương ròng và phiếu lương" : "Netto & Entgeltbescheinigung"}
            value={activeTab}
            onChange={setActiveTab}
            tabs={[
              { id: "net", label: vi ? "Tổng hợp Gross-to-Net" : "Gross-to-Net", icon: Calculator, badge: overview?.netResults.length },
              { id: "payslips", label: vi ? "Phiếu lương & Phiên bản" : "Entgeltbescheinigungen", icon: FileText, badge: overview?.payslips.length },
              { id: "notifications", label: vi ? "Thông báo bảo mật" : "Benachrichtigungen", icon: Bell, badge: overview?.payslipNotifications.length },
              { id: "accessLogs", label: vi ? "Nhật ký truy cập nhạy cảm" : "Zugriffsprotokoll", icon: History, badge: overview?.accessLogs.length },
            ]}
          />
        </div>

        {loading && !overview ? (
          <p className="text-sm text-[var(--muted)]">{vi ? "Đang tải dữ liệu lương ròng..." : "Lade Daten..."}</p>
        ) : activeTab === "net" ? (
          overview && overview.netResults.length > 0 ? (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Tổng Gross" : "Brutto"}</th>
                    <th>{vi ? "Thuế TNCN" : "Steuer"}</th>
                    <th>{vi ? "BHXH NV" : "SV (AN)"}</th>
                    <th>{vi ? "Khấu trừ đã duyệt" : "Abzüge"}</th>
                    <th>{vi ? "Thực nhận (Net Pay)" : "Netto"}</th>
                    <th>{vi ? "Tổng chi phí DN" : "AG-Kosten"}</th>
                    <th>{vi ? "Cân bằng / Bất thường" : "Prüfung"}</th>
                  </tr>
                </thead>
                <tbody>
                  {overview.netResults.map((nr) => (
                    <tr key={nr.netResultId}>
                      <td>
                        <strong>{nr.employeeName}</strong>
                        <div className="text-xs text-[var(--muted)]">{nr.employeeCode}</div>
                      </td>
                      <td>{eurFmt(nr.grossPayEur, vi)}</td>
                      <td>{eurFmt(nr.incomeTaxEur, vi)}</td>
                      <td>{eurFmt(nr.employeeSvEur, vi)}</td>
                      <td>{eurFmt(nr.approvedDeductionsEur, vi)}</td>
                      <td><strong className={nr.netPayEur < 0 ? "text-red-700" : "text-emerald-700"}>{eurFmt(nr.netPayEur, vi)}</strong></td>
                      <td>{eurFmt(nr.totalEmployerCostEur, vi)}</td>
                      <td>
                        {anomalyBadge(nr.anomalyFlag)}
                        {nr.anomalyNotes && <div className="text-xs text-[var(--muted)]">{nr.anomalyNotes}</div>}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          ) : (
            <EmptyPanel icon={Calculator} title={vi ? "Chưa có kết quả tổng hợp lương ròng" : "Keine Netto-Ergebnisse"} description={vi ? "Nhấn \"Tính Gross-to-Net\" để tính toán từ lương gộp, thuế PAP, BHXH và các khoản khấu trừ đã duyệt." : "Starten Sie die Nettoberechnung."} />
          )
        ) : activeTab === "payslips" ? (
          overview && overview.payslips.length > 0 ? (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhân viên" : "Mitarbeitende"}</th>
                    <th>{vi ? "Số chứng từ & Phiên bản" : "Belegnummer"}</th>
                    <th>{vi ? "Gross / Net Pay" : "Brutto / Netto"}</th>
                    <th>{vi ? "Trạng thái chứng từ" : "Status"}</th>
                    <th>{vi ? "Lịch sử điều chỉnh" : "Historie"}</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {overview.payslips.map((ps) => (
                    <tr key={ps.payslipId}>
                      <td>
                        <strong>{ps.employeeNameSnapshot}</strong>
                        <div className="text-xs text-[var(--muted)]">{ps.employeeCodeSnapshot}</div>
                      </td>
                      <td>
                        <code>{ps.payslipNumber}</code>
                        <div className="text-xs text-[var(--muted)]">{`v${ps.versionNumber}${ps.isImmutable ? " · bất biến" : ""}`}</div>
                      </td>
                      <td>
                        <div>{eurFmt(ps.grossPayEur, vi)}</div>
                        <strong className="text-emerald-700">{eurFmt(ps.netPayEur, vi)}</strong>
                      </td>
                      <td>{issueStatusBadge(ps.issueStatus)}</td>
                      <td className="text-xs">
                        {ps.revisions.slice(0, 2).map((rv) => (
                          <div key={rv.revisionId}>{`${rv.revisionType}: ${rv.reason}`}</div>
                        ))}
                      </td>
                      <td>
                        <div className="flex flex-wrap gap-1.5">
                          <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" disabled={busy} onClick={() => handleInspectPayslip(ps)}>
                            <Eye size={12} />
                            {vi ? "Xem" : "Ansehen"}
                          </button>
                          <a href={getPayslipDocumentUrl(ps.payslipId)} className="ui-btn ui-btn-secondary ui-btn-sm">
                            <Download size={12} />
                            {vi ? "Tải" : "Download"}
                          </a>
                          {canWrite && ps.issueStatus === "ISSUED" && (
                            <button
                              type="button"
                              className="ui-btn ui-btn-secondary ui-btn-sm"
                              onClick={() => {
                                setFormError(null);
                                setReviseTarget(ps);
                                setReviseType("CORRECTION_REISSUE");
                                setReviseReason("");
                              }}
                            >
                              <RefreshCw size={12} />
                              {vi ? "Hủy / Điều chỉnh" : "Korrigieren"}
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          ) : (
            <EmptyPanel icon={FileText} title={vi ? "Chưa phát hành phiếu lương nào trong đợt này" : "Keine Entgeltbescheinigungen ausgestellt"} />
          )
        ) : activeTab === "notifications" ? (
          overview && overview.payslipNotifications.length > 0 ? (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Người nhận" : "Empfänger"}</th>
                    <th>{vi ? "Loại thông báo" : "Typ"}</th>
                    <th>{vi ? "Tiêu đề & Nội dung gửi đi" : "Inhalt"}</th>
                    <th>{vi ? "Kiểm soát dữ liệu nhạy cảm" : "Datenschutz"}</th>
                  </tr>
                </thead>
                <tbody>
                  {overview.payslipNotifications.map((n) => (
                    <tr key={n.notificationId}>
                      <td><strong>{n.employeeName}</strong></td>
                      <td><code>{n.notificationType}</code></td>
                      <td className="text-xs">
                        <strong>{n.title}</strong>
                        <div>{n.message}</div>
                      </td>
                      <td>
                        <StatusBadge tone={!n.containsSensitiveAmount ? "success" : "danger"}>
                          {!n.containsSensitiveAmount
                            ? (vi ? "An toàn (không chứa số tiền)" : "Geprüft (keine Beträge)")
                            : (vi ? "Cảnh báo lộ số tiền" : "Sensibel")}
                        </StatusBadge>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          ) : (
            <EmptyPanel icon={Bell} title={vi ? "Chưa có thông báo phiếu lương nào được gửi" : "Keine Benachrichtigungen"} />
          )
        ) : overview && overview.accessLogs.length > 0 ? (
          <div className="ui-table-card">
            <div className="ui-table-scroll">
              <table className="ui-table">
              <thead>
                <tr>
                  <th>{vi ? "Nhân viên sở hữu" : "Mitarbeitende"}</th>
                  <th>{vi ? "Mã phiếu lương" : "Beleg-ID"}</th>
                  <th>{vi ? "Hành động" : "Aktion"}</th>
                  <th>{vi ? "Tài khoản truy cập" : "Benutzer"}</th>
                  <th>{vi ? "Địa chỉ IP" : "IP-Adresse"}</th>
                  <th>{vi ? "Thời điểm" : "Zeitstempel"}</th>
                </tr>
              </thead>
              <tbody>
                {overview.accessLogs.map((l) => (
                  <tr key={l.accessLogId}>
                    <td><strong>{l.employeeName}</strong></td>
                    <td><code>#{l.payslipId}</code></td>
                    <td><StatusBadge tone={l.actionType === "DOWNLOAD" ? "info" : "neutral"}>{l.actionType}</StatusBadge></td>
                    <td className="text-xs">{l.actorUserId}</td>
                    <td className="text-xs">{l.ipAddress ?? "—"}</td>
                    <td className="text-xs">{new Date(l.accessedAtUtc).toLocaleString(vi ? "vi-VN" : "de-DE")}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            </div>
          </div>
        ) : (
          <EmptyPanel icon={History} title={vi ? "Chưa có lượt truy cập phiếu lương nào" : "Noch keine Zugriffslogs"} />
        )}
      </div>

      <PayslipInspectModal doc={inspectDoc} onClose={() => setInspectDoc(null)} sectionLabel={sectionLabel} issueStatusBadge={issueStatusBadge} vi={vi} />

      {/* Modal: Revise / Void Payslip */}
      <Modal open={!!reviseTarget} title={vi ? "Hủy hoặc phát hành lại phiếu lương điều chỉnh" : "Entgeltbescheinigung korrigieren / stornieren"} onClose={() => setReviseTarget(null)}>
        {reviseTarget && (
          <form onSubmit={handleReviseSubmit} noValidate>
            <div className="modal-body">
              <ModalAlert message={formError} />
              <fieldset className="editor-body" disabled={busy}>
                <div className="rounded-lg border border-amber-300 bg-amber-50 p-3 text-xs">
                  <strong>{reviseTarget.payslipNumber}</strong> · {reviseTarget.employeeNameSnapshot} (v{reviseTarget.versionNumber})
                  <p className="mt-1">{vi ? "Bản cũ vẫn được giữ nguyên bất biến để lưu vết kiểm toán; hệ thống sẽ tạo phiên bản thay thế mới liên kết với bản cũ." : "Der bisherige Beleg bleibt unveränderlich erhalten."}</p>
                </div>
                <label>
                  <span>{vi ? "Thao tác" : "Aktion"}</span>
                  <select value={reviseType} onChange={(e) => setReviseType(e.target.value as "CORRECTION_REISSUE" | "VOID_CANCEL")}>
                    <option value="CORRECTION_REISSUE">{vi ? "Tính lại số liệu mới & phát hành bản thay thế (v+1)" : "Korrektur & Neuausstellung"}</option>
                    <option value="VOID_CANCEL">{vi ? "Hủy bỏ hoàn toàn phiếu lương này" : "Vollständig stornieren"}</option>
                  </select>
                </label>
                <label>
                  <span>{vi ? "Lý do điều chỉnh / hủy (tối thiểu 10 ký tự)" : "Begründung (mind. 10 Zeichen)"}</span>
                  <textarea rows={3} value={reviseReason} onChange={(e) => setReviseReason(e.target.value)} required placeholder={vi ? "VD: Bổ sung khoản khấu trừ hoặc điều chỉnh lại bậc thuế kỳ..." : "Begründung"} />
                </label>
              </fieldset>
            </div>
            <div className="modal-footer">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setReviseTarget(null)}>{vi ? "Đóng" : "Abbrechen"}</button>
              <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Thực hiện điều chỉnh" : "Ausführen"}</button>
            </div>
          </form>
        )}
      </Modal>
    </div>
  );
}

function PayslipInspectModal({
  doc,
  onClose,
  sectionLabel,
  issueStatusBadge,
  vi,
}: {
  doc: PayslipDoc | null;
  onClose: () => void;
  sectionLabel: (s: string) => string;
  issueStatusBadge: (s: string) => React.ReactNode;
  vi: boolean;
}) {
  return (
    <Modal open={!!doc} title={doc ? `Entgeltbescheinigung · ${doc.payslipNumber}` : ""} onClose={onClose} wide>
      {doc && (
        <>
          <div className="modal-body">
            <div className="space-y-4 text-xs">
              <div className="grid grid-cols-2 gap-3 rounded-lg border border-[var(--border)] bg-[var(--surface-soft)] p-3">
                <div>
                  <div><strong>{vi ? "Pháp nhân:" : "Arbeitgeber:"}</strong> {doc.legalEntityName}</div>
                  <div><strong>{vi ? "Nhân viên:" : "Mitarbeitende:"}</strong> {doc.employeeNameSnapshot} ({doc.employeeCodeSnapshot})</div>
                  <div><strong>{vi ? "Kỳ lương:" : "Periode:"}</strong> {doc.periodCode}</div>
                </div>
                <div>
                  <div><strong>{vi ? "Trạng thái:" : "Status:"}</strong> {issueStatusBadge(doc.issueStatus)}</div>
                  <div><strong>{vi ? "Bậc thuế / Nhóm BHXH:" : "StKl / SV:"}</strong> {doc.taxClassSnapshot ? `Bậc ${doc.taxClassSnapshot}` : "—"} · {doc.insuranceCategorySnapshot ?? "—"}</div>
                  <div><strong>{vi ? "Phiên bản:" : "Version:"}</strong> v{doc.versionNumber}</div>
                </div>
              </div>

              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Nhóm mục" : "Bereich"}</th>
                      <th>{vi ? "Diễn giải chi tiết" : "Position"}</th>
                      <th>{vi ? "Số lượng / Tỷ lệ" : "Menge / Satz"}</th>
                      <th>{vi ? "Số tiền" : "Betrag"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {doc.items.map((it) => (
                      <tr key={it.payslipItemId}>
                        <td><StatusBadge tone={it.section === "EARNING" ? "brand" : it.section === "EMPLOYER_CONTRIBUTION" ? "info" : "neutral"}>{sectionLabel(it.section)}</StatusBadge></td>
                        <td>
                          <strong>{vi ? it.labelVi : it.labelDe}</strong>
                          <div className="text-[var(--muted)]">{it.itemCode}</div>
                        </td>
                        <td>{it.quantity != null ? Number(it.quantity).toFixed(2) : "—"}</td>
                        <td><strong className={it.amountEur < 0 ? "text-red-700" : "text-emerald-700"}>{eurFmt(it.amountEur, vi)}</strong></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>

              <div className="grid grid-cols-2 gap-2 rounded-lg border border-emerald-200 bg-emerald-50 p-3 sm:grid-cols-4">
                <div><span>Gross</span><div><strong>{eurFmt(doc.grossPayEur, vi)}</strong></div></div>
                <div><span>{vi ? "Thuế TNCN" : "Steuern"}</span><div><strong>{eurFmt(doc.incomeTaxEur, vi)}</strong></div></div>
                <div><span>{vi ? "BHXH NV & Khấu trừ" : "SV & Abzüge"}</span><div><strong>{eurFmt(doc.employeeSvEur + doc.deductionsEur, vi)}</strong></div></div>
                <div><span>{vi ? "Thực nhận (Net Pay)" : "Netto"}</span><div><strong className="text-sm text-emerald-800">{eurFmt(doc.netPayEur, vi)}</strong></div></div>
              </div>
            </div>
          </div>
          <div className="modal-footer">
            <a href={getPayslipDocumentUrl(doc.payslipId)} className="ui-btn ui-btn-secondary">
              <Download size={14} />
              {vi ? "Tải chứng từ HTML" : "Herunterladen"}
            </a>
            <button type="button" className="ui-btn ui-btn-primary" onClick={onClose}>{vi ? "Đóng" : "Schließen"}</button>
          </div>
        </>
      )}
    </Modal>
  );
}
