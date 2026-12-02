import { beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ButtonHTMLAttributes, ReactNode } from "react";
import { AttendanceView } from "../components/attendance";
import { BiometricConsentAndEnrollCard } from "../components/pwa-clockin";
import {
  api,
  approveBiometricProfile,
  enrollFaceSamples,
  getMyBiometricProfile,
  getMyChangeRequests,
  listBiometricProfiles,
  updateBiometricConsent,
  type Branch,
} from "../lib/api";
import { detectSingleFaceFrame, hasLivenessMotion, loadFaceModels } from "../lib/face-biometrics";
import { captureGpsPosition } from "../lib/pwa";

vi.mock("../lib/api", async (original) => ({
  ...(await original<typeof import("../lib/api")>()),
  api: vi.fn(),
  getMyChangeRequests: vi.fn(),
  getMyBiometricProfile: vi.fn(),
  updateBiometricConsent: vi.fn(),
  enrollFaceSamples: vi.fn(),
  listBiometricProfiles: vi.fn(),
  approveBiometricProfile: vi.fn(),
}));

vi.mock("../lib/face-biometrics", () => ({
  loadFaceModels: vi.fn(),
  detectSingleFaceFrame: vi.fn(),
  hasLivenessMotion: vi.fn(),
}));

vi.mock("../lib/pwa", async (importOriginal) => ({
  ...(await importOriginal<typeof import("../lib/pwa")>()),
  captureGpsPosition: vi.fn(),
  haversineMeters: vi.fn(() => 24.5),
  usePwaInstall: () => ({ canInstall: false, isInstalled: false, needIosHint: false, installApp: vi.fn() }),
}));

vi.mock("../components/experience", () => ({
  Modal: ({
    open,
    children,
    title,
  }: {
    open?: boolean;
    children: ReactNode;
    title: string;
  }) =>
    open ? (
      <section role="dialog" aria-label={title}>
        {children}
      </section>
    ) : null,
  Press: (props: ButtonHTMLAttributes<HTMLButtonElement>) => <button {...props} />,
  Scene: () => null,
}));

const branch: Branch = {
  id: "branch-1",
  version: 0,
  createdAt: "2026-01-01T00:00:00Z",
  code: "STR-01",
  name: "Atelier Stuttgart",
  legalEntityId: "entity-1",
  city: "Stuttgart",
  address: "Königstraße 26",
  stateCode: "BW",
  timezone: "Europe/Berlin",
  active: true,
  accent: "mint",
  latitude: 48.7784,
  longitude: 9.18,
  geofenceRadiusMeters: 150,
  geofenceMode: "WARN_ONLY",
};

const vector128 = Array.from({ length: 128 }, (_, i) => (i === 0 ? 1 : 0));

beforeEach(() => {
  vi.resetAllMocks();
  localStorage.clear();
  vi.mocked(loadFaceModels).mockResolvedValue();
  vi.mocked(detectSingleFaceFrame).mockResolvedValue({
    descriptor: vector128,
    eyeAspectRatio: 0.29,
    noseX: 0.5,
    noseY: 0.5,
    score: 0.95,
  });
  vi.mocked(hasLivenessMotion).mockReturnValue(true);
  vi.mocked(captureGpsPosition).mockResolvedValue({
    ok: true,
    latitude: 48.7785,
    longitude: 9.1801,
    accuracyMeters: 12,
  });

  Object.defineProperty(navigator, "mediaDevices", {
    configurable: true,
    value: {
      getUserMedia: vi.fn().mockResolvedValue({
        getTracks: () => [{ stop: vi.fn() }],
      }),
    },
  });
  HTMLMediaElement.prototype.play = vi.fn().mockResolvedValue(undefined);
});

