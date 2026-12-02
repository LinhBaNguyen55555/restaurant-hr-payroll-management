import { useCallback, useEffect, useRef, useState } from "react";
import {
  AlertTriangle,
  Camera,
  CheckCircle2,
  Download,
  MapPin,
  RefreshCw,
  ShieldCheck,
  Smartphone,
  Trash2,
  UserCheck,
} from "lucide-react";
import {
  enrollFaceSamples,
  eraseMyBiometrics,
  getMyBiometricProfile,
  updateBiometricConsent,
  type AttendanceStatus,
  type FaceProfile,
} from "../lib/api";
import {
  detectSingleFaceFrame,
  hasLivenessMotion,
  loadFaceModels,
  type FaceCaptureFrame,
} from "../lib/face-biometrics";
import { captureGpsPosition, haversineMeters, usePwaInstall, type GpsCaptureResult } from "../lib/pwa";
import { useI18n } from "../lib/i18n-data";
import { useNotice } from "../lib/notice";
import { Modal } from "./experience";
import { ModalAlert, StatusBadge } from "./ui/ops-primitives";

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
  const [fallbackMode, setFallbackMode] = useState(false);
  const [fallbackReason, setFallbackReason] = useState("");
  const [submitError, setSubmitError] = useState("");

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
    getMyBiometricProfile()
      .then((p) => {
        if (active) {
          setProfile(p);
          setProfileLoaded(true);
          if (!p.consentGranted || p.status !== "ACTIVE") {
            setFallbackMode(true);
          }
        }
      })
      .catch(() => {
        if (active) {
          setProfileLoaded(true);
          setFallbackMode(true);
        }
      });

    return () => {
      active = false;
      stopCamera();
    };
  }, [open, stopCamera]);

  useEffect(() => {
    if (!open || !profileLoaded || fallbackMode) {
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
          setFallbackMode(true);
        }
      }
    };

    void startScan();

    return () => {
      cancelled = true;
      if (timerId !== undefined) window.clearTimeout(timerId);
      stopCamera();
    };
  }, [open, profileLoaded, fallbackMode, profile?.consentGranted, profile?.status, vi, stopCamera]);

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

  const handleConfirm = async () => {
    setSubmitError("");
    try {
      await onConfirm({
        latitude: gps?.ok ? gps.latitude : undefined,
        longitude: gps?.ok ? gps.longitude : undefined,
        accuracyMeters: gps?.ok ? gps.accuracyMeters : undefined,
        faceEmbedding: !fallbackMode && livenessOk ? latestDescriptor : undefined,
        livenessVerified: !fallbackMode && livenessOk,
        biometricFallbackReason: fallbackMode
          ? (fallbackReason.trim() ||
              (!profile?.consentGranted
                ? "Từ chối sinh trắc học (DSGVO Art. 9)"
                : profile?.status !== "ACTIVE"
                  ? `Hồ sơ khuôn mặt: ${profile?.status ?? "NOT_ENROLLED"}`
                  : cameraError || "Fallback camera"))
          : undefined,
        workLocationId: target?.workLocationId ?? null,
        source: "PWA_MOBILE",
      });
    } catch (e) {
      setSubmitError((e as Error).message);
    }
  };

  return (
    <Modal
      open
      wide
      busy={busy}
      title={
        mode === "CHECK_IN"
          ? (vi ? "Check-in PWA · Khuôn mặt & GPS" : "PWA Check-in · Gesicht & GPS")
          : (vi ? "Check-out PWA · Khuôn mặt & GPS" : "PWA Check-out · Gesicht & GPS")
      }
      description={
        target
          ? `${target.branchName}${target.locationName ? ` · ${target.locationName}` : ""} (Geofence ${radius}m · ${target.mode})`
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
              {vi ? "Xác thực vị trí GPS (Geofencing)" : "GPS-Standortprüfung"}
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

        {/* 2. Face Biometric Verification Panel */}
        <div className="ui-card space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2 font-bold text-xs uppercase tracking-wide" style={{ color: "var(--muted)" }}>
              <Camera size={14} />
              {vi ? "Xác thực khuôn mặt & Liveness (DSGVO Art. 9)" : "Gesichts- & Liveness-Prüfung"}
            </div>
            {profile?.status === "ACTIVE" && profile.consentGranted && (
              <button
                type="button"
                onClick={() => setFallbackMode((v) => !v)}
                className="ui-btn ui-btn-secondary ui-btn-sm"
              >
                {fallbackMode
                  ? (vi ? "Mở lại Camera" : "Kamera nutzen")
                  : (vi ? "Dùng dự phòng (Camera hỏng)" : "Fallback nutzen")}
              </button>
            )}
          </div>

          {!fallbackMode && profile?.status === "ACTIVE" && profile.consentGranted ? (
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
                    {vi ? "Đã xác nhận thực thể sống (Liveness) & 128D Vector" : "Liveness bestätigt & 128D Vektor bereit"}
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
                        ? "Bạn chưa đồng ý hoặc đã thu hồi sinh trắc học (DSGVO Art. 9). Hệ thống ghi nhận công theo chế độ ArbZG chuẩn kèm gắn cờ đối soát."
                        : "Keine Biometrie-Einwilligung vorhanden. Stempelung erfolgt im ArbZG-Fallback.")
                    : profile?.status !== "ACTIVE"
                      ? (vi
                          ? `Hồ sơ khuôn mặt đang ở trạng thái ${profile?.status}. Có thể chấm công dự phòng trong lúc chờ HR/Quản lý kích hoạt.`
                          : `Gesichtsprofil hat Status ${profile?.status}. Fallback-Buchung aktiv.`)
                      : (cameraError || (vi ? "Đang dùng chế độ dự phòng ArbZG (không camera)." : "ArbZG-Fallback ohne Kamera aktiv."))}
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
        </div>
      </div>

      <div className="modal-footer flex-wrap gap-2">
        <button type="button" onClick={onClose} disabled={busy} className="ui-btn ui-btn-secondary">
          {vi ? "Hủy" : "Abbrechen"}
        </button>
        <button
          type="button"
          disabled={busy || isStrictBlocked || (!fallbackMode && profile?.status === "ACTIVE" && !livenessOk)}
          onClick={() => void handleConfirm()}
          className={mode === "CHECK_IN" ? "ui-btn ui-btn-primary" : "ui-btn ui-btn-danger"}
        >
          <ShieldCheck size={15} />
          {busy
            ? (vi ? "Đang gửi..." : "Sendet...")
            : mode === "CHECK_IN"
              ? (vi ? "Xác nhận Check-in" : "Einstempeln bestätigen")
              : (vi ? "Xác nhận Check-out" : "Ausstempeln bestätigen")}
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
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [enrolling, setEnrolling] = useState(false);
  const [enrollProgress, setEnrollProgress] = useState(0);
  const [error, setError] = useState("");

  const stopCam = useCallback(() => {
    if (streamRef.current) {
      streamRef.current.getTracks().forEach((t) => t.stop());
      streamRef.current = null;
    }
  }, []);

  useEffect(() => {
    let active = true;
    getMyBiometricProfile()
      .then((p) => {
        if (active) setProfile(p);
      })
      .catch(() => {})
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
      stopCam();
    };
  }, [stopCam]);

  const handleConsent = async (granted: boolean) => {
    setBusy(true);
    setError("");
    try {
      const updated = await updateBiometricConsent(granted);
      setProfile(updated);
      notify(
        granted
          ? (vi ? "Đã ghi nhận đồng ý sinh trắc học DSGVO Art. 9." : "DSGVO Art. 9 Einwilligung gespeichert.")
          : (vi ? "Đã thu hồi & xóa toàn bộ dữ liệu khuôn mặt (DSGVO Art. 17)." : "Widerrufen & biometrische Daten gelöscht."),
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
            {vi ? "Chấm công Khuôn mặt & Quyền riêng tư DSGVO Art. 9" : "Gesichtserkennung & Datenschutz (DSGVO Art. 9)"}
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
          {profile.status}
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
            {vi ? "Tôi đồng ý sử dụng chấm công khuôn mặt (DSGVO Art. 9)" : "DSGVO Art. 9 Einwilligung erteilen"}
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
    </div>
  );
}
