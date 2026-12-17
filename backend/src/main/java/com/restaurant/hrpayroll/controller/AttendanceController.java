package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.entity.*;
import com.restaurant.hrpayroll.service.*;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({"/api/v1/attendance", "/api/attendance"})
@Transactional(noRollbackFor = ResponseStatusException.class)
public class AttendanceController {

  private final AttendanceService attendanceService;
  private final AuthService auth;
  private final Access access;

  public AttendanceController(AttendanceService attendanceService, AuthService auth, Access access) {
    this.attendanceService = attendanceService;
    this.auth = auth;
    this.access = access;
  }

  @GetMapping("/status")
  public AttendanceService.AttendanceStatusDto getStatus(@RequestParam(required = false) Long employeeId) {
    Long targetEmpId = access.requireSelf(employeeId);
    return attendanceService.getStatus(targetEmpId);
  }

  public record CheckInOutRequest(
    Long employeeId,
    String source,
    String notes,
    String clientRequestId,
    Boolean isOfflineSync,
    Instant clientEventTimeUtc,
    Double latitude,
    Double longitude,
    Double accuracyMeters,
    List<Double> faceEmbedding,
    Boolean livenessVerified,
    String biometricFallbackReason,
    String workLocationId,
    PasskeyService.PasskeyAssertionInput passkeyVerification
  ) {}

  private AttendanceService.PunchVerificationInput toVerification(CheckInOutRequest req) {
    if (req == null) return null;
    return new AttendanceService.PunchVerificationInput(
      req.latitude(),
      req.longitude(),
      req.accuracyMeters(),
      req.faceEmbedding(),
      req.livenessVerified(),
      req.biometricFallbackReason(),
      req.workLocationId(),
      req.passkeyVerification()
    );
  }

  @PostMapping("/check-in")
  public AttendanceTimesheetEntity checkIn(@RequestBody(required = false) CheckInOutRequest req, HttpServletRequest httpReq) {
    Long empId = access.requireSelf(req != null ? req.employeeId() : null);
    String ip = httpReq.getRemoteAddr();
    String device = httpReq.getHeader("User-Agent");
    String src = (req != null && req.source() != null) ? req.source() : "WEB_PORTAL";
    String notes = (req != null) ? req.notes() : null;
    String reqId = req != null ? req.clientRequestId() : null;
    boolean offline = req != null && Boolean.TRUE.equals(req.isOfflineSync());
    Instant clientTs = req != null ? req.clientEventTimeUtc() : null;
    return attendanceService.checkIn(empId, src, ip, device, notes, reqId, offline, clientTs, toVerification(req));
  }

  @PostMapping("/check-out")
  public AttendanceTimesheetEntity checkOut(@RequestBody(required = false) CheckInOutRequest req) {
    Long empId = access.requireSelf(req != null ? req.employeeId() : null);
    String src = (req != null && req.source() != null) ? req.source() : "WEB_PORTAL";
    String notes = (req != null) ? req.notes() : null;
    String reqId = req != null ? req.clientRequestId() : null;
    boolean offline = req != null && Boolean.TRUE.equals(req.isOfflineSync());
    Instant clientTs = req != null ? req.clientEventTimeUtc() : null;
    return attendanceService.checkOut(empId, src, notes, reqId, offline, clientTs, toVerification(req));
  }

  public record BreakRequest(
    Long employeeId,
    String breakType,
    String clientRequestId,
    Boolean isOfflineSync,
    Instant clientEventTimeUtc
  ) {}

  @PostMapping("/breaks/start")
  public BreakRecordEntity startBreak(@RequestBody(required = false) BreakRequest req) {
    Long empId = access.requireSelf(req != null ? req.employeeId() : null);
    String type = (req != null) ? req.breakType() : "STATUTORY_BREAK";
    String reqId = req != null ? req.clientRequestId() : null;
    boolean offline = req != null && Boolean.TRUE.equals(req.isOfflineSync());
    Instant clientTs = req != null ? req.clientEventTimeUtc() : null;
    return attendanceService.startBreak(empId, type, reqId, offline, clientTs);
  }

