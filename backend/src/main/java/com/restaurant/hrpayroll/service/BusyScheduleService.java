package com.restaurant.hrpayroll.service;

import com.restaurant.hrpayroll.entity.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class BusyScheduleService {

  public static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final Set<String> VALID_KINDS = Set.of("ONE_TIME", "RECURRING_WEEKDAY");
  private static final Set<String> VALID_PRIORITIES = Set.of("HARD", "PREFERRED");
  private static final Set<String> VALID_REVIEWS = Set.of("ACKNOWLEDGED", "DECLINED");

  @PersistenceContext
  private EntityManager em;

  private final Access access;
  private final AuthService auth;
  private final LaborLawChecker lawChecker;

  public BusyScheduleService(Access access, AuthService auth, LaborLawChecker lawChecker) {
    this.access = access;
    this.auth = auth;
    this.lawChecker = lawChecker;
  }

  public record BusyScheduleInput(
    Long employeeId,
    String scheduleKind,
    LocalDate startDate,
    LocalDate endDate,
    Integer dayOfWeek,
    Boolean isAllDay,
    LocalTime localStartTime,
    LocalTime localEndTime,
    String priorityLevel,
    String reason
  ) {}

  public record BusyScheduleDto(
    Long busyId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String branchNames,
    String scheduleKind,
    LocalDate startDate,
    LocalDate endDate,
    Integer dayOfWeek,
    Boolean isAllDay,
    LocalTime localStartTime,
    LocalTime localEndTime,
    String priorityLevel,
    String reason,
    String status,
    String reviewStatus,
    String reviewedByUserId,
    String reviewNote,
    Instant reviewedAtUtc,
    Instant createdAtUtc,
    Instant updatedAtUtc
  ) {}

  public record BusyConflictDetail(
    Long busyId,
    String priorityLevel,
    String scheduleKind,
    String reviewStatus,
    LocalDate conflictDate,
    LocalTime busyStartTime,
    LocalTime busyEndTime,
    Boolean isAllDay,
    String reason
  ) {}

  public record EmployeeAvailabilityDto(
    Long employeeId,
    String employeeCode,
    String employeeName,
    String positionName,
    String availabilityStatus, // AVAILABLE, BUSY_PREFERRED, BUSY_HARD, SHIFT_CONFLICT, LEAVE_OR_SICK
    int scheduledMinutesInWeek,
    List<BusyConflictDetail> busyConflicts,
    List<String> lawIssuesVi,
    List<String> lawIssuesDe,
    String summaryVi,
    String summaryDe
  ) {}

  // --- Employee Self CRUD ---

  public List<BusyScheduleDto> listMyBusySchedules(
    Long requestedEmployeeId,
    LocalDate from,
    LocalDate to,
    boolean includeCancelled
  ) {
    access.require("schedule.read");
    Long empId = requireSelfStrict(requestedEmployeeId, "Bạn chỉ được xem lịch bận cá nhân của chính mình.");
    List<EmployeeBusyScheduleEntity> rows = queryEmployeeBusy(empId, includeCancelled);
    return rows.stream()
      .filter(b -> matchesWindow(b, from, to))
      .map(this::toDto)
      .toList();
  }

  public BusyScheduleDto createBusySchedule(BusyScheduleInput in) {
    access.require("schedule.read");
    if (in == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nhập đầy đủ thông tin lịch bận.");
    }
    Long empId = requireSelfStrict(in.employeeId(), "Bạn chỉ được đăng ký lịch bận cho chính hồ sơ nhân viên của mình.");
    EmployeeEntity emp = requireActiveEmployee(empId);

    NormalizedBusy norm = normalizeAndValidate(in, null);
    assertNoPublishedShiftHardConflict(empId, norm);
    assertNoSelfBusyOverlap(empId, norm, null);

    EmployeeBusyScheduleEntity entity = new EmployeeBusyScheduleEntity();
    entity.employeeId = emp.employeeId;
    applyNormalized(entity, norm);
    entity.status = "ACTIVE";
    entity.reviewStatus = "PENDING_REVIEW";
    entity.createdByUserId = access.actorId();
    Instant now = Instant.now();
    entity.createdAtUtc = now;
    entity.updatedAtUtc = now;
    em.persist(entity);
    em.flush();

    auth.audit(auth.current(), "BUSY_SCHEDULE_CREATED", entity.busyId.toString(), primaryBranchOf(empId), norm.priorityLevel + " " + norm.scheduleKind);
    return toDto(entity);
  }

  public BusyScheduleDto updateBusySchedule(Long busyId, BusyScheduleInput in) {
    access.require("schedule.read");
    if (in == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nhập thông tin cập nhật lịch bận.");
    }
    EmployeeBusyScheduleEntity entity = em.find(EmployeeBusyScheduleEntity.class, busyId, LockModeType.PESSIMISTIC_WRITE);
    if (entity == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đăng ký lịch bận.");
    }
    Long empId = requireSelfStrict(entity.employeeId, "Bạn chỉ được chỉnh sửa lịch bận do chính mình đăng ký.");
    if ("CANCELLED".equals(entity.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể chỉnh sửa lịch bận đã hủy.");
    }

    NormalizedBusy norm = normalizeAndValidate(in, entity);
    assertNoPublishedShiftHardConflict(empId, norm);
    assertNoSelfBusyOverlap(empId, norm, busyId);

    applyNormalized(entity, norm);
    // Reset manager review whenever employee modifies a declaration
    entity.reviewStatus = "PENDING_REVIEW";
    entity.reviewedByUserId = null;
    entity.reviewNote = null;
    entity.reviewedAtUtc = null;
    entity.updatedAtUtc = Instant.now();

    auth.audit(auth.current(), "BUSY_SCHEDULE_UPDATED", busyId.toString(), primaryBranchOf(empId), norm.priorityLevel + " " + norm.scheduleKind);
    return toDto(entity);
  }

  public void cancelBusySchedule(Long busyId) {
    access.require("schedule.read");
    EmployeeBusyScheduleEntity entity = em.find(EmployeeBusyScheduleEntity.class, busyId, LockModeType.PESSIMISTIC_WRITE);
    if (entity == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đăng ký lịch bận cần hủy.");
    }
    Long empId = requireSelfStrict(entity.employeeId, "Bạn chỉ được hủy lịch bận do chính mình đăng ký.");
    if ("CANCELLED".equals(entity.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Lịch bận này đã được hủy trước đó.");
    }
    entity.status = "CANCELLED";
    entity.updatedAtUtc = Instant.now();

    auth.audit(auth.current(), "BUSY_SCHEDULE_CANCELLED", busyId.toString(), primaryBranchOf(empId), entity.priorityLevel);
  }

  // --- Manager / HR Viewing, Reviewing & Scheduling Optimization ---

  public List<BusyScheduleDto> listBranchBusySchedules(
    String branchId,
    LocalDate from,
    LocalDate to,
    Long employeeId,
    String priorityLevel,
    String reviewStatus,
    boolean includeCancelled
  ) {
    access.requireScheduleBranch(branchId);
    LocalDate today = LocalDate.now(BERLIN);
    LocalDate wStart = from != null ? from : today.with(DayOfWeek.MONDAY);
    LocalDate wEnd = to != null ? to : wStart.plusDays(13);
    if (wEnd.isBefore(wStart)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày kết thúc không được trước ngày bắt đầu.");
    }
    if (employeeId != null) {
      access.requireManagedEmployee(employeeId);
      if (!assignedToBranchInRange(employeeId, branchId, wStart, wEnd)) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Nhân viên không thuộc phạm vi chi nhánh đang chọn.");
      }
    }

    Set<Long> branchEmpIds = findAssignedEmployeesForBranch(branchId, wStart, wEnd);
    if (employeeId != null) {
      branchEmpIds = branchEmpIds.contains(employeeId) ? Set.of(employeeId) : Set.of();
    }
    if (branchEmpIds.isEmpty()) return List.of();

    String jpql = includeCancelled
      ? "SELECT b FROM EmployeeBusyScheduleEntity b WHERE b.employeeId IN :emps ORDER BY b.startDate ASC, b.dayOfWeek ASC, b.localStartTime ASC"
      : "SELECT b FROM EmployeeBusyScheduleEntity b WHERE b.employeeId IN :emps AND b.status = 'ACTIVE' ORDER BY b.startDate ASC, b.dayOfWeek ASC, b.localStartTime ASC";
    List<EmployeeBusyScheduleEntity> rows = em.createQuery(jpql, EmployeeBusyScheduleEntity.class)
      .setParameter("emps", branchEmpIds)
      .getResultList();

    return rows.stream()
      .filter(b -> matchesWindow(b, wStart, wEnd))
      .filter(b -> priorityLevel == null || priorityLevel.isBlank() || priorityLevel.equalsIgnoreCase(b.priorityLevel))
      .filter(b -> reviewStatus == null || reviewStatus.isBlank() || reviewStatus.equalsIgnoreCase(b.reviewStatus))
      .map(this::toDto)
      .toList();
  }

  public BusyScheduleDto reviewBusySchedule(Long busyId, String decision, String reviewNote) {
    access.require("schedule.write");
    EmployeeBusyScheduleEntity entity = em.find(EmployeeBusyScheduleEntity.class, busyId, LockModeType.PESSIMISTIC_WRITE);
    if (entity == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đăng ký lịch bận.");
    }
    access.requireManagedEmployee(entity.employeeId);

    // Role scope safety: caller must hold schedule.write on at least one branch where employee works
    if (!canScheduleAnyBranchOf(entity.employeeId)) {
      AuthService.forbidden();
    }

    // SoD constraint: a manager/HR/admin linked to an employee profile cannot self-review their own busy schedule
    Long selfEmp = access.selfEmployee();
    if (selfEmp != null && selfEmp.equals(entity.employeeId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Phân tách nhiệm vụ (SoD): Không thể tự xem xét lịch bận của chính mình.");
    }

    if ("CANCELLED".equals(entity.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể xem xét lịch bận đã bị nhân viên hủy.");
    }

    String cleanDecision = decision != null ? decision.trim().toUpperCase(Locale.ROOT) : "";
    if (!VALID_REVIEWS.contains(cleanDecision)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trạng thái xem xét không hợp lệ (chọn Ghi nhận hoặc Không thể đáp ứng).");
    }

    String trimmedNote = reviewNote != null ? reviewNote.trim() : "";
    if ("DECLINED".equals(cleanDecision)) {
      // Role hierarchy constraint: only HR_OFFICER / SYSTEM_ADMIN (compliance.signoff) may reject a HARD busy block
      if ("HARD".equalsIgnoreCase(entity.priorityLevel) && !access.canSignOffCompliance()) {
        throw new ResponseStatusException(
          HttpStatus.FORBIDDEN,
          "Ràng buộc phân quyền: Chỉ Quản lý nhân sự hoặc Quản trị hệ thống mới có quyền từ chối lịch bận mức Bắt buộc; Quản lý nhà hàng vui lòng ghi nhận hoặc sắp xếp nhân sự khác."
        );
      }
      if (trimmedNote.length() < 5) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khi từ chối khung lịch bận, bắt buộc nhập lý do rõ ràng (tối thiểu 5 ký tự).");
      }
    }

    entity.reviewStatus = cleanDecision;
    entity.reviewedByUserId = access.actorId();
    entity.reviewNote = trimmedNote.isBlank() ? null : trunc(trimmedNote, 500);
    Instant now = Instant.now();
    entity.reviewedAtUtc = now;
    entity.updatedAtUtc = now;

    NotificationEntity notif = new NotificationEntity();
    notif.recipientUserId = entity.employeeId;
    notif.notificationType = "ACKNOWLEDGED".equals(cleanDecision) ? "BUSY_SCHEDULE_ACKNOWLEDGED" : "BUSY_SCHEDULE_DECLINED";
    notif.title = "ACKNOWLEDGED".equals(cleanDecision)
      ? "Quản lý đã ghi nhận lịch bận của bạn"
      : "Phản hồi về khung lịch bận đã đăng ký";
    notif.message = trunc(
      ("ACKNOWLEDGED".equals(cleanDecision)
        ? "Lịch bận " + describeSlot(entity) + " đã được ghi nhận để sắp xếp ca."
        : "Khung lịch bận " + describeSlot(entity) + " không thể đáp ứng cho vận hành.")
        + (entity.reviewNote != null ? " Ghi chú: " + entity.reviewNote : ""),
      500
    );
    notif.status = "UNREAD";
    em.persist(notif);

    auth.audit(auth.current(), "BUSY_SCHEDULE_REVIEWED", busyId.toString(), primaryBranchOf(entity.employeeId), cleanDecision);
    return toDto(entity);
  }

  public List<EmployeeAvailabilityDto> checkEmployeeAvailabilityForBranch(
    String branchId,
    Instant startUtc,
    Instant endUtc,
    Long excludeShiftId
  ) {
    access.requireScheduleBranch(branchId);
    if (startUtc == null || endUtc == null || !endUtc.isAfter(startUtc)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng thời gian ca làm việc không hợp lệ.");
    }
    LocalDate startDay = startUtc.atZone(BERLIN).toLocalDate();
    LocalDate endDay = endUtc.minusNanos(1).atZone(BERLIN).toLocalDate();
    LocalDate weekStart = startDay.with(DayOfWeek.MONDAY);
    Instant weekStartUtc = weekStart.atStartOfDay(BERLIN).toInstant();
    Instant weekEndUtc = weekStart.plusDays(7).atStartOfDay(BERLIN).toInstant();

    Set<Long> assignedEmpIds = findAssignedEmployeesForBranch(branchId, startDay, endDay);
    if (assignedEmpIds.isEmpty()) return List.of();

    List<EmployeeEntity> employees = em.createQuery(
      "SELECT e FROM EmployeeEntity e WHERE e.employeeId IN :ids AND e.employmentStatus = 'ACTIVE' ORDER BY e.displayName",
      EmployeeEntity.class
    ).setParameter("ids", assignedEmpIds).getResultList();

    List<EmployeeAvailabilityDto> result = new ArrayList<>();
    for (EmployeeEntity emp : employees) {
      if ((emp.hireDate != null && startDay.isBefore(emp.hireDate))
        || (emp.terminationDate != null && endDay.isAfter(emp.terminationDate))) {
        continue;
      }

      List<EmployeeBusyScheduleEntity> activeBusy = em.createQuery(
        "SELECT b FROM EmployeeBusyScheduleEntity b WHERE b.employeeId = :e AND b.status = 'ACTIVE' AND b.reviewStatus <> 'DECLINED'",
        EmployeeBusyScheduleEntity.class
      ).setParameter("e", emp.employeeId).getResultList();
      List<BusyConflictDetail> busyConflicts = matchBusyConflicts(activeBusy, startUtc, endUtc);

      long leaveCount = em.createQuery(
        "SELECT COUNT(r) FROM LeaveRequestEntity r WHERE r.employeeId = :e AND r.status = 'APPROVED' AND r.startDate <= :to AND r.endDate >= :from",
        Long.class
      ).setParameter("e", emp.employeeId).setParameter("from", startDay).setParameter("to", endDay).getSingleResult();
      long sickCount = em.createQuery(
        "SELECT COUNT(a) FROM SicknessAbsenceEntity a WHERE a.employeeId = :e AND a.verificationStatus <> 'REJECTED' AND a.startDate <= :to AND a.endDate >= :from",
        Long.class
      ).setParameter("e", emp.employeeId).setParameter("from", startDay).setParameter("to", endDay).getSingleResult();
      long compCount = em.createQuery(
        "SELECT COUNT(c) FROM CompensatoryRestDayEntity c WHERE c.employeeId = :e AND c.restDate IS NOT NULL AND c.restDate <= :to AND c.restDate >= :from AND c.status IN ('PENDING','SCHEDULED','COMPLETED')",
        Long.class
      ).setParameter("e", emp.employeeId).setParameter("from", startDay).setParameter("to", endDay).getSingleResult();

      ShiftScheduleEntity candidate = new ShiftScheduleEntity();
      candidate.shiftId = excludeShiftId;
      candidate.branchId = branchId;
      candidate.employeeId = emp.employeeId;
      candidate.plannedStartUtc = startUtc;
      candidate.plannedEndUtc = endUtc;
      candidate.plannedBreakMinutes = (int) Math.max(0, ChronoUnit.MINUTES.between(startUtc, endUtc) > 540 ? 45 : (ChronoUnit.MINUTES.between(startUtc, endUtc) > 360 ? 30 : 0));

      List<LaborLawChecker.Violation> lawViolations = new ArrayList<>();
      lawChecker.validateSingleShift(candidate, emp, lawViolations);
      List<ShiftScheduleEntity> adjacent = em.createQuery(
        "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND (:ex IS NULL OR s.shiftId <> :ex) AND s.status IN ('DRAFT','PUBLISHED') AND s.plannedEndUtc > :prior AND s.plannedStartUtc < :post",
        ShiftScheduleEntity.class
      )
      .setParameter("e", emp.employeeId)
      .setParameter("ex", excludeShiftId)
      .setParameter("prior", startUtc.minus(24, ChronoUnit.HOURS))
      .setParameter("post", endUtc.plus(24, ChronoUnit.HOURS))
      .getResultList();
      for (ShiftScheduleEntity adj : adjacent) {
        lawChecker.validateShiftPair(candidate, adj, emp, lawViolations);
      }
      lawChecker.validateAdditionalShift(candidate, emp, lawViolations, excludeShiftId);

      // Separate busy violations (already cleanly reported in busyConflicts) from shift/rest/law issues
      List<String> nonBusyBlockersVi = new ArrayList<>();
      List<String> nonBusyBlockersDe = new ArrayList<>();
      for (LaborLawChecker.Violation v : lawViolations) {
        if ("BLOCKER".equals(v.severity()) && !v.code().startsWith("BUSY_SCHEDULE_")) {
          nonBusyBlockersVi.add(v.messageVi());
          nonBusyBlockersDe.add(v.messageDe());
        }
      }

      List<ShiftScheduleEntity> weekShifts = em.createQuery(
        "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND (:ex IS NULL OR s.shiftId <> :ex) AND s.status IN ('DRAFT','PUBLISHED') AND s.plannedEndUtc > :ws AND s.plannedStartUtc < :we",
        ShiftScheduleEntity.class
      )
      .setParameter("e", emp.employeeId)
      .setParameter("ex", excludeShiftId)
      .setParameter("ws", weekStartUtc)
      .setParameter("we", weekEndUtc)
      .getResultList();
      int weekMins = 0;
      for (ShiftScheduleEntity ws : weekShifts) {
        long dur = ChronoUnit.MINUTES.between(ws.plannedStartUtc, ws.plannedEndUtc);
        weekMins += (int) Math.max(0, dur - (ws.plannedBreakMinutes != null ? ws.plannedBreakMinutes : 0));
      }

      boolean hasHardBusy = busyConflicts.stream().anyMatch(c -> "HARD".equals(c.priorityLevel()));
      boolean hasPrefBusy = busyConflicts.stream().anyMatch(c -> "PREFERRED".equals(c.priorityLevel()));

      String availabilityStatus;
      String summaryVi;
      String summaryDe;
      if (leaveCount + sickCount + compCount > 0) {
        availabilityStatus = "LEAVE_OR_SICK";
        summaryVi = compCount > 0 ? "Đang có lịch nghỉ bù" : "Đang có đơn nghỉ phép hoặc nghỉ ốm đã duyệt";
        summaryDe = compCount > 0 ? "Ersatzruhetag geplant" : "Genehmigter Urlaub oder Krankmeldung";
      } else if (!nonBusyBlockersVi.isEmpty()) {
        availabilityStatus = "SHIFT_CONFLICT";
        summaryVi = nonBusyBlockersVi.getFirst();
        summaryDe = nonBusyBlockersDe.getFirst();
      } else if (hasHardBusy) {
        BusyConflictDetail first = busyConflicts.stream().filter(c -> "HARD".equals(c.priorityLevel())).findFirst().orElseThrow();
        availabilityStatus = "BUSY_HARD";
        summaryVi = "Bận bắt buộc " + formatWindowVi(first) + ": " + first.reason();
        summaryDe = "Verbindliche Abwesenheit " + formatWindowDe(first) + ": " + first.reason();
      } else if (hasPrefBusy) {
        BusyConflictDetail first = busyConflicts.getFirst();
        availabilityStatus = "BUSY_PREFERRED";
        summaryVi = "Ưu tiên tránh " + formatWindowVi(first) + ": " + first.reason();
        summaryDe = "Präferenz (nicht bevorzugt) " + formatWindowDe(first) + ": " + first.reason();
      } else {
        availabilityStatus = "AVAILABLE";
        summaryVi = "Sẵn sàng nhận ca";
        summaryDe = "Verfügbar";
      }

      result.add(new EmployeeAvailabilityDto(
        emp.employeeId,
        emp.employeeCode,
        emp.displayName,
        access.positionName(emp.employeeId, branchId, startDay),
        availabilityStatus,
        weekMins,
        busyConflicts,
        nonBusyBlockersVi,
        nonBusyBlockersDe,
        summaryVi,
        summaryDe
      ));
    }

    result.sort(Comparator
      .comparingInt((EmployeeAvailabilityDto d) -> statusRank(d.availabilityStatus()))
      .thenComparingInt(EmployeeAvailabilityDto::scheduledMinutesInWeek)
      .thenComparing(EmployeeAvailabilityDto::employeeName, String.CASE_INSENSITIVE_ORDER));
    return result;
  }

  // --- Shared Conflict Matching (reused by LaborLawChecker & SchedulingService) ---

  public boolean hasHardBusyConflict(Long employeeId, Instant startUtc, Instant endUtc) {
    if (employeeId == null || startUtc == null || endUtc == null) return false;
    List<EmployeeBusyScheduleEntity> activeBusy = em.createQuery(
      "SELECT b FROM EmployeeBusyScheduleEntity b WHERE b.employeeId = :e AND b.status = 'ACTIVE' AND b.reviewStatus <> 'DECLINED' AND b.priorityLevel = 'HARD'",
      EmployeeBusyScheduleEntity.class
    ).setParameter("e", employeeId).getResultList();
    return !matchBusyConflicts(activeBusy, startUtc, endUtc).isEmpty();
  }

  public static List<BusyConflictDetail> matchBusyConflicts(
    List<EmployeeBusyScheduleEntity> entries,
    Instant shiftStartUtc,
    Instant shiftEndUtc
  ) {
    if (entries == null || entries.isEmpty() || shiftStartUtc == null || shiftEndUtc == null || !shiftEndUtc.isAfter(shiftStartUtc)) {
      return List.of();
    }
    ZonedDateTime startZ = shiftStartUtc.atZone(BERLIN);
    ZonedDateTime endZ = shiftEndUtc.atZone(BERLIN);
    LocalDate firstDay = startZ.toLocalDate();
    LocalDate lastDay = endZ.minusNanos(1).toLocalDate();

    List<BusyConflictDetail> conflicts = new ArrayList<>();
    for (EmployeeBusyScheduleEntity b : entries) {
      if (!"ACTIVE".equalsIgnoreCase(b.status) || "DECLINED".equalsIgnoreCase(b.reviewStatus)) continue;
      for (LocalDate day = firstDay; !day.isAfter(lastDay); day = day.plusDays(1)) {
        if (!appliesOnDate(b, day)) continue;
        int sliceStartMin = day.equals(firstDay) ? minuteOfDay(startZ.toLocalTime()) : 0;
        ZonedDateTime nextMid = day.plusDays(1).atStartOfDay(BERLIN);
        int sliceEndMin = !endZ.isAfter(nextMid) && day.equals(lastDay)
          ? (endZ.toLocalDate().isAfter(day) ? 1440 : minuteOfDayEnd(endZ.toLocalTime()))
          : 1440;

        int busyStartMin = Boolean.TRUE.equals(b.isAllDay) ? 0 : minuteOfDay(b.localStartTime);
        int busyEndMin = Boolean.TRUE.equals(b.isAllDay) ? 1440 : minuteOfDayEnd(b.localEndTime);
        if (sliceStartMin < busyEndMin && busyStartMin < sliceEndMin) {
          conflicts.add(new BusyConflictDetail(
            b.busyId,
            b.priorityLevel,
            b.scheduleKind,
            b.reviewStatus,
            day,
            b.localStartTime,
            b.localEndTime,
            b.isAllDay,
            b.reason
          ));
          break; // Report once per overlapping busy schedule entry
        }
      }
    }
    return conflicts;
  }

  private static boolean appliesOnDate(EmployeeBusyScheduleEntity b, LocalDate day) {
    if (b.startDate == null || day.isBefore(b.startDate)) return false;
    if (b.endDate != null && day.isAfter(b.endDate)) return false;
    if ("RECURRING_WEEKDAY".equalsIgnoreCase(b.scheduleKind)) {
      return b.dayOfWeek != null && b.dayOfWeek == day.getDayOfWeek().getValue();
    }
    return true;
  }

  private static int minuteOfDay(LocalTime t) {
    return t == null ? 0 : t.getHour() * 60 + t.getMinute();
  }

  private static int minuteOfDayEnd(LocalTime t) {
    if (t == null) return 1440;
    if (t.getHour() == 23 && t.getMinute() == 59) return 1440;
    return t.getHour() * 60 + t.getMinute();
  }

  // --- Internal Validation & Helpers ---

  private record NormalizedBusy(
    String scheduleKind,
    LocalDate startDate,
    LocalDate endDate,
    Integer dayOfWeek,
    boolean isAllDay,
    LocalTime localStartTime,
    LocalTime localEndTime,
    String priorityLevel,
    String reason
  ) {}

  private NormalizedBusy normalizeAndValidate(BusyScheduleInput in, EmployeeBusyScheduleEntity existing) {
    String kind = in.scheduleKind() != null ? in.scheduleKind().trim().toUpperCase(Locale.ROOT) : "ONE_TIME";
    if (!VALID_KINDS.contains(kind)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Loại lịch bận không hợp lệ.");
    }
    String priority = in.priorityLevel() != null ? in.priorityLevel().trim().toUpperCase(Locale.ROOT) : "PREFERRED";
    if (!VALID_PRIORITIES.contains(priority)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mức độ ưu tiên lịch bận không hợp lệ.");
    }
    String reason = in.reason() != null ? in.reason().trim() : "";
    if (reason.length() < 3) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nhập lý do lịch bận rõ ràng (tối thiểu 3 ký tự).");
    }
    if (reason.length() > 400) reason = reason.substring(0, 400);

    if (in.startDate() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng chọn ngày bắt đầu lịch bận.");
    }
    LocalDate todayBerlin = LocalDate.now(BERLIN);
    if (existing == null || !in.startDate().equals(existing.startDate)) {
      if (in.startDate().isBefore(todayBerlin)) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể đăng ký lịch bận cho ngày đã qua theo giờ Đức.");
      }
    }

    LocalDate endDate = in.endDate();
    Integer dayOfWeek = null;
    if ("ONE_TIME".equals(kind)) {
      if (endDate == null) endDate = in.startDate();
      if (endDate.isBefore(in.startDate())) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày kết thúc lịch bận không được trước ngày bắt đầu.");
      }
      if (endDate.isBefore(todayBerlin)) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể cập nhật lịch bận hoàn toàn trong quá khứ.");
      }
      if (ChronoUnit.DAYS.between(in.startDate(), endDate) > 92) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lịch bận theo ngày cụ thể tối đa 92 ngày cho mỗi lần đăng ký.");
      }
    } else {
      if (in.dayOfWeek() == null || in.dayOfWeek() < 1 || in.dayOfWeek() > 7) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng chọn thứ hợp lệ trong tuần (Thứ 2 đến Chủ nhật).");
      }
      dayOfWeek = in.dayOfWeek();
      if (endDate != null) {
        if (endDate.isBefore(in.startDate())) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày kết thúc hiệu lực không được trước ngày bắt đầu.");
        }
        if (endDate.isBefore(todayBerlin)) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng ngày hiệu lực lịch bận lặp đã nằm trong quá khứ.");
        }
        if (ChronoUnit.DAYS.between(in.startDate(), endDate) > 366) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lịch bận định kỳ có thời hạn tối đa 366 ngày.");
        }
      }
    }

    boolean allDay = Boolean.TRUE.equals(in.isAllDay());
    LocalTime st = null;
    LocalTime et = null;
    if (!allDay) {
      if (in.localStartTime() == null || in.localEndTime() == null) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nhập đầy đủ giờ bắt đầu và giờ kết thúc bận (hoặc chọn Bận cả ngày).");
      }
      if (!in.localEndTime().isAfter(in.localStartTime())) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giờ kết thúc bận phải sau giờ bắt đầu.");
      }
      st = in.localStartTime();
      et = in.localEndTime();
    }

    return new NormalizedBusy(kind, in.startDate(), endDate, dayOfWeek, allDay, st, et, priority, reason);
  }

  private void applyNormalized(EmployeeBusyScheduleEntity target, NormalizedBusy norm) {
    target.scheduleKind = norm.scheduleKind;
    target.startDate = norm.startDate;
    target.endDate = norm.endDate;
    target.dayOfWeek = norm.dayOfWeek;
    target.isAllDay = norm.isAllDay;
    target.localStartTime = norm.localStartTime;
    target.localEndTime = norm.localEndTime;
    target.priorityLevel = norm.priorityLevel;
    target.reason = norm.reason;
  }

  private void assertNoPublishedShiftHardConflict(Long empId, NormalizedBusy norm) {
    if (!"HARD".equals(norm.priorityLevel)) return;
    Instant fromUtc = norm.startDate.atStartOfDay(BERLIN).toInstant();
    LocalDate horizonEnd = norm.endDate != null ? norm.endDate : norm.startDate.plusDays(92);
    Instant toUtc = horizonEnd.plusDays(2).atStartOfDay(BERLIN).toInstant();

    List<ShiftScheduleEntity> published = em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND s.status = 'PUBLISHED' AND s.plannedEndUtc > :f AND s.plannedStartUtc < :t",
      ShiftScheduleEntity.class
    ).setParameter("e", empId).setParameter("f", fromUtc).setParameter("t", toUtc).getResultList();
    if (published.isEmpty()) return;

    EmployeeBusyScheduleEntity probe = new EmployeeBusyScheduleEntity();
    applyNormalized(probe, norm);
    probe.status = "ACTIVE";
    probe.reviewStatus = "PENDING_REVIEW";
    for (ShiftScheduleEntity s : published) {
      List<BusyConflictDetail> hits = matchBusyConflicts(List.of(probe), s.plannedStartUtc, s.plannedEndUtc);
      if (!hits.isEmpty()) {
        LocalDate conflictDate = hits.getFirst().conflictDate();
        throw new ResponseStatusException(
          HttpStatus.CONFLICT,
          "Bạn đã có ca làm việc đã công bố vào ngày " + conflictDate + " trùng khung giờ này. Vui lòng gửi yêu cầu Đổi ca hoặc báo quản lý thay vì đăng ký bận bắt buộc."
        );
      }
    }
  }

  private void assertNoSelfBusyOverlap(Long empId, NormalizedBusy norm, Long excludeBusyId) {
    List<EmployeeBusyScheduleEntity> existing = em.createQuery(
      "SELECT b FROM EmployeeBusyScheduleEntity b WHERE b.employeeId = :e AND b.status = 'ACTIVE' AND (:ex IS NULL OR b.busyId <> :ex)",
      EmployeeBusyScheduleEntity.class
    ).setParameter("e", empId).setParameter("ex", excludeBusyId).getResultList();

    for (EmployeeBusyScheduleEntity other : existing) {
      if (!dateRangesOverlap(norm.startDate, norm.endDate, other.startDate, other.endDate)) continue;
      if (!daysOverlap(norm, other)) continue;
      if (timeWindowsOverlap(norm, other)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Bạn đã có lịch bận đang hoạt động trùng khung thời gian này.");
      }
    }
  }

  private static boolean dateRangesOverlap(LocalDate s1, LocalDate e1, LocalDate s2, LocalDate e2) {
    if (e1 != null && s2.isAfter(e1)) return false;
    if (e2 != null && s1.isAfter(e2)) return false;
    return true;
  }

  private static boolean daysOverlap(NormalizedBusy a, EmployeeBusyScheduleEntity b) {
    boolean aRec = "RECURRING_WEEKDAY".equals(a.scheduleKind);
    boolean bRec = "RECURRING_WEEKDAY".equals(b.scheduleKind);
    if (aRec && bRec) return Objects.equals(a.dayOfWeek, b.dayOfWeek);
    if (aRec) return oneTimeHitsWeekday(b.startDate, b.endDate, a.dayOfWeek);
    if (bRec) return oneTimeHitsWeekday(a.startDate, a.endDate, b.dayOfWeek);
    return true;
  }

  private static boolean oneTimeHitsWeekday(LocalDate from, LocalDate to, Integer dow) {
    if (from == null || dow == null) return false;
    LocalDate end = to != null ? to : from;
    for (LocalDate d = from; !d.isAfter(end) && ChronoUnit.DAYS.between(from, d) <= 7; d = d.plusDays(1)) {
      if (d.getDayOfWeek().getValue() == dow) return true;
    }
    return false;
  }

  private static boolean timeWindowsOverlap(NormalizedBusy a, EmployeeBusyScheduleEntity b) {
    int aStart = a.isAllDay ? 0 : minuteOfDay(a.localStartTime);
    int aEnd = a.isAllDay ? 1440 : minuteOfDayEnd(a.localEndTime);
    int bStart = Boolean.TRUE.equals(b.isAllDay) ? 0 : minuteOfDay(b.localStartTime);
    int bEnd = Boolean.TRUE.equals(b.isAllDay) ? 1440 : minuteOfDayEnd(b.localEndTime);
    return aStart < bEnd && bStart < aEnd;
  }

  private boolean matchesWindow(EmployeeBusyScheduleEntity b, LocalDate from, LocalDate to) {
    if (from != null && b.endDate != null && b.endDate.isBefore(from)) return false;
    if (to != null && b.startDate.isAfter(to)) return false;
    return true;
  }

  private Long requireSelfStrict(Long requested, String forbiddenMsg) {
    Long self = access.selfEmployee();
    if (self == null || (requested != null && !self.equals(requested))) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, forbiddenMsg);
    }
    return self;
  }

  private EmployeeEntity requireActiveEmployee(Long empId) {
    EmployeeEntity emp = em.find(EmployeeEntity.class, empId);
    if (emp == null || !"ACTIVE".equalsIgnoreCase(emp.employmentStatus)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Hồ sơ nhân viên không ở trạng thái đang làm việc.");
    }
    return emp;
  }

  private boolean assignedToBranchInRange(Long employeeId, String branchId, LocalDate from, LocalDate to) {
    Long count = em.createQuery(
      "SELECT COUNT(a) FROM EmployeeAssignment a WHERE a.employeeId = :emp AND a.branchId = :b AND a.validFrom <= :to AND (a.validTo IS NULL OR a.validTo >= :from)",
      Long.class
    ).setParameter("emp", employeeId.toString()).setParameter("b", branchId).setParameter("from", from).setParameter("to", to).getSingleResult();
    return count > 0;
  }

  private Set<Long> findAssignedEmployeesForBranch(String branchId, LocalDate from, LocalDate to) {
    List<String> empStrIds = em.createQuery(
      "SELECT DISTINCT a.employeeId FROM EmployeeAssignment a WHERE a.branchId = :b AND a.validFrom <= :to AND (a.validTo IS NULL OR a.validTo >= :from)",
      String.class
    ).setParameter("b", branchId).setParameter("from", from).setParameter("to", to).getResultList();
    Set<Long> out = new LinkedHashSet<>();
    for (String s : empStrIds) {
      Long id = Access.numericId(s);
      if (id != null) out.add(id);
    }
    return out;
  }

  private boolean canScheduleAnyBranchOf(Long employeeId) {
    LocalDate today = LocalDate.now(BERLIN);
    List<Domain.EmployeeAssignment> list = access.assignments(employeeId, today);
    if (list.isEmpty()) {
      list = em.createQuery(
        "SELECT a FROM EmployeeAssignment a WHERE a.employeeId = :emp ORDER BY a.validFrom DESC",
        Domain.EmployeeAssignment.class
      ).setParameter("emp", employeeId.toString()).setMaxResults(5).getResultList();
    }
    return list.stream().anyMatch(a -> access.canScheduleBranch(a.branchId));
  }

  private List<EmployeeBusyScheduleEntity> queryEmployeeBusy(Long empId, boolean includeCancelled) {
    String jpql = includeCancelled
      ? "SELECT b FROM EmployeeBusyScheduleEntity b WHERE b.employeeId = :e ORDER BY b.startDate ASC, b.dayOfWeek ASC, b.localStartTime ASC"
      : "SELECT b FROM EmployeeBusyScheduleEntity b WHERE b.employeeId = :e AND b.status = 'ACTIVE' ORDER BY b.startDate ASC, b.dayOfWeek ASC, b.localStartTime ASC";
    return em.createQuery(jpql, EmployeeBusyScheduleEntity.class).setParameter("e", empId).getResultList();
  }

  private String primaryBranchOf(Long empId) {
    return access.assignments(empId, LocalDate.now(BERLIN)).stream().map(a -> a.branchId).findFirst().orElse(null);
  }

  private BusyScheduleDto toDto(EmployeeBusyScheduleEntity b) {
    EmployeeEntity emp = em.find(EmployeeEntity.class, b.employeeId);
    String branches = access.currentPostings(b.employeeId).stream()
      .map(Access.Posting::branchName)
      .distinct()
      .reduce((x, y) -> x + ", " + y)
      .orElse("");
    return new BusyScheduleDto(
      b.busyId,
      b.employeeId,
      emp != null ? emp.employeeCode : String.valueOf(b.employeeId),
      emp != null ? emp.displayName : ("NV #" + b.employeeId),
      branches,
      b.scheduleKind,
      b.startDate,
      b.endDate,
      b.dayOfWeek,
      b.isAllDay,
      b.localStartTime,
      b.localEndTime,
      b.priorityLevel,
      b.reason,
      b.status,
      b.reviewStatus,
      b.reviewedByUserId,
      b.reviewNote,
      b.reviewedAtUtc,
      b.createdAtUtc,
      b.updatedAtUtc
    );
  }

  private static int statusRank(String s) {
    return switch (s) {
      case "AVAILABLE" -> 0;
      case "BUSY_PREFERRED" -> 1;
      case "BUSY_HARD" -> 2;
      case "SHIFT_CONFLICT" -> 3;
      default -> 4;
    };
  }

  private static String describeSlot(EmployeeBusyScheduleEntity b) {
    String day = "RECURRING_WEEKDAY".equals(b.scheduleKind)
      ? ("hằng tuần (Thứ " + b.dayOfWeek + ")")
      : (b.endDate != null && !b.endDate.equals(b.startDate) ? (b.startDate + " – " + b.endDate) : String.valueOf(b.startDate));
    String time = Boolean.TRUE.equals(b.isAllDay) ? "cả ngày" : (b.localStartTime + "–" + b.localEndTime);
    return day + " (" + time + ")";
  }

  public static String formatWindowVi(BusyConflictDetail d) {
    return Boolean.TRUE.equals(d.isAllDay())
      ? ("cả ngày " + d.conflictDate())
      : (d.busyStartTime() + "–" + d.busyEndTime() + " ngày " + d.conflictDate());
  }

  public static String formatWindowDe(BusyConflictDetail d) {
    return Boolean.TRUE.equals(d.isAllDay())
      ? ("ganztägig am " + d.conflictDate())
      : (d.busyStartTime() + "–" + d.busyEndTime() + " am " + d.conflictDate());
  }

  private static String trunc(String s, int max) {
    if (s == null) return "";
    String t = s.trim();
    return t.length() > max ? t.substring(0, max) : t;
  }
}
