package com.restaurant.hrpayroll.service;

import com.restaurant.hrpayroll.entity.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class AttendanceService {

  private static final ZoneId BERLIN_ZONE = ZoneId.of("Europe/Berlin");
  private static final DateTimeFormatter BERLIN_TIME = DateTimeFormatter.ofPattern("HH:mm");

  private static String berlinHHmm(Instant utc) {
    return utc.atZone(BERLIN_ZONE).format(BERLIN_TIME);
  }

  @PersistenceContext
  private EntityManager em;

  private final Access access;
  private final ComplianceService complianceService;
  private final BiometricService biometricService;
  private final PasskeyService passkeyService;

  public AttendanceService(
    Access access,
    ComplianceService complianceService,
    BiometricService biometricService,
    PasskeyService passkeyService
  ) {
    this.access = access;
    this.complianceService = complianceService;
    this.biometricService = biometricService;
    this.passkeyService = passkeyService;
  }

  public record GeofenceTargetDto(
    String branchId,
    String branchName,
    String workLocationId,
    String locationName,
    Double latitude,
    Double longitude,
    int radiusMeters,
    String mode
  ) {}

  public record PunchVerificationInput(
    Double latitude,
    Double longitude,
    Double accuracyMeters,
    List<Double> faceEmbedding,
    Boolean livenessVerified,
    String biometricFallbackReason,
    String workLocationId,
    PasskeyService.PasskeyAssertionInput passkeyVerification
  ) {}

  private record GeofenceOutcome(
    Double latitude,
    Double longitude,
    Double accuracyMeters,
    Double distanceMeters,
    String status
  ) {}

  public record AttendanceStatusDto(
    boolean isCheckedIn,
    boolean isOnBreak,
    Long timesheetId,
    Long employeeId,
    String employeeName,
    Instant actualStartUtc,
    Instant breakStartUtc,
    Integer currentBreakMinutes,
    Integer workedMinutes,
    Long currentShiftId,
    String shiftInfo,
    GeofenceTargetDto geofenceTarget,
    String faceProfileStatus
  ) {}

  public record BreakDto(
    Long breakId,
    String breakType,
    Instant startTimeUtc,
    Instant endTimeUtc,
    Integer durationMinutes
  ) {}

  public record AttendanceExceptionDto(
    Long exceptionId,
    Long timesheetId,
    String exceptionType,
    String severity,
    String descriptionVi,
    String descriptionDe,
    String status,
    String resolutionNotes
  ) {}

  public record TimesheetDto(
    Long timesheetId,
    Long employeeId,
    String employeeName,
    String employeeCode,
    String positionName,
    String branchId,
    Long shiftId,
    LocalDate workDate,
    Instant plannedStartUtc,
    Instant plannedEndUtc,
    Integer plannedBreakMinutes,
    Instant actualStartUtc,
    Instant actualEndUtc,
    Integer actualBreakMinutes,
    Integer workedMinutes,
    Integer lateMinutes,
    Integer earlyDepartureMinutes,
    Integer overtimeMinutes,
    String status,
    Boolean hasException,
    Boolean isLocked,
    Double checkinLatitude,
    Double checkinLongitude,
    Double checkinAccuracyMeters,
    Double checkinDistanceMeters,
    String checkinGeofenceStatus,
    String checkinFaceStatus,
    Double checkinFaceScore,
    Boolean checkinLivenessVerified,
    Double checkoutLatitude,
    Double checkoutLongitude,
    Double checkoutAccuracyMeters,
    Double checkoutDistanceMeters,
    String checkoutGeofenceStatus,
    String checkoutFaceStatus,
    Double checkoutFaceScore,
    Boolean checkoutLivenessVerified,
    List<BreakDto> breaks,
    List<AttendanceExceptionDto> exceptions
  ) {}

  public AttendanceStatusDto getStatus(Long employeeId) {
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    if (emp == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ nhân viên");
    }

    List<AttendanceTimesheetEntity> openSheets = em.createQuery(
      "SELECT t FROM AttendanceTimesheetEntity t WHERE t.employeeId = :e AND t.actualStartUtc IS NOT NULL AND t.actualEndUtc IS NULL ORDER BY t.timesheetId DESC",
      AttendanceTimesheetEntity.class
    )
    .setParameter("e", employeeId)
    .setMaxResults(1)
    .getResultList();

    AttendanceTimesheetEntity activeTs = openSheets.isEmpty() ? null : openSheets.get(0);

    boolean isCheckedIn = (activeTs != null);
    boolean isOnBreak = false;
    Instant breakStart = null;
    Integer currentBreakMins = 0;

    if (isCheckedIn) {
      List<BreakRecordEntity> openBreaks = em.createQuery(
        "SELECT b FROM BreakRecordEntity b WHERE b.employeeId = :e AND b.endTimeUtc IS NULL ORDER BY b.breakId DESC",
        BreakRecordEntity.class
      )
      .setParameter("e", employeeId)
      .getResultList();

      if (!openBreaks.isEmpty()) {
        isOnBreak = true;
        breakStart = openBreaks.get(0).startTimeUtc;
        currentBreakMins = (int) Duration.between(breakStart, Instant.now()).toMinutes();
      }
    }

    // Find shift info if any
    String shiftInfo = null;
    Long shiftId = (activeTs != null) ? activeTs.shiftId : null;
    if (shiftId != null) {
      ShiftScheduleEntity s = em.find(ShiftScheduleEntity.class, shiftId);
      if (s != null) {
        shiftInfo = berlinHHmm(s.plannedStartUtc) + " - " + berlinHHmm(s.plannedEndUtc);
      }
    }

    int workedMins = 0;
    if (activeTs != null && activeTs.actualStartUtc != null) {
      long totalSinceStart = Duration.between(activeTs.actualStartUtc, Instant.now()).toMinutes();
      int totalBreaks = (activeTs.actualBreakMinutes != null ? activeTs.actualBreakMinutes : 0) + currentBreakMins;
      workedMins = Math.max(0, (int) totalSinceStart - totalBreaks);
    }

    GeofenceTargetDto target = resolveCurrentTargetForStatus(employeeId, activeTs);
    String faceStatus = biometricService.getMyProfile(employeeId).status();

    return new AttendanceStatusDto(
      isCheckedIn,
      isOnBreak,
      activeTs != null ? activeTs.timesheetId : null,
      emp.employeeId,
      emp.displayName,
      activeTs != null ? activeTs.actualStartUtc : null,
      breakStart,
      currentBreakMins,
      workedMins,
      shiftId,
      shiftInfo,
      target,
      faceStatus
    );
  }

  public AttendanceTimesheetEntity checkIn(Long employeeId, String source, String ipAddress, String deviceInfo, String notes) {
    return checkIn(employeeId, source, ipAddress, deviceInfo, notes, null, false, null, null);
  }

  public AttendanceTimesheetEntity checkIn(
    Long employeeId,
    String source,
    String ipAddress,
    String deviceInfo,
    String notes,
    String clientRequestId,
    Boolean isOfflineSync,
    Instant clientEventTimeUtc
  ) {
    return checkIn(employeeId, source, ipAddress, deviceInfo, notes, clientRequestId, isOfflineSync, clientEventTimeUtc, null);
  }

  public AttendanceTimesheetEntity checkIn(
    Long employeeId,
    String source,
    String ipAddress,
    String deviceInfo,
    String notes,
    String clientRequestId,
    Boolean isOfflineSync,
    Instant clientEventTimeUtc,
    PunchVerificationInput verification
  ) {
    if (clientRequestId != null && !clientRequestId.isBlank()) {
      AttendanceIdempotencyEntity existing = em.find(AttendanceIdempotencyEntity.class, clientRequestId.trim());
      if (existing != null) {
        if (!existing.employeeId.equals(employeeId) || !"CHECK_IN".equals(existing.actionType)) {
          throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã yêu cầu chống trùng không khớp phiên chấm công.");
        }
        AttendanceTimesheetEntity replay = em.find(AttendanceTimesheetEntity.class, existing.targetId);
        if (replay != null) return replay;
      }
    }

    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    if (emp == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhân viên ID #" + employeeId);
    }

    Instant serverNow = Instant.now();
    boolean offline = Boolean.TRUE.equals(isOfflineSync);
    Instant eventTime = resolveEventTimestamp(serverNow, offline, clientEventTimeUtc);
    LocalDate today = eventTime.atZone(BERLIN_ZONE).toLocalDate();
    if (!"ACTIVE".equalsIgnoreCase(emp.employmentStatus)
      || (emp.hireDate != null && today.isBefore(emp.hireDate))
      || (emp.terminationDate != null && today.isAfter(emp.terminationDate))) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhân viên không ở trạng thái đang làm việc hợp lệ để chấm công.");
    }

    // Check if already checked in and hasn't checked out
    List<AttendanceTimesheetEntity> activeList = em.createQuery(
      "SELECT t FROM AttendanceTimesheetEntity t WHERE t.employeeId = :e AND t.actualStartUtc IS NOT NULL AND t.actualEndUtc IS NULL",
      AttendanceTimesheetEntity.class
    )
    .setParameter("e", employeeId)
    .getResultList();

    if (!activeList.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bạn đang trong ca làm việc, vui lòng Check-out trước!");
    }

    // Try to match an unworked scheduled shift for today within +/- 3 hours
    Instant searchStart = eventTime.minus(Duration.ofHours(3));
    Instant searchEnd = eventTime.plus(Duration.ofHours(3));

    List<ShiftScheduleEntity> shifts = em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND s.plannedStartUtc BETWEEN :start AND :end AND s.status = 'PUBLISHED' "
      + "AND NOT EXISTS (SELECT t2 FROM AttendanceTimesheetEntity t2 WHERE t2.shiftId = s.shiftId) ORDER BY s.plannedStartUtc ASC",
      ShiftScheduleEntity.class
    )
    .setParameter("e", employeeId)
    .setParameter("start", searchStart)
    .setParameter("end", searchEnd)
    .getResultList();

    ShiftScheduleEntity matchedShift = shifts.isEmpty() ? null : shifts.get(0);
    var assignments = access.assignments(employeeId, today);
    String targetBranchId = matchedShift != null ? matchedShift.branchId : assignments.stream()
      .map(a -> a.branchId).distinct().reduce((first, second) -> {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Cần có ca đã công bố khi làm việc tại nhiều chi nhánh.");
      }).orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Chưa có phân công chi nhánh hiệu lực."));
    String targetLocId = matchedShift != null && matchedShift.workLocationId != null
      ? matchedShift.workLocationId
      : (verification != null && verification.workLocationId() != null && !verification.workLocationId().isBlank()
          ? verification.workLocationId()
          : assignments.stream().filter(a -> targetBranchId.equals(a.branchId) && a.workLocationId != null)
              .map(a -> a.workLocationId).findFirst().orElse(null));
    LocalDate effectiveWorkDate = matchedShift == null ? today : matchedShift.plannedStartUtc.atZone(BERLIN_ZONE).toLocalDate();

    Long lockedCount = em.createQuery(
      "SELECT COUNT(t) FROM AttendanceTimesheetEntity t WHERE t.branchId = :b AND t.workDate >= :d AND t.isLocked = TRUE",
      Long.class
    ).setParameter("b", targetBranchId).setParameter("d", effectiveWorkDate).getSingleResult();
    if (lockedCount > 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Kỳ công đến ngày này đã được chốt khóa, không thể Check-in.");
    }

    GeofenceOutcome geo = evaluateGeofence(targetBranchId, targetLocId, verification, offline);
    BiometricService.FaceMatchOutcome face = verifyBiometricsForPunch(employeeId, verification);

    // 1. Record immutable raw event
    AttendanceEventEntity event = new AttendanceEventEntity();
    event.employeeId = employeeId;
    event.shiftId = matchedShift != null ? matchedShift.shiftId : null;
    event.eventType = "CHECK_IN";
    event.eventTimeUtc = eventTime;
    event.source = source != null ? source : "WEB_PORTAL";
    event.ipAddress = ipAddress;
    event.deviceInfo = deviceInfo;
    event.isOfflineSync = offline;
    event.clientRequestId = clientRequestId != null && !clientRequestId.isBlank() ? clientRequestId.trim() : null;
    event.clientEventTimeUtc = clientEventTimeUtc;
    event.serverReceivedAtUtc = serverNow;
    event.notes = notes != null && notes.length() > 500 ? notes.substring(0, 500) : notes;
    applyEventVerification(event, geo, face, verification);
    em.persist(event);

    // 2. Create or initialize timesheet
    AttendanceTimesheetEntity ts = new AttendanceTimesheetEntity();
    ts.employeeId = employeeId;
    ts.branchId = targetBranchId;
    ts.workLocationId = targetLocId;
    ts.shiftId = matchedShift != null ? matchedShift.shiftId : null;
    ts.workDate = effectiveWorkDate;
    ts.actualStartUtc = eventTime;
    ts.status = "OPEN";
    ts.checkinLatitude = geo.latitude();
    ts.checkinLongitude = geo.longitude();
    ts.checkinAccuracyMeters = geo.accuracyMeters();
    ts.checkinDistanceMeters = geo.distanceMeters();
    ts.checkinGeofenceStatus = geo.status();
    ts.checkinFaceStatus = face.status();
    ts.checkinFaceScore = face.score();
    ts.checkinLivenessVerified = face.livenessVerified();
    em.persist(ts);
    em.flush();

    recordVerificationExceptions(ts, employeeId, "Check-in", geo, face, verification);

    if (offline && Math.abs(Duration.between(eventTime, serverNow).toMinutes()) > 5) {
      ts.hasException = true;
      long drift = Math.abs(Duration.between(eventTime, serverNow).toMinutes());
      createException(ts, employeeId, "OFFLINE_SYNC", "WARNING",
        "Check-in đồng bộ khi mất mạng (chênh lệch " + drift + " phút so với giờ máy chủ)",
        "Offline-Check-in synchronisiert (Abweichung " + drift + " Min. zur Serverzeit)");
    }

    if (matchedShift != null) {
      ts.plannedStartUtc = matchedShift.plannedStartUtc;
      ts.plannedEndUtc = matchedShift.plannedEndUtc;
      ts.plannedBreakMinutes = matchedShift.plannedBreakMinutes != null ? matchedShift.plannedBreakMinutes : 30;

      if (eventTime.isAfter(matchedShift.plannedStartUtc)) {
        long late = Duration.between(matchedShift.plannedStartUtc, eventTime).toMinutes();
        ts.lateMinutes = (int) late;
        if (late > 15) {
          ts.hasException = true;
          createException(ts, employeeId, "LATE_ARRIVAL", "WARNING",
            "Đi muộn " + late + " phút so với ca phân công (" + berlinHHmm(matchedShift.plannedStartUtc) + ")",
            "Verspätung von " + late + " Minuten gegenüber Dienstplan");
        }
      }
    } else {
      ts.hasException = true;
      createException(ts, employeeId, "UNSCHEDULED_WORK", "INFO",
        "Chấm công vào ca ngoài lịch xếp trước",
        "Einsatz ohne vorherige Dienstplanung");
    }

    saveIdempotency(clientRequestId, employeeId, "CHECK_IN", ts.timesheetId);
    return ts;
  }

  public AttendanceTimesheetEntity checkOut(Long employeeId, String source, String notes) {
    return checkOut(employeeId, source, notes, null, false, null, null);
  }

  public AttendanceTimesheetEntity checkOut(
    Long employeeId,
    String source,
    String notes,
    String clientRequestId,
    Boolean isOfflineSync,
    Instant clientEventTimeUtc
  ) {
    return checkOut(employeeId, source, notes, clientRequestId, isOfflineSync, clientEventTimeUtc, null);
  }

  public AttendanceTimesheetEntity checkOut(
    Long employeeId,
    String source,
    String notes,
    String clientRequestId,
    Boolean isOfflineSync,
    Instant clientEventTimeUtc,
    PunchVerificationInput verification
  ) {
    if (clientRequestId != null && !clientRequestId.isBlank()) {
      AttendanceIdempotencyEntity existing = em.find(AttendanceIdempotencyEntity.class, clientRequestId.trim());
      if (existing != null) {
        if (!existing.employeeId.equals(employeeId) || !"CHECK_OUT".equals(existing.actionType)) {
          throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã yêu cầu chống trùng không khớp.");
        }
        AttendanceTimesheetEntity replay = em.find(AttendanceTimesheetEntity.class, existing.targetId);
        if (replay != null) return replay;
      }
    }

    em.find(EmployeeEntity.class, employeeId, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    Instant serverNow = Instant.now();
    boolean offline = Boolean.TRUE.equals(isOfflineSync);
    Instant eventTime = resolveEventTimestamp(serverNow, offline, clientEventTimeUtc);

    List<AttendanceTimesheetEntity> activeList = em.createQuery(
      "SELECT t FROM AttendanceTimesheetEntity t WHERE t.employeeId = :e AND t.actualStartUtc IS NOT NULL AND t.actualEndUtc IS NULL ORDER BY t.timesheetId DESC",
      AttendanceTimesheetEntity.class
    )
    .setParameter("e", employeeId)
    .getResultList();

    if (activeList.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bạn chưa thực hiện Check-in ca làm việc!");
    }

    AttendanceTimesheetEntity ts = activeList.get(0);
    if (!eventTime.isAfter(ts.actualStartUtc)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giờ Check-out không thể trước hoặc bằng giờ Check-in.");
    }

    // Close any running break
    List<BreakRecordEntity> openBreaks = em.createQuery(
      "SELECT b FROM BreakRecordEntity b WHERE b.employeeId = :e AND b.endTimeUtc IS NULL",
      BreakRecordEntity.class
    )
    .setParameter("e", employeeId)
    .getResultList();

    for (BreakRecordEntity b : openBreaks) {
      b.endTimeUtc = eventTime.isAfter(b.startTimeUtc) ? eventTime : b.startTimeUtc;
      b.durationMinutes = (int) Duration.between(b.startTimeUtc, b.endTimeUtc).toMinutes();
      ts.actualBreakMinutes = (ts.actualBreakMinutes != null ? ts.actualBreakMinutes : 0) + b.durationMinutes;
    }

    GeofenceOutcome geo = evaluateGeofence(ts.branchId, ts.workLocationId, verification, offline);
    BiometricService.FaceMatchOutcome face = verifyBiometricsForPunch(employeeId, verification);

    // 1. Record immutable raw event
    AttendanceEventEntity event = new AttendanceEventEntity();
    event.employeeId = employeeId;
    event.shiftId = ts.shiftId;
    event.eventType = "CHECK_OUT";
    event.eventTimeUtc = eventTime;
    event.source = source != null ? source : "WEB_PORTAL";
    event.isOfflineSync = offline;
    event.clientRequestId = clientRequestId != null && !clientRequestId.isBlank() ? clientRequestId.trim() : null;
    event.clientEventTimeUtc = clientEventTimeUtc;
    event.serverReceivedAtUtc = serverNow;
    event.notes = notes;
    applyEventVerification(event, geo, face, verification);
    em.persist(event);

    // 2. Complete timesheet
    ts.actualEndUtc = eventTime;
    ts.checkoutLatitude = geo.latitude();
    ts.checkoutLongitude = geo.longitude();
    ts.checkoutAccuracyMeters = geo.accuracyMeters();
    ts.checkoutDistanceMeters = geo.distanceMeters();
    ts.checkoutGeofenceStatus = geo.status();
    ts.checkoutFaceStatus = face.status();
    ts.checkoutFaceScore = face.score();
    ts.checkoutLivenessVerified = face.livenessVerified();
    long totalMinutes = Duration.between(ts.actualStartUtc, eventTime).toMinutes();
    int breakMins = ts.actualBreakMinutes != null ? ts.actualBreakMinutes : 0;
    int workedMins = Math.max(0, (int) totalMinutes - breakMins);
    ts.workedMinutes = workedMins;

    recordVerificationExceptions(ts, employeeId, "Check-out", geo, face, verification);

    if (offline && Math.abs(Duration.between(eventTime, serverNow).toMinutes()) > 5) {
      ts.hasException = true;
      long drift = Math.abs(Duration.between(eventTime, serverNow).toMinutes());
      createException(ts, employeeId, "OFFLINE_SYNC", "WARNING",
        "Check-out đồng bộ khi mất mạng (chênh lệch " + drift + " phút so với giờ máy chủ)",
        "Offline-Check-out synchronisiert (Abweichung " + drift + " Min. zur Serverzeit)");
    }

    // Check Early Departure / Overtime against planned shift
    if (ts.plannedEndUtc != null) {
      if (eventTime.isBefore(ts.plannedEndUtc)) {
        long early = Duration.between(eventTime, ts.plannedEndUtc).toMinutes();
        ts.earlyDepartureMinutes = (int) early;
        if (early > 15) {
          ts.hasException = true;
          createException(ts, employeeId, "EARLY_DEPARTURE", "WARNING",
            "Rời ca sớm " + early + " phút so với ca kế hoạch (" + berlinHHmm(ts.plannedEndUtc) + ")",
            "Vorzeitiges Verlassen der Schicht um " + early + " Minuten");
        }
      } else {
        long ot = Duration.between(ts.plannedEndUtc, eventTime).toMinutes();
        ts.overtimeMinutes = (int) ot;
      }
    }

    applyArbZgChecks(ts, employeeId, workedMins, breakMins);

    ts.status = "PENDING_APPROVAL";
    ts.updatedAtUtc = serverNow;
    saveIdempotency(clientRequestId, employeeId, "CHECK_OUT", ts.timesheetId);
    complianceService.syncBranchCompliance(ts.branchId, ts.workDate.minusDays(1), ts.workDate);
    return ts;
  }

  private void applyArbZgChecks(AttendanceTimesheetEntity ts, Long employeeId, int workedMins, int breakMins) {
    // Check ArbZG §4 - Break compliance
    if (workedMins > 360 && workedMins <= 540 && breakMins < 30) { // > 6h must have >= 30m
      ts.hasException = true;
      createException(ts, employeeId, "INSUFFICIENT_BREAK", "WARNING",
        "Vi phạm ArbZG §4: Ca làm việc trên 6 giờ phải nghỉ tối thiểu 30 phút (thực tế nghỉ " + breakMins + " phút)",
        "Verstoß ArbZG §4: Bei mehr als 6 Stunden Arbeit mindestens 30 Minuten Ruhepause erforderlich");
    }
    if (workedMins > 540 && breakMins < 45) { // > 9h must have >= 45m
      ts.hasException = true;
      createException(ts, employeeId, "INSUFFICIENT_BREAK", "WARNING",
        "Vi phạm ArbZG §4: Ca làm việc trên 9 giờ phải nghỉ tối thiểu 45 phút (thực tế nghỉ " + breakMins + " phút)",
        "Verstoß ArbZG §4: Bei mehr als 9 Stunden Arbeit mindestens 45 Minuten Ruhepause erforderlich");
    }

    // Check ArbZG §3 - Max 10h per day
    if (workedMins > 600) { // 10h
      ts.hasException = true;
      createException(ts, employeeId, "EXCESSIVE_WORK_HOURS", "CRITICAL",
        "Vi phạm ArbZG §3: Tổng giờ làm việc thực tế " + (workedMins / 60.0) + "h vượt quá giới hạn 10 giờ/ngày",
        "Kritischer Verstoß ArbZG §3: Arbeitszeit übersteigt 10 Stunden pro Tag");
    }
  }

  public BreakRecordEntity startBreak(Long employeeId, String breakType) {
    return startBreak(employeeId, breakType, null, false, null);
  }

  public BreakRecordEntity startBreak(
    Long employeeId,
    String breakType,
    String clientRequestId,
    Boolean isOfflineSync,
    Instant clientEventTimeUtc
  ) {
    if (clientRequestId != null && !clientRequestId.isBlank()) {
      AttendanceIdempotencyEntity existing = em.find(AttendanceIdempotencyEntity.class, clientRequestId.trim());
      if (existing != null) {
        if (!existing.employeeId.equals(employeeId) || !"BREAK_START".equals(existing.actionType)) {
          throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã yêu cầu chống trùng không khớp.");
        }
        BreakRecordEntity replay = em.find(BreakRecordEntity.class, existing.targetId);
        if (replay != null) return replay;
      }
    }

    em.find(EmployeeEntity.class, employeeId, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    Instant now = resolveEventTimestamp(Instant.now(), Boolean.TRUE.equals(isOfflineSync), clientEventTimeUtc);

    List<AttendanceTimesheetEntity> activeList = em.createQuery(
      "SELECT t FROM AttendanceTimesheetEntity t WHERE t.employeeId = :e AND t.actualStartUtc IS NOT NULL AND t.actualEndUtc IS NULL",
      AttendanceTimesheetEntity.class
    )
    .setParameter("e", employeeId)
    .getResultList();

    if (activeList.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bạn phải Check-in vào ca trước khi bấm nghỉ giải lao!");
    }

    List<BreakRecordEntity> openBreaks = em.createQuery(
      "SELECT b FROM BreakRecordEntity b WHERE b.employeeId = :e AND b.endTimeUtc IS NULL",
      BreakRecordEntity.class
    )
    .setParameter("e", employeeId)
    .getResultList();

    if (!openBreaks.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bạn đang trong thời gian nghỉ giải lao rồi!");
    }

    AttendanceTimesheetEntity ts = activeList.get(0);

    BreakRecordEntity br = new BreakRecordEntity();
    br.employeeId = employeeId;
    br.shiftId = ts.shiftId;
    br.breakType = (breakType != null && !breakType.isBlank()) ? breakType : "STATUTORY_BREAK";
    br.startTimeUtc = now;
    em.persist(br);
    em.flush();
    saveIdempotency(clientRequestId, employeeId, "BREAK_START", br.breakId);
    return br;
  }

  public BreakRecordEntity endBreak(Long employeeId) {
    return endBreak(employeeId, null, false, null);
  }

  public BreakRecordEntity endBreak(
    Long employeeId,
    String clientRequestId,
    Boolean isOfflineSync,
    Instant clientEventTimeUtc
  ) {
    if (clientRequestId != null && !clientRequestId.isBlank()) {
      AttendanceIdempotencyEntity existing = em.find(AttendanceIdempotencyEntity.class, clientRequestId.trim());
      if (existing != null) {
        if (!existing.employeeId.equals(employeeId) || !"BREAK_END".equals(existing.actionType)) {
          throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã yêu cầu chống trùng không khớp.");
        }
        BreakRecordEntity replay = em.find(BreakRecordEntity.class, existing.targetId);
        if (replay != null) return replay;
      }
    }

    em.find(EmployeeEntity.class, employeeId, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    Instant now = resolveEventTimestamp(Instant.now(), Boolean.TRUE.equals(isOfflineSync), clientEventTimeUtc);

    List<BreakRecordEntity> openBreaks = em.createQuery(
      "SELECT b FROM BreakRecordEntity b WHERE b.employeeId = :e AND b.endTimeUtc IS NULL",
      BreakRecordEntity.class
    )
    .setParameter("e", employeeId)
    .getResultList();

    if (openBreaks.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không có phiên nghỉ giải lao nào đang diễn ra!");
    }

    BreakRecordEntity br = openBreaks.get(0);
    if (now.isBefore(br.startTimeUtc)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giờ kết thúc nghỉ không thể trước giờ bắt đầu.");
    }
    br.endTimeUtc = now;
    int mins = (int) Duration.between(br.startTimeUtc, now).toMinutes();
    br.durationMinutes = Math.max(0, mins);

    // Update timesheet
    List<AttendanceTimesheetEntity> activeList = em.createQuery(
      "SELECT t FROM AttendanceTimesheetEntity t WHERE t.employeeId = :e AND t.actualStartUtc IS NOT NULL AND t.actualEndUtc IS NULL",
      AttendanceTimesheetEntity.class
    )
    .setParameter("e", employeeId)
    .getResultList();

    if (!activeList.isEmpty()) {
      AttendanceTimesheetEntity ts = activeList.get(0);
      ts.actualBreakMinutes = (ts.actualBreakMinutes != null ? ts.actualBreakMinutes : 0) + br.durationMinutes;
      ts.updatedAtUtc = Instant.now();
    }

    saveIdempotency(clientRequestId, employeeId, "BREAK_END", br.breakId);
    return br;
  }

  public List<TimesheetDto> getMyTimesheets(Long employeeId, LocalDate from, LocalDate to) {
    detectMissingCheckOuts(null, employeeId);
    LocalDate start = (from != null) ? from : LocalDate.now(BERLIN_ZONE).minusDays(30);
    LocalDate end = (to != null) ? to : LocalDate.now(BERLIN_ZONE).plusDays(1);

    List<AttendanceTimesheetEntity> list = em.createQuery(
      "SELECT t FROM AttendanceTimesheetEntity t WHERE t.employeeId = :e AND t.workDate BETWEEN :s AND :eDate ORDER BY t.workDate DESC, t.timesheetId DESC",
      AttendanceTimesheetEntity.class
    )
    .setParameter("e", employeeId)
    .setParameter("s", start)
    .setParameter("eDate", end)
    .getResultList();

    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    String empName = emp != null ? emp.displayName : "Nhân viên #" + employeeId;
    String empCode = emp != null ? emp.employeeCode : "E-";
    String posName = null;

    return list.stream().map(t -> toDto(t, empName, empCode, posName)).toList();
  }

  public List<TimesheetDto> getBranchTimesheets(String branchId, LocalDate from, LocalDate to) {
    detectMissingCheckOuts(branchId, null);
    LocalDate start = (from != null) ? from : LocalDate.now(BERLIN_ZONE).minusDays(7);
    LocalDate end = (to != null) ? to : LocalDate.now(BERLIN_ZONE).plusDays(1);

    List<AttendanceTimesheetEntity> list = em.createQuery(
      "SELECT t FROM AttendanceTimesheetEntity t WHERE t.branchId = :b AND t.workDate BETWEEN :s AND :eDate ORDER BY t.workDate DESC, t.actualStartUtc DESC",
      AttendanceTimesheetEntity.class
    )
    .setParameter("b", branchId)
    .setParameter("s", start)
    .setParameter("eDate", end)
    .getResultList();

    Map<Long, EmployeeEntity> empMap = new HashMap<>();
    return list.stream().map(t -> {
      EmployeeEntity emp = empMap.computeIfAbsent(t.employeeId, id -> em.find(EmployeeEntity.class, id));
      String name = emp != null ? emp.displayName : "Nhân viên #" + t.employeeId;
      String code = emp != null ? emp.employeeCode : "E-";
      String pos = access.positionName(t.employeeId, t.branchId, t.workDate);
      return toDto(t, name, code, pos);
    }).toList();
  }

  public AttendanceTimesheetEntity addManualEntry(
    String branchId,
    Long employeeId,
    LocalDate workDate,
    Instant startUtc,
    Instant endUtc,
    Integer breakMinutes,
    Instant breakStartUtc,
    String reason,
    String authorUserId
  ) {
    if (reason == null || reason.trim().length() < 5) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bắt buộc phải nhập lý do bổ sung giờ công hợp lệ (tối thiểu 5 ký tự)!");
    }
    if (startUtc == null || endUtc == null || !endUtc.isAfter(startUtc)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thời gian bắt đầu và kết thúc không hợp lệ!");
    }

    int breakMins = breakMinutes == null ? 0 : breakMinutes;
    long totalMins = Duration.between(startUtc, endUtc).toMinutes();
    LocalDate effectiveWorkDate = (workDate != null) ? workDate : startUtc.atZone(BERLIN_ZONE).toLocalDate();
    if (breakMins < 0 || breakMins >= totalMins || totalMins > 24 * 60
      || !startUtc.atZone(BERLIN_ZONE).toLocalDate().equals(effectiveWorkDate)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày làm việc hoặc thời lượng nghỉ không hợp lệ.");
    }
    Long lockedPeriod = em.createQuery(
      "SELECT COUNT(t) FROM AttendanceTimesheetEntity t WHERE t.branchId = :b AND t.workDate >= :d AND t.isLocked = TRUE",
      Long.class
    ).setParameter("b", branchId).setParameter("d", effectiveWorkDate).getSingleResult();
    if (lockedPeriod > 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Kỳ công đến ngày này đã được chốt khóa, không thể bổ sung thủ công!");
    }
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    if (emp == null || !"ACTIVE".equalsIgnoreCase(emp.employmentStatus)
      || (emp.hireDate != null && effectiveWorkDate.isBefore(emp.hireDate))
      || (emp.terminationDate != null && effectiveWorkDate.isAfter(emp.terminationDate))) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhân viên không hợp lệ hoặc không làm việc tại ngày đã chọn.");
    }
    Long overlap = em.createQuery("""
      select count(t) from AttendanceTimesheetEntity t where t.employeeId=:employee
      and t.actualStartUtc<:end and (t.actualEndUtc is null or t.actualEndUtc>:start)
      """, Long.class).setParameter("employee", employeeId).setParameter("start", startUtc)
      .setParameter("end", endUtc).getSingleResult();
    if (overlap > 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Khoảng giờ đã có bảng công.");
    Instant breakEndUtc = breakStartUtc == null ? null : breakStartUtc.plus(Duration.ofMinutes(breakMins));
    if (breakStartUtc != null && (breakMins == 0 || breakStartUtc.isBefore(startUtc) || breakEndUtc.isAfter(endUtc)))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng nghỉ phải nằm trong giờ làm việc.");
    int workedMins = (int) totalMins - breakMins;

    List<ShiftScheduleEntity> plannedShifts = em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND s.branchId = :b AND s.status = 'PUBLISHED' "
      + "AND s.plannedStartUtc BETWEEN :wStart AND :wEnd "
      + "AND NOT EXISTS (SELECT t2 FROM AttendanceTimesheetEntity t2 WHERE t2.shiftId = s.shiftId) ORDER BY s.plannedStartUtc ASC",
      ShiftScheduleEntity.class
    )
    .setParameter("e", employeeId)
    .setParameter("b", branchId)
    .setParameter("wStart", startUtc.minus(Duration.ofHours(3)))
    .setParameter("wEnd", startUtc.plus(Duration.ofHours(3)))
    .getResultList();
    ShiftScheduleEntity matchedShift = plannedShifts.isEmpty() ? null : plannedShifts.get(0);

    AttendanceTimesheetEntity ts = new AttendanceTimesheetEntity();
    ts.employeeId = employeeId;
    ts.branchId = branchId;
    ts.workLocationId = matchedShift != null && matchedShift.workLocationId != null
      ? matchedShift.workLocationId
      : access.assignments(employeeId, effectiveWorkDate).stream()
          .filter(a -> branchId.equals(a.branchId) && a.workLocationId != null)
          .map(a -> a.workLocationId).findFirst().orElse(null);
    ts.workDate = effectiveWorkDate;
    if (matchedShift != null) {
      ts.shiftId = matchedShift.shiftId;
      ts.plannedStartUtc = matchedShift.plannedStartUtc;
      ts.plannedEndUtc = matchedShift.plannedEndUtc;
      ts.plannedBreakMinutes = matchedShift.plannedBreakMinutes != null ? matchedShift.plannedBreakMinutes : 0;
      if (startUtc.isAfter(matchedShift.plannedStartUtc)) {
        ts.lateMinutes = (int) Duration.between(matchedShift.plannedStartUtc, startUtc).toMinutes();
      }
      if (endUtc.isBefore(matchedShift.plannedEndUtc)) {
        ts.earlyDepartureMinutes = (int) Duration.between(endUtc, matchedShift.plannedEndUtc).toMinutes();
      } else if (endUtc.isAfter(matchedShift.plannedEndUtc)) {
        ts.overtimeMinutes = (int) Duration.between(matchedShift.plannedEndUtc, endUtc).toMinutes();
      }
    }
    ts.actualStartUtc = startUtc;
    ts.actualEndUtc = endUtc;
    ts.actualBreakMinutes = breakMins;
    ts.workedMinutes = workedMins;
    ts.status = "PENDING_APPROVAL";
    ts.hasException = false;
    em.persist(ts);
    em.flush();
    applyArbZgChecks(ts, employeeId, workedMins, breakMins);

    if (breakStartUtc != null) {
      var pause = new BreakRecordEntity();
      pause.employeeId = employeeId;
      pause.shiftId = ts.shiftId;
      pause.breakType = "MANUAL_BREAK";
      pause.startTimeUtc = breakStartUtc;
      pause.endTimeUtc = breakEndUtc;
      pause.durationMinutes = breakMins;
      em.persist(pause);
    } else if (breakMins > 0) {
      long offsetSeconds = Math.max(0L, (totalMins - breakMins) * 30L);
      var pause = new BreakRecordEntity();
      pause.employeeId = employeeId;
      pause.shiftId = ts.shiftId;
      pause.breakType = "MANUAL_BREAK";
      pause.startTimeUtc = startUtc.plusSeconds(offsetSeconds);
      pause.endTimeUtc = pause.startTimeUtc.plus(Duration.ofMinutes(breakMins));
      pause.durationMinutes = breakMins;
      em.persist(pause);
    }

    // Save adjustment log
    AttendanceAdjustmentEntity adj = new AttendanceAdjustmentEntity();
    adj.timesheetId = ts.timesheetId;
    adj.adjustedByUserId = authorUserId;
    adj.newStartUtc = startUtc;
    adj.newEndUtc = endUtc;
    adj.newBreakMinutes = breakMins;
    String adjReason = "Bổ sung thủ công: " + reason.trim();
    adj.reason = adjReason.length() > 500 ? adjReason.substring(0, 500) : adjReason;
    em.persist(adj);
    complianceService.syncBranchCompliance(branchId, effectiveWorkDate.minusDays(1), effectiveWorkDate);

    return ts;
  }

  // --- Automated Missing Check-Out Detector (AC08 / F04.04) & D03 Helpers ---

  public int detectMissingCheckOuts(String branchId, Long employeeId) {
    List<AttendanceTimesheetEntity> openSheets = em.createQuery(
      "SELECT t FROM AttendanceTimesheetEntity t WHERE t.actualStartUtc IS NOT NULL AND t.actualEndUtc IS NULL "
      + "AND (:b IS NULL OR t.branchId = :b) AND (:e IS NULL OR t.employeeId = :e)",
      AttendanceTimesheetEntity.class
    ).setParameter("b", branchId).setParameter("e", employeeId).getResultList();

    Instant now = Instant.now();
    int flagged = 0;
    for (AttendanceTimesheetEntity ts : openSheets) {
      boolean overdue = ts.plannedEndUtc != null
        ? now.isAfter(ts.plannedEndUtc.plus(Duration.ofHours(4)))
        : now.isAfter(ts.actualStartUtc.plus(Duration.ofHours(12)));
      if (!overdue) continue;

      long existingOpen = em.createQuery(
        "SELECT COUNT(x) FROM AttendanceExceptionEntity x WHERE x.timesheetId = :t AND x.exceptionType = 'MISSING_CHECK_OUT' AND x.status = 'OPEN'",
        Long.class
      ).setParameter("t", ts.timesheetId).getSingleResult();
      if (existingOpen > 0) continue;

      ts.hasException = true;
      ts.updatedAtUtc = now;
      createException(
        ts,
        ts.employeeId,
        "MISSING_CHECK_OUT",
        "CRITICAL",
        "Quên Check-out quá hạn (bắt đầu ca lúc " + berlinHHmm(ts.actualStartUtc) + "); cần bổ sung thủ công có lý do, không tự điền giờ ra.",
        "Fehlender Check-out überfällig (Beginn " + berlinHHmm(ts.actualStartUtc) + " Uhr); manuelle Nacherfassung mit Begründung erforderlich."
      );
      flagged++;
    }
    return flagged;
  }

  private Instant resolveEventTimestamp(Instant serverNow, boolean offline, Instant clientEventTimeUtc) {
    if (!offline || clientEventTimeUtc == null) return serverNow;
    if (clientEventTimeUtc.isAfter(serverNow.plus(Duration.ofMinutes(2)))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thời điểm đồng bộ offline không được nằm trong tương lai.");
    }
    if (clientEventTimeUtc.isBefore(serverNow.minus(Duration.ofDays(7)))) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Sự kiện offline quá 7 ngày, vui lòng gửi yêu cầu điều chỉnh ở mục Đối soát công.");
    }
    return clientEventTimeUtc;
  }

  private void saveIdempotency(String clientRequestId, Long employeeId, String actionType, Long targetId) {
    if (clientRequestId == null || clientRequestId.isBlank() || targetId == null) return;
    AttendanceIdempotencyEntity row = new AttendanceIdempotencyEntity();
    row.idempotencyKey = clientRequestId.trim().length() > 120 ? clientRequestId.trim().substring(0, 120) : clientRequestId.trim();
    row.employeeId = employeeId;
    row.actionType = actionType;
    row.targetId = targetId;
    row.createdAtUtc = Instant.now();
    em.persist(row);
  }

  private void createException(AttendanceTimesheetEntity ts, Long employeeId, String type, String severity, String vi, String de) {
    AttendanceExceptionEntity exc = new AttendanceExceptionEntity();
    exc.timesheetId = ts.timesheetId;
    exc.employeeId = employeeId;
    exc.exceptionType = type;
    exc.severity = severity;
    exc.descriptionVi = vi;
    exc.descriptionDe = de;
    exc.status = "OPEN";
    em.persist(exc);
  }

  private TimesheetDto toDto(AttendanceTimesheetEntity t, String empName, String empCode, String posName) {
    List<BreakDto> breaks = em.createQuery(
      "SELECT b FROM BreakRecordEntity b WHERE b.employeeId = :e AND b.startTimeUtc >= :s AND b.startTimeUtc < :end ORDER BY b.startTimeUtc ASC",
      BreakRecordEntity.class
    )
    .setParameter("e", t.employeeId)
    .setParameter("s", t.actualStartUtc == null ? t.workDate.atStartOfDay(BERLIN_ZONE).toInstant() : t.actualStartUtc)
    .setParameter("end", t.actualEndUtc == null ? Instant.now() : t.actualEndUtc)
    .getResultList()
    .stream()
    .map(b -> new BreakDto(b.breakId, b.breakType, b.startTimeUtc, b.endTimeUtc, b.durationMinutes))
    .toList();

    List<AttendanceExceptionDto> exceptions = em.createQuery(
      "SELECT x FROM AttendanceExceptionEntity x WHERE x.timesheetId = :ts ORDER BY x.exceptionId ASC",
      AttendanceExceptionEntity.class
    )
    .setParameter("ts", t.timesheetId)
    .getResultList()
    .stream()
    .map(x -> new AttendanceExceptionDto(x.exceptionId, x.timesheetId, x.exceptionType, x.severity, x.descriptionVi, x.descriptionDe, x.status, x.resolutionNotes))
    .toList();

    return new TimesheetDto(
      t.timesheetId,
      t.employeeId,
      empName,
      empCode,
      posName,
      t.branchId,
      t.shiftId,
      t.workDate,
      t.plannedStartUtc,
      t.plannedEndUtc,
      t.plannedBreakMinutes,
      t.actualStartUtc,
      t.actualEndUtc,
      t.actualBreakMinutes,
      t.workedMinutes,
      t.lateMinutes,
      t.earlyDepartureMinutes,
      t.overtimeMinutes,
      t.status,
      t.hasException,
      t.isLocked,
      t.checkinLatitude,
      t.checkinLongitude,
      t.checkinAccuracyMeters,
      t.checkinDistanceMeters,
      t.checkinGeofenceStatus,
      t.checkinFaceStatus,
      t.checkinFaceScore,
      Boolean.TRUE.equals(t.checkinLivenessVerified),
      t.checkoutLatitude,
      t.checkoutLongitude,
      t.checkoutAccuracyMeters,
      t.checkoutDistanceMeters,
      t.checkoutGeofenceStatus,
      t.checkoutFaceStatus,
      t.checkoutFaceScore,
      Boolean.TRUE.equals(t.checkoutLivenessVerified),
      breaks,
      exceptions
    );
  }

  private GeofenceTargetDto resolveCurrentTargetForStatus(Long employeeId, AttendanceTimesheetEntity activeTs) {
    Instant now = Instant.now();
    LocalDate today = now.atZone(BERLIN_ZONE).toLocalDate();
    String branchId = activeTs != null ? activeTs.branchId : null;
    String workLocationId = activeTs != null ? activeTs.workLocationId : null;

    if (branchId == null) {
      List<ShiftScheduleEntity> upcoming = em.createQuery(
        "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND s.plannedStartUtc BETWEEN :s AND :end AND s.status = 'PUBLISHED' ORDER BY s.plannedStartUtc ASC",
        ShiftScheduleEntity.class
      ).setParameter("e", employeeId)
        .setParameter("s", now.minus(Duration.ofHours(3)))
        .setParameter("end", now.plus(Duration.ofHours(8)))
        .setMaxResults(1).getResultList();
      if (!upcoming.isEmpty()) {
        branchId = upcoming.getFirst().branchId;
        workLocationId = upcoming.getFirst().workLocationId;
      }
    }
    if (branchId == null) {
      var asgs = access.assignments(employeeId, today);
      if (!asgs.isEmpty()) {
        branchId = asgs.getFirst().branchId;
        workLocationId = asgs.getFirst().workLocationId;
      }
    }
    if (branchId == null) return null;
    return resolveGeofenceTarget(branchId, workLocationId);
  }

  private GeofenceTargetDto resolveGeofenceTarget(String branchId, String workLocationId) {
    Domain.Branch branch = branchId != null ? em.find(Domain.Branch.class, branchId) : null;
    Domain.WorkLocation loc = (workLocationId != null && !workLocationId.isBlank())
      ? em.find(Domain.WorkLocation.class, workLocationId)
      : null;
    if (loc == null && branchId != null) {
      loc = em.createQuery(
        "SELECT l FROM WorkLocation l WHERE l.branchId = :b AND l.active = true ORDER BY l.createdAt, l.id",
        Domain.WorkLocation.class
      ).setParameter("b", branchId).setMaxResults(1).getResultList().stream().findFirst().orElse(null);
    }
    Double lat = (loc != null && loc.latitude != null) ? loc.latitude : (branch != null ? branch.latitude : null);
    Double lng = (loc != null && loc.longitude != null) ? loc.longitude : (branch != null ? branch.longitude : null);
    int radius = loc != null ? loc.geofenceRadiusMeters : (branch != null ? branch.geofenceRadiusMeters : 150);
    String mode = ((loc != null && "STRICT".equalsIgnoreCase(loc.geofenceMode)) || (branch != null && "STRICT".equalsIgnoreCase(branch.geofenceMode)))
      ? "STRICT"
      : (loc != null && loc.geofenceMode != null ? loc.geofenceMode : (branch != null && branch.geofenceMode != null ? branch.geofenceMode : "WARN_ONLY"));
    return new GeofenceTargetDto(
      branchId,
      branch != null ? branch.name : branchId,
      loc != null ? loc.id : workLocationId,
      loc != null ? loc.name : null,
      lat,
      lng,
      radius,
      mode
    );
  }

  private GeofenceOutcome evaluateGeofence(String branchId, String workLocationId, PunchVerificationInput ver, boolean offline) {
    Double lat = ver != null ? ver.latitude() : null;
    Double lng = ver != null ? ver.longitude() : null;
    Double acc = ver != null ? ver.accuracyMeters() : null;

    if ((lat == null) != (lng == null)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tọa độ GPS phải có đầy đủ latitude và longitude.");
    }
    if (lat != null && (lat < -90 || lat > 90 || lng < -180 || lng > 180 || !Double.isFinite(lat) || !Double.isFinite(lng))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tọa độ GPS không hợp lệ.");
    }

    GeofenceTargetDto target = resolveGeofenceTarget(branchId, workLocationId);
    if (target == null || target.latitude() == null || target.longitude() == null) {
      return new GeofenceOutcome(lat, lng, acc, null, "NO_LOCATION_COORDS");
    }

    boolean strict = "STRICT".equalsIgnoreCase(target.mode()) && !offline;
    if (lat == null || (acc != null && acc > 300.0)) {
      if (strict) {
        throw new ResponseStatusException(
          HttpStatus.FORBIDDEN,
          "Địa điểm '" + (target.locationName() != null ? target.locationName() : target.branchName()) + "' yêu cầu bật GPS chính xác (sai số <= 300m) để chấm công."
        );
      }
      return new GeofenceOutcome(lat, lng, acc, null, "GPS_UNAVAILABLE");
    }

    double dist = Math.round(haversineMeters(lat, lng, target.latitude(), target.longitude()) * 10.0) / 10.0;
    if (dist <= target.radiusMeters()) {
      return new GeofenceOutcome(lat, lng, acc, dist, "IN_RANGE");
    }
    if (strict) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Vị trí GPS hiện tại cách địa điểm làm việc " + Math.round(dist) + "m (vượt bán kính cho phép " + target.radiusMeters() + "m)."
      );
    }
    return new GeofenceOutcome(lat, lng, acc, dist, "OUT_OF_RANGE");
  }

  private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
    double r = 6_371_000.0;
    double dLat = Math.toRadians(lat2 - lat1);
    double dLon = Math.toRadians(lon2 - lon1);
    double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
      + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
    return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  }

  private void applyEventVerification(
    AttendanceEventEntity event,
    GeofenceOutcome geo,
    BiometricService.FaceMatchOutcome face,
    PunchVerificationInput ver
  ) {
    event.latitude = geo.latitude();
    event.longitude = geo.longitude();
    event.gpsAccuracyMeters = geo.accuracyMeters();
    event.geofenceDistanceMeters = geo.distanceMeters();
    event.geofenceStatus = geo.status();
    event.faceMatchScore = face.score();
    event.faceVerificationStatus = face.status();
    event.livenessVerified = face.livenessVerified();
    String reason = ver != null ? ver.biometricFallbackReason() : null;
    event.fallbackReason = (reason != null && !reason.isBlank()) ? (reason.length() > 500 ? reason.substring(0, 500) : reason) : null;
  }

  private void recordVerificationExceptions(
    AttendanceTimesheetEntity ts,
    Long employeeId,
    String phase,
    GeofenceOutcome geo,
    BiometricService.FaceMatchOutcome face,
    PunchVerificationInput ver
  ) {
    if ("OUT_OF_RANGE".equals(geo.status())) {
      ts.hasException = true;
      long dist = geo.distanceMeters() != null ? Math.round(geo.distanceMeters()) : 0;
      createException(
        ts, employeeId, "GEOFENCE_OUT_OF_RANGE", "WARNING",
        phase + " ngoài vùng Geofence (cách địa điểm " + dist + "m)",
        phase + " außerhalb des Geofence-Radius (" + dist + "m entfernt)"
      );
    } else if ("GPS_UNAVAILABLE".equals(geo.status())) {
      ts.hasException = true;
      createException(
        ts, employeeId, "GPS_UNAVAILABLE", "INFO",
        phase + " không có tín hiệu GPS chính xác (cần Quản lý xác nhận)",
        phase + " ohne genaues GPS-Signal (Prüfung erforderlich)"
      );
    }

    if ("MISMATCH".equals(face.status()) || "LIVENESS_FAILED".equals(face.status())) {
      ts.hasException = true;
      createException(
        ts, employeeId, "FACE_VERIFICATION_FAILED", "WARNING",
        phase + " không khớp khuôn mặt / thất bại Liveness (" + face.status() + ")",
        phase + " Gesichtsverifikation / Liveness fehlgeschlagen (" + face.status() + ")"
      );
    } else if ("FALLBACK".equals(face.status()) && ver != null && ver.biometricFallbackReason() != null && !ver.biometricFallbackReason().isBlank()) {
      ts.hasException = true;
      createException(
        ts, employeeId, "BIOMETRIC_FALLBACK", "INFO",
        phase + " dùng chế độ dự phòng ArbZG: " + ver.biometricFallbackReason(),
        phase + " im ArbZG-Fallback-Modus: " + ver.biometricFallbackReason()
      );
    }
  }

  private BiometricService.FaceMatchOutcome verifyBiometricsForPunch(
    Long employeeId,
    PunchVerificationInput verification
  ) {
    if (verification != null && verification.passkeyVerification() != null) {
      return passkeyService.verifyAssertionForAttendance(
        employeeId,
        verification.passkeyVerification()
      );
    }
    boolean liveness = verification != null && Boolean.TRUE.equals(verification.livenessVerified());
    return biometricService.verifyForAttendance(
      employeeId,
      verification != null ? verification.faceEmbedding() : null,
      liveness,
      verification != null ? verification.biometricFallbackReason() : null
    );
  }
}
