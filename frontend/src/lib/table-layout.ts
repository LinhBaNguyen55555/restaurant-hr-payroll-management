const CONTAINER_SELECTOR = [
  ".ui-table td",
  ".ui-table tbody th",
  "table:not(.ui-table) td",
  "table:not(.ui-table) tbody th",
  ".shift-agenda li",
  ".sched-shift-card",
].join(", ");

const CONTROL_OR_BADGE_SELECTOR = [
  "button",
  "input",
  "select",
  "textarea",
  "svg",
  ".ui-badge",
  ".pill",
  ".status",
  ".holiday-badge",
  ".role-tag",
  ".record-action",
  ".text-button",
  ".edit-pill",
  ".row-actions",
].join(", ");

function countVisualLines(element: HTMLElement): number {
  if (typeof document.createRange !== "function") {
    return 0;
  }

  const style = window.getComputedStyle(element);
  const fontSize = Number.parseFloat(style.fontSize) || 14;
  const lineThreshold = Math.max(8, fontSize * 0.65);

  const walker = document.createTreeWalker(element, NodeFilter.SHOW_TEXT, {
    acceptNode(node) {
      const parent = node.parentElement;
      if (!parent || !node.textContent?.trim()) {
        return NodeFilter.FILTER_REJECT;
      }
      if (parent.closest(".ops-mobile-label, [aria-hidden='true']")) {
        return NodeFilter.FILTER_REJECT;
      }
      return NodeFilter.FILTER_ACCEPT;
    },
  });

  const rowTops: number[] = [];
  const range = document.createRange();

  let current = walker.nextNode();
  while (current) {
    const text = current.textContent ?? "";
    const firstNonSpace = text.search(/\S/);
    const lastNonSpace = text.search(/\S\s*$/);
    if (firstNonSpace >= 0 && lastNonSpace >= firstNonSpace) {
      range.setStart(current, firstNonSpace);
      range.setEnd(current, lastNonSpace + 1);
      for (const rect of range.getClientRects()) {
        if (rect.width <= 1 || rect.height <= 1) {
          continue;
        }
        const matched = rowTops.some((top) => Math.abs(top - rect.top) < lineThreshold);
        if (!matched) {
          rowTops.push(rect.top);
          if (rowTops.length > 1) {
            return rowTops.length;
          }
        }
      }
    }
    current = walker.nextNode();
  }

  return rowTops.length;
}

function isEligibleForJustify(element: HTMLElement): boolean {
  if (
    element.matches(".tabular-nums, .font-mono, .whitespace-nowrap") ||
    element.closest(".tabular-nums, .font-mono, .whitespace-nowrap, .agenda-time, thead")
  ) {
    return false;
  }

  const text = element.textContent?.replace(/\s+/g, " ").trim() ?? "";
  if (!text) {
    return false;
  }
  const wordCount = text.split(" ").filter(Boolean).length;
  const isExplicitProse = element.matches(".ui-cell-prose, .table-prose, .table-note");
  return isExplicitProse ? wordCount >= 3 : wordCount >= 4;
}

function collectMeasurableElements(container: HTMLElement): HTMLElement[] {
  const explicitProse = Array.from(
    container.querySelectorAll<HTMLElement>(".ui-cell-prose, .table-prose, .table-note"),
  );
  if (container.matches(".table-note, .ui-cell-prose, .table-prose")) {
    explicitProse.unshift(container);
  }
  if (explicitProse.length > 0) {
    return explicitProse;
  }

  const leafCandidates = Array.from(
    container.querySelectorAll<HTMLElement>("p, div, b, small, span"),
  ).filter((el) => {
    if (el.matches(CONTROL_OR_BADGE_SELECTOR) || el.closest("[aria-hidden='true']")) {
      return false;
    }
    if (el.querySelector(CONTROL_OR_BADGE_SELECTOR)) {
      return false;
    }
    if (el.querySelector("div, p, ul, ol, br")) {
      return false;
    }
    return Boolean(el.textContent?.trim());
  });

  if (leafCandidates.length > 0) {
    return leafCandidates;
  }

  if (
    (container.tagName === "TD" || container.tagName === "TH") &&
    !container.querySelector(
      `div, p, ul, ol, br, ${CONTROL_OR_BADGE_SELECTOR}`,
    ) &&
    Boolean(container.textContent?.trim())
  ) {
    return [container];
  }

  return [];
}

/**
 * Marks wrapped multi-line table/schedule records with `data-multiline="true"`
 * so records longer than one visual line are justified while single-line
 * values, codes, numbers, and actions remain centered.
 */
export function syncMultilineCells(root: ParentNode = document): void {
  if (typeof window === "undefined") {
    return;
  }

  const containers = root.querySelectorAll<HTMLElement>(CONTAINER_SELECTOR);
  for (const container of containers) {
    for (const target of collectMeasurableElements(container)) {
      if (target.offsetParent === null) {
        continue;
      }
      const isMultiline = isEligibleForJustify(target) && countVisualLines(target) > 1;
      if (isMultiline) {
        if (target.dataset.multiline !== "true") {
          target.dataset.multiline = "true";
        }
      } else if (target.dataset.multiline) {
        delete target.dataset.multiline;
      }
    }
  }
}

/**
 * Observes DOM mutations and container resizes so multi-line cell
 * justification stays in sync across view changes, language switches, and
 * responsive breakpoints.
 */
export function observeMultilineCells(container: HTMLElement | null): () => void {
  if (!container || typeof window === "undefined") {
    return () => {};
  }

  let frameId = 0;
  const scheduleSync = () => {
    if (frameId) {
      window.cancelAnimationFrame(frameId);
    }
    frameId = window.requestAnimationFrame(() => {
      frameId = 0;
      syncMultilineCells(container);
    });
  };

  scheduleSync();

  const mutationObserver = new MutationObserver(scheduleSync);
  mutationObserver.observe(container, {
    childList: true,
    subtree: true,
    characterData: true,
  });

  const resizeObserver =
    typeof ResizeObserver !== "undefined" ? new ResizeObserver(scheduleSync) : null;
  resizeObserver?.observe(container);

  window.addEventListener("resize", scheduleSync);
  void document.fonts?.ready?.then(scheduleSync);

  return () => {
    if (frameId) {
      window.cancelAnimationFrame(frameId);
    }
    mutationObserver.disconnect();
    resizeObserver?.disconnect();
    window.removeEventListener("resize", scheduleSync);
  };
}
