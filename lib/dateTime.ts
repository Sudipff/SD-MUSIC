/**
 * Shared timezone-safe local date/time formatting and future-timestamp validation utilities.
 * Prevents UTC-vs-local shifts in <input type="datetime-local">, date exports, goal countdowns,
 * and scheduled reminder trigger checks.
 */

export function formatLocalDateKey(date: Date = new Date()): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function formatLocalDateTimeInputValue(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  const hh = String(date.getHours()).padStart(2, '0');
  const mm = String(date.getMinutes()).padStart(2, '0');
  return `${y}-${m}-${d}T${hh}:${mm}`;
}

/**
 * Converts an ISO timestamp or Date object into a local `YYYY-MM-DDTHH:mm` string
 * suitable for `<input type="datetime-local">` without UTC offset shifting.
 */
export function toLocalDateTimeInputValue(value?: string | Date | null): string {
  if (!value) return '';
  if (typeof value === 'string' && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(value.trim())) {
    return value.trim();
  }
  const date = value instanceof Date ? value : new Date(value);
  if (Number.isNaN(date.getTime())) return '';
  return formatLocalDateTimeInputValue(date);
}

/**
 * Parses a local `YYYY-MM-DDTHH:mm` value into a UTC ISO string, or null if invalid.
 */
export function fromLocalDateTimeInputValue(localValue?: string | null): string | null {
  if (!localValue || !localValue.trim()) return null;
  const trimmed = localValue.trim();
  const match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?$/.exec(trimmed);
  if (match) {
    const [, y, m, d, hh, mm, ss] = match;
    const localDate = new Date(
      Number(y),
      Number(m) - 1,
      Number(d),
      Number(hh),
      Number(mm),
      ss ? Number(ss) : 0,
      0
    );
    if (
      Number.isNaN(localDate.getTime()) ||
      localDate.getFullYear() !== Number(y) ||
      localDate.getMonth() !== Number(m) - 1 ||
      localDate.getDate() !== Number(d)
    ) {
      return null;
    }
    return localDate.toISOString();
  }
  const parsed = new Date(trimmed);
  return Number.isNaN(parsed.getTime()) ? null : parsed.toISOString();
}

export function getCurrentLocalDateTimeMin(nowMs: number = Date.now()): string {
  return formatLocalDateTimeInputValue(new Date(nowMs));
}

export function formatLocalDateTimePreset(
  daysOffset: number,
  hours: number,
  minutes = 0,
  baseDate: Date = new Date()
): string {
  const d = new Date(baseDate.getTime());
  d.setDate(d.getDate() + daysOffset);
  d.setHours(hours, minutes, 0, 0);
  return formatLocalDateTimeInputValue(d);
}

/**
 * Parses a `YYYY-MM-DD` string and computes exact calendar day difference against local today
 * using UTC midnight arithmetic so negative/positive timezone offsets never shift by 1 day.
 */
export function computeCalendarDaysDifference(
  targetDateStr: string,
  now: Date = new Date()
): number {
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec((targetDateStr || '').trim());
  let targetUtcMs: number;
  if (match) {
    const year = Number(match[1]);
    const month = Number(match[2]);
    const day = Number(match[3]);
    targetUtcMs = Date.UTC(year, month - 1, day);
  } else {
    const parsed = new Date(targetDateStr);
    if (Number.isNaN(parsed.getTime())) return 0;
    targetUtcMs = Date.UTC(parsed.getFullYear(), parsed.getMonth(), parsed.getDate());
  }
  const todayUtcMs = Date.UTC(now.getFullYear(), now.getMonth(), now.getDate());
  return Math.round((targetUtcMs - todayUtcMs) / 86_400_000);
}

/**
 * Validates that a scheduled timestamp is finite and strictly in the future relative to `nowMs`.
 */
export function isFutureTimestamp(
  value: string | number | Date | null | undefined,
  nowMs: number = Date.now()
): boolean {
  if (value === null || value === undefined || value === '') return false;
  let ms: number;
  if (typeof value === 'number') {
    ms = value;
  } else if (value instanceof Date) {
    ms = value.getTime();
  } else {
    const iso = fromLocalDateTimeInputValue(value) ?? value;
    ms = new Date(iso).getTime();
  }
  return Number.isFinite(ms) && ms > nowMs;
}

/**
 * Strict trigger eligibility predicate for scheduled actions:
 * - Never fires early (`dueMs <= nowMs`, zero early lead-time).
 * - Never fires past the offline catch-up window (`nowMs - dueMs <= maxCatchUpMs`).
 * - When `scheduledAtMs` is recorded, refuses to fire reminders created/synced with an already-past timestamp (`dueMs > scheduledAtMs`).
 */
export function isReminderDueForTrigger(
  dueMs: number,
  nowMs: number,
  scheduledAtMs?: number | null,
  maxCatchUpMs = 86_400_000
): boolean {
  if (!Number.isFinite(dueMs) || !Number.isFinite(nowMs)) return false;
  if (scheduledAtMs !== undefined && scheduledAtMs !== null && Number.isFinite(scheduledAtMs)) {
    if (dueMs <= scheduledAtMs) {
      return false;
    }
  }
  if (dueMs > nowMs) return false;
  return nowMs - dueMs <= maxCatchUpMs;
}
