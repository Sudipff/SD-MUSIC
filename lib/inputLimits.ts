import type React from 'react';

/**
 * Centralized UI input limits aligned with backend validation (/lib/validation.ts)
 * and database/POS constraints so both typing and paste actions never exceed
 * allowed payload bounds or trigger cloud sync failures.
 */
export const UI_INPUT_LIMITS = {
  // Notes (matches validateNotePayload in /lib/validation.ts)
  noteTitleChars: 200,
  noteContentChars: 10000,
  noteChecklistItemChars: 500,
  noteLabelChars: 40,

  // Tasks (matches validateTaskOrListPayload in /lib/validation.ts)
  taskListNameChars: 100,
  taskTitleChars: 240,
  taskDescChars: 4000,
  taskSubtaskChars: 240,

  // POS Billing / Inventory / Store Setup
  posCustomerNameChars: 25,
  posCustomerPhoneDigits: 10,
  posInvoiceNoteWords: 30,
  posInvoiceNoteChars: 300,
  posProductNameChars: 25,
  posSkuCodeChars: 10,
  posSellingPriceDigits: 15,
  posCostPriceDigits: 15,
  posTaxPercentDigits: 5,
  posCurrentStockDigits: 10,
  posLowStockAlertDigits: 10,
  posUnitChars: 10,
  posStoreNameChars: 25,
  posStorePhoneDigits: 10,
  posTaxIdChars: 15,
  posUpiIdChars: 30,
  posStoreAddressChars: 50,
  posCurrencySymbolChars: 5,
  posDefaultTaxDigits: 5,
  posReceiptFooterWords: 30,
  posReceiptFooterChars: 300,
  posCustomItemNameChars: 60,
  posNumericAmountDigits: 15,
  posQtyDigits: 10,

  // Search inputs
  searchChars: 120,
  currencySearchChars: 60,

  // Auth & Profile (matches /lib/validation.ts)
  displayNameChars: 80,
  emailChars: 254,
  passwordChars: 128,
  otpCodeDigits: 8,

  // Subscription / Checkout
  cardholderNameChars: 80,
  cardNumberChars: 19,
  cardExpiryChars: 5,
  cardCvcDigits: 4,
  subscriptionUpiIdChars: 64,

  // Calculators & Tools
  chatMessageChars: 4000,
  wishlistItemNameChars: 80,
  calcAmountDigits: 15,
  calcPercentDigits: 5,
  calcDurationDigits: 5,
} as const;

/**
 * Removes disallowed ASCII control characters while optionally preserving newlines/tabs.
 */
export function sanitizeControlChars(value: string, allowNewlines = false): string {
  if (!value) return '';
  if (allowNewlines) {
    return value.replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, '');
  }
  return value.replace(/[\u0000-\u001F\u007F]/g, '');
}

/**
 * Strictly clamps any text value to at most `maxChars` characters.
 */
export function clampChars(value: string, maxChars: number, allowNewlines = false): string {
  const cleaned = sanitizeControlChars(value, allowNewlines);
  if (maxChars <= 0) return '';
  return cleaned.length <= maxChars ? cleaned : cleaned.slice(0, maxChars);
}

/**
 * Strictly keeps ASCII digits only, capped at `maxDigits`.
 */
export function clampDigits(value: string, maxDigits: number): string {
  if (!value || maxDigits <= 0) return '';
  return value.replace(/\D/g, '').slice(0, maxDigits);
}

/**
 * Strictly keeps alphanumeric characters only, capped at `maxChars`.
 */
export function clampAlphanumeric(value: string, maxChars: number): string {
  if (!value || maxChars <= 0) return '';
  return value.replace(/[^a-zA-Z0-9]/g, '').slice(0, maxChars);
}

/**
 * Strictly keeps a valid unsigned (or optionally signed) decimal string with at most `maxDigits` numeric digits.
 */
