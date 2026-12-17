package com.restaurant.hrpayroll.service;

import com.restaurant.hrpayroll.entity.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class SchedulingService {

  @PersistenceContext
  private EntityManager em;

  private final LaborLawChecker lawChecker;
  private final Access access;
  private final ComplianceService complianceService;
  private final BusyScheduleService busyScheduleService;

  public SchedulingService(
    LaborLawChecker lawChecker,
    Access access,
    ComplianceService complianceService,
    BusyScheduleService busyScheduleService
  ) {
    this.lawChecker = lawChecker;
    this.access = access;
    this.complianceService = complianceService;
    this.busyScheduleService = busyScheduleService;
  }

  public record ShiftDto(
    Long shiftId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String branchId,
    String workLocationId,
    String workLocationName,
    Long templateId,
    String templateName,
    Instant plannedStartUtc,
    Instant plannedEndUtc,
    Integer plannedBreakMinutes,
    String status, // DRAFT, OPEN, PUBLISHED, CANCELLED, LEAVE_APPROVED, SICK_LEAVE
    Instant publishedAtUtc,
    Integer versionNumber,
    String lastChangeReason,
    long durationMinutes,
    boolean isSunday,
    String positionName
  ) {}

  public record ShiftRevisionDto(
    Long revisionId,
    Long shiftId,
    String branchId,
    Integer versionNumber,
    String actionType,
    String changedByUserId,
    String changeReason,
    Instant previousStartUtc,
    Instant previousEndUtc,
    Long previousEmployeeId,
    Instant newStartUtc,
    Instant newEndUtc,
    Long newEmployeeId,
    Instant createdAtUtc
  ) {}

  public record ClaimRequestDto(
    Long claimId,
    Long shiftId,
    String branchId,
    String workLocationName,
    Instant plannedStartUtc,
    Instant plannedEndUtc,
    Integer plannedBreakMinutes,
    Long offeredShiftId,
    String offeredWorkLocationName,
    Instant offeredStartUtc,
    Instant offeredEndUtc,
    Integer offeredBreakMinutes,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String status,
    String note,
    String reviewedByUserId,
    String decisionNotes,
    Instant reviewedAtUtc,
    Instant createdAtUtc
  ) {}

  public record PublishResult(
    int publishedShiftCount,
    int versionNumber,
    boolean success,
    String messageVi,
    String messageDe,
    List<LaborLawChecker.Violation> warnings
  ) {}

  public List<ShiftTemplateEntity> listTemplates(String branchId) {
    if (branchId == null) {
      return em.createQuery("SELECT t FROM ShiftTemplateEntity t ORDER BY t.localStartTime", ShiftTemplateEntity.class).getResultList();
    }
    return em.createQuery("SELECT t FROM ShiftTemplateEntity t WHERE t.branchId = :b ORDER BY t.localStartTime", ShiftTemplateEntity.class)
      .setParameter("b", branchId)
      .getResultList();
  }

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

  public ShiftTemplateEntity createTemplate(ShiftTemplateEntity template) {
    validateAndNormalizeTemplate(template);
    template.templateId = null;
    em.persist(template);
    return template;
  }

  /** Updates an existing branch shift template after ArbZG break validation. */
  public ShiftTemplateEntity updateTemplate(Long templateId, ShiftTemplateEntity updated) {
    ShiftTemplateEntity existing = em.find(ShiftTemplateEntity.class, templateId);
    if (existing == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy mẫu ca cần cập nhật.");
    }
    if (updated == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mẫu ca không hợp lệ.");
    }
    updated.branchId = existing.branchId;
    validateAndNormalizeTemplate(updated);
    existing.templateCode = updated.templateCode;
    existing.templateName = updated.templateName;
    existing.localStartTime = updated.localStartTime;
    existing.localEndTime = updated.localEndTime;
    existing.endsNextDay = updated.endsNextDay;
    existing.defaultBreakMinutes = updated.defaultBreakMinutes;
    existing.requiredHeadcount = updated.requiredHeadcount;
    em.flush();
    return existing;
  }

  /** Deletes a shift template while detaching historical shift references safely. */
  public void deleteTemplate(Long templateId) {
    ShiftTemplateEntity existing = em.find(ShiftTemplateEntity.class, templateId);
    if (existing == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy mẫu ca cần xóa.");
    }
    List<ShiftScheduleEntity> linked = em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.templateId = :tid",
      ShiftScheduleEntity.class
    ).setParameter("tid", templateId).getResultList();
    for (ShiftScheduleEntity s : linked) {
      s.templateId = null;
    }
    em.remove(existing);
    em.flush();
  }

  private void validateAndNormalizeTemplate(ShiftTemplateEntity template) {
    if (template.branchId == null || template.branchId.isBlank() || em.find(Domain.Branch.class, template.branchId) == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chi nhánh mẫu ca không hợp lệ.");
    }
    if (template.templateCode == null || template.templateCode.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mã mẫu ca không được để trống.");
    }
    if (template.templateName == null || template.templateName.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên mẫu ca không được để trống.");
    }
    template.templateCode = trunc(template.templateCode.toUpperCase(Locale.ROOT), 40);
    template.templateName = trunc(template.templateName, 100);
    if (template.localStartTime == null || template.localEndTime == null || template.localStartTime.equals(template.localEndTime)
      || (!template.endsNextDay && !template.localEndTime.isAfter(template.localStartTime))
      || template.defaultBreakMinutes == null || template.defaultBreakMinutes < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giờ hoặc thời lượng nghỉ trong mẫu ca không hợp lệ.");
    }
    LocalDate refDay = LocalDate.of(2026, 1, 5);
    long templateDuration = java.time.Duration.between(
      refDay.atTime(template.localStartTime),
      (template.endsNextDay ? refDay.plusDays(1) : refDay).atTime(template.localEndTime)
    ).toMinutes();
    if (template.defaultBreakMinutes >= templateDuration) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thời lượng nghỉ mặc định phải nhỏ hơn tổng thời lượng ca.");
    }
    long templateNet = Math.max(0, templateDuration - template.defaultBreakMinutes);
    if (templateNet > 540 && template.defaultBreakMinutes < 45) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Vi phạm quy định giờ làm: Mẫu ca làm việc trên 9 giờ bắt buộc nghỉ tối thiểu 45 phút."
      );
    }
    if (templateNet > 360 && templateNet <= 540 && template.defaultBreakMinutes < 30) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Vi phạm quy định giờ làm: Mẫu ca làm việc trên 6 đến 9 giờ bắt buộc nghỉ tối thiểu 30 phút."
      );
    }
    if (template.requiredHeadcount == null || template.requiredHeadcount < 1 || template.requiredHeadcount > 50) {
      template.requiredHeadcount = 1;
    }
  }

  public List<ShiftDto> listShifts(String branchId, Instant startUtc, Instant endUtc, Long employeeId) {
    List<ShiftScheduleEntity> list = em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE (:b is null or s.branchId = :b) AND s.plannedStartUtc < :e AND s.plannedEndUtc > :s AND s.status IN ('DRAFT','OPEN','PUBLISHED') AND (:emp is null or (s.status='PUBLISHED' and s.employeeId=:emp)) ORDER BY s.plannedStartUtc ASC",
      ShiftScheduleEntity.class
    )
    .setParameter("b", branchId)
    .setParameter("emp", employeeId)
    .setParameter("s", startUtc)
    .setParameter("e", endUtc)
    .getResultList();

    return list.stream().map(this::toShiftDto).toList();
  }

  public List<ShiftDto> listOpenShifts(List<String> branchIds, Instant startUtc, Instant endUtc) {
    if (branchIds == null || branchIds.isEmpty()) return List.of();
    return em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.branchId IN :bs AND s.status = 'OPEN' AND s.employeeId IS NULL AND s.plannedStartUtc < :e AND s.plannedEndUtc > :s ORDER BY s.plannedStartUtc ASC",
      ShiftScheduleEntity.class
    )
    .setParameter("bs", branchIds)
    .setParameter("s", startUtc)
    .setParameter("e", endUtc)
    .getResultList()
    .stream().map(this::toShiftDto).toList();
  }

  private ShiftDto toShiftDto(ShiftScheduleEntity s) {
    EmployeeEntity emp = s.employeeId != null ? em.find(EmployeeEntity.class, s.employeeId) : null;
    String empName = emp != null ? emp.displayName : ("OPEN".equals(s.status) ? "Ca trống (Chưa gán)" : "ID: " + s.employeeId);
    String empCode = emp != null ? emp.employeeCode : ("OPEN".equals(s.status) ? "OPEN" : "");

    String tmplName = null;
    if (s.templateId != null) {
      ShiftTemplateEntity tmpl = em.find(ShiftTemplateEntity.class, s.templateId);
      if (tmpl != null) tmplName = tmpl.templateName;
    }

    String locName = null;
    if (s.workLocationId != null) {
      Domain.WorkLocation loc = em.find(Domain.WorkLocation.class, s.workLocationId);
      if (loc != null) locName = loc.name;
    }

    long dur = java.time.temporal.ChronoUnit.MINUTES.between(s.plannedStartUtc, s.plannedEndUtc);
    ZonedDateTime localStart = s.plannedStartUtc.atZone(BERLIN);
    ZonedDateTime localEndWorkDay = s.plannedEndUtc.minusNanos(1).atZone(BERLIN);
    boolean isSunday = localStart.getDayOfWeek() == java.time.DayOfWeek.SUNDAY
      || localEndWorkDay.getDayOfWeek() == java.time.DayOfWeek.SUNDAY;

    String posName = s.employeeId == null ? null : access.assignments(s.employeeId, localStart.toLocalDate()).stream()
      .filter(a -> s.branchId.equals(a.branchId) && a.positionId != null)
      .map(a -> em.find(PositionEntity.class, a.positionId)).filter(Objects::nonNull)
      .map(p -> p.positionNameDe).findFirst().orElse(null);

    return new ShiftDto(
      s.shiftId,
      s.employeeId,
      empCode,
      empName,
      s.branchId,
      s.workLocationId,
      locName,
      s.templateId,
      tmplName,
      s.plannedStartUtc,
      s.plannedEndUtc,
      s.plannedBreakMinutes,
      s.status,
      s.publishedAtUtc,
      s.versionNumber,
      s.lastChangeReason,
      dur,
      isSunday,
      posName
    );
  }

  public ShiftScheduleEntity createShift(String branchId, Long employeeId, Long templateId, Instant startUtc, Instant endUtc, Integer breakMinutes) {
    return createShift(branchId, employeeId, templateId, null, startUtc, endUtc, breakMinutes, null);
  }

  public ShiftScheduleEntity createShift(
    String branchId,
    Long employeeId,
    Long templateId,
    String workLocationId,
    Instant startUtc,
    Instant endUtc,
    Integer breakMinutes,
    String actorUserId
  ) {
    if (startUtc == null || endUtc == null || !endUtc.isAfter(startUtc)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giờ kết thúc ca phải sau giờ bắt đầu.");
    }
    if (templateId != null) {
      var template = em.find(ShiftTemplateEntity.class, templateId);
      if (template == null || !branchId.equals(template.branchId)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mẫu ca không thuộc chi nhánh.");
    }
    long durationMinutes = java.time.Duration.between(startUtc, endUtc).toMinutes();
    if (breakMinutes != null && (breakMinutes < 0 || breakMinutes >= durationMinutes))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thời lượng nghỉ không hợp lệ.");

    LocalDate startDay = startUtc.atZone(BERLIN).toLocalDate();
    LocalDate endDay = endUtc.minusNanos(1).atZone(BERLIN).toLocalDate();
    assertNotPastBerlinDate(startDay, "xếp lịch");
    String resolvedLocId = resolveWorkLocationId(branchId, employeeId, workLocationId, startDay);

    ShiftScheduleEntity shift = new ShiftScheduleEntity();
    shift.branchId = branchId;
    shift.workLocationId = resolvedLocId;
    shift.employeeId = employeeId;
    shift.templateId = templateId;
    shift.plannedStartUtc = startUtc;
    shift.plannedEndUtc = endUtc;
    shift.plannedBreakMinutes = breakMinutes != null ? breakMinutes : 30;
    shift.versionNumber = 1;

    if (employeeId == null) {
      shift.status = "OPEN";
      List<LaborLawChecker.Violation> violations = new ArrayList<>();
      lawChecker.validateSingleShift(shift, null, violations);
      assertNoBlockers(HttpStatus.BAD_REQUEST, "Vi phạm quy định giờ làm", violations);
      em.persist(shift);
      em.flush();
      recordRevision(shift, "CREATED", actorUserId, "Tạo ca trống (Open Shift)", null, null, null);
      return shift;
    }

    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId, LockModeType.PESSIMISTIC_WRITE);
    if (emp == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nhân viên không hợp lệ.");
    }
    if (!"ACTIVE".equalsIgnoreCase(emp.employmentStatus)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhân viên không ở trạng thái đang làm việc.");
    }
    if (emp.hireDate != null && startDay.isBefore(emp.hireDate)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ca làm việc nằm trước ngày vào làm của nhân viên.");
    }
    if (emp.terminationDate != null && endDay.isAfter(emp.terminationDate)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Ca làm việc vượt quá ngày nghỉ việc của nhân viên.");
    }
    if (!access.assignedTo(employeeId, branchId, startDay) || !access.assignedTo(employeeId, branchId, endDay)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Nhân viên không được phân công tại chi nhánh trong toàn bộ thời gian ca.");
    }
    ensureAvailable(employeeId, startUtc, endUtc);
    shift.status = "DRAFT";

    List<LaborLawChecker.Violation> violations = new ArrayList<>();
    lawChecker.validateSingleShift(shift, emp, violations);

    List<ShiftScheduleEntity> adjacentShifts = em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND s.status in ('DRAFT','PUBLISHED') AND s.plannedEndUtc > :prior AND s.plannedStartUtc < :post",
      ShiftScheduleEntity.class
    )
    .setParameter("e", employeeId)
    .setParameter("prior", startUtc.minus(24, java.time.temporal.ChronoUnit.HOURS))
    .setParameter("post", endUtc.plus(24, java.time.temporal.ChronoUnit.HOURS))
    .getResultList();

    for (ShiftScheduleEntity adj : adjacentShifts) {
      lawChecker.validateShiftPair(shift, adj, emp, violations);
    }
    lawChecker.validateAdditionalShift(shift, emp, violations);
    assertNoBlockers(HttpStatus.BAD_REQUEST, "Vi phạm quy định giờ làm", violations);

    em.persist(shift);
    em.flush();
    recordRevision(shift, "CREATED", actorUserId, "Tạo ca làm việc nháp", null, null, null);
    return shift;
  }

  public List<ShiftScheduleEntity> createRecurringShifts(
    String branchId,
    Long employeeId,
    Long templateId,
    String workLocationId,
    LocalDate startDate,
    LocalDate endDate,
    List<Integer> daysOfWeek,
    Integer headcount,
    String actorUserId
  ) {
    if (templateId == null || startDate == null || endDate == null || endDate.isBefore(startDate)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thông tin ca lặp và khoảng ngày không hợp lệ.");
    }
    if (java.time.temporal.ChronoUnit.DAYS.between(startDate, endDate) > 92) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng ngày tạo ca lặp tối đa 92 ngày mỗi lần.");
    }
    ShiftTemplateEntity template = em.find(ShiftTemplateEntity.class, templateId);
    if (template == null || !branchId.equals(template.branchId)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mẫu ca không thuộc chi nhánh.");
    }
    Set<Integer> allowedDays = (daysOfWeek == null || daysOfWeek.isEmpty())
      ? Set.of(1, 2, 3, 4, 5, 6, 7) : new HashSet<>(daysOfWeek);
    int slots = employeeId != null ? 1 : Math.max(1, Math.min(20, headcount != null ? headcount : (template.requiredHeadcount != null ? template.requiredHeadcount : 1)));

    List<ShiftScheduleEntity> created = new ArrayList<>();
    LocalDate todayBerlin = LocalDate.now(BERLIN);
    if (endDate.isBefore(todayBerlin)) {
      assertNotPastBerlinDate(endDate, "tạo lịch ca lặp");
    }
    for (LocalDate day = startDate; !day.isAfter(endDate); day = day.plusDays(1)) {
      if (!allowedDays.contains(day.getDayOfWeek().getValue())) continue;
      if (day.isBefore(todayBerlin)) {
        assertNotPastBerlinDate(day, "tạo lịch ca lặp");
      }
      Instant sUtc = day.atTime(template.localStartTime).atZone(BERLIN).toInstant();
      boolean overnight = template.endsNextDay || !template.localEndTime.isAfter(template.localStartTime);
      LocalDate eDate = overnight ? day.plusDays(1) : day;
      Instant eUtc = eDate.atTime(template.localEndTime).atZone(BERLIN).toInstant();
      for (int slot = 0; slot < slots; slot++) {
        created.add(createShift(branchId, employeeId, templateId, workLocationId, sUtc, eUtc, template.defaultBreakMinutes, actorUserId));
      }
    }
    if (created.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không có ngày nào trong khoảng đã chọn khớp với thứ trong tuần.");
    }
    return created;
  }

  public ShiftScheduleEntity updateShift(
    Long shiftId,
    Instant newStartUtc,
    Instant newEndUtc,
    Integer newBreakMinutes,
    String workLocationId,
    String changeReason,
    String actorUserId
  ) {
    ShiftScheduleEntity shift = em.find(ShiftScheduleEntity.class, shiftId, LockModeType.PESSIMISTIC_WRITE);
    if (shift == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca làm việc.");
    if ("CANCELLED".equals(shift.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể sửa ca đã hủy.");
    }
    long workedCount = em.createQuery("SELECT COUNT(t) FROM AttendanceTimesheetEntity t WHERE t.shiftId = :s", Long.class)
      .setParameter("s", shiftId).getSingleResult();
    if (workedCount > 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Ca làm việc đã phát sinh dữ liệu chấm công.");
    }
    if ("PUBLISHED".equals(shift.status) && (changeReason == null || changeReason.trim().length() < 5)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bắt buộc nhập lý do sửa ca đã công bố (tối thiểu 5 ký tự).");
    }

    Instant prevStart = shift.plannedStartUtc;
    Instant prevEnd = shift.plannedEndUtc;
    Long prevEmp = shift.employeeId;

    Instant targetStart = newStartUtc != null ? newStartUtc : shift.plannedStartUtc;
    Instant targetEnd = newEndUtc != null ? newEndUtc : shift.plannedEndUtc;
    int targetBreak = newBreakMinutes != null ? newBreakMinutes : shift.plannedBreakMinutes;
    long dur = java.time.Duration.between(targetStart, targetEnd).toMinutes();
    if (!targetEnd.isAfter(targetStart) || targetBreak < 0 || targetBreak >= dur) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giờ ca hoặc thời lượng nghỉ sau điều chỉnh không hợp lệ.");
    }

    LocalDate startDay = targetStart.atZone(BERLIN).toLocalDate();
    assertNotPastBerlinDate(startDay, "chuyển/sửa ca");
    if (workLocationId != null && !workLocationId.isBlank()) {
      shift.workLocationId = resolveWorkLocationId(shift.branchId, shift.employeeId, workLocationId, startDay);
    }

    shift.plannedStartUtc = targetStart;
    shift.plannedEndUtc = targetEnd;
    shift.plannedBreakMinutes = targetBreak;

    List<LaborLawChecker.Violation> violations = new ArrayList<>();
    if (shift.employeeId != null) {
      EmployeeEntity emp = em.find(EmployeeEntity.class, shift.employeeId, LockModeType.PESSIMISTIC_WRITE);
      ensureAvailable(shift.employeeId, targetStart, targetEnd);
      lawChecker.validateSingleShift(shift, emp, violations);
      List<ShiftScheduleEntity> adjacentShifts = em.createQuery(
        "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND s.shiftId <> :cur AND s.status IN ('DRAFT','PUBLISHED') AND s.plannedEndUtc > :prior AND s.plannedStartUtc < :post",
        ShiftScheduleEntity.class
      )
      .setParameter("e", shift.employeeId).setParameter("cur", shiftId)
      .setParameter("prior", targetStart.minus(24, java.time.temporal.ChronoUnit.HOURS))
      .setParameter("post", targetEnd.plus(24, java.time.temporal.ChronoUnit.HOURS))
      .getResultList();
      for (ShiftScheduleEntity adj : adjacentShifts) {
        lawChecker.validateShiftPair(shift, adj, emp, violations);
      }
      lawChecker.validateAdditionalShift(shift, emp, violations);
    } else {
      lawChecker.validateSingleShift(shift, null, violations);
    }
    assertNoBlockers(HttpStatus.BAD_REQUEST, "Vi phạm quy định giờ làm", violations);

    shift.versionNumber = (shift.versionNumber != null ? shift.versionNumber : 1) + 1;
    if (changeReason != null && !changeReason.isBlank()) {
      shift.lastChangeReason = trunc(changeReason, 500);
    }
    recordRevision(shift, "UPDATED", actorUserId, shift.lastChangeReason, prevStart, prevEnd, prevEmp);

    if ("PUBLISHED".equals(shift.status) && shift.employeeId != null) {
      NotificationEntity notif = new NotificationEntity();
      notif.recipientUserId = shift.employeeId;
      notif.notificationType = "SHIFT_UPDATED";
      notif.title = trunc("Lịch ca làm việc đã thay đổi (Phiên bản " + shift.versionNumber + ")", 180);
      notif.message = trunc("Ca ngày " + startDay + " đã được cập nhật. Lý do: " + shift.lastChangeReason, 500);
      notif.status = "UNREAD";
      em.persist(notif);
    }
    return shift;
  }

  public void deleteShift(Long shiftId) {
    deleteOrCancelShift(shiftId, null, null);
  }

  public void deleteOrCancelShift(Long shiftId, String reason, String actorUserId) {
    ShiftScheduleEntity s = em.find(ShiftScheduleEntity.class, shiftId, LockModeType.PESSIMISTIC_WRITE);
    if (s == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca làm việc cần xóa.");
    long workedCount = em.createQuery("SELECT COUNT(t) FROM AttendanceTimesheetEntity t WHERE t.shiftId = :s", Long.class)
      .setParameter("s", shiftId).getSingleResult();
    if (workedCount > 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Ca làm việc đã phát sinh dữ liệu chấm công.");
    }
    if ("DRAFT".equals(s.status) || "OPEN".equals(s.status)) {
      List<ShiftClaimRequestEntity> pendingClaims = em.createQuery(
        "SELECT c FROM ShiftClaimRequestEntity c WHERE c.shiftId = :s AND c.status = 'PENDING_MANAGER'",
        ShiftClaimRequestEntity.class
      ).setParameter("s", shiftId).getResultList();
      for (ShiftClaimRequestEntity c : pendingClaims) {
        c.status = "CANCELLED";
        c.decisionNotes = "Ca trống đã bị quản lý gỡ bỏ";
        c.reviewedAtUtc = Instant.now();
      }
      em.remove(s);
      return;
    }
    if (!"PUBLISHED".equals(s.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Chỉ có thể xóa ca nháp/trống hoặc hủy ca đã công bố.");
    }
    if (reason == null || reason.trim().length() < 5) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bắt buộc nhập lý do hủy ca đã công bố (tối thiểu 5 ký tự).");
    }
    Instant prevStart = s.plannedStartUtc;
    Instant prevEnd = s.plannedEndUtc;
    Long prevEmp = s.employeeId;

    s.status = "CANCELLED";
    s.lastChangeReason = trunc(reason, 500);
    s.versionNumber = (s.versionNumber != null ? s.versionNumber : 1) + 1;
    recordRevision(s, "CANCELLED", actorUserId, s.lastChangeReason, prevStart, prevEnd, prevEmp);

    if (s.employeeId != null) {
      NotificationEntity notif = new NotificationEntity();
      notif.recipientUserId = s.employeeId;
      notif.notificationType = "SHIFT_CANCELLED";
      notif.title = "Ca làm việc đã bị hủy";
      notif.message = trunc("Ca ngày " + s.plannedStartUtc.atZone(BERLIN).toLocalDate() + " đã bị hủy. Lý do: " + s.lastChangeReason, 500);
      notif.status = "UNREAD";
      em.persist(notif);
    }
  }

  public PublishResult publishSchedule(String branchId, Instant startUtc, Instant endUtc, String publishedByUserId, String changeReason) {
    if (!endUtc.isAfter(startUtc)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng lịch không hợp lệ.");
    em.find(Domain.Branch.class, branchId, LockModeType.PESSIMISTIC_WRITE);
    // 1. Run full German labor law validation
    LaborLawChecker.CheckSummary summary = lawChecker.validateSchedule(branchId, startUtc, endUtc);
    if (!summary.validForPublish()) {
      StringBuilder sb = new StringBuilder("Không thể công bố lịch do có vi phạm bắt buộc về giờ làm:\n");
      for (LaborLawChecker.Violation v : summary.violations()) {
        if ("BLOCKER".equals(v.severity())) {
          sb.append("• ").append(v.messageVi()).append("\n");
        }
      }
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, sb.toString());
    }

    // 2. Transition all DRAFT shifts starting in range to PUBLISHED (supports Sunday -> Monday overnight shifts)
    List<ShiftScheduleEntity> shifts = em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.branchId = :b AND s.plannedStartUtc >= :s AND s.plannedStartUtc < :e AND s.status = 'DRAFT'",
      ShiftScheduleEntity.class
    )
    .setParameter("b", branchId)
    .setParameter("s", startUtc)
    .setParameter("e", endUtc)
    .getResultList();

    Instant now = Instant.now();
    Set<Long> affectedEmployees = new HashSet<>();
    int maxVersion = 1;

    for (ShiftScheduleEntity s : shifts) {
      s.status = "PUBLISHED";
      s.publishedAtUtc = now;
      s.versionNumber = s.versionNumber != null ? s.versionNumber + 1 : 1;
      if (changeReason != null && !changeReason.isBlank()) {
        s.lastChangeReason = trunc(changeReason, 500);
      }
      if (s.versionNumber > maxVersion) maxVersion = s.versionNumber;
      if (s.employeeId != null) affectedEmployees.add(s.employeeId);
      recordRevision(s, "PUBLISHED", publishedByUserId, changeReason, s.plannedStartUtc, s.plannedEndUtc, s.employeeId);
    }

    complianceService.syncBranchCompliance(
      branchId,
      startUtc.atZone(BERLIN).toLocalDate(),
      endUtc.minusNanos(1).atZone(BERLIN).toLocalDate()
    );

    // 3. Send notifications to affected employees
    for (Long empId : affectedEmployees) {
      NotificationEntity notif = new NotificationEntity();
      notif.recipientUserId = empId;
      notif.notificationType = "SCHEDULE_PUBLISHED";
      notif.title = trunc("Lịch làm việc đã được công bố (Phiên bản " + maxVersion + ")", 180);
      notif.message = trunc(
        (changeReason != null && !changeReason.isBlank())
          ? "Quản lý đã công bố lịch ca làm việc. Ghi chú thay đổi: " + changeReason
          : "Lịch ca làm việc mới đã được phát hành chính thức. Vui lòng kiểm tra ca trực của bạn.",
        500
      );
      notif.status = "UNREAD";
      em.persist(notif);
    }

    List<LaborLawChecker.Violation> warnings = summary.violations().stream()
      .filter(v -> "WARNING".equals(v.severity()))
      .toList();

    return new PublishResult(
      shifts.size(),
      maxVersion,
      true,
      "Đã công bố thành công " + shifts.size() + " ca làm việc (Phiên bản " + maxVersion + ").",
      shifts.size() + " Schichten erfolgreich veröffentlicht (Version " + maxVersion + ").",
      warnings
    );
  }

  public ShiftSwapRequestEntity requestSwap(Long sourceShiftId, Long targetEmployeeId, Long requestingEmployeeId, String reason) {
    ShiftScheduleEntity shift = em.find(ShiftScheduleEntity.class, sourceShiftId);
    if (shift == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca làm việc cần đổi.");
    }
    if (!"PUBLISHED".equals(shift.status) || !shift.employeeId.equals(requestingEmployeeId) || Objects.equals(targetEmployeeId, requestingEmployeeId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn chỉ có thể yêu cầu đổi ca của chính mình.");
    }
    if (!shift.plannedStartUtc.isAfter(Instant.now())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể yêu cầu đổi ca đã bắt đầu hoặc đã kết thúc.");
    }
    long workedCount = em.createQuery(
      "SELECT COUNT(t) FROM AttendanceTimesheetEntity t WHERE t.shiftId = :s",
      Long.class
    ).setParameter("s", sourceShiftId).getSingleResult();
    if (workedCount > 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Ca làm việc này đã phát sinh dữ liệu chấm công.");
    }
    EmployeeEntity targetEmp = targetEmployeeId == null ? null : em.find(EmployeeEntity.class, targetEmployeeId);
    if (targetEmp == null || !"ACTIVE".equalsIgnoreCase(targetEmp.employmentStatus)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhân viên nhận ca không hợp lệ hoặc không còn làm việc.");
    }
    LocalDate startDay = shift.plannedStartUtc.atZone(BERLIN).toLocalDate();
    LocalDate endDay = shift.plannedEndUtc.minusNanos(1).atZone(BERLIN).toLocalDate();
    if ((targetEmp.hireDate != null && startDay.isBefore(targetEmp.hireDate))
      || (targetEmp.terminationDate != null && endDay.isAfter(targetEmp.terminationDate))) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Ngày hiệu lực hợp đồng của nhân viên nhận ca không khớp với ca này.");
    }
    if (!access.assignedTo(targetEmployeeId, shift.branchId, startDay) || !access.assignedTo(targetEmployeeId, shift.branchId, endDay)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Nhân viên nhận ca không thuộc chi nhánh trong thời gian ca này.");
    }
    ensureAvailable(targetEmployeeId, shift.plannedStartUtc, shift.plannedEndUtc);
    if (busyScheduleService.hasHardBusyConflict(targetEmployeeId, shift.plannedStartUtc, shift.plannedEndUtc)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Đồng nghiệp được chọn đã đăng ký lịch bận bắt buộc trong khung giờ này.");
    }

    long pendingCount = em.createQuery(
      "SELECT COUNT(r) FROM ShiftSwapRequestEntity r WHERE r.sourceShiftId = :s AND r.status = 'PENDING'",
      Long.class
    ).setParameter("s", sourceShiftId).getSingleResult();
    if (pendingCount > 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Ca làm việc này đang có yêu cầu đổi ca chờ duyệt.");
    }

    ShiftSwapRequestEntity req = new ShiftSwapRequestEntity();
    req.sourceShiftId = sourceShiftId;
    req.targetEmployeeId = targetEmployeeId;
    req.requestedByEmployeeId = requestingEmployeeId;
    req.reason = trunc(reason, 500);
    req.status = "PENDING";
    req.createdAtUtc = Instant.now();
    em.persist(req);

    // Notify target employee
    NotificationEntity notif = new NotificationEntity();
    notif.recipientUserId = targetEmployeeId;
    notif.notificationType = "SWAP_REQUESTED";
    notif.title = "Yêu cầu đổi ca làm việc";
    notif.message = trunc("Đồng nghiệp đề nghị đổi ca với bạn. Lý do: " + (reason != null && !reason.isBlank() ? reason : "Không có"), 500);
    notif.status = "UNREAD";
    em.persist(notif);

    return req;
  }

  public void approveSwap(Long swapRequestId, String managerUserId, String decisionReason) {
    ShiftSwapRequestEntity req = em.find(ShiftSwapRequestEntity.class, swapRequestId, LockModeType.PESSIMISTIC_WRITE);
    if (req == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu đổi ca.");
    if (!"PENDING".equals(req.status)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Yêu cầu đổi ca không ở trạng thái chờ duyệt.");

    Long selfEmpId = access.selfEmployee();
    if (selfEmpId != null && (selfEmpId.equals(req.requestedByEmployeeId) || selfEmpId.equals(req.targetEmployeeId))) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Không thể tự phê duyệt yêu cầu đổi ca liên quan đến chính mình.");
    }

    // Lock source shift with PESSIMISTIC_WRITE to prevent race condition / double swaps
    ShiftScheduleEntity shift = em.find(ShiftScheduleEntity.class, req.sourceShiftId, LockModeType.PESSIMISTIC_WRITE);
    LocalDate startDay = shift != null ? shift.plannedStartUtc.atZone(BERLIN).toLocalDate() : null;
    LocalDate endDay = shift != null ? shift.plannedEndUtc.minusNanos(1).atZone(BERLIN).toLocalDate() : null;
    if (shift == null || !"PUBLISHED".equals(shift.status) || !shift.employeeId.equals(req.requestedByEmployeeId)
      || !access.assignedTo(req.targetEmployeeId, shift.branchId, startDay)
      || !access.assignedTo(req.targetEmployeeId, shift.branchId, endDay)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Ca làm việc không còn khả dụng để đổi.");
    }
    long workedCount = em.createQuery(
      "SELECT COUNT(t) FROM AttendanceTimesheetEntity t WHERE t.shiftId = :s",
      Long.class
    ).setParameter("s", shift.shiftId).getSingleResult();
    if (workedCount > 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Ca làm việc đã phát sinh dữ liệu chấm công.");
    }

    // Verify German labor law for target employee with this new shift!
    EmployeeEntity targetEmp = em.find(EmployeeEntity.class, req.targetEmployeeId, LockModeType.PESSIMISTIC_WRITE);
    if (targetEmp == null || !"ACTIVE".equalsIgnoreCase(targetEmp.employmentStatus)
      || (targetEmp.hireDate != null && startDay.isBefore(targetEmp.hireDate))
      || (targetEmp.terminationDate != null && endDay.isAfter(targetEmp.terminationDate))) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhân viên nhận ca không còn đủ điều kiện làm việc.");
    }
    ensureAvailable(req.targetEmployeeId, shift.plannedStartUtc, shift.plannedEndUtc);

    ShiftScheduleEntity candidate = new ShiftScheduleEntity();
    candidate.shiftId = shift.shiftId;
    candidate.branchId = shift.branchId;
    candidate.employeeId = req.targetEmployeeId;
    candidate.plannedStartUtc = shift.plannedStartUtc;
    candidate.plannedEndUtc = shift.plannedEndUtc;
    candidate.plannedBreakMinutes = shift.plannedBreakMinutes;

    List<LaborLawChecker.Violation> violations = new ArrayList<>();
    lawChecker.validateSingleShift(candidate, targetEmp, violations);

    // Check adjacent rest period for target employee
    List<ShiftScheduleEntity> adjacentShifts = em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND s.status IN ('DRAFT','PUBLISHED') AND s.plannedEndUtc > :prior AND s.plannedStartUtc < :post",
      ShiftScheduleEntity.class
    )
    .setParameter("e", req.targetEmployeeId)
    .setParameter("prior", shift.plannedStartUtc.minus(24, java.time.temporal.ChronoUnit.HOURS))
    .setParameter("post", shift.plannedEndUtc.plus(24, java.time.temporal.ChronoUnit.HOURS))
    .getResultList();

    for (ShiftScheduleEntity adj : adjacentShifts) {
      lawChecker.validateShiftPair(candidate, adj, targetEmp, violations);
    }
    lawChecker.validateAdditionalShift(candidate, targetEmp, violations);

    assertNoBlockers(HttpStatus.CONFLICT, "Không thể phê duyệt đổi ca do nhân viên nhận ca sẽ vi phạm quy định giờ làm", violations);

    // Perform the swap
    Long oldEmpId = shift.employeeId;
    shift.employeeId = req.targetEmployeeId;
    shift.versionNumber = shift.versionNumber != null ? shift.versionNumber + 1 : 1;
    recordRevision(shift, "SWAPPED", managerUserId, decisionReason != null ? decisionReason : req.reason, shift.plannedStartUtc, shift.plannedEndUtc, oldEmpId);

    req.status = "APPROVED";
    req.reviewedByUserId = managerUserId;

    // Send notifications to both employees
    NotificationEntity n1 = new NotificationEntity();
    n1.recipientUserId = oldEmpId;
    n1.notificationType = "SWAP_APPROVED";
    n1.title = "Đổi ca thành công";
    n1.message = trunc(
      decisionReason != null && !decisionReason.isBlank()
        ? "Yêu cầu đổi ca của bạn đã được phê duyệt. Ghi chú: " + decisionReason
        : "Yêu cầu đổi ca của bạn đã được quản lý phê duyệt.",
      500
    );
    em.persist(n1);

    NotificationEntity n2 = new NotificationEntity();
    n2.recipientUserId = req.targetEmployeeId;
    n2.notificationType = "SWAP_APPROVED";
    n2.title = "Phân công ca mới sau khi đổi ca";
    n2.message = "Bạn đã được phân công ca làm việc mới theo yêu cầu đổi ca đã duyệt.";
    em.persist(n2);
  }

  public void rejectSwap(Long swapRequestId, String managerUserId, String decisionReason) {
    ShiftSwapRequestEntity req = em.find(ShiftSwapRequestEntity.class, swapRequestId, LockModeType.PESSIMISTIC_WRITE);
    if (req == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu đổi ca.");
    Long selfEmpId = access.selfEmployee();
    if (selfEmpId != null && (selfEmpId.equals(req.requestedByEmployeeId) || selfEmpId.equals(req.targetEmployeeId))) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Không thể tự từ chối yêu cầu đổi ca liên quan đến chính mình.");
    }

    if (!"PENDING".equals(req.status)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Yêu cầu đã được xử lý.");
    req.status = "REJECTED";
    req.reviewedByUserId = managerUserId;

    NotificationEntity n = new NotificationEntity();
    n.recipientUserId = req.requestedByEmployeeId;
    n.notificationType = "SWAP_REJECTED";
    n.title = "Yêu cầu đổi ca bị từ chối";
    n.message = trunc("Quản lý đã từ chối yêu cầu đổi ca. Lý do: " + (decisionReason != null && !decisionReason.isBlank() ? decisionReason : "Không phù hợp điều kiện vận hành"), 500);
    em.persist(n);
  }

  private void ensureAvailable(Long employee, Instant start, Instant end) {
    LocalDate from = start.atZone(BERLIN).toLocalDate();
    LocalDate to = end.minusNanos(1).atZone(BERLIN).toLocalDate();
    long approvedLeave = em.createQuery("""
      select count(r) from LeaveRequestEntity r where r.employeeId=:employee and r.status='APPROVED'
      and r.startDate<=:to and r.endDate>=:from
      """, Long.class).setParameter("employee", employee)
      .setParameter("from", from).setParameter("to", to).getSingleResult();
    long sickLeave = em.createQuery("""
      select count(a) from SicknessAbsenceEntity a where a.employeeId=:employee and a.verificationStatus<>'REJECTED'
      and a.startDate<=:to and a.endDate>=:from
      """, Long.class).setParameter("employee", employee)
      .setParameter("from", from).setParameter("to", to).getSingleResult();
    long compRest = em.createQuery("""
      select count(c) from CompensatoryRestDayEntity c where c.employeeId=:employee
      and c.restDate is not null and c.restDate<=:to and c.restDate>=:from
      and c.status in ('PENDING','SCHEDULED','COMPLETED')
      """, Long.class).setParameter("employee", employee)
      .setParameter("from", from).setParameter("to", to).getSingleResult();
    if (approvedLeave + sickLeave > 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhân viên có lịch nghỉ trùng ca.");
    if (compRest > 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhân viên có ngày nghỉ bù ArbZG trùng ca.");
  }

  private String trunc(String value, int max) {
    if (value == null) return "";
    String s = value.trim();
    return s.length() > max ? s.substring(0, max) : s;
  }

  public record SwapRequestDto(
    Long swapRequestId,
    Long sourceShiftId,
    Long targetEmployeeId,
    String targetEmployeeName,
    Long requestedByEmployeeId,
    String requestedByEmployeeName,
    String reason,
    String status,
    String reviewedByUserId,
    Instant createdAtUtc
  ) {}

  public List<SwapRequestDto> listSwapRequests(String branchId, Long employee) {
    List<ShiftSwapRequestEntity> list = em.createQuery("""
      select r from ShiftSwapRequestEntity r, ShiftScheduleEntity s where r.sourceShiftId=s.shiftId
      and (:branch is null or s.branchId=:branch)
      and (:employee is null or r.requestedByEmployeeId=:employee or r.targetEmployeeId=:employee)
      order by r.createdAtUtc desc
      """, ShiftSwapRequestEntity.class).setParameter("branch", branchId)
      .setParameter("employee", employee).setMaxResults(50).getResultList();
    Map<Long, String> names = new HashMap<>();
    return list.stream().map(r -> {
      String targetName = names.computeIfAbsent(r.targetEmployeeId, id -> {
        EmployeeEntity e = em.find(EmployeeEntity.class, id);
        return e != null ? e.displayName : null;
      });
      String requesterName = names.computeIfAbsent(r.requestedByEmployeeId, id -> {
        EmployeeEntity e = em.find(EmployeeEntity.class, id);
        return e != null ? e.displayName : null;
      });
      return new SwapRequestDto(
        r.swapRequestId,
        r.sourceShiftId,
        r.targetEmployeeId,
        targetName,
        r.requestedByEmployeeId,
        requesterName,
        r.reason,
        r.status,
        r.reviewedByUserId,
        r.createdAtUtc
      );
    }).toList();
  }

  // --- F03.05: OPEN SHIFTS & MANAGER-APPROVED CLAIMS (AC06 / D04) ---

  public ShiftClaimRequestEntity claimOpenShift(Long shiftId, Long employeeId, String note) {
    return claimOpenShift(shiftId, employeeId, note, null);
  }

  /** Submits an employee request to claim an open shift, optionally offering an existing published shift in exchange. */
  public ShiftClaimRequestEntity claimOpenShift(Long shiftId, Long employeeId, String note, Long offeredShiftId) {
    ShiftScheduleEntity shift = em.find(ShiftScheduleEntity.class, shiftId, LockModeType.PESSIMISTIC_WRITE);
    if (shift == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca trống.");
    if (!"OPEN".equals(shift.status) || shift.employeeId != null) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Ca làm việc này không còn mở để đăng ký nhận.");
    }
    Instant now = Instant.now();
    if (!shift.plannedStartUtc.isAfter(now)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể đăng ký ca đã bắt đầu hoặc đã qua.");
    }
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    if (emp == null || !"ACTIVE".equalsIgnoreCase(emp.employmentStatus)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Hồ sơ nhân viên không hợp lệ.");
    }
    LocalDate startDay = shift.plannedStartUtc.atZone(BERLIN).toLocalDate();
    LocalDate endDay = shift.plannedEndUtc.minusNanos(1).atZone(BERLIN).toLocalDate();
    if (!access.assignedTo(employeeId, shift.branchId, startDay) || !access.assignedTo(employeeId, shift.branchId, endDay)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không được phân công tại chi nhánh của ca trống này.");
    }
    ensureAvailable(employeeId, shift.plannedStartUtc, shift.plannedEndUtc);
    if (busyScheduleService.hasHardBusyConflict(employeeId, shift.plannedStartUtc, shift.plannedEndUtc)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Khung giờ ca trống này trùng với lịch bận bắt buộc bạn đã đăng ký.");
    }

    if (offeredShiftId != null) {
      if (offeredShiftId.equals(shiftId)) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ca đề nghị đổi không thể trùng với ca trống đang đăng ký.");
      }
      ShiftScheduleEntity offered = em.find(ShiftScheduleEntity.class, offeredShiftId, LockModeType.PESSIMISTIC_WRITE);
      if (offered == null) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca làm việc bạn muốn đổi.");
      }
      if (!employeeId.equals(offered.employeeId)) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn chỉ có thể đề nghị đổi ca làm việc của chính mình.");
      }
      if (!"PUBLISHED".equals(offered.status)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Chỉ có thể đề nghị đổi các ca đã được công bố.");
      }
      if (!offered.plannedStartUtc.isAfter(now)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể đổi ca đã bắt đầu hoặc đã qua.");
      }
      long pendingSwapOnOffered = em.createQuery(
        "SELECT COUNT(r) FROM ShiftSwapRequestEntity r WHERE r.sourceShiftId = :osid AND r.status = 'PENDING'",
        Long.class
      ).setParameter("osid", offeredShiftId).getSingleResult();
      long pendingClaimOnOffered = em.createQuery(
        "SELECT COUNT(c) FROM ShiftClaimRequestEntity c WHERE c.offeredShiftId = :osid AND c.status = 'PENDING_MANAGER'",
        Long.class
      ).setParameter("osid", offeredShiftId).getSingleResult();
      if (pendingSwapOnOffered + pendingClaimOnOffered > 0) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Ca này đang nằm trong một yêu cầu đổi hoặc nhận ca khác chờ duyệt.");
      }
    }

    long dupClaim = em.createQuery(
      "SELECT COUNT(c) FROM ShiftClaimRequestEntity c WHERE c.shiftId = :s AND c.employeeId = :e AND c.status = 'PENDING_MANAGER'",
      Long.class
    ).setParameter("s", shiftId).setParameter("e", employeeId).getSingleResult();
    if (dupClaim > 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Bạn đã gửi yêu cầu nhận ca này trước đó.");
    }

    ShiftClaimRequestEntity claim = new ShiftClaimRequestEntity();
    claim.shiftId = shiftId;
    claim.offeredShiftId = offeredShiftId;
    claim.branchId = shift.branchId;
    claim.employeeId = employeeId;
    claim.status = "PENDING_MANAGER";
    claim.note = note != null && !note.isBlank() ? trunc(note, 500) : null;
    claim.createdAtUtc = now;
    em.persist(claim);
    return claim;
  }

  public List<ClaimRequestDto> listClaimRequests(String branchId, Long employeeId) {
    List<ShiftClaimRequestEntity> list = em.createQuery(
      "SELECT c FROM ShiftClaimRequestEntity c WHERE (:b IS NULL OR c.branchId = :b) AND (:e IS NULL OR c.employeeId = :e) ORDER BY c.createdAtUtc DESC",
      ShiftClaimRequestEntity.class
    ).setParameter("b", branchId).setParameter("e", employeeId).setMaxResults(100).getResultList();

    return list.stream().map(c -> {
      ShiftScheduleEntity shift = em.find(ShiftScheduleEntity.class, c.shiftId);
      ShiftScheduleEntity offered = c.offeredShiftId != null ? em.find(ShiftScheduleEntity.class, c.offeredShiftId) : null;
      EmployeeEntity emp = em.find(EmployeeEntity.class, c.employeeId);
      Domain.WorkLocation loc = (shift != null && shift.workLocationId != null)
        ? em.find(Domain.WorkLocation.class, shift.workLocationId) : null;
      Domain.WorkLocation offeredLoc = (offered != null && offered.workLocationId != null)
        ? em.find(Domain.WorkLocation.class, offered.workLocationId) : null;
      return new ClaimRequestDto(
        c.claimId, c.shiftId, c.branchId,
        loc != null ? loc.name : null,
        shift != null ? shift.plannedStartUtc : null,
        shift != null ? shift.plannedEndUtc : null,
        shift != null ? shift.plannedBreakMinutes : null,
        c.offeredShiftId,
        offeredLoc != null ? offeredLoc.name : null,
        offered != null ? offered.plannedStartUtc : null,
        offered != null ? offered.plannedEndUtc : null,
        offered != null ? offered.plannedBreakMinutes : null,
        c.employeeId,
        emp != null ? emp.employeeCode : "",
        emp != null ? emp.displayName : "#" + c.employeeId,
        c.status, c.note, c.reviewedByUserId, c.decisionNotes, c.reviewedAtUtc, c.createdAtUtc
      );
    }).toList();
  }

  public ShiftClaimRequestEntity approveClaimRequest(Long claimId, String managerUserId, Long selfEmpId, String notes) {
    ShiftClaimRequestEntity claim = em.find(ShiftClaimRequestEntity.class, claimId, LockModeType.PESSIMISTIC_WRITE);
    if (claim == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu nhận ca.");
    if (!"PENDING_MANAGER".equals(claim.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Yêu cầu nhận ca đã được xử lý trước đó.");
    }
    if (selfEmpId != null && selfEmpId.equals(claim.employeeId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SoD: Không thể tự phê duyệt nhận ca trống của chính mình.");
    }

    ShiftScheduleEntity shift = em.find(ShiftScheduleEntity.class, claim.shiftId, LockModeType.PESSIMISTIC_WRITE);
    if (shift == null || !"OPEN".equals(shift.status) || shift.employeeId != null) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Ca trống này đã được giao cho nhân viên khác hoặc không còn khả dụng.");
    }

    Instant now = Instant.now();
    ShiftScheduleEntity offeredShift = null;
    if (claim.offeredShiftId != null) {
      offeredShift = em.find(ShiftScheduleEntity.class, claim.offeredShiftId, LockModeType.PESSIMISTIC_WRITE);
      if (offeredShift == null || !"PUBLISHED".equals(offeredShift.status)
        || !claim.employeeId.equals(offeredShift.employeeId)
        || !offeredShift.plannedStartUtc.isAfter(now)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Ca nhân viên đề nghị đổi không còn hợp lệ hoặc đã thay đổi.");
      }
    }

    EmployeeEntity targetEmp = em.find(EmployeeEntity.class, claim.employeeId, LockModeType.PESSIMISTIC_WRITE);
    LocalDate startDay = shift.plannedStartUtc.atZone(BERLIN).toLocalDate();
    LocalDate endDay = shift.plannedEndUtc.minusNanos(1).atZone(BERLIN).toLocalDate();
    if (targetEmp == null || !"ACTIVE".equalsIgnoreCase(targetEmp.employmentStatus)
      || !access.assignedTo(claim.employeeId, shift.branchId, startDay)
      || !access.assignedTo(claim.employeeId, shift.branchId, endDay)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhân viên không còn đủ điều kiện làm việc tại chi nhánh.");
    }
    ensureAvailable(claim.employeeId, shift.plannedStartUtc, shift.plannedEndUtc);

    ShiftScheduleEntity candidate = new ShiftScheduleEntity();
    candidate.shiftId = shift.shiftId;
    candidate.branchId = shift.branchId;
    candidate.workLocationId = shift.workLocationId;
    candidate.employeeId = claim.employeeId;
    candidate.plannedStartUtc = shift.plannedStartUtc;
    candidate.plannedEndUtc = shift.plannedEndUtc;
    candidate.plannedBreakMinutes = shift.plannedBreakMinutes;

    List<LaborLawChecker.Violation> violations = new ArrayList<>();
    lawChecker.validateSingleShift(candidate, targetEmp, violations);
    List<ShiftScheduleEntity> adjacent = em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND s.status IN ('DRAFT','PUBLISHED') AND s.plannedEndUtc > :prior AND s.plannedStartUtc < :post",
      ShiftScheduleEntity.class
    )
    .setParameter("e", claim.employeeId)
    .setParameter("prior", shift.plannedStartUtc.minus(24, java.time.temporal.ChronoUnit.HOURS))
    .setParameter("post", shift.plannedEndUtc.plus(24, java.time.temporal.ChronoUnit.HOURS))
    .getResultList();
    for (ShiftScheduleEntity adj : adjacent) {
      if (offeredShift != null && offeredShift.shiftId.equals(adj.shiftId)) continue;
      lawChecker.validateShiftPair(candidate, adj, targetEmp, violations);
    }
    lawChecker.validateAdditionalShift(candidate, targetEmp, violations, offeredShift != null ? offeredShift.shiftId : null);
    assertNoBlockers(HttpStatus.CONFLICT, "Không thể duyệt nhận ca do vi phạm quy định giờ làm", violations);

    shift.employeeId = claim.employeeId;
    shift.status = "PUBLISHED";
    shift.publishedAtUtc = now;
    shift.versionNumber = (shift.versionNumber != null ? shift.versionNumber : 1) + 1;
    shift.lastChangeReason = trunc(
      notes != null && !notes.isBlank()
        ? notes
        : (offeredShift != null ? "Phê duyệt đổi sang ca trống" : "Phê duyệt nhận ca trống"),
      500
    );

    claim.status = "APPROVED";
    claim.reviewedByUserId = managerUserId;
    claim.decisionNotes = shift.lastChangeReason;
    claim.reviewedAtUtc = now;

    if (offeredShift != null) {
      Long prevEmpId = offeredShift.employeeId;
      offeredShift.employeeId = null;
      offeredShift.status = "OPEN";
      offeredShift.versionNumber = (offeredShift.versionNumber != null ? offeredShift.versionNumber : 1) + 1;
      offeredShift.lastChangeReason = trunc("Trả về sàn ca trống khi đổi sang ca #" + shift.shiftId, 500);
      recordRevision(
        offeredShift,
        "RETURNED_TO_OPEN",
        managerUserId,
        offeredShift.lastChangeReason,
        offeredShift.plannedStartUtc,
        offeredShift.plannedEndUtc,
        prevEmpId
      );
    }

    // Auto-reject any competing pending claim requests on the same open shift (D04 / AC06)
    List<ShiftClaimRequestEntity> competing = em.createQuery(
      "SELECT c FROM ShiftClaimRequestEntity c WHERE c.shiftId = :s AND c.claimId <> :cur AND c.status = 'PENDING_MANAGER'",
      ShiftClaimRequestEntity.class
    ).setParameter("s", shift.shiftId).setParameter("cur", claimId).getResultList();
    for (ShiftClaimRequestEntity other : competing) {
      other.status = "REJECTED";
      other.reviewedByUserId = managerUserId;
      other.decisionNotes = "Ca trống đã được giao cho nhân viên khác.";
      other.reviewedAtUtc = now;
    }

    recordRevision(shift, "CLAIMED", managerUserId, claim.decisionNotes, shift.plannedStartUtc, shift.plannedEndUtc, null);

    NotificationEntity notif = new NotificationEntity();
    notif.recipientUserId = claim.employeeId;
    notif.notificationType = "OPEN_SHIFT_APPROVED";
    if (offeredShift != null) {
      LocalDate offeredDay = offeredShift.plannedStartUtc.atZone(BERLIN).toLocalDate();
      notif.title = "Yêu cầu đổi sang ca trống được phê duyệt";
      notif.message = trunc(
        "Bạn đã được chuyển từ ca ngày " + offeredDay + " sang ca ngày " + startDay + "; ca cũ đã được trả về sàn ca trống.",
        500
      );
      LocalDate offeredEndDay = offeredShift.plannedEndUtc.minusNanos(1).atZone(BERLIN).toLocalDate();
      complianceService.syncBranchCompliance(offeredShift.branchId, offeredDay, offeredEndDay);
    } else {
      notif.title = "Đăng ký nhận ca trống được phê duyệt";
      notif.message = trunc("Bạn đã được phân công ca ngày " + startDay + " (" + shift.lastChangeReason + ").", 500);
    }
    notif.status = "UNREAD";
    em.persist(notif);

    complianceService.syncBranchCompliance(shift.branchId, startDay, endDay);
    return claim;
  }

  public ShiftClaimRequestEntity rejectClaimRequest(Long claimId, String managerUserId, Long selfEmpId, String notes) {
    ShiftClaimRequestEntity claim = em.find(ShiftClaimRequestEntity.class, claimId, LockModeType.PESSIMISTIC_WRITE);
    if (claim == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu nhận ca.");
    if (!"PENDING_MANAGER".equals(claim.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Yêu cầu nhận ca đã được xử lý.");
    }
    if (selfEmpId != null && selfEmpId.equals(claim.employeeId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SoD: Không thể tự xử lý yêu cầu nhận ca của chính mình.");
    }
    claim.status = "REJECTED";
    claim.reviewedByUserId = managerUserId;
    claim.decisionNotes = trunc(notes != null && !notes.isBlank() ? notes : "Từ chối phân công ca trống", 500);
    claim.reviewedAtUtc = Instant.now();

    NotificationEntity notif = new NotificationEntity();
    notif.recipientUserId = claim.employeeId;
    notif.notificationType = "OPEN_SHIFT_REJECTED";
    notif.title = "Yêu cầu nhận ca trống bị từ chối";
    notif.message = trunc("Quản lý đã từ chối yêu cầu nhận ca: " + claim.decisionNotes, 500);
    notif.status = "UNREAD";
    em.persist(notif);
    return claim;
  }

  public List<ShiftRevisionDto> listShiftRevisions(String branchId) {
    return em.createQuery(
      "SELECT r FROM ShiftRevisionEntity r WHERE (:b IS NULL OR r.branchId = :b) ORDER BY r.createdAtUtc DESC, r.revisionId DESC",
      ShiftRevisionEntity.class
    ).setParameter("b", branchId).setMaxResults(100).getResultList().stream()
      .map(r -> new ShiftRevisionDto(
        r.revisionId, r.shiftId, r.branchId, r.versionNumber, r.actionType,
        r.changedByUserId, r.changeReason, r.previousStartUtc, r.previousEndUtc,
        r.previousEmployeeId, r.newStartUtc, r.newEndUtc, r.newEmployeeId, r.createdAtUtc
      )).toList();
  }

  private String resolveWorkLocationId(String branchId, Long employeeId, String requestedLocId, LocalDate day) {
    if (requestedLocId != null && !requestedLocId.isBlank()) {
      Domain.WorkLocation loc = em.find(Domain.WorkLocation.class, requestedLocId);
      if (loc == null || !branchId.equals(loc.branchId) || !loc.active) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Địa điểm làm việc không thuộc chi nhánh hoặc đã ngừng hoạt động.");
      }
      return loc.id;
    }
    if (employeeId != null) {
      Optional<String> fromAssignment = access.assignments(employeeId, day).stream()
        .filter(a -> branchId.equals(a.branchId) && a.workLocationId != null && !a.workLocationId.isBlank())
        .map(a -> a.workLocationId)
        .findFirst();
      if (fromAssignment.isPresent()) return fromAssignment.get();
    }
    return em.createQuery(
      "SELECT l.id FROM WorkLocation l WHERE l.branchId = :b AND l.active = true ORDER BY l.createdAt, l.id",
      String.class
    ).setParameter("b", branchId).setMaxResults(1).getResultList().stream().findFirst().orElse(null);
  }

  private void recordRevision(
    ShiftScheduleEntity shift,
    String actionType,
    String actorUserId,
    String reason,
    Instant prevStart,
    Instant prevEnd,
    Long prevEmp
  ) {
    ShiftRevisionEntity rev = new ShiftRevisionEntity();
    rev.shiftId = shift.shiftId;
    rev.branchId = shift.branchId;
    rev.versionNumber = shift.versionNumber != null ? shift.versionNumber : 1;
    rev.actionType = actionType;
    rev.changedByUserId = actorUserId;
    rev.changeReason = reason != null && !reason.isBlank() ? trunc(reason, 500) : null;
    rev.previousStartUtc = prevStart;
    rev.previousEndUtc = prevEnd;
    rev.previousEmployeeId = prevEmp;
    rev.newStartUtc = shift.plannedStartUtc;
    rev.newEndUtc = shift.plannedEndUtc;
    rev.newEmployeeId = shift.employeeId;
    rev.createdAtUtc = Instant.now();
    em.persist(rev);
  }

  private void assertNoBlockers(
    HttpStatus status,
    String prefix,
    List<LaborLawChecker.Violation> violations
  ) {
    for (LaborLawChecker.Violation v : violations) {
      if ("BLOCKER".equals(v.severity())) {
        throw new ResponseStatusException(status, prefix + ": " + v.messageVi());
      }
    }
  }

  private void assertNotPastBerlinDate(LocalDate day, String actionLabel) {
    LocalDate todayBerlin = LocalDate.now(BERLIN);
    if (day.isBefore(todayBerlin)) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Không thể " + actionLabel + " cho ngày đã qua theo giờ Đức (" + day + "; hôm nay tại Đức là " + todayBerlin + ")."
      );
    }
  }
}
