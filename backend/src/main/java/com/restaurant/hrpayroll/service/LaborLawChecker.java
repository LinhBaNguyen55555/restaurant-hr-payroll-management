package com.restaurant.hrpayroll.service;

import com.restaurant.hrpayroll.entity.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class LaborLawChecker {

  @PersistenceContext
  private EntityManager em;

  public record Violation(
    String code,
    String severity, // BLOCKER or WARNING
    String messageVi,
    String messageDe,
    String legalBasis,
    Long employeeId,
    Long shiftId
  ) {}

  public record CheckSummary(
    boolean validForPublish,
    int blockerCount,
    int warningCount,
    List<Violation> violations
  ) {}

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

  /**
   * Run full German labor law check on all shifts in a branch within a given period.
   */
  public CheckSummary validateSchedule(String branchId, Instant startUtc, Instant endUtc) {
    List<ShiftScheduleEntity> branchShifts = em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.branchId = :b AND s.plannedEndUtc > :start AND s.plannedStartUtc < :end AND s.status in ('DRAFT','PUBLISHED','OPEN') ORDER BY s.plannedStartUtc",
      ShiftScheduleEntity.class
    )
    .setParameter("b", branchId)
    .setParameter("start", startUtc)
    .setParameter("end", endUtc)
    .getResultList();

    List<Violation> violations = new ArrayList<>();
    checkStaffingDemand(branchId, startUtc, endUtc, branchShifts, violations);
    if (branchShifts.isEmpty()) {
      int blockers = (int) violations.stream().filter(v -> "BLOCKER".equals(v.severity())).count();
      int warnings = (int) violations.stream().filter(v -> "WARNING".equals(v.severity())).count();
      return new CheckSummary(blockers == 0, blockers, warnings, violations);
    }

    // Check OPEN unassigned shifts strictly on duration/break rules
    for (ShiftScheduleEntity s : branchShifts) {
      if (s.employeeId == null) {
        validateSingleShift(s, null, violations);
      }
    }

    Instant minStart = branchShifts.stream().map(s -> s.plannedStartUtc).min(Instant::compareTo).orElse(startUtc);
    Instant maxEnd = branchShifts.stream().map(s -> s.plannedEndUtc).max(Instant::compareTo).orElse(endUtc);
    Instant ctxStart = minStart.atZone(BERLIN).toLocalDate().with(DayOfWeek.MONDAY).minusDays(1).atStartOfDay(BERLIN).toInstant();
    Instant ctxEnd = maxEnd.atZone(BERLIN).toLocalDate().with(DayOfWeek.SUNDAY).plusDays(2).atStartOfDay(BERLIN).toInstant();

    Set<Long> empIds = branchShifts.stream()
      .map(s -> s.employeeId)
      .filter(Objects::nonNull)
      .collect(java.util.stream.Collectors.toSet());
    List<ShiftScheduleEntity> contextShifts = empIds.isEmpty() ? List.of() : em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId IN :emps AND s.plannedEndUtc > :cs AND s.plannedStartUtc < :ce AND s.status in ('DRAFT','PUBLISHED') ORDER BY s.plannedStartUtc",
      ShiftScheduleEntity.class
    )
    .setParameter("emps", empIds)
    .setParameter("cs", ctxStart)
    .setParameter("ce", ctxEnd)
    .getResultList();

    Map<Long, List<ShiftScheduleEntity>> byEmpBranch = new HashMap<>();
    for (ShiftScheduleEntity s : branchShifts) {
      if (s.employeeId != null) {
        byEmpBranch.computeIfAbsent(s.employeeId, k -> new ArrayList<>()).add(s);
      }
    }
    Map<Long, List<ShiftScheduleEntity>> byEmpAll = new HashMap<>();
    for (ShiftScheduleEntity s : contextShifts) {
      byEmpAll.computeIfAbsent(s.employeeId, k -> new ArrayList<>()).add(s);
    }

    for (Map.Entry<Long, List<ShiftScheduleEntity>> entry : byEmpBranch.entrySet()) {
      Long empId = entry.getKey();
      List<ShiftScheduleEntity> empBranchShifts = entry.getValue();
      List<ShiftScheduleEntity> empAllShifts = byEmpAll.getOrDefault(empId, empBranchShifts);
      EmployeeEntity emp = em.find(EmployeeEntity.class, empId);

      Map<Long, Integer> branchIdx = new HashMap<>();
      for (int i = 0; i < empBranchShifts.size(); i++) {
        branchIdx.put(empBranchShifts.get(i).shiftId, i);
      }

      for (int i = 0; i < empBranchShifts.size(); i++) {
        ShiftScheduleEntity curr = empBranchShifts.get(i);
        validateSingleShift(curr, emp, violations);

        for (ShiftScheduleEntity other : empAllShifts) {
          if (curr == other || (curr.shiftId != null && curr.shiftId.equals(other.shiftId))) continue;
          Integer otherIdx = other.shiftId != null ? branchIdx.get(other.shiftId) : null;
          if (otherIdx != null && otherIdx <= i) continue;
          validateShiftPair(curr, other, emp, violations);
        }
      }

      Set<LocalDate> activeDays = new HashSet<>();
      Set<LocalDate> activeWeekStarts = new HashSet<>();
      for (ShiftScheduleEntity s : empBranchShifts) {
        LocalDate d = s.plannedStartUtc.atZone(BERLIN).toLocalDate();
        activeDays.add(d);
        activeWeekStarts.add(d.with(DayOfWeek.MONDAY));
      }
      validateEmployeeAggregates(empId, emp, empAllShifts, activeDays, activeWeekStarts, empBranchShifts.get(0).shiftId, violations);
    }

    int blockers = (int) violations.stream().filter(v -> "BLOCKER".equals(v.severity())).count();
    int warnings = (int) violations.stream().filter(v -> "WARNING".equals(v.severity())).count();

    return new CheckSummary(blockers == 0, blockers, warnings, violations);
  }

  public void validateAdditionalShift(ShiftScheduleEntity candidate, EmployeeEntity emp, List<Violation> violations) {
    validateAdditionalShift(candidate, emp, violations, null);
  }

  public void validateAdditionalShift(
    ShiftScheduleEntity candidate,
    EmployeeEntity emp,
    List<Violation> violations,
    Long excludedShiftId
  ) {
    LocalDate shiftDay = candidate.plannedStartUtc.atZone(BERLIN).toLocalDate();
    LocalDate weekStart = shiftDay.with(DayOfWeek.MONDAY);
    Instant ctxStart = weekStart.minusDays(1).atStartOfDay(BERLIN).toInstant();
    Instant ctxEnd = weekStart.plusDays(8).atStartOfDay(BERLIN).toInstant();

    List<ShiftScheduleEntity> existing = em.createQuery(
      "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND s.plannedEndUtc > :cs AND s.plannedStartUtc < :ce AND s.status IN ('DRAFT','PUBLISHED') ORDER BY s.plannedStartUtc",
      ShiftScheduleEntity.class
    )
    .setParameter("e", candidate.employeeId)
    .setParameter("cs", ctxStart)
    .setParameter("ce", ctxEnd)
    .getResultList();

    List<ShiftScheduleEntity> combined = new ArrayList<>();
    for (ShiftScheduleEntity s : existing) {
      boolean sameCandidate = candidate.shiftId != null && candidate.shiftId.equals(s.shiftId);
      boolean excluded = excludedShiftId != null && excludedShiftId.equals(s.shiftId);
      if (!sameCandidate && !excluded) {
        combined.add(s);
      }
    }
    combined.add(candidate);

    validateEmployeeAggregates(
      candidate.employeeId,
      emp,
      combined,
      Set.of(shiftDay),
      Set.of(weekStart),
      candidate.shiftId,
      violations
    );
  }

  private void validateEmployeeAggregates(
    Long empId,
    EmployeeEntity emp,
    List<ShiftScheduleEntity> shifts,
    Set<LocalDate> activeDays,
    Set<LocalDate> activeWeekStarts,
    Long refShiftId,
    List<Violation> violations
  ) {
    Map<LocalDate, Long> dailyMinutes = new HashMap<>();
    Map<LocalDate, Integer> dailyCount = new HashMap<>();
    Map<LocalDate, Long> dailyRefShift = new HashMap<>();
    Map<LocalDate, Long> weeklyMinutes = new HashMap<>();
    Map<LocalDate, Long> weeklyRefShift = new HashMap<>();

    for (ShiftScheduleEntity s : shifts) {
      long dur = ChronoUnit.MINUTES.between(s.plannedStartUtc, s.plannedEndUtc);
      int brk = s.plannedBreakMinutes != null ? s.plannedBreakMinutes : 0;
      long net = Math.max(0, dur - brk);
      LocalDate d = s.plannedStartUtc.atZone(BERLIN).toLocalDate();
      LocalDate w = d.with(DayOfWeek.MONDAY);

      dailyMinutes.merge(d, net, Long::sum);
      dailyCount.merge(d, 1, Integer::sum);
      dailyRefShift.putIfAbsent(d, s.shiftId != null ? s.shiftId : refShiftId);
      weeklyMinutes.merge(w, net, Long::sum);
      weeklyRefShift.putIfAbsent(w, s.shiftId != null ? s.shiftId : refShiftId);
    }

    for (LocalDate day : activeDays) {
      int count = dailyCount.getOrDefault(day, 0);
      if (count <= 1) continue;
      long totalDay = dailyMinutes.getOrDefault(day, 0L);
      Long shiftRef = dailyRefShift.getOrDefault(day, refShiftId);
      boolean isYouth = emp != null && emp.dateOfBirth != null && Period.between(emp.dateOfBirth, day).getYears() < 18;
      if (isYouth && totalDay > 480) {
        violations.add(new Violation(
          "JARBSCHG_MAX_HOURS",
          "BLOCKER",
          "Tổng thời giờ làm việc ngày " + day + " (" + (totalDay / 60.0) + "h) vượt quá giới hạn 8 giờ/ngày đối với lao động vị thành niên.",
          "Gesamtarbeitszeit am " + day + " (" + (totalDay / 60.0) + "h) überschreitet die Grenze von 8 Stunden für Jugendliche.",
          "JArbSchG §8",
          empId,
          shiftRef
        ));
      } else if (totalDay > 600) {
        violations.add(new Violation(
          "ARBZG_MAX_HOURS_EXCEEDED",
          "BLOCKER",
          "Tổng thời giờ làm việc trong ngày " + day + " (" + (totalDay / 60.0) + "h) vượt quá giới hạn tối đa 10 giờ/ngày.",
          "Gesamtarbeitszeit am " + day + " (" + (totalDay / 60.0) + "h) überschreitet 10 Stunden täglich.",
          "ArbZG §3",
          empId,
          shiftRef
        ));
      }

      List<WorkRestrictionEntity> dayRestrictions = em.createQuery(
        "SELECT r FROM WorkRestrictionEntity r WHERE r.employeeId = :e AND r.validFrom <= :d AND (r.validTo IS NULL OR r.validTo >= :d)",
        WorkRestrictionEntity.class
      ).setParameter("e", empId).setParameter("d", day).getResultList();
      for (WorkRestrictionEntity r : dayRestrictions) {
        Integer limit = "MATERNITY_PROTECTION".equalsIgnoreCase(r.restrictionType)
          ? (r.maxDailyMinutes != null ? Math.min(r.maxDailyMinutes, 510) : 510)
          : r.maxDailyMinutes;
        if (limit != null && totalDay > limit) {
          violations.add(new Violation(
            "RESTRICTION_MAX_DAILY",
            "BLOCKER",
            "Tổng thời giờ làm việc ngày " + day + " (" + totalDay + " phút) vượt hạn chế " + limit + " phút/ngày.",
            "Tägliche Gesamtarbeitszeit am " + day + " überschreitet Beschränkung von " + limit + " Minuten.",
            r.schedulingRuleSummary,
            empId,
            shiftRef
          ));
        }
      }
    }

    for (LocalDate weekStart : activeWeekStarts) {
      LocalDate weekEnd = weekStart.plusDays(6);
      long totalWeek = weeklyMinutes.getOrDefault(weekStart, 0L);
      Long shiftRef = weeklyRefShift.getOrDefault(weekStart, refShiftId);
      boolean isYouth = emp != null && emp.dateOfBirth != null && Period.between(emp.dateOfBirth, weekStart).getYears() < 18;
      if (isYouth && totalWeek > 2400) {
        violations.add(new Violation(
          "JARBSCHG_MAX_WEEKLY",
          "BLOCKER",
          "Tổng thời giờ làm việc tuần bắt đầu " + weekStart + " (" + (totalWeek / 60.0) + "h) vượt giới hạn 40 giờ/tuần của lao động vị thành niên.",
          "Wochenarbeitszeit ab " + weekStart + " (" + (totalWeek / 60.0) + "h) überschreitet 40 Stunden für Jugendliche.",
          "JArbSchG §8",
          empId,
          shiftRef
        ));
      } else if (totalWeek > 3600) {
        violations.add(new Violation(
          "ARBZG_WEEKLY_MAX_EXCEEDED",
          "BLOCKER",
          "Tổng thời giờ làm việc tuần bắt đầu " + weekStart + " (" + (totalWeek / 60.0) + "h) vượt ngưỡng tối đa 60 giờ/tuần.",
          "Wochenarbeitszeit ab " + weekStart + " (" + (totalWeek / 60.0) + "h) überschreitet 60 Stunden.",
          "ArbZG §3",
          empId,
          shiftRef
        ));
      }

      List<WorkRestrictionEntity> weekRestrictions = em.createQuery(
        "SELECT r FROM WorkRestrictionEntity r WHERE r.employeeId = :e AND r.validFrom <= :we AND (r.validTo IS NULL OR r.validTo >= :ws)",
        WorkRestrictionEntity.class
      ).setParameter("e", empId).setParameter("ws", weekStart).setParameter("we", weekEnd).getResultList();
      for (WorkRestrictionEntity r : weekRestrictions) {
        if (r.maxWeeklyMinutes != null && totalWeek > r.maxWeeklyMinutes) {
          violations.add(new Violation(
            "RESTRICTION_MAX_WEEKLY",
            "BLOCKER",
            "Tổng thời giờ làm việc tuần " + weekStart + " (" + totalWeek + " phút) vượt giới hạn " + r.maxWeeklyMinutes + " phút/tuần.",
            "Wochenarbeitszeit ab " + weekStart + " überschreitet Beschränkung von " + r.maxWeeklyMinutes + " Minuten.",
            r.schedulingRuleSummary,
            empId,
            shiftRef
          ));
        }
      }
    }
  }

  /**
   * Validate a single shift against ArbZG §3, §4, JArbSchG, MuSchG, Sunday/Holiday.
   */
  public void validateSingleShift(ShiftScheduleEntity shift, EmployeeEntity emp, List<Violation> violations) {
    long durationMinutes = ChronoUnit.MINUTES.between(shift.plannedStartUtc, shift.plannedEndUtc);
    int breakMinutes = shift.plannedBreakMinutes != null ? shift.plannedBreakMinutes : 0;
    long netWorkMinutes = Math.max(0, durationMinutes - breakMinutes);

    ZonedDateTime startLocal = shift.plannedStartUtc.atZone(BERLIN);
    ZonedDateTime endLocal = shift.plannedEndUtc.atZone(BERLIN);
    LocalDate shiftDate = startLocal.toLocalDate();
    LocalDate endWorkDay = endLocal.minusNanos(1).toLocalDate();
    boolean isYouth = emp != null && emp.dateOfBirth != null && Period.between(emp.dateOfBirth, shiftDate).getYears() < 18;

    // ArbZG §3: Max 10 hours daily work
    if (netWorkMinutes > 600) {
      violations.add(new Violation(
        "ARBZG_MAX_HOURS_EXCEEDED",
        "BLOCKER",
        "Thời giờ làm việc (" + (netWorkMinutes / 60.0) + "h) vượt quá giới hạn tối đa 10 giờ/ngày theo Luật Lao động Đức.",
        "Tägliche Arbeitszeit (" + (netWorkMinutes / 60.0) + "h) überschreitet die gesetzliche Höchstgrenze von 10 Stunden.",
        "ArbZG §3",
        shift.employeeId,
        shift.shiftId
      ));
    } else if (netWorkMinutes > 480) {
      violations.add(new Violation(
        "ARBZG_HOURS_OVER_8",
        "WARNING",
        "Thời giờ làm việc (" + (netWorkMinutes / 60.0) + "h) vượt 8 giờ. Phải bảo đảm mức trung bình 8 giờ/ngày trong vòng 6 tháng.",
        "Arbeitszeit überschreitet 8 Stunden. Ausgleich auf durchschnittlich 8 Stunden innerhalb von 6 Monaten erforderlich.",
        "ArbZG §3",
        shift.employeeId,
        shift.shiftId
      ));
    }

    // JArbSchG §11 / ArbZG §4: Mandatory rest breaks (hard blocker)
    if (isYouth) {
      if (netWorkMinutes > 360 && breakMinutes < 60) {
        violations.add(new Violation(
          "JARBSCHG_BREAK_INSUFFICIENT_60",
          "BLOCKER",
          "Lao động vị thành niên làm việc trên 6 giờ phải có thời gian nghỉ tối thiểu 60 phút (hiện tại: " + breakMinutes + " phút).",
          "Jugendliche benötigen bei einer Arbeitszeit von mehr als 6 Stunden mindestens 60 Minuten Ruhepause.",
          "JArbSchG §11",
          shift.employeeId,
          shift.shiftId
        ));
      } else if (netWorkMinutes > 270 && breakMinutes < 30) {
        violations.add(new Violation(
          "JARBSCHG_BREAK_INSUFFICIENT_30",
          "BLOCKER",
          "Lao động vị thành niên làm việc trên 4.5 giờ phải có thời gian nghỉ tối thiểu 30 phút (hiện tại: " + breakMinutes + " phút).",
          "Jugendliche benötigen bei einer Arbeitszeit von mehr als 4,5 Stunden mindestens 30 Minuten Ruhepause.",
          "JArbSchG §11",
          shift.employeeId,
          shift.shiftId
        ));
      }
    } else if (netWorkMinutes > 360 && netWorkMinutes <= 540 && breakMinutes < 30) {
      violations.add(new Violation(
        "ARBZG_BREAK_INSUFFICIENT_30",
        "BLOCKER",
        "Ca làm việc trên 6 đến 9 giờ phải có thời gian nghỉ tối thiểu 30 phút (hiện tại: " + breakMinutes + " phút).",
        "Bei einer Arbeitszeit von mehr als 6 bis 9 Stunden ist eine Ruhepause von mindestens 30 Minuten vorgeschrieben.",
        "ArbZG §4",
        shift.employeeId,
        shift.shiftId
      ));
    } else if (netWorkMinutes > 540 && breakMinutes < 45) {
      violations.add(new Violation(
        "ARBZG_BREAK_INSUFFICIENT_45",
        "BLOCKER",
        "Ca làm việc trên 9 giờ phải có thời gian nghỉ tối thiểu 45 phút (hiện tại: " + breakMinutes + " phút).",
        "Bei einer Arbeitszeit von mehr als 9 Stunden ist eine Ruhepause von mindestens 45 Minuten vorgeschrieben.",
        "ArbZG §4",
        shift.employeeId,
        shift.shiftId
      ));
    }

    // Check Sunday work under ArbZG §9, §11 (including Saturday -> Sunday overnight shifts + §11(1) annual free Sundays quota)
    if (startLocal.getDayOfWeek() == DayOfWeek.SUNDAY || endWorkDay.getDayOfWeek() == DayOfWeek.SUNDAY) {
      LocalDate sundayDate = startLocal.getDayOfWeek() == DayOfWeek.SUNDAY ? shiftDate : endWorkDay;
      violations.add(new Violation(
        "ARBZG_SUNDAY_COMPENSATION",
        "WARNING",
        "Làm việc vào Chủ nhật (" + sundayDate + "). Bắt buộc bố trí ngày nghỉ bù trong vòng 2 tuần.",
        "Sonntagsarbeit am " + sundayDate + ". Ersatzruhetag innerhalb von 2 Wochen erforderlich.",
        "ArbZG §11 Abs. 3",
        shift.employeeId,
        shift.shiftId
      ));
      if (shift.employeeId != null) {
        Domain.LegalEntity le = resolveLegalEntityForBranch(shift.branchId);
        int minFreeSundays = le != null ? le.minFreeSundaysPerYear : 15;
        SundayQuotaStats stats = computeSundayQuota(shift.employeeId, sundayDate.getYear(), sundayDate, shift.shiftId);
        if (stats.projectedFreeSundays() < minFreeSundays) {
          violations.add(new Violation(
            "ARBZG_MIN_FREE_SUNDAYS_BREACH",
            "BLOCKER",
            "Không đạt tối thiểu " + minFreeSundays + " Chủ nhật được nghỉ trong năm " + sundayDate.getYear()
              + " (chỉ còn " + stats.projectedFreeSundays() + " Chủ nhật nghỉ).",
            "Mindestzahl von " + minFreeSundays + " freien Sonntagen im Jahr " + sundayDate.getYear()
              + " unterschritten (verbleibend: " + stats.projectedFreeSundays() + ").",
            "ArbZG §11 Abs. 1",
            shift.employeeId,
            shift.shiftId
          ));
        } else if (stats.projectedFreeSundays() <= minFreeSundays + 2) {
          violations.add(new Violation(
            "ARBZG_FREE_SUNDAYS_LOW",
            "WARNING",
            "Số Chủ nhật nghỉ còn lại trong năm " + sundayDate.getYear() + " tiệm cận ngưỡng luật định ("
              + stats.projectedFreeSundays() + " / tối thiểu " + minFreeSundays + ").",
            "Verbleibende freie Sonntage im Jahr " + sundayDate.getYear() + " nähern sich dem Minimum ("
              + stats.projectedFreeSundays() + " / " + minFreeSundays + ").",
            "ArbZG §11 Abs. 1",
            shift.employeeId,
            shift.shiftId
          ));
        }
      }
    }

    // Check Statutory Public Holiday work under ArbZG §11 Abs. 3 (use WorkLocation state first, then Branch state)
    String resolvedState = resolveStateForShift(shift);
    if (resolvedState != null) {
      Set<LocalDate> touchedDays = shiftDate.equals(endWorkDay) ? Set.of(shiftDate) : Set.of(shiftDate, endWorkDay);
      List<PublicHolidayEntity> holidays = em.createQuery(
        "SELECT h FROM PublicHolidayEntity h WHERE h.stateCode = :st AND h.holidayDate IN :days AND h.isStatutory = true AND h.verificationStatus = 'VERIFIED'",
        PublicHolidayEntity.class
      ).setParameter("st", resolvedState).setParameter("days", touchedDays).getResultList();
      for (PublicHolidayEntity h : holidays) {
        violations.add(new Violation(
          "ARBZG_HOLIDAY_COMPENSATION",
          "WARNING",
          "Làm việc vào ngày lễ (" + h.holidayNameDe + " - " + h.holidayDate + "). Bắt buộc bố trí ngày nghỉ bù trong vòng 8 tuần.",
          "Feiertagsarbeit (" + h.holidayNameDe + " am " + h.holidayDate + "). Ersatzruhetag innerhalb von 8 Wochen erforderlich.",
          "ArbZG §11 Abs. 3",
          shift.employeeId,
          shift.shiftId
        ));
      }
    }

    // Check Youth Protection (JArbSchG)
    if (isYouth) {
      int age = Period.between(emp.dateOfBirth, shiftDate).getYears();
      if (netWorkMinutes > 480) {
        violations.add(new Violation(
          "JARBSCHG_MAX_HOURS",
          "BLOCKER",
          "Lao động chưa đủ 18 tuổi (vị thành niên) không được làm việc quá 8 giờ/ngày.",
          "Jugendliche dürfen nicht mehr als 8 Stunden täglich beschäftigt werden.",
          "JArbSchG §8",
          shift.employeeId,
          shift.shiftId
        ));
      }

      // Rest period/working hours window under JArbSchG §14: 06:00 - 22:00 (20:00 for under 16)
      int nightCutoff = age < 16 ? 20 : 22;
      LocalTime cutoffTime = LocalTime.of(nightCutoff, 0);
      LocalTime startTime = startLocal.toLocalTime();
      LocalTime endTime = endLocal.toLocalTime();
      boolean crossesMidnight = endLocal.toLocalDate().isAfter(startLocal.toLocalDate());
      if (
        crossesMidnight
          || startTime.isBefore(LocalTime.of(6, 0))
          || !startTime.isBefore(cutoffTime)
          || endTime.isAfter(cutoffTime)
          || !endTime.isAfter(LocalTime.of(6, 0))
      ) {
        violations.add(new Violation(
          "JARBSCHG_NIGHT_WORK",
          "BLOCKER",
          "JArbSchG §14: Cấm bố trí lao động vị thành niên làm việc ngoài khung 06:00–" + nightCutoff + ":00.",
          "JArbSchG §14: Beschäftigungsverbot für Jugendliche außerhalb 06:00–" + nightCutoff + ":00 Uhr.",
          "JArbSchG §14",
          shift.employeeId,
          shift.shiftId
        ));
      }
    }

    // Check Work Restrictions (e.g. Maternity Protection MuSchG, Youth, or Medical)
    List<WorkRestrictionEntity> restrictions = shift.employeeId == null ? List.of() : em.createQuery(
      "SELECT r FROM WorkRestrictionEntity r WHERE r.employeeId = :e AND r.validFrom <= :endD AND (r.validTo IS NULL OR r.validTo >= :startD)",
      WorkRestrictionEntity.class
    )
    .setParameter("e", emp != null ? emp.employeeId : shift.employeeId)
    .setParameter("startD", shiftDate)
    .setParameter("endD", endWorkDay)
    .getResultList();

    for (WorkRestrictionEntity r : restrictions) {
      LocalTime startTime = startLocal.toLocalTime();
      LocalTime endTime = endLocal.toLocalTime();
      boolean crossesMidnight = endLocal.toLocalDate().isAfter(startLocal.toLocalDate());
      if ("MATERNITY_PROTECTION".equalsIgnoreCase(r.restrictionType)) {
        // MuSchG §5: Night work ban between 20:00 and 06:00
        boolean hasNightWork =
          crossesMidnight
            || startTime.isBefore(LocalTime.of(6, 0))
            || !startTime.isBefore(LocalTime.of(20, 0))
            || endTime.isAfter(LocalTime.of(20, 0))
            || !endTime.isAfter(LocalTime.of(6, 0));
        if (hasNightWork && !r.allowNightShift) {
          violations.add(new Violation(
            "MUSCHG_NIGHT_WORK_BAN",
            "BLOCKER",
            "Bảo vệ thai sản (MuSchG): Nghiêm cấm phân công làm việc ban đêm từ 20:00 đến 06:00.",
            "Mutterschutzgesetz (MuSchG §5): Nachtarbeitsverbot zwischen 20:00 und 06:00 Uhr.",
            "MuSchG §5",
            shift.employeeId,
            shift.shiftId
          ));
        }

        // MuSchG §4: Max 8.5 hours daily (or stricter if configured)
        int maxDaily = r.maxDailyMinutes != null ? Math.min(r.maxDailyMinutes, 510) : 510;
        if (netWorkMinutes > maxDaily) {
          violations.add(new Violation(
            "MUSCHG_OVERTIME_BAN",
            "BLOCKER",
            "Bảo vệ thai sản: Không được làm việc quá 8.5 giờ/ngày và nghiêm cấm làm thêm giờ.",
            "MuSchG §4: Höchstarbeitszeit von 8,5 Stunden täglich darf nicht überschritten werden.",
            "MuSchG §4",
            shift.employeeId,
            shift.shiftId
          ));
        }
      } else {
        if (r.maxDailyMinutes != null && netWorkMinutes > r.maxDailyMinutes) {
          violations.add(new Violation(
            "RESTRICTION_MAX_DAILY",
            "BLOCKER",
            "Vi phạm hạn chế lao động (" + r.restrictionType + "): vượt giới hạn " + r.maxDailyMinutes + " phút/ngày.",
            "Verstoß gegen Beschäftigungsbeschränkung (" + r.restrictionType + "): maximale tägliche Arbeitszeit überschritten.",
            r.schedulingRuleSummary,
            shift.employeeId,
            shift.shiftId
          ));
        }
        if (!r.allowNightShift) {
          boolean hasNightWork =
            crossesMidnight
              || startTime.isBefore(LocalTime.of(6, 0))
              || !startTime.isBefore(LocalTime.of(22, 0))
              || endTime.isAfter(LocalTime.of(22, 0))
              || !endTime.isAfter(LocalTime.of(6, 0));
          if (hasNightWork) {
            violations.add(new Violation(
              "RESTRICTION_NIGHT_BAN",
              "BLOCKER",
              "Vi phạm hạn chế lao động: nhân viên không được phân công ca đêm.",
              "Verstoß gegen Beschäftigungsbeschränkung: Nachtarbeit nicht zulässig.",
              r.schedulingRuleSummary,
              shift.employeeId,
              shift.shiftId
            ));
          }
        }
      }
      if (!r.allowSunday) {
        if (startLocal.getDayOfWeek() == DayOfWeek.SUNDAY || endWorkDay.getDayOfWeek() == DayOfWeek.SUNDAY) {
          violations.add(new Violation(
            "RESTRICTION_SUNDAY_BAN",
            "BLOCKER",
            "Vi phạm hạn chế lao động: không được phân công làm việc vào Chủ nhật.",
            "Verstoß gegen Beschäftigungsbeschränkung: Sonntagsarbeit nicht zulässig.",
            r.schedulingRuleSummary,
            shift.employeeId,
            shift.shiftId
          ));
        }
      }
    }

    if (shift.employeeId != null) {
      checkEmployeeBusySchedules(shift, violations);
    }
  }

  private void checkEmployeeBusySchedules(ShiftScheduleEntity shift, List<Violation> violations) {
    List<EmployeeBusyScheduleEntity> activeBusy = em.createQuery(
      "SELECT b FROM EmployeeBusyScheduleEntity b WHERE b.employeeId = :e AND b.status = 'ACTIVE' AND b.reviewStatus <> 'DECLINED'",
      EmployeeBusyScheduleEntity.class
    ).setParameter("e", shift.employeeId).getResultList();
    List<BusyScheduleService.BusyConflictDetail> conflicts = BusyScheduleService.matchBusyConflicts(
      activeBusy, shift.plannedStartUtc, shift.plannedEndUtc
    );
    for (BusyScheduleService.BusyConflictDetail c : conflicts) {
      String windowVi = BusyScheduleService.formatWindowVi(c);
      String windowDe = BusyScheduleService.formatWindowDe(c);
      if ("HARD".equalsIgnoreCase(c.priorityLevel())) {
        violations.add(new Violation(
          "BUSY_SCHEDULE_CONFLICT",
          "BLOCKER",
          "Nhân viên đã đăng ký lịch bận bắt buộc (" + windowVi + ": " + c.reason() + "). Hãy chọn nhân viên khác hoặc điều chỉnh giờ ca.",
          "Verbindliche Nichtverfügbarkeit gemeldet (" + windowDe + ": " + c.reason() + ").",
          "Lịch bận bắt buộc",
          shift.employeeId,
          shift.shiftId
        ));
      } else {
        violations.add(new Violation(
          "BUSY_SCHEDULE_PREFERENCE",
          "WARNING",
          "Nhân viên có lịch bận ưu tiên tránh (" + windowVi + ": " + c.reason() + "). Cân nhắc điều phối nếu có nhân sự thay thế.",
          "Präferenz gemeldet (" + windowDe + ": " + c.reason() + ").",
          "Lịch bận ưu tiên tránh",
          shift.employeeId,
          shift.shiftId
        ));
      }
    }
  }

  /**
   * Validate a pair of shifts for the same employee: check overlapping and minimum rest period.
   */
  public void validateShiftPair(
    ShiftScheduleEntity first,
    ShiftScheduleEntity second,
    EmployeeEntity emp,
    List<Violation> violations
  ) {
    if (first == second || (first.shiftId != null && first.shiftId.equals(second.shiftId))) {
      return;
    }
    // 1. Check Overlapping Shifts (Trùng ca)
    boolean overlap = first.plannedStartUtc.isBefore(second.plannedEndUtc) &&
                      second.plannedStartUtc.isBefore(first.plannedEndUtc);
    if (overlap) {
      violations.add(new Violation(
        "SHIFT_OVERLAP",
        "BLOCKER",
        "Nhân viên bị phân công 2 ca trùng giờ làm việc.",
        "Mitarbeiter ist für sich überschneidende Schichten eingeteilt.",
        "Betriebliche Vorgabe / ArbZG",
        first.employeeId,
        first.shiftId
      ));
      return;
    }

    // 2. Check Rest Period between consecutive shifts (ArbZG §5(1): 11h minimum, or §5(2) 10h hospitality exception with 12h compensation)
    ShiftScheduleEntity prior = !first.plannedStartUtc.isAfter(second.plannedStartUtc) ? first : second;
    ShiftScheduleEntity latter = prior == first ? second : first;

    long restMinutes = ChronoUnit.MINUTES.between(prior.plannedEndUtc, latter.plannedStartUtc);
    if (restMinutes >= 0 && restMinutes < 1440) { // If within 24 hours of each other
      // Check if employee is under 18 -> 12 hours rest (JArbSchG §11)
      LocalDate shiftDate = prior.plannedEndUtc.atZone(ZoneId.of("Europe/Berlin")).toLocalDate();
      boolean isYouth = emp != null && emp.dateOfBirth != null && Period.between(emp.dateOfBirth, shiftDate).getYears() < 18;
      long requiredRestMinutes = isYouth ? 720 : 660; // 12h for youth, 11h for adults

      Domain.LegalEntity entity = resolveLegalEntityForBranch(latter.branchId != null ? latter.branchId : prior.branchId);
      boolean hospitalityException = !isYouth && entity != null && entity.restaurantRestExceptionEnabled;

      if (restMinutes < requiredRestMinutes) {
        double actualRestHours = Math.round((restMinutes / 60.0) * 10.0) / 10.0;
        double requiredHours = requiredRestMinutes / 60.0;
        if (hospitalityException && restMinutes >= 600) {
          violations.add(new Violation(
            "REST_PERIOD_10H_EXCEPTION",
            "WARNING",
            "Áp dụng ngoại lệ nhà hàng (ArbZG §5 Abs. 2): Nghỉ giữa 2 ca đạt " + actualRestHours + "h (< 11h, >= 10h). Bắt buộc bù bằng 1 kỳ nghỉ >= 12h trong vòng 4 tuần.",
            "Gaststättenausnahme nach ArbZG §5 Abs. 2: Ruhezeit beträgt " + actualRestHours + "h (10h–11h). Ausgleich mit mind. 12h Ruhezeit innerhalb von 4 Wochen erforderlich.",
            "ArbZG §5 Abs. 2",
            prior.employeeId,
            latter.shiftId
          ));
        } else {
          String law = isYouth ? "JArbSchG §11" : "ArbZG §5";
          violations.add(new Violation(
            "REST_PERIOD_VIOLATION",
            "BLOCKER",
            "Vi phạm thời gian nghỉ giữa 2 ca: Chỉ có " + actualRestHours + "h nghỉ liên tục (quy định tối thiểu " + requiredHours + "h theo " + law + ").",
            "Ruhezeitunterschreitung: Nur " + actualRestHours + "h ununterbrochene Ruhezeit zwischen Schichten (gesetzlich vorgeschrieben mindestens " + requiredHours + "h nach " + law + ").",
            law,
            prior.employeeId,
            latter.shiftId
          ));
        }
      }
    }
  }

  // --- Shared F03.01 & F08 Compliance Analysis Helpers ---

  public record SundayQuotaStats(int totalSundaysInYear, int workedSundays, int projectedFreeSundays, int minRequiredFree) {}

  public record AveragingWindowStats(
    LocalDate windowStart,
    LocalDate windowEnd,
    int totalActualWorkedMinutes,
    double avgHoursPerWorkday,
    int maxAllowedMinutes,
    boolean exceedsAverage8h
  ) {}

  public Domain.LegalEntity resolveLegalEntityForBranch(String branchId) {
    if (branchId == null || branchId.isBlank()) return null;
    Domain.Branch b = em.find(Domain.Branch.class, branchId);
    if (b == null || b.legalEntityId == null) return null;
    return em.find(Domain.LegalEntity.class, b.legalEntityId);
  }

  public String resolveStateForShift(ShiftScheduleEntity shift) {
    if (shift == null) return null;
    if (shift.workLocationId != null) {
      Domain.WorkLocation loc = em.find(Domain.WorkLocation.class, shift.workLocationId);
      if (loc != null && loc.stateCode != null && !loc.stateCode.isBlank()) return loc.stateCode;
    }
    if (shift.branchId != null) {
      Domain.Branch branch = em.find(Domain.Branch.class, shift.branchId);
      if (branch != null && branch.stateCode != null && !branch.stateCode.isBlank()) return branch.stateCode;
    }
    return null;
  }

  public SundayQuotaStats computeSundayQuota(Long employeeId, int year, LocalDate additionalSunday, Long excludeShiftId) {
    LocalDate jan1 = LocalDate.of(year, 1, 1);
    LocalDate dec31 = LocalDate.of(year, 12, 31);
    int totalSundays = 0;
    for (LocalDate d = jan1; !d.isAfter(dec31); d = d.plusDays(1)) {
      if (d.getDayOfWeek() == DayOfWeek.SUNDAY) totalSundays++;
    }

    Set<LocalDate> workedSundayDates = new HashSet<>();
    if (employeeId != null) {
      Instant yStart = jan1.minusDays(1).atStartOfDay(BERLIN).toInstant();
      Instant yEnd = dec31.plusDays(2).atStartOfDay(BERLIN).toInstant();
      List<ShiftScheduleEntity> shifts = em.createQuery(
        "SELECT s FROM ShiftScheduleEntity s WHERE s.employeeId = :e AND s.status IN ('DRAFT','PUBLISHED') AND s.plannedStartUtc < :end AND s.plannedEndUtc > :start",
        ShiftScheduleEntity.class
      ).setParameter("e", employeeId).setParameter("start", yStart).setParameter("end", yEnd).getResultList();
      for (ShiftScheduleEntity s : shifts) {
        if (excludeShiftId != null && excludeShiftId.equals(s.shiftId)) continue;
        LocalDate d1 = s.plannedStartUtc.atZone(BERLIN).toLocalDate();
        LocalDate d2 = s.plannedEndUtc.minusNanos(1).atZone(BERLIN).toLocalDate();
        if (d1.getYear() == year && d1.getDayOfWeek() == DayOfWeek.SUNDAY) workedSundayDates.add(d1);
        if (d2.getYear() == year && d2.getDayOfWeek() == DayOfWeek.SUNDAY) workedSundayDates.add(d2);
      }
      List<AttendanceTimesheetEntity> timesheets = em.createQuery(
        "SELECT t FROM AttendanceTimesheetEntity t WHERE t.employeeId = :e AND t.workDate BETWEEN :s AND :eDate AND t.actualStartUtc IS NOT NULL",
        AttendanceTimesheetEntity.class
      ).setParameter("e", employeeId).setParameter("s", jan1).setParameter("eDate", dec31).getResultList();
      for (AttendanceTimesheetEntity t : timesheets) {
        if (t.workDate.getDayOfWeek() == DayOfWeek.SUNDAY) workedSundayDates.add(t.workDate);
        if (t.actualEndUtc != null) {
          LocalDate d2 = t.actualEndUtc.minusNanos(1).atZone(BERLIN).toLocalDate();
          if (d2.getYear() == year && d2.getDayOfWeek() == DayOfWeek.SUNDAY) workedSundayDates.add(d2);
        }
      }
    }
    if (additionalSunday != null && additionalSunday.getYear() == year && additionalSunday.getDayOfWeek() == DayOfWeek.SUNDAY) {
      workedSundayDates.add(additionalSunday);
    }
    int projectedFree = Math.max(0, totalSundays - workedSundayDates.size());
    return new SundayQuotaStats(totalSundays, workedSundayDates.size(), projectedFree, 15);
  }

  public AveragingWindowStats computeAveragingWindow(Long employeeId, LocalDate asOfDate) {
    LocalDate end = asOfDate != null ? asOfDate : LocalDate.now(BERLIN);
    LocalDate start = end.minusWeeks(24).plusDays(1);
    List<AttendanceTimesheetEntity> sheets = em.createQuery(
      "SELECT t FROM AttendanceTimesheetEntity t WHERE t.employeeId = :e AND t.workDate BETWEEN :s AND :end AND t.actualEndUtc IS NOT NULL",
      AttendanceTimesheetEntity.class
    ).setParameter("e", employeeId).setParameter("s", start).setParameter("end", end).getResultList();

    int totalMinutes = sheets.stream().mapToInt(t -> t.workedMinutes != null ? t.workedMinutes : 0).sum();
    // ArbZG §3 Satz 2: 24 weeks * 6 Werktagen * 8h = 144 workdays * 480 min = 69,120 minutes
    int legalWorkdays = 24 * 6;
    int maxAllowed = legalWorkdays * 480;
    double avgHours = Math.round(((totalMinutes / 60.0) / legalWorkdays) * 100.0) / 100.0;
    return new AveragingWindowStats(start, end, totalMinutes, avgHours, maxAllowed, totalMinutes > maxAllowed);
  }

  private void checkStaffingDemand(String branchId, Instant startUtc, Instant endUtc, List<ShiftScheduleEntity> branchShifts, List<Violation> violations) {
    List<ShiftTemplateEntity> templates = em.createQuery(
      "SELECT t FROM ShiftTemplateEntity t WHERE t.branchId = :b AND t.requiredHeadcount > 1",
      ShiftTemplateEntity.class
    ).setParameter("b", branchId).getResultList();
    if (templates.isEmpty()) return;

    LocalDate firstDay = startUtc.atZone(BERLIN).toLocalDate();
    LocalDate lastDay = endUtc.minusNanos(1).atZone(BERLIN).toLocalDate();
    for (ShiftTemplateEntity tmpl : templates) {
      int required = tmpl.requiredHeadcount != null ? tmpl.requiredHeadcount : 1;
      for (LocalDate d = firstDay; !d.isAfter(lastDay); d = d.plusDays(1)) {
        final LocalDate targetDay = d;
        long assigned = branchShifts.stream()
          .filter(s -> tmpl.templateId.equals(s.templateId) && s.employeeId != null && !"OPEN".equals(s.status))
          .filter(s -> s.plannedStartUtc.atZone(BERLIN).toLocalDate().equals(targetDay))
          .count();
        if (assigned > 0 && assigned < required) {
          violations.add(new Violation(
            "STAFFING_GAP",
            "WARNING",
            "Thiếu định biên mẫu ca '" + tmpl.templateName + "' ngày " + targetDay + ": mới xếp " + assigned + "/" + required + " nhân sự.",
            "Unterbesetzung bei Schichtvorlage '" + tmpl.templateName + "' am " + targetDay + ": " + assigned + "/" + required + " eingeplant.",
            "Định biên khung giờ",
            null,
            null
          ));
        }
      }
    }
  }
}
