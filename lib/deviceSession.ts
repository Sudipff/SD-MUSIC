export type DeviceCategory = 'desktop' | 'mobile' | 'tablet';

export interface ActiveDeviceSession {
  id: string;
  userId: string;
  deviceId: string;
  deviceName: string;
  deviceType: DeviceCategory;
  browser: string;
  os: string;
  ipAddress: string;
  userAgent: string;
  createdAt: string;
  lastActiveAt: string;
  revokedAt: string | null;
  isCurrent: boolean;
}

export const CLIENT_DEVICE_ID_STORAGE_KEY = 'calcmax_device_id_v1';
const DEVICE_ID_REGEX = /^[a-zA-Z0-9_-]{8,128}$/;

export function isValidDeviceId(value: unknown): value is string {
  return typeof value === 'string' && DEVICE_ID_REGEX.test(value.trim());
}

export function sanitizeDeviceId(value: unknown): string | null {
  if (typeof value !== 'string') return null;
  const trimmed = value.trim();
  return DEVICE_ID_REGEX.test(trimmed) ? trimmed : null;
}

/**
 * Returns a stable per-browser-context device identifier persisted in localStorage.
 * Each browser / device gets its own UUID so concurrent logins never overwrite each other.
 */
export function getOrCreateClientDeviceId(): string {
  if (typeof window === 'undefined') {
    return 'server-device-fallback';
  }
  try {
    const existing = window.localStorage.getItem(CLIENT_DEVICE_ID_STORAGE_KEY);
    if (existing && DEVICE_ID_REGEX.test(existing)) {
      return existing;
    }
    const generated =
      typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
        ? crypto.randomUUID()
        : `dev_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 12)}`;
    window.localStorage.setItem(CLIENT_DEVICE_ID_STORAGE_KEY, generated);
    return generated;
  } catch {
    return `ephemeral_${Date.now().toString(36)}`;
  }
}

export function parseUserAgentSummary(rawUa?: string | null): {
  browser: string;
  os: string;
  deviceType: DeviceCategory;
  deviceName: string;
  sanitizedUa: string;
} {
  const ua = String(rawUa || '')
    .replace(/[\r\n\t\x00-\x1f\x7f]/g, ' ')
    .trim()
    .slice(0, 320);

  let browser = 'Web Browser';
  if (/EdgA?|EdgiOS|Edge\//i.test(ua)) {
    browser = 'Edge';
  } else if (/OPR\/|Opera/i.test(ua)) {
    browser = 'Opera';
  } else if (/Brave/i.test(ua)) {
    browser = 'Brave';
  } else if (/SamsungBrowser/i.test(ua)) {
    browser = 'Samsung Internet';
  } else if (/Firefox|FxiOS/i.test(ua)) {
    browser = 'Firefox';
  } else if (/CriOS|Chrome\//i.test(ua) && !/Edg/i.test(ua)) {
    browser = 'Chrome';
  } else if (/Safari\//i.test(ua) && !/Chrome|CriOS|Android/i.test(ua)) {
    browser = 'Safari';
  }

  let os = 'Unknown OS';
  let deviceType: DeviceCategory = 'desktop';

  if (/iPad|Tablet|PlayBook|Silk/i.test(ua) || (/Android/i.test(ua) && !/Mobile/i.test(ua))) {
    deviceType = 'tablet';
  } else if (/iPhone|iPod|Android.*Mobile|Windows Phone|Mobile/i.test(ua)) {
    deviceType = 'mobile';
  }

  if (/iPhone|iPod/i.test(ua)) {
    os = 'iOS';
    deviceType = 'mobile';
  } else if (/iPad/i.test(ua)) {
    os = 'iPadOS';
    deviceType = 'tablet';
  } else if (/Android/i.test(ua)) {
    os = 'Android';
  } else if (/CrOS/i.test(ua)) {
    os = 'ChromeOS';
  } else if (/Windows NT 10|Windows NT 11|Win64|Windows/i.test(ua)) {
    os = 'Windows';
  } else if (/Macintosh|Mac OS X/i.test(ua)) {
    os = 'macOS';
  } else if (/Linux/i.test(ua)) {
    os = 'Linux';
  }

  const deviceName = os !== 'Unknown OS' ? `${browser} on ${os}` : browser;

  return {
    browser,
    os,
    deviceType,
    deviceName,
    sanitizedUa: ua,
  };
}

export function formatRelativeSessionTime(isoString?: string | null): string {
  if (!isoString) return 'Just now';
  const ts = Date.parse(isoString);
  if (Number.isNaN(ts)) return 'Recently';
  const diffSec = Math.max(0, Math.floor((Date.now() - ts) / 1000));
  if (diffSec < 60) return 'Active now';
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin}m ago`;
  const diffHr = Math.floor(diffMin / 60);
  if (diffHr < 24) return `${diffHr}h ago`;
  const diffDays = Math.floor(diffHr / 24);
  if (diffDays < 30) return `${diffDays}d ago`;
  return new Date(ts).toLocaleDateString();
}
