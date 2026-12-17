import { useCallback, useEffect, useRef, useState } from "react";
import {
  AlertTriangle,
  Camera,
  CheckCircle2,
  Download,
  Fingerprint,
  KeyRound,
  MapPin,
  RefreshCw,
  ShieldCheck,
  Smartphone,
  Trash2,
  UserCheck,
} from "lucide-react";
import {
  deleteMyPasskey,
  enrollFaceSamples,
  eraseMyBiometrics,
  eraseMyPasskeys,
  getMyBiometricProfile,
  getMyPasskeyStatus,
  getPasskeyAssertionOptions,
  getPasskeyRegistrationOptions,
  updateBiometricConsent,
  updatePasskeyConsent,
  verifyPasskeyRegistration,
  type AttendanceStatus,
  type FaceProfile,
  type PasskeyAssertionOptions,
  type PasskeyAssertionPayload,
  type PasskeyCreationOptions,
  type PasskeyStatus,
} from "../lib/api";
import {
  detectSingleFaceFrame,
  hasLivenessMotion,
  loadFaceModels,
  type FaceCaptureFrame,
} from "../lib/face-biometrics";
import { captureGpsPosition, formatFaceProfileStatus, haversineMeters, usePwaInstall, type GpsCaptureResult } from "../lib/pwa";
import {
  assertPlatformPasskey,
  checkPlatformAuthenticatorAvailable,
  createPlatformPasskey,
  detectInAppBrowser,
  isIpHostname,
  isPlatformPasskeySupported,
  isWebAuthnDomainCompatible,
} from "../lib/webauthn";
import { useI18n } from "../lib/i18n-data";
import { useNotice } from "../lib/notice";
import { Modal } from "./experience";
import { ModalAlert, StatusBadge } from "./ui/ops-primitives";

const safeGetPasskeyStatus = (): Promise<PasskeyStatus | null> =>
  typeof getMyPasskeyStatus === "function"
    ? Promise.resolve(getMyPasskeyStatus()).catch(() => null)
    : Promise.resolve(null);

function IpWebAuthnAlert({ host, vi }: { host: string; vi: boolean }) {
  return (
    <div className="ui-alert ui-alert-warn text-xs flex flex-wrap items-center justify-between gap-2">
      <div className="flex items-center gap-2">
        <AlertTriangle size={15} className="shrink-0" />
        <span>
          {vi
            ? `Đang truy cập qua IP (${host}). Face ID / Vân tay yêu cầu mở qua localhost hoặc liên kết HTTPS (đăng nhập lại 1 lần nếu vừa đổi địa chỉ).`
            : `Aufruf über IP (${host}). WebAuthn erfordert localhost oder HTTPS.`}
        </span>
      </div>
      {host === "127.0.0.1" && typeof window !== "undefined" && (
        <button
          type="button"
          onClick={() => {
            const next = new URL(window.location.href);
            next.hostname = "localhost";
            window.location.href = next.toString();
          }}
          className="ui-btn ui-btn-secondary ui-btn-sm"
        >
          {vi ? "Chuyển sang localhost" : "Auf localhost wechseln"}
        </button>
      )}
    </div>
  );
}

const PASSKEY_PREFETCH_TTL_MS = 240_000;
const PASSKEY_REFRESH_INTERVAL_MS = 210_000;

function usePasskeyPrefetch(enabled: boolean, status: PasskeyStatus | null, allowAssert: boolean) {
  const regRef = useRef<{ options: PasskeyCreationOptions; fetchedAt: number } | null>(null);
  const assertRef = useRef<{ options: PasskeyAssertionOptions; fetchedAt: number } | null>(null);
  const regInFlightRef = useRef(false);
  const assertInFlightRef = useRef(false);
  const mountedRef = useRef(true);
  const [preparingReg, setPreparingReg] = useState(false);
  const [preparingAssert, setPreparingAssert] = useState(false);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  const prefetchFor = useCallback(
    (pk: PasskeyStatus | null, force = false) => {
      if (!enabled || !pk?.optInConsentGranted || !isWebAuthnDomainCompatible()) {
        regRef.current = null;
        assertRef.current = null;
        if (mountedRef.current) {
          setPreparingReg(false);
          setPreparingAssert(false);
        }
        return;
      }
      if (allowAssert && (pk.currentDomainCredentialCount ?? 0) > 0) {
        regRef.current = null;
        if (typeof getPasskeyAssertionOptions !== "function") return;
        const fresh = assertRef.current && Date.now() - assertRef.current.fetchedAt < PASSKEY_PREFETCH_TTL_MS;
        if ((fresh && !force) || assertInFlightRef.current) return;
        assertInFlightRef.current = true;
        if (mountedRef.current) setPreparingAssert(true);
        Promise.resolve(getPasskeyAssertionOptions())
          .then((opts) => {
            assertRef.current = { options: opts, fetchedAt: Date.now() };
          })
          .catch(() => {})
          .finally(() => {
            assertInFlightRef.current = false;
            if (mountedRef.current) setPreparingAssert(false);
          });
      } else {
        assertRef.current = null;
        if (typeof getPasskeyRegistrationOptions !== "function") return;
        const fresh = regRef.current && Date.now() - regRef.current.fetchedAt < PASSKEY_PREFETCH_TTL_MS;
        if ((fresh && !force) || regInFlightRef.current) return;
        regInFlightRef.current = true;
        if (mountedRef.current) setPreparingReg(true);
        Promise.resolve(getPasskeyRegistrationOptions())
          .then((opts) => {
            regRef.current = { options: opts, fetchedAt: Date.now() };
          })
          .catch(() => {})
          .finally(() => {
            regInFlightRef.current = false;
            if (mountedRef.current) setPreparingReg(false);
          });
      }
    },
    [enabled, allowAssert],
  );

  const canPrefetch = enabled && Boolean(status?.optInConsentGranted) && isWebAuthnDomainCompatible();

  useEffect(() => {
    if (!canPrefetch || !status) {
      regRef.current = null;
      assertRef.current = null;
      return;
    }
    prefetchFor(status);
    const id = window.setInterval(() => prefetchFor(status, true), PASSKEY_REFRESH_INTERVAL_MS);
    return () => window.clearInterval(id);
  }, [canPrefetch, status, prefetchFor]);

  const takeCachedRegOptions = useCallback((): PasskeyCreationOptions | null => {
    const cached = regRef.current;
    regRef.current = null;
    if (cached && Date.now() - cached.fetchedAt < PASSKEY_PREFETCH_TTL_MS) {
      return cached.options;
    }
    return null;
  }, []);

  const takeCachedAssertOptions = useCallback((): PasskeyAssertionOptions | null => {
    const cached = assertRef.current;
    assertRef.current = null;
    if (cached && Date.now() - cached.fetchedAt < PASSKEY_PREFETCH_TTL_MS) {
      return cached.options;
    }
    return null;
  }, []);

  return {
    preparingReg: canPrefetch && preparingReg,
    preparingAssert: canPrefetch && preparingAssert,
    prefetchFor,
    takeCachedRegOptions,
    takeCachedAssertOptions,
  };
}