  @PostMapping("/breaks/end")
  public BreakRecordEntity endBreak(@RequestBody(required = false) BreakRequest req) {
    Long empId = access.requireSelf(req != null ? req.employeeId() : null);
    String reqId = req != null ? req.clientRequestId() : null;
    boolean offline = req != null && Boolean.TRUE.equals(req.isOfflineSync());
    Instant clientTs = req != null ? req.clientEventTimeUtc() : null;
    return attendanceService.endBreak(empId, reqId, offline, clientTs);
  }

  @PostMapping("/scan-missing-checkouts")
  public Map<String, Object> scanMissingCheckouts(@RequestParam String branchId) {
    access.requireScheduleBranch(branchId);
    int flagged = attendanceService.detectMissingCheckOuts(branchId, null);
    return Map.of("success", true, "flaggedCount", flagged);
  }

  @GetMapping("/my-timesheet")
  public List<AttendanceService.TimesheetDto> getMyTimesheet(
    @RequestParam(required = false) Long employeeId,
    @RequestParam(required = false) String fromDate,
    @RequestParam(required = false) String toDate
  ) {
    Long empId = access.requireSelf(employeeId);
    LocalDate from = parseLocalDate(fromDate);
    LocalDate to = parseLocalDate(toDate);
    if (from != null && to != null && to.isBefore(from)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng ngày không hợp lệ.");
    }
    return attendanceService.getMyTimesheets(empId, from, to);
  }

  @GetMapping("/branch-timesheets")
  public List<AttendanceService.TimesheetDto> getBranchTimesheets(
    @RequestParam String branchId,
    @RequestParam(required = false) String fromDate,
    @RequestParam(required = false) String toDate
  ) {
    if (branchId == null || branchId.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu chi nhánh.");
    LocalDate from = parseLocalDate(fromDate);
    LocalDate to = parseLocalDate(toDate);
    if (from != null && to != null && to.isBefore(from)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng ngày không hợp lệ.");
    }
    access.requireScheduleBranch(branchId);
    return attendanceService.getBranchTimesheets(branchId, from, to);
  }

  public record ManualEntryRequest(
    String branchId,
    Long employeeId,
    String workDate,
    String startUtc,
    String endUtc,
    Integer breakMinutes,
    Instant breakStartUtc,
    String reason
  ) {}

  @PostMapping("/manual-entry")
  public AttendanceTimesheetEntity addManualEntry(@RequestBody ManualEntryRequest req) {
    access.require("schedule.write");
    if (req == null || req.branchId() == null || req.branchId().isBlank() || req.employeeId() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu thông tin chi nhánh hoặc nhân viên");
    }
    LocalDate date = req.workDate() != null && !req.workDate().isBlank()
      ? parseLocalDate(req.workDate())
      : LocalDate.now(java.time.ZoneId.of("Europe/Berlin"));
    Instant start = parseInstant(req.startUtc());
    Instant end = parseInstant(req.endUtc());
    access.requireScheduleBranch(req.branchId());
    if (!access.assignedTo(req.employeeId(), req.branchId(), date)) AuthService.forbidden();
    var entry = attendanceService.addManualEntry(
      req.branchId(),
      req.employeeId(),
      date,
      start,
      end,
      req.breakMinutes(),
      req.breakStartUtc(),
      req.reason(),
      access.actorId()
    );
    auth.audit(auth.current(), "ATTENDANCE_MANUAL_ENTRY", entry.timesheetId.toString(), entry.branchId, "");
    return entry;
  }

  private LocalDate parseLocalDate(String value) {
    if (value == null || value.isBlank()) return null;
    try {
      return LocalDate.parse(value.trim());
    } catch (java.time.format.DateTimeParseException ex) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Định dạng ngày không hợp lệ: " + value);
    }
  }

  private Instant parseInstant(String value) {
    if (value == null || value.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu mốc thời gian ISO-8601.");
    }
    try {
      return Instant.parse(value.trim());
    } catch (java.time.format.DateTimeParseException ex) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Định dạng thời gian không hợp lệ: " + value);
    }
  }
}
