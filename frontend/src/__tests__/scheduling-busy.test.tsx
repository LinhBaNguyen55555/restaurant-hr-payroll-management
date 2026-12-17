import { beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import { SchedulingView } from "../components/scheduling";
import {
  api,
  cancelBusySchedule,
  checkEmployeeAvailability,
  createBusySchedule,
  listBranchBusySchedules,
  listClaimRequests,
  listMyBusySchedules,
  listOpenShifts,
  reviewBusySchedule,
  type Branch,
  type EmployeeBusySchedule,
} from "../lib/api";

vi.mock("../lib/api", async (original) => ({
  ...(await original<typeof import("../lib/api")>()),
  api: vi.fn(),
  listOpenShifts: vi.fn(),
  listClaimRequests: vi.fn(),
  listMyBusySchedules: vi.fn(),
  createBusySchedule: vi.fn(),
  updateBusySchedule: vi.fn(),
  cancelBusySchedule: vi.fn(),
  listBranchBusySchedules: vi.fn(),
  reviewBusySchedule: vi.fn(),
  checkEmployeeAvailability: vi.fn(),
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
}));

const branch: Branch = {
  id: "branch-1",
  code: "STR-01",
  name: "Demo Stuttgart Mitte",
  city: "Stuttgart",
  address: "Königstraße 10",
  stateCode: "BW",
  timezone: "Europe/Berlin",
  legalEntityId: "le-1",
  active: true,
  accent: "#1f5c44",
  version: 1,
  createdAt: "2026-01-01T00:00:00Z",
};

const hardSample: EmployeeBusySchedule = {
  busyId: 101,
  employeeId: 11,
  employeeCode: "EMP-11",
  employeeName: "Anna Müller",
  branchNames: "Demo Stuttgart Mitte",
  scheduleKind: "ONE_TIME",
  startDate: "2026-12-21",
  endDate: "2026-12-21",
  dayOfWeek: null,
  isAllDay: false,
  localStartTime: "09:00",
  localEndTime: "15:00",
  priorityLevel: "HARD",
  reason: "Lịch thi đại học",
  status: "ACTIVE",
  reviewStatus: "PENDING_REVIEW",
  reviewedByUserId: null,
  reviewNote: null,
  reviewedAtUtc: null,
  createdAtUtc: "2026-12-17T08:00:00Z",
  updatedAtUtc: "2026-12-17T08:00:00Z",
};

const selfSample: EmployeeBusySchedule = {
  ...hardSample,
  busyId: 102,
  employeeId: 99,
  employeeCode: "MGR-99",
  employeeName: "Tobias Hoffmann",
  priorityLevel: "PREFERRED",
  reason: "Việc gia đình",
};

describe("Scheduling Busy Schedule & Role Constraints UI", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(listOpenShifts).mockResolvedValue([]);
    vi.mocked(listClaimRequests).mockResolvedValue([]);
    vi.mocked(listMyBusySchedules).mockResolvedValue([]);
    vi.mocked(listBranchBusySchedules).mockResolvedValue([]);
    vi.mocked(checkEmployeeAvailability).mockResolvedValue([]);
    vi.mocked(api).mockImplementation(async () => []);
  });

  it("allows an employee to register and inline-cancel their own busy schedule without window.confirm", async () => {
    vi.mocked(listMyBusySchedules).mockResolvedValue([hardSample]);
    vi.mocked(createBusySchedule).mockResolvedValue(hardSample);
    vi.mocked(cancelBusySchedule).mockResolvedValue(undefined);
    const confirmSpy = vi.spyOn(window, "confirm");

    const u = userEvent.setup();
    render(
      <SchedulingView
        branches={[branch]}
        canManage={false}
        selfEmployeeId={11}
        initialDay="2026-12-21"
      />,
    );

    const myBusyTab = await screen.findByRole("tab", { name: /Lịch bận cá nhân|Meine Sperrzeiten/i });
    await u.click(myBusyTab);

    await screen.findByText("Lịch thi đại học");

    // Inline cancel confirm flow (never window.confirm)
    await u.click(screen.getByRole("button", { name: /Hủy lịch|Löschen/i }));
    const confirmBtn = await screen.findByRole("button", { name: /Xác nhận hủy|Bestätigen/i });
    await u.click(confirmBtn);
    await waitFor(() => expect(cancelBusySchedule).toHaveBeenCalledWith(101));
    expect(confirmSpy).not.toHaveBeenCalled();

    // Open modal & submit a new busy registration
    await u.click(screen.getByRole("button", { name: /Đăng ký lịch bận|Sperrzeit eintragen/i }));
    const modal = await screen.findByRole("dialog");
    const textarea = within(modal).getByPlaceholderText(/Lịch học|Vorlesung/i);
    await u.type(textarea, "Lịch khám định kỳ");
    await u.click(within(modal).getByRole("button", { name: /Lưu lịch bận|Sperrzeit speichern/i }));

    await waitFor(() => expect(createBusySchedule).toHaveBeenCalled());
  });

  it("enforces role and SoD guards in Manager teamBusy view and assists shift picking", async () => {
    vi.mocked(listBranchBusySchedules).mockResolvedValue([hardSample, selfSample]);
    vi.mocked(reviewBusySchedule).mockResolvedValue({ ...hardSample, reviewStatus: "ACKNOWLEDGED" });
    vi.mocked(api).mockImplementation(async (path: string) => {
      if (path.startsWith("/workforce/employees")) {
        return [
          {
            employeeId: 11,
            employeeCode: "EMP-11",
            displayName: "Anna Müller",
            positionNameDe: "Service",
          },
          {
            employeeId: 12,
            employeeCode: "EMP-12",
            displayName: "Lukas Hoffmann",
            positionNameDe: "Kitchen",
          },
        ];
      }
      return [];
    });
    vi.mocked(checkEmployeeAvailability).mockResolvedValue([
      {
        employeeId: 12,
        employeeCode: "EMP-12",
        employeeName: "Lukas Hoffmann",
        positionName: "Kitchen",
        availabilityStatus: "AVAILABLE",
        scheduledMinutesInWeek: 480,
        busyConflicts: [],
        lawIssuesVi: [],
        lawIssuesDe: [],
        summaryVi: "Sẵn sàng nhận ca",
        summaryDe: "Verfügbar",
      },
      {
        employeeId: 11,
        employeeCode: "EMP-11",
        employeeName: "Anna Müller",
        positionName: "Service",
        availabilityStatus: "BUSY_HARD",
        scheduledMinutesInWeek: 720,
        busyConflicts: [
          {
            busyId: 101,
            priorityLevel: "HARD",
            scheduleKind: "ONE_TIME",
            reviewStatus: "PENDING_REVIEW",
            conflictDate: "2026-12-21",
            busyStartTime: "09:00",
            busyEndTime: "15:00",
            isAllDay: false,
            reason: "Lịch thi đại học",
          },
        ],
        lawIssuesVi: [],
        lawIssuesDe: [],
        summaryVi: "Bận bắt buộc 09:00–15:00: Lịch thi đại học",
        summaryDe: "Verbindliche Abwesenheit",
      },
    ]);

    const u = userEvent.setup();
    render(
      <SchedulingView
        branches={[branch]}
        canManage
        canSignOffHardBusy={false}
        selfEmployeeId={99}
        initialDay="2026-12-21"
      />,
    );

    const teamBusyTab = await screen.findByRole("tab", { name: /Lịch bận nhân viên|Sperrzeiten Team/i });
    await u.click(teamBusyTab);

    // Self entry must show SoD guard (cannot self-review)
    await screen.findByText(/Không thể tự duyệt|Keine Selbstprüfung/i);

    // Manager without compliance.signoff must see Decline disabled for HARD busy entry
    const annaRow = screen.getByText("Anna Müller").closest("tr") as HTMLElement;
    const declineBtn = within(annaRow).getByRole("button", { name: /Không đáp ứng|Ablehnen/i }) as HTMLButtonElement;
    expect(declineBtn.disabled).toBe(true);

    const ackBtn = within(annaRow).getByRole("button", { name: /Ghi nhận|Bestätigen/i });
    await u.click(ackBtn);
    await waitFor(() => expect(reviewBusySchedule).toHaveBeenCalledWith(101, "ACKNOWLEDGED", undefined));

    // Jump to Add Shift modal -> AvailabilityAdvisor warns on Anna and offers quick pick for Lukas
    await u.click(screen.getByRole("button", { name: /Xếp ca theo độ rảnh|Schicht mit Verfügbarkeit planen/i }));
    const dialog = await screen.findByRole("dialog");
    await within(dialog).findByText(/Bận bắt buộc|Verbindliche Abwesenheit/i);
    const quickPick = within(dialog).getByRole("button", { name: /Lukas Hoffmann/i });
    await u.click(quickPick);

    const empSelect = within(dialog).getByLabelText(/Nhân viên \/ Ca trống|Mitarbeitende Person/i) as HTMLSelectElement;
    expect(empSelect.value).toBe("12");
  });
});