export function PwaInstallBanner() {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const { canInstall, isInstalled, needIosHint, installApp } = usePwaInstall();
  const [dismissed, setDismissed] = useState(false);

  if (dismissed || isInstalled || (!canInstall && !needIosHint)) return null;

  return (
    <div className="ui-alert ui-alert-info flex flex-wrap items-center justify-between gap-2 text-xs">
      <div className="flex items-center gap-2">
        <Smartphone size={16} className="shrink-0" />
        <span>
          {canInstall
            ? (vi
                ? "Cài đặt Atelier Employee PWA lên màn hình chính để chấm công khuôn mặt & GPS nhanh chỉ 1 chạm (hỗ trợ cả khi mất mạng)."
                : "Atelier Employee PWA installieren für schnelles Gesichts- & GPS-Stempeln (auch offline).")
            : (vi
                ? "Trên Safari iPhone: chạm nút Chia sẻ (Share) → 'Thêm vào MH chính' để mở chế độ PWA toàn màn hình."
                : "Auf dem iPhone: Teilen-Symbol → 'Zum Home-Bildschirm' für den PWA-Modus.")}
        </span>
      </div>
      <div className="flex items-center gap-2">
        {canInstall && (
          <button
            type="button"
            onClick={() => void installApp()}
            className="ui-btn ui-btn-primary ui-btn-sm"
          >
            <Download size={14} />
            {vi ? "Cài đặt App (PWA)" : "App installieren"}
          </button>
        )}
        <button
          type="button"
          onClick={() => setDismissed(true)}
          className="ui-btn ui-btn-secondary ui-btn-sm"
        >
          {vi ? "Ẩn" : "Später"}
        </button>
      </div>
    </div>
  );
}

export type ClockVerificationPayload = {
  latitude?: number;
  longitude?: number;
  accuracyMeters?: number;
  faceEmbedding?: number[];
  livenessVerified?: boolean;
  biometricFallbackReason?: string;
  passkeyVerification?: PasskeyAssertionPayload;
  workLocationId?: string | null;
  source?: string;
};

