export type AppMode = 'full' | 'music';

export const APP_MODE_STORAGE_KEY = 'calcmax_app_mode';
export const APP_MODE_CHANGED_EVENT = 'calcmax:app-mode-changed';

export function getSavedAppMode(): AppMode {
  if (typeof window === 'undefined') return 'full';
  try {
    const raw = window.localStorage.getItem(APP_MODE_STORAGE_KEY);
    return raw === 'music' ? 'music' : 'full';
  } catch {
    return 'full';
  }
}

export function saveAppMode(mode: AppMode): void {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.setItem(APP_MODE_STORAGE_KEY, mode);
    window.dispatchEvent(
      new CustomEvent<{ mode: AppMode }>(APP_MODE_CHANGED_EVENT, {
        detail: { mode },
      })
    );
  } catch {
    // Ignore storage quota or privacy restrictions
  }
}

export function getAppModeLabel(mode: AppMode): string {
  return mode === 'music' ? 'Music Player Mode' : 'Full App Mode';
}
