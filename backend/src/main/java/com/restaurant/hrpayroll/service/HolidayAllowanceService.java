package com.restaurant.hrpayroll.service;

import com.restaurant.hrpayroll.entity.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class HolidayAllowanceService {

  @PersistenceContext
  private EntityManager em;

  private final Access access;

  public HolidayAllowanceService(Access access) {
    this.access = access;
  }

  private static final ZoneId BERLIN_ZONE = ZoneId.of("Europe/Berlin");
  private static final BigDecimal TAX_EXEMPT_BASE_CAP = new BigDecimal("50.00"); // §3b EStG max 50 €/h
  private static final BigDecimal SV_EXEMPT_BASE_CAP = new BigDecimal("25.00");  // §1 SvEV max 25 €/h

  // DTOs
  public record PublicHolidayDto(
    Long holidayId,
    String stateCode,
    LocalDate holidayDate,
    String holidayCode,
    String holidayNameDe,
    String holidayNameVi,
    boolean isStatutory
  ) {}

  public record SegmentCalculationDto(
    Long segmentId,
    Long timesheetId,
    String segmentStartBerlin,
    String segmentEndBerlin,
    int payableMinutes,
    String segmentType,
    boolean isNight,
    boolean isDeepNight,
    boolean isSunday,
    boolean isHoliday,
    boolean isSpecialDay,
    BigDecimal baseWageEur,
    BigDecimal payableRatePercent,
    BigDecimal paidAmountEur,
    BigDecimal taxExemptPercent,
    BigDecimal taxExemptAmountEur,
    BigDecimal taxableAmountEur,
    BigDecimal socialInsuranceExemptAmountEur,
    String calculationTrace
  ) {}

  public record TimesheetAllowanceBreakdownDto(
    Long timesheetId,
    Long employeeId,
    String employeeName,
    String employeeCode,
    LocalDate workDate,
    String actualStartBerlin,
    String actualEndBerlin,
    int workedMinutes,
    BigDecimal baseWageEur,
    BigDecimal totalPaidAmountEur,
    BigDecimal totalTaxExemptAmountEur,
    BigDecimal totalTaxableAmountEur,
    BigDecimal totalSvExemptAmountEur,
    List<SegmentCalculationDto> segments,
    String calculationIssue,
    boolean locked
  ) {}

  public record AllowanceRateDto(
    Long allowanceRateId,
    String allowanceCode,
    BigDecimal paymentPercent,
    String stackingGroup,
    String stackingBehavior
  ) {}

  public record AllowancePolicyDto(
    Long policyId,
    String legalEntityId,
    String policyCode,
    LocalDate validFrom,
    LocalDate validTo,
    String approvalStatus,
    String approvedByUserId,
    String referenceDocument,
    String stackingMode,
    Integer versionNumber,
    String description,
    List<AllowanceRateDto> rates
  ) {}

  public record BranchAllowanceSummaryDto(
    String branchId,
    LocalDate fromDate,
    LocalDate toDate,
    int totalTimesheetsCount,
    BigDecimal totalPaidAllowancesEur,
    BigDecimal totalTaxExemptEur,
    BigDecimal totalTaxableEur,
    BigDecimal totalSvExemptEur,
    List<TimesheetAllowanceBreakdownDto> timesheets
  ) {}

  public List<PublicHolidayDto> getHolidaysForBranch(String branchId, Integer year) {
    Domain.Branch branch = em.find(Domain.Branch.class, branchId);
    if (branch == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chi nhánh.");
    return getHolidaysForState(branch.stateCode, year);
  }

  public List<PublicHolidayDto> getHolidaysForState(String stateCode, Integer year) {
    if (stateCode == null || stateCode.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mã bang không hợp lệ.");
    }
    String normalizedState = stateCode.trim().toUpperCase(java.util.Locale.ROOT);
    int targetYear = year == null ? LocalDate.now(BERLIN_ZONE).getYear() : year;
    if (targetYear < 1900 || targetYear > 2200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Năm không hợp lệ.");
    return holidays(normalizedState, targetYear).stream().map(h -> new PublicHolidayDto(
      h.holidayId, h.stateCode, h.holidayDate, h.holidayCode, h.holidayNameDe, holidayNameVi(h), true
    )).toList();
  }

  public static String holidayNameVi(PublicHolidayEntity h) {
    String key = h.holidayCode != null ? h.holidayCode : "";
    return switch (key) {
      case "NEW_YEAR" -> "Tết Dương lịch (Neujahr)";
      case "EPIPHANY" -> "Lễ Ba Vua (Heilige Drei Könige)";
      case "WOMEN_DAY" -> "Quốc tế Phụ nữ (Internationaler Frauentag)";
      case "GOOD_FRIDAY" -> "Thứ Sáu Tuần Thánh (Karfreitag)";
      case "EASTER_SUNDAY" -> "Chủ nhật Phục Sinh (Ostersonntag)";
      case "EASTER_MONDAY" -> "Thứ Hai Phục Sinh (Ostermontag)";
      case "LABOUR_DAY" -> "Quốc tế Lao động (Tag der Arbeit)";
      case "ASCENSION" -> "Lễ Thăng Thiên (Christi Himmelfahrt)";
      case "WHIT_SUNDAY" -> "Chủ nhật Hiện Xuống (Pfingstsonntag)";
      case "WHIT_MONDAY" -> "Thứ Hai Hiện Xuống (Pfingstmontag)";
      case "CORPUS_CHRISTI" -> "Lễ Mình Máu Thánh Chúa (Fronleichnam)";
      case "ASSUMPTION" -> "Lễ Đức Mẹ Lên Trời (Mariä Himmelfahrt)";
      case "CHILDREN_DAY" -> "Ngày Quốc tế Thiếu nhi (Weltkindertag)";
      case "UNITY_DAY" -> "Ngày Thống nhất nước Đức (Tag der Deutschen Einheit)";
      case "REFORMATION_DAY" -> "Ngày Cải cách (Reformationstag)";
      case "ALL_SAINTS" -> "Lễ Các Thánh (Allerheiligen)";
      case "REPENTANCE_DAY" -> "Ngày Sám hối & Cầu nguyện (Buß- und Bettag)";
      case "CHRISTMAS_DAY" -> "Giáng sinh ngày 1 (1. Weihnachtstag)";
      case "BOXING_DAY" -> "Giáng sinh ngày 2 (2. Weihnachtstag)";
      default -> h.holidayNameDe;
    };
  }

  private List<PublicHolidayEntity> holidays(String state, int year) {
    return em.createQuery("""
      select h from PublicHolidayEntity h
      where h.stateCode=:state and h.holidayDate between :start and :end and h.isStatutory=true
      and h.verificationStatus='VERIFIED' and h.municipalityCode is null order by h.holidayDate, h.holidayId
      """, PublicHolidayEntity.class).setParameter("state", state)
      .setParameter("start", LocalDate.of(year, 1, 1)).setParameter("end", LocalDate.of(year, 12, 31)).getResultList();
  }

  private ZoneId zone(AttendanceTimesheetEntity timesheet) {
    var assignment = assignment(timesheet);
    Domain.Branch branch = em.find(Domain.Branch.class, timesheet.branchId);
    if (branch == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Bảng công chưa liên kết chi nhánh.");
    return ZoneId.of(assignment != null && assignment.timezone != null ? assignment.timezone : branch.timezone);
  }

  private Domain.EmployeeAssignment assignment(AttendanceTimesheetEntity ts) {
    return access.assignments(ts.employeeId, ts.workDate).stream()
      .filter(a -> ts.branchId.equals(a.branchId)).findFirst().orElse(null);
  }

  private List<WorkTimeSegmentEntity> splitWorkTimeSegments(AttendanceTimesheetEntity ts, ZoneId zone) {
    Instant start = ts.actualStartUtc;
    Instant end = ts.actualEndUtc;
    if (start == null || end == null || !end.isAfter(start) || Duration.between(start, end).compareTo(Duration.ofHours(24)) > 0)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Khoảng thời gian thực tế của bảng công không hợp lệ.");

    var breaks = em.createQuery("""
      select b from BreakRecordEntity b where b.employeeId=:employee
      and b.startTimeUtc<:end and (b.endTimeUtc is null or b.endTimeUtc>:start) order by b.startTimeUtc
      """, BreakRecordEntity.class).setParameter("employee", ts.employeeId)
      .setParameter("start", start).setParameter("end", end).getResultList();
    if (breaks.stream().anyMatch(b -> b.endTimeUtc == null || !b.endTimeUtc.isAfter(b.startTimeUtc)))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Bảng công có khoảng nghỉ chưa kết thúc hoặc không hợp lệ.");

    var cuts = new TreeSet<Instant>(List.of(start, end));
    for (BreakRecordEntity b : breaks) {
      if (b.startTimeUtc.isAfter(start)) cuts.add(b.startTimeUtc);
      if (b.endTimeUtc.isBefore(end)) cuts.add(b.endTimeUtc);
    }
    var transition = zone.getRules().nextTransition(start);
    if (transition != null && transition.getInstant().isBefore(end)) cuts.add(transition.getInstant());

    LocalDate firstDay = start.atZone(zone).toLocalDate();
    LocalDate lastDay = end.minusNanos(1).atZone(zone).toLocalDate();
    for (LocalDate day = firstDay; !day.isAfter(lastDay); day = day.plusDays(1)) {
      for (int hour : List.of(0, 4, 6, 14, 20)) {
        if (hour == 14 && eve(day) == null) continue;
        Instant cut = day.atTime(hour, 0).atZone(zone).toInstant();
        if (cut.isAfter(start) && cut.isBefore(end)) cuts.add(cut);
      }
    }

    var assignment = assignment(ts);
    String state = resolveEffectiveStateCode(ts, assignment);
    var calendar = new HashMap<LocalDate, PublicHolidayEntity>();
    for (int year = firstDay.getYear(); year <= lastDay.getYear(); year++) {
      var rows = holidays(state, year);
      if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Thiếu lịch lễ đã xác minh cho địa điểm/bang " + state + " năm " + year + ".");
      rows.forEach(h -> calendar.putIfAbsent(h.holidayDate, h));
    }

    List<Instant> points = List.copyOf(cuts);
    var segments = new ArrayList<WorkTimeSegmentEntity>();
    long breakNanos = 0;
    long workNanos = 0;
    long nanosPerMinute = Duration.ofMinutes(1).toNanos();
    for (int i = 1; i < points.size(); i++) {
      Instant from = points.get(i - 1);
      Instant to = points.get(i);
      long nanos = Duration.between(from, to).toNanos();
      if (breaks.stream().anyMatch(b -> !from.isBefore(b.startTimeUtc) && from.isBefore(b.endTimeUtc))) {
        breakNanos += nanos;
        continue;
      }
      // Carry partial minutes forward so splitting never loses a whole payable minute.
      int minutes = (int) ((workNanos + nanos) / nanosPerMinute - workNanos / nanosPerMinute);
      workNanos += nanos;
      if (minutes == 0) continue;
      var segment = new WorkTimeSegmentEntity();
      segment.timesheetId = ts.timesheetId;
      segment.employeeId = ts.employeeId;
      segment.segmentStartUtc = from;
      segment.segmentEndUtc = to;
      segment.payableMinutes = minutes;
      classify(segment, zone, firstDay, calendar);
      segments.add(segment);
    }
    if (ts.actualBreakMinutes != null && ts.actualBreakMinutes > breakNanos / nanosPerMinute)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Thiếu thời điểm bắt đầu hoặc kết thúc nghỉ để phân bổ phụ cấp.");
    return segments;
  }

  private static String eve(LocalDate date) {
    if (date.getMonth() != Month.DECEMBER) return null;
    return switch (date.getDayOfMonth()) {
      case 24 -> "CHRISTMAS_EVE";
      case 31 -> "NEW_YEAR_EVE";
      default -> null;
    };
  }

  private static boolean special(LocalDate date) {
    return (date.getMonth() == Month.MAY && date.getDayOfMonth() == 1)
      || (date.getMonth() == Month.DECEMBER && (date.getDayOfMonth() == 25 || date.getDayOfMonth() == 26));
  }

  private static List<String> dayCodes(WorkTimeSegmentEntity segment, ZoneId zone) {
    List<String> codes = new ArrayList<>();
    if (segment.isSunday) codes.add("SUNDAY");
    if (segment.isHoliday) codes.add("HOLIDAY");
    if (segment.isSpecialDay) {
      var local = segment.segmentStartUtc.atZone(zone);
      var date = local.toLocalDate();
      String code = local.getHour() >= 14 ? eve(date) : null;
      if (code == null && (special(date) || (segment.isDeepNight && special(date.minusDays(1))))) code = "SPECIAL_HOLIDAY";
      if (code != null) codes.add(code);
    }
    return codes;
  }

  private void classify(WorkTimeSegmentEntity segment, ZoneId zone, LocalDate firstDay, Map<LocalDate, PublicHolidayEntity> calendar) {
    var local = segment.segmentStartUtc.atZone(zone);
    LocalDate date = local.toLocalDate();
    int hour = local.getHour();
    segment.isNight = hour >= 20 || hour < 6;
    segment.isDeepNight = hour < 4 && firstDay.equals(date.minusDays(1));
    segment.isSunday = date.getDayOfWeek() == DayOfWeek.SUNDAY
      || (segment.isDeepNight && date.minusDays(1).getDayOfWeek() == DayOfWeek.SUNDAY);
    PublicHolidayEntity holiday = calendar.get(date);
    if (holiday == null && segment.isDeepNight) holiday = calendar.get(date.minusDays(1));
    segment.isHoliday = holiday != null;
    segment.holidayId = holiday == null ? null : holiday.holidayId;
    segment.isSpecialDay = special(date) || (hour >= 14 && eve(date) != null)
      || (segment.isDeepNight && special(date.minusDays(1)));
    segment.segmentType = segment.isSpecialDay ? "SPECIAL_DAY" : segment.isHoliday ? "HOLIDAY"
      : segment.isSunday ? "SUNDAY" : segment.isDeepNight ? "DEEP_NIGHT" : segment.isNight ? "NIGHT" : "REGULAR";
    segment.classificationVersion = "ESTG_3B_V2";
  }

  private record ApprovedWage(WageRateEntity wage, BigDecimal hourlyBase) {}

  private ApprovedWage wage(Long employee, LocalDate day) {
    var rows = em.createQuery("""
      select w, c from WageRateEntity w, EmploymentContractEntity c where w.contractId=c.contractId and c.employeeId=:employee
      and c.status='ACTIVE' and c.startDate<=:day and (c.endDate is null or c.endDate>=:day)
      and w.approvalStatus='APPROVED' and w.currencyCode='EUR' and w.validFrom<=:day and (w.validTo is null or w.validTo>=:day)
      order by w.validFrom desc
      """, Object[].class).setParameter("employee", employee).setParameter("day", day).setMaxResults(2).getResultList();
    if (rows.size() != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Cần đúng một mức lương EUR đã duyệt tại ngày làm việc.");
    WageRateEntity w = (WageRateEntity) rows.getFirst()[0];
    EmploymentContractEntity c = (EmploymentContractEntity) rows.getFirst()[1];
    BigDecimal base = w.sfnApprovedHourlyBaseEur != null
      ? w.sfnApprovedHourlyBaseEur
      : (w.grossHourlyEur != null
          ? w.grossHourlyEur
          : (w.grossMonthlyEur != null && c.standardWeeklyMinutes != null && c.standardWeeklyMinutes > 0
              ? EmployeeService.impliedHourlyFromMonthly(w.grossMonthlyEur, c.standardWeeklyMinutes)
              : null));
    if (base == null || base.signum() <= 0)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Thiếu đơn giá giờ đã duyệt để tính SFN.");
    return new ApprovedWage(w, base);
  }

  private record PolicyBundle(AllowancePolicyEntity policy, Map<String, AllowanceRateEntity> rates) {}

  private String resolveEffectiveStateCode(AttendanceTimesheetEntity ts, Domain.EmployeeAssignment assignment) {
    if (ts.shiftId != null) {
      ShiftScheduleEntity shift = em.find(ShiftScheduleEntity.class, ts.shiftId);
      if (shift != null && shift.workLocationId != null) {
        Domain.WorkLocation shiftLoc = em.find(Domain.WorkLocation.class, shift.workLocationId);
        if (shiftLoc != null && shiftLoc.stateCode != null && !shiftLoc.stateCode.isBlank()) {
          return shiftLoc.stateCode;
        }
      }
    }
    if (ts.workLocationId != null) {
      Domain.WorkLocation tsLoc = em.find(Domain.WorkLocation.class, ts.workLocationId);
      if (tsLoc != null && tsLoc.stateCode != null && !tsLoc.stateCode.isBlank()) {
        return tsLoc.stateCode;
      }
    }
    if (assignment != null) {
      if (assignment.workLocationId != null) {
        Domain.WorkLocation asgLoc = em.find(Domain.WorkLocation.class, assignment.workLocationId);
        if (asgLoc != null && asgLoc.stateCode != null && !asgLoc.stateCode.isBlank()) {
          return asgLoc.stateCode;
        }
      }
      if (assignment.stateCode != null && !assignment.stateCode.isBlank()) {
        return assignment.stateCode;
      }
    }
    Domain.Branch branch = em.find(Domain.Branch.class, ts.branchId);
    String state = branch != null ? branch.stateCode : null;
    if (state == null || state.isBlank()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Địa điểm làm việc chưa cấu hình mã bang Đức để tra lịch lễ.");
    }
    return state;
  }

  private PolicyBundle policyBundle(String entity, LocalDate day) {
    var policies = em.createQuery("""
      select p from AllowancePolicyEntity p where p.legalEntityId=:entity and p.approvalStatus='ACTIVE'
      and p.validFrom<=:day and (p.validTo is null or p.validTo>=:day)
      """, AllowancePolicyEntity.class).setParameter("entity", entity).setParameter("day", day).setMaxResults(2).getResultList();
    if (policies.size() != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Cần đúng một chính sách SFN hiệu lực cho pháp nhân.");
    var policy = policies.getFirst();
    var result = new HashMap<String, AllowanceRateEntity>();
    for (var rate : em.createQuery("select r from AllowanceRateEntity r where r.policyId=:id", AllowanceRateEntity.class)
      .setParameter("id", policy.policyId).getResultList()) {
      if (rate.paymentPercent.signum() < 0 || result.putIfAbsent(rate.allowanceCode, rate) != null)
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Tỷ lệ phụ cấp chưa được cấu hình hợp lệ.");
    }
    return new PolicyBundle(policy, result);
  }

  public List<AllowancePolicyDto> listPolicies(String legalEntityId) {
    String q = "SELECT p FROM AllowancePolicyEntity p";
    if (legalEntityId != null && !legalEntityId.isBlank()) q += " WHERE p.legalEntityId = :le";
    q += " ORDER BY p.legalEntityId ASC, p.validFrom DESC, p.versionNumber DESC, p.policyId DESC";
    var query = em.createQuery(q, AllowancePolicyEntity.class);
    if (legalEntityId != null && !legalEntityId.isBlank()) query.setParameter("le", legalEntityId);
    return query.getResultList().stream().map(this::toPolicyDto).toList();
  }

  public AllowancePolicyDto savePolicyVersion(
    String legalEntityId,
    String policyCode,
    LocalDate validFrom,
    LocalDate validTo,
    String stackingMode,
    String referenceDocument,
    String description,
    String approvedByUserId,
    List<AllowanceRateDto> rateInputs
  ) {
    if (legalEntityId == null || legalEntityId.isBlank() || em.find(Domain.LegalEntity.class, legalEntityId) == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pháp nhân áp dụng chính sách SFN không hợp lệ.");
    }
    if (policyCode == null || policyCode.isBlank() || validFrom == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mã chính sách và ngày hiệu lực là bắt buộc.");
    }
    if (validTo != null && validTo.isBefore(validFrom)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày kết thúc hiệu lực không được trước ngày bắt đầu.");
    }
    String normMode = "PRIORITY_MAX".equalsIgnoreCase(stackingMode) ? "PRIORITY_MAX" : "ADDITIVE";
    if (rateInputs == null || rateInputs.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cần khai báo ít nhất 1 tỷ lệ phụ cấp.");
    }

    // Close or supersede existing active policies overlapping validFrom
    List<AllowancePolicyEntity> existing = em.createQuery(
      "SELECT p FROM AllowancePolicyEntity p WHERE p.legalEntityId = :le AND p.approvalStatus = 'ACTIVE' ORDER BY p.versionNumber DESC",
      AllowancePolicyEntity.class
    ).setParameter("le", legalEntityId).getResultList();
    int nextVersion = existing.stream().mapToInt(p -> p.versionNumber != null ? p.versionNumber : 1).max().orElse(0) + 1;

    for (AllowancePolicyEntity old : existing) {
      if (!old.validFrom.isBefore(validFrom)) {
        old.approvalStatus = "ARCHIVED";
      } else if (old.validTo == null || !old.validTo.isBefore(validFrom)) {
        old.validTo = validFrom.minusDays(1);
      }
    }

    AllowancePolicyEntity policy = new AllowancePolicyEntity();
    policy.legalEntityId = legalEntityId;
    policy.policyCode = policyCode.trim().toUpperCase(Locale.ROOT);
    policy.validFrom = validFrom;
    policy.validTo = validTo;
    policy.approvalStatus = "ACTIVE";
    policy.approvedByUserId = approvedByUserId;
    policy.stackingMode = normMode;
    policy.versionNumber = nextVersion;
    policy.referenceDocument = referenceDocument != null && !referenceDocument.isBlank()
      ? referenceDocument.trim() : "SFN-Tarifvertrag / Hausvereinbarung";
    policy.description = description != null && !description.isBlank() ? description.trim() : null;
    em.persist(policy);
    em.flush();

    Set<String> seenCodes = new HashSet<>();
    for (AllowanceRateDto rIn : rateInputs) {
      if (rIn.allowanceCode() == null || rIn.allowanceCode().isBlank() || rIn.paymentPercent() == null || rIn.paymentPercent().signum() < 0) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tỷ lệ phụ cấp không hợp lệ.");
      }
      String code = rIn.allowanceCode().trim().toUpperCase(Locale.ROOT);
      if (!seenCodes.add(code)) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trùng mã phụ cấp: " + code);
      }
      AllowanceRateEntity rate = new AllowanceRateEntity();
      rate.policyId = policy.policyId;
      rate.allowanceCode = code;
      rate.paymentPercent = rIn.paymentPercent();
      rate.stackingGroup = (rIn.stackingGroup() != null && !rIn.stackingGroup().isBlank())
        ? rIn.stackingGroup().trim().toUpperCase(Locale.ROOT)
        : (List.of("NIGHT", "DEEP_NIGHT").contains(code) ? "NIGHT" : "DAY");
      rate.stackingBehavior = "NIGHT".equals(rate.stackingGroup) && "ADDITIVE".equals(normMode) ? "ADD" : "MAX_OF_DAY";
      em.persist(rate);
    }
    em.flush();
    return toPolicyDto(policy);
  }

  private AllowancePolicyDto toPolicyDto(AllowancePolicyEntity p) {
    List<AllowanceRateDto> rateDtos = em.createQuery(
      "SELECT r FROM AllowanceRateEntity r WHERE r.policyId = :id ORDER BY r.allowanceRateId ASC",
      AllowanceRateEntity.class
    ).setParameter("id", p.policyId).getResultList().stream()
      .map(r -> new AllowanceRateDto(r.allowanceRateId, r.allowanceCode, r.paymentPercent, r.stackingGroup, r.stackingBehavior))
      .toList();
    return new AllowancePolicyDto(
      p.policyId, p.legalEntityId, p.policyCode, p.validFrom, p.validTo,
      p.approvalStatus, p.approvedByUserId, p.referenceDocument,
      p.stackingMode != null ? p.stackingMode : "ADDITIVE",
      p.versionNumber != null ? p.versionNumber : 1,
      p.description, rateDtos
    );
  }

  private static int taxLimit(String code) {
    return switch (code) {
      case "NIGHT" -> 25;
      case "DEEP_NIGHT" -> 40;
      case "SUNDAY" -> 50;
      case "HOLIDAY", "NEW_YEAR_EVE" -> 125;
      case "SPECIAL_HOLIDAY", "CHRISTMAS_EVE" -> 150;
      default -> 0;
    };
  }

  private static BigDecimal amount(int minutes, BigDecimal wage, BigDecimal percent) {
    return wage.multiply(percent).multiply(BigDecimal.valueOf(minutes))
      .divide(BigDecimal.valueOf(6000), 2, RoundingMode.HALF_UP);
  }

  private AllowanceCalculationEntity calculation(WorkTimeSegmentEntity segment, ApprovedWage approvedWage, AllowanceRateEntity rate) {
    WageRateEntity wage = approvedWage.wage();
    BigDecimal base = approvedWage.hourlyBase();
    var row = new AllowanceCalculationEntity();
    row.segmentId = segment.segmentId;
    row.timesheetId = segment.timesheetId;
    row.employeeId = segment.employeeId;
    row.allowanceCode = rate.allowanceCode;
    row.allowanceRateId = rate.allowanceRateId;
    row.wageRateId = wage.wageRateId;
    row.baseWageEur = base.setScale(2, RoundingMode.HALF_UP);
    row.ratePercent = rate.paymentPercent;
    row.taxExemptPercent = BigDecimal.valueOf(taxLimit(rate.allowanceCode));
    row.paidAmountEur = amount(segment.payableMinutes, base, row.ratePercent);
    row.taxExemptAmountEur = row.paidAmountEur.min(amount(segment.payableMinutes, base.min(TAX_EXEMPT_BASE_CAP), row.taxExemptPercent));
    row.taxableAmountEur = row.paidAmountEur.subtract(row.taxExemptAmountEur);
    row.socialInsuranceExemptAmountEur = row.taxExemptAmountEur.min(amount(segment.payableMinutes, base.min(SV_EXEMPT_BASE_CAP), row.ratePercent.min(row.taxExemptPercent)));
    row.calculationStatus = "CALCULATED";
    row.calculationTraceJson = """
      {"classification":"ESTG_3B_V2","rateId":%d,"wageId":%d,"hourlyBase":"%s","minutes":%d,"taxBaseCap":50,"socialBaseCap":25}
      """.formatted(rate.allowanceRateId, wage.wageRateId, base.toPlainString(), segment.payableMinutes).strip();
    return row;
  }

  public TimesheetAllowanceBreakdownDto calculateAllowancesForTimesheet(Long id) {
    var ts = timesheet(id, LockModeType.PESSIMISTIC_WRITE);
    if (Boolean.TRUE.equals(ts.isLocked) || !"APPROVED".equals(ts.status))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Chỉ tính phụ cấp cho bảng công đã duyệt và chưa khóa.");
    return compute(ts, true);
  }

  public TimesheetAllowanceBreakdownDto getTimesheetAllowance(Long id) {
    return read(timesheet(id, LockModeType.NONE));
  }

  private AttendanceTimesheetEntity timesheet(Long id, LockModeType lock) {
    var ts = em.find(AttendanceTimesheetEntity.class, id, lock);
    if (ts == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bảng công.");
    return ts;
  }

  private TimesheetAllowanceBreakdownDto compute(AttendanceTimesheetEntity ts, boolean save) {
    ZoneId zone = zone(ts);
    var segments = splitWorkTimeSegments(ts, zone);
    if (save) {
      em.createQuery("delete from AllowanceCalculationEntity a where a.timesheetId=:id").setParameter("id", ts.timesheetId).executeUpdate();
      em.createQuery("delete from WorkTimeSegmentEntity s where s.timesheetId=:id").setParameter("id", ts.timesheetId).executeUpdate();
    }
    var results = new ArrayList<SegmentCalculationDto>();
    var branch = em.find(Domain.Branch.class, ts.branchId);
    Map<LocalDate, PolicyBundle> policyCache = new HashMap<>();
    Map<LocalDate, ApprovedWage> wageCache = new HashMap<>();
    for (var segment : segments) {
      if (save) em.persist(segment);
      var day = segment.segmentStartUtc.atZone(zone).toLocalDate();
      var dayCodes = dayCodes(segment, zone);
      if (!segment.isNight && dayCodes.isEmpty()) continue;
      PolicyBundle bundle = policyCache.computeIfAbsent(day, d -> policyBundle(branch.legalEntityId, d));
      var rates = bundle.rates();
      var candidates = new ArrayList<AllowanceRateEntity>();
      if (segment.isNight) {
        var night = rates.get(segment.isDeepNight ? "DEEP_NIGHT" : "NIGHT");
        if (night == null && segment.isDeepNight) night = rates.get("NIGHT");
        if (night != null) candidates.add(night);
      }
      dayCodes.stream().map(rates::get).filter(Objects::nonNull)
        .max(Comparator.comparing((AllowanceRateEntity r) -> r.paymentPercent).thenComparingInt(r -> taxLimit(r.allowanceCode)))
        .ifPresent(candidates::add);
      List<AllowanceRateEntity> applicable = "PRIORITY_MAX".equalsIgnoreCase(bundle.policy().stackingMode)
        ? candidates.stream()
            .max(Comparator.comparing((AllowanceRateEntity r) -> r.paymentPercent).thenComparingInt(r -> taxLimit(r.allowanceCode)))
            .map(List::of).orElse(List.of())
        : candidates;
      var rows = applicable.stream().filter(rate -> rate.paymentPercent.signum() > 0)
        .map(rate -> calculation(segment, wageCache.computeIfAbsent(day, d -> wage(ts.employeeId, d)), rate)).toList();
      if (save) rows.forEach(em::persist);
      if (!rows.isEmpty()) results.add(toDto(segment, rows, zone));
    }
    if (save) {
      ts.recalculationRequired = false;
      ts.updatedAtUtc = Instant.now();
    }
    int minutes = segments.stream().mapToInt(s -> s.payableMinutes).sum();
    return breakdown(ts, zone, minutes, results, null);
  }

  private TimesheetAllowanceBreakdownDto read(AttendanceTimesheetEntity ts) {
    var saved = em.createQuery("""
      select s from WorkTimeSegmentEntity s where s.timesheetId=:id and s.classificationVersion='ESTG_3B_V2'
      order by s.segmentStartUtc
      """, WorkTimeSegmentEntity.class).setParameter("id", ts.timesheetId).getResultList();
    if (!saved.isEmpty()) {
      ZoneId zone = zone(ts);
      var rows = em.createQuery("""
        select a from AllowanceCalculationEntity a where a.timesheetId=:id order by a.calculationId
        """, AllowanceCalculationEntity.class).setParameter("id", ts.timesheetId).getResultList();
      var groups = rows.stream().collect(java.util.stream.Collectors.groupingBy(a -> a.segmentId));
      var segments = saved.stream().filter(s -> groups.containsKey(s.segmentId))
        .map(s -> toDto(s, groups.get(s.segmentId), zone)).toList();
      return breakdown(ts, zone, saved.stream().mapToInt(s -> s.payableMinutes).sum(), segments, null);
    }
    if (Boolean.TRUE.equals(ts.isLocked))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Bảng công đã khóa và chưa có kết quả SFN theo phiên bản hiện tại.");
    if (!"APPROVED".equals(ts.status))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Bảng công chưa được duyệt.");
    return compute(ts, false);
  }

  private static BigDecimal sum(List<AllowanceCalculationEntity> rows, java.util.function.Function<AllowanceCalculationEntity, BigDecimal> field) {
    return rows.stream().map(field).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private static SegmentCalculationDto toDto(WorkTimeSegmentEntity s, List<AllowanceCalculationEntity> rows, ZoneId zone) {
    var trace = rows.stream().map(r -> r.allowanceCode + " " + r.ratePercent.toPlainString() + "% (rate #" + r.allowanceRateId
      + ", wage #" + r.wageRateId + ")").collect(java.util.stream.Collectors.joining(" + "));
    return new SegmentCalculationDto(s.segmentId, s.timesheetId, local(s.segmentStartUtc, zone), local(s.segmentEndUtc, zone),
      s.payableMinutes, s.segmentType, s.isNight, s.isDeepNight, s.isSunday, s.isHoliday, s.isSpecialDay, rows.getFirst().baseWageEur,
      sum(rows, r -> r.ratePercent), sum(rows, r -> r.paidAmountEur), sum(rows, r -> r.taxExemptPercent),
      sum(rows, r -> r.taxExemptAmountEur), sum(rows, r -> r.taxableAmountEur), sum(rows, r -> r.socialInsuranceExemptAmountEur), trace);
  }

  private static String local(Instant instant, ZoneId zone) {
    return instant == null ? "--:--" : instant.atZone(zone).toOffsetDateTime().toString();
  }

  private TimesheetAllowanceBreakdownDto breakdown(AttendanceTimesheetEntity ts, ZoneId zone, int minutes,
      List<SegmentCalculationDto> segments, String issue) {
    var employee = em.find(EmployeeEntity.class, ts.employeeId);
    return new TimesheetAllowanceBreakdownDto(ts.timesheetId, ts.employeeId,
      employee == null ? "#" + ts.employeeId : employee.displayName, employee == null ? "" : employee.employeeCode,
      ts.workDate, local(ts.actualStartUtc, zone), local(ts.actualEndUtc, zone), minutes,
      segments.isEmpty() ? BigDecimal.ZERO : segments.getFirst().baseWageEur(),
      total(segments, SegmentCalculationDto::paidAmountEur), total(segments, SegmentCalculationDto::taxExemptAmountEur),
      total(segments, SegmentCalculationDto::taxableAmountEur), total(segments, SegmentCalculationDto::socialInsuranceExemptAmountEur),
      segments, issue, Boolean.TRUE.equals(ts.isLocked));
  }

  private static <T> BigDecimal total(List<T> list, java.util.function.Function<T, BigDecimal> field) {
    return list.stream().map(field).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  public BranchAllowanceSummaryDto getBranchAllowanceSummary(String branchId, LocalDate fromDate, LocalDate toDate) {
    LocalDate start = fromDate == null ? LocalDate.now(BERLIN_ZONE).minusDays(30) : fromDate;
    LocalDate end = toDate == null ? LocalDate.now(BERLIN_ZONE) : toDate;
    if (end.isBefore(start)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng ngày không hợp lệ.");
    var timesheets = em.createQuery("""
      select t from AttendanceTimesheetEntity t where t.branchId=:branch and t.workDate between :start and :end
      and t.status in ('APPROVED','LOCKED') order by t.workDate desc, t.timesheetId desc
      """, AttendanceTimesheetEntity.class).setParameter("branch", branchId)
      .setParameter("start", start).setParameter("end", end).getResultList();
    var results = timesheets.stream().map(ts -> {
      try {
        return read(ts);
      } catch (ResponseStatusException e) {
        if (e.getStatusCode() != HttpStatus.CONFLICT) throw e;
        return breakdown(ts, BERLIN_ZONE, ts.workedMinutes == null ? 0 : ts.workedMinutes, List.of(), e.getReason());
      }
    }).toList();
    return new BranchAllowanceSummaryDto(branchId, start, end, results.size(),
      total(results, TimesheetAllowanceBreakdownDto::totalPaidAmountEur),
      total(results, TimesheetAllowanceBreakdownDto::totalTaxExemptAmountEur),
      total(results, TimesheetAllowanceBreakdownDto::totalTaxableAmountEur),
      total(results, TimesheetAllowanceBreakdownDto::totalSvExemptAmountEur), results);
  }
}