export function PwaFaceGpsModal({
  open,
  mode,
  status,
  busy,
  onClose,
  onConfirm,
}: {
  open: boolean;
  mode: "CHECK_IN" | "CHECK_OUT";
  status: AttendanceStatus | null;
  busy: boolean;
  onClose: () => void;
  onConfirm: (payload: ClockVerificationPayload) => Promise<void>;
}) {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);

  const [gps, setGps] = useState<GpsCaptureResult | null>(null);
  const [gpsLoading, setGpsLoading] = useState(false);
  const [profile, setProfile] = useState<FaceProfile | null>(null);
  const [profileLoaded, setProfileLoaded] = useState(false);

  const [cameraError, setCameraError] = useState<string>("");
  const [modelReady, setModelReady] = useState(false);
  const [frames, setFrames] = useState<FaceCaptureFrame[]>([]);
  const [livenessOk, setLivenessOk] = useState(false);
  const [verifyMode, setVerifyMode] = useState<"PASSKEY" | "CAMERA" | "FALLBACK">("FALLBACK");
  const [fallbackReason, setFallbackReason] = useState("");
  const [submitError, setSubmitError] = useState("");

  const [passkeyStatus, setPasskeyStatus] = useState<PasskeyStatus | null>(null);
  const [platformBioAvailable, setPlatformBioAvailable] = useState(false);
  const [passkeyAssertion, setPasskeyAssertion] = useState<PasskeyAssertionPayload | null>(null);
  const [passkeyBusy, setPasskeyBusy] = useState(false);
  const [passkeyModalError, setPasskeyModalError] = useState("");
  const [inlineOptInDismissed, setInlineOptInDismissed] = useState(false);

  const {
    preparingReg,
    preparingAssert,
    prefetchFor: prefetchModalPasskeyOptions,
    takeCachedRegOptions,
    takeCachedAssertOptions,
  } = usePasskeyPrefetch(open, passkeyStatus, true);

  const stopCamera = useCallback(() => {
    if (streamRef.current) {
      streamRef.current.getTracks().forEach((t) => t.stop());
      streamRef.current = null;
    }
  }, []);

  const refreshGps = useCallback(async () => {
    setGpsLoading(true);
    const res = await captureGpsPosition(8000);
    setGps(res);
    setGpsLoading(false);
  }, []);

  useEffect(() => {
    if (!open) {
      stopCamera();
      return;
    }
    let active = true;
    captureGpsPosition(8000).then((res) => {
      if (active) setGps(res);
    });
    Promise.all([
      Promise.resolve(getMyBiometricProfile()).catch(() => null),
      safeGetPasskeyStatus(),
      checkPlatformAuthenticatorAvailable(),
    ])
      .then(([p, pk, platformOk]) => {
        if (!active) return;
        setPasskeyAssertion(null);
        setPasskeyBusy(false);
        setPasskeyModalError("");
        setInlineOptInDismissed(false);
        setSubmitError("");
        setProfile(p);
        setPasskeyStatus(pk);
        setPlatformBioAvailable(platformOk);
        setProfileLoaded(true);
        prefetchModalPasskeyOptions(pk, true);
        const canUsePasskey =
          Boolean(pk?.optInConsentGranted) &&
          (pk?.currentDomainCredentialCount ?? 0) > 0 &&
          isWebAuthnDomainCompatible();
        const canUseCamera = Boolean(p?.consentGranted && p?.status === "ACTIVE");
        if (canUsePasskey) {
          setVerifyMode("PASSKEY");
        } else if (canUseCamera) {
          setVerifyMode("CAMERA");
        } else {
          setVerifyMode("FALLBACK");
        }
      })
      .catch(() => {
        if (active) {
          setProfileLoaded(true);
          setVerifyMode("FALLBACK");
        }
      });

    return () => {
      active = false;
      stopCamera();
    };
  }, [open, stopCamera, prefetchModalPasskeyOptions]);

  useEffect(() => {
    if (!open || !profileLoaded || verifyMode !== "CAMERA") {
      stopCamera();
      return;
    }
    if (!profile?.consentGranted || profile.status !== "ACTIVE") return;

    let cancelled = false;
    let timerId: number | undefined;

    const startScan = async () => {
      setCameraError("");
      setFrames([]);
      setLivenessOk(false);
      try {
        if (!navigator.mediaDevices?.getUserMedia) {
          throw new Error(vi ? "Trình duyệt không hỗ trợ Camera." : "Kamera wird nicht unterstützt.");
        }
        await loadFaceModels();
        if (cancelled) return;
        setModelReady(true);

        const stream = await navigator.mediaDevices.getUserMedia({
          video: { facingMode: "user", width: { ideal: 480 }, height: { ideal: 480 } },
          audio: false,
        });
        if (cancelled) {
          stream.getTracks().forEach((t) => t.stop());
          return;
        }
        streamRef.current = stream;
        if (videoRef.current) {
          videoRef.current.srcObject = stream;
          await videoRef.current.play().catch(() => {});
        }

        const collected: FaceCaptureFrame[] = [];
        const tick = async () => {
          if (cancelled || !videoRef.current) return;
          try {
            const frame = await detectSingleFaceFrame(videoRef.current);
            if (frame && !cancelled) {
              collected.push(frame);
              if (collected.length > 8) collected.shift();
              setFrames([...collected]);
              if (hasLivenessMotion(collected)) {
                setLivenessOk(true);
                return;
              }
            }
          } catch {
            // keep scanning next frame
          }
          if (!cancelled) {
            timerId = window.setTimeout(() => void tick(), 260);
          }
        };
        timerId = window.setTimeout(() => void tick(), 350);
      } catch (err) {
        if (!cancelled) {
          setCameraError((err as Error).message || (vi ? "Không mở được camera." : "Kamera-Fehler."));
          setVerifyMode("FALLBACK");
        }
      }
    };

    void startScan();

    return () => {
      cancelled = true;
      if (timerId !== undefined) window.clearTimeout(timerId);
      stopCamera();
    };
  }, [open, profileLoaded, verifyMode, profile?.consentGranted, profile?.status, vi, stopCamera]);

  if (!open) return null;

  const target = status?.geofenceTarget;
  const distanceMeters =
    gps?.ok && target?.latitude != null && target?.longitude != null
      ? haversineMeters(gps.latitude, gps.longitude, target.latitude, target.longitude)
      : null;
  const radius = target?.radiusMeters ?? 150;
  const inRange = distanceMeters != null ? distanceMeters <= radius : null;
  const isStrictBlocked =
    target?.mode === "STRICT" &&
    navigator.onLine &&
    ((gps && !gps.ok) || (inRange === false));

  const latestDescriptor = frames.length > 0 ? frames[frames.length - 1].descriptor : undefined;
  const domainCompatible = isWebAuthnDomainCompatible();
  const currentHost = typeof window !== "undefined" ? window.location.hostname : "";
  const isIpHost = isIpHostname(currentHost);
  const inAppBrowser = detectInAppBrowser();
  const canUsePasskeyMode =
    Boolean(passkeyStatus?.optInConsentGranted) &&
    (passkeyStatus?.currentDomainCredentialCount ?? 0) > 0 &&
    domainCompatible;
  const canUseCameraMode = Boolean(profile?.status === "ACTIVE" && profile.consentGranted);

  const runPasskeyVerification = async (): Promise<PasskeyAssertionPayload> => {
    setPasskeyBusy(true);
    setSubmitError("");
    setPasskeyModalError("");
    try {
      const cached = takeCachedAssertOptions();
      const assertion = cached
        ? await assertPlatformPasskey(cached, vi)
        : await assertPlatformPasskey(await getPasskeyAssertionOptions(), vi);
      setPasskeyAssertion(assertion);
      return assertion;
    } catch (e) {
      prefetchModalPasskeyOptions(passkeyStatus, true);
      throw e;
    } finally {
      setPasskeyBusy(false);
    }
  };

  const handleConsentPasskeyInModal = async () => {
    setPasskeyBusy(true);
    setSubmitError("");
    setPasskeyModalError("");
    try {
      const consentUpdated = await updatePasskeyConsent(true);
      setPasskeyStatus(consentUpdated);
      prefetchModalPasskeyOptions(consentUpdated, true);
    } catch (e) {
      setPasskeyModalError((e as Error).message);
    } finally {
      setPasskeyBusy(false);
    }
  };

  const handleEnrollModalPasskey = async () => {
    setPasskeyBusy(true);
    setSubmitError("");
    setPasskeyModalError("");
    try {
      const cached = takeCachedRegOptions();
      const regPayload = cached
        ? await createPlatformPasskey(cached, vi, undefined, !platformBioAvailable)
        : await createPlatformPasskey(await getPasskeyRegistrationOptions(), vi, undefined, !platformBioAvailable);
      const updated = await verifyPasskeyRegistration(regPayload);
      setPasskeyStatus(updated);
      setVerifyMode("PASSKEY");
      setPasskeyAssertion(null);
      prefetchModalPasskeyOptions(updated, true);
    } catch (e) {
      setPasskeyModalError((e as Error).message);
      const latest = await safeGetPasskeyStatus();
      const nextStatus = latest ?? passkeyStatus;
      if (latest) setPasskeyStatus(latest);
      prefetchModalPasskeyOptions(nextStatus, true);
    } finally {
      setPasskeyBusy(false);
    }
  };

  const handleConfirm = async () => {
    setSubmitError("");
    setPasskeyModalError("");
    try {
      let verifiedPasskey = passkeyAssertion;
      if (verifyMode === "PASSKEY" && !verifiedPasskey) {
        verifiedPasskey = await runPasskeyVerification();
      }
      await onConfirm({
        latitude: gps?.ok ? gps.latitude : undefined,
        longitude: gps?.ok ? gps.longitude : undefined,
        accuracyMeters: gps?.ok ? gps.accuracyMeters : undefined,
        faceEmbedding: verifyMode === "CAMERA" && livenessOk ? latestDescriptor : undefined,
        livenessVerified: verifyMode === "CAMERA" && livenessOk,
        passkeyVerification: verifyMode === "PASSKEY" ? (verifiedPasskey ?? undefined) : undefined,
        biometricFallbackReason:
          verifyMode === "FALLBACK"
            ? fallbackReason.trim() ||
              (!profile?.consentGranted
                ? vi
                  ? "Từ chối xác thực sinh trắc học"
                  : "Keine Biometrie-Einwilligung"
                : profile?.status !== "ACTIVE"
                  ? `${vi ? "Hồ sơ khuôn mặt" : "Gesichtsprofil"}: ${formatFaceProfileStatus(profile?.status, vi)}`
                  : cameraError || "Fallback camera")
            : undefined,
        workLocationId: target?.workLocationId ?? null,
        source: "PWA_MOBILE",
      });
    } catch (e) {
      const msg = (e as Error).message;
      if (verifyMode === "PASSKEY") setPasskeyModalError(msg);
      setSubmitError(msg);
    }
  };

  return (
    <Modal
      open
      wide
      busy={busy}
      title={
        mode === "CHECK_IN"
          ? (vi ? "Vào ca · khuôn mặt & GPS" : "PWA Check-in · Gesicht & GPS")
          : (vi ? "Ra ca · khuôn mặt & GPS" : "PWA Check-out · Gesicht & GPS")
      }
      description={
        target
          ? `${target.branchName}${target.locationName ? ` · ${target.locationName}` : ""} (${vi ? "Vùng GPS" : "Geofence"} ${radius}m)`
          : (vi ? "Xác thực vị trí GPS và khuôn mặt trước khi ghi công" : "GPS-Standort & Gesichtsverifikation")
      }
      onClose={onClose}
    >
      <div className="modal-body space-y-4 text-sm">
        <ModalAlert tone="danger" message={submitError} onDismiss={() => setSubmitError("")} />

        {/* 1. GPS Geofence Verification Panel */}
        <div className="ui-card space-y-2" style={{ background: "var(--surface-soft)" }}>
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2 font-bold text-xs uppercase tracking-wide" style={{ color: "var(--muted)" }}>
              <MapPin size={14} />
              {vi ? "Xác thực vị trí GPS" : "GPS-Standortprüfung"}
            </div>
            <button
              type="button"
              disabled={gpsLoading}
              onClick={() => void refreshGps()}
              className="ui-btn ui-btn-secondary ui-btn-sm"
            >
              <RefreshCw size={13} className={gpsLoading ? "animate-spin" : ""} />
              {vi ? "Cập nhật GPS" : "GPS aktualisieren"}
            </button>
          </div>

          {gpsLoading ? (
            <div className="text-xs" style={{ color: "var(--muted)" }}>
              {vi ? "Đang lấy tọa độ GPS chính xác..." : "Ermittle GPS-Koordinaten..."}
            </div>
          ) : gps?.ok ? (
            <div className="flex flex-wrap items-center gap-2 text-xs">
              {inRange === true ? (
                <StatusBadge tone="success" icon={CheckCircle2}>
                  {vi ? `Trong vùng hợp lệ (${distanceMeters}m / ${radius}m)` : `Im Radius (${distanceMeters}m / ${radius}m)`}
                </StatusBadge>
              ) : inRange === false ? (
                <StatusBadge tone={target?.mode === "STRICT" ? "danger" : "warn"} icon={AlertTriangle}>
                  {vi
                    ? `Ngoài vùng cho phép (${distanceMeters}m > ${radius}m)`
                    : `Außerhalb (${distanceMeters}m > ${radius}m)`}
                </StatusBadge>
              ) : (
                <StatusBadge tone="info" icon={MapPin}>
                  {vi ? "Đã lấy tọa độ GPS" : "GPS erfasst"}
                </StatusBadge>
              )}
              <span className="font-mono" style={{ color: "var(--muted)" }}>
                {gps.latitude.toFixed(5)}, {gps.longitude.toFixed(5)} (±{gps.accuracyMeters}m)
              </span>
            </div>
          ) : (
            <div className="flex flex-wrap items-center gap-2 text-xs">
              <StatusBadge tone={target?.mode === "STRICT" ? "danger" : "warn"} icon={AlertTriangle}>
                {vi
                  ? `Không lấy được GPS (${gps?.error ?? "UNAVAILABLE"})`
                  : `Kein GPS (${gps?.error ?? "UNAVAILABLE"})`}
              </StatusBadge>
              <span style={{ color: "var(--muted)" }}>
                {target?.mode === "STRICT"
                  ? (vi ? "Địa điểm này bật chế độ STRICT, vui lòng bật quyền vị trí." : "STRICT-Modus erfordert aktives GPS.")
                  : (vi ? "Vẫn có thể chấm công kèm gắn cờ GPS_UNAVAILABLE để Quản lý duyệt." : "Buchung wird mit Hinweis GPS_UNAVAILABLE protokolliert.")}
              </span>
            </div>
          )}
        </div>

        {/* 2. Face & Device Biometric Verification Panel */}
        <div className="ui-card space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2 font-bold text-xs uppercase tracking-wide" style={{ color: "var(--muted)" }}>
              {verifyMode === "PASSKEY" ? <Fingerprint size={14} /> : <Camera size={14} />}
              {vi ? "Xác thực sinh trắc học" : "Biometrische Prüfung"}
            </div>
            <div className="flex flex-wrap items-center gap-1.5">
              {canUsePasskeyMode && (
                <button
                  type="button"
                  disabled={busy || passkeyBusy}
                  onClick={() => setVerifyMode("PASSKEY")}
                  className={`ui-btn ui-btn-sm ${verifyMode === "PASSKEY" ? "ui-btn-primary" : "ui-btn-secondary"}`}
                >
                  <Fingerprint size={13} />
                  {vi ? "Face ID / Vân tay" : "Face ID / Touch ID"}
                </button>
              )}
              {canUseCameraMode && (
                <button
                  type="button"
                  disabled={busy || passkeyBusy}
                  onClick={() => setVerifyMode("CAMERA")}
                  className={`ui-btn ui-btn-sm ${verifyMode === "CAMERA" ? "ui-btn-primary" : "ui-btn-secondary"}`}
                >
                  <Camera size={13} />
                  {vi ? "Camera 128D" : "Kamera 128D"}
                </button>
              )}
              {(canUsePasskeyMode || canUseCameraMode) && (
                <button
                  type="button"
                  disabled={busy || passkeyBusy}
                  onClick={() => setVerifyMode("FALLBACK")}
                  className={`ui-btn ui-btn-sm ${verifyMode === "FALLBACK" ? "ui-btn-primary" : "ui-btn-secondary"}`}
                >
                  {vi ? "Dự phòng" : "Fallback"}
                </button>
              )}
            </div>
          </div>

          {verifyMode === "PASSKEY" && canUsePasskeyMode ? (
            <div className="space-y-2.5 text-xs">
              <ModalAlert tone="danger" message={passkeyModalError} onDismiss={() => setPasskeyModalError("")} />
              <div
                className="rounded-xl border p-3.5 flex flex-col items-center text-center gap-2.5"
                style={{
                  borderColor: passkeyAssertion ? "var(--ops-accent)" : "var(--line)",
                  background: "var(--surface-soft)",
                }}
              >
                <div
                  className="w-12 h-12 rounded-full flex items-center justify-center"
                  style={{
                    background: passkeyAssertion ? "rgba(16, 185, 129, 0.14)" : "rgba(15, 118, 110, 0.1)",
                    color: passkeyAssertion ? "#059669" : "var(--ops-accent)",
                  }}
                >
                  {passkeyAssertion ? <CheckCircle2 size={24} /> : <Fingerprint size={24} />}
                </div>
                {passkeyAssertion ? (
                  <>
                    <StatusBadge tone="success" icon={CheckCircle2}>
                      {vi ? "Đã xác thực Face ID / Vân tay thành công" : "Face ID / Fingerabdruck bestätigt"}
                    </StatusBadge>
                    <p style={{ color: "var(--muted)" }}>
                      {vi
                        ? "Nhấn nút xác nhận bên dưới để hoàn tất ghi công ngay."
                        : "Unten bestätigen, um die Stempelung abzuschließen."}
                    </p>
                  </>
                ) : (
                  <>
                    <p className="font-semibold text-[var(--ink)]">
                      {vi
                        ? "Xác thực bằng Face ID / Touch ID hoặc vân tay của thiết bị"
                        : "Mit Face ID / Touch ID oder Fingerabdruck verifizieren"}
                    </p>
                    <p style={{ color: "var(--muted)" }}>
                      {vi
                        ? "Nhấn nút bên dưới để mở hộp thoại sinh trắc học trên thiết bị hoặc bấm thẳng nút Xác nhận."
                        : "Tippen Sie unten auf Prüfen oder direkt auf Bestätigen."}
                    </p>
                    <button
                      type="button"
                      disabled={busy || passkeyBusy || preparingAssert}
                      onClick={() => {
                        void runPasskeyVerification().catch((e) => setPasskeyModalError((e as Error).message));
                      }}
                      className="ui-btn ui-btn-secondary ui-btn-sm"
                    >
                      <Fingerprint size={14} />
                      {passkeyBusy
                        ? (vi ? "Đang chờ xác thực..." : "Warte auf Gerät...")
                        : preparingAssert
                          ? (vi ? "Đang chuẩn bị Face ID..." : "Bereite Face ID vor...")
                          : (vi ? "Quét Face ID / Vân tay ngay" : "Jetzt mit Face ID / Touch ID prüfen")}
                    </button>
                  </>
                )}
              </div>
            </div>
          ) : verifyMode === "CAMERA" && canUseCameraMode ? (
            <div className="space-y-2.5">
              <div className="relative mx-auto w-full max-w-[280px] aspect-square rounded-2xl overflow-hidden border bg-black/90 flex items-center justify-center" style={{ borderColor: livenessOk ? "var(--ops-accent)" : "var(--line)" }}>
                <video ref={videoRef} playsInline muted className="w-full h-full object-cover" />
                <div
                  className="pointer-events-none absolute inset-4 rounded-full border-2 transition-colors"
                  style={{ borderColor: livenessOk ? "#10b981" : "rgba(255,255,255,0.65)" }}
                />
              </div>
              <div className="text-center text-xs space-y-1">
                {!modelReady ? (
                  <span style={{ color: "var(--muted)" }}>
                    {vi ? "Đang nạp mô hình AI ngoại tuyến (128D + Landmarks)..." : "Lade Offline-KI-Modelle..."}
                  </span>
                ) : livenessOk ? (
                  <StatusBadge tone="success" icon={CheckCircle2}>
                    {vi ? "Đã xác nhận thực thể sống & 128D" : "Liveness bestätigt & 128D Vektor bereit"}
                  </StatusBadge>
                ) : (
                  <StatusBadge tone="info" icon={Camera}>
                    {vi
                      ? `Vui lòng nhìn vào camera & chớp mắt nhẹ (${frames.length}/2 khung hình)...`
                      : `Bitte in die Kamera schauen und leicht blinzeln (${frames.length}/2)...`}
                  </StatusBadge>
                )}
              </div>
            </div>
          ) : (
            <div className="space-y-2.5 text-xs">
              <div className="ui-alert ui-alert-warn">
                <AlertTriangle size={16} className="shrink-0" />
                <span>
                  {!profile?.consentGranted
                    ? (vi
                        ? "Bạn chưa bật Face ID / Vân tay hoặc chưa đồng ý xác thực khuôn mặt. Hệ thống sẽ ghi nhận công ở chế độ dự phòng kèm đối soát."
                        : "Keine Biometrie-Einwilligung vorhanden. Stempelung erfolgt im Fallback-Modus.")
                    : profile?.status !== "ACTIVE"
                      ? (vi
                          ? `Hồ sơ khuôn mặt đang ở trạng thái ${formatFaceProfileStatus(profile?.status, vi)}. Có thể chấm công dự phòng hoặc bật Face ID / Vân tay nếu muốn.`
                          : `Gesichtsprofil hat Status ${formatFaceProfileStatus(profile?.status, vi)}. Fallback-Buchung aktiv.`)
                      : (cameraError || (vi ? "Đang dùng chế độ dự phòng (không camera)." : "Fallback ohne Kamera aktiv."))}
                </span>
              </div>
              <div>
                <label className="ui-field-label">
                  {vi ? "Ghi chú lý do dự phòng (tùy chọn cho Quản lý duyệt)" : "Grund für Fallback (optional)"}
                </label>
                <input
                  value={fallbackReason}
                  onChange={(e) => setFallbackReason(e.target.value)}
                  placeholder={vi ? "VD: Bếp thiếu sáng / Chờ duyệt khuôn mặt / Hỏng camera..." : "z. B. Kamera defekt / Warten auf Freigabe..."}
                  className="ui-input w-full"
                />
              </div>
            </div>
          )}

          {profileLoaded &&
            !canUsePasskeyMode &&
            isIpHost && <IpWebAuthnAlert host={currentHost} vi={vi} />}

          {profileLoaded &&
            !canUsePasskeyMode &&
            domainCompatible &&
            !inlineOptInDismissed && (
              <div className="space-y-2">
                <ModalAlert tone="danger" message={passkeyModalError} onDismiss={() => setPasskeyModalError("")} />
                {inAppBrowser && (
                  <div className="ui-alert ui-alert-warn text-xs">
                    <AlertTriangle size={15} className="shrink-0" />
                    <span>
                      {vi
                        ? `Bạn đang mở trong trình duyệt nội bộ của ${inAppBrowser}. Vui lòng chọn "Mở bằng Safari" hoặc "Mở bằng Chrome" để sử dụng Face ID / Vân tay.`
                        : `In-App-Browser (${inAppBrowser}) erkannt. Bitte in Safari oder Chrome öffnen.`}
                    </span>
                  </div>
                )}
                <div
                  className="rounded-lg border p-2.5 text-xs flex flex-wrap items-center justify-between gap-2"
                  style={{ borderColor: "var(--line)", background: "var(--surface-soft)" }}
                >
                  <div className="flex items-start gap-2 min-w-0 flex-1">
                    <Fingerprint size={15} className="shrink-0 mt-0.5" style={{ color: "var(--ops-accent)" }} />
                    <div>
                      <div className="font-semibold text-[var(--ink)]">
                        {passkeyStatus?.optInConsentGranted
                          ? (vi ? "Đăng ký Face ID / Vân tay cho thiết bị này?" : "Passkey auf diesem Gerät registrieren?")
                          : (vi ? "Dùng Face ID / Vân tay cho lần chấm công nhanh hơn?" : "Face ID / Touch ID für schnelles Stempeln aktivieren?")}
                      </div>
                      <div style={{ color: "var(--muted)" }}>
                        {passkeyStatus?.optInConsentGranted
                          ? (vi
                              ? "Đã bật tùy chọn. Chạm 'Đăng ký ngay' để mở hộp thoại Face ID / Vân tay trên liên kết này."
                              : "Option aktiv. Auf 'Registrieren' tippen, um das Gerät zu verknüpfen.")
                          : (vi
                              ? "Hoàn toàn tùy chọn — chỉ bật nếu bạn đồng ý. Dữ liệu sinh trắc giữ nguyên trong máy."
                              : "Vollständig optional — biometrische Daten bleiben lokal im Gerät.")}
                      </div>
                    </div>
                  </div>
                  <div className="flex items-center gap-1.5 shrink-0">
                    {!passkeyStatus?.optInConsentGranted ? (
                      <button
                        type="button"
                        disabled={busy || passkeyBusy}
                        onClick={() => void handleConsentPasskeyInModal()}
                        className="ui-btn ui-btn-secondary ui-btn-sm"
                      >
                        {passkeyBusy
                          ? (vi ? "Đang bật..." : "Aktiviert...")
                          : (vi ? "Đồng ý & bật" : "Zustimmen")}
                      </button>
                    ) : (
                      <button
                        type="button"
                        disabled={busy || passkeyBusy || preparingReg}
                        onClick={() => void handleEnrollModalPasskey()}
                        className="ui-btn ui-btn-primary ui-btn-sm"
                      >
                        {passkeyBusy
                          ? (vi ? "Đang xử lý..." : "Verarbeite...")
                          : preparingReg
                            ? (vi ? "Đang chuẩn bị..." : "Bereite vor...")
                            : (vi ? "Đăng ký ngay" : "Registrieren")}
                      </button>
                    )}
                    <button
                      type="button"
                      disabled={busy || passkeyBusy}
                      onClick={() => setInlineOptInDismissed(true)}
                      className="ui-btn ui-btn-secondary ui-btn-sm"
                    >
                      {vi ? "Không" : "Später"}
                    </button>
                  </div>
                </div>
              </div>
            )}
        </div>
      </div>

      <div className="modal-footer flex-wrap gap-2">
        <button type="button" onClick={onClose} disabled={busy || passkeyBusy} className="ui-btn ui-btn-secondary">
          {vi ? "Hủy" : "Abbrechen"}
        </button>
        <button
          type="button"
          disabled={
            busy ||
            passkeyBusy ||
            isStrictBlocked ||
            (verifyMode === "PASSKEY" && !passkeyAssertion && preparingAssert) ||
            (verifyMode === "CAMERA" && canUseCameraMode && !livenessOk)
          }
          onClick={() => void handleConfirm()}
          className={mode === "CHECK_IN" ? "ui-btn ui-btn-primary" : "ui-btn ui-btn-danger"}
        >
          {verifyMode === "PASSKEY" ? <Fingerprint size={15} /> : <ShieldCheck size={15} />}
          {busy || passkeyBusy
            ? (vi ? "Đang xử lý..." : "Sendet...")
            : mode === "CHECK_IN"
              ? (vi ? "Xác nhận vào ca" : "Einstempeln bestätigen")
              : (vi ? "Xác nhận ra ca" : "Ausstempeln bestätigen")}
        </button>
      </div>
    </Modal>
  );
}

