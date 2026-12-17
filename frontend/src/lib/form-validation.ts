/**
 * Validates form controls in the active UI language instead of relying on
 * browser-native constraint popups (which ignore app language settings).
 */
export function findFormValidationError(formEl: HTMLFormElement, vi: boolean): string | null {
  for (const rawEl of Array.from(formEl.elements)) {
    if (
      rawEl instanceof HTMLInputElement ||
      rawEl instanceof HTMLSelectElement ||
      rawEl instanceof HTMLTextAreaElement
    ) {
      if (!rawEl.disabled && !rawEl.checkValidity()) {
        const containerLabel =
          rawEl.labels?.[0]?.textContent?.trim() ||
          rawEl.closest("label")?.querySelector("span")?.textContent?.trim() ||
          rawEl.closest(".field")?.querySelector("span, label")?.textContent?.replace(/\*+$/, "").trim() ||
          rawEl.closest("div")?.querySelector("label")?.textContent?.replace(/\*+$/, "").trim() ||
          rawEl.name ||
          rawEl.id ||
          (vi ? "Trường bắt buộc" : "Pflichtfeld");
        const cleanLabel = containerLabel.replace(/\*+$/, "").trim();
        rawEl.focus();
        if (rawEl.validity.valueMissing) {
          const isSelect = rawEl instanceof HTMLSelectElement;
          return vi
            ? (isSelect ? `Vui lòng chọn „${cleanLabel}“.` : `Vui lòng nhập „${cleanLabel}“.`)
            : (isSelect ? `Bitte „${cleanLabel}“ auswählen.` : `Bitte „${cleanLabel}“ ausfüllen.`);
        }
        return vi
          ? `Giá trị tại „${cleanLabel}“ chưa đúng định dạng.`
          : `Bitte das Feld „${cleanLabel}“ prüfen.`;
      }
    }
  }
  return null;
}
