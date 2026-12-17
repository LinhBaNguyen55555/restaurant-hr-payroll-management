import { useCallback, useEffect, useId, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { AnimatePresence, motion } from "motion/react";
import { ReducedMotionConfig, spring } from "@animate-ui/react/utils/motion";
import { gsap } from "gsap";
import { useGSAP } from "@gsap/react";
import {
  LayoutDashboard,
  Building2,
  MapPin,
  Users,
  ShieldCheck,
  Search,
  Bell,
  ArrowUpRight,
  Plus,
  ArrowRight,
  LogOut,
  Menu,
  X,
  Copy,
  Globe2,
  Fingerprint,
  FileClock,
  CircleHelp,
  ChevronRight,
  Command,
  RefreshCw,
  Sun,
  Moon,
  ArrowLeftRight,
  Info,
  AlertCircle,
  Calendar,
  Clock,
  FileCheck,
  CalendarDays,
  BarChart3,
  Coins,
  HeartPulse,
  KeyRound,
  Landmark,
  ReceiptText,
  Send,
  Shield,
  ShieldAlert,
  Wallet,
} from "lucide-react";
import type { LucideIcon } from "lucide-react";
import {
  api,
  ApiError,
  dateDE,
  getMyNotifications,
  initials,
  translateAuditDetail,
  type NotificationItem,
  type User,
  type Workspace,
} from "./lib/api";
import { nowTimestamp } from "./lib/work-time";
import { EditButton, Empty, Loading, Modal, Press, Status } from "./components/experience";
import { PasswordInput } from "./components/ui/password-input";
import { Login, MfaGate } from "./components/auth";
import {
  Overview,
  BranchList,
  People,
  Accounts,
  Activity,
  BranchDetails,
  Security,
} from "./components/workspace";
import { WorkforceView } from "./components/workforce";
import { SchedulingView } from "./components/scheduling";
import { AttendanceView } from "./components/attendance";
import { ReconciliationView } from "./components/reconciliation";
import { LeaveView } from "./components/leave";
import { AllowancesView } from "./components/allowances";
import { ComplianceView } from "./components/compliance";
import { PayrollView } from "./components/payroll";
import { TaxView } from "./components/tax";
import { SocialInsuranceView } from "./components/social-insurance";
import { PayslipsView } from "./components/payslips";
import { AttendanceDashboardView } from "./components/attendance-dashboard";
import { PayrollOpsView } from "./components/payroll-ops";
import { GovernanceView } from "./components/governance";
import { EditorModal, type Editor } from "./components/editor";
import { I18nProvider, LanguageSwitcher } from "./lib/i18n";
import { useI18n } from "./lib/i18n-data";
import { findFormValidationError } from "./lib/form-validation";
import { observeMultilineCells } from "./lib/table-layout";
import "./App.css";
import "./admin.css";
import "./workspace.css";
import { DutyHome, WorkspaceActions } from "./components/role-home";
import { workspaceKind, workspaceNames } from "./lib/workspace-kind";
import { NoticeContext } from "./lib/notice";
export type Page =
  | "overview"
  | "workforce"
  | "scheduling"
  | "attendance"
  | "attendanceDashboard"
  | "reconciliation"
  | "leave"
  | "allowances"
  | "payroll"
  | "tax"
  | "socialInsurance"
  | "payslips"
  | "payrollOps"
  | "compliance"
  | "branches"
  | "entities"
  | "people"
  | "access"
  | "governance"
  | "security"
  | "activity";
const navDefinition: {
  page: Page;
  deLabel: string;
  key: string;
  icon: LucideIcon;
  permission?: string;
}[] = [
  { page: "overview", deLabel: "Übersicht", key: "nav.overview", icon: LayoutDashboard },
  {
    page: "workforce",
    deLabel: "Personal & Verträge",
    key: "nav.workforce",
    icon: Users,
    permission: "workforce.read",
  },
  {
    page: "scheduling",
    deLabel: "Schichtplanung",
    key: "nav.scheduling",
    icon: Calendar,
    permission: "schedule.read",
  },
  {
    page: "attendance",
    deLabel: "Zeiterfassung",
    key: "nav.attendance",
    icon: Clock,
  },
  {
    page: "reconciliation",
    deLabel: "Soll-Ist-Abgleich",
    key: "nav.reconciliation",
    icon: FileCheck,
    permission: "schedule.write",
  },
  {
    page: "leave",
    deLabel: "Urlaub & Abwesenheit",
    key: "nav.leave",
    icon: CalendarDays,
  },
  {
    page: "attendanceDashboard",
    deLabel: "Arbeitszeit- & Zuschlagsübersicht",
    key: "nav.attendanceDashboard",
    icon: BarChart3,
  },
  {
    page: "allowances",
    deLabel: "SFN-Zuschläge & Feiertage",
    key: "nav.allowances",
    icon: Coins,
    permission: "allowance.read",
  },
  {
    page: "payroll",
    deLabel: "Bruttolohn & Bezüge",
    key: "nav.payroll",
    icon: Wallet,
    permission: "payroll.read",
  },
  {
    page: "tax",
    deLabel: "Lohnsteuer & ELStAM",
    key: "nav.tax",
    icon: Landmark,
    permission: "payroll.read",
  },
  {
    page: "socialInsurance",
    deLabel: "Sozialversicherung & Abzüge",
    key: "nav.socialInsurance",
    icon: HeartPulse,
    permission: "payroll.read",
  },
  {
    page: "payslips",
    deLabel: "Nettolohn & Entgeltbescheinigung",
    key: "nav.payslips",
    icon: ReceiptText,
  },
  {
    page: "payrollOps",
    deLabel: "Lohnabschluss, SEPA & Meldungen",
    key: "nav.payrollOps",
    icon: Send,
  },
  {
    page: "compliance",
    deLabel: "Arbeitszeit-Compliance",
    key: "nav.compliance",
    icon: ShieldAlert,
    permission: "compliance.read",
  },
  {
    page: "branches",
    deLabel: "Niederlassungen",
    key: "nav.branches",
    icon: Building2,
    permission: "org.read",
  },
  {
    page: "entities",
    deLabel: "Rechtseinheiten",
    key: "nav.entities",
    icon: Globe2,
    permission: "org.read",
  },
  {
    page: "people",
    deLabel: "Team & Zuordnungen",
    key: "nav.people",
    icon: Users,
    permission: "workforce.read",
  },
  {
    page: "access",
    deLabel: "Konten & Rollen",
    key: "nav.access",
    icon: ShieldCheck,
    permission: "iam.read",
  },
  {
    page: "governance",
    deLabel: "Regelwerke, Datenschutz & Revision",
    key: "nav.governance",
    icon: Shield,
  },
  { page: "security", deLabel: "Meine Sicherheit", key: "nav.security", icon: Fingerprint },
  {
    page: "activity",
    deLabel: "Aktivitätsprotokoll",
    key: "nav.activity",
    icon: FileClock,
    permission: "audit.read",
  },
];
const navigationGroups: { vi: string; de: string; pages: Page[] }[] = [
  { vi: "Vận hành", de: "Betrieb", pages: ["overview", "scheduling", "attendance", "leave"] },
  { vi: "Nhân sự & tổ chức", de: "Personal & Organisation", pages: ["workforce", "people", "branches", "entities"] },
  { vi: "Giờ công & phụ cấp", de: "Arbeitszeit & Zuschläge", pages: ["attendanceDashboard", "reconciliation", "allowances", "compliance"] },
  { vi: "Tiền lương & thuế Đức", de: "Lohn & Steuer", pages: ["payroll", "tax", "socialInsurance", "payslips", "payrollOps"] },
  { vi: "Quản trị hệ thống", de: "Systemverwaltung", pages: ["access", "governance", "activity", "security"] },
];
const fromHash = (): Page =>
  navDefinition.some((n) => n.page === location.hash.slice(1))
    ? (location.hash.slice(1) as Page)
    : "overview";
export default function App() {
  return (
    <ReducedMotionConfig>
      <I18nProvider>
        <Application />
      </I18nProvider>
    </ReducedMotionConfig>
  );
}
function Application() {
  const { lang, t, roleName } = useI18n();
  const [user, setUser] = useState<User | null>(null);
  const [ready, setReady] = useState(false);
  const [data, setData] = useState<Workspace | null>(null);
  const isPersonalPayslipOnly =
    data != null &&
    !data.permissions.includes("payroll.read") &&
    data.selfEmployeeId != null;
  const hasAdminGov =
    data != null &&
    ["audit.read", "privacy.read", "retention.read", "integration.read", "config.write", "allowance.write"].some((p) =>
      data.permissions.includes(p),
    );
  const nav = navDefinition.map((n) => ({
    ...n,
    label:
      n.page === "payslips" && isPersonalPayslipOnly
        ? t("nav.myPayslips", "Meine Entgeltbescheinigungen")
        : n.page === "governance" && data != null && !hasAdminGov && data.selfEmployeeId != null
          ? t("nav.myPrivacy", "Meine Datenschutzrechte")
          : t(n.key, n.deLabel),
  }));
  const [page, setPage] = useState<Page>(fromHash);
  const [mobile, setMobile] = useState(false);
  const [dark, setDark] = useState(
    () => localStorage.getItem("atelier-theme") === "dark",
  );
  const [error, setError] = useState("");
  const [toast, setToast] = useState("");
  const [editor, setEditor] = useState<Editor | null>(null);
  const [branchId, setBranchId] = useState<string | null>(null);
  const [dutyBranch, setDutyBranch] = useState("");
  const [scheduleDay, setScheduleDay] = useState<string>();
  const [command, setCommand] = useState(false);
  const [query, setQuery] = useState("");
  const [help, setHelp] = useState(false);
  const [passwordModal, setPasswordModal] = useState(false);
  const [notifications, setNotifications] = useState(false);
  const [resetPasswordInfo, setResetPasswordInfo] = useState<{
    name: string;
    email: string;
    defaultPassword: string;
  } | null>(null);
  const [history, setHistory] = useState<string | null>(null);
  const [personalNotifs, setPersonalNotifs] = useState<NotificationItem[]>([]);
  const [todayTs] = useState(nowTimestamp);
  const content = useRef<HTMLElement>(null);
  const needsMfa =
    !!user && (user.mfaEnabled || user.mfaRequired) && !user.mfaVerified;
  const sessionKey = user
    ? `${user.id}:${user.mfaEnabled}:${user.mfaRequired}:${user.mfaVerified}`
    : "";
  const load = useCallback(async () => {
    try {
      const next = await api<Workspace>("/workspace");
      setData(next);
      setUser(next.user);
      setError("");
      if (next.selfEmployeeId != null) {
        getMyNotifications().then(setPersonalNotifs).catch(() => setPersonalNotifs([]));
      } else {
        setPersonalNotifs([]);
      }
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) {
        setUser(null);
        setData(null);
      } else setError((e as Error).message);
    }
  }, []);
  useEffect(() => {
    api<User>("/auth/me")
      .then(setUser)
      .catch(() => {})
      .finally(() => setReady(true));
  }, []);
  useEffect(() => {
    if (!sessionKey || needsMfa) return;
    let active = true;
    api<Workspace>("/workspace")
      .then((next) => {
        if (!active) return;
        setData(next);
        setUser(next.user);
        setError("");
        if (next.selfEmployeeId != null) {
          getMyNotifications()
            .then((rows) => {
              if (active) setPersonalNotifs(rows);
            })
            .catch(() => {
              if (active) setPersonalNotifs([]);
            });
        } else {
          setPersonalNotifs([]);
        }
      })
      .catch((e) => {
        if (!active) return;
        if (e instanceof ApiError && e.status === 401) {
          setUser(null);
          setData(null);
        } else {
          setError((e as Error).message);
        }
      });
    return () => {
      active = false;
    };
  }, [sessionKey, needsMfa]);
  useEffect(() => {
    document.documentElement.classList.toggle("dark", dark);
    localStorage.setItem("atelier-theme", dark ? "dark" : "light");
  }, [dark]);
  useEffect(() => observeMultilineCells(document.body), []);
  useEffect(() => {
    if (toast) {
      const id = setTimeout(() => setToast(""), 4500);
      return () => clearTimeout(id);
    }
  }, [toast]);
  useEffect(() => {
    const hash = () => setPage(fromHash());
    const key = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        setCommand((v) => !v);
      }
    };
    window.addEventListener("hashchange", hash);
    window.addEventListener("keydown", key);
    return () => {
      window.removeEventListener("hashchange", hash);
      window.removeEventListener("keydown", key);
    };
  }, []);
  useGSAP(
    () => {
      const mm = gsap.matchMedia();
      mm.add("(prefers-reduced-motion: no-preference)", () => {
        gsap.from(".reveal", {
          y: 15,
          opacity: 0,
          duration: 0.48,
          stagger: 0.055,
          ease: "power2.out",
          clearProps: "all",
        });
      });
      return () => mm.revert();
    },
    { scope: content, dependencies: [page, !!data], revertOnUpdate: true },
  );
  const navigate = (to: Page) => {
    setScheduleDay(undefined);
    location.hash = to;
    setPage(to);
    setMobile(false);
    setCommand(false);
    window.scrollTo({ top: 0 });
  };
  const has = (p: string) => data?.permissions.includes(p) || false;
  const logout = async () => {
    try {
      await api("/auth/logout", "POST");
      setUser(null);
      setData(null);
      setPersonalNotifs([]);
      location.hash = "overview";
      setPage("overview");
    } catch (e) {
      setToast((e as Error).message);
    }
  };
  if (!ready) return <Loading />;
  if (!user || new URLSearchParams(location.search).has("reset"))
    return (
      <Login
        onLogin={(u) => {
          setUser(u);
          location.hash = "overview";
          setPage("overview");
        }}
        dark={dark}
        onToggleTheme={() => setDark((v) => !v)}
      />
    );
  if (needsMfa)
    return <MfaGate user={user} onComplete={setUser} onLogout={logout} dark={dark} onToggleTheme={() => setDark((v) => !v)} />;
  if (!data)
    return error ? (
      <div className="connection-state">
        <AlertCircle />
        <h2>{lang === "vi" ? "Mất kết nối máy chủ" : "Verbindung unterbrochen"}</h2>
        <p>{error}</p>
        <Press onClick={load}>{lang === "vi" ? "Thử lại" : "Erneut versuchen"}</Press>
        <button className="text-button" onClick={logout}>
          {lang === "vi" ? "Đăng xuất" : "Abmelden"}
        </button>
      </div>
    ) : (
      <Loading />
    );
  const selected = data.branches.find((b) => b.id === branchId);
  const kind = workspaceKind(data);
  const personal = kind === "employee" || kind === "kitchen";
  const activeBranch = data.branches.some(b => b.id === dutyBranch) ? dutyBranch : data.branches[0]?.id ?? "";
  const workspaceTitle = workspaceNames[kind][lang];
  const canAccessPage = (item: { page: Page; permission?: string }) => {
    if (item.permission && !has(item.permission)) return false;
    if (item.page === "attendance") return data.selfEmployeeId != null || has("schedule.write") || has("biometric.read");
    if (item.page === "attendanceDashboard") {
      return data.selfEmployeeId != null || has("schedule.write") || has("biometric.read") || has("payroll.read") || has("allowance.write");
    }
    if (item.page === "leave") return data.selfEmployeeId != null || has("schedule.write") || has("workforce.write");
    if (item.page === "payslips") return has("payroll.read") || data.selfEmployeeId != null;
    if (item.page === "payrollOps") {
      return has("payroll.read") || has("finance.approve") || has("payroll.export") || has("statutory.submit");
    }
    if (item.page === "governance") return hasAdminGov || data.selfEmployeeId != null;
    return true;
  };
  const current = nav.find((n) => n.page === page)!;
  const allowed = canAccessPage(current);
  const date = new Intl.DateTimeFormat(lang === "vi" ? "vi-VN" : "de-DE", {
    day: "numeric",
    month: "long",
    year: "numeric",
    timeZone: "Europe/Berlin",
  }).format(todayTs);
  return (
    <NoticeContext.Provider value={setToast}><div className={`app-shell workspace-shell workspace-${kind}`} data-screen={page}>
      {mobile && (
        <button
          className="mobile-backdrop"
          aria-label={t("ui.close", "Navigation schließen")}
          onClick={() => setMobile(false)}
        />
      )}
      <aside id="workspace-navigation" className={`sidebar ${mobile ? "sidebar-open" : ""}`}
        onKeyDown={(event) => { if (event.key === "Escape") setMobile(false); }}>
        {mobile && <button className="drawer-close" onClick={() => setMobile(false)}
          aria-label={lang === "vi" ? "Đóng menu" : "Menü schließen"}><X size={18} /></button>}
        <a
          className="brand"
          href="#overview"
          onClick={() => navigate("overview")}
        >
          <span className="brand-mark">
            a<span>.</span>
          </span>
          <div>
            atelier<span>{workspaceTitle}</span>
          </div>
        </a>
        <div className="admin-nav-groups">
          {navigationGroups.map((group) => {
            const items = nav.filter((item) =>
              group.pages.includes(item.page) && canAccessPage(item)
            );
            const label = items.length === 1 && items[0].page === "security"
              ? (lang === "vi" ? "Tài khoản cá nhân" : "Mein Konto")
              : items.length === 1 && items[0].page === "payslips"
                ? (lang === "vi" ? "Phiếu lương cá nhân" : "Meine Bescheinigungen")
                : group.de === "Systemverwaltung" && !has("iam.read") && !hasAdminGov
                  ? (lang === "vi" ? "Tài khoản & Dữ liệu cá nhân" : "Konto & Datenschutz")
                  : group[lang];
            return items.length > 0 && (
              <nav key={group.de} aria-label={label}>
                <div className="nav-caption">{label}</div>
                {items.map((item) => (
                  <NavItem key={item.page} item={item} page={page} navigate={navigate}
                    count={item.page === "branches" ? data.branches.length : undefined} />
                ))}
              </nav>
            );
          })}
        </div>
        <div className="sidebar-bottom">
          <button className="help-button" onClick={() => setHelp(true)}>
            <CircleHelp size={17} /> {lang === "vi" ? "Trợ giúp & Hướng dẫn" : "Hilfe & Orientierung"}{" "}
            <ArrowUpRight size={14} />
          </button>
        </div>
      </aside>
      <div className="main-shell">
        <header className="topbar">
          <div className="topbar-left">
            <div className="breadcrumb">
              <button
                className="icon-button mobile-menu"
                aria-controls="workspace-navigation"
                aria-expanded={mobile}
                aria-label={t("ui.open_nav", "Navigation öffnen")}
                onClick={() => setMobile(true)}
              >
                <Menu size={20} />
              </button>
              <span>{workspaceTitle}</span>
              <ChevronRight size={13} />
              <b>{current.label}</b>
            </div>
            <div className="topbar-date" title={`${date} · Europe/Berlin`}>
              <CalendarDays size={13} aria-hidden="true" />
              <span>{date} · Berlin</span>
            </div>
          </div>
          <div className="topbar-actions">
            <button className="search-trigger" aria-label={t("ui.search", "Suchen …")} onClick={() => setCommand(true)}>
              <Search size={16} />
              <span>{t("ui.search", "Suchen …")}</span>
              <kbd>{/Mac|iPhone|iPad/.test(navigator.platform) ? "⌘ K" : "Ctrl K"}</kbd>
            </button>
            <span className="topbar-divider" />
            <LanguageSwitcher />
            <button
              className="icon-button"
              aria-label={dark ? (lang === "vi" ? "Giao diện sáng" : "Helles Design") : (lang === "vi" ? "Giao diện tối" : "Dunkles Design")}
              title={dark ? (lang === "vi" ? "Giao diện sáng" : "Helles Design") : (lang === "vi" ? "Giao diện tối" : "Dunkles Design")}
              onClick={() => setDark((v) => !v)}
            >
              {dark ? <Sun size={18} /> : <Moon size={18} />}
            </button>
            {(has("audit.read") || data.selfEmployeeId != null) && (
              <button
                className="icon-button notification-button"
                aria-label={t("ui.notifications", "Aktivitäten anzeigen")}
                onClick={() => setNotifications(true)}
              >
                <Bell size={18} />
                {(personalNotifs.some((n) => n.status === "UNREAD") || (has("audit.read") && data.audit.length > 0)) && <i />}
              </button>
            )}
            <span className="topbar-divider" />
            <div className="topbar-profile">
              <span className="avatar avatar-small avatar-peach">
                {initials(user.name)}
              </span>
              <div className="topbar-profile-info">
                <b>{user.name}</b>
                <small>{roleName(user.roles[0])}</small>
              </div>
              <button
                type="button"
                className="icon-button topbar-pw-btn"
                aria-label={lang === "vi" ? "Đổi mật khẩu" : "Passwort ändern"}
                title={lang === "vi" ? "Đổi mật khẩu" : "Passwort ändern"}
                onClick={() => setPasswordModal(true)}
              >
                <KeyRound size={15} />
              </button>
              <button
                type="button"
                className="icon-button topbar-logout"
                aria-label={t("ui.logout", "Abmelden")}
                title={t("ui.logout", "Abmelden")}
                onClick={logout}
              >
                <LogOut size={16} />
              </button>
            </div>
          </div>
        </header>
        <main ref={content} className="main-content" id="main-content">
          {error && (
            <div className="error-banner" role="alert">
              <AlertCircle size={17} />
              {error}
              <button onClick={load}>
                <RefreshCw size={14} /> {t("ui.reload", "Neu laden")}
              </button>
            </div>
          )}
          {(() => {
            const hasHeadingActions =
              (page === "overview" && has("audit.read")) ||
              ((["overview", "branches"] as Page[]).includes(page) && has("org.write")) ||
              (page === "entities" && has("org.write") && user.roles.includes("SYSTEM_ADMIN")) ||
              (page === "access" && has("iam.write")) ||
              (page === "people" && has("assignment.write"));
            if (!hasHeadingActions) return null;
            return (
              <div className="heading-actions-bar reveal">
                <div className="heading-actions">
                  {page === "overview" && has("audit.read") && (
                    <button
                      className="button button-secondary"
                      onClick={() => navigate("activity")}
                    >
                      <FileClock size={16} /> {t("ui.activities", "Aktivitäten")}
                    </button>
                  )}
                  {(["overview", "branches"] as Page[]).includes(page) &&
                    has("org.write") && (
                      <Press onClick={() => setEditor({ kind: "branch" })}>
                        <Plus size={17} /> {t("btn.add_branch", "Niederlassung hinzufügen")}
                      </Press>
                    )}
                  {page === "entities" && has("org.write") && user.roles.includes("SYSTEM_ADMIN") && (
                    <Press onClick={() => setEditor({ kind: "entity" })}>
                      <Plus size={17} /> {t("btn.add_entity", "Rechtseinheit hinzufügen")}
                    </Press>
                  )}
                  {page === "access" && has("iam.write") && (
                    <Press onClick={() => setEditor({ kind: "user" })}>
                      <Plus size={17} /> {t("btn.add_user", "Konto anlegen")}
                    </Press>
                  )}
                  {page === "people" && has("assignment.write") && (
                    <Press onClick={() => setEditor({ kind: "assignment" })}>
                      <ArrowLeftRight size={17} /> {t("btn.assign_team", "Neue Zuordnung")}
                    </Press>
                  )}
                </div>
              </div>
            );
          })()}
          {!allowed ? (
            <Empty
              title={lang === "vi" ? "Khu vực này được bảo vệ" : "Dieser Bereich ist geschützt"}
              text={lang === "vi" ? "Tài khoản của bạn không có quyền truy cập vào mục này." : "Ihr Konto hat keinen Zugriff auf diese Ansicht."}
            />
          ) : (
            <>
              {page === "overview" && <WorkspaceActions data={data} navigate={navigate} />}
              {page === "overview" && (personal || kind === "manager") && (
                <DutyHome data={data} branchId={activeBranch} onBranch={setDutyBranch} navigate={navigate}
                  openWeek={(day) => { navigate("scheduling"); setScheduleDay(day); }} />
              )}
              {page === "overview" && !personal && (
                <Overview
                  data={data}
                  navigate={navigate}
                  onBranch={setBranchId}
                  onEdit={(row) => setEditor({ kind: "branch", row })}
                />
              )}
              {page === "branches" && (
                <BranchList
                  data={data}
                  onBranch={setBranchId}
                  onEdit={(row) => setEditor({ kind: "branch", row })}
                />
              )}
              {page === "entities" && (
                <div className="panel reveal">
                  <div className="panel-heading">
                    <h2>
                      {lang === "vi" ? "Danh sách pháp nhân" : "Ihre Rechtseinheiten"}{" "}
                      <span className="count">{data.entities.length}</span>
                    </h2>
                    <span className="muted">Deutschland · EUR</span>
                  </div>
                  <div className="table-scroll">
                    <table>
                      <thead>
                        <tr>
                          <th>{lang === "vi" ? "Pháp nhân" : "Rechtseinheit"}</th>
                          <th>{lang === "vi" ? "Số ĐKKD" : "Registrierung"}</th>
                          <th>{lang === "vi" ? "Chi nhánh" : "Niederlassungen"}</th>
                          <th>{lang === "vi" ? "Trạng thái" : "Status"}</th>
                          {has("org.write") && <th>{lang === "vi" ? "Thao tác" : "Aktionen"}</th>}
                        </tr>
                      </thead>
                      <tbody>
                        {data.entities.map((e) => (
                          <tr key={e.id}>
                            <td>
                              <div className="table-identity">
                                <span className="entity-icon">
                                  <Globe2 size={20} />
                                </span>
                                <div>
                                  <b>{e.name}</b>
                                  <small>
                                    {e.code} · {e.address}
                                  </small>
                                </div>
                              </div>
                            </td>
                            <td>{e.registrationNumber}</td>
                            <td>
                              {
                                data.branches.filter(
                                  (b) => b.legalEntityId === e.id,
                                ).length
                              }{" "}
                              {lang === "vi" ? "chi nhánh" : "Standorte"}
                            </td>
                            <td>
                              <Status active={e.active} />
                            </td>
                            {has("org.write") && <td>
                              {(user.roles.includes("SYSTEM_ADMIN") || user.legalEntityIds.includes(e.id)) &&
                                <EditButton name={e.name} onClick={() => setEditor({ kind: "entity", row: e })} />}
                            </td>}
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                  {!data.entities.length && (
                    <Empty
                      title={lang === "vi" ? "Chưa có pháp nhân nào" : "Noch keine Rechtseinheiten"}
                      text={
                        lang === "vi"
                          ? "Vui lòng khởi tạo cấu trúc pháp lý trước tiên cho doanh nghiệp."
                          : "Legen Sie zuerst die juristische Struktur Ihrer Organisation an."
                      }
                    />
                  )}
                </div>
              )}
              {page === "workforce" && (
                <WorkforceView branches={data.branches} canEdit={has("workforce.write")} onChanged={load} />
              )}
              {page === "scheduling" && (
                <SchedulingView branches={data.branches} locations={data.locations} canManage={has("schedule.write")}
                  canSignOffHardBusy={has("compliance.signoff")} selfEmployeeId={data.selfEmployeeId}
                  selfPostings={data.selfPostings} selectedBranchId={activeBranch} setSelectedBranchId={setDutyBranch}
                  initialDay={scheduleDay} />
              )}
              {page === "attendance" && (
                <AttendanceView
                  branches={data.branches}
                  canManage={has("schedule.write")}
                  canReviewBiometrics={has("biometric.read") || has("biometric.review")}
                  selfEmployeeId={data.selfEmployeeId}
                />
              )}
              {page === "reconciliation" && (
                <ReconciliationView branches={data.branches} currentUserId={user?.id} selfEmployeeId={data.selfEmployeeId} userRoles={user.roles} />
              )}
              {page === "leave" && (
                <LeaveView canReview={has("schedule.write")} canRecord={has("workforce.write")} canRequest={data.selfEmployeeId != null} selfEmployeeId={data.selfEmployeeId} />
              )}
              {page === "allowances" && (
                <AllowancesView branches={data.branches} entities={data.entities} canManagePolicy={has("allowance.write")} />
              )}
              {page === "attendanceDashboard" && (
                <AttendanceDashboardView entities={data.entities} branches={data.branches} />
              )}
              {page === "payroll" && (
                <PayrollView entities={data.entities} branches={data.branches} canWrite={has("payroll.write")} />
              )}
              {page === "tax" && (
                <TaxView entities={data.entities} canWriteTax={has("payroll.tax.write")} />
              )}
              {page === "socialInsurance" && (
                <SocialInsuranceView entities={data.entities} canWrite={has("payroll.write")} />
              )}
              {page === "payslips" && (
                <PayslipsView entities={data.entities} canManage={has("payroll.read")} canWrite={has("payroll.write")} />
              )}
              {page === "payrollOps" && (
                <PayrollOpsView entities={data.entities} />
              )}
              {page === "governance" && (
                <GovernanceView entities={data.entities} selfEmployeeId={data.selfEmployeeId} hasAdminAccess={hasAdminGov} />
              )}
              {page === "compliance" && (
                <ComplianceView branches={data.branches} entities={data.entities} userRoles={user.roles} selfEmployeeId={data.selfEmployeeId} canSignOff={has("compliance.signoff")} />
              )}
              {page === "people" && (
                <People
                  data={data}
                  onAssign={(employeeId) =>
                    setEditor({ kind: "assignment", employeeId })
                  }
                  onHistory={setHistory}
                  onEnd={(row) => setEditor({ kind: "end", row })}
                />
              )}
              {page === "access" && (
                <Accounts
                  data={data}
                  onEdit={(row) => setEditor({ kind: "user", row })}
                  onReset={async (row) => {
                    try {
                      const r = await api<{
                        name: string;
                        email: string;
                        defaultPassword: string;
                      }>(
                        `/iam/users/${row.id}/reset-default-password`,
                        "POST",
                      );
                      setResetPasswordInfo(r);
                      await load();
                    } catch (e) {
                      setToast((e as Error).message);
                    }
                  }}
                />
              )}
              {page === "security" && (
                <Security
                  user={user}
                  onUser={setUser}
                  notify={setToast}
                  data={data}
                  onLogout={() => {
                    setUser(null);
                    setData(null);
                  }}
                />
              )}
              {page === "activity" && (
                <div className="panel reveal">
                  <div className="panel-heading">
                    <h2>{lang === "vi" ? "Lịch sử hoạt động" : "Aktivitätsverlauf"}</h2>
                    <span className="muted">
                      {lang === "vi"
                        ? `${data.audit.length} sự kiện gần nhất trong phạm vi quyền hạn`
                        : `Letzte ${data.audit.length} Ereignisse im berechtigten Bereich`}
                    </span>
                  </div>
                  <Activity data={data} />
                </div>
              )}
            </>
          )}
          <footer className="content-footer">
            <span>
              <span className="status-dot" />{" "}
              {lang === "vi" ? "Đã kết nối với không gian làm việc" : "Mit Ihrem Arbeitsbereich verbunden"}
            </span>
            <span>
              Atelier · {lang === "vi" ? "Hệ thống quản trị nhân sự" : "Workforce & HR Management"} <i>/</i> Europe/Berlin
            </span>
          </footer>
        </main>
      </div>
      {personal && (
        <nav
          className="pwa-bottom-nav"
          aria-label={lang === "vi" ? "Điều hướng nhanh nhân viên PWA" : "Mitarbeiter PWA Navigation"}
        >
          {([
            ["attendance", Clock, lang === "vi" ? "Chấm công" : "Stempeln"],
            ["overview", LayoutDashboard, lang === "vi" ? "Tổng quan" : "Start"],
            ["scheduling", Calendar, lang === "vi" ? "Lịch ca" : "Schichten"],
            ["leave", CalendarDays, lang === "vi" ? "Nghỉ phép" : "Urlaub"],
            ["security", Fingerprint, lang === "vi" ? "Tài khoản" : "Konto"],
          ] as [Page, LucideIcon, string][]).map(([targetPage, Icon, label]) => (
            <button
              key={targetPage}
              type="button"
              onClick={() => navigate(targetPage)}
              className={`pwa-bottom-item ${page === targetPage ? "is-active" : ""}`}
            >
              <Icon size={18} />
              <span>{label}</span>
            </button>
          ))}
        </nav>
      )}
      {editor && (
        <EditorModal
          editor={editor}
          data={data}
          onClose={() => setEditor(null)}
          onSaved={async (message) => {
            setEditor(null);
            await load();
            setToast(message);
          }}
        />
      )}
      <Modal
        open={!!selected}
        onClose={() => setBranchId(null)}
        title={selected?.name || (lang === "vi" ? "Chi nhánh" : "Niederlassung")}
        description={selected ? `${selected.code} · ${selected.city}` : ""}
        drawer
        wide
      >
      {selected && (
          <BranchDetails branch={selected} data={data} onEdit={(ed) => { setBranchId(null); setEditor(ed); }} />
        )}
      </Modal>
      <Modal
        open={!!history}
        onClose={() => setHistory(null)}
        title={lang === "vi" ? "Lịch sử phân công" : "Zuordnungshistorie"}
        description={data.employees.find((e) => e.id === history)?.name}
      >
        <div className="modal-body history-list">
          {data.assignments
            .filter((a) => a.employeeId === history)
            .sort((a, b) => b.validFrom.localeCompare(a.validFrom))
            .map((a) => (
              <div className="history-item" key={a.id}>
                <MapPin size={18} />
                <div>
                  <b>{data.branches.find((b) => b.id === a.branchId)?.name}</b>
                  <p>
                    {dateDE(a.validFrom, lang)} — {dateDE(a.validTo, lang)}
                  </p>
                  <small>{translateAuditDetail(a.reason, lang)}</small>
                  {a.addressSnapshot && (
                    <small>
                      {a.addressSnapshot} ·{" "}
                      {a.stateCode ? data.states[a.stateCode] : ""} ·{" "}
                      {a.timezone}
                    </small>
                  )}
                </div>
              </div>
            ))}
        </div>
      </Modal>
      <Modal
        open={command}
        onClose={() => setCommand(false)}
        title={lang === "vi" ? "Tìm nhanh (Quick Search)" : "Schnell finden"}
        description={
          lang === "vi"
            ? "Mục điều hướng và chi nhánh trong không gian làm việc"
            : "Ansichten und Niederlassungen in Ihrem Arbeitsbereich"
        }
      >
        <div className="modal-body">
          <div className="search-field">
            <Search size={18} />
            <input
              autoFocus
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder={lang === "vi" ? "Nhập tên mục hoặc chi nhánh …" : "Name oder Bereich eingeben …"}
            />
          </div>
          <div className="command-results">
            {nav
              .filter(
                (n) =>
                  canAccessPage(n) &&
                  n.label.toLowerCase().includes(query.toLowerCase()),
              )
              .map((n) => (
                <button key={n.page} onClick={() => navigate(n.page)}>
                  <n.icon size={18} />
                  <span>{n.label}</span>
                  <ArrowRight size={15} />
                </button>
              ))}
            {data.branches
              .filter((b) =>
                `${b.name} ${b.city}`
                  .toLowerCase()
                  .includes(query.toLowerCase()),
              )
              .map((b) => (
                <button
                  key={b.id}
                  onClick={() => {
                    setCommand(false);
                    setBranchId(b.id);
                  }}
                >
                  <Building2 size={18} />
                  <span>
                    {b.name}
                    <small>{b.city}</small>
                  </span>
                  <ArrowUpRight size={15} />
                </button>
              ))}
          </div>
        </div>
      </Modal>
      <Modal
        open={notifications}
        onClose={() => setNotifications(false)}
        title={lang === "vi" ? "Thông báo & Cập nhật" : "Meldungen & Neuigkeiten"}
        description={
          lang === "vi"
            ? "Thông báo lịch làm việc, đổi ca và nhật ký hoạt động gần đây"
            : "Schichtmeldungen, Tauschanfragen und letzte Änderungen"
        }
        wide
      >
        <div className="modal-body space-y-5">
          {personalNotifs.length > 0 && (
            <section className="space-y-2.5">
              <h3 className="text-xs font-bold uppercase tracking-wider" style={{ color: "var(--muted)" }}>
                {lang === "vi" ? "Thông báo cá nhân" : "Persönliche Benachrichtigungen"}
              </h3>
              <ul className="space-y-2">
                {personalNotifs.map((n) => (
                  <li key={n.notificationId} className="ui-card" style={{ padding: "0.75rem 1rem" }}>
                    <div className="flex items-center justify-between gap-2">
                      <b className="text-sm">{n.title}</b>
                      <small style={{ color: "var(--muted)" }}>
                        {new Date(n.createdAtUtc).toLocaleDateString(lang === "vi" ? "vi-VN" : "de-DE")}
                      </small>
                    </div>
                    <p className="text-xs mt-1" style={{ color: "var(--muted)" }}>{n.message}</p>
                  </li>
                ))}
              </ul>
            </section>
          )}
          {!has("audit.read") && personalNotifs.length === 0 && (
            <Empty
              title={lang === "vi" ? "Chưa có thông báo mới" : "Keine neuen Benachrichtigungen"}
              text={
                lang === "vi"
                  ? "Các cập nhật về lịch ca và đơn từ của bạn sẽ hiển thị tại đây."
                  : "Aktualisierungen zu Ihren Schichten und Anträgen erscheinen hier."
              }
            />
          )}
          {has("audit.read") && <Activity data={data} limit={8} />}
        </div>
      </Modal>
      <Modal
        open={help}
        onClose={() => setHelp(false)}
        title={lang === "vi" ? "Chào mừng đến với Atelier" : "Willkommen bei Atelier"}
        description={
          lang === "vi"
            ? "Không gian làm việc quản trị nhân sự và chuỗi chi nhánh nhà hàng"
            : "Ihr Arbeitsbereich für Menschen und Standorte"
        }
      >
        <div className="modal-body help-content">
          <div className="help-brand">a.</div>
          <h3>{lang === "vi" ? "Kết nối nhân sự, chuẩn hóa quy trình." : "Struktur, die Menschen verbindet."}</h3>
          <p>
            {lang === "vi"
              ? "Tại mục Chi nhánh, bạn quản lý chuỗi nhà hàng và các địa điểm làm việc thực tế. Mục Pháp nhân phản ánh cơ cấu tổ chức doanh nghiệp. Mục Nhân sự & Phân công theo dõi thời hạn hiệu lực của từng vị trí."
              : "Unter Niederlassungen verwalten Sie Restaurants und tatsächliche Arbeitsorte. Rechtseinheiten bilden Ihre Organisation ab. Team & Zuordnungen zeigt gültige Einsatzzeiträume."}
          </p>
          <p>
            {lang === "vi"
              ? "Mục Tài khoản & Phân quyền dành riêng cho Quản trị viên (RBAC). Mục Bảo mật tài khoản cho phép cài đặt xác thực 2 lớp (MFA) và kiểm tra các phiên đăng nhập."
              : "Konten & Rollen ist der Administration vorbehalten. Meine Sicherheit enthält Ihren Authenticator und aktive Sitzungen."}
          </p>
          <div className="note">
            <Command size={17} />
            <span>
              {lang === "vi"
                ? "Nhấn phím Ctrl + K hoặc ⌘ K để mở menu tìm kiếm nhanh mọi lúc."
                : "Mit Strg + K oder ⌘ K finden Sie Bereiche und Standorte."}
            </span>
          </div>
          <p className="muted">Deutsch · Euro · Europe/Berlin</p>
        </div>
      </Modal>
      <Modal
        open={!!resetPasswordInfo}
        onClose={() => setResetPasswordInfo(null)}
        title={lang === "vi" ? "Đã cấp lại mật khẩu mặc định" : "Standardpasswort gesetzt"}
        description={resetPasswordInfo ? `${resetPasswordInfo.name} (${resetPasswordInfo.email})` : ""}
      >
        <div className="modal-body">
          <p>
            {lang === "vi"
              ? "Mật khẩu của tài khoản này đã được đặt lại về mật khẩu mặc định bên dưới. Các phiên đăng nhập cũ đã bị thu hồi; vui lòng yêu cầu nhân sự đổi lại mật khẩu sau khi đăng nhập."
              : "Das Passwort dieses Kontos wurde auf das folgende Standardpasswort zurückgesetzt. Bisherige Sitzungen wurden beendet; das Passwort sollte nach dem Anmelden geändert werden."}
          </p>
          <div className="copy-box">
            <input readOnly value={resetPasswordInfo?.defaultPassword ?? ""} />
            <button
              className="icon-button"
              aria-label={lang === "vi" ? "Sao chép mật khẩu mặc định" : "Standardpasswort kopieren"}
              onClick={() =>
                resetPasswordInfo &&
                navigator.clipboard
                  .writeText(resetPasswordInfo.defaultPassword)
                  .then(() =>
                    setToast(
                      lang === "vi"
                        ? "Đã sao chép mật khẩu mặc định: Password123@"
                        : "Standardpasswort kopiert.",
                    ),
                  )
                  .catch(() =>
                    setToast(
                      lang === "vi"
                        ? "Vui lòng sao chép thủ công: Password123@"
                        : "Bitte das Passwort manuell kopieren.",
                    ),
                  )
              }
            >
              <Copy size={18} />
            </button>
          </div>
        </div>
      </Modal>
      {typeof document !== "undefined" &&
        createPortal(
          <AnimatePresence>
            {toast && (
              <motion.div
                role="status"
                className="toast"
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: 8, transition: { duration: 0.15 } }}
                transition={spring.toast}
              >
                <Info size={18} aria-hidden="true" />
                <span>{toast}</span>
                <button
                  aria-label={lang === "vi" ? "Đóng thông báo" : "Meldung schließen"}
                  onClick={() => setToast("")}
                >
                  <X size={15} />
                </button>
              </motion.div>
            )}
          </AnimatePresence>,
          document.body,
        )}
      {passwordModal && (
        <ChangePasswordModal
          email={user.email}
          onClose={() => setPasswordModal(false)}
          onSaved={(msg) => {
            setPasswordModal(false);
            setToast(msg);
          }}
        />
      )}
    </div></NoticeContext.Provider>
  );
}
function ChangePasswordModal({
  email,
  onClose,
  onSaved,
}: {
  email: string;
  onClose: () => void;
  onSaved: (message: string) => void;
}) {
  const { t, lang } = useI18n();
  const vi = lang === "vi";
  const curId = useId();
  const newId = useId();
  const confirmId = useId();
  const [currentPassword, setCurrentPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState("");

  const submit = async (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (busy) return;
    setErr("");
    const validationErr = findFormValidationError(e.currentTarget, vi);
    if (validationErr) {
      setErr(validationErr);
      return;
    }
    if (newPassword !== confirmPassword) {
      setErr(vi ? "Mật khẩu xác nhận không khớp." : "Die Passwörter stimmen nicht überein.");
      return;
    }
    setBusy(true);
    try {
      await api("/auth/change-password", "POST", { currentPassword, newPassword });
      onSaved(vi ? "Đã đổi mật khẩu thành công." : "Passwort erfolgreich geändert.");
    } catch (error) {
      setErr((error as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      onClose={onClose}
      busy={busy}
      title={vi ? "Đổi mật khẩu tài khoản" : "Passwort ändern"}
      description={email}
    >
      <form onSubmit={submit} noValidate aria-busy={busy}>
        <div className="modal-body">
        <fieldset className="editor-body" disabled={busy}>
          <div className="field">
            <label htmlFor={curId}>{vi ? "Mật khẩu hiện tại" : "Aktuelles Passwort"}</label>
            <PasswordInput
              id={curId}
              name="currentPassword"
              required
              maxLength={72}
              autoComplete="current-password"
              value={currentPassword}
              onChange={(e) => setCurrentPassword(e.target.value)}
            />
          </div>
          <div className="field">
            <label htmlFor={newId}>{vi ? "Mật khẩu mới (tối thiểu 12 ký tự)" : "Neues Passwort (mind. 12 Zeichen)"}</label>
            <PasswordInput
              id={newId}
              name="newPassword"
              required
              minLength={12}
              maxLength={72}
              autoComplete="new-password"
              value={newPassword}
              onChange={(e) => setNewPassword(e.target.value)}
            />
          </div>
          <div className="field">
            <label htmlFor={confirmId}>{vi ? "Xác nhận mật khẩu mới" : "Neues Passwort bestätigen"}</label>
            <PasswordInput
              id={confirmId}
              name="confirmPassword"
              required
              minLength={12}
              maxLength={72}
              autoComplete="new-password"
              value={confirmPassword}
              onChange={(e) => setConfirmPassword(e.target.value)}
            />
          </div>
          {err && (
            <div className="form-error" role="alert">
              <AlertCircle size={15} />
              <span>{err}</span>
            </div>
          )}
        </fieldset>
        </div>
        <div className="modal-footer">
          <button type="button" className="button button-secondary" onClick={onClose} disabled={busy}>
            {t("ui.cancel", "Abbrechen")}
          </button>
          <Press type="submit" disabled={busy}>
            {busy ? t("ui.saving", "Speichern …") : (vi ? "Cập nhật mật khẩu" : "Passwort speichern")}
          </Press>
        </div>
      </form>
    </Modal>
  );
}
function NavItem({
  item,
  page,
  navigate,
  count,
}: {
  item: { page: Page; label: string; icon: LucideIcon; permission?: string };
  page: Page;
  navigate: (p: Page) => void;
  count?: number;
}) {
  return (
    <button
      className={`nav-item ${page === item.page ? "nav-active" : ""}`}
      onClick={() => navigate(item.page)}
      aria-current={page === item.page ? "page" : undefined}
    >
      <item.icon size={18} />
      <span>{item.label}</span>
      {count !== undefined && (
        <small>{count}</small>
      )}
      {page === item.page && (
        <motion.i
          className="nav-indicator"
          layoutId="nav-indicator"
          transition={spring.selection}
        />
      )}
    </button>
  );
}
