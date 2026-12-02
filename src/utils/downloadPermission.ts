import { LicenseSession } from '../types/automotive';

export const DOWNLOAD_LOCKED_REASON =
  "Téléchargement bloqué : personne ne peut télécharger sans la permission de l'administrateur (Sofiane · 05 57 76 78 04). Activez une clé Abonné / Pass ou connectez-vous en Admin.";

export const DOWNLOAD_BLOCKED_EVENT = 'autopro:download-blocked';

interface RuntimePermissionState {
  licenseSession: LicenseSession | null;
  downloadsRequirePermission: boolean;
  onBlocked?: (reason: string, itemLabel?: string) => void;
}

const runtimeState: RuntimePermissionState = {
  licenseSession: null,
  downloadsRequirePermission: true,
};

export function hasAppDownloadPermission(
  licenseSession?: LicenseSession | null,
  downloadsRequirePermission = true
): boolean {
  if (!downloadsRequirePermission) return true;
  if (!licenseSession) return false;
  if (licenseSession.isAdmin) return true;
  return Boolean(
    licenseSession.isValid &&
      licenseSession.tier !== 'open_source' &&
      licenseSession.tier !== 'demo'
  );
}

export function syncAppDownloadPermissionState(next: RuntimePermissionState): void {
  runtimeState.licenseSession = next.licenseSession;
  runtimeState.downloadsRequirePermission = next.downloadsRequirePermission;
  runtimeState.onBlocked = next.onBlocked;
}

export function canCurrentSessionDownload(): boolean {
  return hasAppDownloadPermission(
    runtimeState.licenseSession,
    runtimeState.downloadsRequirePermission
  );
}

export function getDownloadLockedMessage(itemLabel?: string): string {
  if (itemLabel) {
    return `Téléchargement de « ${itemLabel} » bloqué : autorisation Admin / Clé Pass active requise (Sofiane · 05 57 76 78 04).`;
  }
  return DOWNLOAD_LOCKED_REASON;
}

export function assertAppDownloadPermission(itemLabel?: string): boolean {
  if (canCurrentSessionDownload()) {
    return true;
  }
  const msg = getDownloadLockedMessage(itemLabel);
  runtimeState.onBlocked?.(msg, itemLabel);
  if (typeof window !== 'undefined') {
    window.dispatchEvent(
      new CustomEvent(DOWNLOAD_BLOCKED_EVENT, {
        detail: { message: msg, itemLabel },
      })
    );
  }
  return false;
}

export function buildDownloadPermissionWhatsAppUrl(itemLabel?: string): string {
  const client = runtimeState.licenseSession?.clientName || 'Atelier';
  const target = itemLabel ? ` (${itemLabel})` : '';
  return `https://wa.me/213557767804?text=${encodeURIComponent(
    `Salam Sofiane, j'utilise AutoPro (${client}). Je demande votre permission / Clé Pass pour télécharger${target}.`
  )}`;
}
