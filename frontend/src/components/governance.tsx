import { useEffect, useState } from "react";
import {
  Activity,
  Archive,
  CheckCircle2,
  Database,
  Globe,
  Lock,
  Plus,
  RefreshCw,
  Scale,
  ScrollText,
  Search,
  Shield,
  ShieldAlert,
  Unlock,
} from "lucide-react";
import {
  approveRuleSet,
  createRuleSet,
  dateDE,
  dateTimeDE,
  executeRetentionEvaluation,
  getAuditLogs,
  getGovernanceOverview,
  retryIntegrationIncident,
  resolveIntegrationIncident,
  reviewPrivacyRequest,
  saveLocalizationResource,
  submitPrivacyRequest,
  toggleLegalHold,
  updateRetentionPolicy,
  type DataRetentionPolicy,
  type GovernanceAuditLog,
  type GovernanceOverview,
  type LegalEntity,
  type LocalizationResource,
  type PrivacyRequest,
} from "../lib/api";
import { findFormValidationError } from "../lib/form-validation";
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

type GovTab = "rules" | "audit" | "privacy" | "retention" | "locale" | "integrations";

export function GovernanceView({
  entities,
  selfEmployeeId,
  hasAdminAccess,
}: {
  entities: LegalEntity[];
  selfEmployeeId?: number | null;
  hasAdminAccess: boolean;
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const setNotice = useNotice();

  const [selectedEntityId, setSelectedEntityId] = useState(entities[0]?.id ?? "");
  const [overview, setOverview] = useState<GovernanceOverview | null>(null);
  const [auditRows, setAuditRows] = useState<GovernanceAuditLog[]>([]);
  const [auditCat, setAuditCat] = useState("");
  const [auditQuery, setAuditQuery] = useState("");
  const [activeTab, setActiveTab] = useState<GovTab>(hasAdminAccess ? "rules" : "privacy");
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  // RuleSet modal
  const [showRuleModal, setShowRuleModal] = useState(false);
  const [rsCode, setRsCode] = useState("");
  const [rsCategory, setRsCategory] = useState("ALLOWANCE");
  const [rsEffFrom, setRsEffFrom] = useState("2026-12-01");
  const [rsEngineVer, setRsEngineVer] = useState("V2");
  const [rsSource, setRsSource] = useState("Tarifvertrag / BMF");

  // Privacy Request submission & DPO Review modals
  const [showPrivacyModal, setShowPrivacyModal] = useState(false);
  const [prType, setPrType] = useState("ACCESS_EXPORT");
  const [prCategory, setPrCategory] = useState("PAYROLL_TAX");
  const [prReason, setPrReason] = useState("");
  const [reviewTarget, setReviewTarget] = useState<PrivacyRequest | null>(null);
  const [reviewDecision, setReviewDecision] = useState<"APPROVE" | "REJECT">("APPROVE");
  const [reviewNotes, setReviewNotes] = useState("");

  // Retention / Legal Hold modals
  const [retEditTarget, setRetEditTarget] = useState<DataRetentionPolicy | null>(null);
  const [retMonths, setRetMonths] = useState("120");
  const [retMethod, setRetMethod] = useState("ARCHIVE_THEN_ANONYMIZE");
  const [holdTarget, setHoldTarget] = useState<DataRetentionPolicy | null>(null);
  const [holdReason, setHoldReason] = useState("");

  // Localization modal
  const [locTarget, setLocTarget] = useState<LocalizationResource | null>(null);
  const [locDe, setLocDe] = useState("");
  const [locVi, setLocVi] = useState("");
  const [locDateFmt, setLocDateFmt] = useState("DD.MM.YYYY");
  const [locTimeFmt, setLocTimeFmt] = useState("24h (HH:mm)");

  async function refreshAll() {
    setLoading(true);
    try {
      const ov = await getGovernanceOverview(selectedEntityId || undefined);
      setOverview(ov);
      setAuditRows(ov.auditLogs);
      if (!ov.canViewAudit && !ov.canManagePrivacy && !ov.canManageRetention && !ov.integrations && !ov.canManageConfig) {
        setActiveTab("privacy");
      }
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void refreshAll();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selectedEntityId]);

  async function refreshAudit() {
    if (!overview?.canViewAudit) return;
    setBusy(true);
    try {
      const rows = await getAuditLogs({ category: auditCat || undefined, search: auditQuery || undefined });
      setAuditRows(rows);
    } catch (e) {
      setNotice((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleCreateRuleSet(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    setBusy(true);
    setFormError(null);
    try {
      await createRuleSet({
        ruleSetCode: rsCode,
        ruleCategory: rsCategory,
        effectiveFrom: rsEffFrom,
        engineVersion: rsEngineVer,
        sourceReference: rsSource,
      });
      setShowRuleModal(false);
      setRsCode("");
      setNotice(vi ? "Đã tạo phiên bản bộ quy tắc mới." : "Regelversion erstellt.");
      await refreshAll();
    } catch (e2) {
      setFormError((e2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleSubmitPrivacy(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const err = findFormValidationError(e.currentTarget, vi);
    if (err) return setFormError(err);
    setBusy(true);
    setFormError(null);
    try {
      await submitPrivacyRequest({ requestType: prType, dataCategory: prCategory, subjectReason: prReason.trim() });
      setShowPrivacyModal(false);
      setPrReason("");
      setNotice(vi ? "Đã gửi yêu cầu quyền dữ liệu tới DPO." : "DSGVO-Anfrage eingereicht.");
      await refreshAll();
    } catch (e2) {
      setFormError((e2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleReviewPrivacy(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!reviewTarget) return;
    setBusy(true);
    setFormError(null);
    try {
      const updated = await reviewPrivacyRequest(reviewTarget.requestId, reviewDecision, reviewNotes.trim());
      setReviewTarget(null);
      setReviewNotes("");
      setNotice(
        updated.status === "BLOCKED_STATUTORY_RETENTION"
          ? (vi ? "Đã chặn xóa theo nghĩa vụ lưu giữ pháp định (§ 147 AO / ArbZG)." : "Löschung durch gesetzliche Frist gesperrt.")
          : (vi ? "Đã cập nhật xử lý yêu cầu quyền dữ liệu." : "DSGVO-Anfrage bearbeitet."),
      );
      await refreshAll();
    } catch (e2) {
      setFormError((e2 as Error).message);
    } finally {
      setBusy(false);
    }
  }

  if (!hasAdminAccess) {
    return (
      <div className="ui-page">
        {selfEmployeeId != null && (
          <PageHeroBar
            actions={
              <button type="button" className="ui-btn ui-btn-primary" onClick={() => { setFormError(null); setShowPrivacyModal(true); }}>
                <Plus size={14} />
                {vi ? "Gửi yêu cầu quyền dữ liệu" : "DSGVO-Anfrage stellen"}
              </button>
            }
          />
        )}
        <div className="ui-card space-y-4">
          {overview && overview.privacyRequests.length > 0 ? (
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Loại yêu cầu & Nhóm dữ liệu" : "Anfrage & Kategorie"}</th>
                    <th>{vi ? "Lý do" : "Grund"}</th>
                    <th>{vi ? "Trạng thái xử lý DPO" : "Status"}</th>
                    <th>{vi ? "Ghi chú / Giữ liệu pháp định" : "Hinweis"}</th>
                  </tr>
                </thead>
                <tbody>
                  {overview.privacyRequests.map((pr) => (
                    <tr key={pr.requestId}>
                      <td><strong>{pr.requestType}</strong> · <code>{pr.dataCategory}</code></td>
                      <td className="text-xs">{pr.subjectReason}</td>
                      <td>
                        <StatusBadge tone={pr.status === "APPROVED_FULFILLED" ? "success" : pr.status === "BLOCKED_STATUTORY_RETENTION" ? "warn" : pr.status === "REJECTED" ? "danger" : "info"}>
                          {pr.status}
                        </StatusBadge>
                      </td>
                      <td className="text-xs">{pr.statutoryHoldReason ?? pr.dpoDecisionNotes ?? "—"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          ) : (
            <EmptyPanel icon={Shield} title={vi ? "Chưa có yêu cầu quyền dữ liệu cá nhân nào" : "Keine Anfragen"} />
          )}
        </div>

        <Modal open={showPrivacyModal} title={vi ? "Gửi yêu cầu quyền chủ thể dữ liệu (DSGVO)" : "DSGVO-Anfrage einreichen"} onClose={() => setShowPrivacyModal(false)}>
          <form onSubmit={handleSubmitPrivacy} noValidate>
            <div className="modal-body">
              <ModalAlert message={formError} />
              <fieldset className="editor-body" disabled={busy}>
                <label>
                  <span>{vi ? "Loại quyền yêu cầu" : "Art der Anfrage"}</span>
                  <select value={prType} onChange={(e) => setPrType(e.target.value)}>
                    <option value="ACCESS_EXPORT">{vi ? "Trích xuất dữ liệu cá nhân (Art. 15)" : "Auskunft (Art. 15)"}</option>
                    <option value="RECTIFICATION">{vi ? "Chỉnh sửa thông tin sai lệch (Art. 16)" : "Berichtigung (Art. 16)"}</option>
                    <option value="ERASURE">{vi ? "Yêu cầu xóa dữ liệu (Art. 17)" : "Löschung (Art. 17)"}</option>
                  </select>
                </label>
                <label>
                  <span>{vi ? "Nhóm dữ liệu" : "Datenkategorie"}</span>
                  <select value={prCategory} onChange={(e) => setPrCategory(e.target.value)}>
                    <option value="PAYROLL_TAX">{vi ? "Hồ sơ lương & thuế" : "Entgelt & Steuern"}</option>
                    <option value="ATTENDANCE">{vi ? "Dữ liệu chấm công" : "Zeiterfassung"}</option>
                    <option value="BIOMETRIC">{vi ? "Sinh trắc học khuôn mặt (Art. 9)" : "Biometrie (Art. 9)"}</option>
                    <option value="HR_MASTER">{vi ? "Hồ sơ nhân sự cơ bản" : "Stammdaten"}</option>
                  </select>
                </label>
                <label>
                  <span>{vi ? "Nội dung yêu cầu chi tiết (tối thiểu 8 ký tự)" : "Begründung"}</span>
                  <textarea rows={3} value={prReason} onChange={(e) => setPrReason(e.target.value)} required />
                </label>
              </fieldset>
            </div>
            <div className="modal-footer">
              <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowPrivacyModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
              <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Gửi yêu cầu" : "Absenden"}</button>
            </div>
          </form>
        </Modal>
      </div>
    );
  }

  const tabs: Array<{ id: GovTab; label: string; icon: typeof Scale; badge?: number }> = [
    { id: "rules", label: vi ? "Bộ quy tắc & Chính sách" : "Regelversionen", icon: Scale, badge: (overview?.ruleSets.length ?? 0) + (overview?.allowancePolicies.length ?? 0) },
  ];
  if (overview?.canViewAudit) {
    tabs.push({ id: "audit", label: vi ? "Nhật ký kiểm toán" : "Audit-Protokoll", icon: ScrollText, badge: auditRows.length });
  }
  tabs.push({ id: "privacy", label: vi ? "Bảo vệ dữ liệu & DSGVO" : "Datenschutz (DSB)", icon: Shield, badge: overview?.privacyRequests.length });
  if ((overview?.retentionPolicies.length ?? 0) > 0 || overview?.canManageRetention) {
    tabs.push({ id: "retention", label: vi ? "Lưu trữ & Legal Hold" : "Aufbewahrung & Löschung", icon: Archive, badge: overview?.retentionPolicies.length });
  }
  tabs.push({ id: "locale", label: vi ? "Bản địa hóa Đức" : "Lokalisierung (DE)", icon: Globe, badge: overview?.localizationResources.length });
  if (overview?.integrations) {
    tabs.push({ id: "integrations", label: vi ? "Giám sát tích hợp & Sự cố" : "Schnittstellen & Vorfälle", icon: Activity, badge: overview.integrations.incidents.filter((i) => i.status !== "RESOLVED").length });
  }

  return (
    <div className="ui-page">
      <KpiStrip columns={4}>
        <KpiCard
          label={vi ? "Phiên bản bộ quy tắc" : "Regelwerk-Versionen"}
          value={overview?.ruleSets.length ?? 0}
          hint={`${overview?.allowancePolicies.length ?? 0} ${vi ? "chính sách SFN" : "SFN-Richtlinien"}`}
          icon={Scale}
          tone="brand"
          onClick={() => setActiveTab("rules")}
        />
        <KpiCard
          label={vi ? "Nhật ký kiểm toán bất biến" : "Revisionssichere Audits"}
          value={overview?.canViewAudit ? auditRows.length : "—"}
          hint={overview?.canViewAudit ? (vi ? "Chỉ vai trò được phân quyền xem" : "Nur berechtigte Rollen") : (vi ? "Hạn chế theo quyền audit.read" : "Eingeschränkt")}
          icon={ScrollText}
          tone="info"
          onClick={() => overview?.canViewAudit && setActiveTab("audit")}
        />
        <KpiCard
          label={vi ? "Yêu cầu dữ liệu & Legal Hold" : "DSGVO & Legal Hold"}
          value={overview?.privacyRequests.length ?? 0}
          hint={`${overview?.retentionPolicies.filter((r) => r.legalHoldActive).length ?? 0} Legal Hold ${vi ? "đang bật" : "aktiv"}`}
          icon={Shield}
          tone="warn"
          onClick={() => setActiveTab("privacy")}
        />
        <KpiCard
          label={vi ? "Sự cố tích hợp đang mở" : "Offene Schnittstellenvorfälle"}
          value={overview?.integrations?.incidents.filter((i) => i.status !== "RESOLVED").length ?? 0}
          hint={overview?.integrations ? `${overview.integrations.idempotencyKeysProcessed} ${vi ? "khóa đồng bộ an toàn" : "Idempotency-Keys"}` : (vi ? "Chỉ hiển thị với quyền giám sát" : "Geschützt")}
          icon={ShieldAlert}
          tone={(overview?.integrations?.incidents.filter((i) => i.status !== "RESOLVED").length ?? 0) > 0 ? "danger" : "success"}
          onClick={() => overview?.integrations && setActiveTab("integrations")}
        />
      </KpiStrip>

      <div className="ui-card space-y-3">
        <FilterToolbar
          left={
            entities.length > 0 && (
              <select aria-label={vi ? "Pháp nhân" : "Rechtseinheit"} value={selectedEntityId} onChange={(e) => setSelectedEntityId(e.target.value)}>
                {entities.map((ent) => <option key={ent.id} value={ent.id}>{ent.name}</option>)}
              </select>
            )
          }
        />

        <SegmentedTabs ariaLabel={vi ? "Quản trị & Kiểm toán" : "Governance"} value={activeTab} onChange={setActiveTab} tabs={tabs} />

        {loading && !overview ? (
          <p className="text-sm text-[var(--muted)]">{vi ? "Đang tải dữ liệu quản trị..." : "Lade Daten..."}</p>
        ) : activeTab === "rules" ? (
          <div className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h3 className="text-sm font-semibold text-[var(--ink)]">
                  {vi ? "Danh mục phiên bản bộ quy tắc" : "Konfigurierte Regelwerk-Versionen"}
                </h3>
                <p className="text-xs text-[var(--muted)] mt-0.5">
                  {vi
                    ? "Quản lý hiệu lực và phê duyệt áp dụng cho bộ quy tắc tính lương, thuế thu nhập và bảo hiểm xã hội."
                    : "Gültigkeit und Freigabe für Entgelt-, Steuer- und SV-Regelwerke verwalten."}
                </p>
              </div>
              {overview?.canManageConfig && (
                <button type="button" className="ui-btn ui-btn-primary" onClick={() => { setFormError(null); setShowRuleModal(true); }}>
                  <Plus size={14} />
                  {vi ? "Tạo phiên bản bộ quy tắc" : "Neue Regelversion"}
                </button>
              )}
            </div>
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Mã bộ quy tắc & Nhóm" : "Code & Kategorie"}</th>
                    <th>{vi ? "Phiên bản & Động cơ" : "Version & Engine"}</th>
                    <th>{vi ? "Hiệu lực" : "Gültigkeit"}</th>
                    <th>{vi ? "Căn cứ nguồn" : "Quelle"}</th>
                    <th>{vi ? "Trạng thái" : "Status"}</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {(overview?.ruleSets ?? []).map((rs) => (
                    <tr key={rs.ruleSetId}>
                      <td><strong><code>{rs.ruleSetCode}</code></strong><div className="text-xs text-[var(--muted)]">{rs.ruleCategory}</div></td>
                      <td>{`v${rs.versionNumber} · ${rs.engineVersion ?? "—"}`}</td>
                      <td className="text-xs">{`${dateDE(rs.effectiveFrom, lang)} — ${dateDE(rs.effectiveTo, lang)}`}</td>
                      <td className="text-xs">{rs.sourceReference ?? "—"}</td>
                      <td>
                        <StatusBadge tone={rs.validationStatus === "APPROVED_ACTIVE" ? "success" : "warn"}>
                          {rs.validationStatus}
                        </StatusBadge>
                      </td>
                      <td>
                        {overview?.canManageConfig && rs.validationStatus !== "APPROVED_ACTIVE" ? (
                          <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" disabled={busy} onClick={async () => { await approveRuleSet(rs.ruleSetId); await refreshAll(); }}>
                            {vi ? "Phê duyệt áp dụng" : "Freigeben"}
                          </button>
                        ) : "—"}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          </div>
        ) : activeTab === "audit" ? (
          <div className="space-y-3">
            <div className="flex flex-wrap items-center gap-2">
              <select value={auditCat} onChange={(e) => setAuditCat(e.target.value)} className="ui-select">
                <option value="">{vi ? "Tất cả phân nhóm" : "Alle Kategorien"}</option>
                <option value="PAYROLL">{vi ? "Bảng lương & SEPA & Khai báo" : "Entgelt & SEPA"}</option>
                <option value="CONFIGURATION">{vi ? "Cấu hình quy tắc & Ngôn ngữ" : "Konfiguration"}</option>
                <option value="PRIVACY">{vi ? "Bảo vệ dữ liệu (DPO)" : "Datenschutz"}</option>
                <option value="RETENTION">{vi ? "Lưu trữ & Xóa dữ liệu" : "Aufbewahrung"}</option>
                <option value="INTEGRATION">{vi ? "Tích hợp" : "Schnittstellen"}</option>
              </select>
              <div className="relative flex items-center">
                <Search size={15} className="absolute left-3 pointer-events-none" style={{ color: "var(--muted)" }} aria-hidden="true" />
                <input
                  type="search"
                  className="ui-input pl-9 w-80 max-w-full"
                  placeholder={vi ? "Tìm theo người dùng, hành động..." : "Suchen..."}
                  aria-label={vi ? "Tìm theo người dùng, hành động" : "Audit-Protokoll suchen"}
                  value={auditQuery}
                  onChange={(e) => setAuditQuery(e.target.value)}
                />
              </div>
              <button type="button" className="ui-btn ui-btn-secondary" disabled={busy} onClick={refreshAudit}>
                {vi ? "Lọc nhật ký" : "Filtern"}
              </button>
            </div>
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Thời điểm (Berlin 24h)" : "Zeitstempel"}</th>
                    <th>{vi ? "Tài khoản thực hiện" : "Akteur"}</th>
                    <th>{vi ? "Phân nhóm / Hành động" : "Aktion"}</th>
                    <th>{vi ? "Chi tiết thay đổi (bất biến)" : "Beschreibung"}</th>
                  </tr>
                </thead>
                <tbody>
                  {auditRows.map((a) => (
                    <tr key={a.auditId}>
                      <td className="text-xs whitespace-nowrap">{dateTimeDE(a.occurredAtUtc, lang)}</td>
                      <td className="text-xs"><strong>{a.actorEmail}</strong></td>
                      <td className="text-xs"><code>{`${a.moduleCategory} · ${a.actionName}`}</code></td>
                      <td className="text-xs">{vi ? (a.summaryVi || a.entityIdentifier) : (a.summaryDe || a.summaryVi || a.entityIdentifier)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          </div>
        ) : activeTab === "privacy" ? (
          <div className="space-y-4">
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Phân loại dữ liệu nhạy cảm" : "Datenkategorie"}</th>
                    <th>{vi ? "Mức độ" : "Schutzklasse"}</th>
                    <th>{vi ? "Biện pháp tối thiểu hóa" : "Datenminimierung"}</th>
                    <th>{vi ? "Thời hạn lưu giữ pháp định" : "Aufbewahrungsfrist"}</th>
                  </tr>
                </thead>
                <tbody>
                  {(overview?.dataClassificationMatrix ?? []).map((row) => (
                    <tr key={row.category}>
                      <td><code>{row.category}</code></td>
                      <td><StatusBadge tone={row.sensitivity.includes("ART9") ? "danger" : "warn"}>{row.sensitivity}</StatusBadge></td>
                      <td className="text-xs">{row.minimizationVi}</td>
                      <td className="text-xs">{row.retentionDefault}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>

            {overview && overview.privacyRequests.length > 0 ? (
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Nhân viên" : "Betroffene Person"}</th>
                      <th>{vi ? "Yêu cầu & Nhóm" : "Anfrage"}</th>
                      <th>{vi ? "Lý do" : "Grund"}</th>
                      <th>{vi ? "Trạng thái DPO" : "Status"}</th>
                      <th>{vi ? "Kết quả / Giữ liệu luật định" : "Ergebnis"}</th>
                      <th>{vi ? "Thao tác" : "Aktion"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {overview.privacyRequests.map((pr) => (
                      <tr key={pr.requestId}>
                        <td><strong>{pr.employeeName}</strong> ({pr.employeeCode})</td>
                        <td className="text-xs"><strong>{pr.requestType}</strong> · <code>{pr.dataCategory}</code></td>
                        <td className="text-xs">{pr.subjectReason}</td>
                        <td>
                          <StatusBadge tone={pr.status === "APPROVED_FULFILLED" ? "success" : pr.status === "BLOCKED_STATUTORY_RETENTION" ? "warn" : pr.status === "REJECTED" ? "danger" : "info"}>
                            {pr.status}
                          </StatusBadge>
                        </td>
                        <td className="text-xs">{pr.statutoryHoldReason ?? pr.dpoDecisionNotes ?? "—"}</td>
                        <td>
                          {overview.canManagePrivacy && pr.status === "SUBMITTED" ? (
                            <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" onClick={() => { setFormError(null); setReviewTarget(pr); setReviewDecision("APPROVE"); setReviewNotes(""); }}>
                              {vi ? "DPO xử lý" : "Prüfen"}
                            </button>
                          ) : "—"}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            ) : (
              <EmptyPanel icon={Shield} title={vi ? "Chưa có yêu cầu quyền dữ liệu nào" : "Keine Anfragen"} />
            )}
          </div>
        ) : activeTab === "retention" ? (
          <div className="space-y-4">
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Nhóm hồ sơ" : "Datengruppe"}</th>
                    <th>{vi ? "Thời hạn (tháng)" : "Frist (Monate)"}</th>
                    <th>{vi ? "Căn cứ luật định" : "Rechtsgrundlage"}</th>
                    <th>{vi ? "Legal Hold" : "Legal Hold"}</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {(overview?.retentionPolicies ?? []).map((p) => (
                    <tr key={p.retentionPolicyId}>
                      <td><strong>{p.recordCategory}</strong><div className="text-xs text-[var(--muted)]">{p.deletionMethod}</div></td>
                      <td>{p.retentionMonths ?? "—"}</td>
                      <td className="text-xs">{p.legalBasisReference ?? "—"}</td>
                      <td>
                        <StatusBadge tone={p.legalHoldActive ? "danger" : "success"} icon={p.legalHoldActive ? Lock : Unlock}>
                          {p.legalHoldActive ? (vi ? "Đang giữ pháp lý" : "Legal Hold aktiv") : (vi ? "Bình thường" : "Kein Hold")}
                        </StatusBadge>
                        {p.legalHoldReason && <div className="text-xs text-[var(--muted)]">{p.legalHoldReason}</div>}
                      </td>
                      <td>
                        {overview?.canManageRetention && (
                          <div className="flex flex-wrap gap-1.5 justify-center">
                            <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => { setRetEditTarget(p); setRetMonths(String(p.retentionMonths ?? 24)); setRetMethod(p.deletionMethod); }}>
                              {vi ? "Sửa hạn" : "Frist"}
                            </button>
                            <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => { if (p.legalHoldActive) { void toggleLegalHold(p.retentionPolicyId, false).then(refreshAll); } else { setHoldTarget(p); setHoldReason(""); } }}>
                              {p.legalHoldActive ? (vi ? "Tắt Hold" : "Hold aufheben") : (vi ? "Bật Legal Hold" : "Legal Hold")}
                            </button>
                            <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" disabled={busy} onClick={async () => { await executeRetentionEvaluation(p.retentionPolicyId); await refreshAll(); }}>
                              {vi ? "Chạy kiểm tra lưu giữ" : "Ausführen"}
                            </button>
                          </div>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>

            {overview && overview.retentionLogs.length > 0 && (
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Thời điểm" : "Zeitpunkt"}</th>
                      <th>{vi ? "Nhóm" : "Gruppe"}</th>
                      <th>{vi ? "Kết quả vận hành lưu trữ & xóa" : "Ergebnis"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {overview.retentionLogs.map((l) => (
                      <tr key={l.logId}>
                        <td className="text-xs">{dateTimeDE(l.executedAtUtc, lang)}</td>
                        <td><code>{l.recordCategory}</code></td>
                        <td className="text-xs">{vi ? l.summaryVi : l.summaryDe}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            )}
          </div>
        ) : activeTab === "locale" ? (
          <div className="space-y-3">
            <div className="rounded-xl border border-[var(--border)] bg-[var(--surface-soft)] p-3 text-xs">
              <strong>{vi ? "Tiêu chuẩn bản địa hóa Đức đang áp dụng:" : "Aktiver deutscher Gebietsschema-Standard:"}</strong>{" "}
              {`DD.MM.YYYY · 24h (HH:mm) · 1.234,56 EUR · Europe/Berlin`}
            </div>
            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Mã khóa" : "Schlüssel"}</th>
                    <th>{vi ? "Thuật ngữ tiếng Đức chuẩn" : "Deutscher Text"}</th>
                    <th>{vi ? "Bản tiếng Việt" : "Vietnamesischer Text"}</th>
                    <th>{vi ? "Định dạng ngày / giờ / số" : "Formatierung"}</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {(overview?.localizationResources ?? []).map((lr) => (
                    <tr key={lr.resourceId}>
                      <td><code>{lr.resourceKey}</code></td>
                      <td className="text-xs font-medium">{lr.labelDe}</td>
                      <td className="text-xs">{lr.labelVi}</td>
                      <td className="text-xs">{`${lr.dateFormatPattern} · ${lr.timeFormatPattern} · '${lr.decimalSeparator}' ${lr.currencyCode}`}</td>
                      <td>
                        {overview?.canManageConfig && (
                          <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" onClick={() => { setLocTarget(lr); setLocDe(lr.labelDe); setLocVi(lr.labelVi); setLocDateFmt(lr.dateFormatPattern); setLocTimeFmt(lr.timeFormatPattern); }}>
                            {vi ? "Chỉnh sửa" : "Bearbeiten"}
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          </div>
        ) : overview?.integrations ? (
          <div className="space-y-4">
            <div className="grid gap-3 md:grid-cols-3">
              {overview.integrations.channels.map((ch) => (
                <div key={ch.channel} className="rounded-xl border border-[var(--border)] p-3 text-xs">
                  <div className="flex items-center justify-between gap-2">
                    <strong>{vi ? ch.labelVi : ch.labelDe}</strong>
                    <StatusBadge tone={ch.healthy ? "success" : "danger"}>{ch.mode}</StatusBadge>
                  </div>
                  <p className="mt-1 text-[var(--muted)]">{ch.detailVi}</p>
                </div>
              ))}
            </div>

            <div className="ui-table-card">
              <div className="ui-table-scroll">
                <table className="ui-table">
                <thead>
                  <tr>
                    <th>{vi ? "Kênh & Mức độ" : "Kanal & Schweregrad"}</th>
                    <th>{vi ? "Mô tả sự cố / Đồng bộ lỗi" : "Vorfall"}</th>
                    <th>{vi ? "Trạng thái & Thử lại" : "Status"}</th>
                    <th>{vi ? "Thao tác" : "Aktion"}</th>
                  </tr>
                </thead>
                <tbody>
                  {overview.integrations.incidents.length === 0 ? (
                    <tr><td colSpan={4} className="text-center text-xs text-[var(--muted)]">{vi ? "Chưa có sự cố tích hợp nào." : "Keine Vorfälle."}</td></tr>
                  ) : overview.integrations.incidents.map((inc) => (
                    <tr key={inc.incidentId}>
                      <td>
                        <strong>{inc.channel}</strong>
                        <div><StatusBadge tone={inc.severity === "CRITICAL" ? "danger" : "warn"}>{inc.severity}</StatusBadge></div>
                      </td>
                      <td className="text-xs">
                        <div>{vi ? inc.summaryVi : inc.summaryDe}</div>
                        {inc.idempotencyKey && <code className="text-[var(--muted)]">{inc.idempotencyKey}</code>}
                      </td>
                      <td>
                        <StatusBadge tone={inc.status === "RESOLVED" ? "success" : "danger"} icon={inc.status === "RESOLVED" ? CheckCircle2 : Database}>
                          {`${inc.status} (${inc.retryCount})`}
                        </StatusBadge>
                      </td>
                      <td>
                        {overview.canManageIntegrations && inc.status !== "RESOLVED" ? (
                          <div className="flex flex-wrap gap-1">
                            <button type="button" className="ui-btn ui-btn-primary ui-btn-sm" disabled={busy} onClick={async () => { await retryIntegrationIncident(inc.incidentId); await refreshAll(); }}>
                              <RefreshCw size={12} />
                              {vi ? "Thử lại" : "Retry"}
                            </button>
                            <button type="button" className="ui-btn ui-btn-secondary ui-btn-sm" disabled={busy} onClick={async () => { await resolveIntegrationIncident(inc.incidentId); await refreshAll(); }}>
                              {vi ? "Đóng sự cố" : "Schließen"}
                            </button>
                          </div>
                        ) : "—"}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>

            {overview.integrations.importJobs.length > 0 && (
              <div className="ui-table-card">
                <div className="ui-table-scroll">
                  <table className="ui-table">
                  <thead>
                    <tr>
                      <th>{vi ? "Tệp nhập CSV" : "Importdatei"}</th>
                      <th>{vi ? "Tổng / Thành công / Lỗi" : "Gesamt / OK / Fehler"}</th>
                      <th>{vi ? "Trạng thái" : "Status"}</th>
                      <th>{vi ? "Thời điểm" : "Zeit"}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {overview.integrations.importJobs.map((j) => (
                      <tr key={j.jobId}>
                        <td><strong>{j.fileName}</strong> ({j.jobType})</td>
                        <td className="text-xs">{`${j.totalRows} / ${j.successRows} / ${j.errorRows}`}</td>
                        <td><StatusBadge tone={j.errorRows > 0 ? "warn" : "success"}>{j.status}</StatusBadge></td>
                        <td className="text-xs">{dateTimeDE(j.createdAtUtc, lang)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                </div>
              </div>
            )}
          </div>
        ) : null}
      </div>

      {/* Modal: Create RuleSet */}
      <Modal open={showRuleModal} title={vi ? "Tạo phiên bản bộ quy tắc" : "Neue Regelversion"} onClose={() => setShowRuleModal(false)}>
        <form onSubmit={handleCreateRuleSet} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label><span>{vi ? "Mã bộ quy tắc" : "Code"}</span><input type="text" value={rsCode} onChange={(e) => setRsCode(e.target.value)} required placeholder="SFN-RULE-2027" /></label>
              <div className="grid grid-cols-2 gap-3">
                <label>
                  <span>{vi ? "Phân nhóm" : "Kategorie"}</span>
                  <select value={rsCategory} onChange={(e) => setRsCategory(e.target.value)}>
                    <option value="ALLOWANCE">ALLOWANCE</option>
                    <option value="INCOME_TAX">INCOME_TAX</option>
                    <option value="SOCIAL_INSURANCE">SOCIAL_INSURANCE</option>
                    <option value="GROSS">GROSS</option>
                  </select>
                </label>
                <label><span>{vi ? "Hiệu lực từ" : "Gültig ab"}</span><input type="date" value={rsEffFrom} onChange={(e) => setRsEffFrom(e.target.value)} required /></label>
              </div>
              <label><span>{vi ? "Phiên bản động cơ / Nguồn căn cứ" : "Engine / Quelle"}</span><input type="text" value={rsEngineVer} onChange={(e) => setRsEngineVer(e.target.value)} /></label>
              <label><span>{vi ? "Tài liệu tham chiếu" : "Referenz"}</span><input type="text" value={rsSource} onChange={(e) => setRsSource(e.target.value)} /></label>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setShowRuleModal(false)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Tạo phiên bản" : "Erstellen"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: DPO Review */}
      <Modal open={!!reviewTarget} title={vi ? "Xử lý yêu cầu bảo vệ dữ liệu (DPO)" : "DSB-Prüfung"} onClose={() => setReviewTarget(null)}>
        <form onSubmit={handleReviewPrivacy} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label>
                <span>{vi ? "Quyết định" : "Entscheidung"}</span>
                <select value={reviewDecision} onChange={(e) => setReviewDecision(e.target.value as "APPROVE" | "REJECT")}>
                  <option value="APPROVE">{vi ? "Chấp thuận (hoặc tự chặn nếu vướng lưu giữ luật định)" : "Genehmigen"}</option>
                  <option value="REJECT">{vi ? "Từ chối yêu cầu" : "Ablehnen"}</option>
                </select>
              </label>
              <label><span>{vi ? "Ghi chú của DPO" : "Begründung"}</span><textarea rows={3} value={reviewNotes} onChange={(e) => setReviewNotes(e.target.value)} required={reviewDecision === "REJECT"} /></label>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setReviewTarget(null)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Lưu quyết định" : "Speichern"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: Update Retention */}
      <Modal open={!!retEditTarget} title={vi ? "Cấu hình thời hạn lưu trữ" : "Aufbewahrungsfrist bearbeiten"} onClose={() => setRetEditTarget(null)}>
        <form onSubmit={async (e) => {
          e.preventDefault();
          if (!retEditTarget) return;
          const validationErr = findFormValidationError(e.currentTarget, vi);
          if (validationErr) return setFormError(validationErr);
          setBusy(true);
          try {
            await updateRetentionPolicy(retEditTarget.retentionPolicyId, { retentionMonths: Number(retMonths), deletionMethod: retMethod, approvalStatus: "APPROVED" });
            setRetEditTarget(null);
            await refreshAll();
          } catch (e2) {
            setFormError((e2 as Error).message);
          } finally {
            setBusy(false);
          }
        }} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label><span>{vi ? "Số tháng lưu trữ" : "Monate"}</span><input type="number" min={1} max={240} value={retMonths} onChange={(e) => setRetMonths(e.target.value)} required /></label>
              <label><span>{vi ? "Phương thức xử lý hết hạn" : "Löschmethode"}</span><input type="text" value={retMethod} onChange={(e) => setRetMethod(e.target.value)} /></label>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setRetEditTarget(null)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Cập nhật" : "Speichern"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: Legal Hold */}
      <Modal open={!!holdTarget} title={vi ? "Kích hoạt giữ dữ liệu pháp lý (Legal Hold)" : "Legal Hold aktivieren"} onClose={() => setHoldTarget(null)}>
        <form onSubmit={async (e) => {
          e.preventDefault();
          if (!holdTarget) return;
          const validationErr = findFormValidationError(e.currentTarget, vi);
          if (validationErr) return setFormError(validationErr);
          setBusy(true);
          try {
            await toggleLegalHold(holdTarget.retentionPolicyId, true, holdReason);
            setHoldTarget(null);
            await refreshAll();
          } catch (e2) {
            setFormError((e2 as Error).message);
          } finally {
            setBusy(false);
          }
        }} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label><span>{vi ? "Căn cứ thanh tra / tranh chấp pháp lý (tối thiểu 5 ký tự)" : "Begründung"}</span><textarea rows={3} value={holdReason} onChange={(e) => setHoldReason(e.target.value)} required /></label>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setHoldTarget(null)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Bật Legal Hold" : "Aktivieren"}</button>
          </div>
        </form>
      </Modal>

      {/* Modal: Localization */}
      <Modal open={!!locTarget} title={vi ? "Cập nhật tài nguyên bản địa hóa Đức" : "Lokalisierung bearbeiten"} onClose={() => setLocTarget(null)}>
        <form onSubmit={async (e) => {
          e.preventDefault();
          if (!locTarget) return;
          const validationErr = findFormValidationError(e.currentTarget, vi);
          if (validationErr) return setFormError(validationErr);
          setBusy(true);
          try {
            await saveLocalizationResource({
              resourceKey: locTarget.resourceKey,
              category: locTarget.category,
              labelDe: locDe,
              labelVi: locVi,
              dateFormatPattern: locDateFmt,
              timeFormatPattern: locTimeFmt,
              decimalSeparator: ",",
              currencyCode: "EUR",
            });
            setLocTarget(null);
            await refreshAll();
          } catch (e2) {
            setFormError((e2 as Error).message);
          } finally {
            setBusy(false);
          }
        }} noValidate>
          <div className="modal-body">
            <ModalAlert message={formError} />
            <fieldset className="editor-body" disabled={busy}>
              <label><span>{vi ? "Văn bản tiếng Đức chuẩn" : "Deutscher Text"}</span><input type="text" value={locDe} onChange={(e) => setLocDe(e.target.value)} required /></label>
              <label><span>{vi ? "Văn bản tiếng Việt" : "Vietnamesischer Text"}</span><input type="text" value={locVi} onChange={(e) => setLocVi(e.target.value)} required /></label>
              <div className="grid grid-cols-2 gap-3">
                <label><span>{vi ? "Định dạng ngày" : "Datumsformat"}</span><input type="text" value={locDateFmt} onChange={(e) => setLocDateFmt(e.target.value)} required /></label>
                <label><span>{vi ? "Định dạng giờ" : "Zeitformat"}</span><input type="text" value={locTimeFmt} onChange={(e) => setLocTimeFmt(e.target.value)} required /></label>
              </div>
            </fieldset>
          </div>
          <div className="modal-footer">
            <button type="button" className="ui-btn ui-btn-secondary" onClick={() => setLocTarget(null)}>{vi ? "Đóng" : "Abbrechen"}</button>
            <button type="submit" className="ui-btn ui-btn-primary" disabled={busy}>{vi ? "Lưu chuẩn bản địa hóa" : "Speichern"}</button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
