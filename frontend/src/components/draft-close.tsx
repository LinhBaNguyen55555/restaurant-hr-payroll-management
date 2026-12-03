import { useState, type ReactNode } from "react";
import { useI18n } from "../lib/i18n-data";
import { useDraftChanged, useDraftClose } from "../lib/draft-close";
import { Modal, Press } from "./experience";

export function DiscardChangesModal({
  onCancel,
  onConfirm,
}: {
  onCancel: () => void;
  onConfirm: () => void;
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  return (
    <Modal
      open
      onClose={onCancel}
      title={
        vi ? "Bỏ thay đổi chưa lưu?" : "Ungespeicherte Änderungen verwerfen?"
      }
      description={
        vi
          ? "Bạn có thể quay lại biểu mẫu để tiếp tục nhập."
          : "Sie können zum Formular zurückkehren und weiterarbeiten."
      }
    >
      <div className="modal-footer">
        <Press type="button" onClick={onCancel}>
          {vi ? "Tiếp tục chỉnh sửa" : "Weiter bearbeiten"}
        </Press>
        <button
          type="button"
          className="button button-secondary"
          onClick={onConfirm}
        >
          {vi ? "Bỏ thay đổi" : "Änderungen verwerfen"}
        </button>
      </div>
    </Modal>
  );
}

export function DraftModal({
  title,
  action,
  values,
  onClose,
  onSubmit,
  children,
}: {
  title: string;
  action: string;
  values: unknown[];
  onClose: () => void;
  onSubmit: () => Promise<void>;
  children: ReactNode;
}) {
  const { lang } = useI18n();
  const [busy, setBusy] = useState(false);
  const changed = useDraftChanged(values);
  const { requestClose, confirmation } = useDraftClose(
    onClose,
    busy,
    () => changed,
  );
  return (
    <Modal open title={title} busy={busy} onClose={requestClose}>
      <form
        onSubmit={async (e) => {
          e.preventDefault();
          if (busy) return;
          setBusy(true);
          try {
            await onSubmit();
          } finally {
            setBusy(false);
          }
        }}
      >
        <div className="modal-body">
          <fieldset disabled={busy} className="editor-body">
            {children}
          </fieldset>
        </div>
        <div className="modal-footer">
          <button
            type="button"
            className="button button-secondary"
            disabled={busy}
            onClick={requestClose}
          >
            {lang === "vi" ? "Hủy" : "Abbrechen"}
          </button>
          <Press type="submit" disabled={busy}>
            {busy
              ? lang === "vi"
                ? "Đang lưu…"
                : "Wird gespeichert…"
              : action}
          </Press>
        </div>
      </form>
      {confirmation}
    </Modal>
  );
}
