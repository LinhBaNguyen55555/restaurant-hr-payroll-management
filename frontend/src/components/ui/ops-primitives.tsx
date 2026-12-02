import type { ReactNode } from "react";
import { AlertCircle, CheckCircle2, Info, TriangleAlert, type LucideIcon } from "lucide-react";
import { useI18n } from "../../lib/i18n-data";
import { Modal, Press } from "../experience";

export type BadgeTone = "neutral" | "success" | "warn" | "danger" | "info" | "violet" | "brand";

export function StatusBadge({
  tone = "neutral",
  icon: Icon,
  children,
  className = "",
}: {
  tone?: BadgeTone;
  icon?: LucideIcon;
  children: ReactNode;
  className?: string;
}) {
  return (
    <span className={`ui-badge ui-badge-${tone} ${className}`}>
      {Icon && <Icon size={12} aria-hidden="true" />}
      {children}
    </span>
  );
}

export function KpiCard({
  label,
  value,
  hint,
  icon: Icon,
  tone = "brand",
  active = false,
  onClick,
}: {
  label: string;
  value: ReactNode;
  hint?: ReactNode;
  icon?: LucideIcon;
  tone?: BadgeTone;
  active?: boolean;
  onClick?: () => void;
}) {
  const Tag = onClick ? "button" : "div";
  return (
    <Tag
      type={onClick ? "button" : undefined}
      onClick={onClick}
      className={`ui-stat ${onClick ? "ui-stat-clickable" : ""} ${active ? "ui-stat-active" : ""}`}
    >
      <div className="ui-stat-top">
        <span className="ui-stat-label">{label}</span>
        {Icon && (
          <span className={`ui-stat-icon ui-badge-${tone}`} aria-hidden="true">
            <Icon size={16} />
          </span>
        )}
      </div>
      <div className="ui-stat-value">{value}</div>
      {hint && <div className="ui-stat-hint">{hint}</div>}
    </Tag>
  );
}

export function KpiStrip({
  columns = 4,
  children,
}: {
  columns?: 2 | 3 | 4 | 5;
  children: ReactNode;
}) {
  return <div className={`ui-stat-grid ui-stat-cols-${columns}`}>{children}</div>;
}

export function PageHeroBar({
  title,
  subtitle,
  actions,
}: {
  title?: string;
  subtitle?: string;
  actions?: ReactNode;
}) {
  if (!(title || subtitle)) {
    return actions ? <div className="ui-page-actions-bar">{actions}</div> : null;
  }
  return (
    <header className="ui-page-hero">
      <div className="ui-page-hero-copy">
        {title && <h2>{title}</h2>}
        {subtitle && <p>{subtitle}</p>}
      </div>
      {actions && <div className="ui-page-hero-actions">{actions}</div>}
    </header>
  );
}

export function FilterToolbar({
  left,
  right,
}: {
  left: ReactNode;
  right?: ReactNode;
}) {
  return (
    <div className="ui-toolbar">
      <div className="ui-toolbar-group">{left}</div>
      {right && <div className="ui-toolbar-group ui-toolbar-right">{right}</div>}
    </div>
  );
}

export function SegmentedTabs<T extends string>({
  tabs,
  value,
  onChange,
  ariaLabel,
}: {
  tabs: Array<{ id: T; label: string; icon?: LucideIcon; badge?: number | string }>;
  value: T;
  onChange: (next: T) => void;
  ariaLabel?: string;
}) {
  return (
    <div className="ui-tabs" role="tablist" aria-label={ariaLabel}>
      {tabs.map((tab) => {
        const Icon = tab.icon;
        const selected = value === tab.id;
        return (
          <button
            key={tab.id}
            type="button"
            role="tab"
            aria-selected={selected}
            className={`ui-tab ${selected ? "ui-tab-active" : ""}`}
            onClick={() => onChange(tab.id)}
          >
            {Icon && <Icon size={15} aria-hidden="true" />}
            <span>{tab.label}</span>
            {tab.badge !== undefined && Number(tab.badge) > 0 && (
              <span className="ui-tab-count">{tab.badge}</span>
            )}
          </button>
        );
      })}
    </div>
  );
}

export function ModalAlert({
  tone = "danger",
  message,
  onDismiss,
}: {
  tone?: "danger" | "warn" | "success" | "info";
  message: string | null | undefined;
  onDismiss?: () => void;
}) {
  if (!message) return null;
  const Icon =
    tone === "danger"
      ? AlertCircle
      : tone === "warn"
        ? TriangleAlert
        : tone === "success"
          ? CheckCircle2
          : Info;
  return (
    <div className={`ui-alert ui-alert-${tone}`} role="alert">
      <Icon size={16} aria-hidden="true" className="shrink-0 mt-0.5" />
      <span className="flex-1">{message}</span>
      {onDismiss && (
        <button type="button" className="ui-alert-close" onClick={onDismiss} aria-label="Dismiss">
          ×
        </button>
      )}
    </div>
  );
}

export function EmptyPanel({
  icon: Icon,
  title,
  description,
  action,
}: {
  icon?: LucideIcon;
  title: string;
  description?: string;
  action?: ReactNode;
}) {
  return (
    <div className="ui-empty">
      {Icon && (
        <div className="ui-empty-icon" aria-hidden="true">
          <Icon size={24} />
        </div>
      )}
      <h3>{title}</h3>
      {description && <p>{description}</p>}
      {action && <div className="mt-3">{action}</div>}
    </div>
  );
}

export function ConfirmModal({
  open,
  onClose,
  onConfirm,
  title,
  description,
  confirmLabel,
  danger = false,
  busy = false,
  children,
}: {
  open: boolean;
  onClose: () => void;
  onConfirm: () => Promise<void> | void;
  title: string;
  description?: string;
  confirmLabel: string;
  danger?: boolean;
  busy?: boolean;
  children?: ReactNode;
}) {
  const { lang } = useI18n();
  return (
    <Modal open={open} onClose={onClose} title={title} description={description} busy={busy}>
      {children && <div className="modal-body">{children}</div>}
      <div className="modal-footer">
        <button type="button" className="button button-secondary" disabled={busy} onClick={onClose}>
          {lang === "vi" ? "Hủy" : "Abbrechen"}
        </button>
        <Press
          type="button"
          className={danger ? "ui-btn ui-btn-danger" : "button button-primary"}
          disabled={busy}
          onClick={() => void onConfirm()}
        >
          {confirmLabel}
        </Press>
      </div>
    </Modal>
  );
}
