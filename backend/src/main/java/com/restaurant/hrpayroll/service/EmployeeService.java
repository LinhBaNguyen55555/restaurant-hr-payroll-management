package com.restaurant.hrpayroll.service;

import com.restaurant.hrpayroll.entity.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class EmployeeService {

  private static final ZoneId BERLIN_ZONE = ZoneId.of("Europe/Berlin");

  @PersistenceContext
  private EntityManager em;


  private static final NavigableMap<LocalDate, BigDecimal> WAGES = new TreeMap<>(Map.of(
    LocalDate.of(2022, 10, 1), new BigDecimal("12.00"),
    LocalDate.of(2024, 1, 1), new BigDecimal("12.41"),
    LocalDate.of(2025, 1, 1), new BigDecimal("12.82"),
    LocalDate.of(2026, 1, 1), new BigDecimal("13.90"),
    LocalDate.of(2027, 1, 1), new BigDecimal("14.60")
  ));
  private final Access access;
  private final WorkbenchSyncService workbenchSync;

  public EmployeeService(Access access, WorkbenchSyncService workbenchSync) {
    this.access = access;
    this.workbenchSync = workbenchSync;
  }

  public static BigDecimal minimumWage(LocalDate date) {
    var rate = WAGES.floorEntry(date);
    if (rate == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chưa cấu hình lương tối thiểu cho ngày hiệu lực.");
    return rate.getValue();
  }

  public static BigDecimal minijobLimit(LocalDate date) {
    return minimumWage(date).multiply(BigDecimal.valueOf(130)).divide(BigDecimal.valueOf(3), 0, RoundingMode.CEILING);
  }

  private static final Set<String> CONTRACT_TYPES = Set.of("UNLIMITED", "FIXED_TERM", "PROBATION", "MINIJOB");
  private static final Set<String> PAY_TYPES = Set.of("HOURLY", "MONTHLY");

  public static BigDecimal impliedMonthlyFromHourly(BigDecimal hourly, int weeklyMinutes) {
    return hourly
      .multiply(BigDecimal.valueOf(weeklyMinutes))
      .multiply(BigDecimal.valueOf(13))
      .divide(BigDecimal.valueOf(180), 2, RoundingMode.HALF_UP);
  }

  public static BigDecimal impliedHourlyFromMonthly(BigDecimal monthly, int weeklyMinutes) {
    if (weeklyMinutes <= 0) return BigDecimal.ZERO;
    return monthly
      .multiply(BigDecimal.valueOf(180))
      .divide(BigDecimal.valueOf(weeklyMinutes).multiply(BigDecimal.valueOf(13)), 4, RoundingMode.HALF_UP);
  }

  private static String normalizeContractType(String raw) {
    String val = raw == null || raw.isBlank() ? "UNLIMITED" : raw.trim().toUpperCase(Locale.ROOT);
    if (!CONTRACT_TYPES.contains(val))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Loại hợp đồng không hợp lệ.");
    return val;
  }

  private static String normalizePayType(String raw) {
    String val = raw == null || raw.isBlank() ? "HOURLY" : raw.trim().toUpperCase(Locale.ROOT);
    if (!PAY_TYPES.contains(val))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hình thức trả lương không hợp lệ (HOURLY hoặc MONTHLY).");
    return val;
  }

  private static void validateWage(
    LocalDate date,
    String rawContractType,
    String rawPayType,
    int weeklyMinutes,
    BigDecimal hourly,
    BigDecimal monthly,
    BigDecimal sfnBase
  ) {
    String contractType = normalizeContractType(rawContractType);
    String payType = normalizePayType(rawPayType);
    if (weeklyMinutes <= 0 || weeklyMinutes > 3600)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số giờ làm việc tuần phải trong khoảng 1–60 giờ.");
    BigDecimal minWage = minimumWage(date);
    if ("HOURLY".equals(payType)) {
      if (hourly == null)
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hợp đồng trả lương theo giờ bắt buộc nhập đơn giá giờ (EUR/h).");
      if (hourly.compareTo(minWage) < 0)
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lương giờ tối thiểu tại ngày hiệu lực: " + minWage + " EUR.");
      if ("MINIJOB".equals(contractType) && impliedMonthlyFromHourly(hourly, weeklyMinutes).compareTo(minijobLimit(date)) > 0)
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thu nhập dự kiến vượt quá trần Minijob (" + minijobLimit(date) + " EUR/tháng).");
    } else {
      if (monthly == null || monthly.signum() <= 0)
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hợp đồng trả lương theo tháng bắt buộc nhập mức lương tháng > 0 EUR.");
      if ("MINIJOB".equals(contractType) && monthly.compareTo(minijobLimit(date)) > 0)
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lương tháng vượt quá hạn mức Minijob (" + minijobLimit(date) + " EUR/tháng).");
      if (impliedHourlyFromMonthly(monthly, weeklyMinutes).compareTo(minWage) < 0)
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lương tháng quy đổi giờ thấp hơn lương tối thiểu (" + minWage + " EUR/h).");
    }
    if (sfnBase != null && sfnBase.compareTo(minWage) < 0)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Đơn giá cơ sở SFN không được thấp hơn lương tối thiểu (" + minWage + " EUR/h).");
  }

  public record EmployeeDto(
    Long employeeId,
    String employeeCode,
    String legalEntityId,
    String firstName,
    String lastName,
    String displayName,
    LocalDate dateOfBirth,
    String email,
    LocalDate hireDate,
    LocalDate terminationDate,
    String employmentStatus,
    Long positionId,
    String positionCode,
    String positionNameDe,
    String positionNameEn,
    String branchId,
    String branchName,
    String contractType,
    String payType,
    Integer weeklyHours,
    BigDecimal currentHourlyWage,
    BigDecimal currentMonthlyWage,
    List<String> activeRestrictions
  ) {}

  public record EmployeeDetailDto(
    EmployeeDto profile,
    List<EmploymentContractEntity> contracts,
    List<WageRateEntity> wageRates,
    List<WorkRestrictionEntity> restrictions
  ) {}

  public record EmployeeInput(
    String employeeCode,
    String legalEntityId,
    String branchId,
    Long positionId,
    String firstName,
    String lastName,
    LocalDate dateOfBirth,
    String email,
    LocalDate hireDate,
    String contractType, // UNLIMITED, FIXED_TERM, PROBATION, MINIJOB
    String payType, // HOURLY, MONTHLY
    Integer weeklyMinutes, // e.g. 2400 (40h), 1200 (20h)
    BigDecimal hourlyWage,
    BigDecimal monthlyWage
  ) {}

  public List<EmployeeDto> listEmployees(String branchId, String search, String status, Long exactId, boolean privateFields) {
    StringBuilder sql = new StringBuilder("SELECT e FROM EmployeeEntity e WHERE 1=1 ");
    if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
      sql.append("AND e.employmentStatus = :st ");
    }
    if (search != null && !search.isBlank()) {
      sql.append("AND (LOWER(e.firstName) LIKE :s OR LOWER(e.lastName) LIKE :s OR LOWER(e.employeeCode) LIKE :s) ");
    }
    if (exactId != null) sql.append("AND e.employeeId = :id ");
    sql.append("ORDER BY e.employeeId ASC");

    var query = em.createQuery(sql.toString(), EmployeeEntity.class);
    if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
      query.setParameter("st", status);
    }
    if (search != null && !search.isBlank()) {
      query.setParameter("s", "%" + search.toLowerCase().trim() + "%");
    }

    if (exactId != null) query.setParameter("id", exactId);
    List<EmployeeEntity> list = query.getResultList();
    List<EmployeeDto> result = new ArrayList<>();

    LocalDate todayBerlin = LocalDate.now(BERLIN_ZONE);
    for (EmployeeEntity e : list) {
      if (!access.managesEmployee(e.employeeId)) continue;
      var assignment = access.assignments(e.employeeId, todayBerlin).stream()
        .filter(a -> branchId == null || branchId.equals(a.branchId)).findFirst().orElse(null);
      if (branchId != null && assignment == null) continue;
      String bId = assignment == null ? null : assignment.branchId;
      var branch = bId == null ? null : em.find(Domain.Branch.class, bId);
      String bName = branch == null ? null : branch.name;
      Long pId = assignment == null ? null : assignment.positionId;

      // Position
      String pCode = null, pDe = null, pEn = null;
      if (pId != null) {
        PositionEntity pos = em.find(PositionEntity.class, pId);
        if (pos != null) {
          pCode = pos.positionCode;
          pDe = pos.positionNameDe;
          pEn = pos.positionNameEn;
        }
      }

      // Active Contract
      List<EmploymentContractEntity> contracts = em.createQuery(
        "SELECT c FROM EmploymentContractEntity c WHERE c.employeeId = :eid AND c.status = 'ACTIVE' AND c.startDate<=:today AND (c.endDate IS NULL OR c.endDate>=:today) ORDER BY c.startDate DESC",
        EmploymentContractEntity.class
      ).setParameter("eid", e.employeeId).setParameter("today", todayBerlin).setMaxResults(1).getResultList();

      String cType = null, payType = null;
      Integer weeklyHours = null;
      BigDecimal hourly = null, monthly = null;

      if (privateFields && !contracts.isEmpty()) {
        EmploymentContractEntity c = contracts.get(0);
        cType = c.contractType;
        payType = c.payType;
        weeklyHours = c.standardWeeklyMinutes != null ? (int) Math.round(c.standardWeeklyMinutes / 60.0) : null;

        // Current Wage
        List<WageRateEntity> wages = em.createQuery(
          "SELECT w FROM WageRateEntity w WHERE w.contractId = :cid AND w.approvalStatus = 'APPROVED' AND w.validFrom <= :today AND (w.validTo IS NULL OR w.validTo >= :today) ORDER BY w.validFrom DESC",
          WageRateEntity.class
        )
        .setParameter("cid", c.contractId)
        .setParameter("today", todayBerlin)
        .setMaxResults(1)
        .getResultList();

        if (!wages.isEmpty()) {
          hourly = wages.get(0).grossHourlyEur;
          monthly = wages.get(0).grossMonthlyEur;
        }
      }

      // Active Restrictions — Managers see ONLY masked scheduling rule flags (F08.04), never medical/confidential notes
      List<WorkRestrictionEntity> restrList = em.createQuery(
        "SELECT r FROM WorkRestrictionEntity r WHERE r.employeeId = :eid AND r.validFrom <= :today AND (r.validTo IS NULL OR r.validTo >= :today)",
        WorkRestrictionEntity.class
      )
      .setParameter("eid", e.employeeId)
      .setParameter("today", todayBerlin)
      .getResultList();

      List<String> restrSummaries = new ArrayList<>();
      for (WorkRestrictionEntity r : restrList) {
        restrSummaries.add(r.schedulingRuleSummary);
      }

      result.add(new EmployeeDto(
        e.employeeId,
        e.employeeCode,
        e.legalEntityId,
        e.firstName,
        e.lastName,
        e.displayName,
        privateFields ? e.dateOfBirth : null,
        privateFields ? e.email : null,
        privateFields ? e.hireDate : null,
        privateFields ? e.terminationDate : null,
        e.employmentStatus,
        pId,
        pCode,
        pDe,
        pEn,
        bId,
        bName,
        cType,
        payType,
        weeklyHours,
        hourly,
        monthly,
        restrSummaries
      ));
    }

    return result;
  }

  public EmployeeDetailDto getEmployeeDetail(Long employeeId) {
    EmployeeEntity e = em.find(EmployeeEntity.class, employeeId);
    if (e == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ nhân viên.");
    }

    List<EmploymentContractEntity> contracts = em.createQuery(
      "SELECT c FROM EmploymentContractEntity c WHERE c.employeeId = :eid ORDER BY c.startDate DESC",
      EmploymentContractEntity.class
    ).setParameter("eid", employeeId).getResultList();

    List<WageRateEntity> allWages = new ArrayList<>();
    for (EmploymentContractEntity c : contracts) {
      List<WageRateEntity> wages = em.createQuery(
        "SELECT w FROM WageRateEntity w WHERE w.contractId = :cid ORDER BY w.validFrom DESC",
        WageRateEntity.class
      ).setParameter("cid", c.contractId).getResultList();
      allWages.addAll(wages);
    }

    boolean canViewSensitive = access.canViewSensitiveRestrictions();
    List<WorkRestrictionEntity> restrictions = em.createQuery(
      "SELECT r FROM WorkRestrictionEntity r WHERE r.employeeId = :eid ORDER BY r.validFrom DESC",
      WorkRestrictionEntity.class
    ).setParameter("eid", employeeId).getResultList().stream()
      .map(r -> {
        if (canViewSensitive) return r;
        WorkRestrictionEntity masked = new WorkRestrictionEntity();
        masked.restrictionId = r.restrictionId;
        masked.employeeId = r.employeeId;
        masked.restrictionType = "PROTECTED_GROUP";
        masked.validFrom = r.validFrom;
        masked.validTo = r.validTo;
        masked.maxDailyMinutes = r.maxDailyMinutes;
        masked.maxWeeklyMinutes = r.maxWeeklyMinutes;
        masked.allowNightShift = r.allowNightShift;
        masked.allowSunday = r.allowSunday;
        masked.schedulingRuleSummary = r.schedulingRuleSummary;
        masked.confidentialNotes = null;
        masked.createdAtUtc = r.createdAtUtc;
        return masked;
      })
      .toList();

    // Summary profile
    List<EmployeeDto> summaryList = listEmployees(null, null, "ALL", employeeId, true);
    EmployeeDto profile = !summaryList.isEmpty() ? summaryList.get(0) : null;

    return new EmployeeDetailDto(profile, contracts, allWages, restrictions);
  }

  public EmployeeEntity createEmployee(EmployeeInput input) {
    if (input.employeeCode() == null || input.employeeCode().isBlank() || input.firstName() == null
      || input.firstName().isBlank() || input.lastName() == null || input.lastName().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mã, họ và tên nhân viên là bắt buộc.");
    }
    String normalizedCode = input.employeeCode().trim();
    Long countCode = em.createQuery(
      "SELECT COUNT(e) FROM EmployeeEntity e WHERE LOWER(e.employeeCode) = :code", Long.class
    ).setParameter("code", normalizedCode.toLowerCase(Locale.ROOT)).getSingleResult();
    if (countCode > 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã nhân viên '" + normalizedCode + "' đã tồn tại.");
    }

    LocalDate todayBerlin = LocalDate.now(BERLIN_ZONE);
    LocalDate effective = input.hireDate() == null ? todayBerlin : input.hireDate();
    if (input.dateOfBirth() != null && input.dateOfBirth().isAfter(todayBerlin)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày sinh không được ở tương lai.");
    }
    String contractType = normalizeContractType(input.contractType());
    String payType = normalizePayType(input.payType());
    int weeklyMinutes = input.weeklyMinutes() != null ? input.weeklyMinutes() : ("MINIJOB".equals(contractType) ? 600 : 2400);
    validateWage(effective, contractType, payType, weeklyMinutes, input.hourlyWage(), input.monthlyWage(), null);
    var branch = input.branchId() == null ? null : em.find(Domain.Branch.class, input.branchId());
    var position = input.positionId() == null ? null : em.find(PositionEntity.class, input.positionId());
    if (branch == null || !branch.active || !Objects.equals(branch.legalEntityId, input.legalEntityId())
      || (input.positionId() != null && (position == null || !position.active))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chi nhánh, pháp nhân hoặc vị trí không hợp lệ.");
    }
    var location = em.createQuery(
      "select l from WorkLocation l where l.branchId=:id and l.active=true order by l.createdAt, l.id", Domain.WorkLocation.class)
      .setParameter("id", branch.id).setMaxResults(1).getResultList().stream().findFirst()
      .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Chi nhánh chưa có địa điểm làm việc đang hoạt động."));
    String email = input.email() == null || input.email().isBlank() ? null : input.email().trim().toLowerCase(Locale.ROOT);
    if (email != null && em.createQuery("select count(e) from EmployeeEntity e where lower(e.email)=:email", Long.class)
      .setParameter("email", email).getSingleResult() != 0)
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Email đã thuộc một hồ sơ nhân viên khác.");

    EmployeeEntity emp = new EmployeeEntity();
    emp.employeeCode = normalizedCode;
    emp.legalEntityId = input.legalEntityId();
    emp.firstName = input.firstName().trim();
    emp.lastName = input.lastName().trim();
    emp.displayName = emp.firstName + " " + emp.lastName;
    emp.dateOfBirth = input.dateOfBirth();
    emp.email = email;
    emp.hireDate = effective;
    emp.employmentStatus = "ACTIVE";
    emp.createdAtUtc = Instant.now();
    em.persist(emp);
    em.flush();

    // Create Initial Contract
    EmploymentContractEntity contract = new EmploymentContractEntity();
    contract.employeeId = emp.employeeId;
    contract.contractNumber = "CTR-" + emp.employeeCode;
    contract.contractType = contractType;
    contract.payType = payType;
    contract.startDate = emp.hireDate;
    contract.standardWeeklyMinutes = weeklyMinutes;
    contract.status = "ACTIVE";
    em.persist(contract);
    em.flush();

    // Create Initial Wage Rate
    WageRateEntity wage = new WageRateEntity();
    wage.contractId = contract.contractId;
    wage.validFrom = contract.startDate;
    wage.grossHourlyEur = "HOURLY".equals(payType) ? input.hourlyWage() : null;
    wage.grossMonthlyEur = "MONTHLY".equals(payType) ? input.monthlyWage() : null;
    if ("MONTHLY".equals(payType) && input.monthlyWage() != null) {
      wage.sfnApprovedHourlyBaseEur = impliedHourlyFromMonthly(input.monthlyWage(), weeklyMinutes);
    }
    wage.currencyCode = "EUR";
    wage.approvalStatus = "APPROVED";
    em.persist(wage);

    var profile = new Domain.EmployeeRef();
    profile.id = emp.employeeId.toString();
    profile.name = emp.displayName;
    profile.position = position == null ? null : position.positionNameDe;
    profile.homeBranchId = branch.id;
    em.persist(profile);

    var assignment = new Domain.EmployeeAssignment();
    assignment.employeeId = profile.id;
    assignment.branchId = branch.id;
    assignment.workLocationId = location.id;
    assignment.positionId = input.positionId();
    assignment.validFrom = effective;
    assignment.kind = "HOME";
    assignment.reason = "Tạo hồ sơ nhân viên";
    assignment.stateCode = location.stateCode;
    assignment.timezone = location.timezone;
    assignment.addressSnapshot = location.address;
    em.persist(assignment);
    workbenchSync.linkEmployeeEmail(emp.employeeId, email);

    return emp;
  }

  public void addContractRevision(Long employeeId, EmploymentContractEntity newContract) {
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    if (emp == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhân viên.");
    if (newContract == null || newContract.startDate == null || newContract.startDate.isBefore(emp.hireDate)
      || (newContract.endDate != null && newContract.endDate.isBefore(newContract.startDate))
      || (emp.terminationDate != null && newContract.startDate.isAfter(emp.terminationDate))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày hiệu lực hợp đồng không hợp lệ.");
    }

    String normalizedType = normalizeContractType(newContract.contractType);
    String normalizedPay = normalizePayType(newContract.payType);
    int weeklyMins = newContract.standardWeeklyMinutes != null ? newContract.standardWeeklyMinutes : ("MINIJOB".equals(normalizedType) ? 600 : 2400);
    if (weeklyMins <= 0 || weeklyMins > 3600) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số giờ làm việc tuần phải trong khoảng 1–60 giờ.");
    }

    List<EmploymentContractEntity> existingContracts = em.createQuery(
      "SELECT c FROM EmploymentContractEntity c WHERE c.employeeId = :eid ORDER BY c.startDate DESC",
      EmploymentContractEntity.class
    ).setParameter("eid", employeeId).getResultList();

    for (EmploymentContractEntity old : existingContracts) {
      if (!old.startDate.isBefore(newContract.startDate)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Đã có hợp đồng hiệu lực vào ngày này hoặc sau đó.");
      }
      if ("ACTIVE".equals(old.status)) {
        if (old.endDate == null || !old.endDate.isBefore(newContract.startDate)) {
          old.endDate = newContract.startDate.minusDays(1);
        }
        old.status = "EXPIRED";
      }
    }

    String ctrNumber;
    if (newContract.contractNumber == null || newContract.contractNumber.isBlank()) {
      int seq = existingContracts.size() + 1;
      String candidate = "CTR-" + emp.employeeCode + "-" + seq;
      while (em.createQuery("SELECT COUNT(c) FROM EmploymentContractEntity c WHERE LOWER(c.contractNumber)=:n", Long.class)
        .setParameter("n", candidate.toLowerCase(Locale.ROOT)).getSingleResult() > 0) {
        seq++;
        candidate = "CTR-" + emp.employeeCode + "-" + seq;
      }
      ctrNumber = candidate;
    } else {
      ctrNumber = newContract.contractNumber.trim();
    }
    if (em.createQuery("SELECT COUNT(c) FROM EmploymentContractEntity c WHERE LOWER(c.contractNumber)=:n", Long.class)
      .setParameter("n", ctrNumber.toLowerCase(Locale.ROOT)).getSingleResult() > 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Số hợp đồng '" + ctrNumber + "' đã tồn tại.");
    }

    newContract.contractId = null;
    newContract.employeeId = employeeId;
    newContract.contractNumber = ctrNumber;
    newContract.contractType = normalizedType;
    newContract.payType = normalizedPay;
    newContract.standardWeeklyMinutes = weeklyMins;
    newContract.status = "ACTIVE";
    em.persist(newContract);
  }

  @org.springframework.transaction.annotation.Transactional(noRollbackFor = ResponseStatusException.class)
  public void deleteContract(Long contractId) {
    EmploymentContractEntity contract = em.find(EmploymentContractEntity.class, contractId);
    if (contract == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hợp đồng.");
    }
    em.createQuery("DELETE FROM WageRateEntity w WHERE w.contractId = :cid")
      .setParameter("cid", contractId)
      .executeUpdate();
    em.remove(contract);
    em.flush();
  }

  public void addWageRateRevision(Long contractId, WageRateEntity newWage) {
    EmploymentContractEntity contract = em.find(EmploymentContractEntity.class, contractId);
    if (contract == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hợp đồng.");
    if (!"ACTIVE".equals(contract.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Chỉ có thể bổ sung mức lương cho hợp đồng đang hoạt động.");
    }

    if (newWage == null || newWage.validFrom == null || newWage.validFrom.isBefore(contract.startDate)
      || (contract.endDate != null && newWage.validFrom.isAfter(contract.endDate))
      || (newWage.validTo != null && newWage.validTo.isBefore(newWage.validFrom))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ngày hiệu lực mức lương không hợp lệ.");
    }
    String currency = newWage.currencyCode == null || newWage.currencyCode.isBlank()
      ? "EUR" : newWage.currencyCode.trim().toUpperCase(Locale.ROOT);
    if (!"EUR".equals(currency)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hệ thống chỉ hỗ trợ đơn vị tiền tệ EUR.");
    }
    int weeklyMins = contract.standardWeeklyMinutes != null ? contract.standardWeeklyMinutes : 2400;
    validateWage(
      newWage.validFrom,
      contract.contractType,
      contract.payType,
      weeklyMins,
      newWage.grossHourlyEur,
      newWage.grossMonthlyEur,
      newWage.sfnApprovedHourlyBaseEur
    );

    List<WageRateEntity> overlappingWages = em.createQuery(
      "SELECT w FROM WageRateEntity w WHERE w.contractId = :cid AND (w.validTo IS NULL OR w.validTo >= :vf)",
      WageRateEntity.class
    )
    .setParameter("cid", contractId)
    .setParameter("vf", newWage.validFrom)
    .getResultList();

    for (WageRateEntity old : overlappingWages) {
      if (!old.validFrom.isBefore(newWage.validFrom)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Đã có mức lương cho ngày này hoặc ngày sau đó.");
      }
      if (newWage.validTo != null && old.validTo != null && old.validTo.isAfter(newWage.validTo)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Khoảng ngày mới làm đứt đoạn mức lương hiện có sau ngày " + newWage.validTo + ".");
      }
      old.validTo = newWage.validFrom.minusDays(1);
    }

    newWage.wageRateId = null;
    newWage.contractId = contractId;
    newWage.currencyCode = currency;
    if ("MONTHLY".equals(contract.payType) && newWage.sfnApprovedHourlyBaseEur == null && newWage.grossMonthlyEur != null) {
      newWage.sfnApprovedHourlyBaseEur = impliedHourlyFromMonthly(newWage.grossMonthlyEur, weeklyMins);
    }
    newWage.approvalStatus = "APPROVED";
    em.persist(newWage);
  }

  public void addWorkRestriction(Long employeeId, WorkRestrictionEntity restriction) {
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    if (emp == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhân viên.");
    if (restriction == null || restriction.restrictionType == null
      || !List.of("YOUTH_PROTECTION", "MATERNITY_PROTECTION", "MEDICAL_LIMIT").contains(restriction.restrictionType.toUpperCase(Locale.ROOT))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Loại hạn chế lao động không hợp lệ.");
    }
    if (restriction.validFrom == null || (restriction.validTo != null && restriction.validTo.isBefore(restriction.validFrom))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng ngày hiệu lực hạn chế không hợp lệ.");
    }
    if ((restriction.maxDailyMinutes != null && (restriction.maxDailyMinutes <= 0 || restriction.maxDailyMinutes > 720))
      || (restriction.maxWeeklyMinutes != null && (restriction.maxWeeklyMinutes <= 0 || restriction.maxWeeklyMinutes > 3600))) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giới hạn số phút làm việc không hợp lệ.");
    }
    if (restriction.schedulingRuleSummary == null || restriction.schedulingRuleSummary.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mô tả quy tắc xếp ca không được để trống.");
    }

    restriction.restrictionId = null;
    restriction.restrictionType = restriction.restrictionType.toUpperCase(Locale.ROOT);
    restriction.employeeId = employeeId;
    restriction.createdAtUtc = Instant.now();
    em.persist(restriction);
  }
}
