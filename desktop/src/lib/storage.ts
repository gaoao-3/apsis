import type { DesktopSettings, HostProfile } from "../types";

const HOSTS_KEY = "apsis.desktop.hosts.v1";
const ACTIVE_HOST_KEY = "apsis.desktop.activeHostId.v1";
const SETTINGS_KEY = "apsis.desktop.settings.v1";

export const DEFAULT_SETTINGS: DesktopSettings = {
  themeMode: "dark",
  themePalette: "apsis",
  notificationsEnabled: true,
  sendOnEnter: true,
  showArchivedThreads: false,
};

export function loadHosts(): HostProfile[] {
  try {
    const raw = localStorage.getItem(HOSTS_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter(
      (item): item is HostProfile =>
        Boolean(item) &&
        typeof item.id === "string" &&
        typeof item.baseUrl === "string" &&
        typeof item.accessToken === "string",
    );
  } catch {
    return [];
  }
}

export function saveHosts(hosts: readonly HostProfile[]): void {
  try {
    localStorage.setItem(HOSTS_KEY, JSON.stringify(hosts));
  } catch {
    // ignore storage quota errors
  }
}

export function loadActiveHostId(): string | null {
  try {
    return localStorage.getItem(ACTIVE_HOST_KEY) || null;
  } catch {
    return null;
  }
}

export function saveActiveHostId(id: string | null): void {
  try {
    if (!id) localStorage.removeItem(ACTIVE_HOST_KEY);
    else localStorage.setItem(ACTIVE_HOST_KEY, id);
  } catch {
    // ignore
  }
}

export function loadSettings(): DesktopSettings {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    if (!raw) return DEFAULT_SETTINGS;
    const parsed = JSON.parse(raw) as Partial<DesktopSettings>;
    return {
      themeMode:
        parsed.themeMode === "light" || parsed.themeMode === "dark" || parsed.themeMode === "system"
          ? parsed.themeMode
          : DEFAULT_SETTINGS.themeMode,
      themePalette:
        parsed.themePalette === "washi" || parsed.themePalette === "orbit" || parsed.themePalette === "apsis"
          ? parsed.themePalette
          : DEFAULT_SETTINGS.themePalette,
      notificationsEnabled:
        typeof parsed.notificationsEnabled === "boolean"
          ? parsed.notificationsEnabled
          : DEFAULT_SETTINGS.notificationsEnabled,
      sendOnEnter:
        typeof parsed.sendOnEnter === "boolean" ? parsed.sendOnEnter : DEFAULT_SETTINGS.sendOnEnter,
      showArchivedThreads:
        typeof parsed.showArchivedThreads === "boolean"
          ? parsed.showArchivedThreads
          : DEFAULT_SETTINGS.showArchivedThreads,
    };
  } catch {
    return DEFAULT_SETTINGS;
  }
}

export function saveSettings(settings: DesktopSettings): void {
  try {
    localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings));
  } catch {
    // ignore
  }
}
