import { beforeEach, describe, expect, it, vi } from "vitest";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ButtonHTMLAttributes, ReactNode } from "react";
import { ReconciliationView } from "../components/reconciliation";
import { LeaveView } from "../components/leave";
import {
  api,
  getCompensatoryRest,
  getLeaveBalances,
  getLeaveRequests,
  getLeaveTypes,
  getSicknessAbsences,
  resolveAttendanceException,
} from "../lib/api";

vi.mock("../lib/api", async (original) => ({
  ...(await original<typeof import("../lib/api")>()),
  api: vi.fn(),
  resolveAttendanceException: vi.fn(),
  getLeaveTypes: vi.fn(),
  getLeaveBalances: vi.fn(),
  getLeaveRequests: vi.fn(),
  getSicknessAbsences: vi.fn(),
  getCompensatoryRest: vi.fn(),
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

const branch = {
  id: "branch-1",
  version: 0,
  createdAt: "2026-11-01T00:00:00Z",
  code: "STG-01",
  name: "Atelier Stuttgart",
  legalEntityId: "entity-1",
  legalEntityName: "Atelier GmbH",
  address: "Königstraße 1",
  city: "Stuttgart",
  stateCode: "BW",
  timezone: "Europe/Berlin",
  active: true,
  accent: "#0f766e",
};

beforeEach(() => {
  vi.resetAllMocks();
});

describe("Operational workflow guards", () => {
  it("disables direct approval when open exceptions exist and resolves exception from detail modal", async () => {
    vi.mocked(api).mockImplementation(async (path: string) => {
      if (path.startsWith("/reconciliation/kpis")) {
        return {
          totalTimesheets: 1,
          totalWorkedMinutes: 480,
          totalOvertimeMinutes: 0,
          totalLateMinutes: 15,
          openExceptionsCount: 1,
          pendingRequestsCount: 1,
          approvedTimesheetsCount: 0,
        };
      }
      if (path.startsWith("/reconciliation/items")) {
        return [
          {
            timesheetId: 501,
            employeeId: 12,
            employeeName: "Minh Nguyen",
            employeeCode: "E-012",
            positionName: "Service",
            branchId: "branch-1",
            workDate: "2026-04-06",
            plannedStartUtc: "2026-04-06T08:00:00Z",
            plannedEndUtc: "2026-04-06T16:30:00Z",
            plannedBreakMinutes: 30,
            actualStartUtc: "2026-04-06T08:15:00Z",
            actualEndUtc: "2026-04-06T16:30:00Z",
            actualBreakMinutes: 30,
            workedMinutes: 465,
            deltaMinutes: -15,
            lateMinutes: 15,
            earlyDepartureMinutes: 0,
            overtimeMinutes: 0,
            status: "PENDING_APPROVAL",
            hasException: true,
            isLocked: false,
            recalculationRequired: false,
            exceptions: [
              {
                exceptionId: 901,
                timesheetId: 501,
                exceptionType: "LATE_CHECKIN",
                severity: "WARNING",
                descriptionVi: "Đi muộn 15 phút",
                descriptionDe: "15 Min. Verspätung",
                status: "OPEN",
                resolutionNotes: null,
              },
            ],
          },
        ];
      }
      if (path.startsWith("/reconciliation/change-requests")) {
        return [
          {
            requestId: 77,
            timesheetId: 501,
            employeeId: 12,
            employeeName: "Minh Nguyen",
            employeeCode: "E-012",
            currentStartUtc: "2026-04-06T08:15:00Z",
            currentEndUtc: "2026-04-06T16:30:00Z",
            currentBreakMinutes: 30,
            requestedStartUtc: "2026-04-06T08:00:00Z",
            requestedEndUtc: "2026-04-06T18:00:00Z",
            requestedBreakMinutes: 30,
            reason: "Quên quẹt thẻ tăng ca",
            evidenceUrl: null,
            deltaMinutes: 90,
            requiresHrEscalation: true,
            status: "HR_ESCALATED",
            decisionNotes: null,
            decidedByUserId: null,
            decidedAtUtc: null,
            createdAtUtc: "2026-04-06T18:10:00Z",
          },
        ];
      }
      return null;
    });
    vi.mocked(resolveAttendanceException).mockResolvedValue({ success: true, message: "OK" });

    render(
      <ReconciliationView
        branches={[branch]}
        currentUserId="mgr-user"
        selfEmployeeId={99}
        userRoles={["RESTAURANT_MANAGER"]}
      />,
    );

    const approveBtn = await screen.findByRole("button", { name: "Freigeben" });
    expect((approveBtn as HTMLButtonElement).disabled).toBe(true);

    const user = userEvent.setup();
    await user.click(screen.getByRole("button", { name: "Klären (1)" }));

    const noteInput = await screen.findByLabelText("Klärungsnotiz");
    await user.type(noteInput, "Mit Schichtleitung bestätigt");
    await user.click(screen.getByRole("button", { name: "Als geklärt markieren" }));

    await waitFor(() =>
      expect(resolveAttendanceException).toHaveBeenCalledWith(901, "Mit Schichtleitung bestätigt"),
    );

    await user.click(screen.getByRole("button", { name: "Schließen" }));
    await user.click(screen.getByRole("tab", { name: /Korrekturanträge/ }));

    const hrWaitBtn = await screen.findByRole("button", { name: "Wartet auf HR" });
    expect((hrWaitBtn as HTMLButtonElement).disabled).toBe(true);
  });

  it("enforces self-SoD on leave requests and hides sickness tab for review-only managers", async () => {
    vi.mocked(getLeaveTypes).mockResolvedValue([
      { leaveTypeId: 1, leaveCode: "ANNUAL", nameDe: "Erholungsurlaub", nameVi: "Phép năm" },
    ]);
    vi.mocked(getLeaveBalances).mockResolvedValue([]);
    vi.mocked(getLeaveRequests).mockResolvedValue([
      {
        leaveRequestId: 301,
        employeeId: 10,
        employeeName: "Hannah Leitung",
        employeeCode: "E-010",
        leaveTypeId: 1,
        leaveTypeCode: "ANNUAL",
        leaveTypeName: "Erholungsurlaub",
        startDate: "2026-05-10",
        endDate: "2026-05-12",
        requestedDays: 3,
        reason: "Sommerreise",
        status: "PENDING",
        reviewNotes: null,
        reviewedByName: null,
        reviewedAtUtc: null,
        createdAtUtc: "2026-05-01T10:00:00Z",
      },
    ]);
    vi.mocked(getSicknessAbsences).mockResolvedValue([]);
    vi.mocked(getCompensatoryRest).mockResolvedValue([]);

    render(
      <LeaveView canReview={true} canRecord={false} canRequest={false} selfEmployeeId={10} />,
    );

    const expectedYear = new Intl.DateTimeFormat("de-DE", {
      timeZone: "Europe/Berlin",
      year: "numeric",
    }).format(new Date());
    expect(await screen.findByText(`31.03.${expectedYear}`)).toBeTruthy();

    // Sickness tab hidden for review-only manager (DSGVO)
    expect(screen.queryByRole("tab", { name: /Krankmeldungen/ })).toBeNull();

    const user = userEvent.setup();
    await user.click(screen.getByRole("tab", { name: /Anträge & Genehmigungen/ }));

    const approveBtn = await screen.findByRole("button", { name: "Genehmigen" });
    const rejectBtn = screen.getByRole("button", { name: "Ablehnen" });
    expect((approveBtn as HTMLButtonElement).disabled).toBe(true);
    expect((rejectBtn as HTMLButtonElement).disabled).toBe(true);
  });
});
