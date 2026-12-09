package com.restaurant.hrpayroll.service;

import static com.restaurant.hrpayroll.entity.Domain.*;

import com.restaurant.hrpayroll.entity.*;
import com.restaurant.hrpayroll.repository.Store;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class PayrollOperationsService {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
  private static final Set<String> ALLOWED_BANK_CHANNELS = Set.of("SEPA_EBICS_DE", "FINTS_HBCI", "ISO20022_HOST_TO_HOST");
  private static final Set<String> ALLOWED_SUBMISSION_KINDS = Set.of("LOHNSTEUER_ANMELDUNG", "DEUEV", "BEITRAGSNACHWEIS");
  private static final Set<String> ALLOWED_SUBMISSION_CHANNELS = Set.of("ELSTER_ERIC_SANDBOX", "SV_MELDEPORTAL_SANDBOX", "GKV_DAKOSY_SANDBOX");

  @PersistenceContext
  private EntityManager em;

  private final Store db;
  private final Access access;
  private final AuthService auth;
  private final GovernanceService governance;
  private final ObjectMapper json;

  public PayrollOperationsService(
    Store db,
    Access access,
    AuthService auth,
    GovernanceService governance,
    ObjectMapper json
  ) {
    this.db = db;
    this.access = access;
    this.auth = auth;
    this.governance = governance;
    this.json = json;
  }

  public record AttendanceDashboardEmployeeRow(
    Long employeeId,
    String employeeCode,
    String employeeName,
    String branchId,
    String branchName,
    int approvedMinutes,
    int pendingUnapprovedMinutes,
    int exceptionTimesheetCount,
    int nightMinutes,
    int sundayMinutes,
    int holidayMinutes,
    BigDecimal allowanceTotalEur
  ) {}

  public record AttendanceDashboardBranchRow(
    String branchId,
    String branchName,
    int approvedMinutes,
    int pendingUnapprovedMinutes,
    int exceptionTimesheetCount,
    int openExceptionsCount,
    BigDecimal allowanceTotalEur,
    boolean readyForPayroll
  ) {}

  public record AttendanceDashboardDto(
    String scopeRole,
    LocalDate fromDate,
    LocalDate toDate,
    int totalApprovedMinutes,
    int totalPendingUnapprovedMinutes,
    int totalExceptionTimesheets,
    int totalOpenExceptions,
    int totalNightMinutes,
    int totalSundayMinutes,
    int totalHolidayMinutes,
    BigDecimal totalAllowanceEur,
    boolean readyForPayroll,
    List<AttendanceDashboardBranchRow> branches,
    List<AttendanceDashboardEmployeeRow> employees
  ) {}

  public record RunLifecycleDto(
    Long payrollRunId,
    Long periodId,
    String periodCode,
    String legalEntityId,
    String legalEntityName,
    int runNumber,
    String runType,
    String status,
    BigDecimal totalGrossEur,
    BigDecimal totalNetPayEur,
    BigDecimal totalEmployerCostEur,
    int openBlockerCount,
    int warningCount,
    String inputSnapshotJson,
    String ruleVersionsJson,
    String validatedByUserId,
    Instant validatedAtUtc,
    String approvedByUserId,
    Instant approvedAtUtc,
    Instant lockedAtUtc,
    String exportedByUserId,
    Instant exportedAtUtc
  ) {}

  public record AdjustmentCreateInput(
    Long sourceRunId,
    Long targetPeriodId,
    Long employeeId,
    String adjustmentType,
    BigDecimal recalculatedGrossEur,
    BigDecimal recalculatedNetEur,
    BigDecimal adjustmentAmountEur,
    String reason
  ) {}

  public record AdjustmentDto(
    Long payrollAdjustmentId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    Long sourcePeriodId,
    String sourcePeriodCode,
    Long targetPeriodId,
    String targetPeriodCode,
    Long sourceRunId,
    String adjustmentType,
    String reason,
    BigDecimal originalGrossEur,
    BigDecimal recalculatedGrossEur,
    BigDecimal originalNetEur,
    BigDecimal recalculatedNetEur,
    BigDecimal adjustmentAmountEur,
    BigDecimal netVarianceEur,
    String status,
    String requestedByUserId,
    String approvedByActorId,
    Instant approvedAtUtc,
    String rejectedReason,
    Instant createdAtUtc
  ) {}

  public record PaymentInstructionDto(
    Long paymentInstructionId,
    Long resultId,
    Long employeeId,
    String employeeNameSnapshot,
    String ibanMasked,
    String bic,
    BigDecimal amountEur,
    String endToEndId,
    String remittanceInfo,
    String status
  ) {}

  public record PaymentBatchDto(
    Long paymentBatchId,
    Long payrollRunId,
    String legalEntityId,
    String periodCode,
    String batchReference,
    String status,
    BigDecimal totalAmountEur,
    int instructionCount,
    String bankChannel,
    String preparedByUserId,
    String approvedByUserId,
    Instant approvedAtUtc,
    String exportedByUserId,
    Instant exportedAtUtc,
    String sepaXmlChecksum,
    String rejectionReason,
    Instant createdAtUtc,
    List<PaymentInstructionDto> instructions
  ) {}

  public record BankAccountInput(String iban, String bic) {}

  public record BankAccountDto(Long employeeId, String employeeCode, String displayName, String ibanMasked, String bic, boolean hasIban) {}

  public record SubmissionCreateInput(Long payrollRunId, String submissionKind, String channel, boolean simulateRejection) {}

  public record ValidationReportDto(
    Long payrollRunId,
    String runStatus,
    boolean canClose,
    int blockerCount,
    int warningCount,
    List<PayrollValidationEntity> validations
  ) {}

  // --- F13.01 Role-Scoped Attendance & Allowance Dashboard ---

  public AttendanceDashboardDto getAttendanceDashboard(
    LocalDate fromDate,
    LocalDate toDate,
    String legalEntityId,
    String branchId
  ) {
    UserAccount actor = auth.current();
    Set<String> perms = access.permissions(actor);

    LocalDate today = LocalDate.now(BERLIN);
    LocalDate effectiveFrom = fromDate != null ? fromDate : today.withDayOfMonth(1);
    LocalDate effectiveTo = toDate != null ? toDate : today.withDayOfMonth(today.lengthOfMonth());
    if (effectiveTo.isBefore(effectiveFrom)) bad("Khoảng ngày thống kê không hợp lệ.");

    String scopeRole;
    Long selfEmpId = access.selfEmployee();
    Set<String> allowedBranchIds = new LinkedHashSet<>();

    if (perms.contains("payroll.read") || perms.contains("org.read") && perms.contains("audit.read") || perms.contains("allowance.write")) {
      scopeRole = "HR_CHAIN";
      for (Branch b : db.all(Branch.class)) {
        if (access.branch(actor, b) && (legalEntityId == null || legalEntityId.isBlank() || legalEntityId.equals(b.legalEntityId))) {
          if (branchId == null || branchId.isBlank() || branchId.equals(b.id)) {
            allowedBranchIds.add(b.id);
          }
        }
      }
    } else if (perms.contains("schedule.write") || perms.contains("biometric.read")) {
      scopeRole = "BRANCH_MANAGER";
      for (Branch b : db.all(Branch.class)) {
        if (access.branch(actor, b)) {
          if (branchId == null || branchId.isBlank() || branchId.equals(b.id)) {
            allowedBranchIds.add(b.id);
          }
        }
      }
    } else if (selfEmpId != null) {
      scopeRole = "EMPLOYEE";
    } else {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Không có quyền truy cập dashboard giờ công.");
    }

    Map<String, String> branchNames = new LinkedHashMap<>();
    for (Branch b : db.all(Branch.class)) branchNames.put(b.id, b.name);

    Map<Long, EmployeeEntity> empMap = new LinkedHashMap<>();
    for (EmployeeEntity e : em.createQuery("SELECT e FROM EmployeeEntity e", EmployeeEntity.class).getResultList()) {
      empMap.put(e.employeeId, e);
    }

    List<AttendanceTimesheetEntity> timesheets;
    if ("EMPLOYEE".equals(scopeRole)) {
      timesheets = em.createQuery(
        "SELECT t FROM AttendanceTimesheetEntity t WHERE t.employeeId = :eid AND t.workDate BETWEEN :f AND :t ORDER BY t.workDate DESC",
        AttendanceTimesheetEntity.class
      ).setParameter("eid", selfEmpId).setParameter("f", effectiveFrom).setParameter("t", effectiveTo).getResultList();
    } else if (allowedBranchIds.isEmpty()) {
      timesheets = List.of();
    } else {
      timesheets = em.createQuery(
        "SELECT t FROM AttendanceTimesheetEntity t WHERE t.branchId IN :bids AND t.workDate BETWEEN :f AND :t ORDER BY t.workDate DESC",
        AttendanceTimesheetEntity.class
      ).setParameter("bids", allowedBranchIds).setParameter("f", effectiveFrom).setParameter("t", effectiveTo).getResultList();
    }

    Map<Long, BigDecimal> allowanceEurByTs = new LinkedHashMap<>();
    Map<Long, int[]> segmentMinutesByTs = new LinkedHashMap<>();
    Map<Long, String> tsBranchMap = new LinkedHashMap<>();
    for (AttendanceTimesheetEntity t : timesheets) tsBranchMap.put(t.timesheetId, t.branchId);

    if (!timesheets.isEmpty()) {
      List<Long> tsIds = timesheets.stream().map(t -> t.timesheetId).toList();
      for (AllowanceCalculationEntity ac : em.createQuery(
        "SELECT a FROM AllowanceCalculationEntity a WHERE a.timesheetId IN :ids", AllowanceCalculationEntity.class
      ).setParameter("ids", tsIds).getResultList()) {
        allowanceEurByTs.merge(ac.timesheetId, money(ac.paidAmountEur), BigDecimal::add);
      }
      for (WorkTimeSegmentEntity seg : em.createQuery(
        "SELECT s FROM WorkTimeSegmentEntity s WHERE s.timesheetId IN :ids", WorkTimeSegmentEntity.class
      ).setParameter("ids", tsIds).getResultList()) {
        int[] mins = segmentMinutesByTs.computeIfAbsent(seg.timesheetId, k -> new int[3]);
        int pmin = seg.payableMinutes != null ? seg.payableMinutes : 0;
        if (Boolean.TRUE.equals(seg.isNight) || Boolean.TRUE.equals(seg.isDeepNight)) mins[0] += pmin;
        if (Boolean.TRUE.equals(seg.isSunday)) mins[1] += pmin;
        if (Boolean.TRUE.equals(seg.isHoliday) || Boolean.TRUE.equals(seg.isSpecialDay)) mins[2] += pmin;
      }
    }

    Map<String, Integer> openExceptionsByBranch = new LinkedHashMap<>();
    List<AttendanceExceptionEntity> exceptions = timesheets.isEmpty()
      ? List.of()
      : em.createQuery(
          "SELECT x FROM AttendanceExceptionEntity x WHERE x.timesheetId IN :ids AND x.status = 'OPEN'",
          AttendanceExceptionEntity.class
        ).setParameter("ids", timesheets.stream().map(t -> t.timesheetId).toList()).getResultList();
    for (AttendanceExceptionEntity x : exceptions) {
      String bid = tsBranchMap.get(x.timesheetId);
      if (bid != null) openExceptionsByBranch.merge(bid, 1, Integer::sum);
    }

    int totalApproved = 0;
    int totalPending = 0;
    int totalExTs = 0;
    int totalNight = 0;
    int totalSunday = 0;
    int totalHoliday = 0;
    BigDecimal totalAllowance = ZERO;

    Map<String, int[]> branchCounters = new LinkedHashMap<>();
    Map<String, BigDecimal> branchAllowance = new LinkedHashMap<>();
    Map<Long, int[]> empCounters = new LinkedHashMap<>();
    Map<Long, String> empBranch = new LinkedHashMap<>();
    Map<Long, BigDecimal> empAllowance = new LinkedHashMap<>();

    for (AttendanceTimesheetEntity ts : timesheets) {
      int worked = ts.workedMinutes != null ? ts.workedMinutes : 0;
      boolean approved = ("APPROVED".equalsIgnoreCase(ts.status) || "LOCKED".equalsIgnoreCase(ts.status))
        && !Boolean.TRUE.equals(ts.hasException);
      int[] sMins = segmentMinutesByTs.getOrDefault(ts.timesheetId, new int[3]);
      int nMin = sMins[0];
      int sMin = sMins[1];
      int hMin = sMins[2];
      BigDecimal allowEur = allowanceEurByTs.getOrDefault(ts.timesheetId, ZERO);

      if (approved) totalApproved += worked;
      else totalPending += worked;
      if (Boolean.TRUE.equals(ts.hasException)) totalExTs++;
      totalNight += nMin;
      totalSunday += sMin;
      totalHoliday += hMin;
      totalAllowance = totalAllowance.add(allowEur);

      int[] bc = branchCounters.computeIfAbsent(ts.branchId, k -> new int[3]);
      if (approved) bc[0] += worked;
      else bc[1] += worked;
      if (Boolean.TRUE.equals(ts.hasException)) bc[2]++;
      branchAllowance.merge(ts.branchId, allowEur, BigDecimal::add);

      empBranch.putIfAbsent(ts.employeeId, ts.branchId);
      int[] ec = empCounters.computeIfAbsent(ts.employeeId, k -> new int[6]);
      if (approved) ec[0] += worked;
      else ec[1] += worked;
      if (Boolean.TRUE.equals(ts.hasException)) ec[2]++;
      ec[3] += nMin;
      ec[4] += sMin;
      ec[5] += hMin;
      empAllowance.merge(ts.employeeId, allowEur, BigDecimal::add);
    }

    for (String bid : openExceptionsByBranch.keySet()) {
      branchCounters.computeIfAbsent(bid, k -> new int[3]);
    }

    List<AttendanceDashboardBranchRow> branchRows = new ArrayList<>();
    for (var entry : branchCounters.entrySet()) {
      String bid = entry.getKey();
      int[] bc = entry.getValue();
      int openEx = openExceptionsByBranch.getOrDefault(bid, 0);
      boolean ready = bc[1] == 0 && bc[2] == 0 && openEx == 0;
      branchRows.add(new AttendanceDashboardBranchRow(
        bid,
        branchNames.getOrDefault(bid, bid),
        bc[0], bc[1], bc[2], openEx,
        branchAllowance.getOrDefault(bid, ZERO).setScale(2, RoundingMode.HALF_UP),
        ready
      ));
    }

    List<AttendanceDashboardEmployeeRow> empRows = new ArrayList<>();
    for (var entry : empCounters.entrySet()) {
      Long eid = entry.getKey();
      int[] ec = entry.getValue();
      EmployeeEntity emp = empMap.get(eid);
      String bid = empBranch.getOrDefault(eid, "");
      empRows.add(new AttendanceDashboardEmployeeRow(
        eid,
        emp != null ? emp.employeeCode : "#" + eid,
        emp != null ? emp.displayName : "Employee #" + eid,
        bid,
        branchNames.getOrDefault(bid, bid),
        ec[0], ec[1], ec[2], ec[3], ec[4], ec[5],
        empAllowance.getOrDefault(eid, ZERO).setScale(2, RoundingMode.HALF_UP)
      ));
    }

    int totalOpenEx = exceptions.size();
    boolean chainReady = totalPending == 0 && totalExTs == 0 && totalOpenEx == 0;
    return new AttendanceDashboardDto(
      scopeRole, effectiveFrom, effectiveTo,
      totalApproved, totalPending, totalExTs, totalOpenEx,
      totalNight, totalSunday, totalHoliday,
      totalAllowance.setScale(2, RoundingMode.HALF_UP),
      chainReady,
      branchRows, empRows
    );
  }

  // --- Operations Overview ---

  public Map<String, Object> getOperationsOverview(String legalEntityId, Long payrollRunId) {
    access.require("payroll.read");
    Set<String> perms = access.permissions(auth.current());
    List<String> scopedIds = access.scopedEntityIds();
    String targetEntity = (legalEntityId != null && !legalEntityId.isBlank()) ? legalEntityId : null;
    if (targetEntity != null) access.entity(targetEntity);

    Map<String, String> entityNames = entityNameMap();
    Map<Long, PayrollPeriodEntity> periods = periodMap();

    List<PayrollRunEntity> runs = em.createQuery(
      "SELECT r FROM PayrollRunEntity r ORDER BY r.createdAtUtc DESC, r.payrollRunId DESC",
      PayrollRunEntity.class
    ).getResultList().stream()
      .filter(r -> {
        PayrollPeriodEntity p = periods.get(r.periodId);
        String le = r.legalEntityId != null ? r.legalEntityId : (p != null ? p.legalEntityId : null);
        return le != null && scopedIds.contains(le) && (targetEntity == null || targetEntity.equals(le));
      }).toList();

    List<RunLifecycleDto> runDtos = new ArrayList<>();
    for (PayrollRunEntity r : runs) {
      PayrollPeriodEntity p = periods.get(r.periodId);
      String le = r.legalEntityId != null ? r.legalEntityId : (p != null ? p.legalEntityId : "");
      List<PayrollValidationEntity> vals = loadRunValidations(r.payrollRunId);
      int blockers = (int) vals.stream().filter(v -> "BLOCKER".equals(v.severity) && "OPEN".equals(v.status)).count();
      int warnings = (int) vals.stream().filter(v -> "WARNING".equals(v.severity) && "OPEN".equals(v.status)).count();
      List<PayrollNetResultEntity> nets = loadNetResults(r.payrollRunId);
      BigDecimal netSum = nets.stream().map(n -> n.netPayEur).reduce(ZERO, BigDecimal::add);
      BigDecimal costSum = nets.stream().map(n -> n.totalEmployerCostEur).reduce(ZERO, BigDecimal::add);

      runDtos.add(new RunLifecycleDto(
        r.payrollRunId, r.periodId,
        p != null ? p.periodCode : "",
        le, entityNames.getOrDefault(le, le),
        r.runNumber, r.runType, r.status,
        money(r.totalGrossEur), money(netSum), money(costSum),
        blockers, warnings,
        r.inputSnapshotJson, r.ruleVersionsJson,
        r.validatedByUserId, r.validatedAtUtc,
        r.approvedByUserId, r.approvedAtUtc,
        r.lockedAtUtc,
        r.exportedByUserId, r.exportedAtUtc
      ));
    }

    Long activeRunId = payrollRunId != null ? payrollRunId : (runDtos.isEmpty() ? null : runDtos.getFirst().payrollRunId());
    List<PayrollValidationEntity> activeValidations = activeRunId != null ? loadRunValidations(activeRunId) : List.of();

    Map<Long, EmployeeEntity> empMap = employeeMap();
    List<AdjustmentDto> adjustments = em.createQuery(
      "SELECT a FROM PayrollAdjustmentEntity a ORDER BY a.createdAtUtc DESC, a.payrollAdjustmentId DESC",
      PayrollAdjustmentEntity.class
    ).getResultList().stream()
      .filter(a -> {
        PayrollPeriodEntity sp = periods.get(a.sourcePeriodId);
        String le = sp != null ? sp.legalEntityId : null;
        return le == null || (scopedIds.contains(le) && (targetEntity == null || targetEntity.equals(le)));
      })
      .map(a -> {
        EmployeeEntity emp = empMap.get(a.employeeId);
        PayrollPeriodEntity sp = periods.get(a.sourcePeriodId);
        PayrollPeriodEntity tp = periods.get(a.targetPeriodId);
        return new AdjustmentDto(
          a.payrollAdjustmentId, a.employeeId,
          emp != null ? emp.employeeCode : "#" + a.employeeId,
          emp != null ? emp.displayName : "Employee #" + a.employeeId,
          a.sourcePeriodId, sp != null ? sp.periodCode : "#" + a.sourcePeriodId,
          a.targetPeriodId, tp != null ? tp.periodCode : "#" + a.targetPeriodId,
          a.sourceRunId, a.adjustmentType, a.reason,
          a.originalGrossEur, a.recalculatedGrossEur,
          a.originalNetEur, a.recalculatedNetEur,
          money(a.adjustmentAmountEur), a.netVarianceEur,
          a.status, a.requestedByUserId, a.approvedByActorId, a.approvedAtUtc, a.rejectedReason, a.createdAtUtc
        );
      }).toList();

    List<PaymentBatchEntity> batchRows = em.createQuery(
      "SELECT b FROM PaymentBatchEntity b ORDER BY b.createdAtUtc DESC, b.paymentBatchId DESC",
      PaymentBatchEntity.class
    ).getResultList();
    List<PaymentBatchDto> batches = new ArrayList<>();
    for (PaymentBatchEntity b : batchRows) {
      String le = b.legalEntityId;
      if (le == null) {
        PayrollRunEntity r = em.find(PayrollRunEntity.class, b.payrollRunId);
        le = r != null ? r.legalEntityId : null;
      }
      if (le != null && (!scopedIds.contains(le) || (targetEntity != null && !targetEntity.equals(le)))) continue;
      List<PaymentInstructionDto> instrs = em.createQuery(
        "SELECT i FROM PaymentInstructionEntity i WHERE i.paymentBatchId = :bid ORDER BY i.paymentInstructionId ASC",
        PaymentInstructionEntity.class
      ).setParameter("bid", b.paymentBatchId).getResultList().stream()
        .map(i -> new PaymentInstructionDto(
          i.paymentInstructionId, i.resultId, i.employeeId, i.employeeNameSnapshot,
          i.ibanMasked, i.bic, money(i.amountEur), i.endToEndId, i.remittanceInfo, i.status
        )).toList();
      batches.add(new PaymentBatchDto(
        b.paymentBatchId, b.payrollRunId, le, b.periodCode, b.batchReference, b.status,
        money(b.totalAmountEur), b.instructionCount != null ? b.instructionCount : instrs.size(),
        b.bankChannel, b.preparedByUserId, b.approvedByUserId, b.approvedAtUtc,
        b.exportedByUserId, b.exportedAtUtc, b.sepaXmlChecksum, b.rejectionReason, b.createdAtUtc, instrs
      ));
    }

    List<PayrollCloseReportEntity> closeReports = em.createQuery(
      "SELECT c FROM PayrollCloseReportEntity c ORDER BY c.generatedAtUtc DESC, c.reportId DESC",
      PayrollCloseReportEntity.class
    ).getResultList().stream()
      .filter(c -> scopedIds.contains(c.legalEntityId) && (targetEntity == null || targetEntity.equals(c.legalEntityId)))
      .toList();

    List<StatutorySubmissionEntity> submissions = em.createQuery(
      "SELECT s FROM StatutorySubmissionEntity s ORDER BY s.createdAtUtc DESC, s.submissionId DESC",
      StatutorySubmissionEntity.class
    ).getResultList().stream()
      .filter(s -> s.legalEntityId == null || (scopedIds.contains(s.legalEntityId) && (targetEntity == null || targetEntity.equals(s.legalEntityId))))
      .toList();

    List<BankAccountDto> bankAccounts = empMap.values().stream()
      .filter(e -> scopedIds.contains(e.legalEntityId) && (targetEntity == null || targetEntity.equals(e.legalEntityId)))
      .sorted(Comparator.comparing(e -> e.employeeCode))
      .map(e -> new BankAccountDto(e.employeeId, e.employeeCode, e.displayName, maskIban(e.iban), e.bic, e.iban != null && !e.iban.isBlank()))
      .toList();

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("runs", runDtos);
    out.put("selectedRunId", activeRunId);
    out.put("validations", activeValidations);
    out.put("adjustments", adjustments);
    out.put("paymentBatches", batches);
    out.put("closeReports", closeReports);
    out.put("statutorySubmissions", submissions);
    out.put("bankAccounts", bankAccounts);
    out.put("canWritePayroll", perms.contains("payroll.write"));
    out.put("canApproveFinance", perms.contains("finance.approve"));
    out.put("canExportPayroll", perms.contains("payroll.export") || perms.contains("finance.approve"));
    out.put("canSubmitStatutory", perms.contains("statutory.submit"));
    return out;
  }

  // --- F13.02 & F13.03 Pre-Close Validation & Lifecycle ---

  public ValidationReportDto validateRunForClose(Long payrollRunId) {
    access.require("payroll.write");
    PayrollRunEntity run = requireRun(payrollRunId);
    PayrollPeriodEntity period = requirePeriod(run.periodId);
    access.entity(period.legalEntityId);

    if ("LOCKED".equals(run.status) || "EXPORTED".equals(run.status)) {
      conflict("Kỳ lương đã khóa hoặc đã xuất, không thể chạy lại trực tiếp. Vui lòng tạo bản điều chỉnh kỳ cũ.");
    }

    // Remove previous PRE_CLOSE validations for clean re-evaluation
    em.createQuery("DELETE FROM PayrollValidationEntity v WHERE v.payrollRunId = :rid AND v.phase = 'PRE_CLOSE'")
      .setParameter("rid", payrollRunId).executeUpdate();

    List<Branch> entityBranches = db.all(Branch.class).stream()
      .filter(b -> Objects.equals(period.legalEntityId, b.legalEntityId)).toList();
    Set<String> branchIds = new LinkedHashSet<>();
    for (Branch b : entityBranches) branchIds.add(b.id);

    // Gate 1: Unapproved timesheets & Open attendance exceptions
    long openExceptions = branchIds.isEmpty() ? 0 : em.createQuery(
      "SELECT COUNT(x) FROM AttendanceExceptionEntity x WHERE x.status = 'OPEN' AND x.timesheetId IN ("
        + "SELECT t.timesheetId FROM AttendanceTimesheetEntity t WHERE t.branchId IN :bids AND t.workDate BETWEEN :f AND :t)",
      Long.class
    ).setParameter("bids", branchIds).setParameter("f", period.periodStart).setParameter("t", period.periodEnd).getSingleResult();

    long unapprovedTs = branchIds.isEmpty() ? 0 : em.createQuery(
      "SELECT COUNT(t) FROM AttendanceTimesheetEntity t WHERE t.branchId IN :bids AND t.workDate BETWEEN :f AND :t AND (t.status NOT IN ('APPROVED', 'LOCKED') OR t.hasException = true)",
      Long.class
    ).setParameter("bids", branchIds).setParameter("f", period.periodStart).setParameter("t", period.periodEnd).getSingleResult();

    if (openExceptions > 0 || unapprovedTs > 0) {
      persistValidation(
        payrollRunId, null, "PRE_CLOSE", "OPEN_ATTENDANCE_DATA", "BLOCKER", false,
        "Còn " + unapprovedTs + " bảng công chưa duyệt và " + openExceptions + " ngoại lệ chấm công mở trong kỳ " + period.periodCode + ".",
        "Offene Arbeitszeit-Freigaben (" + unapprovedTs + ") oder Ausnahmen (" + openExceptions + ") in Periode " + period.periodCode + "."
      );
    }

    // Gate 2: Active allowance policy check
    long activePolicyCnt = em.createQuery(
      "SELECT COUNT(p) FROM AllowancePolicyEntity p WHERE p.legalEntityId = :le AND p.approvalStatus = 'ACTIVE' AND p.validFrom <= :pe AND (p.validTo IS NULL OR p.validTo >= :ps)",
      Long.class
    ).setParameter("le", period.legalEntityId).setParameter("ps", period.periodStart).setParameter("pe", period.periodEnd).getSingleResult();
    if (activePolicyCnt == 0) {
      persistValidation(
        payrollRunId, null, "PRE_CLOSE", "MISSING_ALLOWANCE_POLICY", "BLOCKER", false,
        "Chưa có chính sách phụ cấp SFN hiệu lực cho pháp nhân trong kỳ " + period.periodCode + ".",
        "Keine gültige SFN-Zuschlagsrichtlinie für Periode " + period.periodCode + "."
      );
    }

    // Gate 3: Scoped active employees must have Tax & SV profiles verified + Net Pay calculated cleanly
    List<EmployeeEntity> scopedEmps = em.createQuery(
      "SELECT e FROM EmployeeEntity e WHERE e.legalEntityId = :eid ORDER BY e.employeeCode ASC", EmployeeEntity.class
    ).setParameter("eid", period.legalEntityId).getResultList().stream()
      .filter(e -> (e.hireDate == null || !e.hireDate.isAfter(period.periodEnd))
        && (e.terminationDate == null || !e.terminationDate.isBefore(period.periodStart)))
      .toList();

    List<PayrollNetResultEntity> netResults = loadNetResults(payrollRunId);
    if (netResults.isEmpty()) {
      persistValidation(
        payrollRunId, null, "PRE_CLOSE", "MISSING_NET_CALCULATION", "BLOCKER", false,
        "Chưa chạy bước tổng hợp Lương ròng (Gross-to-Net) trước khi kiểm tra khóa chốt.",
        "Nettolohnberechnung vor dem Periodenabschluss noch nicht durchgeführt."
      );
    }

    for (PayrollNetResultEntity nr : netResults) {
      if ("NEGATIVE_NET".equals(nr.anomalyFlag) || "UNVERIFIED_SV_OR_TAX".equals(nr.anomalyFlag) || !Boolean.TRUE.equals(nr.isBalanced)) {
        EmployeeEntity emp = em.find(EmployeeEntity.class, nr.employeeId);
        persistValidation(
          payrollRunId, nr.employeeId, "PRE_CLOSE", "NET_PAY_ANOMALY_BLOCKER", "BLOCKER", false,
          "Lỗi kết quả lương ròng nghiêm trọng cho " + (emp != null ? emp.displayName : "#" + nr.employeeId) + ": " + nr.anomalyFlag,
          "Kritische Nettolohn-Abweichung: " + nr.anomalyFlag
        );
      } else if ("HIGH_DEDUCTION".equals(nr.anomalyFlag)) {
        EmployeeEntity emp = em.find(EmployeeEntity.class, nr.employeeId);
        persistValidation(
          payrollRunId, nr.employeeId, "PRE_CLOSE", "HIGH_DEDUCTION_WARNING", "WARNING", true,
          "Cảnh báo khấu trừ vượt 40% thực nhận đối với " + (emp != null ? emp.displayName : "#" + nr.employeeId) + ".",
          "Hoher Abzug (>40% Netto) für Mitarbeiter."
        );
      }
      EmployeeEntity emp = em.find(EmployeeEntity.class, nr.employeeId);
      if (emp != null && nr.netPayEur.signum() > 0 && (emp.iban == null || emp.iban.isBlank())) {
        persistValidation(
          payrollRunId, emp.employeeId, "PRE_CLOSE", "MISSING_BANK_IBAN", "WARNING", true,
          "Nhân viên " + emp.displayName + " chưa có số tài khoản IBAN để chi trả SEPA.",
          "Fehlende IBAN-Bankverbindung für SEPA-Auszahlung."
        );
      }
    }

    // Check missing tax or SV profiles per employee
    for (EmployeeEntity emp : scopedEmps) {
      Long taxOk = em.createQuery(
        "SELECT COUNT(t) FROM EmployeeTaxProfileEntity t WHERE t.employeeId = :eid AND t.verificationStatus = 'VERIFIED' AND t.validFrom <= :pe AND (t.validTo IS NULL OR t.validTo >= :ps)",
        Long.class
      ).setParameter("eid", emp.employeeId).setParameter("ps", period.periodStart).setParameter("pe", period.periodEnd).getSingleResult();
      Long svOk = em.createQuery(
        "SELECT COUNT(s) FROM EmployeeInsuranceProfileEntity s WHERE s.employeeId = :eid AND s.verificationStatus = 'VERIFIED' AND s.insuranceCategory <> 'NOT_DETERMINED' AND s.validFrom <= :pe AND (s.validTo IS NULL OR s.validTo >= :ps)",
        Long.class
      ).setParameter("eid", emp.employeeId).setParameter("ps", period.periodStart).setParameter("pe", period.periodEnd).getSingleResult();
      if ((taxOk != null && taxOk == 0) || (svOk != null && svOk == 0)) {
        persistValidation(
          payrollRunId, emp.employeeId, "PRE_CLOSE", "MISSING_TAX_OR_SV_PROFILE", "BLOCKER", false,
          "Nhân viên " + emp.displayName + " thiếu hồ sơ thuế hoặc phân loại bảo hiểm xã hội đã xác thực.",
          "Unvollständiges Steuer- oder SV-Profil."
        );
      }
    }

    // Capture Snapshot of Inputs & Rule Versions
    TaxCalculationRunEntity latestTax = em.createQuery(
      "SELECT t FROM TaxCalculationRunEntity t WHERE t.payrollRunId = :rid ORDER BY t.taxRunId DESC", TaxCalculationRunEntity.class
    ).setParameter("rid", payrollRunId).setMaxResults(1).getResultStream().findFirst().orElse(null);

    Map<String, Object> snapshot = new LinkedHashMap<>();
    snapshot.put("periodCode", period.periodCode);
    snapshot.put("periodStart", period.periodStart.toString());
    snapshot.put("periodEnd", period.periodEnd.toString());
    snapshot.put("scopedEmployeeCount", scopedEmps.size());
    snapshot.put("openAttendanceExceptions", openExceptions);
    snapshot.put("unapprovedTimesheets", unapprovedTs);
    snapshot.put("totalGrossEur", money(run.totalGrossEur));
    snapshot.put("capturedAtUtc", Instant.now().toString());
    run.inputSnapshotJson = toJson(snapshot);

    Map<String, Object> ruleVersions = new LinkedHashMap<>();
    ruleVersions.put("papVersion", latestTax != null ? latestTax.papVersion : "PENDING");
    ruleVersions.put("allowancePoliciesCount", activePolicyCnt);
    ruleVersions.put("svRulesCount", em.createQuery("SELECT COUNT(s) FROM SocialInsuranceRuleEntity s WHERE s.active = true", Long.class).getSingleResult());
    run.ruleVersionsJson = toJson(ruleVersions);

    List<PayrollValidationEntity> allVals = loadRunValidations(payrollRunId);
    int blockerCnt = (int) allVals.stream().filter(v -> "BLOCKER".equals(v.severity) && "OPEN".equals(v.status)).count();
    int warnCnt = (int) allVals.stream().filter(v -> "WARNING".equals(v.severity) && "OPEN".equals(v.status)).count();

    if (blockerCnt == 0) {
      run.status = "VALIDATED";
      run.validatedByUserId = auth.current().email;
      run.validatedAtUtc = Instant.now();
    }
    em.flush();

    governance.recordAudit(
      "PAYROLL",
      "payroll_runs",
      payrollRunId.toString(),
      "PAYROLL_RUN_VALIDATED",
      period.legalEntityId,
      null,
      Map.of("status", run.status, "blockers", blockerCnt, "warnings", warnCnt),
      "Kiểm tra điều kiện khóa kỳ " + period.periodCode + ": " + blockerCnt + " lỗi chặn, " + warnCnt + " cảnh báo.",
      "Vorab-Prüfung Entgeltlauf " + period.periodCode + ": " + blockerCnt + " Blocker, " + warnCnt + " Warnungen."
    );
    return new ValidationReportDto(payrollRunId, run.status, blockerCnt == 0, blockerCnt, warnCnt, allVals);
  }

  public PayrollRunEntity approveRunLifecycle(Long payrollRunId) {
    access.require("payroll.write");
    PayrollRunEntity run = requireRun(payrollRunId);
    PayrollPeriodEntity period = requirePeriod(run.periodId);
    access.entity(period.legalEntityId);
    if (!"VALIDATED".equals(run.status)) {
      conflict("Chỉ được phê duyệt lần chạy bảng lương sau khi đã vượt qua bước Kiểm tra hợp lệ (VALIDATED).");
    }
    long blockers = loadRunValidations(payrollRunId).stream()
      .filter(v -> "BLOCKER".equals(v.severity) && "OPEN".equals(v.status)).count();
    if (blockers > 0) {
      conflict("Còn lỗi chặn chưa xử lý, không thể phê duyệt lần chạy bảng lương.");
    }
    run.status = "APPROVED";
    run.approvedByUserId = auth.current().email;
    run.approvedAtUtc = Instant.now();
    em.flush();

    governance.recordAudit(
      "PAYROLL", "payroll_runs", payrollRunId.toString(), "PAYROLL_RUN_APPROVED",
      period.legalEntityId, null, Map.of("status", "APPROVED"),
      "Phê duyệt lần chạy bảng lương kỳ " + period.periodCode,
      "Entgeltlauf " + period.periodCode + " freigegeben"
    );
    return run;
  }

  public PayrollCloseReportEntity lockRunLifecycle(Long payrollRunId) {
    access.require("payroll.write");
    PayrollRunEntity run = requireRun(payrollRunId);
    PayrollPeriodEntity period = requirePeriod(run.periodId);
    access.entity(period.legalEntityId);
    if (!"APPROVED".equals(run.status) && !"LOCKED".equals(run.status)) {
      conflict("Kỳ lương phải ở trạng thái Đã phê duyệt (APPROVED) mới được khóa chốt.");
    }
    run.status = "LOCKED";
    if (run.lockedAtUtc == null) run.lockedAtUtc = Instant.now();
    period.status = "LOCKED";
    PayrollCloseReportEntity report = generateCloseReportInternal(run, period);
    em.flush();

    governance.recordAudit(
      "PAYROLL", "payroll_runs", payrollRunId.toString(), "PAYROLL_RUN_LOCKED",
      period.legalEntityId, null, Map.of("status", "LOCKED", "reportId", report.reportId),
      "Khóa chốt kỳ lương " + period.periodCode + " và lập báo cáo đối soát kế toán.",
      "Entgeltlauf " + period.periodCode + " gesperrt und Abschlussbericht erstellt."
    );
    return report;
  }

  public PayrollCloseReportEntity exportRunLifecycle(Long payrollRunId) {
    if (!access.permissions(auth.current()).contains("payroll.export") && !access.permissions(auth.current()).contains("finance.approve")) {
      AuthService.forbidden();
    }
    PayrollRunEntity run = requireRun(payrollRunId);
    PayrollPeriodEntity period = requirePeriod(run.periodId);
    access.entity(period.legalEntityId);
    if (!List.of("LOCKED", "EXPORTED").contains(run.status)) {
      conflict("Chỉ được xuất dữ liệu khi kỳ lương đã được khóa chốt (LOCKED).");
    }
    run.status = "EXPORTED";
    run.exportedByUserId = auth.current().email;
    run.exportedAtUtc = Instant.now();
    PayrollCloseReportEntity report = generateCloseReportInternal(run, period);
    em.flush();

    governance.recordAudit(
      "PAYROLL", "payroll_runs", payrollRunId.toString(), "PAYROLL_RUN_EXPORTED",
      period.legalEntityId, null, Map.of("status", "EXPORTED"),
      "Xuất bộ chứng từ kỳ lương " + period.periodCode,
      "Entgeltlauf " + period.periodCode + " exportiert"
    );
    return report;
  }

  // --- F13.04 Retro Adjustments ---

  public AdjustmentDto createRetroAdjustment(AdjustmentCreateInput in) {
    access.require("payroll.write");
    if (in == null || in.sourceRunId() == null || in.targetPeriodId() == null || in.employeeId() == null) {
      bad("Thiếu thông tin kỳ gốc, kỳ đích hoặc nhân viên điều chỉnh.");
    }
    if (in.reason() == null || in.reason().trim().length() < 8) {
      bad("Vui lòng nhập lý do điều chỉnh kỳ cũ (tối thiểu 8 ký tự).");
    }
    PayrollRunEntity sourceRun = requireRun(in.sourceRunId());
    PayrollPeriodEntity sourcePeriod = requirePeriod(sourceRun.periodId);
    PayrollPeriodEntity targetPeriod = requirePeriod(in.targetPeriodId());
    access.entity(sourcePeriod.legalEntityId);
    access.entity(targetPeriod.legalEntityId);

    if (!List.of("LOCKED", "EXPORTED", "APPROVED").contains(sourceRun.status)) {
      bad("Chỉ lập bản điều chỉnh hồi tố cho lần chạy kỳ cũ đã chốt/phê duyệt.");
    }
    EmployeeEntity emp = em.find(EmployeeEntity.class, in.employeeId());
    if (emp == null || !Objects.equals(emp.legalEntityId, sourcePeriod.legalEntityId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Nhân viên không thuộc pháp nhân này.");
    }

    PayrollNetResultEntity baseNet = em.createQuery(
      "SELECT n FROM PayrollNetResultEntity n WHERE n.payrollRunId = :rid AND n.employeeId = :eid",
      PayrollNetResultEntity.class
    ).setParameter("rid", sourceRun.payrollRunId).setParameter("eid", emp.employeeId).setMaxResults(1).getResultStream().findFirst().orElse(null);

    BigDecimal origGross = baseNet != null ? money(baseNet.grossPayEur) : ZERO;
    BigDecimal origNet = baseNet != null ? money(baseNet.netPayEur) : ZERO;

    BigDecimal recalcGross = in.recalculatedGrossEur() != null ? money(in.recalculatedGrossEur())
      : (in.adjustmentAmountEur() != null ? origGross.add(in.adjustmentAmountEur()) : origGross);
    BigDecimal recalcNet = in.recalculatedNetEur() != null ? money(in.recalculatedNetEur())
      : (in.adjustmentAmountEur() != null ? origNet.add(in.adjustmentAmountEur()) : recalcGross.subtract(origGross).add(origNet));
    BigDecimal varianceNet = recalcNet.subtract(origNet).setScale(2, RoundingMode.HALF_UP);
    BigDecimal adjAmount = in.adjustmentAmountEur() != null ? money(in.adjustmentAmountEur()) : recalcGross.subtract(origGross).setScale(2, RoundingMode.HALF_UP);

    PayrollAdjustmentEntity adj = new PayrollAdjustmentEntity();
    adj.employeeId = emp.employeeId;
    adj.sourcePeriodId = sourcePeriod.periodId;
    adj.targetPeriodId = targetPeriod.periodId;
    adj.sourceRunId = sourceRun.payrollRunId;
    adj.adjustmentType = in.adjustmentType() != null && !in.adjustmentType().isBlank()
      ? in.adjustmentType().trim().toUpperCase(Locale.ROOT) : "RETRO_CORRECTION";
    adj.reason = in.reason().trim();
    adj.originalGrossEur = origGross;
    adj.recalculatedGrossEur = recalcGross;
    adj.originalNetEur = origNet;
    adj.recalculatedNetEur = recalcNet;
    adj.adjustmentAmountEur = adjAmount;
    adj.netVarianceEur = varianceNet;
    adj.status = "PENDING_REVIEW";
    adj.requestedByUserId = auth.current().email;
    em.persist(adj);
    em.flush();

    governance.recordAudit(
      "PAYROLL", "payroll_adjustments", adj.payrollAdjustmentId.toString(), "RETRO_ADJUSTMENT_CREATED",
      sourcePeriod.legalEntityId, null, Map.of("employee", emp.employeeCode, "varianceNetEur", varianceNet),
      "Lập phiếu điều chỉnh hồi tố kỳ " + sourcePeriod.periodCode + " -> " + targetPeriod.periodCode + " (" + varianceNet + " EUR) cho " + emp.displayName,
      "Nachberechnungskorrektur erstellt (" + varianceNet + " EUR)"
    );
    return toAdjustmentDto(adj, emp, sourcePeriod, targetPeriod);
  }

  public AdjustmentDto approveAdjustment(Long adjustmentId) {
    if (!access.permissions(auth.current()).contains("payroll.write") && !access.permissions(auth.current()).contains("finance.approve")) {
      AuthService.forbidden();
    }
    PayrollAdjustmentEntity adj = em.find(PayrollAdjustmentEntity.class, adjustmentId);
    if (adj == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu điều chỉnh.");
    PayrollPeriodEntity sp = requirePeriod(adj.sourcePeriodId);
    PayrollPeriodEntity tp = requirePeriod(adj.targetPeriodId);
    access.entity(sp.legalEntityId);
    if (!"PENDING_REVIEW".equals(adj.status)) conflict("Khoản điều chỉnh đã được xử lý trước đó.");

    adj.status = "APPROVED";
    adj.approvedByActorId = auth.current().email;
    adj.approvedAtUtc = Instant.now();
    em.flush();

    EmployeeEntity emp = em.find(EmployeeEntity.class, adj.employeeId);
    governance.recordAudit(
      "PAYROLL", "payroll_adjustments", adjustmentId.toString(), "RETRO_ADJUSTMENT_APPROVED",
      sp.legalEntityId, Map.of("status", "PENDING_REVIEW"), Map.of("status", "APPROVED", "approvedBy", adj.approvedByActorId),
      "Phê duyệt điều chỉnh hồi tố #" + adjustmentId + " (" + money(adj.netVarianceEur) + " EUR)",
      "Nachberechnungskorrektur freigegeben"
    );
    return toAdjustmentDto(adj, emp, sp, tp);
  }

  public AdjustmentDto rejectAdjustment(Long adjustmentId, String reason) {
    if (!access.permissions(auth.current()).contains("payroll.write") && !access.permissions(auth.current()).contains("finance.approve")) {
      AuthService.forbidden();
    }
    PayrollAdjustmentEntity adj = em.find(PayrollAdjustmentEntity.class, adjustmentId);
    if (adj == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu điều chỉnh.");
    PayrollPeriodEntity sp = requirePeriod(adj.sourcePeriodId);
    PayrollPeriodEntity tp = requirePeriod(adj.targetPeriodId);
    access.entity(sp.legalEntityId);
    if (reason == null || reason.trim().length() < 5) bad("Vui lòng nhập lý do từ chối (tối thiểu 5 ký tự).");

    adj.status = "REJECTED";
    adj.rejectedReason = reason.trim();
    adj.approvedByActorId = auth.current().email;
    adj.approvedAtUtc = Instant.now();
    em.flush();

    EmployeeEntity emp = em.find(EmployeeEntity.class, adj.employeeId);
    governance.recordAudit(
      "PAYROLL", "payroll_adjustments", adjustmentId.toString(), "RETRO_ADJUSTMENT_REJECTED",
      sp.legalEntityId, null, Map.of("status", "REJECTED", "reason", adj.rejectedReason),
      "Từ chối điều chỉnh hồi tố #" + adjustmentId + ": " + adj.rejectedReason,
      "Nachberechnungskorrektur abgelehnt"
    );
    return toAdjustmentDto(adj, emp, sp, tp);
  }

  // --- F13.05 SEPA Payment Batch & Independent Finance Approval ---

  public BankAccountDto updateEmployeeBankAccount(Long employeeId, BankAccountInput in) {
    if (!access.permissions(auth.current()).contains("payroll.write") && !access.permissions(auth.current()).contains("workforce.write")) {
      AuthService.forbidden();
    }
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    if (emp == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhân viên.");
    access.entity(emp.legalEntityId);
    if (in == null || in.iban() == null || in.iban().isBlank()) bad("Số tài khoản IBAN là bắt buộc.");
    String cleanIban = in.iban().replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    if (!cleanIban.matches("^[A-Z]{2}\\d{2}[A-Z0-9]{11,30}$")) {
      bad("Định dạng IBAN không hợp lệ (VD chuẩn Đức: DE89370400440532013000).");
    }
    String cleanBic = in.bic() != null && !in.bic().isBlank() ? in.bic().trim().toUpperCase(Locale.ROOT) : "COBADEFFXXX";
    emp.iban = cleanIban;
    emp.bic = cleanBic;
    em.flush();

    governance.recordAudit(
      "PAYROLL", "employees", employeeId.toString(), "BANK_IBAN_UPDATED",
      emp.legalEntityId, null, Map.of("ibanMasked", maskIban(cleanIban), "bic", cleanBic),
      "Cập nhật thông tin tài khoản nhận lương (đã che mã số) cho " + emp.displayName,
      "Bankverbindung aktualisiert für " + emp.employeeCode
    );
    return new BankAccountDto(emp.employeeId, emp.employeeCode, emp.displayName, maskIban(cleanIban), cleanBic, true);
  }

  public PaymentBatchDto preparePaymentBatch(Long payrollRunId, String bankChannel) {
    access.require("payroll.write");
    PayrollRunEntity run = requireRun(payrollRunId);
    PayrollPeriodEntity period = requirePeriod(run.periodId);
    access.entity(period.legalEntityId);
    if (!List.of("APPROVED", "LOCKED", "EXPORTED").contains(run.status)) {
      conflict("Chỉ được lập lệnh chi SEPA từ lần chạy bảng lương đã phê duyệt hoặc đã khóa.");
    }
    String channel = bankChannel == null || bankChannel.isBlank() ? "SEPA_EBICS_DE" : bankChannel.trim().toUpperCase(Locale.ROOT);
    if (!ALLOWED_BANK_CHANNELS.contains(channel)) {
      bad("Kênh ngân hàng SEPA không được phép.");
    }

    List<PayrollNetResultEntity> nets = loadNetResults(payrollRunId);
    if (nets.isEmpty()) bad("Chưa có dữ liệu lương ròng để tạo lô chi trả.");

    Map<Long, PayrollEmployeeResultEntity> empResultMap = new LinkedHashMap<>();
    for (PayrollEmployeeResultEntity r : em.createQuery(
      "SELECT r FROM PayrollEmployeeResultEntity r WHERE r.payrollRunId = :rid", PayrollEmployeeResultEntity.class
    ).setParameter("rid", payrollRunId).getResultList()) {
      empResultMap.put(r.employeeId, r);
    }

    PaymentBatchEntity batch = new PaymentBatchEntity();
    batch.payrollRunId = payrollRunId;
    batch.legalEntityId = period.legalEntityId;
    batch.periodCode = period.periodCode;
    batch.bankChannel = channel;
    batch.preparedByUserId = auth.current().email;
    batch.batchReference = "SEPA-" + period.periodCode.replace("-", "") + "-R" + run.runNumber + "-" + (System.currentTimeMillis() % 10000);
    batch.status = "PENDING_FINANCE_APPROVAL";
    em.persist(batch);
    em.flush();

    BigDecimal totalAmt = ZERO;
    int readyCount = 0;
    boolean hasMissingBank = false;
    List<PaymentInstructionDto> instrDtos = new ArrayList<>();

    for (PayrollNetResultEntity nr : nets) {
      if (nr.netPayEur == null || nr.netPayEur.signum() <= 0) continue;
      PayrollEmployeeResultEntity empRes = empResultMap.get(nr.employeeId);
      if (empRes == null) continue;
      EmployeeEntity emp = em.find(EmployeeEntity.class, nr.employeeId);
      if (emp == null) continue;

      PaymentInstructionEntity pi = new PaymentInstructionEntity();
      pi.paymentBatchId = batch.paymentBatchId;
      pi.resultId = empRes.resultId;
      pi.employeeId = emp.employeeId;
      pi.employeeNameSnapshot = emp.displayName;
      pi.amountEur = money(nr.netPayEur);
      pi.endToEndId = "E2E-" + period.periodCode + "-" + emp.employeeCode;
      pi.remittanceInfo = "Lohn/Gehalt " + period.periodCode + " " + emp.employeeCode;

      if (emp.iban == null || emp.iban.isBlank()) {
        pi.status = "BLOCKED_NO_ACCOUNT_OR_NET_PAY";
        pi.ibanMasked = "CHƯA CÓ IBAN";
        hasMissingBank = true;
      } else {
        pi.status = "READY";
        pi.ibanMasked = maskIban(emp.iban);
        pi.bic = emp.bic != null ? emp.bic : "COBADEFFXXX";
        pi.beneficiaryAccountToken = sha256Short(emp.iban);
        totalAmt = totalAmt.add(pi.amountEur);
        readyCount++;
      }
      em.persist(pi);
      em.flush();
      instrDtos.add(new PaymentInstructionDto(
        pi.paymentInstructionId, pi.resultId, pi.employeeId, pi.employeeNameSnapshot,
        pi.ibanMasked, pi.bic, pi.amountEur, pi.endToEndId, pi.remittanceInfo, pi.status
      ));
    }

    batch.totalAmountEur = totalAmt.setScale(2, RoundingMode.HALF_UP);
    batch.instructionCount = readyCount;
    if (hasMissingBank || readyCount == 0) {
      batch.status = "DRAFT_BLOCKED";
    }
    em.flush();

    governance.recordAudit(
      "PAYROLL", "payment_batches", batch.paymentBatchId.toString(), "SEPA_BATCH_PREPARED",
      period.legalEntityId, null, Map.of("reference", batch.batchReference, "totalEur", batch.totalAmountEur, "status", batch.status),
      "Chuẩn bị lô chi trả SEPA " + batch.batchReference + " (" + readyCount + " lệnh, " + batch.totalAmountEur + " EUR)",
      "SEPA-Zahlungslauf vorbereitet: " + batch.batchReference
    );

    return new PaymentBatchDto(
      batch.paymentBatchId, batch.payrollRunId, batch.legalEntityId, batch.periodCode,
      batch.batchReference, batch.status, batch.totalAmountEur, batch.instructionCount,
      batch.bankChannel, batch.preparedByUserId, batch.approvedByUserId, batch.approvedAtUtc,
      batch.exportedByUserId, batch.exportedAtUtc, batch.sepaXmlChecksum, batch.rejectionReason,
      batch.createdAtUtc, instrDtos
    );
  }

  public PaymentBatchDto approvePaymentBatch(Long batchId) {
    access.require("finance.approve");
    PaymentBatchEntity batch = em.find(PaymentBatchEntity.class, batchId);
    if (batch == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lô thanh toán SEPA.");
    if (batch.legalEntityId != null) access.entity(batch.legalEntityId);

    // Independent Segregation of Duties: preparer cannot approve!
    String currentEmail = auth.current().email;
    if (batch.preparedByUserId != null && batch.preparedByUserId.equalsIgnoreCase(currentEmail)) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Người chuẩn bị chi trả không được tự phê duyệt lệnh chi (Nguyên tắc kiểm soát độc lập SoD)."
      );
    }
    if ("DRAFT_BLOCKED".equals(batch.status)) {
      conflict("Lô chi trả đang bị chặn do nhân viên chưa đủ thông tin IBAN hợp lệ.");
    }
    if (!"PENDING_FINANCE_APPROVAL".equals(batch.status)) {
      conflict("Lô chi trả không ở trạng thái chờ Duyệt chi tài chính phê duyệt.");
    }

    batch.status = "FINANCE_APPROVED";
    batch.approvedByUserId = currentEmail;
    batch.approvedAtUtc = Instant.now();
    em.flush();

    governance.recordAudit(
      "PAYROLL", "payment_batches", batchId.toString(), "SEPA_BATCH_APPROVED",
      batch.legalEntityId, Map.of("status", "PENDING_FINANCE_APPROVAL"), Map.of("status", "FINANCE_APPROVED", "approvedBy", currentEmail),
      "Duyệt chi tài chính phê duyệt độc lập lô SEPA " + batch.batchReference + " (" + money(batch.totalAmountEur) + " EUR)",
      "SEPA-Zahlungslauf unabhängig freigegeben: " + batch.batchReference
    );
    return toBatchDto(batch);
  }

  public PaymentBatchDto rejectPaymentBatch(Long batchId, String reason) {
    access.require("finance.approve");
    PaymentBatchEntity batch = em.find(PaymentBatchEntity.class, batchId);
    if (batch == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lô thanh toán SEPA.");
    if (batch.legalEntityId != null) access.entity(batch.legalEntityId);
    if (reason == null || reason.trim().length() < 5) bad("Vui lòng nhập lý do từ chối lô chi trả.");

    batch.status = "REJECTED";
    batch.rejectionReason = reason.trim();
    batch.approvedByUserId = auth.current().email;
    batch.approvedAtUtc = Instant.now();
    em.flush();

    governance.recordAudit(
      "PAYROLL", "payment_batches", batchId.toString(), "SEPA_BATCH_REJECTED",
      batch.legalEntityId, null, Map.of("status", "REJECTED", "reason", batch.rejectionReason),
      "Từ chối lô chi trả SEPA " + batch.batchReference + ": " + batch.rejectionReason,
      "SEPA-Zahlungslauf abgelehnt"
    );
    return toBatchDto(batch);
  }

  public String exportSepaXml(Long batchId) {
    if (!access.permissions(auth.current()).contains("payroll.export") && !access.permissions(auth.current()).contains("finance.approve")) {
      AuthService.forbidden();
    }
    PaymentBatchEntity batch = em.find(PaymentBatchEntity.class, batchId);
    if (batch == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lô thanh toán SEPA.");
    if (batch.legalEntityId != null) access.entity(batch.legalEntityId);
    if (!List.of("FINANCE_APPROVED", "EXPORTED").contains(batch.status)) {
      conflict("Chưa thể xuất tệp SEPA XML: Lô chi trả phải được Duyệt chi tài chính phê duyệt độc lập trước.");
    }
    if (batch.bankChannel == null || !ALLOWED_BANK_CHANNELS.contains(batch.bankChannel)) {
      conflict("Kênh ngân hàng không hợp lệ để xuất tệp SEPA.");
    }

    LegalEntity le = batch.legalEntityId != null ? db.find(LegalEntity.class, batch.legalEntityId) : null;
    List<PaymentInstructionEntity> instrs = em.createQuery(
      "SELECT i FROM PaymentInstructionEntity i WHERE i.paymentBatchId = :bid AND i.status IN ('READY','EXPORTED') ORDER BY i.paymentInstructionId ASC",
      PaymentInstructionEntity.class
    ).setParameter("bid", batchId).getResultList();
    if (instrs.isEmpty()) conflict("Không có lệnh thanh toán hợp lệ trong lô.");

    StringBuilder sb = new StringBuilder();
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    sb.append("<Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:pain.001.001.09\">\n");
    sb.append("  <CstmrCdtTrfInitn>\n");
    sb.append("    <GrpHdr>\n");
    sb.append("      <MsgId>").append(xmlEsc(batch.batchReference)).append("</MsgId>\n");
    sb.append("      <CreDtTm>").append(Instant.now().truncatedTo(ChronoUnit.SECONDS)).append("</CreDtTm>\n");
    sb.append("      <NbOfTxs>").append(instrs.size()).append("</NbOfTxs>\n");
    sb.append("      <CtrlSum>").append(money(batch.totalAmountEur).toPlainString()).append("</CtrlSum>\n");
    sb.append("      <InitgPty><Nm>").append(xmlEsc(le != null ? le.name : "Atelier Gastro GmbH")).append("</Nm></InitgPty>\n");
    sb.append("    </GrpHdr>\n");
    sb.append("    <PmtInf>\n");
    sb.append("      <PmtInfId>").append(xmlEsc(batch.batchReference + "-PMT")).append("</PmtInfId>\n");
    sb.append("      <PmtMtd>TRF</PmtMtd>\n");
    sb.append("      <PmtTpInf><SvcLvl><Cd>SEPA</Cd></SvcLvl><CtgyPurp><Cd>SALA</Cd></CtgyPurp></PmtTpInf>\n");
    sb.append("      <ReqdExctnDt><Dt>").append(LocalDate.now(BERLIN).plusDays(1)).append("</Dt></ReqdExctnDt>\n");
    sb.append("      <Dbtr><Nm>").append(xmlEsc(le != null ? le.name : "Atelier Gastro GmbH")).append("</Nm></Dbtr>\n");

    for (PaymentInstructionEntity pi : instrs) {
      EmployeeEntity emp = pi.employeeId != null ? em.find(EmployeeEntity.class, pi.employeeId) : null;
      String rawIban = emp != null && emp.iban != null ? emp.iban : "DE00000000000000000000";
      String bic = pi.bic != null ? pi.bic : "COBADEFFXXX";
      sb.append("      <CdtTrfTxInf>\n");
      sb.append("        <PmtId><EndToEndId>").append(xmlEsc(pi.endToEndId)).append("</EndToEndId></PmtId>\n");
      sb.append("        <Amt><InstdAmt Ccy=\"EUR\">").append(money(pi.amountEur).toPlainString()).append("</InstdAmt></Amt>\n");
      sb.append("        <CdtrAgt><FinInstnId><BICFI>").append(xmlEsc(bic)).append("</BICFI></FinInstnId></CdtrAgt>\n");
      sb.append("        <Cdtr><Nm>").append(xmlEsc(pi.employeeNameSnapshot)).append("</Nm></Cdtr>\n");
      sb.append("        <CdtrAcct><Id><IBAN>").append(xmlEsc(rawIban)).append("</IBAN></Id></CdtrAcct>\n");
      sb.append("        <RmtInf><Ustrd>").append(xmlEsc(pi.remittanceInfo)).append("</Ustrd></RmtInf>\n");
      sb.append("      </CdtTrfTxInf>\n");
      pi.status = "EXPORTED";
    }
    sb.append("    </PmtInf>\n");
    sb.append("  </CstmrCdtTrfInitn>\n");
    sb.append("</Document>\n");

    String xml = sb.toString();
    batch.sepaXmlChecksum = sha256Short(xml);
    batch.status = "EXPORTED";
    batch.exportedByUserId = auth.current().email;
    batch.exportedAtUtc = Instant.now();

    PayrollRunEntity run = em.find(PayrollRunEntity.class, batch.payrollRunId);
    if (run != null && "LOCKED".equals(run.status)) {
      run.status = "EXPORTED";
      run.exportedByUserId = auth.current().email;
      run.exportedAtUtc = Instant.now();
    }
    em.flush();

    governance.recordAudit(
      "PAYROLL", "payment_batches", batchId.toString(), "SEPA_XML_EXPORTED",
      batch.legalEntityId, null, Map.of("checksum", batch.sepaXmlChecksum, "channel", batch.bankChannel),
      "Xuất tệp SEPA XML (pain.001) cho lô " + batch.batchReference + " qua kênh " + batch.bankChannel,
      "SEPA-XML exportiert: " + batch.batchReference
    );
    return xml;
  }

  // --- F13.06 Closing Certificates & Accounting Ledger Reconciliation ---

  public PayrollCloseReportEntity generateCloseReport(Long payrollRunId) {
    access.require("payroll.read");
    PayrollRunEntity run = requireRun(payrollRunId);
    PayrollPeriodEntity period = requirePeriod(run.periodId);
    access.entity(period.legalEntityId);
    return generateCloseReportInternal(run, period);
  }

  public String exportCloseReportHtml(Long payrollRunId) {
    PayrollCloseReportEntity r = generateCloseReport(payrollRunId);
    governance.recordAudit(
      "PAYROLL", "payroll_close_reports", r.reportId.toString(), "CLOSE_REPORT_EXPORTED",
      r.legalEntityId, null, Map.of("periodCode", r.periodCode, "balanced", r.isBalanced),
      "Xuất chứng từ đối soát kế toán kỳ " + r.periodCode,
      "Buchhaltungsabschlussbericht exportiert: " + r.periodCode
    );
    return """
      <!doctype html>
      <html lang="de"><head><meta charset="utf-8"><title>Lohnbuchhaltung Abschluss %s</title>
      <style>body{font-family:system-ui,sans-serif;max-width:860px;margin:24px auto;padding:20px;color:#111}table{width:100%%;border-collapse:collapse;margin:16px 0}th,td{border:1px solid #d1d5db;padding:8px 10px;text-align:left;font-size:13px}th{background:#f3f4f6}.num{text-align:right;font-variant-numeric:tabular-nums}.ok{color:#065f46;font-weight:700}</style>
      </head><body>
      <h2>Monatsabschluss &amp; Lohnbuchhaltungs-Abstimmung (%s)</h2>
      <p><b>Lauf-ID:</b> #%d · <b>Rechtseinheit:</b> %s · <b>Status:</b> <span class="ok">%s (Differenz: %s EUR)</span></p>
      <table>
        <thead><tr><th>Konto / Position</th><th class="num">Betrag (EUR)</th><th>Gegenkonto / Empfänger</th></tr></thead>
        <tbody>
          <tr><td>Bruttolöhne &amp; Gehälter (Lohnaufwand)</td><td class="num">%s</td><td>Gesamte Bruttobezüge</td></tr>
          <tr><td>Arbeitgeberanteil Sozialversicherung (+ U1/U2/U3)</td><td class="num">%s</td><td>AG-Aufwand</td></tr>
          <tr><td><b>Gesamtauwand Unternehmen (Total Employer Cost)</b></td><td class="num"><b>%s</b></td><td>Soll-Summe</td></tr>
          <tr><td>Verbindlichkeiten Lohn &amp; Gehalt (Net Pay)</td><td class="num">%s</td><td>Mitarbeitende (SEPA)</td></tr>
          <tr><td>Verbindlichkeiten Lohnsteuer / SolZ / KiSt</td><td class="num">%s</td><td>Finanzamt (ELSTER)</td></tr>
          <tr><td>Verbindlichkeiten Sozialversicherung (AN + AG)</td><td class="num">%s</td><td>Einzugsstellen / GKV</td></tr>
          <tr><td>Verbindlichkeiten Sonstige Abzüge</td><td class="num">%s</td><td>Freigegebene Abzüge</td></tr>
        </tbody>
      </table>
      </body></html>
      """.formatted(
        xmlEsc(r.periodCode), xmlEsc(r.periodCode), r.payrollRunId, xmlEsc(r.legalEntityId),
        r.isBalanced ? "ABGESTIMMT" : "DIFFERENZ", r.journalVarianceEur.toPlainString(),
        r.totalGrossEur.toPlainString(), r.totalEmployerSvEur.toPlainString(), r.totalEmployerCostEur.toPlainString(),
        r.totalNetPayEur.toPlainString(), r.payableTaxFinanzamtEur.toPlainString(), r.payableSvTotalEur.toPlainString(),
        r.totalApprovedDeductionsEur.toPlainString()
      );
  }

  private PayrollCloseReportEntity generateCloseReportInternal(PayrollRunEntity run, PayrollPeriodEntity period) {
    List<PayrollNetResultEntity> nets = loadNetResults(run.payrollRunId);
    BigDecimal gross = ZERO, tax = ZERO, eeSv = ZERO, ded = ZERO, net = ZERO, erSv = ZERO, cost = ZERO;
    for (PayrollNetResultEntity nr : nets) {
      gross = gross.add(money(nr.grossPayEur));
      tax = tax.add(money(nr.incomeTaxEur));
      eeSv = eeSv.add(money(nr.employeeSvEur));
      ded = ded.add(money(nr.approvedDeductionsEur));
      net = net.add(money(nr.netPayEur));
      erSv = erSv.add(money(nr.employerSvEur));
      cost = cost.add(money(nr.totalEmployerCostEur));
    }
    BigDecimal totalCredits = net.add(tax).add(eeSv).add(ded).add(erSv).setScale(2, RoundingMode.HALF_UP);
    BigDecimal variance = cost.subtract(totalCredits).setScale(2, RoundingMode.HALF_UP);

    PayrollCloseReportEntity report = em.createQuery(
      "SELECT c FROM PayrollCloseReportEntity c WHERE c.payrollRunId = :rid ORDER BY c.reportId DESC", PayrollCloseReportEntity.class
    ).setParameter("rid", run.payrollRunId).setMaxResults(1).getResultStream().findFirst().orElse(new PayrollCloseReportEntity());

    report.payrollRunId = run.payrollRunId;
    report.legalEntityId = period.legalEntityId;
    report.periodId = period.periodId;
    report.periodCode = period.periodCode;
    report.totalGrossEur = gross;
    report.totalIncomeTaxEur = tax;
    report.totalEmployeeSvEur = eeSv;
    report.totalApprovedDeductionsEur = ded;
    report.totalNetPayEur = net;
    report.totalEmployerSvEur = erSv;
    report.totalEmployerCostEur = cost;
    report.payableTaxFinanzamtEur = tax;
    report.payableSvTotalEur = eeSv.add(erSv).setScale(2, RoundingMode.HALF_UP);
    report.journalVarianceEur = variance;
    report.isBalanced = variance.abs().compareTo(new BigDecimal("0.01")) <= 0;
    report.reportStatus = List.of("LOCKED", "EXPORTED").contains(run.status) ? "FINAL" : "PROVISIONAL";
    report.generatedByUserId = auth.current().email;
    report.generatedAtUtc = Instant.now();

    Map<String, Object> journal = new LinkedHashMap<>();
    journal.put("debitWages4120", gross);
    journal.put("debitEmployerSv4130", erSv);
    journal.put("creditNetWagesPayable1740", net);
    journal.put("creditTaxPayable1741", tax);
    journal.put("creditSvPayable1742", report.payableSvTotalEur);
    journal.put("creditDeductionsClearing1749", ded);
    journal.put("balanced", report.isBalanced);
    report.reconciliationJson = toJson(journal);

    if (report.reportId == null) em.persist(report);
    em.flush();
    return report;
  }

  // --- F13.07 Statutory Reporting Submissions ---

  public StatutorySubmissionEntity createAndSubmitStatutory(SubmissionCreateInput in) {
    access.require("statutory.submit");
    if (in == null || in.payrollRunId() == null || in.submissionKind() == null) {
      bad("Thiếu lần chạy bảng lương hoặc loại tờ khai pháp định.");
    }
    String kind = in.submissionKind().trim().toUpperCase(Locale.ROOT);
    if (!ALLOWED_SUBMISSION_KINDS.contains(kind)) bad("Loại khai báo pháp định không hợp lệ.");

    PayrollRunEntity run = requireRun(in.payrollRunId());
    PayrollPeriodEntity period = requirePeriod(run.periodId);
    access.entity(period.legalEntityId);
    if (!List.of("APPROVED", "LOCKED", "EXPORTED").contains(run.status)) {
      conflict("Không thể gửi khai báo pháp định khi bảng lương chưa được phê duyệt hoặc khóa chốt.");
    }

    String defaultChannel = "LOHNSTEUER_ANMELDUNG".equals(kind) ? "ELSTER_ERIC_SANDBOX" : "SV_MELDEPORTAL_SANDBOX";
    String channel = in.channel() != null && !in.channel().isBlank() ? in.channel().trim().toUpperCase(Locale.ROOT) : defaultChannel;
    if (!ALLOWED_SUBMISSION_CHANNELS.contains(channel)) bad("Kênh truyền tải khai báo pháp định không hợp lệ.");

    PayrollCloseReportEntity closeReport = generateCloseReportInternal(run, period);
    StatutorySubmissionEntity sub = new StatutorySubmissionEntity();
    sub.payrollRunId = run.payrollRunId;
    sub.legalEntityId = period.legalEntityId;
    sub.periodCode = period.periodCode;
    sub.submissionKind = kind;
    sub.channel = channel;
    sub.status = "PREPARED";
    sub.attemptCount = 0;

    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("submissionKind", kind);
    payload.put("periodCode", period.periodCode);
    payload.put("legalEntityId", period.legalEntityId);
    payload.put("channel", channel);
    payload.put("declaredTaxEur", "LOHNSTEUER_ANMELDUNG".equals(kind) ? closeReport.payableTaxFinanzamtEur : ZERO);
    payload.put("declaredSvEur", "LOHNSTEUER_ANMELDUNG".equals(kind) ? ZERO : closeReport.payableSvTotalEur);
    sub.requestPayloadJson = toJson(payload);
    em.persist(sub);
    em.flush();

    return executeSubmissionAttempt(sub, in.simulateRejection());
  }

  public StatutorySubmissionEntity resubmitStatutory(Long submissionId, boolean simulateRejection) {
    access.require("statutory.submit");
    StatutorySubmissionEntity sub = em.find(StatutorySubmissionEntity.class, submissionId);
    if (sub == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ khai báo pháp định.");
    if (sub.legalEntityId != null) access.entity(sub.legalEntityId);
    return executeSubmissionAttempt(sub, simulateRejection);
  }

  private StatutorySubmissionEntity executeSubmissionAttempt(StatutorySubmissionEntity sub, boolean simulateRejection) {
    sub.attemptCount = (sub.attemptCount != null ? sub.attemptCount : 0) + 1;
    sub.lastAttemptByUserId = auth.current().email;
    sub.lastAttemptAtUtc = Instant.now();

    if (simulateRejection) {
      sub.status = "REJECTED";
      sub.rejectionCode = "ERR_ERIC_4012";
      sub.rejectionReason = "Kênh tiếp nhận từ chối tạm thời (chứng thư/Steuernummer giả lập cần kiểm tra trước khi gửi lại).";
      sub.responseSummary = sub.rejectionCode + ": " + sub.rejectionReason;
      sub.responsePayloadJson = toJson(Map.of("accepted", false, "code", sub.rejectionCode, "attempt", sub.attemptCount));
      governance.reportIncident(
        "LOHNSTEUER_ANMELDUNG".equals(sub.submissionKind) ? "ELSTER" : "DEUEV",
        "CRITICAL",
        "SUB-" + sub.submissionId + "-ATT" + sub.attemptCount,
        "Khai báo " + sub.submissionKind + " kỳ " + Objects.toString(sub.periodCode, "") + " bị từ chối (" + sub.rejectionCode + ").",
        "Übermittlung abgelehnt: " + sub.submissionKind + " (" + sub.rejectionCode + ")",
        sub.responsePayloadJson
      );
    } else {
      sub.status = "ACCEPTED";
      sub.rejectionCode = null;
      sub.rejectionReason = null;
      sub.externalReference = "TX-" + sub.submissionKind.substring(0, 4) + "-" + sub.submissionId + "-" + sub.attemptCount;
      sub.responseSummary = "Đã tiếp nhận thành công qua kênh " + sub.channel + " (Mã tham chiếu: " + sub.externalReference + ").";
      sub.responsePayloadJson = toJson(Map.of("accepted", true, "externalReference", sub.externalReference, "attempt", sub.attemptCount));
    }
    em.flush();

    governance.recordAudit(
      "PAYROLL", "statutory_submissions", sub.submissionId.toString(),
      "ACCEPTED".equals(sub.status) ? "STATUTORY_SUBMISSION_ACCEPTED" : "STATUTORY_SUBMISSION_REJECTED",
      sub.legalEntityId, null, Map.of("kind", sub.submissionKind, "status", sub.status, "attempt", sub.attemptCount),
      "Gửi khai báo " + sub.submissionKind + " lần " + sub.attemptCount + " -> " + sub.status,
      "Gesetzliche Meldung " + sub.submissionKind + " -> " + sub.status
    );
    return sub;
  }

  // --- Helpers ---

  private PaymentBatchDto toBatchDto(PaymentBatchEntity b) {
    List<PaymentInstructionDto> instrs = em.createQuery(
      "SELECT i FROM PaymentInstructionEntity i WHERE i.paymentBatchId = :bid ORDER BY i.paymentInstructionId ASC",
      PaymentInstructionEntity.class
    ).setParameter("bid", b.paymentBatchId).getResultList().stream()
      .map(i -> new PaymentInstructionDto(
        i.paymentInstructionId, i.resultId, i.employeeId, i.employeeNameSnapshot,
        i.ibanMasked, i.bic, money(i.amountEur), i.endToEndId, i.remittanceInfo, i.status
      )).toList();
    return new PaymentBatchDto(
      b.paymentBatchId, b.payrollRunId, b.legalEntityId, b.periodCode, b.batchReference, b.status,
      money(b.totalAmountEur), b.instructionCount != null ? b.instructionCount : instrs.size(),
      b.bankChannel, b.preparedByUserId, b.approvedByUserId, b.approvedAtUtc,
      b.exportedByUserId, b.exportedAtUtc, b.sepaXmlChecksum, b.rejectionReason, b.createdAtUtc, instrs
    );
  }

  private AdjustmentDto toAdjustmentDto(PayrollAdjustmentEntity a, EmployeeEntity emp, PayrollPeriodEntity sp, PayrollPeriodEntity tp) {
    return new AdjustmentDto(
      a.payrollAdjustmentId, a.employeeId,
      emp != null ? emp.employeeCode : "#" + a.employeeId,
      emp != null ? emp.displayName : "Employee #" + a.employeeId,
      a.sourcePeriodId, sp.periodCode, a.targetPeriodId, tp.periodCode,
      a.sourceRunId, a.adjustmentType, a.reason,
      a.originalGrossEur, a.recalculatedGrossEur, a.originalNetEur, a.recalculatedNetEur,
      money(a.adjustmentAmountEur), a.netVarianceEur, a.status,
      a.requestedByUserId, a.approvedByActorId, a.approvedAtUtc, a.rejectedReason, a.createdAtUtc
    );
  }

  private void persistValidation(Long runId, Long empId, String phase, String ruleCode, String severity, boolean overridable, String vi, String de) {
    PayrollValidationEntity v = new PayrollValidationEntity();
    v.payrollRunId = runId;
    v.employeeId = empId;
    v.phase = phase;
    v.ruleCode = ruleCode;
    v.severity = severity;
    v.overridable = overridable;
    v.messageVi = vi;
    v.messageDe = de;
    v.status = "OPEN";
    em.persist(v);
  }

  private List<PayrollValidationEntity> loadRunValidations(Long runId) {
    return em.createQuery(
      "SELECT v FROM PayrollValidationEntity v WHERE v.payrollRunId = :rid ORDER BY v.severity ASC, v.validationId ASC",
      PayrollValidationEntity.class
    ).setParameter("rid", runId).getResultList();
  }

  private List<PayrollNetResultEntity> loadNetResults(Long runId) {
    return em.createQuery(
      "SELECT n FROM PayrollNetResultEntity n WHERE n.payrollRunId = :rid ORDER BY n.employeeId ASC",
      PayrollNetResultEntity.class
    ).setParameter("rid", runId).getResultList();
  }

  private PayrollRunEntity requireRun(Long id) {
    PayrollRunEntity r = em.find(PayrollRunEntity.class, id);
    if (r == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lần chạy bảng lương.");
    return r;
  }

  private PayrollPeriodEntity requirePeriod(Long id) {
    PayrollPeriodEntity p = em.find(PayrollPeriodEntity.class, id);
    if (p == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy kỳ lương.");
    return p;
  }

  private Map<String, String> entityNameMap() {
    Map<String, String> m = new LinkedHashMap<>();
    for (LegalEntity e : db.all(LegalEntity.class)) m.put(e.id, e.name);
    return m;
  }

  private Map<Long, PayrollPeriodEntity> periodMap() {
    Map<Long, PayrollPeriodEntity> m = new LinkedHashMap<>();
    for (PayrollPeriodEntity p : em.createQuery("SELECT p FROM PayrollPeriodEntity p", PayrollPeriodEntity.class).getResultList()) {
      m.put(p.periodId, p);
    }
    return m;
  }

  private Map<Long, EmployeeEntity> employeeMap() {
    Map<Long, EmployeeEntity> m = new LinkedHashMap<>();
    for (EmployeeEntity e : em.createQuery("SELECT e FROM EmployeeEntity e", EmployeeEntity.class).getResultList()) {
      m.put(e.employeeId, e);
    }
    return m;
  }

  private String toJson(Object obj) {
    try {
      return json.writeValueAsString(obj);
    } catch (Exception e) {
      return "{}";
    }
  }

  private static String maskIban(String iban) {
    if (iban == null || iban.isBlank()) return "";
    String clean = iban.replaceAll("\\s+", "");
    if (clean.length() < 8) return "••••";
    return clean.substring(0, 4) + " •••• •••• " + clean.substring(clean.length() - 4);
  }

  private static String sha256Short(String input) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
      StringBuilder sb = new StringBuilder();
      for (int i = 0; i < 16 && i < digest.length; i++) {
        sb.append(String.format("%02x", digest[i]));
      }
      return sb.toString();
    } catch (Exception e) {
      return Integer.toHexString(input.hashCode());
    }
  }

  private static String xmlEsc(String s) {
    if (s == null) return "";
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
  }

  private static BigDecimal money(BigDecimal v) {
    return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP);
  }

  private static void bad(String msg) {
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
  }

  private static void conflict(String msg) {
    throw new ResponseStatusException(HttpStatus.CONFLICT, msg);
  }
}
