package com.restaurant.hrpayroll.service;

import static com.restaurant.hrpayroll.entity.Domain.*;

import com.restaurant.hrpayroll.entity.*;
import com.restaurant.hrpayroll.repository.Store;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;

@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class NetPayAndPayslipService {

  private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
  private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

  @PersistenceContext
  private EntityManager em;

  private final Store db;
  private final Access access;
  private final AuthService auth;

  public NetPayAndPayslipService(Store db, Access access, AuthService auth) {
    this.db = db;
    this.access = access;
    this.auth = auth;
  }

  public record CalculateNetInput(Long payrollRunId) {}

  public record IssuePayslipsInput(Long payrollRunId, Boolean notifyEmployees) {}

  public record RevisePayslipInput(String revisionType, String reason) {}

  public record NetResultDto(
    Long netResultId,
    Long payrollRunId,
    Long periodId,
    String periodCode,
    Long employeeId,
    String employeeCode,
    String employeeName,
    BigDecimal grossPayEur,
    BigDecimal incomeTaxEur,
    BigDecimal employeeSvEur,
    BigDecimal approvedDeductionsEur,
    BigDecimal employerSvEur,
    BigDecimal netPayEur,
    BigDecimal totalEmployerCostEur,
    BigDecimal balanceVarianceEur,
    Boolean isBalanced,
    String anomalyFlag,
    String anomalyNotes,
    Instant calculatedAtUtc
  ) {}

  public record PayslipItemDto(
    Long payslipItemId,
    String section,
    String itemCode,
    String labelVi,
    String labelDe,
    BigDecimal quantity,
    BigDecimal rateEur,
    BigDecimal amountEur,
    String taxTreatment,
    String svTreatment
  ) {}

  public record PayslipRevisionDto(
    Long revisionId,
    Long payslipId,
    Long previousPayslipId,
    String revisionType,
    String reason,
    String actorUserId,
    Instant createdAtUtc
  ) {}

  public record PayslipDto(
    Long payslipId,
    Long resultId,
    Long payrollRunId,
    Long periodId,
    String periodCode,
    Long employeeId,
    String employeeCodeSnapshot,
    String employeeNameSnapshot,
    String legalEntityName,
    String payslipNumber,
    Integer versionNumber,
    String issueStatus,
    Integer taxClassSnapshot,
    String insuranceCategorySnapshot,
    BigDecimal grossPayEur,
    BigDecimal incomeTaxEur,
    BigDecimal employeeSvEur,
    BigDecimal deductionsEur,
    BigDecimal employerSvEur,
    BigDecimal netPayEur,
    Boolean isImmutable,
    Long supersededByPayslipId,
    String issuedByUserId,
    Instant issuedAtUtc,
    List<PayslipItemDto> items,
    List<PayslipRevisionDto> revisions
  ) {}

  public record AccessLogDto(
    Long accessLogId,
    Long payslipId,
    Long employeeId,
    String employeeName,
    String actorUserId,
    String actionType,
    String ipAddress,
    Instant accessedAtUtc
  ) {}

  public record NotificationMetaDto(
    Long notificationId,
    Long recipientEmployeeId,
    String employeeName,
    String notificationType,
    String title,
    String message,
    String status,
    boolean containsSensitiveAmount,
    Instant createdAtUtc
  ) {}

  private static void bad(String msg) {
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
  }

  private static void conflict(String msg) {
    throw new ResponseStatusException(HttpStatus.CONFLICT, msg);
  }

  private static BigDecimal money(BigDecimal v) {
    return (v == null ? ZERO : v).setScale(2, RoundingMode.HALF_UP);
  }

  public Map<String, Object> overview(String legalEntityId, Long payrollRunId) {
    List<String> entityIds = resolveEntityIds(legalEntityId);
    Map<Long, EmployeeEntity> empMap = loadEmployees(entityIds);
    Set<Long> empIds = empMap.keySet();

    List<NetResultDto> netResults = (payrollRunId == null ? List.<PayrollNetResultEntity>of() : em.createQuery(
      "select n from PayrollNetResultEntity n where n.payrollRunId=:rid order by n.employeeId asc",
      PayrollNetResultEntity.class
    ).setParameter("rid", payrollRunId).getResultList()).stream().map(n -> toNetDto(n, empMap.get(n.employeeId))).toList();

    List<PayslipDto> payslips;
    if (payrollRunId != null) {
      payslips = em.createQuery(
        "select p from PayslipEntity p where p.payrollRunId=:rid and p.issueStatus<>'NOT_ISSUED' order by p.employeeId asc, p.versionNumber desc",
        PayslipEntity.class
      ).setParameter("rid", payrollRunId).getResultList().stream().map(p -> toPayslipDto(p, true)).toList();
    } else if (!empIds.isEmpty()) {
      payslips = em.createQuery(
        "select p from PayslipEntity p where p.employeeId in :eids and p.issueStatus<>'NOT_ISSUED' order by p.payslipId desc",
        PayslipEntity.class
      ).setParameter("eids", empIds).setMaxResults(40).getResultList().stream().map(p -> toPayslipDto(p, false)).toList();
    } else {
      payslips = List.of();
    }

    List<AccessLogDto> accessLogs = empIds.isEmpty() ? List.of() : em.createQuery(
      "select a from PayslipAccessLogEntity a where a.employeeId in :eids order by a.accessLogId desc",
      PayslipAccessLogEntity.class
    ).setParameter("eids", empIds).setMaxResults(40).getResultList().stream().map(a -> {
      EmployeeEntity emp = empMap.get(a.employeeId);
      return new AccessLogDto(
        a.accessLogId, a.payslipId, a.employeeId,
        emp != null ? emp.displayName : "#" + a.employeeId,
        a.actorUserId, a.actionType, a.ipAddress, a.accessedAtUtc
      );
    }).toList();

    List<NotificationMetaDto> notifications = empIds.isEmpty() ? List.of() : em.createQuery(
      "select n from NotificationEntity n where n.recipientUserId in :eids and n.notificationType in ('PAYSLIP_PUBLISHED','PAYSLIP_REVISED') order by n.notificationId desc",
      NotificationEntity.class
    ).setParameter("eids", empIds).setMaxResults(30).getResultList().stream().map(n -> {
      EmployeeEntity emp = empMap.get(n.recipientUserId);
      boolean hasMoney = containsSensitiveContent(n.title + " " + n.message);
      return new NotificationMetaDto(
        n.notificationId, n.recipientUserId,
        emp != null ? emp.displayName : "#" + n.recipientUserId,
        n.notificationType, n.title, n.message, n.status, hasMoney, n.createdAtUtc
      );
    }).toList();

    return Map.of(
      "netResults", netResults,
      "payslips", payslips,
      "accessLogs", accessLogs,
      "payslipNotifications", notifications
    );
  }

  public List<NetResultDto> calculateNetPay(Long payrollRunId) {
    access.require("payroll.write");
    if (payrollRunId == null) bad("Entgeltlauf ist erforderlich.");
    PayrollRunEntity run = em.find(PayrollRunEntity.class, payrollRunId);
    if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltlauf nicht gefunden.");
    PayrollPeriodEntity period = em.find(PayrollPeriodEntity.class, run.periodId);
    if (period == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Abrechnungsperiode nicht gefunden.");
    access.entity(period.legalEntityId);
    if (run.status == null || run.status.startsWith("DRAFT")) conflict("Brutto-Entgeltlauf wurde noch nicht berechnet.");

    em.createQuery("delete from PayrollNetResultEntity n where n.payrollRunId=:rid").setParameter("rid", payrollRunId).executeUpdate();
    em.flush();

    List<PayrollEmployeeResultEntity> empResults = em.createQuery(
      "select r from PayrollEmployeeResultEntity r where r.payrollRunId=:rid order by r.resultId asc",
      PayrollEmployeeResultEntity.class
    ).setParameter("rid", payrollRunId).getResultList();

    long openBlockers = em.createQuery(
      "select count(v) from PayrollValidationEntity v where v.payrollRunId=:rid and v.severity='BLOCKER' and v.status='OPEN'",
      Long.class
    ).setParameter("rid", payrollRunId).getSingleResult();

    List<NetResultDto> out = new ArrayList<>();
    for (PayrollEmployeeResultEntity res : empResults) {
      EmployeeEntity emp = em.find(EmployeeEntity.class, res.employeeId);
      PayrollNetResultEntity nr = computeNetForEmployeeResult(res, period, openBlockers > 0);
      out.add(toNetDto(nr, emp));
    }
    em.flush();

    auth.audit(auth.current(), "NET_PAY_CALCULATED", payrollRunId.toString(), null, period.periodCode + " · " + out.size() + " Mitarbeiter");
    return out;
  }

  private PayrollNetResultEntity computeNetForEmployeeResult(
    PayrollEmployeeResultEntity res,
    PayrollPeriodEntity period,
    boolean runHasOpenBlockers
  ) {
    BigDecimal gross = money(res.grossPayEur);
    BigDecimal tax = money(res.incomeTaxEur);
    BigDecimal eeSv = money(res.employeeSocialContributionsEur);
    BigDecimal erSv = money(res.employerSocialContributionsEur);
    BigDecimal netBeforeDeductions = gross.subtract(tax).subtract(eeSv);

    List<EmployeeDeductionEntity> approvedDeductions = findApplicableApprovedDeductions(res.employeeId, period);
    BigDecimal appliedDeductions = ZERO;
    StringBuilder capNote = new StringBuilder();
    for (EmployeeDeductionEntity d : approvedDeductions) {
      BigDecimal amt = money(d.amountEur);
      if (d.maxPercentOfNet != null && netBeforeDeductions.compareTo(BigDecimal.ZERO) > 0) {
        BigDecimal cap = money(netBeforeDeductions.multiply(d.maxPercentOfNet).divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP));
        if (amt.compareTo(cap) > 0) {
          amt = cap;
          capNote.append(d.deductionCode).append(" giới hạn ").append(d.maxPercentOfNet).append("%; ");
        }
      }
      appliedDeductions = appliedDeductions.add(amt);
    }
    appliedDeductions = money(appliedDeductions);

    BigDecimal netPay = money(netBeforeDeductions.subtract(appliedDeductions));
    BigDecimal totalEmployerCost = money(gross.add(erSv));
    BigDecimal expectedNet = money(gross.subtract(tax).subtract(eeSv).subtract(appliedDeductions));
    BigDecimal variance = money(netPay.subtract(expectedNet));
    boolean balanced = variance.abs().compareTo(new BigDecimal("0.01")) <= 0;

    String anomalyFlag = "OK";
    String anomalyNotes = capNote.isEmpty() ? null : capNote.toString().trim();
    if ("BLOCKED".equalsIgnoreCase(res.resultStatus) || runHasOpenBlockers) {
      anomalyFlag = "UNVERIFIED_SV_OR_TAX";
      anomalyNotes = "Còn dữ liệu thuế hoặc bảo hiểm chưa xác minh hoàn chỉnh.";
    } else if (netPay.compareTo(BigDecimal.ZERO) < 0) {
      anomalyFlag = "NEGATIVE_NET";
      anomalyNotes = "Lương ròng âm do tổng khấu trừ vượt thu nhập sau thuế và BHXH.";
    } else if (gross.compareTo(BigDecimal.ZERO) == 0) {
      anomalyFlag = "ZERO_GROSS";
      anomalyNotes = "Không phát sinh thu nhập gộp trong kỳ.";
    } else if (netBeforeDeductions.compareTo(BigDecimal.ZERO) > 0
      && appliedDeductions.compareTo(netBeforeDeductions.multiply(new BigDecimal("0.40"))) > 0) {
      anomalyFlag = "HIGH_DEDUCTION";
      anomalyNotes = "Tổng khấu trừ vượt 40% thu nhập sau thuế & BHXH.";
    }

    res.otherDeductionsEur = appliedDeductions;
    res.netPayEur = netPay;

    PayrollNetResultEntity nr = em.createQuery(
      "select n from PayrollNetResultEntity n where n.payrollRunId=:rid and n.employeeId=:eid",
      PayrollNetResultEntity.class
    ).setParameter("rid", res.payrollRunId).setParameter("eid", res.employeeId).setMaxResults(1).getResultStream().findFirst().orElse(null);
    if (nr == null) {
      nr = new PayrollNetResultEntity();
      nr.payrollRunId = res.payrollRunId;
      nr.periodId = period.periodId;
      nr.employeeId = res.employeeId;
      em.persist(nr);
    }
    nr.grossPayEur = gross;
    nr.incomeTaxEur = tax;
    nr.employeeSvEur = eeSv;
    nr.approvedDeductionsEur = appliedDeductions;
    nr.employerSvEur = erSv;
    nr.netPayEur = netPay;
    nr.totalEmployerCostEur = totalEmployerCost;
    nr.balanceVarianceEur = variance;
    nr.isBalanced = balanced;
    nr.anomalyFlag = anomalyFlag;
    nr.anomalyNotes = anomalyNotes;
    nr.calculatedByUserId = access.actorId();
    nr.calculatedAtUtc = Instant.now();
    return nr;
  }

  public List<PayslipDto> issuePayslipsForRun(IssuePayslipsInput in) {
    access.require("payroll.write");
    if (in == null || in.payrollRunId() == null) bad("Entgeltlauf ist erforderlich.");
    PayrollRunEntity run = em.find(PayrollRunEntity.class, in.payrollRunId());
    if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltlauf nicht gefunden.");
    PayrollPeriodEntity period = em.find(PayrollPeriodEntity.class, run.periodId);
    if (period == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Abrechnungsperiode nicht gefunden.");
    access.entity(period.legalEntityId);

    // Ensure Net calculation is up to date before issuing immutable payslips
    calculateNetPay(run.payrollRunId);

    LegalEntity legalEntity = db.find(LegalEntity.class, period.legalEntityId);
    String legalEntityName = legalEntity != null ? legalEntity.name : period.legalEntityId;
    boolean notify = in.notifyEmployees() == null || in.notifyEmployees();

    List<PayrollEmployeeResultEntity> empResults = em.createQuery(
      "select r from PayrollEmployeeResultEntity r where r.payrollRunId=:rid order by r.resultId asc",
      PayrollEmployeeResultEntity.class
    ).setParameter("rid", run.payrollRunId).getResultList();

    List<PayslipDto> issuedList = new ArrayList<>();
    for (PayrollEmployeeResultEntity res : empResults) {
      // Skip if an active ISSUED immutable version already exists for this resultId
      Optional<PayslipEntity> activeExisting = em.createQuery(
        "select p from PayslipEntity p where p.resultId=:resId and p.issueStatus='ISSUED'", PayslipEntity.class
      ).setParameter("resId", res.resultId).setMaxResults(1).getResultStream().findFirst();
      if (activeExisting.isPresent()) {
        issuedList.add(toPayslipDto(activeExisting.get(), true));
        continue;
      }

      // Remove any pre-issued placeholder rows (`NOT_ISSUED`) for that resultId before issuing clean v1
      List<PayslipEntity> notIssuedPlaceholders = em.createQuery(
        "select p from PayslipEntity p where p.resultId=:resId and p.issueStatus='NOT_ISSUED'", PayslipEntity.class
      ).setParameter("resId", res.resultId).getResultList();
      for (PayslipEntity ph : notIssuedPlaceholders) em.remove(ph);
      em.flush();

      Integer maxVer = em.createQuery(
        "select coalesce(max(p.versionNumber), 0) from PayslipEntity p where p.resultId=:resId", Integer.class
      ).setParameter("resId", res.resultId).getSingleResult();
      int nextVer = (maxVer == null ? 0 : maxVer) + 1;

      PayslipEntity ps = buildImmutablePayslip(res, run, period, legalEntityName, nextVer);
      recordPayslipRevision(ps.payslipId, null, "INITIAL_ISSUE", "Phát hành phiếu lương chính thức kỳ " + period.periodCode);
      if (notify) {
        dispatchSafePayslipNotification(ps.employeeId, period.periodCode, false);
      }
      issuedList.add(toPayslipDto(ps, true));
    }

    em.flush();
    auth.audit(auth.current(), "PAYSLIPS_ISSUED", run.payrollRunId.toString(), null, period.periodCode + " · count=" + issuedList.size());
    return issuedList;
  }

  public PayslipDto revisePayslip(Long payslipId, RevisePayslipInput in) {
    access.require("payroll.write");
    PayslipEntity oldPs = em.find(PayslipEntity.class, payslipId);
    if (oldPs == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltnachweis nicht gefunden.");
    PayrollRunEntity run = oldPs.payrollRunId == null ? null : em.find(PayrollRunEntity.class, oldPs.payrollRunId);
    PayrollPeriodEntity period = oldPs.periodId == null ? null : em.find(PayrollPeriodEntity.class, oldPs.periodId);
    String entityId = period != null ? period.legalEntityId : (run != null ? run.legalEntityId : null);
    if (entityId != null) access.entity(entityId);

    if (!"ISSUED".equalsIgnoreCase(oldPs.issueStatus)) {
      conflict("Nur aktuell gültige Entgeltnachweise (ISSUED) können storniert oder korrigiert werden.");
    }
    String revType = in == null || in.revisionType() == null ? "CORRECTION_REISSUE" : in.revisionType().trim().toUpperCase(Locale.ROOT);
    if (!List.of("CORRECTION_REISSUE", "VOID_CANCEL").contains(revType)) bad("Ungültiger Korrekturtyp.");
    String reason = in == null || in.reason() == null ? "" : in.reason().trim();
    if (reason.length() < 10) bad("Bitte geben Sie eine Begründung mit mindestens 10 Zeichen an.");

    if ("VOID_CANCEL".equals(revType)) {
      oldPs.issueStatus = "CANCELLED";
      recordPayslipRevision(oldPs.payslipId, null, "VOID_CANCEL", reason);
      em.flush();
      auth.audit(auth.current(), "PAYSLIP_CANCELLED", payslipId.toString(), null, reason);
      return toPayslipDto(oldPs, true);
    }

    // CORRECTION_REISSUE: Recompute Net Pay from current tax / SV / approved deductions, supersede old immutable doc, issue v+1
    PayrollEmployeeResultEntity res = em.find(PayrollEmployeeResultEntity.class, oldPs.resultId);
    if (res == null || period == null || run == null) conflict("Zugehöriges Abrechnungsergebnis nicht gefunden.");

    long openBlockers = em.createQuery(
      "select count(v) from PayrollValidationEntity v where v.payrollRunId=:rid and v.severity='BLOCKER' and v.status='OPEN'",
      Long.class
    ).setParameter("rid", run.payrollRunId).getSingleResult();
    computeNetForEmployeeResult(res, period, openBlockers > 0);

    LegalEntity legalEntity = db.find(LegalEntity.class, period.legalEntityId);
    String legalEntityName = legalEntity != null ? legalEntity.name : period.legalEntityId;
    int nextVer = (oldPs.versionNumber == null ? 1 : oldPs.versionNumber) + 1;

    PayslipEntity replacement = buildImmutablePayslip(res, run, period, legalEntityName, nextVer);
    oldPs.issueStatus = "SUPERSEDED";
    oldPs.supersededByPayslipId = replacement.payslipId;

    recordPayslipRevision(replacement.payslipId, oldPs.payslipId, "CORRECTION_REISSUE", reason);
    dispatchSafePayslipNotification(replacement.employeeId, period.periodCode, true);
    em.flush();

    auth.audit(auth.current(), "PAYSLIP_REVISED", replacement.payslipId.toString(), null, "v" + nextVer + " · " + reason);
    return toPayslipDto(replacement, true);
  }

  public List<PayslipDto> myPayslips() {
    Long selfEmpId = access.selfEmployee();
    if (selfEmpId == null) return List.of();
    List<PayslipEntity> list = em.createQuery(
      "select p from PayslipEntity p where p.employeeId=:eid and p.issueStatus<>'NOT_ISSUED' order by p.periodId desc, p.versionNumber desc, p.payslipId desc",
      PayslipEntity.class
    ).setParameter("eid", selfEmpId).getResultList();
    return list.stream().map(p -> toPayslipDto(p, true)).toList();
  }

  public PayslipDto viewPayslip(Long payslipId, HttpServletRequest req) {
    PayslipEntity p = authorizePayslipAccess(payslipId);
    logAccess(p, "VIEW", req);
    return toPayslipDto(p, true);
  }

  public record DocumentPayload(String filename, String htmlContent) {}

  public DocumentPayload downloadPayslipDocument(Long payslipId, HttpServletRequest req) {
    PayslipEntity p = authorizePayslipAccess(payslipId);
    logAccess(p, "DOWNLOAD", req);
    PayslipDto dto = toPayslipDto(p, true);
    String html = buildEntgeltbescheinigungHtml(dto);
    String safeNum = dto.payslipNumber().replaceAll("[^A-Za-z0-9._-]", "_");
    return new DocumentPayload("Entgeltbescheinigung-" + safeNum + ".html", html);
  }

  private PayslipEntity authorizePayslipAccess(Long payslipId) {
    PayslipEntity p = em.find(PayslipEntity.class, payslipId);
    if (p == null || "NOT_ISSUED".equals(p.issueStatus)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltnachweis nicht gefunden.");
    }
    Long selfEmpId = access.selfEmployee();
    if (selfEmpId != null && selfEmpId.equals(p.employeeId)) {
      return p; // Owner can always inspect & download their own payslip
    }
    if (access.permissions(auth.current()).contains("payroll.read")) {
      PayrollPeriodEntity period = p.periodId == null ? null : em.find(PayrollPeriodEntity.class, p.periodId);
      if (period != null) access.entity(period.legalEntityId);
      return p;
    }
    AuthService.forbidden();
    return p;
  }

  private void logAccess(PayslipEntity p, String actionType, HttpServletRequest req) {
    PayslipAccessLogEntity log = new PayslipAccessLogEntity();
    log.payslipId = p.payslipId;
    log.employeeId = p.employeeId;
    log.actorUserId = access.actorId();
    log.actionType = actionType;
    log.ipAddress = req != null ? req.getRemoteAddr() : null;
    String ua = req != null ? req.getHeader("User-Agent") : null;
    log.userAgent = ua != null && ua.length() > 235 ? ua.substring(0, 235) : ua;
    em.persist(log);
    em.flush();
  }

  private PayslipEntity buildImmutablePayslip(
    PayrollEmployeeResultEntity res,
    PayrollRunEntity run,
    PayrollPeriodEntity period,
    String legalEntityName,
    int version
  ) {
    EmployeeEntity emp = em.find(EmployeeEntity.class, res.employeeId);
    EmployeeTaxProfileEntity taxProfile = resolveTaxProfile(res.employeeId, period.periodStart, period.periodEnd);
    EmployeeInsuranceProfileEntity svProfile = resolveInsuranceProfile(res.employeeId, period.periodStart, period.periodEnd);

    String empCode = emp != null ? emp.employeeCode : "E" + res.employeeId;
    String baseNum = "ENTG-" + period.periodCode + "-" + empCode + "-R" + run.runNumber + "-V" + version;

    PayslipEntity ps = new PayslipEntity();
    ps.resultId = res.resultId;
    ps.payrollRunId = run.payrollRunId;
    ps.periodId = period.periodId;
    ps.employeeId = res.employeeId;
    ps.versionNumber = version;
    ps.payslipNumber = baseNum;
    ps.issueStatus = "ISSUED";
    ps.issuedAtUtc = Instant.now();
    ps.legalEntityName = legalEntityName;
    ps.employeeNameSnapshot = emp != null ? emp.displayName : "#" + res.employeeId;
    ps.employeeCodeSnapshot = empCode;
    ps.taxClassSnapshot = taxProfile != null ? taxProfile.taxClass : null;
    ps.insuranceCategorySnapshot = svProfile != null ? svProfile.insuranceCategory : null;
    ps.grossPayEur = money(res.grossPayEur);
    ps.incomeTaxEur = money(res.incomeTaxEur);
    ps.employeeSvEur = money(res.employeeSocialContributionsEur);
    ps.deductionsEur = money(res.otherDeductionsEur);
    ps.employerSvEur = money(res.employerSocialContributionsEur);
    ps.netPayEur = money(res.netPayEur);
    ps.isImmutable = true;
    ps.issuedByUserId = access.actorId();
    em.persist(ps);
    em.flush();
    ps.documentObjectKey = "/api/v1/payslips/" + ps.payslipId + "/document";

    // Section 1: Gross Earnings (from PayrollItemEntity)
    for (PayrollItemEntity item : em.createQuery(
      "select i from PayrollItemEntity i where i.resultId=:resId order by i.itemId asc", PayrollItemEntity.class
    ).setParameter("resId", res.resultId).getResultList()) {
      addPayslipItem(ps.payslipId, "EARNING", item.itemCode, item.description, item.description,
        item.quantity, item.rateEur, money(item.amountEur), item.incomeTaxTreatment, item.socialInsuranceTreatment);
    }

    // Section 2: Taxes (latest TaxCalculationRun for this payrollRun)
    Long latestTaxRunId = em.createQuery(
      "select max(t.taxRunId) from TaxCalculationRunEntity t where t.payrollRunId=:rid", Long.class
    ).setParameter("rid", run.payrollRunId).getSingleResult();
    if (latestTaxRunId != null) {
      for (PayrollTaxItemEntity ti : em.createQuery(
        "select i from PayrollTaxItemEntity i where i.taxRunId=:tid and i.employeeId=:eid order by i.taxItemId asc",
        PayrollTaxItemEntity.class
      ).setParameter("tid", latestTaxRunId).setParameter("eid", res.employeeId).getResultList()) {
        String labelVi = switch (ti.taxCategory) {
          case "LOHNSTEUER" -> "Thuế thu nhập Đức (Lohnsteuer)";
          case "SOLIDARITAETSZUSCHLAG" -> "Phụ thu đoàn kết (SolZ)";
          default -> "Thuế nhà thờ (Kirchensteuer)";
        };
        addPayslipItem(ps.payslipId, "TAX", ti.taxCategory, labelVi, ti.taxCategory + " (" + ti.papVersion + ")",
          BigDecimal.ONE, ti.amountEur, money(ti.amountEur).negate(), ti.papVersion, null);
      }
    }

    // Section 3: Employee Social Insurance Contributions
    for (SvContributionDetailEntity sv : em.createQuery(
      "select s from SvContributionDetailEntity s where s.payrollRunId=:rid and s.employeeId=:eid order by s.svDetailId asc",
      SvContributionDetailEntity.class
    ).setParameter("rid", run.payrollRunId).setParameter("eid", res.employeeId).getResultList()) {
      addPayslipItem(ps.payslipId, "SOCIAL_INSURANCE", sv.branchType,
        sv.calculationNote != null ? sv.calculationNote : "BHXH (" + sv.branchType + ")",
        "SV-Arbeitnehmeranteil " + sv.branchType,
        BigDecimal.ONE, sv.appliedRate, money(sv.amountEur).negate(), null, sv.ruleVersion);
    }

    // Section 4: Approved Deductions
    PayrollNetResultEntity netRow = em.createQuery(
      "select n from PayrollNetResultEntity n where n.payrollRunId=:rid and n.employeeId=:eid", PayrollNetResultEntity.class
    ).setParameter("rid", run.payrollRunId).setParameter("eid", res.employeeId).setMaxResults(1).getResultStream().findFirst().orElse(null);
    BigDecimal netBeforeDed = ps.grossPayEur.subtract(ps.incomeTaxEur).subtract(ps.employeeSvEur);
    for (EmployeeDeductionEntity d : findApplicableApprovedDeductions(res.employeeId, period)) {
      BigDecimal amt = money(d.amountEur);
      if (d.maxPercentOfNet != null && netBeforeDed.compareTo(BigDecimal.ZERO) > 0) {
        BigDecimal cap = money(netBeforeDed.multiply(d.maxPercentOfNet).divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP));
        amt = amt.min(cap);
      }
      if (amt.compareTo(BigDecimal.ZERO) > 0) {
        addPayslipItem(ps.payslipId, "DEDUCTION", d.deductionCode,
          d.description + " (" + d.legalBasis + ")", d.description,
          BigDecimal.ONE, amt, amt.negate(), null, "APPROVED");
      }
    }

    // Section 5: Employer SV Contributions (Accounting / Informational block — NOT deducted from Net Pay)
    for (EmployerContributionDetailEntity er : em.createQuery(
      "select e from EmployerContributionDetailEntity e where e.payrollRunId=:rid and e.employeeId=:eid order by e.employerSvId asc",
      EmployerContributionDetailEntity.class
    ).setParameter("rid", run.payrollRunId).setParameter("eid", res.employeeId).getResultList()) {
      addPayslipItem(ps.payslipId, "EMPLOYER_CONTRIBUTION", er.branchType,
        er.calculationNote != null ? er.calculationNote : "Phần DN đóng (" + er.branchType + ")",
        "SV-Arbeitgeberanteil " + er.branchType,
        BigDecimal.ONE, er.appliedRate, money(er.amountEur), null, er.ruleVersion);
    }

    if (netRow != null && netRow.anomalyNotes != null) {
      // already attached on net result
    }
    return ps;
  }

  private void addPayslipItem(
    Long payslipId, String section, String code, String labelVi, String labelDe,
    BigDecimal qty, BigDecimal rate, BigDecimal amount, String taxTr, String svTr
  ) {
    PayslipItemEntity it = new PayslipItemEntity();
    it.payslipId = payslipId;
    it.section = section;
    it.itemCode = code;
    it.labelVi = labelVi;
    it.labelDe = labelDe;
    it.quantity = qty;
    it.rateEur = rate;
    it.amountEur = money(amount);
    it.taxTreatment = taxTr;
    it.svTreatment = svTr;
    em.persist(it);
  }

  private void recordPayslipRevision(Long payslipId, Long previousPayslipId, String type, String reason) {
    PayslipRevisionEntity rev = new PayslipRevisionEntity();
    rev.payslipId = payslipId;
    rev.previousPayslipId = previousPayslipId;
    rev.revisionType = type;
    rev.reason = reason;
    rev.actorUserId = access.actorId();
    em.persist(rev);
  }

  private void dispatchSafePayslipNotification(Long employeeId, String periodCode, boolean isRevision) {
    if (employeeId == null) return;
    String title = isRevision
      ? "Phiếu lương điều chỉnh mới kỳ " + periodCode
      : "Phiếu lương kỳ " + periodCode + " đã phát hành";
    String message = isRevision
      ? "Phiên bản điều chỉnh của phiếu lương điện tử kỳ " + periodCode + " đã sẵn sàng. Vui lòng đăng nhập Cổng nhân viên để xem và tải về."
      : "Phiếu lương điện tử kỳ " + periodCode + " đã sẵn sàng. Vui lòng đăng nhập Cổng nhân viên để xem và tải về.";
    // Strict F12.04 privacy guardrail: verify notification never embeds salary figures or EUR currency!
    if (containsSensitiveContent(title + " " + message)) {
      throw new IllegalStateException("Notification privacy violation prevented.");
    }
    NotificationEntity n = new NotificationEntity();
    n.recipientUserId = employeeId;
    n.notificationType = isRevision ? "PAYSLIP_REVISED" : "PAYSLIP_PUBLISHED";
    n.title = title;
    n.message = message;
    n.status = "UNREAD";
    em.persist(n);
  }

  public static boolean containsSensitiveContent(String text) {
    if (text == null) return false;
    String lower = text.toLowerCase(Locale.ROOT);
    return lower.contains("eur") || text.contains("€") || lower.matches(".*\\d+[.,]\\d{2}.*");
  }

  private List<EmployeeDeductionEntity> findApplicableApprovedDeductions(Long employeeId, PayrollPeriodEntity period) {
    List<EmployeeDeductionEntity> allApproved = em.createQuery(
      "select d from EmployeeDeductionEntity d where d.employeeId=:eid and d.approvalStatus='APPROVED' order by d.deductionId asc",
      EmployeeDeductionEntity.class
    ).setParameter("eid", employeeId).getResultList();
    List<EmployeeDeductionEntity> matching = new ArrayList<>();
    for (EmployeeDeductionEntity d : allApproved) {
      if (d.targetPeriodId != null) {
        if (d.targetPeriodId.equals(period.periodId)) matching.add(d);
      } else if (d.validFrom != null && !d.validFrom.isAfter(period.periodEnd)
        && (d.validTo == null || !d.validTo.isBefore(period.periodStart))) {
        matching.add(d);
      }
    }
    return matching;
  }

  private EmployeeTaxProfileEntity resolveTaxProfile(Long employeeId, LocalDate pStart, LocalDate pEnd) {
    return em.createQuery(
      "select p from EmployeeTaxProfileEntity p where p.employeeId=:eid and p.verificationStatus<>'REJECTED' and p.validFrom<=:pEnd and (p.validTo is null or p.validTo>=:pStart) order by p.validFrom desc, p.versionNumber desc",
      EmployeeTaxProfileEntity.class
    ).setParameter("eid", employeeId).setParameter("pEnd", pEnd).setParameter("pStart", pStart).setMaxResults(1).getResultStream().findFirst().orElse(null);
  }

  private EmployeeInsuranceProfileEntity resolveInsuranceProfile(Long employeeId, LocalDate pStart, LocalDate pEnd) {
    return em.createQuery(
      "select p from EmployeeInsuranceProfileEntity p where p.employeeId=:eid and p.verificationStatus<>'REJECTED' and p.validFrom<=:pEnd and (p.validTo is null or p.validTo>=:pStart) order by p.validFrom desc, p.insuranceProfileId desc",
      EmployeeInsuranceProfileEntity.class
    ).setParameter("eid", employeeId).setParameter("pEnd", pEnd).setParameter("pStart", pStart).setMaxResults(1).getResultStream().findFirst().orElse(null);
  }

  private PayslipDto toPayslipDto(PayslipEntity p, boolean includeDetails) {
    PayrollPeriodEntity period = p.periodId == null ? null : em.find(PayrollPeriodEntity.class, p.periodId);
    List<PayslipItemDto> items = !includeDetails ? List.of() : em.createQuery(
      "select i from PayslipItemEntity i where i.payslipId=:pid order by i.payslipItemId asc", PayslipItemEntity.class
    ).setParameter("pid", p.payslipId).getResultList().stream().map(i -> new PayslipItemDto(
      i.payslipItemId, i.section, i.itemCode, i.labelVi, i.labelDe,
      i.quantity, i.rateEur, i.amountEur, i.taxTreatment, i.svTreatment
    )).toList();

    List<PayslipRevisionDto> revs = !includeDetails ? List.of() : em.createQuery(
      "select r from PayslipRevisionEntity r where r.payslipId=:pid or r.previousPayslipId=:pid order by r.revisionId desc",
      PayslipRevisionEntity.class
    ).setParameter("pid", p.payslipId).getResultList().stream().map(r -> new PayslipRevisionDto(
      r.revisionId, r.payslipId, r.previousPayslipId, r.revisionType, r.reason, r.actorUserId, r.createdAtUtc
    )).toList();

    return new PayslipDto(
      p.payslipId, p.resultId, p.payrollRunId, p.periodId,
      period != null ? period.periodCode : "",
      p.employeeId, p.employeeCodeSnapshot, p.employeeNameSnapshot, p.legalEntityName,
      p.payslipNumber, p.versionNumber, p.issueStatus,
      p.taxClassSnapshot, p.insuranceCategorySnapshot,
      p.grossPayEur, p.incomeTaxEur, p.employeeSvEur, p.deductionsEur, p.employerSvEur, p.netPayEur,
      p.isImmutable, p.supersededByPayslipId, p.issuedByUserId, p.issuedAtUtc,
      items, revs
    );
  }

  private NetResultDto toNetDto(PayrollNetResultEntity n, EmployeeEntity emp) {
    PayrollPeriodEntity p = em.find(PayrollPeriodEntity.class, n.periodId);
    return new NetResultDto(
      n.netResultId, n.payrollRunId, n.periodId,
      p != null ? p.periodCode : String.valueOf(n.periodId),
      n.employeeId,
      emp != null ? emp.employeeCode : "#" + n.employeeId,
      emp != null ? emp.displayName : "#" + n.employeeId,
      n.grossPayEur, n.incomeTaxEur, n.employeeSvEur, n.approvedDeductionsEur,
      n.employerSvEur, n.netPayEur, n.totalEmployerCostEur, n.balanceVarianceEur,
      n.isBalanced, n.anomalyFlag, n.anomalyNotes, n.calculatedAtUtc
    );
  }

  private String buildEntgeltbescheinigungHtml(PayslipDto d) {
    StringBuilder rowsHtml = new StringBuilder();
    for (PayslipItemDto it : d.items()) {
      rowsHtml.append("<tr><td>").append(HtmlUtils.htmlEscape(it.section())).append("</td><td>")
        .append(HtmlUtils.htmlEscape(it.labelDe() != null ? it.labelDe() : it.labelVi())).append("</td><td>")
        .append(it.quantity() != null ? it.quantity().setScale(2, RoundingMode.HALF_UP) : "1.00")
        .append("</td><td style='text-align:right;font-weight:600'>")
        .append(money(it.amountEur()).toPlainString()).append(" EUR</td></tr>");
    }
    return """
      <!doctype html>
      <html lang="de"><head><meta charset="utf-8"/>
      <title>Entgeltbescheinigung %s</title>
      <style>
      body{font-family:system-ui,-apple-system,sans-serif;max-width:860px;margin:28px auto;color:#111;line-height:1.45}
      h1{font-size:20px;margin:0 0 4px} .meta{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin:16px 0;padding:14px;border:1px solid #d4d4d8;border-radius:8px;background:#fafafa}
      table{width:100%%;border-collapse:collapse;margin:16px 0} th,td{border-bottom:1px solid #e4e4e7;padding:8px 10px;text-align:left;font-size:13px}
      th{background:#f4f4f5;font-weight:600} .totals{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;margin-top:18px}
      .card{padding:12px;border:1px solid #d4d4d8;border-radius:8px} .net{background:#ecfdf5;border-color:#6ee7b7}
      </style></head><body>
      <h1>Entgeltbescheinigung · Phiếu lương điện tử</h1>
      <div><strong>%s</strong> · Mã số: <code>%s</code> · Phiên bản v%d (%s)</div>
      <div class="meta">
        <div><strong>Nhân viên:</strong> %s (%s)<br/><strong>Kỳ lương:</strong> %s</div>
        <div><strong>Bậc thuế:</strong> %s<br/><strong>Nhóm BHXH:</strong> %s</div>
      </div>
      <table><thead><tr><th>Nhóm</th><th>Khoản mục</th><th>Số lượng</th><th style="text-align:right">Số tiền (EUR)</th></tr></thead><tbody>%s</tbody></table>
      <div class="totals">
        <div class="card"><div>Tổng Gross</div><strong>%s EUR</strong></div>
        <div class="card"><div>Thuế &amp; BHXH NV &amp; Khấu trừ</div><strong>%s EUR</strong></div>
        <div class="card net"><div>Thực nhận (Net Pay)</div><strong>%s EUR</strong></div>
      </div>
      <p style="font-size:12px;color:#52525b;margin-top:16px">Thông tin kế toán doanh nghiệp: Phần BHXH doanh nghiệp đóng = %s EUR (không trừ vào thực nhận). Chứng từ điện tử bất biến (§ 108 GewO).</p>
      </body></html>
      """.formatted(
        HtmlUtils.htmlEscape(d.payslipNumber()),
        HtmlUtils.htmlEscape(d.legalEntityName() != null ? d.legalEntityName() : ""),
        HtmlUtils.htmlEscape(d.payslipNumber()),
        d.versionNumber(),
        HtmlUtils.htmlEscape(d.issueStatus()),
        HtmlUtils.htmlEscape(d.employeeNameSnapshot() != null ? d.employeeNameSnapshot() : ""),
        HtmlUtils.htmlEscape(d.employeeCodeSnapshot() != null ? d.employeeCodeSnapshot() : ""),
        HtmlUtils.htmlEscape(d.periodCode()),
        d.taxClassSnapshot() != null ? "Steuerklasse " + d.taxClassSnapshot() : "—",
        HtmlUtils.htmlEscape(d.insuranceCategorySnapshot() != null ? d.insuranceCategorySnapshot() : "—"),
        rowsHtml.toString(),
        money(d.grossPayEur()).toPlainString(),
        money(d.incomeTaxEur().add(d.employeeSvEur()).add(d.deductionsEur())).toPlainString(),
        money(d.netPayEur()).toPlainString(),
        money(d.employerSvEur()).toPlainString()
      );
  }

  private List<String> resolveEntityIds(String requestedEntityId) {
    access.require("payroll.read");
    if (requestedEntityId != null && !requestedEntityId.isBlank() && !"ALL".equalsIgnoreCase(requestedEntityId)) {
      access.entity(requestedEntityId);
      return List.of(requestedEntityId);
    }
    List<String> scoped = access.scopedEntityIds();
    if (scoped.isEmpty()) {
      return db.all(LegalEntity.class).stream().filter(e -> access.entity(auth.current(), e.id)).map(e -> e.id).toList();
    }
    return scoped;
  }

  private Map<Long, EmployeeEntity> loadEmployees(List<String> entityIds) {
    if (entityIds.isEmpty()) return Map.of();
    Map<Long, EmployeeEntity> map = new LinkedHashMap<>();
    for (EmployeeEntity e : em.createQuery(
      "select e from EmployeeEntity e where e.legalEntityId in :eids order by e.employeeCode asc", EmployeeEntity.class
    ).setParameter("eids", entityIds).getResultList()) {
      map.put(e.employeeId, e);
    }
    return map;
  }
}