export function BiometricConsentAndEnrollCard() {
  const { lang } = useI18n();
  const vi = lang === "vi";
  const notify = useNotice();
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);

  const [profile, setProfile] = useState<FaceProfile | null>(null);
  const [passkeyStatus, setPasskeyStatus] = useState<PasskeyStatus | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [enrolling, setEnrolling] = useState(false);
  const [enrollProgress, setEnrollProgress] = useState(0);
  const [error, setError] = useState("");
  const [passkeyError, setPasskeyError] = useState("");
  const [passkeyBusy, setPasskeyBusy] = useState(false);
  const [passkeyAgree, setPasskeyAgree] = useState(false);
  const [confirmErasePasskeys, setConfirmErasePasskeys] = useState(false);
  const [platformBioAvailable, setPlatformBioAvailable] = useState(true);
  const [platformChecked, setPlatformChecked] = useState(false);

  const {
    preparingReg,
    prefetchFor: prefetchRegistrationOptions,
    takeCachedRegOptions,
  } = usePasskeyPrefetch(true, passkeyStatus, false);

  const stopCam = useCallback(() => {
    if (streamRef.current) {
      streamRef.current.getTracks().forEach((t) => t.stop());
      streamRef.current = null;
    }
  }, []);

  useEffect(() => {
    let active = true;
    Promise.all([
      getMyBiometricProfile().catch(() => null),
      safeGetPasskeyStatus(),
      checkPlatformAuthenticatorAvailable(),
    ])
      .then(([p, pk, platformOk]) => {
        if (active) {
          setProfile(p);
          setPasskeyStatus(pk);
          setPlatformBioAvailable(platformOk);
          setPlatformChecked(true);
          prefetchRegistrationOptions(pk, true);
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
      stopCam();
    };
  }, [stopCam, prefetchRegistrationOptions]);

  const handleConsent = async (granted: boolean) => {
    setBusy(true);
    setError("");
    try {
      const updated = await updateBiometricConsent(granted);
      setProfile(updated);
      notify(
        granted
          ? (vi ? "Đã ghi nhận đồng ý sinh trắc học DSGVO Art. 9." : "DSGVO Art. 9 Einwilligung gespeichert.")
          : (vi ? "Đã thu hồi & xóa toàn bộ dữ liệu khuôn mặt." : "Widerrufen & biometrische Daten gelöscht."),
      );
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const handleErase = async () => {
    setBusy(true);
    setError("");
    try {
      const updated = await eraseMyBiometrics();
      setProfile(updated);
      notify(vi ? "Đã xóa dữ liệu sinh trắc học khỏi hệ thống." : "Biometrische Daten gelöscht.");
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const handleStartEnroll = async () => {
    setError("");
    setEnrolling(true);
    setEnrollProgress(0);
    try {
      await loadFaceModels();
      if (!navigator.mediaDevices?.getUserMedia) {
        throw new Error(vi ? "Thiết bị không hỗ trợ Camera." : "Keine Kamera verfügbar.");
      }
      const stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: "user", width: { ideal: 480 }, height: { ideal: 480 } },
        audio: false,
      });
      streamRef.current = stream;
      if (videoRef.current) {
        videoRef.current.srcObject = stream;
        await videoRef.current.play().catch(() => {});
      }

      const captured: FaceCaptureFrame[] = [];
      let attempts = 0;
      while (captured.length < 3 && attempts < 30) {
        attempts += 1;
        await new Promise((r) => setTimeout(r, 350));
        if (!videoRef.current) break;
        const frame = await detectSingleFaceFrame(videoRef.current);
        if (frame) {
          captured.push(frame);
          setEnrollProgress(captured.length);
        }
      }
      stopCam();
      if (captured.length < 3) {
        throw new Error(vi ? "Không nhận diện đủ 3 khung hình khuôn mặt rõ nét. Hãy giữ đủ ánh sáng." : "Weniger als 3 gültige Gesichtsaufnahmen.");
      }
      const liveness = hasLivenessMotion(captured);
      if (!liveness) {
        throw new Error(
          vi
            ? "Chưa phát hiện cử động tự nhiên (chớp mắt/xoay nhẹ đầu) khi quét 3 mẫu. Vui lòng thử lại."
            : "Keine natürliche Bewegung/Blinzeln erkannt (Liveness). Bitte erneut versuchen.",
        );
      }
      const updated = await enrollFaceSamples(
        captured.map((f) => f.descriptor),
        true,
      );
      setProfile(updated);
      notify(vi ? "Đã gửi 3 mẫu khuôn mặt! Chờ HR / Quản lý kích hoạt." : "Gesichtsprofil eingereicht (wartet auf Freigabe).");
    } catch (e) {
      stopCam();
      setError((e as Error).message);
    } finally {
      setEnrolling(false);
    }
  };

  const handlePasskeyConsent = async (granted: boolean) => {
    setPasskeyBusy(true);
    setPasskeyError("");
    setConfirmErasePasskeys(false);
    try {
      const updated = await updatePasskeyConsent(granted);
      setPasskeyStatus(updated);
      setPasskeyAgree(granted);
      prefetchRegistrationOptions(updated, true);
      notify(
        granted
          ? (vi ? "Đã bật tùy chọn Face ID / Vân tay trên thiết bị." : "Gerätebiometrie-Option aktiviert.")
          : (vi ? "Đã tắt tùy chọn và xóa khóa thiết bị." : "Gerätebiometrie deaktiviert und Passkeys gelöscht."),
      );
    } catch (e) {
      setPasskeyError((e as Error).message);
    } finally {
      setPasskeyBusy(false);
    }
  };

  const handleEnrollPasskey = async () => {
    setPasskeyBusy(true);
    setPasskeyError("");
    try {
      const cached = takeCachedRegOptions();
      const payload = cached
        ? await createPlatformPasskey(cached, vi, undefined, !platformBioAvailable)
        : await createPlatformPasskey(await getPasskeyRegistrationOptions(), vi, undefined, !platformBioAvailable);
      const updated = await verifyPasskeyRegistration(payload);
      setPasskeyStatus(updated);
      prefetchRegistrationOptions(updated, true);
      notify(vi ? "Đã đăng ký khóa Face ID / Vân tay cho thiết bị này." : "Passkey erfolgreich registriert.");
    } catch (e) {
      setPasskeyError((e as Error).message);
      prefetchRegistrationOptions(passkeyStatus, true);
    } finally {
      setPasskeyBusy(false);
    }
  };

  const handleDeleteCredential = async (id: number) => {
    setPasskeyBusy(true);
    setPasskeyError("");
    try {
      const updated = await deleteMyPasskey(id);
      setPasskeyStatus(updated);
      prefetchRegistrationOptions(updated, true);
      notify(vi ? "Đã xóa khóa khỏi thiết bị." : "Passkey entfernt.");
    } catch (e) {
      setPasskeyError((e as Error).message);
    } finally {
      setPasskeyBusy(false);
    }
  };

  const handleErasePasskeys = async () => {
    setPasskeyBusy(true);
    setPasskeyError("");
    try {
      const updated = await eraseMyPasskeys();
      setPasskeyStatus(updated);
      setPasskeyAgree(false);
      setConfirmErasePasskeys(false);
      notify(vi ? "Đã tắt tùy chọn và xóa toàn bộ khóa thiết bị." : "Alle Passkeys entfernt.");
    } catch (e) {
      setPasskeyError((e as Error).message);
    } finally {
      setPasskeyBusy(false);
    }
  };

  const passkeySupported = isPlatformPasskeySupported();
  const domainCompatible = isWebAuthnDomainCompatible();
  const currentHost = typeof window !== "undefined" ? window.location.hostname : "";
  const isIpHost = isIpHostname(currentHost);
  const inAppBrowser = detectInAppBrowser();

  if (loading) {
    return (
      <div className="ui-card text-xs" style={{ color: "var(--muted)" }}>
        {vi ? "Đang tải hồ sơ sinh trắc học..." : "Lade Biometrie-Status..."}
      </div>
    );
  }

  if (!profile) return null;

  return (
    <div className="ui-card space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="space-y-0.5">
          <h3 className="font-bold text-sm flex items-center gap-2">
            <UserCheck size={16} style={{ color: "var(--ops-accent)" }} />
            {vi ? "Chấm công khuôn mặt & quyền riêng tư" : "Gesichtserkennung & Datenschutz"}
          </h3>
          <p className="text-xs" style={{ color: "var(--muted)" }}>
            {vi
              ? "Chỉ lưu vector toán học 128D trên MySQL (không lưu ảnh chụp selfie). Có quyền rút lại đồng ý & xóa bất kỳ lúc nào."
              : "Es werden ausschließlich mathematische 128D-Vektoren gespeichert (keine Selfies). Jederzeit widerrufbar."}
          </p>
        </div>
        <StatusBadge
          tone={
            profile.status === "ACTIVE"
              ? "success"
              : profile.status === "PENDING_APPROVAL"
                ? "warn"
                : profile.status === "REJECTED" || profile.status === "REVOKED"
                  ? "danger"
                  : "neutral"
          }
        >
          {formatFaceProfileStatus(profile.status, vi)}
        </StatusBadge>
      </div>

      <ModalAlert tone="danger" message={error} onDismiss={() => setError("")} />

      <div className="flex flex-wrap items-center gap-2 text-xs">
        {!profile.consentGranted ? (
          <button
            type="button"
            disabled={busy}
            onClick={() => void handleConsent(true)}
            className="ui-btn ui-btn-primary ui-btn-sm"
          >
            <ShieldCheck size={14} />
            {vi ? "Tôi đồng ý sử dụng chấm công khuôn mặt" : "Einwilligung zur Gesichtserkennung erteilen"}
          </button>
        ) : (
          <>
            <button
              type="button"
              disabled={busy || enrolling}
              onClick={() => void handleStartEnroll()}
              className="ui-btn ui-btn-primary ui-btn-sm"
            >
              <Camera size={14} />
              {enrolling
                ? (vi ? `Đang quét mẫu ${enrollProgress}/3...` : `Erfasse ${enrollProgress}/3...`)
                : profile.status === "NOT_ENROLLED" || profile.status === "REJECTED"
                  ? (vi ? "Quét đăng ký khuôn mặt (3 góc)" : "Gesicht jetzt registrieren")
                  : (vi ? "Quét cập nhật lại mẫu khuôn mặt" : "Gesichtsprofil erneuern")}
            </button>
            <button
              type="button"
              disabled={busy || enrolling}
              onClick={() => void handleErase()}
              className="ui-btn ui-btn-danger ui-btn-sm"
            >
              <Trash2 size={14} />
              {vi ? "Thu hồi & Xóa mẫu khuôn mặt" : "Widerrufen & Löschen (Art. 17)"}
            </button>
          </>
        )}
      </div>

      {enrolling && (
        <div className="flex flex-col items-center gap-2 pt-2">
          <div className="w-48 h-48 rounded-2xl overflow-hidden border bg-black">
            <video ref={videoRef} playsInline muted className="w-full h-full object-cover" />
          </div>
          <span className="text-xs font-medium" style={{ color: "var(--muted)" }}>
            {vi ? "Vui lòng nhìn thẳng camera & xoay nhẹ đầu..." : "Bitte leicht bewegen / blinzeln..."}
          </span>
        </div>
      )}

      {profile.reviewNotes && (
        <div className="text-xs px-3 py-2 rounded-lg" style={{ background: "var(--surface-soft)", color: "var(--muted)" }}>
          <strong>{vi ? "Ghi chú xét duyệt:" : "Prüfnotiz:"}</strong> {profile.reviewNotes}
        </div>
      )}

      {/* Optional Device Passkey (Face ID / Touch ID / Fingerprint via WebAuthn) */}
      <div className="pt-3 border-t space-y-3" style={{ borderColor: "var(--line)" }}>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="space-y-0.5">
            <h4 className="font-bold text-sm flex items-center gap-2">
              <Fingerprint size={16} style={{ color: "var(--ops-accent)" }} />
              {vi ? "Xác thực nhanh bằng Face ID / Vân tay (Tùy chọn)" : "Geräte-Biometrie · Face ID / Fingerabdruck (Optional)"}
            </h4>
            <p className="text-xs" style={{ color: "var(--muted)" }}>
              {vi
                ? "Dữ liệu Face ID hoặc vân tay nằm hoàn toàn trong chip bảo mật của thiết bị. Hệ thống chỉ hỏi và sử dụng nếu bạn chủ động đồng ý."
                : "Face ID- und Fingerabdruck-Daten bleiben vollständig im Sicherheitschip Ihres Geräts und werden nur nach ausdrücklicher Zustimmung genutzt."}
            </p>
          </div>
          <StatusBadge
            tone={
              passkeyStatus?.optInConsentGranted && passkeyStatus.credentialCount > 0
                ? "success"
                : passkeyStatus?.optInConsentGranted
                  ? "warn"
                  : "neutral"
            }
          >
            {passkeyStatus?.optInConsentGranted && passkeyStatus.credentialCount > 0
              ? (vi ? `Đang bật · ${passkeyStatus.credentialCount} thiết bị` : `Aktiv · ${passkeyStatus.credentialCount} Gerät(e)`)
              : passkeyStatus?.optInConsentGranted
                ? (vi ? "Đã đồng ý · Chưa gắn thiết bị" : "Zugestimmt · Kein Gerät")
                : (vi ? "Tùy chọn (Chưa bật)" : "Optional (Aus)")}
          </StatusBadge>
        </div>

        <ModalAlert tone="danger" message={passkeyError} onDismiss={() => setPasskeyError("")} />

        {!passkeySupported ? (
          <div className="ui-alert ui-alert-warn text-xs">
            <AlertTriangle size={15} className="shrink-0" />
            <span>
              {vi
                ? "Trình duyệt hoặc thiết bị hiện tại chưa hỗ trợ chuẩn khóa sinh trắc học WebAuthn."
                : "Dieser Browser unterstützt WebAuthn Passkeys nicht."}
            </span>
          </div>
        ) : inAppBrowser ? (
          <div className="ui-alert ui-alert-warn text-xs">
            <AlertTriangle size={15} className="shrink-0" />
            <span>
              {vi
                ? `Bạn đang mở trang trong trình duyệt nội bộ của ${inAppBrowser}. Hãy bấm nút menu (⋯) và chọn "Mở bằng Safari" (trên iPhone) hoặc "Mở bằng Chrome" (trên Android) để hệ thống xin được Face ID / Vân tay.`
                : `In-App-Browser (${inAppBrowser}) erkannt. Bitte in Safari oder Chrome öffnen.`}
            </span>
          </div>
        ) : isIpHost ? (
          <IpWebAuthnAlert host={currentHost} vi={vi} />
        ) : domainCompatible && platformChecked && !platformBioAvailable ? (
          <div className="ui-alert ui-alert-info text-xs">
            <AlertTriangle size={15} className="shrink-0" />
            <span>
              {vi
                ? "Trình duyệt này chưa phát hiện cảm biến Face ID / Vân tay tích hợp sẵn (hoặc chưa bật Windows Hello / Chuỗi khóa iCloud). Bạn vẫn có thể bấm đăng ký để dùng Passkey qua điện thoại (quét QR) nếu trình duyệt hỗ trợ."
                : "Kein integrierter Biometrie-Sensor erkannt (z. B. Windows Hello / iCloud-Schlüsselbund aus). Sie können trotzdem geräteübergreifende Passkeys nutzen."}
            </span>
          </div>
        ) : null}

        {!passkeyStatus?.optInConsentGranted ? (
          <div className="space-y-2.5 text-xs">
            <label className="flex items-start gap-2 cursor-pointer select-none">
              <input
                type="checkbox"
                checked={passkeyAgree}
                onChange={(e) => setPasskeyAgree(e.target.checked)}
                className="mt-0.5"
              />
              <span>
                {vi
                  ? "Tôi đồng ý bật tùy chọn dùng Face ID / Touch ID hoặc vân tay thiết bị để xác thực nhanh khi chấm công vào ca và ra ca."
                  : "Ich stimme zu, Face ID / Touch ID oder den Fingerabdruck meines Geräts optional zum Stempeln zu verwenden."}
              </span>
            </label>
            <button
              type="button"
              disabled={!passkeyAgree || passkeyBusy}
              onClick={() => void handlePasskeyConsent(true)}
              className="ui-btn ui-btn-primary ui-btn-sm"
            >
              <Fingerprint size={14} />
              {vi ? "Tôi đồng ý bật Face ID / Vân tay" : "Face ID / Fingerabdruck aktivieren"}
            </button>
          </div>
        ) : (
          <div className="space-y-3 text-xs">
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                disabled={passkeyBusy || preparingReg || !domainCompatible}
                onClick={() => void handleEnrollPasskey()}
                className="ui-btn ui-btn-primary ui-btn-sm"
              >
                <KeyRound size={14} />
                {passkeyBusy
                  ? (vi ? "Đang xử lý..." : "Verarbeite...")
                  : preparingReg
                    ? (vi ? "Đang chuẩn bị khóa..." : "Bereite vor...")
                    : (vi ? "Đăng ký Face ID / Vân tay cho thiết bị này" : "Dieses Gerät jetzt registrieren")}
              </button>

              {!confirmErasePasskeys ? (
                <button
                  type="button"
                  disabled={passkeyBusy}
                  onClick={() => setConfirmErasePasskeys(true)}
                  className="ui-btn ui-btn-danger ui-btn-sm"
                >
                  <Trash2 size={14} />
                  {vi ? "Tắt & xóa khóa thiết bị" : "Deaktivieren & löschen"}
                </button>
              ) : (
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    disabled={passkeyBusy}
                    onClick={() => void handleErasePasskeys()}
                    className="ui-btn ui-btn-danger ui-btn-sm"
                  >
                    {vi ? "Xác nhận tắt & xóa" : "Wirklich löschen"}
                  </button>
                  <button
                    type="button"
                    disabled={passkeyBusy}
                    onClick={() => setConfirmErasePasskeys(false)}
                    className="ui-btn ui-btn-secondary ui-btn-sm"
                  >
                    {vi ? "Hủy" : "Abbrechen"}
                  </button>
                </div>
              )}
            </div>

            {passkeyStatus.activeCredentials.length > 0 && (
              <div className="space-y-1.5">
                {passkeyStatus.activeCredentials.map((cred) => (
                  <div
                    key={cred.id}
                    className="flex flex-wrap items-center justify-between gap-2 px-3 py-2 rounded-lg border"
                    style={{ borderColor: "var(--line)", background: "var(--surface-soft)" }}
                  >
                    <div className="flex flex-wrap items-center gap-2">
                      <Fingerprint size={14} style={{ color: "var(--ops-accent)" }} />
                      <span className="font-semibold text-[var(--ink)]">
                        {cred.deviceLabel || (vi ? "Thiết bị cá nhân" : "Persönliches Gerät")}
                      </span>
                      <span className="font-mono text-[11px]" style={{ color: "var(--muted)" }}>
                        {cred.rpId}
                      </span>
                      {passkeyStatus.currentRpId && cred.rpId !== passkeyStatus.currentRpId && (
                        <StatusBadge tone="warn">
                          {vi ? "Khác tên miền hiện tại" : "Andere Domain"}
                        </StatusBadge>
                      )}
                    </div>
                    <button
                      type="button"
                      disabled={passkeyBusy}
                      onClick={() => void handleDeleteCredential(cred.id)}
                      className="ui-btn ui-btn-secondary ui-btn-sm"
                    >
                      <Trash2 size={12} />
                      {vi ? "Gỡ" : "Entfernen"}
                    </button>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
