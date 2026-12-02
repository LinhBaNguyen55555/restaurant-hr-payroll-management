import { useEffect, useState } from "react";

export type GpsCaptureResult =
  | {
      ok: true;
      latitude: number;
      longitude: number;
      accuracyMeters: number;
    }
  | {
      ok: false;
      error: "PERMISSION_DENIED" | "UNAVAILABLE" | "TIMEOUT" | "UNSUPPORTED";
    };

export function haversineMeters(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const R = 6_371_000;
  const toRad = (d: number) => (d * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  return Math.round(2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)) * 10) / 10;
}

export async function captureGpsPosition(timeoutMs = 10_000): Promise<GpsCaptureResult> {
  if (typeof navigator === "undefined" || !("geolocation" in navigator)) {
    return { ok: false, error: "UNSUPPORTED" };
  }
  return new Promise((resolve) => {
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        resolve({
          ok: true,
          latitude: Number(pos.coords.latitude.toFixed(6)),
          longitude: Number(pos.coords.longitude.toFixed(6)),
          accuracyMeters: Math.round(pos.coords.accuracy * 10) / 10,
        });
      },
      (err) => {
        if (err.code === err.PERMISSION_DENIED) resolve({ ok: false, error: "PERMISSION_DENIED" });
        else if (err.code === err.TIMEOUT) resolve({ ok: false, error: "TIMEOUT" });
        else resolve({ ok: false, error: "UNAVAILABLE" });
      },
      { enableHighAccuracy: true, timeout: timeoutMs, maximumAge: 15_000 },
    );
  });
}

type BeforeInstallPromptEvent = Event & {
  prompt: () => Promise<void>;
  userChoice: Promise<{ outcome: "accepted" | "dismissed" }>;
};

let swRegistered = false;

export async function initPwaRegistration() {
  if (swRegistered || typeof window === "undefined" || !("serviceWorker" in navigator)) return;
  swRegistered = true;
  try {
    const hadController = Boolean(navigator.serviceWorker.controller);
    let reloading = false;
    navigator.serviceWorker.addEventListener("controllerchange", () => {
      if (reloading || !hadController) return;
      reloading = true;
      window.location.reload();
    });
    const mod = await import("virtual:pwa-register");
    mod.registerSW({ immediate: true });
  } catch {
    // virtual:pwa-register is unavailable inside plain unit test environment
  }
}

export function usePwaInstall() {
  const [deferredPrompt, setDeferredPrompt] = useState<BeforeInstallPromptEvent | null>(null);
  const [installed, setInstalled] = useState(() => {
    if (typeof window === "undefined") return false;
    return (
      window.matchMedia?.("(display-mode: standalone)")?.matches === true ||
      Boolean((window.navigator as { standalone?: boolean }).standalone)
    );
  });
  const [needIosHint] = useState(() => {
    if (typeof navigator === "undefined" || typeof window === "undefined") return false;
    const ua = navigator.userAgent.toLowerCase();
    const isIos = /iphone|ipad|ipod/.test(ua);
    const standalone = Boolean((window.navigator as { standalone?: boolean }).standalone);
    return isIos && !standalone;
  });

  useEffect(() => {
    void initPwaRegistration();
    const onBeforeInstall = (e: Event) => {
      e.preventDefault();
      setDeferredPrompt(e as BeforeInstallPromptEvent);
    };
    const onAppInstalled = () => {
      setInstalled(true);
      setDeferredPrompt(null);
    };
    window.addEventListener("beforeinstallprompt", onBeforeInstall);
    window.addEventListener("appinstalled", onAppInstalled);
    return () => {
      window.removeEventListener("beforeinstallprompt", onBeforeInstall);
      window.removeEventListener("appinstalled", onAppInstalled);
    };
  }, []);

  const installApp = async () => {
    if (!deferredPrompt) return false;
    await deferredPrompt.prompt();
    const { outcome } = await deferredPrompt.userChoice;
    if (outcome === "accepted") {
      setInstalled(true);
      setDeferredPrompt(null);
      return true;
    }
    return false;
  };

  return {
    canInstall: !installed && Boolean(deferredPrompt),
    isInstalled: installed,
    needIosHint: !installed && needIosHint,
    installApp,
  };
}
