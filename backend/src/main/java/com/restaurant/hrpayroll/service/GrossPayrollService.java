package com.restaurant.hrpayroll.service;

import static com.restaurant.hrpayroll.entity.Domain.*;

import com.restaurant.hrpayroll.entity.*;
import com.restaurant.hrpayroll.repository.Store;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class GrossPayrollService {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
  private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
  private static final BigDecimal SIXTY = new BigDecimal("60");
  private static final BigDecimal MINIJOB_LIMIT_EUR = new BigDecimal("603.00");

  @PersistenceContext
  private EntityManager em;

  private final Store db;
  private final Access access;
  private final AuthService auth;
  private final EmployeeService employees;

  public GrossPayrollService(Store db, Access access, AuthService auth, EmployeeService employees) {
    this.db = db;
    this.access = access;
    this.auth = auth;
    this.employees = employees;
  }

  public record PeriodInput(String legalEntityId, String periodCode, LocalDate periodStart, LocalDate periodEnd, LocalDate paymentDueDate) {}

  public record RunCreateInput(Long periodId, String runType, String notes) {}

  public record EarningTypeInput(
    String legalEntityId,
    String code,
    String nameVi,
    String nameDe,
    String frequency,
    BigDecimal defaultAmountEur,
    String incomeTaxTreatment,
    String socialInsuranceTreatment,
    Boolean countsForMinWage,
    Boolean active
  ) {}

  public record EmployeeEarningInput(
    Long employeeId,
    Long earningTypeId,
    BigDecimal amountEur,
    LocalDate validFrom,
    LocalDate validTo,
    Long targetPeriodId,
    String branchId,
    String notes
  ) {}

  public record CostCenterInput(
    String legalEntityId,
    String branchId,
    String code,
    String nameVi,
    String nameDe,
    String departmentCode,
    Boolean active
  ) {}

  public record MinWageReviewInput(String status, String notes) {}

  public record PeriodDto(
    Long periodId,
    String legalEntityId,
    String legalEntityName,
    String periodCode,
    LocalDate periodStart,
    LocalDate periodEnd,
    LocalDate paymentDueDate,
    String status
  ) {}

  public record RunDto(
    Long payrollRunId,
    Long periodId,
    String periodCode,
    String legalEntityId,
    String legalEntityName,
    Integer runNumber,
    String runType,
    String status,
    BigDecimal totalGrossEur,
    String notes,
    String createdByUserId,
    Instant createdAtUtc,
    Instant lockedAtUtc,
    int employeeCount,
    int minWageWarningCount,
    int openBlockerCount
  ) {}

  public record PayrollItemDto(
    Long itemId,
    Long resultId,
    Long employeeId,
    String itemCode,
    String itemType,
    String description,
    BigDecimal quantity,
    BigDecimal rateEur,
    BigDecimal amountEur,
    String incomeTaxTreatment,
    String socialInsuranceTreatment,
    String sourceReference,
    String branchId,
    String branchName,
    Long costCenterId,
    String costCenterCode,
    BigDecimal taxExemptAmountEur,
    BigDecimal svExemptAmountEur
  ) {}

  public record EmployeeResultDto(
    Long resultId,
    Long payrollRunId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String contractType,
    String payType,
    BigDecimal grossPayEur,
    BigDecimal basePayEur,
    BigDecimal paidAbsenceEur,
    BigDecimal allowancesEur,
    BigDecimal otherEarningsEur,
    BigDecimal incomeTaxEur,
    BigDecimal netPayEur,
    String resultStatus,
    List<PayrollItemDto> items
  ) {}

  public record AbsencePayDto(
    Long calcId,
    Long payrollRunId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String sourceType,
    Long sourceRefId,
    LocalDate absenceDate,
    Integer paidMinutes,
    BigDecimal hourlyRateEur,
    BigDecimal grossAmountEur,
    String dedupReason,
    String status
  ) {}

  public record MinWageCheckDto(
    Long checkId,
    Long payrollRunId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String periodCode,
    BigDecimal statutoryMinWageEur,
    BigDecimal effectiveHourlyRateEur,
    BigDecimal qualifyingGrossEur,
    BigDecimal totalHours,
    BigDecimal shortfallEur,
    String severity,
    String reviewStatus,
    String resolutionNotes,
    String reviewedByUserId,
    Instant reviewedAtUtc
  ) {}

  public record CostAllocationDto(
    Long allocationId,
    Long payrollRunId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    Long costCenterId,
    String costCenterCode,
    String costCenterName,
    String legalEntityId,
    String legalEntityName,
    String actualBranchId,
    String actualBranchName,
    BigDecimal workedHours,
    BigDecimal baseGrossEur,
    BigDecimal absencePayEur,
    BigDecimal allowancesEur,
    BigDecimal otherEarningsEur,
    BigDecimal totalGrossEur
  ) {}

  public record CostCenterSummaryDto(
    Long costCenterId,
    String costCenterCode,
    String costCenterName,
    String legalEntityId,
    String legalEntityName,
    String branchId,
    String branchName,
    int employeeCount,
    BigDecimal workedHours,
    BigDecimal baseGrossEur,
    BigDecimal absencePayEur,
    BigDecimal allowancesEur,
    BigDecimal otherEarningsEur,
    BigDecimal totalGrossEur
  ) {}

  public record ReconciliationReportDto(
    Long payrollRunId,
    String periodCode,
    String legalEntityId,
    String legalEntityName,
    BigDecimal employeeResultsTotalGrossEur,
    BigDecimal allocatedTotalGrossEur,
    BigDecimal varianceEur,
    boolean balanced,
    List<CostCenterSummaryDto> costCenterSummaries,
    List<CostAllocationDto> rows
  ) {}

  public record EmployeeEarningView(
    Long employeeEarningId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    Long earningTypeId,
    String earningCode,
    String earningNameVi,
    String earningNameDe,
    String frequency,
    String incomeTaxTreatment,
    String socialInsuranceTreatment,
    BigDecimal amountEur,
    LocalDate validFrom,
    LocalDate validTo,
    Long targetPeriodId,
    String branchId,
    String notes,
    String status
  ) {}

  public record RunDetailDto(
    RunDto run,
    PeriodDto period,
    List<EmployeeResultDto> employeeResults,
    List<AbsencePayDto> absencePayCalculations,
    List<MinWageCheckDto> minimumWageChecks,
    ReconciliationReportDto reconciliation
  ) {}

  public record EmployeeOptionDto(
    Long employeeId,
    String employeeCode,
    String displayName,
    String legalEntityId,
    String contractType,
    String payType
  ) {}

  public record MyPayslipRowDto(
    Long payrollRunId,
    String periodCode,
    LocalDate periodStart,
    LocalDate periodEnd,
    String runStatus,
    BigDecimal grossPayEur,
    BigDecimal incomeTaxEur,
    BigDecimal netPayEur,
    String resultStatus,
    List<PayrollItemDto> items
  ) {}

  private static void bad(String msg) {
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
  }

  private static void conflict(String msg) {
    throw new ResponseStatusException(HttpStatus.CONFLICT, msg);
  }

  private static BigDecimal money(BigDecimal value) {
    return (value == null ? ZERO : value).setScale(2, RoundingMode.HALF_UP);
  }

  public List<String> requireScopedEntities(String requestedEntityId) {
    access.require("payroll.read");
    if (requestedEntityId != null && !requestedEntityId.isBlank() && !"ALL".equalsIgnoreCase(requestedEntityId)) {
      access.entity(requestedEntityId);
      return List.of(requestedEntityId);
    }
    List<String> scoped = access.scopedEntityIds();
    if (scoped.isEmpty()) {
      return db.all(LegalEntity.class).stream()
        .filter(e -> access.entity(auth.current(), e.id))
        .map(e -> e.id)
        .toList();
    }
    return scoped;
  }

  public void ensureReferenceDefaults(String legalEntityId) {
    if (legalEntityId == null || legalEntityId.isBlank()) return;
    long earningCount = em.createQuery(
      "select count(e) from EarningTypeEntity e where e.legalEntityId=:eid", Long.class
    ).setParameter("eid", legalEntityId).getSingleResult();
    if (earningCount == 0) {
      seedEarningType(legalEntityId, "SHIFT_MEAL", "Phụ cấp ăn ca", "Verpflegungszuschuss", "RECURRING", "55.00", "TAXABLE", "SV_SUBJECT", true);
      seedEarningType(legalEntityId, "TRANSIT_PASS", "Vé giao thông công cộng", "Jobticket / Deutschlandticket", "RECURRING", "49.00", "TAX_EXEMPT", "SV_EXEMPT", false);
      seedEarningType(legalEntityId, "PERFORMANCE_BONUS", "Thưởng hiệu suất ca", "Leistungsprämie", "ONE_TIME", "150.00", "TAXABLE", "SV_SUBJECT", true);
      seedEarningType(legalEntityId, "UNIFORM_CARE", "Phụ cấp giặt đồng phục", "Reinigungspauschale", "RECURRING", "20.00", "TAX_EXEMPT", "SV_EXEMPT", false);
    }

    List<Branch> branches = em.createQuery(
      "select b from Branch b where b.legalEntityId=:eid order by b.code asc", Branch.class
    ).setParameter("eid", legalEntityId).getResultList();
    List<CostCenterEntity> existingCostCenters = em.createQuery(
      "select c from CostCenterEntity c where c.legalEntityId=:eid", CostCenterEntity.class
    ).setParameter("eid", legalEntityId).getResultList();
    Set<String> branchCostCenterExists = new HashSet<>();
    for (CostCenterEntity c : existingCostCenters) {
      if (c.branchId != null) branchCostCenterExists.add(c.branchId);
    }
    for (Branch b : branches) {
      if (!branchCostCenterExists.contains(b.id)) {
        CostCenterEntity cc = new CostCenterEntity();
        cc.legalEntityId = legalEntityId;
        cc.branchId = b.id;
        cc.code = "CC-" + (b.code != null ? b.code : b.id);
        cc.nameVi = "Chi nhánh " + b.name;
        cc.nameDe = "Kostenstelle " + b.name;
        cc.departmentCode = "OPS";
        cc.active = true;
        em.persist(cc);
      }
    }

    long periodCount = em.createQuery(
      "select count(p) from PayrollPeriodEntity p where p.legalEntityId=:eid", Long.class
    ).setParameter("eid", legalEntityId).getSingleResult();
    if (periodCount == 0) {
      YearMonth ym = YearMonth.now(BERLIN);
      PayrollPeriodEntity period = new PayrollPeriodEntity();
      period.legalEntityId = legalEntityId;
      period.periodCode = ym.toString();
      period.periodStart = ym.atDay(1);
      period.periodEnd = ym.atEndOfMonth();
      period.paymentDueDate = ym.plusMonths(1).atDay(5);
      period.status = "OPEN";
      em.persist(period);
    }
    em.flush();
  }

  private void seedEarningType(
    String legalEntityId,
    String code,
    String nameVi,
    String nameDe,
    String frequency,
    String amount,
    String taxTreatment,
    String svTreatment,
    boolean countsMinWage
  ) {
    EarningTypeEntity et = new EarningTypeEntity();
    et.legalEntityId = legalEntityId;
    et.code = code;
    et.nameVi = nameVi;
    et.nameDe = nameDe;
    et.frequency = frequency;
    et.defaultAmountEur = new BigDecimal(amount);
    et.incomeTaxTreatment = taxTreatment;
    et.socialInsuranceTreatment = svTreatment;
    et.countsForMinWage = countsMinWage;
    et.active = true;
    em.persist(et);
  }

  public Map<String, Object> overview(String legalEntityId) {
    List<String> entityIds = requireScopedEntities(legalEntityId);
    for (String eid : entityIds) {
      ensureReferenceDefaults(eid);
    }
    Map<String, String> entityNames = entityNameMap();

    List<PayrollPeriodEntity> periods = entityIds.isEmpty() ? List.of() : em.createQuery(
      "select p from PayrollPeriodEntity p where p.legalEntityId in :eids order by p.periodStart desc, p.periodId desc",
      PayrollPeriodEntity.class
    ).setParameter("eids", entityIds).getResultList();

    List<PayrollRunEntity> runs = entityIds.isEmpty() ? List.of() : em.createQuery(
      "select r from PayrollRunEntity r join PayrollPeriodEntity p on p.periodId=r.periodId where coalesce(r.legalEntityId, p.legalEntityId) in :eids order by r.payrollRunId desc",
      PayrollRunEntity.class
    ).setParameter("eids", entityIds).getResultList();

    List<EarningTypeEntity> earningTypes = entityIds.isEmpty() ? List.of() : em.createQuery(
      "select e from EarningTypeEntity e where e.legalEntityId in :eids order by e.frequency asc, e.code asc",
      EarningTypeEntity.class
    ).setParameter("eids", entityIds).getResultList();

    List<CostCenterEntity> costCenters = entityIds.isEmpty() ? List.of() : em.createQuery(
      "select c from CostCenterEntity c where c.legalEntityId in :eids order by c.code asc",
      CostCenterEntity.class
    ).setParameter("eids", entityIds).getResultList();

    List<EmployeeEntity> scopedEmployees = entityIds.isEmpty() ? List.of() : em.createQuery(
      "select e from EmployeeEntity e where e.legalEntityId in :eids order by e.employeeCode asc",
      EmployeeEntity.class
    ).setParameter("eids", entityIds).getResultList();

    List<EmployeeOptionDto> employeeOptions = scopedEmployees.stream().map(emp -> {
      EmploymentContractEntity c = resolveContract(emp.employeeId, LocalDate.now(BERLIN));
      return new EmployeeOptionDto(
        emp.employeeId,
        emp.employeeCode,
        emp.displayName,
        emp.legalEntityId,
        c != null ? c.contractType : "UNLIMITED",
        c != null ? c.payType : "HOURLY"
      );
    }).toList();

    List<EmployeeEarningView> employeeEarnings = listEmployeeEarningsInternal(entityIds);
    Map<Long, PayrollPeriodEntity> periodMap = new LinkedHashMap<>();
    for (PayrollPeriodEntity p : periods) periodMap.put(p.periodId, p);

    return Map.of(
      "periods", periods.stream().map(p -> toPeriodDto(p, entityNames)).toList(),
      "runs", runs.stream().map(r -> toRunDto(r, periodMap.get(r.periodId), entityNames)).toList(),
      "earningTypes", earningTypes,
      "employeeEarnings", employeeEarnings,
      "costCenters", costCenters,
      "employees", employeeOptions
    );
  }

  public PeriodDto createPeriod(PeriodInput in) {
    access.require("payroll.write");
    if (in == null || in.legalEntityId() == null || in.legalEntityId().isBlank()) bad("Rechtseinheit ist erforderlich.");
    access.entity(in.legalEntityId());
    if (in.periodCode() == null || in.periodCode().isBlank()) bad("Abrechnungsperiode ist erforderlich.");
    if (in.periodStart() == null || in.periodEnd() == null || in.periodEnd().isBefore(in.periodStart())) {
      bad("Periodenende darf nicht vor Periodenbeginn liegen.");
    }
    String code = in.periodCode().trim();
    long dup = em.createQuery(
      "select count(p) from PayrollPeriodEntity p where p.legalEntityId=:eid and p.periodCode=:code", Long.class
    ).setParameter("eid", in.legalEntityId()).setParameter("code", code).getSingleResult();
    if (dup > 0) bad("Abrechnungsperiode existiert bereits.");

    PayrollPeriodEntity p = new PayrollPeriodEntity();
    p.legalEntityId = in.legalEntityId();
    p.periodCode = code;
    p.periodStart = in.periodStart();
    p.periodEnd = in.periodEnd();
    p.paymentDueDate = in.paymentDueDate() != null ? in.paymentDueDate() : in.periodEnd().plusDays(5);
    p.status = "OPEN";
    em.persist(p);
    em.flush();
    auth.audit(auth.current(), "PAYROLL_PERIOD_CREATED", p.periodId.toString(), null, p.periodCode);
    return toPeriodDto(p, entityNameMap());
  }

  public RunDetailDto createAndComputeRun(RunCreateInput in) {
    access.require("payroll.write");
    if (in == null || in.periodId() == null) bad("Abrechnungsperiode ist erforderlich.");
    PayrollPeriodEntity period = em.find(PayrollPeriodEntity.class, in.periodId());
    if (period == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Abrechnungsperiode nicht gefunden.");
    access.entity(period.legalEntityId);
    ensureReferenceDefaults(period.legalEntityId);

    String runType = (in.runType() == null || in.runType().isBlank()) ? "REGULAR" : in.runType().trim().toUpperCase(Locale.ROOT);
    if (!List.of("REGULAR", "RETRO").contains(runType)) bad("Ungültiger Lauf-Typ.");
    if ("LOCKED".equals(period.status) && !"RETRO".equals(runType)) {
      conflict("Abgeschlossene Periode erlaubt nur Nachberechnungsläufe.");
    }

    Integer maxNum = em.createQuery(
      "select coalesce(max(r.runNumber), 0) from PayrollRunEntity r where r.periodId=:pid", Integer.class
    ).setParameter("pid", period.periodId).getSingleResult();

    PayrollRunEntity run = new PayrollRunEntity();
    run.periodId = period.periodId;
    run.legalEntityId = period.legalEntityId;
    run.runNumber = (maxNum == null ? 0 : maxNum) + 1;
    run.runType = runType;
    run.status = "DRAFT";
    run.notes = in.notes();
    run.createdByUserId = access.actorId();
    em.persist(run);
    em.flush();

    return computeGrossRun(run.payrollRunId);
  }

  public RunDetailDto computeGrossRun(Long payrollRunId) {
    access.require("payroll.write");
    PayrollRunEntity run = em.find(PayrollRunEntity.class, payrollRunId);
    if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltlauf nicht gefunden.");
    PayrollPeriodEntity period = em.find(PayrollPeriodEntity.class, run.periodId);
    if (period == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Abrechnungsperiode nicht gefunden.");
    access.entity(period.legalEntityId);
    if (List.of("LOCKED", "EXPORTED", "APPROVED").contains(run.status)) {
      conflict("Entgeltlauf ist bereits gesperrt.");
    }

    ensureReferenceDefaults(period.legalEntityId);
    clearPreviousGrossRunData(run.payrollRunId);

    List<EmployeeEntity> scopedEmployees = em.createQuery(
      "select e from EmployeeEntity e where e.legalEntityId=:eid order by e.employeeCode asc", EmployeeEntity.class
    ).setParameter("eid", period.legalEntityId).getResultList();

    Map<String, CostCenterEntity> branchCostCenterMap = loadBranchCostCenterMap(period.legalEntityId);
    CostCenterEntity fallbackCostCenter = em.createQuery(
      "select c from CostCenterEntity c where c.legalEntityId=:eid and c.active=true order by c.costCenterId asc",
      CostCenterEntity.class
    ).setParameter("eid", period.legalEntityId).setMaxResults(1).getResultStream().findFirst().orElse(null);

    Map<Long, EarningTypeEntity> earningTypeMap = new LinkedHashMap<>();
    for (EarningTypeEntity et : em.createQuery(
      "select e from EarningTypeEntity e where e.legalEntityId=:eid", EarningTypeEntity.class
    ).setParameter("eid", period.legalEntityId).getResultList()) {
      earningTypeMap.put(et.earningTypeId, et);
    }

    BigDecimal minWageRate = employees.minimumWage(period.periodEnd);
    BigDecimal totalRunGross = ZERO;
    long daysInPeriod = ChronoUnit.DAYS.between(period.periodStart, period.periodEnd) + 1;

    for (EmployeeEntity emp : scopedEmployees) {
      if (emp.hireDate != null && emp.hireDate.isAfter(period.periodEnd)) continue;
      if (emp.terminationDate != null && emp.terminationDate.isBefore(period.periodStart)) continue;

      EmploymentContractEntity contract = resolveContractForPeriod(emp.employeeId, period.periodStart, period.periodEnd);
      if (contract == null) continue;
      WageRateEntity wage = resolveApprovedWageForPeriod(contract.contractId, period.periodStart, period.periodEnd);
      if (wage == null) continue;

      String primaryBranchId = resolvePrimaryBranchId(emp.employeeId, period.periodEnd, period.legalEntityId);
      Branch primaryBranch = primaryBranchId == null ? null : em.find(Branch.class, primaryBranchId);
      String primaryStateCode = (primaryBranch != null && primaryBranch.stateCode != null) ? primaryBranch.stateCode : "BW";

      PayrollEmployeeResultEntity result = new PayrollEmployeeResultEntity();
      result.payrollRunId = run.payrollRunId;
      result.employeeId = emp.employeeId;
      result.resultStatus = "GROSS_CALCULATED";
      em.persist(result);
      em.flush();

      List<PayrollItemEntity> createdItems = new ArrayList<>();
      BigDecimal qualifyingMinWageGross = ZERO;
      int totalWorkedMinutes = 0;
      int totalPaidAbsenceMinutes = 0;

      // Approved / locked timesheets inside [periodStart, periodEnd]
      List<AttendanceTimesheetEntity> timesheets = em.createQuery(
        """
        select t from AttendanceTimesheetEntity t
        where t.employeeId=:empId and t.workDate>=:start and t.workDate<=:end
          and t.status in ('APPROVED', 'LOCKED')
        order by t.workDate asc, t.timesheetId asc
        """, AttendanceTimesheetEntity.class
      )
        .setParameter("empId", emp.employeeId)
        .setParameter("start", period.periodStart)
        .setParameter("end", period.periodEnd)
        .getResultList();

      Map<String, Integer> workedMinutesByBranch = new LinkedHashMap<>();
      Set<LocalDate> workedDates = new HashSet<>();
      List<Long> timesheetIds = new ArrayList<>();
      for (AttendanceTimesheetEntity ts : timesheets) {
        int mins = ts.workedMinutes == null ? 0 : Math.max(0, ts.workedMinutes);
        totalWorkedMinutes += mins;
        String bId = ts.branchId != null ? ts.branchId : primaryBranchId;
        workedMinutesByBranch.merge(bId, mins, Integer::sum);
        if (ts.workDate != null && mins > 0) workedDates.add(ts.workDate);
        if (ts.timesheetId != null) timesheetIds.add(ts.timesheetId);
      }

      boolean isMonthly = "MONTHLY".equalsIgnoreCase(contract.payType);
      BigDecimal hourlyRefRate = deriveHourlyRate(contract, wage);

      // F09.01 Base Pay
      if (isMonthly) {
        BigDecimal fullMonthly = wage.grossMonthlyEur != null
          ? wage.grossMonthlyEur
          : money(hourlyRefRate.multiply(BigDecimal.valueOf(contract.standardWeeklyMinutes == null ? 2400 : contract.standardWeeklyMinutes))
              .multiply(new BigDecimal("4.333")).divide(SIXTY, 2, RoundingMode.HALF_UP));

        LocalDate effStart = maxDate(period.periodStart, maxDate(emp.hireDate, contract.startDate));
        LocalDate effEnd = minDate(period.periodEnd, minDate(emp.terminationDate, contract.endDate));
        long activeDays = Math.max(0, ChronoUnit.DAYS.between(effStart, effEnd) + 1);
        BigDecimal proration = activeDays >= daysInPeriod
          ? BigDecimal.ONE
          : BigDecimal.valueOf(activeDays).divide(BigDecimal.valueOf(daysInPeriod), 6, RoundingMode.HALF_UP);
        BigDecimal baseAmount = money(fullMonthly.multiply(proration));
        if (baseAmount.compareTo(BigDecimal.ZERO) > 0) {
          PayrollItemEntity base = buildItem(
            result.resultId, "BASE_MONTHLY", "BASE_PAY",
            activeDays >= daysInPeriod ? "Lương cơ bản theo hợp đồng tháng" : "Lương cơ bản tháng tính tỷ lệ ngày hiệu lực",
            proration.setScale(4, RoundingMode.HALF_UP), fullMonthly.setScale(4, RoundingMode.HALF_UP),
            baseAmount, "TAXABLE", "SV_SUBJECT", "CONTRACT:" + contract.contractId,
            primaryBranchId, resolveCostCenterId(primaryBranchId, branchCostCenterMap, fallbackCostCenter),
            null, ZERO, ZERO
          );
          em.persist(base);
          createdItems.add(base);
          qualifyingMinWageGross = qualifyingMinWageGross.add(baseAmount);
        }
      } else {
        BigDecimal rate = wage.grossHourlyEur != null ? wage.grossHourlyEur : hourlyRefRate;
        if (!workedMinutesByBranch.isEmpty()) {
          for (Map.Entry<String, Integer> entry : workedMinutesByBranch.entrySet()) {
            String branchKey = entry.getKey() != null ? entry.getKey() : primaryBranchId;
            BigDecimal hours = BigDecimal.valueOf(entry.getValue()).divide(SIXTY, 4, RoundingMode.HALF_UP);
            BigDecimal amount = money(hours.multiply(rate));
            if (amount.compareTo(BigDecimal.ZERO) <= 0) continue;
            PayrollItemEntity base = buildItem(
              result.resultId, "BASE_HOURLY", "BASE_PAY",
              "Lương cơ bản theo giờ công duyệt",
              hours, rate.setScale(4, RoundingMode.HALF_UP), amount,
              "TAXABLE", "SV_SUBJECT", "TIMESHEETS:" + period.periodCode,
              branchKey, resolveCostCenterId(branchKey, branchCostCenterMap, fallbackCostCenter),
              null, ZERO, ZERO
            );
            em.persist(base);
            createdItems.add(base);
            qualifyingMinWageGross = qualifyingMinWageGross.add(amount);
          }
        }
      }

      // F07 SFN Allowances linked to approved timesheets
      if (!timesheetIds.isEmpty()) {
        List<AllowanceCalculationEntity> sfnCalcs = em.createQuery(
          "select a from AllowanceCalculationEntity a where a.timesheetId in :tids", AllowanceCalculationEntity.class
        ).setParameter("tids", timesheetIds).getResultList();
        Map<Long, String> tsBranchMap = new HashMap<>();
        for (AttendanceTimesheetEntity ts : timesheets) tsBranchMap.put(ts.timesheetId, ts.branchId);

        Map<String, BigDecimal[]> sfnByBranch = new LinkedHashMap<>();
        for (AllowanceCalculationEntity ac : sfnCalcs) {
          if ("VOID".equalsIgnoreCase(ac.calculationStatus) || "CANCELLED".equalsIgnoreCase(ac.calculationStatus)) continue;
          BigDecimal paid = money(ac.paidAmountEur);
          if (paid.compareTo(BigDecimal.ZERO) <= 0) continue;
          String bId = tsBranchMap.getOrDefault(ac.timesheetId, primaryBranchId);
          BigDecimal[] agg = sfnByBranch.computeIfAbsent(bId, k -> new BigDecimal[] { ZERO, ZERO, ZERO });
          agg[0] = agg[0].add(paid);
          agg[1] = agg[1].add(money(ac.taxExemptAmountEur));
          agg[2] = agg[2].add(money(ac.socialInsuranceExemptAmountEur));
        }
        for (Map.Entry<String, BigDecimal[]> entry : sfnByBranch.entrySet()) {
          String bId = entry.getKey() != null ? entry.getKey() : primaryBranchId;
          BigDecimal paid = money(entry.getValue()[0]);
          BigDecimal taxEx = money(entry.getValue()[1]).min(paid);
          BigDecimal svEx = money(entry.getValue()[2]).min(paid);
          PayrollItemEntity sfn = buildItem(
            result.resultId, "SFN_ALLOWANCE", "ALLOWANCE",
            "Phụ cấp ca đêm, Chủ nhật & Ngày lễ",
            BigDecimal.ONE.setScale(4, RoundingMode.HALF_UP), paid.setScale(4, RoundingMode.HALF_UP), paid,
            taxEx.compareTo(paid) == 0 ? "TAX_EXEMPT" : "TAXABLE",
            svEx.compareTo(paid) == 0 ? "SV_EXEMPT" : "SV_SUBJECT",
            "ALLOWANCE:" + period.periodCode,
            bId, resolveCostCenterId(bId, branchCostCenterMap, fallbackCostCenter),
            null, taxEx, svEx
          );
          em.persist(sfn);
          createdItems.add(sfn);
        }
      }

      // F09.02 Recurring & One-Time Earnings
      List<EmployeeEarningEntity> empEarnings = em.createQuery(
        """
        select e from EmployeeEarningEntity e
        where e.employeeId=:empId and e.status='ACTIVE'
        order by e.employeeEarningId asc
        """, EmployeeEarningEntity.class
      ).setParameter("empId", emp.employeeId).getResultList();

      for (EmployeeEarningEntity ee : empEarnings) {
        EarningTypeEntity et = earningTypeMap.get(ee.earningTypeId);
        if (et == null || !Boolean.TRUE.equals(et.active)) continue;
        boolean matches;
        if ("ONE_TIME".equalsIgnoreCase(et.frequency)) {
          matches = Objects.equals(ee.targetPeriodId, period.periodId)
            || (ee.targetPeriodId == null && ee.validFrom != null && !ee.validFrom.isBefore(period.periodStart) && !ee.validFrom.isAfter(period.periodEnd));
        } else {
          matches = ee.validFrom != null && !ee.validFrom.isAfter(period.periodEnd)
            && (ee.validTo == null || !ee.validTo.isBefore(period.periodStart));
        }
        if (!matches) continue;

        BigDecimal amt = money(ee.amountEur);
        if (amt.compareTo(BigDecimal.ZERO) <= 0) continue;
        String bId = ee.branchId != null && !ee.branchId.isBlank() ? ee.branchId : primaryBranchId;
        BigDecimal taxEx = "TAX_EXEMPT".equalsIgnoreCase(et.incomeTaxTreatment) ? amt : ZERO;
        BigDecimal svEx = "SV_EXEMPT".equalsIgnoreCase(et.socialInsuranceTreatment) ? amt : ZERO;

        PayrollItemEntity earnItem = buildItem(
          result.resultId,
          et.code,
          "ONE_TIME".equalsIgnoreCase(et.frequency) ? "BONUS" : "EARNING",
          et.nameVi,
          BigDecimal.ONE.setScale(4, RoundingMode.HALF_UP),
          amt.setScale(4, RoundingMode.HALF_UP),
          amt,
          et.incomeTaxTreatment,
          et.socialInsuranceTreatment,
          "EARNING:" + ee.employeeEarningId,
          bId,
          resolveCostCenterId(bId, branchCostCenterMap, fallbackCostCenter),
          et.earningTypeId,
          taxEx,
          svEx
        );
        em.persist(earnItem);
        createdItems.add(earnItem);
        if (Boolean.TRUE.equals(et.countsForMinWage)) {
          qualifyingMinWageGross = qualifyingMinWageGross.add(amt);
        }
      }

      // F09.03 Paid Absence & Holiday Pay (with anti-double-pay deduplication)
      totalPaidAbsenceMinutes = computeAbsencePayForEmployee(
        run.payrollRunId,
        period,
        emp,
        contract,
        hourlyRefRate,
        isMonthly,
        primaryStateCode,
        workedDates,
        result.resultId,
        primaryBranchId,
        resolveCostCenterId(primaryBranchId, branchCostCenterMap, fallbackCostCenter),
        createdItems
      );
      for (PayrollItemEntity item : createdItems) {
        if ("PAID_ABSENCE".equals(item.itemType)) {
          qualifyingMinWageGross = qualifyingMinWageGross.add(money(item.amountEur));
        }
      }

      BigDecimal empGross = ZERO;
      for (PayrollItemEntity item : createdItems) {
        empGross = empGross.add(money(item.amountEur));
      }
      result.grossPayEur = money(empGross);
      result.netPayEur = result.grossPayEur; // before tax/SV calculation
      result.resultStatus = "GROSS_CALCULATED";

      if ("MINIJOB".equalsIgnoreCase(contract.contractType) && result.grossPayEur.compareTo(MINIJOB_LIMIT_EUR) > 0) {
        PayrollValidationEntity v = new PayrollValidationEntity();
        v.payrollRunId = run.payrollRunId;
        v.employeeId = emp.employeeId;
        v.phase = "GROSS";
        v.ruleCode = "MINIJOB_LIMIT_EXCEEDED";
        v.severity = "WARNING";
        v.overridable = true;
        v.messageVi = emp.displayName + " vượt trần Minijob (" + result.grossPayEur + " / " + MINIJOB_LIMIT_EUR + " EUR).";
        v.messageDe = emp.displayName + " überschreitet die Minijob-Grenze (" + result.grossPayEur + " / " + MINIJOB_LIMIT_EUR + " EUR).";
        v.status = "OPEN";
        em.persist(v);
      }

      // F09.04 Minimum Wage Check (MiLoG)
      int minWageMinutes = totalWorkedMinutes + totalPaidAbsenceMinutes;
      if (isMonthly) {
        int monthlyExpectedMinutes = Math.max(60, (int) Math.round((contract.standardWeeklyMinutes == null ? 2400 : contract.standardWeeklyMinutes) * 4.3333));
        minWageMinutes = Math.max(minWageMinutes, monthlyExpectedMinutes);
      }
      BigDecimal minWageHours = BigDecimal.valueOf(minWageMinutes).divide(SIXTY, 2, RoundingMode.HALF_UP);
      if (minWageHours.compareTo(BigDecimal.ZERO) > 0) {
        BigDecimal effectiveRate = qualifyingMinWageGross.divide(minWageHours, 4, RoundingMode.HALF_UP);
        BigDecimal expectedMinGross = money(minWageRate.multiply(minWageHours));
        BigDecimal shortfall = expectedMinGross.subtract(qualifyingMinWageGross).max(ZERO);
        String severity;
        String reviewStatus;
        if (effectiveRate.compareTo(minWageRate) < 0) {
          severity = "RISK";
          reviewStatus = "PENDING_REVIEW";
          PayrollValidationEntity mv = new PayrollValidationEntity();
          mv.payrollRunId = run.payrollRunId;
          mv.employeeId = emp.employeeId;
          mv.phase = "GROSS";
          mv.ruleCode = "MIN_WAGE_RISK";
          mv.severity = "WARNING";
          mv.overridable = true;
          mv.messageVi = emp.displayName + " có mức lương quy đổi " + effectiveRate.setScale(2, RoundingMode.HALF_UP) + " EUR/giờ thấp hơn mức tối thiểu " + minWageRate + " EUR/giờ.";
          mv.messageDe = emp.displayName + " liegt mit " + effectiveRate.setScale(2, RoundingMode.HALF_UP) + " EUR/Std unter dem Mindestlohn (" + minWageRate + " EUR/Std).";
          mv.status = "OPEN";
          em.persist(mv);
        } else if (effectiveRate.compareTo(minWageRate.add(new BigDecimal("0.30"))) < 0) {
          severity = "WARNING";
          reviewStatus = "PENDING_REVIEW";
        } else {
          severity = "OK";
          reviewStatus = "OK";
        }
        MinimumWageCheckEntity check = new MinimumWageCheckEntity();
        check.payrollRunId = run.payrollRunId;
        check.employeeId = emp.employeeId;
        check.periodCode = period.periodCode;
        check.statutoryMinWageEur = minWageRate;
        check.effectiveHourlyRateEur = effectiveRate;
        check.qualifyingGrossEur = money(qualifyingMinWageGross);
        check.totalHours = minWageHours;
        check.shortfallEur = money(shortfall);
        check.severity = severity;
        check.reviewStatus = reviewStatus;
        em.persist(check);
      }

      // F09.05 Cost Center & Branch Allocation
      allocateCostsForEmployee(
        run.payrollRunId,
        period.legalEntityId,
        emp.employeeId,
        primaryBranchId,
        workedMinutesByBranch,
        createdItems,
        branchCostCenterMap,
        fallbackCostCenter
      );

      totalRunGross = totalRunGross.add(result.grossPayEur);
    }

    run.totalGrossEur = money(totalRunGross);
    run.status = "GROSS_CALCULATED";
    em.flush();

    auth.audit(auth.current(), "GROSS_PAYROLL_CALCULATED", run.payrollRunId.toString(), null, period.periodCode + " · " + run.totalGrossEur + " EUR");
    return getRunDetail(run.payrollRunId);
  }

  private int computeAbsencePayForEmployee(
    Long payrollRunId,
    PayrollPeriodEntity period,
    EmployeeEntity emp,
    EmploymentContractEntity contract,
    BigDecimal hourlyRate,
    boolean isMonthly,
    String stateCode,
    Set<LocalDate> workedDates,
    Long resultId,
    String primaryBranchId,
    Long primaryCostCenterId,
    List<PayrollItemEntity> createdItems
  ) {
    int weeklyMin = contract.standardWeeklyMinutes == null || contract.standardWeeklyMinutes <= 0 ? 2400 : contract.standardWeeklyMinutes;
    int dailyMinutes = Math.max(60, (int) Math.round(weeklyMin / 5.0));
    Set<LocalDate> paidDates = new HashSet<>();
    BigDecimal totalPaidAbsenceEur = ZERO;
    int totalPaidMinutes = 0;

    // 1. Leave requests
    List<LeaveRequestEntity> leaves = em.createQuery(
      """
      select l from LeaveRequestEntity l
      where l.employeeId=:empId and l.status='APPROVED'
        and l.startDate<=:pEnd and l.endDate>=:pStart
      order by l.startDate asc
      """, LeaveRequestEntity.class
    ).setParameter("empId", emp.employeeId).setParameter("pEnd", period.periodEnd).setParameter("pStart", period.periodStart).getResultList();

    for (LeaveRequestEntity lr : leaves) {
      LeaveTypeEntity lt = em.find(LeaveTypeEntity.class, lr.leaveTypeId);
      boolean paidType = lt != null && "PAID".equalsIgnoreCase(lt.payTreatment);
      LocalDate s = maxDate(period.periodStart, lr.startDate);
      LocalDate e = minDate(period.periodEnd, lr.endDate);
      for (LocalDate d = s; !d.isAfter(e); d = d.plusDays(1)) {
        if (d.getDayOfWeek().getValue() > 5) continue;
        AbsencePayCalculationEntity ap = new AbsencePayCalculationEntity();
        ap.payrollRunId = payrollRunId;
        ap.employeeId = emp.employeeId;
        ap.sourceType = "LEAVE";
        ap.sourceRefId = lr.leaveRequestId;
        ap.absenceDate = d;
        ap.hourlyRateEur = hourlyRate.setScale(4, RoundingMode.HALF_UP);
        if (!paidType) {
          ap.paidMinutes = 0;
          ap.grossAmountEur = ZERO;
          ap.status = "UNPAID";
          ap.dedupReason = "Loại nghỉ không hưởng lương";
        } else if (workedDates.contains(d)) {
          ap.paidMinutes = 0;
          ap.grossAmountEur = ZERO;
          ap.status = "SKIPPED_WORKED_SAME_DAY";
          ap.dedupReason = "Đã chấm công làm việc thực tế cùng ngày — chống tính trùng";
        } else if (paidDates.contains(d)) {
          ap.paidMinutes = 0;
          ap.grossAmountEur = ZERO;
          ap.status = "SKIPPED_DUPLICATE_ABSENCE";
          ap.dedupReason = "Ngày này đã được tính trả lương vắng mặt";
        } else if (isMonthly) {
          ap.paidMinutes = (int) Math.round(dailyMinutes * leaveFractionMultiplier(lr.dayFraction));
          ap.grossAmountEur = ZERO;
          ap.status = "SKIPPED_INCLUDED_IN_MONTHLY";
          ap.dedupReason = "Hưởng nguyên lương cố định tháng — chống cộng trùng";
          paidDates.add(d);
        } else {
          int mins = (int) Math.round(dailyMinutes * leaveFractionMultiplier(lr.dayFraction));
          BigDecimal hrs = BigDecimal.valueOf(mins).divide(SIXTY, 4, RoundingMode.HALF_UP);
          BigDecimal amt = money(hrs.multiply(hourlyRate));
          ap.paidMinutes = mins;
          ap.grossAmountEur = amt;
          ap.status = "PAID";
          ap.dedupReason = "Nghỉ phép / nghỉ bù có hưởng lương";
          paidDates.add(d);
          totalPaidAbsenceEur = totalPaidAbsenceEur.add(amt);
          totalPaidMinutes += mins;
        }
        em.persist(ap);
      }
    }

    // 2. Verified Sickness (EntgFG)
    List<SicknessAbsenceEntity> sicknesses = em.createQuery(
      """
      select s from SicknessAbsenceEntity s
      where s.employeeId=:empId and s.verificationStatus='VERIFIED'
        and s.startDate<=:pEnd and (s.endDate is null or s.endDate>=:pStart)
      order by s.startDate asc
      """, SicknessAbsenceEntity.class
    ).setParameter("empId", emp.employeeId).setParameter("pEnd", period.periodEnd).setParameter("pStart", period.periodStart).getResultList();

    for (SicknessAbsenceEntity sa : sicknesses) {
      LocalDate s = maxDate(period.periodStart, sa.startDate);
      LocalDate e = minDate(period.periodEnd, sa.endDate == null ? period.periodEnd : sa.endDate);
      for (LocalDate d = s; !d.isAfter(e); d = d.plusDays(1)) {
        if (d.getDayOfWeek().getValue() > 5) continue;
        AbsencePayCalculationEntity ap = new AbsencePayCalculationEntity();
        ap.payrollRunId = payrollRunId;
        ap.employeeId = emp.employeeId;
        ap.sourceType = "SICKNESS";
        ap.sourceRefId = sa.absenceId;
        ap.absenceDate = d;
        ap.hourlyRateEur = hourlyRate.setScale(4, RoundingMode.HALF_UP);
        if (!Boolean.TRUE.equals(sa.isContinuedPayEligible) || (sa.grossPayImpactPercent != null && sa.grossPayImpactPercent.compareTo(BigDecimal.ZERO) <= 0)) {
          ap.paidMinutes = 0;
          ap.grossAmountEur = ZERO;
          ap.status = "UNPAID";
          ap.dedupReason = "Hết thời hạn 6 tuần hưởng lương ốm hoặc chưa đủ điều kiện";
        } else if (workedDates.contains(d)) {
          ap.paidMinutes = 0;
          ap.grossAmountEur = ZERO;
          ap.status = "SKIPPED_WORKED_SAME_DAY";
          ap.dedupReason = "Đã có công thực tế cùng ngày — chống tính trùng";
        } else if (paidDates.contains(d)) {
          ap.paidMinutes = 0;
          ap.grossAmountEur = ZERO;
          ap.status = "SKIPPED_DUPLICATE_ABSENCE";
          ap.dedupReason = "Ngày này đã được tính trả lương vắng mặt";
        } else if (isMonthly) {
          ap.paidMinutes = dailyMinutes;
          ap.grossAmountEur = ZERO;
          ap.status = "SKIPPED_INCLUDED_IN_MONTHLY";
          ap.dedupReason = "Hưởng nguyên lương cố định tháng — chống cộng trùng";
          paidDates.add(d);
        } else {
          BigDecimal pct = (sa.grossPayImpactPercent == null ? ONE_HUNDRED : sa.grossPayImpactPercent).divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP);
          BigDecimal hrs = BigDecimal.valueOf(dailyMinutes).divide(SIXTY, 4, RoundingMode.HALF_UP);
          BigDecimal amt = money(hrs.multiply(hourlyRate).multiply(pct));
          ap.paidMinutes = dailyMinutes;
          ap.grossAmountEur = amt;
          ap.status = "PAID";
          ap.dedupReason = "Tiếp tục trả lương khi nghỉ ốm hợp lệ";
          paidDates.add(d);
          totalPaidAbsenceEur = totalPaidAbsenceEur.add(amt);
          totalPaidMinutes += dailyMinutes;
        }
        em.persist(ap);
      }
    }

    // 3. Statutory Public Holidays (§ 2 EFZG)
    List<PublicHolidayEntity> holidays = em.createQuery(
      """
      select h from PublicHolidayEntity h
      where h.stateCode=:sc and h.isStatutory=true
        and h.holidayDate>=:pStart and h.holidayDate<=:pEnd
      order by h.holidayDate asc
      """, PublicHolidayEntity.class
    ).setParameter("sc", stateCode).setParameter("pStart", period.periodStart).setParameter("pEnd", period.periodEnd).getResultList();

    for (PublicHolidayEntity h : holidays) {
      LocalDate d = h.holidayDate;
      if (d.getDayOfWeek().getValue() > 5) continue;
      AbsencePayCalculationEntity ap = new AbsencePayCalculationEntity();
      ap.payrollRunId = payrollRunId;
      ap.employeeId = emp.employeeId;
      ap.sourceType = "PUBLIC_HOLIDAY";
      ap.sourceRefId = h.holidayId;
      ap.absenceDate = d;
      ap.hourlyRateEur = hourlyRate.setScale(4, RoundingMode.HALF_UP);
      if (workedDates.contains(d)) {
        ap.paidMinutes = 0;
        ap.grossAmountEur = ZERO;
        ap.status = "SKIPPED_WORKED_SAME_DAY";
        ap.dedupReason = "Đi làm vào ngày lễ " + h.holidayNameDe + " (đã tính công + phụ cấp SFN)";
      } else if (paidDates.contains(d)) {
        ap.paidMinutes = 0;
        ap.grossAmountEur = ZERO;
        ap.status = "SKIPPED_DUPLICATE_ABSENCE";
        ap.dedupReason = "Ngày lễ trùng với ngày nghỉ đã tính trả lương — không tính trùng";
      } else if (isMonthly) {
        ap.paidMinutes = dailyMinutes;
        ap.grossAmountEur = ZERO;
        ap.status = "SKIPPED_INCLUDED_IN_MONTHLY";
        ap.dedupReason = "Ngày lễ " + h.holidayNameDe + " đã bao gồm trong lương tháng cố định";
        paidDates.add(d);
      } else {
        BigDecimal hrs = BigDecimal.valueOf(dailyMinutes).divide(SIXTY, 4, RoundingMode.HALF_UP);
        BigDecimal amt = money(hrs.multiply(hourlyRate));
        ap.paidMinutes = dailyMinutes;
        ap.grossAmountEur = amt;
        ap.status = "PAID";
        ap.dedupReason = "Lương ngày lễ theo quy định (" + h.holidayNameDe + ")";
        paidDates.add(d);
        totalPaidAbsenceEur = totalPaidAbsenceEur.add(amt);
        totalPaidMinutes += dailyMinutes;
      }
      em.persist(ap);
    }

    if (totalPaidAbsenceEur.compareTo(BigDecimal.ZERO) > 0) {
      BigDecimal absenceHours = BigDecimal.valueOf(totalPaidMinutes).divide(SIXTY, 4, RoundingMode.HALF_UP);
      PayrollItemEntity absenceItem = buildItem(
        resultId,
        "PAID_ABSENCE_TOTAL",
        "PAID_ABSENCE",
        "Lương nghỉ phép, nghỉ ốm & ngày lễ (đã chống trùng công)",
        absenceHours,
        hourlyRate.setScale(4, RoundingMode.HALF_UP),
        money(totalPaidAbsenceEur),
        "TAXABLE",
        "SV_SUBJECT",
        "ABSENCE_PAY:" + period.periodCode,
        primaryBranchId,
        primaryCostCenterId,
        null,
        ZERO,
        ZERO
      );
      em.persist(absenceItem);
      createdItems.add(absenceItem);
    }
    return totalPaidMinutes;
  }

  private void allocateCostsForEmployee(
    Long payrollRunId,
    String legalEntityId,
    Long employeeId,
    String primaryBranchId,
    Map<String, Integer> workedMinutesByBranch,
    List<PayrollItemEntity> items,
    Map<String, CostCenterEntity> branchCostCenterMap,
    CostCenterEntity fallbackCostCenter
  ) {
    if (items.isEmpty()) return;
    Map<String, PayrollCostAllocationEntity> allocMap = new LinkedHashMap<>();

    // Record worked hours per actual work branch
    for (Map.Entry<String, Integer> entry : workedMinutesByBranch.entrySet()) {
      String bId = entry.getKey() != null ? entry.getKey() : primaryBranchId;
      PayrollCostAllocationEntity alloc = getOrCreateAllocation(
        allocMap, payrollRunId, employeeId, legalEntityId, bId, branchCostCenterMap, fallbackCostCenter
      );
      alloc.workedHours = alloc.workedHours.add(BigDecimal.valueOf(entry.getValue()).divide(SIXTY, 2, RoundingMode.HALF_UP));
    }

    for (PayrollItemEntity item : items) {
      String bId = item.branchId != null ? item.branchId : primaryBranchId;
      PayrollCostAllocationEntity alloc = getOrCreateAllocation(
        allocMap, payrollRunId, employeeId, legalEntityId, bId, branchCostCenterMap, fallbackCostCenter
      );
      if (item.costCenterId != null && alloc.costCenterId == null) {
        alloc.costCenterId = item.costCenterId;
      }
      BigDecimal amt = money(item.amountEur);
      switch (item.itemType) {
        case "BASE_PAY" -> alloc.baseGrossEur = alloc.baseGrossEur.add(amt);
        case "PAID_ABSENCE" -> alloc.absencePayEur = alloc.absencePayEur.add(amt);
        case "ALLOWANCE" -> alloc.allowancesEur = alloc.allowancesEur.add(amt);
        default -> alloc.otherEarningsEur = alloc.otherEarningsEur.add(amt);
      }
      alloc.totalGrossEur = alloc.totalGrossEur.add(amt);
    }

    for (PayrollCostAllocationEntity alloc : allocMap.values()) {
      alloc.baseGrossEur = money(alloc.baseGrossEur);
      alloc.absencePayEur = money(alloc.absencePayEur);
      alloc.allowancesEur = money(alloc.allowancesEur);
      alloc.otherEarningsEur = money(alloc.otherEarningsEur);
      alloc.totalGrossEur = money(alloc.totalGrossEur);
      em.persist(alloc);
    }
  }

  private PayrollCostAllocationEntity getOrCreateAllocation(
    Map<String, PayrollCostAllocationEntity> map,
    Long payrollRunId,
    Long employeeId,
    String legalEntityId,
    String branchId,
    Map<String, CostCenterEntity> branchCostCenterMap,
    CostCenterEntity fallbackCostCenter
  ) {
    String key = branchId != null ? branchId : "UNASSIGNED";
    return map.computeIfAbsent(key, k -> {
      PayrollCostAllocationEntity a = new PayrollCostAllocationEntity();
      a.payrollRunId = payrollRunId;
      a.employeeId = employeeId;
      a.legalEntityId = legalEntityId;
      a.actualBranchId = key;
      a.costCenterId = resolveCostCenterId(branchId, branchCostCenterMap, fallbackCostCenter);
      return a;
    });
  }

  public RunDetailDto getRunDetail(Long payrollRunId) {
    access.require("payroll.read");
    PayrollRunEntity run = em.find(PayrollRunEntity.class, payrollRunId);
    if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltlauf nicht gefunden.");
    PayrollPeriodEntity period = em.find(PayrollPeriodEntity.class, run.periodId);
    if (period == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Abrechnungsperiode nicht gefunden.");
    access.entity(period.legalEntityId);

    Map<String, String> entityNames = entityNameMap();
    Map<String, String> branchNames = branchNameMap();
    Map<Long, CostCenterEntity> ccMap = costCenterMap();

    List<PayrollEmployeeResultEntity> results = em.createQuery(
      "select r from PayrollEmployeeResultEntity r where r.payrollRunId=:rid order by r.resultId asc",
      PayrollEmployeeResultEntity.class
    ).setParameter("rid", payrollRunId).getResultList();

    List<Long> resultIds = results.stream().map(r -> r.resultId).toList();
    Map<Long, List<PayrollItemDto>> itemsByResult = new LinkedHashMap<>();
    if (!resultIds.isEmpty()) {
      List<PayrollItemEntity> items = em.createQuery(
        "select i from PayrollItemEntity i where i.resultId in :rids order by i.itemId asc", PayrollItemEntity.class
      ).setParameter("rids", resultIds).getResultList();
      Map<Long, Long> resultToEmployee = new HashMap<>();
      for (PayrollEmployeeResultEntity r : results) resultToEmployee.put(r.resultId, r.employeeId);
      for (PayrollItemEntity i : items) {
        CostCenterEntity cc = i.costCenterId == null ? null : ccMap.get(i.costCenterId);
        PayrollItemDto dto = new PayrollItemDto(
          i.itemId, i.resultId, resultToEmployee.get(i.resultId),
          i.itemCode, i.itemType, i.description, i.quantity, i.rateEur, i.amountEur,
          i.incomeTaxTreatment, i.socialInsuranceTreatment, i.sourceReference,
          i.branchId, branchNames.getOrDefault(i.branchId, i.branchId),
          i.costCenterId, cc != null ? cc.code : null,
          i.taxExemptAmountEur, i.svExemptAmountEur
        );
        itemsByResult.computeIfAbsent(i.resultId, k -> new ArrayList<>()).add(dto);
      }
    }

    Map<Long, EmployeeEntity> empMap = employeeMap();
    List<EmployeeResultDto> resultDtos = results.stream().map(r -> {
      EmployeeEntity emp = empMap.get(r.employeeId);
      EmploymentContractEntity c = resolveContractForPeriod(r.employeeId, period.periodStart, period.periodEnd);
      List<PayrollItemDto> empItems = itemsByResult.getOrDefault(r.resultId, List.of());
      BigDecimal base = sumItemType(empItems, "BASE_PAY");
      BigDecimal abs = sumItemType(empItems, "PAID_ABSENCE");
      BigDecimal allw = sumItemType(empItems, "ALLOWANCE");
      BigDecimal earn = sumItemType(empItems, "EARNING").add(sumItemType(empItems, "BONUS"));
      return new EmployeeResultDto(
        r.resultId, r.payrollRunId, r.employeeId,
        emp != null ? emp.employeeCode : "#" + r.employeeId,
        emp != null ? emp.displayName : "#" + r.employeeId,
        c != null ? c.contractType : "UNLIMITED",
        c != null ? c.payType : "HOURLY",
        r.grossPayEur, base, abs, allw, earn,
        r.incomeTaxEur, r.netPayEur, r.resultStatus, empItems
      );
    }).toList();

    List<AbsencePayDto> absenceDtos = em.createQuery(
      "select a from AbsencePayCalculationEntity a where a.payrollRunId=:rid order by a.employeeId asc, a.absenceDate asc",
      AbsencePayCalculationEntity.class
    ).setParameter("rid", payrollRunId).getResultList().stream().map(a -> {
      EmployeeEntity emp = empMap.get(a.employeeId);
      return new AbsencePayDto(
        a.calcId, a.payrollRunId, a.employeeId,
        emp != null ? emp.employeeCode : "#" + a.employeeId,
        emp != null ? emp.displayName : "#" + a.employeeId,
        a.sourceType, a.sourceRefId, a.absenceDate, a.paidMinutes, a.hourlyRateEur,
        a.grossAmountEur, a.dedupReason, a.status
      );
    }).toList();

    List<MinWageCheckDto> minWageDtos = em.createQuery(
      "select m from MinimumWageCheckEntity m where m.payrollRunId=:rid order by m.severity desc, m.checkId asc",
      MinimumWageCheckEntity.class
    ).setParameter("rid", payrollRunId).getResultList().stream().map(m -> {
      EmployeeEntity emp = empMap.get(m.employeeId);
      return new MinWageCheckDto(
        m.checkId, m.payrollRunId, m.employeeId,
        emp != null ? emp.employeeCode : "#" + m.employeeId,
        emp != null ? emp.displayName : "#" + m.employeeId,
        m.periodCode, m.statutoryMinWageEur, m.effectiveHourlyRateEur,
        m.qualifyingGrossEur, m.totalHours, m.shortfallEur,
        m.severity, m.reviewStatus, m.resolutionNotes, m.reviewedByUserId, m.reviewedAtUtc
      );
    }).toList();

    ReconciliationReportDto reconciliation = buildReconciliation(run, period, entityNames, branchNames, ccMap, empMap);

    return new RunDetailDto(
      toRunDto(run, period, entityNames),
      toPeriodDto(period, entityNames),
      resultDtos,
      absenceDtos,
      minWageDtos,
      reconciliation
    );
  }

  public ReconciliationReportDto getReconciliation(Long payrollRunId) {
    access.require("payroll.read");
    PayrollRunEntity run = em.find(PayrollRunEntity.class, payrollRunId);
    if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltlauf nicht gefunden.");
    PayrollPeriodEntity period = em.find(PayrollPeriodEntity.class, run.periodId);
    if (period == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Abrechnungsperiode nicht gefunden.");
    access.entity(period.legalEntityId);
    return buildReconciliation(run, period, entityNameMap(), branchNameMap(), costCenterMap(), employeeMap());
  }

  /** Creates a configurable earning type under a legal entity. */
  public EarningTypeEntity createEarningType(EarningTypeInput in) {
    access.require("payroll.write");
    if (in == null || in.legalEntityId() == null || in.legalEntityId().isBlank()) bad("Rechtseinheit ist erforderlich.");
    access.entity(in.legalEntityId());
    EarningTypeEntity et = new EarningTypeEntity();
    et.legalEntityId = in.legalEntityId();
    applyEarningTypeFields(et, in, null);
    em.persist(et);
    em.flush();
    auth.audit(auth.current(), "EARNING_TYPE_CREATED", et.earningTypeId.toString(), null, et.code);
    return et;
  }

  /** Updates metadata and tax/insurance rules of an earning type. */
  public EarningTypeEntity updateEarningType(Long earningTypeId, EarningTypeInput in) {
    access.require("payroll.write");
    EarningTypeEntity et = em.find(EarningTypeEntity.class, earningTypeId);
    if (et == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy loại thu nhập.");
    access.entity(et.legalEntityId);
    if (in == null) bad("Dữ liệu loại thu nhập không hợp lệ.");
    applyEarningTypeFields(et, in, earningTypeId);
    em.flush();
    auth.audit(auth.current(), "EARNING_TYPE_UPDATED", earningTypeId.toString(), null, et.code);
    return et;
  }

  /** Safely deletes an earning type when unused by employee earnings or payroll runs. */
  public void deleteEarningType(Long earningTypeId) {
    access.require("payroll.write");
    EarningTypeEntity et = em.find(EarningTypeEntity.class, earningTypeId);
    if (et == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy loại thu nhập.");
    access.entity(et.legalEntityId);
    long empRefs = em.createQuery(
      "select count(e) from EmployeeEarningEntity e where e.earningTypeId=:eid", Long.class
    ).setParameter("eid", earningTypeId).getSingleResult();
    long itemRefs = em.createQuery(
      "select count(i) from PayrollItemEntity i where i.earningTypeId=:eid", Long.class
    ).setParameter("eid", earningTypeId).getSingleResult();
    if (empRefs + itemRefs > 0) {
      conflict("Không thể xóa loại thu nhập này vì đã được gán cho nhân viên hoặc phát sinh trong bảng lương.");
    }
    em.remove(et);
    em.flush();
    auth.audit(auth.current(), "EARNING_TYPE_DELETED", earningTypeId.toString(), null, et.code);
  }

  private void applyEarningTypeFields(EarningTypeEntity et, EarningTypeInput in, Long excludeId) {
    if (in.code() == null || in.code().isBlank()) bad("Vergütungscode ist erforderlich.");
    if (in.nameVi() == null || in.nameVi().isBlank()) bad("Bezeichnung ist erforderlich.");
    String code = in.code().trim().toUpperCase(Locale.ROOT);
    long dup = em.createQuery(
      "select count(e) from EarningTypeEntity e where e.legalEntityId=:eid and upper(e.code)=:code and (:excl is null or e.earningTypeId<>:excl)",
      Long.class
    )
      .setParameter("eid", et.legalEntityId)
      .setParameter("code", code)
      .setParameter("excl", excludeId)
      .getSingleResult();
    if (dup > 0) bad("Vergütungscode existiert bereits.");

    et.code = code;
    et.nameVi = in.nameVi().trim();
    et.nameDe = in.nameDe() != null && !in.nameDe().isBlank() ? in.nameDe().trim() : in.nameVi().trim();
    et.frequency = List.of("RECURRING", "ONE_TIME").contains(in.frequency()) ? in.frequency() : "RECURRING";
    et.defaultAmountEur = money(in.defaultAmountEur());
    et.incomeTaxTreatment = validateTaxTreatment(in.incomeTaxTreatment());
    et.socialInsuranceTreatment = validateSvTreatment(in.socialInsuranceTreatment());
    et.countsForMinWage = in.countsForMinWage() == null || in.countsForMinWage();
    et.active = in.active() == null || in.active();
  }

  public EmployeeEarningView createEmployeeEarning(EmployeeEarningInput in) {
    access.require("payroll.write");
    if (in == null || in.employeeId() == null || in.earningTypeId() == null) bad("Mitarbeitender und Vergütungsart sind erforderlich.");
    access.requireManagedEmployee(in.employeeId());
    EmployeeEntity emp = em.find(EmployeeEntity.class, in.employeeId());
    EarningTypeEntity et = em.find(EarningTypeEntity.class, in.earningTypeId());
    if (emp == null || et == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Datensatz nicht gefunden.");
    if (!Objects.equals(emp.legalEntityId, et.legalEntityId)) bad("Vergütungsart gehört zu einer anderen Rechtseinheit.");
    if (in.amountEur() == null || in.amountEur().compareTo(BigDecimal.ZERO) <= 0) bad("Betrag muss größer als 0 sein.");
    if (in.validFrom() == null) bad("Gültigkeitsdatum ist erforderlich.");
    if (in.validTo() != null && in.validTo().isBefore(in.validFrom())) bad("Enddatum darf nicht vor Startdatum liegen.");

    EmployeeEarningEntity ee = new EmployeeEarningEntity();
    ee.employeeId = emp.employeeId;
    ee.earningTypeId = et.earningTypeId;
    ee.amountEur = money(in.amountEur());
    ee.validFrom = in.validFrom();
    ee.validTo = in.validTo();
    ee.targetPeriodId = in.targetPeriodId();
    ee.branchId = in.branchId();
    ee.notes = in.notes();
    ee.status = "ACTIVE";
    ee.createdByUserId = access.actorId();
    em.persist(ee);
    em.flush();
    auth.audit(auth.current(), "EMPLOYEE_EARNING_ADDED", ee.employeeEarningId.toString(), ee.branchId, emp.displayName + " · " + et.code);
    return toEmployeeEarningView(ee, emp, et);
  }

  public void cancelEmployeeEarning(Long id) {
    access.require("payroll.write");
    EmployeeEarningEntity ee = em.find(EmployeeEarningEntity.class, id);
    if (ee == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Datensatz nicht gefunden.");
    access.requireManagedEmployee(ee.employeeId);
    ee.status = "CANCELLED";
    em.flush();
    auth.audit(auth.current(), "EMPLOYEE_EARNING_CANCELLED", id.toString(), ee.branchId, "");
  }

  public MinWageCheckDto reviewMinWageCheck(Long checkId, MinWageReviewInput in) {
    access.require("payroll.write");
    MinimumWageCheckEntity check = em.find(MinimumWageCheckEntity.class, checkId);
    if (check == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mindestlohnprüfung nicht gefunden.");
    PayrollRunEntity run = em.find(PayrollRunEntity.class, check.payrollRunId);
    if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltlauf nicht gefunden.");
    access.entity(run.legalEntityId);
    if (List.of("LOCKED", "EXPORTED", "APPROVED").contains(run.status)) {
      conflict("Entgeltlauf ist bereits gesperrt.");
    }

    String nextStatus = in != null && in.status() != null ? in.status().trim().toUpperCase(Locale.ROOT) : "RESOLVED";
    if (!List.of("RESOLVED", "ACKNOWLEDGED").contains(nextStatus)) bad("Ungültiger Prüfstatus.");
    check.reviewStatus = nextStatus;
    check.resolutionNotes = in != null ? in.notes() : null;
    check.reviewedByUserId = access.actorId();
    check.reviewedAtUtc = Instant.now();

    // Mark corresponding GROSS MIN_WAGE_RISK validation resolved if RESOLVED
    if ("RESOLVED".equals(nextStatus)) {
      em.createQuery(
        """
        update PayrollValidationEntity v set v.status='RESOLVED', v.overrideReason=:notes,
          v.overriddenByUserId=:actor, v.overriddenAtUtc=:now
        where v.payrollRunId=:rid and v.employeeId=:eid and v.ruleCode='MIN_WAGE_RISK' and v.status='OPEN'
        """
      )
        .setParameter("notes", in != null ? in.notes() : "Mindestlohnprüfung geklärt")
        .setParameter("actor", access.actorId())
        .setParameter("now", Instant.now())
        .setParameter("rid", check.payrollRunId)
        .setParameter("eid", check.employeeId)
        .executeUpdate();
    }
    em.flush();

    EmployeeEntity emp = em.find(EmployeeEntity.class, check.employeeId);
    auth.audit(auth.current(), "MIN_WAGE_REVIEWED", checkId.toString(), null, nextStatus);
    return new MinWageCheckDto(
      check.checkId, check.payrollRunId, check.employeeId,
      emp != null ? emp.employeeCode : "#" + check.employeeId,
      emp != null ? emp.displayName : "#" + check.employeeId,
      check.periodCode, check.statutoryMinWageEur, check.effectiveHourlyRateEur,
      check.qualifyingGrossEur, check.totalHours, check.shortfallEur,
      check.severity, check.reviewStatus, check.resolutionNotes, check.reviewedByUserId, check.reviewedAtUtc
    );
  }

  /** Creates a cost center under a legal entity. */
  public CostCenterEntity createCostCenter(CostCenterInput in) {
    access.require("payroll.write");
    if (in == null || in.legalEntityId() == null || in.legalEntityId().isBlank()) bad("Rechtseinheit ist erforderlich.");
    access.entity(in.legalEntityId());
    CostCenterEntity cc = new CostCenterEntity();
    cc.legalEntityId = in.legalEntityId();
    applyCostCenterFields(cc, in, null);
    em.persist(cc);
    em.flush();
    auth.audit(auth.current(), "COST_CENTER_CREATED", cc.costCenterId.toString(), cc.branchId, cc.code);
    return cc;
  }

  /** Updates cost center details and active status. */
  public CostCenterEntity updateCostCenter(Long costCenterId, CostCenterInput in) {
    access.require("payroll.write");
    CostCenterEntity cc = em.find(CostCenterEntity.class, costCenterId);
    if (cc == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy trung tâm chi phí.");
    access.entity(cc.legalEntityId);
    if (in == null) bad("Dữ liệu trung tâm chi phí không hợp lệ.");
    applyCostCenterFields(cc, in, costCenterId);
    em.flush();
    auth.audit(auth.current(), "COST_CENTER_UPDATED", costCenterId.toString(), cc.branchId, cc.code);
    return cc;
  }

  /** Safely deletes a cost center when unused in payroll items, allocations, or SV records. */
  public void deleteCostCenter(Long costCenterId) {
    access.require("payroll.write");
    CostCenterEntity cc = em.find(CostCenterEntity.class, costCenterId);
    if (cc == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy trung tâm chi phí.");
    access.entity(cc.legalEntityId);
    long itemRefs = em.createQuery(
      "select count(i) from PayrollItemEntity i where i.costCenterId=:cid", Long.class
    ).setParameter("cid", costCenterId).getSingleResult();
    long allocRefs = em.createQuery(
      "select count(a) from PayrollCostAllocationEntity a where a.costCenterId=:cid", Long.class
    ).setParameter("cid", costCenterId).getSingleResult();
    long empContribRefs = em.createQuery(
      "select count(e) from EmployerContributionDetailEntity e where e.accountingCostCenterId=:cid", Long.class
    ).setParameter("cid", costCenterId).getSingleResult();
    if (itemRefs + allocRefs + empContribRefs > 0) {
      conflict("Không thể xóa trung tâm chi phí này vì đã có dữ liệu tính lương hoặc phân bổ chi phí tham chiếu.");
    }
    em.remove(cc);
    em.flush();
    auth.audit(auth.current(), "COST_CENTER_DELETED", costCenterId.toString(), cc.branchId, cc.code);
  }

  private void applyCostCenterFields(CostCenterEntity cc, CostCenterInput in, Long excludeId) {
    if (in.code() == null || in.code().isBlank()) bad("Kostenstellencode ist erforderlich.");
    if (in.nameVi() == null || in.nameVi().isBlank()) bad("Bezeichnung ist erforderlich.");
    String code = in.code().trim().toUpperCase(Locale.ROOT);
    long dup = em.createQuery(
      "select count(c) from CostCenterEntity c where c.legalEntityId=:eid and upper(c.code)=:code and (:excl is null or c.costCenterId<>:excl)",
      Long.class
    )
      .setParameter("eid", cc.legalEntityId)
      .setParameter("code", code)
      .setParameter("excl", excludeId)
      .getSingleResult();
    if (dup > 0) bad("Kostenstellencode existiert bereits.");

    cc.branchId = (in.branchId() != null && !in.branchId().isBlank()) ? in.branchId() : null;
    cc.code = code;
    cc.nameVi = in.nameVi().trim();
    cc.nameDe = in.nameDe() != null && !in.nameDe().isBlank() ? in.nameDe().trim() : in.nameVi().trim();
    cc.departmentCode = in.departmentCode();
    cc.active = in.active() == null || in.active();
  }

  public RunDto lockRun(Long payrollRunId) {
    access.require("payroll.write");
    PayrollRunEntity run = em.find(PayrollRunEntity.class, payrollRunId);
    if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltlauf nicht gefunden.");
    PayrollPeriodEntity period = em.find(PayrollPeriodEntity.class, run.periodId);
    if (period == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Abrechnungsperiode nicht gefunden.");
    access.entity(period.legalEntityId);

    if (run.status == null || run.status.startsWith("DRAFT")) conflict("Brutto-Entgeltlauf wurde noch nicht berechnet.");
    long taxRunCount = em.createQuery(
      "select count(t) from TaxCalculationRunEntity t where t.payrollRunId=:rid", Long.class
    ).setParameter("rid", payrollRunId).getSingleResult();
    if (taxRunCount == 0) conflict("Steuerberechnung nach PAP liegt für diesen Entgeltlauf noch nicht vor.");

    long openBlockers = em.createQuery(
      "select count(v) from PayrollValidationEntity v where v.payrollRunId=:rid and v.severity='BLOCKER' and v.status='OPEN'",
      Long.class
    ).setParameter("rid", payrollRunId).getSingleResult();
    if (openBlockers > 0) conflict("Entgeltlauf kann nicht gesperrt werden: Es bestehen noch offene Steuer- oder Datenblocker.");

    run.status = "LOCKED";
    run.lockedAtUtc = Instant.now();
    period.status = "LOCKED";
    em.flush();
    auth.audit(auth.current(), "PAYROLL_RUN_LOCKED", run.payrollRunId.toString(), null, period.periodCode);
    return toRunDto(run, period, entityNameMap());
  }

  public List<MyPayslipRowDto> myPayslips() {
    Long selfEmpId = access.selfEmployee();
    if (selfEmpId == null) return List.of();
    List<PayrollEmployeeResultEntity> results = em.createQuery(
      "select r from PayrollEmployeeResultEntity r where r.employeeId=:eid order by r.payrollRunId desc",
      PayrollEmployeeResultEntity.class
    ).setParameter("eid", selfEmpId).getResultList();
    if (results.isEmpty()) return List.of();

    Map<String, String> branchNames = branchNameMap();
    Map<Long, CostCenterEntity> ccMap = costCenterMap();
    List<MyPayslipRowDto> out = new ArrayList<>();
    for (PayrollEmployeeResultEntity r : results) {
      PayrollRunEntity run = em.find(PayrollRunEntity.class, r.payrollRunId);
      if (run == null) continue;
      PayrollPeriodEntity period = em.find(PayrollPeriodEntity.class, run.periodId);
      if (period == null) continue;
      List<PayrollItemDto> items = em.createQuery(
        "select i from PayrollItemEntity i where i.resultId=:rid order by i.itemId asc", PayrollItemEntity.class
      ).setParameter("rid", r.resultId).getResultList().stream().map(i -> {
        CostCenterEntity cc = i.costCenterId == null ? null : ccMap.get(i.costCenterId);
        return new PayrollItemDto(
          i.itemId, i.resultId, r.employeeId, i.itemCode, i.itemType, i.description,
          i.quantity, i.rateEur, i.amountEur, i.incomeTaxTreatment, i.socialInsuranceTreatment,
          i.sourceReference, i.branchId, branchNames.getOrDefault(i.branchId, i.branchId),
          i.costCenterId, cc != null ? cc.code : null, i.taxExemptAmountEur, i.svExemptAmountEur
        );
      }).toList();
      out.add(new MyPayslipRowDto(
        run.payrollRunId, period.periodCode, period.periodStart, period.periodEnd,
        run.status, r.grossPayEur, r.incomeTaxEur, r.netPayEur, r.resultStatus, items
      ));
    }
    return out;
  }

  private void clearPreviousGrossRunData(Long payrollRunId) {
    List<Long> oldResultIds = em.createQuery(
      "select r.resultId from PayrollEmployeeResultEntity r where r.payrollRunId=:rid", Long.class
    ).setParameter("rid", payrollRunId).getResultList();
    if (!oldResultIds.isEmpty()) {
      em.createQuery("delete from PayrollItemEntity i where i.resultId in :rids").setParameter("rids", oldResultIds).executeUpdate();
    }
    em.createQuery("delete from PayrollEmployeeResultEntity r where r.payrollRunId=:rid").setParameter("rid", payrollRunId).executeUpdate();
    em.createQuery("delete from AbsencePayCalculationEntity a where a.payrollRunId=:rid").setParameter("rid", payrollRunId).executeUpdate();
    em.createQuery("delete from MinimumWageCheckEntity m where m.payrollRunId=:rid").setParameter("rid", payrollRunId).executeUpdate();
    em.createQuery("delete from PayrollCostAllocationEntity c where c.payrollRunId=:rid").setParameter("rid", payrollRunId).executeUpdate();
    em.createQuery("delete from PayrollValidationEntity v where v.payrollRunId=:rid and v.phase='GROSS'").setParameter("rid", payrollRunId).executeUpdate();
    em.flush();
  }

  private ReconciliationReportDto buildReconciliation(
    PayrollRunEntity run,
    PayrollPeriodEntity period,
    Map<String, String> entityNames,
    Map<String, String> branchNames,
    Map<Long, CostCenterEntity> ccMap,
    Map<Long, EmployeeEntity> empMap
  ) {
    BigDecimal resultsTotal = em.createQuery(
      "select coalesce(sum(r.grossPayEur), 0) from PayrollEmployeeResultEntity r where r.payrollRunId=:rid",
      BigDecimal.class
    ).setParameter("rid", run.payrollRunId).getSingleResult();
    resultsTotal = money(resultsTotal);

    List<PayrollCostAllocationEntity> allocs = em.createQuery(
      "select a from PayrollCostAllocationEntity a where a.payrollRunId=:rid order by a.actualBranchId asc, a.employeeId asc",
      PayrollCostAllocationEntity.class
    ).setParameter("rid", run.payrollRunId).getResultList();

    BigDecimal allocatedTotal = ZERO;
    List<CostAllocationDto> rows = new ArrayList<>();
    record SumKey(Long costCenterId, String branchId) {}
    Map<SumKey, BigDecimal[]> summarySums = new LinkedHashMap<>();
    Map<SumKey, Set<Long>> summaryEmps = new LinkedHashMap<>();

    for (PayrollCostAllocationEntity a : allocs) {
      EmployeeEntity emp = empMap.get(a.employeeId);
      CostCenterEntity cc = a.costCenterId == null ? null : ccMap.get(a.costCenterId);
      String ccCode = cc != null ? cc.code : "CHUNG";
      String ccName = cc != null ? cc.nameVi : branchNames.getOrDefault(a.actualBranchId, a.actualBranchId);
      rows.add(new CostAllocationDto(
        a.allocationId, a.payrollRunId, a.employeeId,
        emp != null ? emp.employeeCode : "#" + a.employeeId,
        emp != null ? emp.displayName : "#" + a.employeeId,
        a.costCenterId, ccCode, ccName,
        a.legalEntityId, entityNames.getOrDefault(a.legalEntityId, a.legalEntityId),
        a.actualBranchId, branchNames.getOrDefault(a.actualBranchId, a.actualBranchId),
        a.workedHours, a.baseGrossEur, a.absencePayEur, a.allowancesEur, a.otherEarningsEur, a.totalGrossEur
      ));
      allocatedTotal = allocatedTotal.add(money(a.totalGrossEur));
      SumKey sk = new SumKey(a.costCenterId, a.actualBranchId);
      BigDecimal[] sums = summarySums.computeIfAbsent(sk, k -> new BigDecimal[] { ZERO, ZERO, ZERO, ZERO, ZERO, ZERO });
      sums[0] = sums[0].add(a.workedHours);
      sums[1] = sums[1].add(a.baseGrossEur);
      sums[2] = sums[2].add(a.absencePayEur);
      sums[3] = sums[3].add(a.allowancesEur);
      sums[4] = sums[4].add(a.otherEarningsEur);
      sums[5] = sums[5].add(a.totalGrossEur);
      summaryEmps.computeIfAbsent(sk, k -> new HashSet<>()).add(a.employeeId);
    }

    List<CostCenterSummaryDto> summaries = new ArrayList<>();
    for (Map.Entry<SumKey, BigDecimal[]> entry : summarySums.entrySet()) {
      SumKey sk = entry.getKey();
      CostCenterEntity cc = sk.costCenterId() == null ? null : ccMap.get(sk.costCenterId());
      BigDecimal[] sums = entry.getValue();
      summaries.add(new CostCenterSummaryDto(
        sk.costCenterId(),
        cc != null ? cc.code : "CHUNG",
        cc != null ? cc.nameVi : branchNames.getOrDefault(sk.branchId(), sk.branchId()),
        period.legalEntityId,
        entityNames.getOrDefault(period.legalEntityId, period.legalEntityId),
        sk.branchId(),
        branchNames.getOrDefault(sk.branchId(), sk.branchId()),
        summaryEmps.getOrDefault(sk, Set.of()).size(),
        money(sums[0]), money(sums[1]), money(sums[2]), money(sums[3]), money(sums[4]), money(sums[5])
      ));
    }

    BigDecimal variance = money(resultsTotal.subtract(allocatedTotal));
    return new ReconciliationReportDto(
      run.payrollRunId, period.periodCode, period.legalEntityId,
      entityNames.getOrDefault(period.legalEntityId, period.legalEntityId),
      resultsTotal, money(allocatedTotal), variance,
      variance.abs().compareTo(new BigDecimal("0.01")) <= 0,
      summaries, rows
    );
  }

  private List<EmployeeEarningView> listEmployeeEarningsInternal(List<String> entityIds) {
    if (entityIds.isEmpty()) return List.of();
    List<EmployeeEntity> emps = em.createQuery(
      "select e from EmployeeEntity e where e.legalEntityId in :eids", EmployeeEntity.class
    ).setParameter("eids", entityIds).getResultList();
    Map<Long, EmployeeEntity> empMap = new HashMap<>();
    for (EmployeeEntity e : emps) empMap.put(e.employeeId, e);
    if (empMap.isEmpty()) return List.of();

    Map<Long, EarningTypeEntity> etMap = new HashMap<>();
    for (EarningTypeEntity et : em.createQuery(
      "select e from EarningTypeEntity e where e.legalEntityId in :eids", EarningTypeEntity.class
    ).setParameter("eids", entityIds).getResultList()) {
      etMap.put(et.earningTypeId, et);
    }

    List<EmployeeEarningEntity> rows = em.createQuery(
      "select ee from EmployeeEarningEntity ee where ee.employeeId in :empIds order by ee.employeeEarningId desc",
      EmployeeEarningEntity.class
    ).setParameter("empIds", empMap.keySet()).getResultList();

    List<EmployeeEarningView> out = new ArrayList<>();
    for (EmployeeEarningEntity ee : rows) {
      EmployeeEntity emp = empMap.get(ee.employeeId);
      EarningTypeEntity et = etMap.get(ee.earningTypeId);
      if (emp != null && et != null) out.add(toEmployeeEarningView(ee, emp, et));
    }
    return out;
  }

  private EmployeeEarningView toEmployeeEarningView(EmployeeEarningEntity ee, EmployeeEntity emp, EarningTypeEntity et) {
    return new EmployeeEarningView(
      ee.employeeEarningId, ee.employeeId, emp.employeeCode, emp.displayName,
      et.earningTypeId, et.code, et.nameVi, et.nameDe, et.frequency,
      et.incomeTaxTreatment, et.socialInsuranceTreatment, ee.amountEur,
      ee.validFrom, ee.validTo, ee.targetPeriodId, ee.branchId, ee.notes, ee.status
    );
  }

  private PayrollItemEntity buildItem(
    Long resultId,
    String itemCode,
    String itemType,
    String description,
    BigDecimal quantity,
    BigDecimal rateEur,
    BigDecimal amountEur,
    String incomeTaxTreatment,
    String socialInsuranceTreatment,
    String sourceReference,
    String branchId,
    Long costCenterId,
    Long earningTypeId,
    BigDecimal taxExemptAmountEur,
    BigDecimal svExemptAmountEur
  ) {
    PayrollItemEntity i = new PayrollItemEntity();
    i.resultId = resultId;
    i.itemCode = itemCode;
    i.itemType = itemType;
    i.description = description;
    i.quantity = quantity;
    i.rateEur = rateEur;
    i.amountEur = money(amountEur);
    i.incomeTaxTreatment = incomeTaxTreatment;
    i.socialInsuranceTreatment = socialInsuranceTreatment;
    i.sourceReference = sourceReference;
    i.branchId = branchId;
    i.costCenterId = costCenterId;
    i.earningTypeId = earningTypeId;
    i.taxExemptAmountEur = money(taxExemptAmountEur);
    i.svExemptAmountEur = money(svExemptAmountEur);
    return i;
  }

  private static String validateTaxTreatment(String v) {
    String val = (v == null || v.isBlank()) ? "TAXABLE" : v.trim().toUpperCase(Locale.ROOT);
    if (!List.of("TAXABLE", "TAX_EXEMPT", "FLAT_TAX", "REVIEW_REQUIRED").contains(val)) bad("Ungültige steuerliche Behandlung.");
    return val;
  }

  private static String validateSvTreatment(String v) {
    String val = (v == null || v.isBlank()) ? "SV_SUBJECT" : v.trim().toUpperCase(Locale.ROOT);
    if (!List.of("SV_SUBJECT", "SV_EXEMPT", "REVIEW_REQUIRED").contains(val)) bad("Ungültige SV-Behandlung.");
    return val;
  }

  private PeriodDto toPeriodDto(PayrollPeriodEntity p, Map<String, String> entityNames) {
    return new PeriodDto(
      p.periodId, p.legalEntityId, entityNames.getOrDefault(p.legalEntityId, p.legalEntityId),
      p.periodCode, p.periodStart, p.periodEnd, p.paymentDueDate, p.status
    );
  }

  private RunDto toRunDto(PayrollRunEntity r, PayrollPeriodEntity period, Map<String, String> entityNames) {
    String entityId = r.legalEntityId != null ? r.legalEntityId : (period != null ? period.legalEntityId : null);
    int empCount = em.createQuery(
      "select count(res) from PayrollEmployeeResultEntity res where res.payrollRunId=:rid", Long.class
    ).setParameter("rid", r.payrollRunId).getSingleResult().intValue();
    int minWageWarns = em.createQuery(
      "select count(m) from MinimumWageCheckEntity m where m.payrollRunId=:rid and m.severity in ('WARNING', 'RISK')", Long.class
    ).setParameter("rid", r.payrollRunId).getSingleResult().intValue();
    int blockers = em.createQuery(
      "select count(v) from PayrollValidationEntity v where v.payrollRunId=:rid and v.severity='BLOCKER' and v.status='OPEN'", Long.class
    ).setParameter("rid", r.payrollRunId).getSingleResult().intValue();
    return new RunDto(
      r.payrollRunId,
      r.periodId,
      period != null ? period.periodCode : String.valueOf(r.periodId),
      entityId,
      entityId != null ? entityNames.getOrDefault(entityId, entityId) : "",
      r.runNumber,
      r.runType,
      r.status,
      money(r.totalGrossEur),
      r.notes,
      r.createdByUserId,
      r.createdAtUtc,
      r.lockedAtUtc,
      empCount,
      minWageWarns,
      blockers
    );
  }

  private EmploymentContractEntity resolveContract(Long employeeId, LocalDate day) {
    return resolveContractForPeriod(employeeId, day, day);
  }

  private EmploymentContractEntity resolveContractForPeriod(Long employeeId, LocalDate pStart, LocalDate pEnd) {
    List<EmploymentContractEntity> list = em.createQuery(
      """
      select c from EmploymentContractEntity c
      where c.employeeId=:eid and c.startDate<=:pEnd and (c.endDate is null or c.endDate>=:pStart)
      order by c.startDate desc, c.contractId desc
      """, EmploymentContractEntity.class
    ).setParameter("eid", employeeId).setParameter("pEnd", pEnd).setParameter("pStart", pStart).setMaxResults(1).getResultList();
    return list.isEmpty() ? null : list.getFirst();
  }

  private WageRateEntity resolveApprovedWageForPeriod(Long contractId, LocalDate pStart, LocalDate pEnd) {
    List<WageRateEntity> list = em.createQuery(
      """
      select w from WageRateEntity w
      where w.contractId=:cid and w.approvalStatus='APPROVED'
        and w.validFrom<=:pEnd and (w.validTo is null or w.validTo>=:pStart)
      order by w.validFrom desc, w.wageRateId desc
      """, WageRateEntity.class
    ).setParameter("cid", contractId).setParameter("pEnd", pEnd).setParameter("pStart", pStart).setMaxResults(1).getResultList();
    if (!list.isEmpty()) return list.getFirst();
    List<WageRateEntity> fallback = em.createQuery(
      "select w from WageRateEntity w where w.contractId=:cid order by w.validFrom desc, w.wageRateId desc",
      WageRateEntity.class
    ).setParameter("cid", contractId).setMaxResults(1).getResultList();
    return fallback.isEmpty() ? null : fallback.getFirst();
  }

  private BigDecimal deriveHourlyRate(EmploymentContractEntity contract, WageRateEntity wage) {
    if ("MONTHLY".equalsIgnoreCase(contract.payType) && wage.grossMonthlyEur != null) {
      int weekly = contract.standardWeeklyMinutes == null || contract.standardWeeklyMinutes <= 0 ? 2400 : contract.standardWeeklyMinutes;
      return employees.impliedHourlyFromMonthly(wage.grossMonthlyEur, weekly);
    }
    if (wage.grossHourlyEur != null) return wage.grossHourlyEur;
    if (wage.grossMonthlyEur != null) {
      int weekly = contract.standardWeeklyMinutes == null || contract.standardWeeklyMinutes <= 0 ? 2400 : contract.standardWeeklyMinutes;
      return employees.impliedHourlyFromMonthly(wage.grossMonthlyEur, weekly);
    }
    return employees.minimumWage(LocalDate.now(BERLIN));
  }

  private String resolvePrimaryBranchId(Long employeeId, LocalDate day, String legalEntityId) {
    var assignments = access.assignments(employeeId, day);
    if (!assignments.isEmpty() && assignments.getFirst().branchId != null) {
      return assignments.getFirst().branchId;
    }
    return em.createQuery(
      "select b.id from Branch b where b.legalEntityId=:eid order by b.code asc", String.class
    ).setParameter("eid", legalEntityId).setMaxResults(1).getResultStream().findFirst().orElse("UNASSIGNED");
  }

  private Map<String, CostCenterEntity> loadBranchCostCenterMap(String legalEntityId) {
    Map<String, CostCenterEntity> map = new HashMap<>();
    for (CostCenterEntity c : em.createQuery(
      "select c from CostCenterEntity c where c.legalEntityId=:eid and c.active=true order by c.costCenterId asc",
      CostCenterEntity.class
    ).setParameter("eid", legalEntityId).getResultList()) {
      if (c.branchId != null) map.putIfAbsent(c.branchId, c);
    }
    return map;
  }

  private Long resolveCostCenterId(String branchId, Map<String, CostCenterEntity> branchMap, CostCenterEntity fallback) {
    if (branchId != null && branchMap.containsKey(branchId)) return branchMap.get(branchId).costCenterId;
    return fallback != null ? fallback.costCenterId : null;
  }

  private Map<String, String> entityNameMap() {
    Map<String, String> map = new LinkedHashMap<>();
    for (LegalEntity e : db.all(LegalEntity.class)) map.put(e.id, e.name);
    return map;
  }

  private Map<String, String> branchNameMap() {
    Map<String, String> map = new LinkedHashMap<>();
    for (Branch b : db.all(Branch.class)) map.put(b.id, b.name);
    return map;
  }

  private Map<Long, CostCenterEntity> costCenterMap() {
    Map<Long, CostCenterEntity> map = new LinkedHashMap<>();
    for (CostCenterEntity c : em.createQuery("select c from CostCenterEntity c", CostCenterEntity.class).getResultList()) {
      map.put(c.costCenterId, c);
    }
    return map;
  }

  private Map<Long, EmployeeEntity> employeeMap() {
    Map<Long, EmployeeEntity> map = new LinkedHashMap<>();
    for (EmployeeEntity e : em.createQuery("select e from EmployeeEntity e", EmployeeEntity.class).getResultList()) {
      map.put(e.employeeId, e);
    }
    return map;
  }

  private static BigDecimal sumItemType(List<PayrollItemDto> items, String type) {
    return money(items.stream().filter(i -> type.equals(i.itemType())).map(PayrollItemDto::amountEur).reduce(ZERO, BigDecimal::add));
  }

  private static double leaveFractionMultiplier(String dayFraction) {
    if (dayFraction == null || dayFraction.isBlank()) return 1.0;
    return dayFraction.toUpperCase(Locale.ROOT).startsWith("HALF") ? 0.5 : 1.0;
  }

  private static LocalDate maxDate(LocalDate a, LocalDate b) {
    if (a == null) return b;
    if (b == null) return a;
    return a.isAfter(b) ? a : b;
  }

  private static LocalDate minDate(LocalDate a, LocalDate b) {
    if (a == null) return b;
    if (b == null) return a;
    return a.isBefore(b) ? a : b;
  }
}
