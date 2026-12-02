import { createElement, useState } from "react";
import { DiscardChangesModal } from "../components/draft-close";

export function useDraftChanged(values: unknown[]) {
  const snapshot = JSON.stringify(values);
  const [initial] = useState(snapshot);
  return snapshot !== initial;
}

export function useDraftClose(
  onClose: () => void,
  busy: boolean,
  changed: () => boolean,
) {
  const [confirming, setConfirming] = useState(false);

  function requestClose() {
    if (busy) return;
    if (changed()) setConfirming(true);
    else onClose();
  }

  const confirmation = confirming
    ? createElement(DiscardChangesModal, {
        onCancel: () => setConfirming(false),
        onConfirm: onClose,
      })
    : null;

  return { requestClose, confirming, confirmation };
}