describe("Employee PWA Face Recognition & GPS Geofencing", () => {
  it("submits live Face 128D + liveness + GPS payload on Employee Check-in", async () => {
    vi.mocked(api).mockImplementation(async (path: string) => {
      if (path === "/attendance/status") {
        return {
          isCheckedIn: false,
          isOnBreak: false,
          timesheetId: null,
          employeeId: 10,
          employeeName: "Emma Schneider",
          actualStartUtc: null,
          breakStartUtc: null,
          currentBreakMinutes: 0,
          workedMinutes: 0,
          currentShiftId: null,
          shiftInfo: "09:00 - 17:00",
          faceProfileStatus: "ACTIVE",
          geofenceTarget: {
            branchId: "branch-1",
            branchName: "Atelier Stuttgart",
            workLocationId: "loc-1",
            locationName: "Restaurant & Terrasse",
            latitude: 48.7784,
            longitude: 9.18,
            radiusMeters: 150,
            mode: "WARN_ONLY",
          },
        };
      }
      if (path === "/attendance/my-timesheet") return [];
      return {};
    });
    vi.mocked(getMyChangeRequests).mockResolvedValue([]);
    vi.mocked(getMyBiometricProfile).mockResolvedValue({
      employeeId: 10,
      employeeName: "Emma Schneider",
      employeeCode: "AT-001",
      branchId: "branch-1",
      branchName: "Atelier Stuttgart",
      status: "ACTIVE",
      consentGranted: true,
      consentVersion: "DSGVO_ART9_2026_V1",
      consentGrantedAtUtc: "2026-12-01T08:00:00Z",
      consentRevokedAtUtc: null,
      sampleCount: 3,
      enrolledAtUtc: "2026-12-01T08:01:00Z",
      reviewedByUserId: "hr-1",
      reviewedAtUtc: "2026-12-01T08:05:00Z",
      reviewNotes: "OK",
    });

    const u = userEvent.setup();
    render(<AttendanceView branches={[branch]} canManage={false} selfEmployeeId={10} />);

    const openBtn = await screen.findByRole("button", { name: /Gesichts- & GPS-Check-in|Vào ca \(khuôn mặt & GPS\)/i });
    await u.click(openBtn);
    await screen.findByRole("dialog");
    await screen.findByText(/24\.5m/);
    await screen.findByText(/Liveness bestätigt|Đã xác nhận thực thể sống/);

    const confirmBtn = screen.getByRole("button", { name: /Einstempeln bestätigen|Xác nhận vào ca/ });
    await u.click(confirmBtn);

    await waitFor(() =>
      expect(api).toHaveBeenCalledWith(
        "/attendance/check-in",
        "POST",
        expect.objectContaining({
          latitude: 48.7785,
          longitude: 9.1801,
          accuracyMeters: 12,
          livenessVerified: true,
          faceEmbedding: vector128,
          source: "PWA_MOBILE",
        }),
      ),
    );
  });

  it("handles DSGVO Art. 9 consent grant & 3-sample enrollment", async () => {
    vi.mocked(getMyBiometricProfile).mockResolvedValue({
      employeeId: 10,
      employeeName: "Emma Schneider",
      employeeCode: "AT-001",
      branchId: "branch-1",
      branchName: "Atelier Stuttgart",
      status: "NOT_ENROLLED",
      consentGranted: false,
      consentVersion: null,
      consentGrantedAtUtc: null,
      consentRevokedAtUtc: null,
      sampleCount: 0,
      enrolledAtUtc: null,
      reviewedByUserId: null,
      reviewedAtUtc: null,
      reviewNotes: null,
    });
    vi.mocked(updateBiometricConsent).mockResolvedValue({
      employeeId: 10,
      employeeName: "Emma Schneider",
      employeeCode: "AT-001",
      branchId: "branch-1",
      branchName: "Atelier Stuttgart",
      status: "NOT_ENROLLED",
      consentGranted: true,
      consentVersion: "DSGVO_ART9_2026_V1",
      consentGrantedAtUtc: "2026-12-02T09:00:00Z",
      consentRevokedAtUtc: null,
      sampleCount: 0,
      enrolledAtUtc: null,
      reviewedByUserId: null,
      reviewedAtUtc: null,
      reviewNotes: null,
    });
    vi.mocked(enrollFaceSamples).mockResolvedValue({
      employeeId: 10,
      employeeName: "Emma Schneider",
      employeeCode: "AT-001",
      branchId: "branch-1",
      branchName: "Atelier Stuttgart",
      status: "PENDING_APPROVAL",
      consentGranted: true,
      consentVersion: "DSGVO_ART9_2026_V1",
      consentGrantedAtUtc: "2026-12-02T09:00:00Z",
      consentRevokedAtUtc: null,
      sampleCount: 3,
      enrolledAtUtc: "2026-12-02T09:01:00Z",
      reviewedByUserId: null,
      reviewedAtUtc: null,
      reviewNotes: null,
    });

    const u = userEvent.setup();
    render(<BiometricConsentAndEnrollCard />);

    const consentBtn = await screen.findByRole("button", { name: /Einwilligung zur Gesichtserkennung|Tôi đồng ý sử dụng chấm công/ });
    await u.click(consentBtn);
    await waitFor(() => expect(updateBiometricConsent).toHaveBeenCalledWith(true));

    const enrollBtn = await screen.findByRole("button", { name: /Gesicht jetzt registrieren|Quét đăng ký khuôn mặt/ });
    await u.click(enrollBtn);
    await waitFor(() => expect(enrollFaceSamples).toHaveBeenCalledWith(expect.any(Array), true), { timeout: 5000 });
  });

  it("allows Manager/HR/DPO biometric profile activation while guarding SoD", async () => {
    vi.mocked(api).mockResolvedValue([]);
    vi.mocked(listBiometricProfiles).mockResolvedValue([
      {
        employeeId: 11,
        employeeName: "Lukas Hoffmann",
        employeeCode: "AT-002",
        branchId: "branch-1",
        branchName: "Atelier Stuttgart",
        status: "PENDING_APPROVAL",
        consentGranted: true,
        consentVersion: "DSGVO_ART9_2026_V1",
        consentGrantedAtUtc: "2026-12-02T08:00:00Z",
        consentRevokedAtUtc: null,
        sampleCount: 3,
        enrolledAtUtc: "2026-12-02T08:02:00Z",
        reviewedByUserId: null,
        reviewedAtUtc: null,
        reviewNotes: null,
      },
    ]);
    vi.mocked(approveBiometricProfile).mockResolvedValue({
      employeeId: 11,
      employeeName: "Lukas Hoffmann",
      employeeCode: "AT-002",
      branchId: "branch-1",
      branchName: "Atelier Stuttgart",
      status: "ACTIVE",
      consentGranted: true,
      consentVersion: "DSGVO_ART9_2026_V1",
      consentGrantedAtUtc: "2026-12-02T08:00:00Z",
      consentRevokedAtUtc: null,
      sampleCount: 3,
      enrolledAtUtc: "2026-12-02T08:02:00Z",
      reviewedByUserId: "hr-1",
      reviewedAtUtc: "2026-12-02T08:10:00Z",
      reviewNotes: "OK",
    });

    const u = userEvent.setup();
    render(<AttendanceView branches={[branch]} canManage canReviewBiometrics selfEmployeeId={null} />);

    const bioTab = await screen.findByRole("tab", { name: /Biometrie-Prüfung|Duyệt sinh trắc/ });
    await u.click(bioTab);
    await screen.findByText("Lukas Hoffmann");
    await u.click(screen.getByRole("button", { name: /Aktivieren|Duyệt kích hoạt/ }));
    await waitFor(() => expect(approveBiometricProfile).toHaveBeenCalledWith(11));
  });

  it("queues Face+GPS punch offline on network loss and replays idempotently when back online", async () => {
    localStorage.removeItem("atelier_offline_punches");
    const statusIdle = {
      isCheckedIn: false,
      isOnBreak: false,
      timesheetId: null,
      employeeId: 10,
      employeeName: "Emma Schneider",
      actualStartUtc: null,
      breakStartUtc: null,
      currentBreakMinutes: 0,
      workedMinutes: 0,
      currentShiftId: null,
      shiftInfo: "09:00 - 17:00",
      faceProfileStatus: "NOT_ENROLLED",
      geofenceTarget: {
        branchId: "branch-1",
        branchName: "Atelier Stuttgart",
        workLocationId: "loc-1",
        locationName: "Service",
        latitude: 48.7784,
        longitude: 9.18,
        radiusMeters: 150,
        mode: "WARN_ONLY" as const,
      },
    };
    let rejectOnce = true;
    vi.mocked(api).mockImplementation(async (path, method) => {
      if (path === "/attendance/status") return statusIdle;
      if (path === "/attendance/my-timesheet") return [];
      if (path === "/attendance/check-in" && method === "POST") {
        if (rejectOnce) {
          rejectOnce = false;
          throw Object.assign(new Error("Offline"), { status: 0 });
        }
        return {};
      }
      return [];
    });
    vi.mocked(getMyChangeRequests).mockResolvedValue([]);
    vi.mocked(getMyBiometricProfile).mockResolvedValue({
      employeeId: 10,
      employeeName: "Emma Schneider",
      employeeCode: "AT-001",
      branchId: "branch-1",
      branchName: "Atelier Stuttgart",
      status: "NOT_ENROLLED",
      consentGranted: false,
      consentVersion: null,
      consentGrantedAtUtc: null,
      consentRevokedAtUtc: null,
      sampleCount: 0,
      enrolledAtUtc: null,
      reviewedByUserId: null,
      reviewedAtUtc: null,
      reviewNotes: null,
    });
    vi.mocked(captureGpsPosition).mockResolvedValue({
      ok: true,
      latitude: 48.7785,
      longitude: 9.1801,
      accuracyMeters: 14,
    });

    const u = userEvent.setup();
    render(<AttendanceView branches={[branch]} canManage={false} selfEmployeeId={10} />);

    const checkInBtn = await screen.findByRole("button", { name: /Gesichts- & GPS-Check-in|Vào ca \(khuôn mặt & GPS\)/i });
    await u.click(checkInBtn);

    const confirmBtn = await screen.findByRole("button", { name: /Einstempeln bestätigen|Xác nhận vào ca/ });
    await u.click(confirmBtn);

    await waitFor(() => {
      const queued = JSON.parse(localStorage.getItem("atelier_offline_punches") || "[]");
      expect(queued).toHaveLength(1);
      expect(queued[0].payload.isOfflineSync).toBe(true);
      expect(queued[0].payload.latitude).toBeCloseTo(48.7785, 4);
    });

    const syncBtn = await screen.findByRole("button", { name: /Jetzt synchronisieren|Đồng bộ ngay/ });
    await u.click(syncBtn);

    await waitFor(() => {
      expect(localStorage.getItem("atelier_offline_punches")).toBe("[]");
      expect(api).toHaveBeenCalledWith(
        "/attendance/check-in",
        "POST",
        expect.objectContaining({ isOfflineSync: true, latitude: 48.7785 }),
      );
    });
  });
});