export function clampDecimal(value: string, maxDigits: number, allowNegative = false): string {
  if (!value || maxDigits <= 0) return '';
  const trimmedLeading = value.replace(/,/g, '');
  let sign = '';
  let body = trimmedLeading;
  if (allowNegative && body.startsWith('-')) {
    sign = '-';
    body = body.slice(1);
  }
  const cleaned = body.replace(/[^0-9.]/g, '');
  const firstDot = cleaned.indexOf('.');
  let normalized = cleaned;
  if (firstDot !== -1) {
    normalized =
      cleaned.slice(0, firstDot + 1) + cleaned.slice(firstDot + 1).replace(/\./g, '');
  }
  let result = '';
  let digitCount = 0;
  for (let i = 0; i < normalized.length; i += 1) {
    const ch = normalized[i];
    if (ch === '.') {
      result += ch;
    } else if (digitCount < maxDigits) {
      result += ch;
      digitCount += 1;
    }
  }
  return sign + result;
}

/**
 * Computes the spliced value when pasting clipboard text into an input/textarea,
 * safely respecting the current text selection (and handling input types like
 * `number` or `email` where `selectionStart` may be unavailable).
 */
export function computeSplicedPasteValue(
  el: HTMLInputElement | HTMLTextAreaElement,
  pastedText: string
): { candidate: string; prefixLen: number; suffixLen: number } {
  const current = el.value ?? '';
  let start: number | null = null;
  let end: number | null = null;

  try {
    start = el.selectionStart;
    end = el.selectionEnd;
  } catch {
    start = null;
    end = null;
  }

  if (typeof start === 'number' && typeof end === 'number') {
    const prefix = current.slice(0, start);
    const suffix = current.slice(end);
    return {
      candidate: prefix + pastedText + suffix,
      prefixLen: prefix.length,
      suffixLen: suffix.length,
    };
  }

  return {
    candidate: current + pastedText,
    prefixLen: current.length,
    suffixLen: 0,
  };
}

/**
 * Intercepts paste events on controlled `<input>` / `<textarea>` fields so pasted
 * content is strictly clamped to the field's character/format limits immediately
 * without ever overflowing into state or cloud sync payloads.
 */
export function handleClampedPaste(
  e: React.ClipboardEvent<HTMLInputElement | HTMLTextAreaElement>,
  applyValue: (nextValue: string) => void,
  clampFn: (candidate: string) => string
): void;
export function handleClampedPaste(
  e: React.ClipboardEvent<HTMLInputElement | HTMLTextAreaElement>,
  currentValue: string,
  clampFn: (candidate: string) => string,
  applyValue: (nextValue: string) => void
): void;
export function handleClampedPaste(
  e: React.ClipboardEvent<HTMLInputElement | HTMLTextAreaElement>,
  arg2: string | ((nextValue: string) => void),
  arg3: (candidate: string) => string,
  arg4?: (nextValue: string) => void
): void {
  const applyValue = typeof arg2 === 'function' ? arg2 : arg4;
  const clampFn = typeof arg2 === 'function' ? arg3 : arg3;
  if (typeof applyValue !== 'function' || typeof clampFn !== 'function') return;

  const clipboardText = e.clipboardData?.getData('text/plain');
  if (typeof clipboardText !== 'string') return;

  e.preventDefault();
  const target = e.currentTarget;
  const { candidate, suffixLen } = computeSplicedPasteValue(target, clipboardText);
  const clamped = clampFn(candidate);
  applyValue(clamped);

  if (typeof window !== 'undefined') {
    const nextCaret = Math.max(0, clamped.length - suffixLen);
    window.requestAnimationFrame(() => {
      try {
        if (document.activeElement === target && typeof target.setSelectionRange === 'function') {
          target.setSelectionRange(nextCaret, nextCaret);
        }
      } catch {
        // Inputs like type="email" or type="number" disallow setSelectionRange.
      }
    });
  }
}
