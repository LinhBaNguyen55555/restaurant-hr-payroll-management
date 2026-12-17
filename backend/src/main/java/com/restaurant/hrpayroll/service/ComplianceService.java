package com.restaurant.hrpayroll.service;

import com.restaurant.hrpayroll.entity.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class ComplianceService {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final String RULE_VERSION = "ARBZG_2026_V1";

  @PersistenceContext
  private EntityManager em;

  private final Access access;
  private final LaborLawChecker lawChecker;

  public ComplianceService(Access access, LaborLawChecker lawChecker) {
    this.access = access;
    this.lawChecker = lawChecker;
  }

  public record ComplianceIncidentDto(
    Long incidentId,
    Long employeeId,
    String employeeName,
    String employeeCode,
    String branchId,
    String branchName,
    Long shiftId,
    Long timesheetId,
    String sourcePhase,
    String ruleCode,
    String legalReference,
    String ruleVersion,
    String employeeGroup,
    LocalDate workDate,
    String severity,
    String status,
    String detailsVi,
    String detailsDe,
    String justificationNotes,
    String evidenceUrl,
    String resolutionOutcome,
    boolean requiresHrSignoff,
    String resolvedByUserId,
    Instant resolvedAtUtc,
    Instant createdAtUtc
  ) {}

  public record ComplianceHistoryDto(
    Long historyId,
    Long incidentId,
    String actionType,
    String previousStatus,
    String newStatus,
    String actorUserId,
    String actorRole,
    String justificationNotes,
    String evidenceUrl,
    Instant createdAtUtc
  ) {}

  public record EmployeeMonitoringDto(
    Long employeeId,
    String employeeName,
    String employeeCode,
    String branchId,
    String branchName,
    String employeeGroup,
    LocalDate avgWindowStart,
    LocalDate avgWindowEnd,
    int avgWindowMinutes,
    double avgHoursPerWorkday,
    int avgMaxAllowedMinutes,
    boolean exceedsAverage8h,
    int workedSundaysYear,
    int freeSundaysRemaining,
    int minRequiredFreeSundays,
    boolean freeSundayRisk,
    int openCompensatoryRestCount,
    int overdueCompensatoryRestCount
  ) {}

  public record ComplianceKpiDto(
    int totalIncidents,
    int openCount,
    int inReviewCount,
    int blockerCount,
    int warningCount,
    int resolvedCount,
    int overdueRestCount,
    int avgWindowBreaches,
    int freeSundayAlerts
  ) {}

  public record ComplianceDashboardDto(
    ComplianceKpiDto kpis,
    List<ComplianceIncidentDto> incidents,
    List<EmployeeMonitoringDto> employeeMonitoring,
    List<ComplianceRuleEntity> rules,
    boolean restaurantRestExceptionEnabled,
    int minFreeSundaysPerYear
  ) {}

  public void syncBranchCompliance(String branchId, LocalDate fromDate, LocalDate toDate) {
    if (branchId == null || branchId.isBlank()) return;
    LocalDate end = toDate != null ? toDate : LocalDate.now(BERLIN);
    LocalDate start = fromDate != null ? fromDate : end.minusDays(30);
    if (end.isBefore(start)) return;

    Instant pStart = start.atStartOfDay(BERLIN).toInstant();
    Instant pEnd = end.plusDays(1).atStartOfDay(BERLIN).toInstant();
    Domain.Branch branch = em.find(Domain.Branch.class, branchId);
    if (branch == null) return;
    Domain.LegalEntity entity = lawChecker.resolveLegalEntityForBranch(branchId);
    boolean hospitalityEx = entity != null && entity.restaurantRestExceptionEnabled;
    int minFreeSundays = entity != null ? entity.minFreeSundaysPerYear : 15;

    Map<String, ComplianceRuleEntity> ruleMap = loadRuleMap();

    // 1. Evaluate Planned Shifts (PLANNED phase - F08.01)
    LaborLawChecker.CheckSummary plannedSummary = lawChecker.validateSchedule(branchId, pStart, pEnd);
    for (LaborLawChecker.Violation v : plannedSummary.violations()) {
      if (v.employeeId() == null) continue;
      ShiftScheduleEntity shift = v.shiftId() != null ? em.find(ShiftScheduleEntity.class, v.shiftId()) : null;
      LocalDate wDate = shift != null ? shift.plannedStartUtc.atZone(BERLIN).toLocalDate() : start;
      String group = resolveEmployeeGroup(v.employeeId(), wDate);
      upsertIncident(
        v.employeeId(), branchId, v.shiftId(), null, "PLANNED",
        mapViolationToRuleCode(v.code()), v.legalBasis(), group, wDate,
        v.severity(), v.messageVi(), v.messageDe(), ruleMap
      );
      if ("REST_PERIOD_10H_EXCEPTION".equals(v.code()) && shift != null) {
        ensureRest10hCompensationObligation(v.employeeId(), branchId, wDate);
      }
    }

    // 2. Evaluate Actual Timesheets (ACTUAL phase - F08.01, F08.02, F08.03, F08.04)
    List<AttendanceTimesheetEntity> actualSheets = em.createQuery(
      "SELECT t FROM AttendanceTimesheetEntity t WHERE t.branchId = :b AND t.workDate BETWEEN :s AND :e AND t.actualStartUtc IS NOT NULL ORDER BY t.actualStartUtc ASC",
      AttendanceTimesheetEntity.class
    ).setParameter("b", branchId).setParameter("s", start).setParameter("e", end).getResultList();

    Map<Long, List<AttendanceTimesheetEntity>> actualByEmp = new LinkedHashMap<>();
    for (AttendanceTimesheetEntity ts : actualSheets) {
      actualByEmp.computeIfAbsent(ts.employeeId, k -> new ArrayList<>()).add(ts);
    }

    for (Map.Entry<Long, List<AttendanceTimesheetEntity>> entry : actualByEmp.entrySet()) {
      Long empId = entry.getKey();
      EmployeeEntity emp = em.find(EmployeeEntity.class, empId);
      List<AttendanceTimesheetEntity> empSheets = entry.getValue();

      for (int i = 0; i < empSheets.size(); i++) {
        AttendanceTimesheetEntity ts = empSheets.get(i);
        LocalDate workDay = ts.workDate != null ? ts.workDate : ts.actualStartUtc.atZone(BERLIN).toLocalDate();
        String group = resolveEmployeeGroup(empId, workDay);

        if (ts.actualEndUtc != null) {
          int worked = ts.workedMinutes != null ? ts.workedMinutes : 0;
          int brk = ts.actualBreakMinutes != null ? ts.actualBreakMinutes : 0;
          boolean isYouth = emp != null && emp.dateOfBirth != null && Period.between(emp.dateOfBirth, workDay).getYears() < 18;

          // Daily limits (ArbZG §3 / JArbSchG §8)
          if (isYouth && worked > 480) {
            upsertIncident(empId, branchId, ts.shiftId, ts.timesheetId, "ACTUAL", "SPECIAL_GROUP_RESTRICTION", "JArbSchG §8", "YOUTH", workDay,
              "BLOCKER",
              "Công thực tế (" + hoursStr(worked) + ") vượt giới hạn 8h/ngày đối với lao động vị thành niên.",
              "Ist-Arbeitszeit (" + hoursStr(worked) + ") überschreitet 8h-Grenze für Jugendliche.",
              ruleMap);
          } else if (worked > 600) {
            upsertIncident(empId, branchId, ts.shiftId, ts.timesheetId, "ACTUAL", "MAX_DAILY_WORK", "ArbZG §3", group, workDay,
              "BLOCKER",
              "Công thực tế ngày " + workDay + " (" + hoursStr(worked) + ") vượt trần tuyệt đối 10 giờ/ngày.",
              "Ist-Arbeitszeit am " + workDay + " (" + hoursStr(worked) + ") überschreitet 10 Stunden täglich.",
              ruleMap);
          } else if (worked > 480) {
            upsertIncident(empId, branchId, ts.shiftId, ts.timesheetId, "ACTUAL", "MAX_DAILY_WORK", "ArbZG §3 Satz 2", group, workDay,
              "WARNING",
              "Công thực tế ngày " + workDay + " (" + hoursStr(worked) + ") vượt 8h/ngày; cần bù trong kỳ bình quân 24 tuần.",
              "Ist-Arbeitszeit am " + workDay + " (" + hoursStr(worked) + ") > 8h; Ausgleich innerhalb 24 Wochen erforderlich.",
              ruleMap);
          }

          // Break rules (ArbZG §4 / JArbSchG §11)
          if (isYouth) {
            if ((worked > 360 && brk < 60) || (worked > 270 && brk < 30)) {
              upsertIncident(empId, branchId, ts.shiftId, ts.timesheetId, "ACTUAL", "BREAK_MINIMUM", "JArbSchG §11", "YOUTH", workDay,
                "BLOCKER",
                "Thiếu giờ nghỉ bắt buộc cho lao động vị thành niên (nghỉ " + brk + " phút / làm " + hoursStr(worked) + ").",
                "Unzureichende Pause für Jugendliche (" + brk + " Min. bei " + hoursStr(worked) + ").",
                ruleMap);
            }
          } else if ((worked > 540 && brk < 45) || (worked > 360 && brk < 30)) {
            int req = worked > 540 ? 45 : 30;
            upsertIncident(empId, branchId, ts.shiftId, ts.timesheetId, "ACTUAL", "BREAK_MINIMUM", "ArbZG §4", group, workDay,
              "WARNING",
              "Nghỉ giữa ca thực tế chỉ đạt " + brk + " phút (quy định tối thiểu " + req + " phút theo ArbZG §4).",
              "Ist-Pause beträgt nur " + brk + " Min. (Mindestpause " + req + " Min. nach ArbZG §4).",
              ruleMap);
          }

          // Actual rest period to next shift (ArbZG §5(1) / §5(2))
          if (i + 1 < empSheets.size()) {
            AttendanceTimesheetEntity next = empSheets.get(i + 1);
            if (next.actualStartUtc != null && !next.actualStartUtc.isBefore(ts.actualEndUtc)) {
              long restMins = Duration.between(ts.actualEndUtc, next.actualStartUtc).toMinutes();
              long reqRest = isYouth ? 720 : 660;
              if (restMins < reqRest) {
                if (!isYouth && hospitalityEx && restMins >= 600) {
                  upsertIncident(empId, branchId, next.shiftId, next.timesheetId, "ACTUAL", "REST_BETWEEN_SHIFTS", "ArbZG §5 Abs. 2", group,
                    next.workDate, "WARNING",
                    "Ngoại lệ nhà hàng: Nghỉ giữa 2 ca thực tế đạt " + hoursStr((int) restMins) + " (< 11h, >= 10h). Phải bù >= 12h nghỉ trong 4 tuần.",
                    "Gaststättenausnahme ArbZG §5 Abs. 2: Ist-Ruhezeit " + hoursStr((int) restMins) + ". Ausgleich mind. 12h binnen 4 Wochen.",
                    ruleMap);
                  ensureRest10hCompensationObligation(empId, branchId, next.workDate);
                } else {
                  upsertIncident(empId, branchId, next.shiftId, next.timesheetId, "ACTUAL", "REST_BETWEEN_SHIFTS", isYouth ? "JArbSchG §11" : "ArbZG §5", group,
                    next.workDate, "BLOCKER",
                    "Vi phạm thời gian nghỉ giữa 2 ca thực tế: chỉ có " + hoursStr((int) restMins) + " (yêu cầu " + hoursStr((int) reqRest) + ").",
                    "Ist-Ruhezeitunterschreitung: nur " + hoursStr((int) restMins) + " (Mindestruhezeit " + hoursStr((int) reqRest) + ").",
                    ruleMap);
                }
              }
            }
          }

          // Special protected group checks (F08.04) - without copying confidential notes
          checkActualWorkRestrictions(empId, branchId, ts, workDay, group, ruleMap);
        }
      }

      // 24-Week Averaging Window check (F08.01)
      LaborLawChecker.AveragingWindowStats avg = lawChecker.computeAveragingWindow(empId, end);
      if (avg.exceedsAverage8h()) {
        upsertIncident(empId, branchId, null, null, "ACTUAL", "AVERAGING_WINDOW_48H", "ArbZG §3 Satz 2",
          resolveEmployeeGroup(empId, end), end, "WARNING",
          "Tổng giờ công thực tế 24 tuần (" + hoursStr(avg.totalActualWorkedMinutes()) + ") vượt mức bình quân 8h/ngày làm việc (" + avg.avgHoursPerWorkday() + "h/ngày).",
          "24-Wochen-Durchschnitt überschritten (" + avg.avgHoursPerWorkday() + "h/Werktag; Gesamt " + hoursStr(avg.totalActualWorkedMinutes()) + ").",
          ruleMap);
      }

      // Annual Free Sundays Quota & Overdue Compensatory Rest (F08.03)
      int year = end.getYear();
      LaborLawChecker.SundayQuotaStats sunStats = lawChecker.computeSundayQuota(empId, year, null, null);
      if (sunStats.projectedFreeSundays() < minFreeSundays) {
        upsertIncident(empId, branchId, null, null, "ACTUAL", "SUNDAY_COMP_REST", "ArbZG §11 Abs. 1",
          resolveEmployeeGroup(empId, end), end, "BLOCKER",
          "Số Chủ nhật nghỉ trọn vẹn năm " + year + " (" + sunStats.projectedFreeSundays() + ") thấp hơn mức tối thiểu " + minFreeSundays + " Chủ nhật.",
          "Freie Sonntage im Jahr " + year + " (" + sunStats.projectedFreeSundays() + ") unter Minimum (" + minFreeSundays + ").",
          ruleMap);
      }
    }

    // Flag overdue compensatory rests in branch
    LocalDate today = LocalDate.now(BERLIN);
    List<CompensatoryRestDayEntity> overdueRests = em.createQuery(
      "SELECT c FROM CompensatoryRestDayEntity c WHERE c.branchId = :b AND c.status <> 'COMPLETED' AND c.deadlineDate < :today",
      CompensatoryRestDayEntity.class
    ).setParameter("b", branchId).setParameter("today", today).getResultList();
    for (CompensatoryRestDayEntity r : overdueRests) {
      r.status = "OVERDUE";
      upsertIncident(r.employeeId, branchId, null, null, "ACTUAL", "SUNDAY_COMP_REST",
        r.policyReference != null ? r.policyReference : "ArbZG §11 Abs. 3",
        resolveEmployeeGroup(r.employeeId, r.relatedWorkDate), r.relatedWorkDate, "BLOCKER",
        "Quá hạn bố trí ngày nghỉ bù cho ngày làm việc " + r.relatedWorkDate + " (hạn chót: " + r.deadlineDate + ").",
        "Ersatzruhetag für Arbeitstag " + r.relatedWorkDate + " überfällig (Frist: " + r.deadlineDate + ").",
        ruleMap);
    }
  }

  public ComplianceDashboardDto getDashboard(
    List<String> scopedBranchIds,
    LocalDate fromDate,
    LocalDate toDate,
    String severityFilter,
    String sourcePhaseFilter,
    String groupFilter,
    String statusFilter
  ) {
    LocalDate end = toDate != null ? toDate : LocalDate.now(BERLIN);
    LocalDate start = fromDate != null ? fromDate : end.minusDays(30);
    if (end.isBefore(start)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng thời gian báo cáo không hợp lệ.");
    }

    for (String bId : scopedBranchIds) {
      syncBranchCompliance(bId, start, end);
    }

    boolean canViewSensitive = access.canViewSensitiveRestrictions();

    List<ComplianceIncidentEntity> rawIncidents = scopedBranchIds.isEmpty() ? List.of() : em.createQuery(
      "SELECT i FROM ComplianceIncidentEntity i WHERE i.branchId IN :bs ORDER BY i.createdAtUtc DESC, i.incidentId DESC",
      ComplianceIncidentEntity.class
    ).setParameter("bs", scopedBranchIds).getResultList();

    Map<Long, EmployeeEntity> empCache = new HashMap<>();
    Map<String, Domain.Branch> branchCache = new HashMap<>();

    List<ComplianceIncidentDto> filteredIncidents = rawIncidents.stream()
      .filter(i -> i.workDate == null || (!i.workDate.isBefore(start) && !i.workDate.isAfter(end)))
      .filter(i -> severityFilter == null || "ALL".equalsIgnoreCase(severityFilter) || severityFilter.equalsIgnoreCase(i.severity))
      .filter(i -> sourcePhaseFilter == null || "ALL".equalsIgnoreCase(sourcePhaseFilter) || sourcePhaseFilter.equalsIgnoreCase(i.sourcePhase))
      .filter(i -> groupFilter == null || "ALL".equalsIgnoreCase(groupFilter) || groupFilter.equalsIgnoreCase(i.employeeGroup))
      .filter(i -> statusFilter == null || "ALL".equalsIgnoreCase(statusFilter) || statusFilter.equalsIgnoreCase(i.status))
      .map(i -> toDto(i, empCache, branchCache, canViewSensitive))
      .toList();

    // Build Employee Monitoring Summary (Averaging 24w + Free Sundays F08.03)
    Set<Long> monitoredEmpIds = new LinkedHashSet<>();
    if (!scopedBranchIds.isEmpty()) {
      List<Domain.EmployeeAssignment> activeAssignments = em.createQuery(
        "SELECT a FROM EmployeeAssignment a WHERE a.branchId IN :bs AND a.validFrom <= :end AND (a.validTo IS NULL OR a.validTo >= :start)",
        Domain.EmployeeAssignment.class
      ).setParameter("bs", scopedBranchIds).setParameter("start", start).setParameter("end", end).getResultList();
      for (var a : activeAssignments) {
        Long id = Access.numericId(a.employeeId);
        if (id != null) monitoredEmpIds.add(id);
      }
    }

    List<EmployeeMonitoringDto> monitoring = new ArrayList<>();
    int year = end.getYear();
    int overdueRestTotal = 0;
    int avgBreaches = 0;
    int freeSundayAlerts = 0;

    boolean anyHospitalityEx = false;
    int displayMinFree = 15;

    for (String bId : scopedBranchIds) {
      Domain.LegalEntity le = lawChecker.resolveLegalEntityForBranch(bId);
      if (le != null) {
        if (le.restaurantRestExceptionEnabled) anyHospitalityEx = true;
        displayMinFree = le.minFreeSundaysPerYear;
      }
    }

    for (Long empId : monitoredEmpIds) {
      EmployeeEntity emp = empCache.computeIfAbsent(empId, id -> em.find(EmployeeEntity.class, id));
      if (emp == null || !"ACTIVE".equalsIgnoreCase(emp.employmentStatus)) continue;
      var asg = access.assignments(empId, end).stream().filter(a -> scopedBranchIds.contains(a.branchId)).findFirst().orElse(null);
      String bId = asg != null ? asg.branchId : (scopedBranchIds.isEmpty() ? "" : scopedBranchIds.get(0));
      Domain.Branch br = bId.isEmpty() ? null : branchCache.computeIfAbsent(bId, id -> em.find(Domain.Branch.class, id));
      Domain.LegalEntity le = lawChecker.resolveLegalEntityForBranch(bId);
      int minFree = le != null ? le.minFreeSundaysPerYear : 15;

      String group = maskGroup(resolveEmployeeGroup(empId, end), canViewSensitive);
      LaborLawChecker.AveragingWindowStats avg = lawChecker.computeAveragingWindow(empId, end);
      LaborLawChecker.SundayQuotaStats sun = lawChecker.computeSundayQuota(empId, year, null, null);
      boolean sunRisk = sun.projectedFreeSundays() < minFree + 2;

      List<CompensatoryRestDayEntity> rests = em.createQuery(
        "SELECT c FROM CompensatoryRestDayEntity c WHERE c.employeeId = :e AND c.status <> 'COMPLETED'",
        CompensatoryRestDayEntity.class
      ).setParameter("e", empId).getResultList();
      int openRests = rests.size();
      int overdue = (int) rests.stream().filter(r -> "OVERDUE".equals(r.status) || (r.deadlineDate != null && r.deadlineDate.isBefore(LocalDate.now(BERLIN)))).count();

      if (avg.exceedsAverage8h()) avgBreaches++;
      if (sunRisk) freeSundayAlerts++;
      overdueRestTotal += overdue;

      monitoring.add(new EmployeeMonitoringDto(
        empId, emp.displayName, emp.employeeCode, bId, br != null ? br.name : bId,
        group, avg.windowStart(), avg.windowEnd(), avg.totalActualWorkedMinutes(),
        avg.avgHoursPerWorkday(), avg.maxAllowedMinutes(), avg.exceedsAverage8h(),
        sun.workedSundays(), sun.projectedFreeSundays(), minFree, sunRisk, openRests, overdue
      ));
    }

    int openCount = (int) filteredIncidents.stream().filter(i -> "OPEN".equals(i.status()) || "ACKNOWLEDGED".equals(i.status())).count();
    int inRevCount = (int) filteredIncidents.stream().filter(i -> "IN_REVIEW".equals(i.status()) || "ESCALATED_HR".equals(i.status())).count();
    int blockers = (int) filteredIncidents.stream().filter(i -> "BLOCKER".equals(i.severity())).count();
    int warnings = (int) filteredIncidents.stream().filter(i -> "WARNING".equals(i.severity())).count();
    int resolved = (int) filteredIncidents.stream().filter(i -> "RESOLVED_JUSTIFIED".equals(i.status()) || "REMEDIATED".equals(i.status())).count();

    ComplianceKpiDto kpis = new ComplianceKpiDto(
      filteredIncidents.size(), openCount, inRevCount, blockers, warnings, resolved,
      overdueRestTotal, avgBreaches, freeSundayAlerts
    );

    List<ComplianceRuleEntity> rules = em.createQuery("SELECT r FROM ComplianceRuleEntity r ORDER BY r.complianceRuleId", ComplianceRuleEntity.class).getResultList();

    return new ComplianceDashboardDto(kpis, filteredIncidents, monitoring, rules, anyHospitalityEx, displayMinFree);
  }

  public ComplianceIncidentEntity acknowledgeIncident(Long incidentId, String actorId, String actorRoles, Long selfEmpId, String note) {
    ComplianceIncidentEntity inc = em.find(ComplianceIncidentEntity.class, incidentId, LockModeType.PESSIMISTIC_WRITE);
    if (inc == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cảnh báo tuân thủ #" + incidentId);
    access.scopedBranch(inc.branchId);
    if (selfEmpId != null && selfEmpId.equals(inc.employeeId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SoD: Không thể tự xác nhận cảnh báo của chính mình.");
    }
    if ("RESOLVED_JUSTIFIED".equals(inc.status) || "REMEDIATED".equals(inc.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Cảnh báo này đã được xử lý xong.");
    }
    String prev = inc.status;
    inc.status = "ACKNOWLEDGED";
    if (note != null && !note.isBlank()) {
      inc.justificationNotes = trunc(note, 1000);
    }
    appendHistory(inc.incidentId, "ACKNOWLEDGED", prev, inc.status, actorId, actorRoles, note, null);
    return inc;
  }

  public ComplianceIncidentEntity submitJustification(
    Long incidentId,
    String actorId,
    String actorRoles,
    Long selfEmpId,
    String justificationNotes,
    String evidenceUrl,
    String outcome,
    boolean closeIncident
  ) {
    ComplianceIncidentEntity inc = em.find(ComplianceIncidentEntity.class, incidentId, LockModeType.PESSIMISTIC_WRITE);
    if (inc == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cảnh báo tuân thủ #" + incidentId);
    access.scopedBranch(inc.branchId);
    if (selfEmpId != null && selfEmpId.equals(inc.employeeId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SoD: Không thể tự giải trình hoặc tự đóng cảnh báo tuân thủ của chính mình.");
    }
    if ("RESOLVED_JUSTIFIED".equals(inc.status) || "REMEDIATED".equals(inc.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Cảnh báo tuân thủ đã đóng trước đó, không thể ghi đè.");
    }
    if (justificationNotes == null || justificationNotes.trim().length() < 5) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nhập nội dung giải trình rõ ràng (tối thiểu 5 ký tự).");
    }

    boolean isBlockerOrHrRequired = "BLOCKER".equalsIgnoreCase(inc.severity) || inc.requiresHrSignoff;
    boolean hasHrSignoff = access.canSignOffCompliance();
    if (closeIncident && isBlockerOrHrRequired && !hasHrSignoff) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Vi phạm mức BLOCKER bắt buộc chuyển lên HR_OFFICER / SYSTEM_ADMIN phê duyệt đóng; quản lý chỉ được gửi giải trình."
      );
    }

    String prev = inc.status;
    inc.justificationNotes = trunc(justificationNotes, 1000);
    if (evidenceUrl != null && !evidenceUrl.isBlank()) {
      inc.evidenceUrl = trunc(evidenceUrl, 255);
    }
    inc.resolutionOutcome = outcome != null && !outcome.isBlank() ? trunc(outcome, 80) : null;

    if (closeIncident) {
      String finalStatus = "REMEDIATED".equalsIgnoreCase(outcome) ? "REMEDIATED" : "RESOLVED_JUSTIFIED";
      inc.status = finalStatus;
      inc.resolvedByUserId = actorId;
      inc.resolvedAtUtc = Instant.now();
      appendHistory(inc.incidentId, "RESOLVED", prev, finalStatus, actorId, actorRoles, justificationNotes, evidenceUrl);
    } else {
      inc.status = isBlockerOrHrRequired ? "ESCALATED_HR" : "IN_REVIEW";
      appendHistory(inc.incidentId, isBlockerOrHrRequired ? "ESCALATED_HR" : "JUSTIFIED", prev, inc.status, actorId, actorRoles, justificationNotes, evidenceUrl);
    }
    return inc;
  }

  public ComplianceIncidentEntity signOffIncident(
    Long incidentId,
    String actorId,
    String actorRoles,
    Long selfEmpId,
    boolean approve,
    String notes,
    String outcome
  ) {
    if (!access.canSignOffCompliance()) {
      AuthService.forbidden();
    }
    ComplianceIncidentEntity inc = em.find(ComplianceIncidentEntity.class, incidentId, LockModeType.PESSIMISTIC_WRITE);
    if (inc == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cảnh báo tuân thủ #" + incidentId);
    access.scopedBranch(inc.branchId);
    if (selfEmpId != null && selfEmpId.equals(inc.employeeId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SoD: Không thể tự phê duyệt cảnh báo tuân thủ của chính mình.");
    }
    if ("RESOLVED_JUSTIFIED".equals(inc.status) || "REMEDIATED".equals(inc.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Cảnh báo tuân thủ đã được đóng.");
    }

    String prev = inc.status;
    if (approve) {
      String finalStatus = "REMEDIATED".equalsIgnoreCase(outcome) ? "REMEDIATED" : "RESOLVED_JUSTIFIED";
      inc.status = finalStatus;
      inc.resolutionOutcome = outcome != null && !outcome.isBlank() ? trunc(outcome, 80) : "HR_APPROVED";
      if (notes != null && !notes.isBlank()) inc.justificationNotes = trunc(notes, 1000);
      inc.resolvedByUserId = actorId;
      inc.resolvedAtUtc = Instant.now();
      appendHistory(inc.incidentId, "RESOLVED", prev, finalStatus, actorId, actorRoles, notes, inc.evidenceUrl);
    } else {
      if (notes == null || notes.trim().length() < 5) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cần ghi lý do yêu cầu giải trình bổ sung (tối thiểu 5 ký tự).");
      }
      inc.status = "IN_REVIEW";
      inc.justificationNotes = trunc(notes, 1000);
      appendHistory(inc.incidentId, "JUSTIFIED", prev, "IN_REVIEW", actorId, actorRoles, "HR yêu cầu bổ sung: " + notes, inc.evidenceUrl);
    }
    return inc;
  }

  public List<ComplianceHistoryDto> getIncidentHistory(Long incidentId) {
    ComplianceIncidentEntity inc = em.find(ComplianceIncidentEntity.class, incidentId);
    if (inc == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cảnh báo tuân thủ #" + incidentId);
    access.scopedBranch(inc.branchId);
    return em.createQuery(
      "SELECT h FROM ComplianceResolutionHistoryEntity h WHERE h.incidentId = :id ORDER BY h.createdAtUtc ASC, h.historyId ASC",
      ComplianceResolutionHistoryEntity.class
    ).setParameter("id", incidentId).getResultList().stream()
      .map(h -> new ComplianceHistoryDto(
        h.historyId, h.incidentId, h.actionType, h.previousStatus, h.newStatus,
        h.actorUserId, h.actorRole, h.justificationNotes, h.evidenceUrl, h.createdAtUtc
      )).toList();
  }

  public byte[] exportCsv(List<ComplianceIncidentDto> incidents) {
    StringBuilder sb = new StringBuilder();
    sb.append('\uFEFF'); // UTF-8 BOM for German Excel
    sb.append("ID;WorkDate;Branch;EmployeeCode;EmployeeName;Group;Phase;Severity;Status;RuleCode;LegalReference;RuleVersion;Details;Justification;ResolutionOutcome\n");
    for (ComplianceIncidentDto i : incidents) {
      sb.append(csvCell(i.incidentId())).append(';')
        .append(csvCell(i.workDate())).append(';')
        .append(csvCell(i.branchName())).append(';')
        .append(csvCell(i.employeeCode())).append(';')
        .append(csvCell(i.employeeName())).append(';')
        .append(csvCell(i.employeeGroup())).append(';')
        .append(csvCell(i.sourcePhase())).append(';')
        .append(csvCell(i.severity())).append(';')
        .append(csvCell(i.status())).append(';')
        .append(csvCell(i.ruleCode())).append(';')
        .append(csvCell(i.legalReference())).append(';')
        .append(csvCell(i.ruleVersion())).append(';')
        .append(csvCell(i.detailsDe() != null ? i.detailsDe() : i.detailsVi())).append(';')
        .append(csvCell(i.justificationNotes())).append(';')
        .append(csvCell(i.resolutionOutcome())).append('\n');
    }
    return sb.toString().getBytes(StandardCharsets.UTF_8);
  }

  private void ensureRest10hCompensationObligation(Long employeeId, String branchId, LocalDate workDate) {
    long exists = em.createQuery(
      "SELECT COUNT(c) FROM CompensatoryRestDayEntity c WHERE c.employeeId = :e AND c.relatedWorkDate = :d AND c.restKind = 'REST_10H_COMPENSATION'",
      Long.class
    ).setParameter("e", employeeId).setParameter("d", workDate).getSingleResult();
    if (exists > 0) return;

    CompensatoryRestDayEntity row = new CompensatoryRestDayEntity();
    row.employeeId = employeeId;
    row.branchId = branchId;
    row.relatedWorkDate = workDate;
    row.deadlineDate = workDate.plusWeeks(4);
    row.restKind = "REST_10H_COMPENSATION";
    row.policyReference = "ArbZG §5 Abs. 2";
    row.status = "PENDING";
    row.notes = "Ngoại lệ nhà hàng 10h: Bắt buộc bù 1 kỳ nghỉ >= 12h trong vòng 4 tuần.";
    em.persist(row);
  }

  private void checkActualWorkRestrictions(
    Long empId,
    String branchId,
    AttendanceTimesheetEntity ts,
    LocalDate workDay,
    String group,
    Map<String, ComplianceRuleEntity> ruleMap
  ) {
    List<WorkRestrictionEntity> restrictions = em.createQuery(
      "SELECT r FROM WorkRestrictionEntity r WHERE r.employeeId = :e AND r.validFrom <= :d AND (r.validTo IS NULL OR r.validTo >= :d)",
      WorkRestrictionEntity.class
    ).setParameter("e", empId).setParameter("d", workDay).getResultList();
    if (restrictions.isEmpty() || ts.actualStartUtc == null || ts.actualEndUtc == null) return;

    var startLocal = ts.actualStartUtc.atZone(BERLIN);
    var endLocal = ts.actualEndUtc.atZone(BERLIN);
    int worked = ts.workedMinutes != null ? ts.workedMinutes : 0;
    boolean crossesMidnight = endLocal.toLocalDate().isAfter(startLocal.toLocalDate());

    for (WorkRestrictionEntity r : restrictions) {
      boolean isMaternity = "MATERNITY_PROTECTION".equalsIgnoreCase(r.restrictionType);
      int capDaily = isMaternity
        ? (r.maxDailyMinutes != null ? Math.min(r.maxDailyMinutes, 510) : 510)
        : (r.maxDailyMinutes != null ? r.maxDailyMinutes : 720);
      if (worked > capDaily) {
        upsertIncident(empId, branchId, ts.shiftId, ts.timesheetId, "ACTUAL", "SPECIAL_GROUP_RESTRICTION",
          isMaternity ? "MuSchG §4" : r.schedulingRuleSummary, group, workDay, "BLOCKER",
          "Giờ công thực tế vượt giới hạn nhóm lao động được bảo vệ (" + r.schedulingRuleSummary + ").",
          "Ist-Arbeitszeit überschreitet Schutzgrenze (" + r.schedulingRuleSummary + ").",
          ruleMap);
      }
      if (!r.allowNightShift) {
        LocalTime nightCut = isMaternity ? LocalTime.of(20, 0) : LocalTime.of(22, 0);
        boolean nightWorked = crossesMidnight || startLocal.toLocalTime().isBefore(LocalTime.of(6, 0))
          || !startLocal.toLocalTime().isBefore(nightCut) || endLocal.toLocalTime().isAfter(nightCut);
        if (nightWorked) {
          upsertIncident(empId, branchId, ts.shiftId, ts.timesheetId, "ACTUAL", "SPECIAL_GROUP_RESTRICTION",
            isMaternity ? "MuSchG §5" : r.schedulingRuleSummary, group, workDay, "BLOCKER",
            "Ghi nhận giờ công thực tế trong khung giờ đêm cấm (" + r.schedulingRuleSummary + ").",
            "Ist-Arbeit im Nachtarbeitsverbot (" + r.schedulingRuleSummary + ").",
            ruleMap);
        }
      }
      if (!r.allowSunday && (startLocal.getDayOfWeek() == DayOfWeek.SUNDAY || endLocal.minusNanos(1).toLocalDate().getDayOfWeek() == DayOfWeek.SUNDAY)) {
        upsertIncident(empId, branchId, ts.shiftId, ts.timesheetId, "ACTUAL", "SPECIAL_GROUP_RESTRICTION",
          r.schedulingRuleSummary, group, workDay, "BLOCKER",
          "Ghi nhận giờ công Chủ nhật đối với lao động có hạn chế (" + r.schedulingRuleSummary + ").",
          "Sonntagsarbeit bei eingeschränktem Beschäftigten (" + r.schedulingRuleSummary + ").",
          ruleMap);
      }
    }
  }

  private void upsertIncident(
    Long employeeId,
    String branchId,
    Long shiftId,
    Long timesheetId,
    String sourcePhase,
    String ruleCode,
    String legalReference,
    String employeeGroup,
    LocalDate workDate,
    String severity,
    String detailsVi,
    String detailsDe,
    Map<String, ComplianceRuleEntity> ruleMap
  ) {
    List<ComplianceIncidentEntity> existing = em.createQuery("""
      SELECT i FROM ComplianceIncidentEntity i
      WHERE i.employeeId = :e AND i.branchId = :b AND i.sourcePhase = :sp AND i.ruleCode = :rc
      AND ((:sId IS NULL AND i.shiftId IS NULL) OR i.shiftId = :sId)
      AND ((:tId IS NULL AND i.timesheetId IS NULL) OR i.timesheetId = :tId)
      AND ((:wd IS NULL AND i.workDate IS NULL) OR i.workDate = :wd)
      """, ComplianceIncidentEntity.class)
      .setParameter("e", employeeId)
      .setParameter("b", branchId)
      .setParameter("sp", sourcePhase)
      .setParameter("rc", ruleCode)
      .setParameter("sId", shiftId)
      .setParameter("tId", timesheetId)
      .setParameter("wd", workDate)
      .setMaxResults(1)
      .getResultList();
    if (!existing.isEmpty()) return;

    ComplianceRuleEntity rule = ruleMap.get(ruleCode);
    ComplianceIncidentEntity inc = new ComplianceIncidentEntity();
    inc.employeeId = employeeId;
    inc.branchId = branchId;
    inc.shiftId = shiftId;
    inc.timesheetId = timesheetId;
    inc.complianceRuleId = rule != null ? rule.complianceRuleId : null;
    inc.sourcePhase = sourcePhase;
    inc.ruleCode = ruleCode;
    inc.legalReference = trunc(legalReference, 180);
    inc.ruleVersion = rule != null && rule.ruleVersion != null ? rule.ruleVersion : RULE_VERSION;
    inc.employeeGroup = employeeGroup;
    inc.workDate = workDate;
    inc.severity = severity;
    inc.status = "OPEN";
    inc.details = trunc(detailsVi, 800);
    inc.detailsDe = trunc(detailsDe, 800);
    inc.requiresHrSignoff = "BLOCKER".equalsIgnoreCase(severity);
    inc.createdAtUtc = Instant.now();
    em.persist(inc);
    em.flush();

    appendHistory(inc.incidentId, "DETECTED", null, "OPEN", "SYSTEM", "SYSTEM", detailsDe, null);
  }

  private void appendHistory(
    Long incidentId,
    String actionType,
    String prevStatus,
    String newStatus,
    String actorUserId,
    String actorRole,
    String notes,
    String evidenceUrl
  ) {
    ComplianceResolutionHistoryEntity h = new ComplianceResolutionHistoryEntity();
    h.incidentId = incidentId;
    h.actionType = actionType;
    h.previousStatus = prevStatus;
    h.newStatus = newStatus;
    h.actorUserId = actorUserId != null ? actorUserId : "SYSTEM";
    h.actorRole = actorRole != null ? trunc(actorRole, 100) : null;
    h.justificationNotes = notes != null ? trunc(notes, 1000) : null;
    h.evidenceUrl = evidenceUrl != null ? trunc(evidenceUrl, 255) : null;
    h.createdAtUtc = Instant.now();
    em.persist(h);
  }

  private Map<String, ComplianceRuleEntity> loadRuleMap() {
    List<ComplianceRuleEntity> list = em.createQuery("SELECT r FROM ComplianceRuleEntity r", ComplianceRuleEntity.class).getResultList();
    Map<String, ComplianceRuleEntity> map = new HashMap<>();
    for (ComplianceRuleEntity r : list) map.putIfAbsent(r.ruleCode, r);
    return map;
  }

  private String resolveEmployeeGroup(Long employeeId, LocalDate day) {
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    LocalDate checkDay = day != null ? day : LocalDate.now(BERLIN);
    if (emp != null && emp.dateOfBirth != null && Period.between(emp.dateOfBirth, checkDay).getYears() < 18) {
      return "YOUTH";
    }
    List<WorkRestrictionEntity> list = em.createQuery(
      "SELECT r FROM WorkRestrictionEntity r WHERE r.employeeId = :e AND r.validFrom <= :d AND (r.validTo IS NULL OR r.validTo >= :d)",
      WorkRestrictionEntity.class
    ).setParameter("e", employeeId).setParameter("d", checkDay).getResultList();
    for (WorkRestrictionEntity r : list) {
      if ("MATERNITY_PROTECTION".equalsIgnoreCase(r.restrictionType)) return "MATERNITY";
    }
    return list.isEmpty() ? "ADULT" : "RESTRICTED";
  }

  private String maskGroup(String group, boolean canViewSensitive) {
    if (canViewSensitive) return group;
    if ("MATERNITY".equals(group) || "RESTRICTED".equals(group)) return "PROTECTED_GROUP";
    return group;
  }

  private ComplianceIncidentDto toDto(
    ComplianceIncidentEntity i,
    Map<Long, EmployeeEntity> empCache,
    Map<String, Domain.Branch> branchCache,
    boolean canViewSensitive
  ) {
    EmployeeEntity emp = empCache.computeIfAbsent(i.employeeId, id -> em.find(EmployeeEntity.class, id));
    Domain.Branch br = i.branchId != null && !i.branchId.isBlank()
      ? branchCache.computeIfAbsent(i.branchId, id -> em.find(Domain.Branch.class, id)) : null;

    String maskedGroup = maskGroup(i.employeeGroup, canViewSensitive);
    String detailsVi = i.details;
    String detailsDe = i.detailsDe != null ? i.detailsDe : i.details;
    if (!canViewSensitive && ("MATERNITY".equals(i.employeeGroup) || "RESTRICTED".equals(i.employeeGroup))) {
      detailsVi = maskSensitiveText(detailsVi);
      detailsDe = maskSensitiveText(detailsDe);
    }

    return new ComplianceIncidentDto(
      i.incidentId,
      i.employeeId,
      emp != null ? emp.displayName : "#" + i.employeeId,
      emp != null ? emp.employeeCode : "",
      i.branchId,
      br != null ? br.name : i.branchId,
      i.shiftId,
      i.timesheetId,
      i.sourcePhase,
      i.ruleCode,
      i.legalReference,
      i.ruleVersion,
      maskedGroup,
      i.workDate,
      i.severity,
      i.status,
      detailsVi,
      detailsDe,
      i.justificationNotes,
      i.evidenceUrl,
      i.resolutionOutcome,
      i.requiresHrSignoff,
      i.resolvedByUserId,
      i.resolvedAtUtc,
      i.createdAtUtc
    );
  }

  private static String maskSensitiveText(String text) {
    if (text == null) return null;
    return text.replace("thai sản (MuSchG)", "nhóm lao động được bảo vệ")
      .replace("Bảo vệ thai sản", "Bảo vệ lao động đặc biệt")
      .replace("Mutterschutzgesetz (MuSchG §5)", "Besonderer Arbeitsschutz")
      .replace("MuSchG", "Schutzauflage");
  }

  private static String mapViolationToRuleCode(String violationCode) {
    if (violationCode == null) return "MAX_DAILY_WORK";
    if (violationCode.contains("BREAK")) return "BREAK_MINIMUM";
    if (violationCode.contains("REST_PERIOD") || violationCode.contains("SHIFT_OVERLAP")) return "REST_BETWEEN_SHIFTS";
    if (violationCode.contains("SUNDAY") || violationCode.contains("HOLIDAY")) return "SUNDAY_COMP_REST";
    if (violationCode.contains("JARBSCHG") || violationCode.contains("MUSCHG") || violationCode.contains("RESTRICTION")) return "SPECIAL_GROUP_RESTRICTION";
    return "MAX_DAILY_WORK";
  }

  private static String hoursStr(int minutes) {
    return String.format(Locale.US, "%.1fh", minutes / 60.0);
  }

  private static String csvCell(Object val) {
    String s = val == null ? "" : String.valueOf(val).replace("\r", " ").replace("\n", " ");
    if (s.startsWith("=") || s.startsWith("+") || s.startsWith("-") || s.startsWith("@")) {
      s = "'" + s;
    }
    return "\"" + s.replace("\"", "\"\"") + "\"";
  }

  private static String trunc(String val, int max) {
    if (val == null) return "";
    String t = val.trim();
    return t.length() <= max ? t : t.substring(0, max);
  }
}
