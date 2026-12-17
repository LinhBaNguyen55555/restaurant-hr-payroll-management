package com.restaurant.hrpayroll.service;

import static com.restaurant.hrpayroll.entity.Domain.*;

import com.restaurant.hrpayroll.entity.*;
import com.restaurant.hrpayroll.repository.Store;
import jakarta.persistence.EntityManager;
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
public class SocialInsuranceService {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
  private static final BigDecimal TWO = new BigDecimal("2");
  private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
  private static final BigDecimal SFN_ESTG_HOURLY_CAP_EUR = new BigDecimal("50.00");

  @PersistenceContext
  private EntityManager em;

  private final Store db;
  private final Access access;
  private final AuthService auth;

  public SocialInsuranceService(Store db, Access access, AuthService auth) {
    this.db = db;
    this.access = access;
    this.auth = auth;
  }

  public record FundInput(String fundCode, String fundDisplayName, String fundType, BigDecimal additionalContributionRate) {}

  public record InsuranceProfileInput(
    Long employeeId,
    Long fundId,
    LocalDate validFrom,
    LocalDate validTo,
    String insuranceCategory,
    String pensionCategory,
    String unemploymentCategory,
    String careInsuranceCategory,
    String verificationStatus,
    String legalBasis,
    Boolean isChildlessSurcharge,
    Integer eligibleChildrenCount,
    BigDecimal kvAdditionalRateOverride,
    Boolean rvExemptionMinijob,
    String notes
  ) {}

  public record SvRuleInput(
    String ruleCode,
    String ruleVersion,
    Integer validYear,
    LocalDate effectiveFrom,
    LocalDate effectiveTo,
    BigDecimal kvGeneralRate,
    BigDecimal kvReducedRate,
    BigDecimal defaultKvAdditionalRate,
    BigDecimal pvBaseRate,
    BigDecimal pvChildlessSurchargeRate,
    BigDecimal pvChildDiscountPerChild,
    BigDecimal rvRate,
    BigDecimal avRate,
    BigDecimal u1Rate,
    BigDecimal u2Rate,
    BigDecimal insolvencyU3Rate,
    BigDecimal minijobKvEmployerFlatRate,
    BigDecimal minijobRvEmployerFlatRate,
    BigDecimal minijobRvEmployeeTopupRate,
    BigDecimal bbgKvPvMonthlyEur,
    BigDecimal bbgRvAvMonthlyEur,
    BigDecimal minijobThresholdEur,
    BigDecimal midijobUpperEur,
    BigDecimal midijobFactorF,
    BigDecimal sfnSvevHourlyCapEur,
    String sourceReference
  ) {}

  public record DeductionInput(
    Long employeeId,
    String deductionCode,
    String deductionCategory,
    String description,
    String legalBasis,
    BigDecimal amountEur,
    BigDecimal maxPercentOfNet,
    LocalDate validFrom,
    LocalDate validTo,
    Long targetPeriodId
  ) {}

  public record DeductionDecisionInput(String reason) {}

  public record CalculateSvInput(Long payrollRunId, String ruleVersion) {}

  public record InsuranceProfileDto(
    Long insuranceProfileId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String legalEntityId,
    Long fundId,
    String fundCode,
    String fundDisplayName,
    BigDecimal fundAdditionalRate,
    LocalDate validFrom,
    LocalDate validTo,
    String insuranceCategory,
    String pensionCategory,
    String unemploymentCategory,
    String careInsuranceCategory,
    String verificationStatus,
    String legalBasis,
    Boolean isChildlessSurcharge,
    Integer eligibleChildrenCount,
    BigDecimal kvAdditionalRateOverride,
    Boolean rvExemptionMinijob,
    String notes
  ) {}

  public record ContributionDetailDto(
    Long id,
    Long payrollRunId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String ruleVersion,
    String branchType,
    BigDecimal assessmentBaseEur,
    BigDecimal appliedRate,
    BigDecimal amountEur,
    BigDecimal capAppliedEur,
    String calculationNote
  ) {}

  public record SvTaxReconciliationDto(
    Long reconId,
    Long payrollRunId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String itemCode,
    BigDecimal grossAmountEur,
    BigDecimal taxExemptAmountEur,
    BigDecimal svExemptAmountEur,
    BigDecimal taxExemptButSvSubjectEur,
    BigDecimal svevCapEur,
    String explanationVi,
    String explanationDe,
    String legalBasis
  ) {}

  public record EmployeeDeductionDto(
    Long deductionId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String deductionCode,
    String deductionCategory,
    String description,
    String legalBasis,
    BigDecimal amountEur,
    BigDecimal maxPercentOfNet,
    LocalDate validFrom,
    LocalDate validTo,
    Long targetPeriodId,
    String approvalStatus,
    String approvedByUserId,
    Instant approvedAtUtc,
    String rejectionReason
  ) {}

  public record SvEmployeeSummaryDto(
    Long employeeId,
    String employeeCode,
    String employeeName,
    String insuranceCategory,
    BigDecimal totalEmployeeSvEur,
    BigDecimal totalEmployerSvEur
  ) {}

  public record SvRunResultDto(
    Long payrollRunId,
    String periodCode,
    String ruleVersion,
    BigDecimal totalEmployeeSvEur,
    BigDecimal totalEmployerSvEur,
    BigDecimal totalTaxExemptButSvSubjectEur,
    List<SvEmployeeSummaryDto> employeeSummaries,
    List<ContributionDetailDto> employeeContributions,
    List<ContributionDetailDto> employerContributions,
    List<SvTaxReconciliationDto> reconciliations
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

  public void ensureSvReferenceDefaults() {
    seedFundIfMissing("TK", "Techniker Krankenkasse (TK)", "STATUTORY", "APPROVED", "0.0245");
    seedFundIfMissing("AOK-BW", "AOK Baden-Württemberg", "STATUTORY", "APPROVED", "0.0260");
    seedFundIfMissing("BARMER", "BARMER Ersatzkasse", "STATUTORY", "APPROVED", "0.0329");
    seedFundIfMissing("KNAPPSCHAFT", "Minijob-Zentrale (Knappschaft)", "MINIJOB_CENTRAL", "APPROVED", "0.0000");
    seedFundIfMissing("PKV-STD", "Private Krankenversicherung", "PRIVATE", "APPROVED", "0.0000");

    seedRuleIfMissing(
      "DE_SV_2025", "SV_2025_V1", 2025, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31),
      "0.1460", "0.1400", "0.0250", "0.0360", "0.0060", "0.0025",
      "0.1860", "0.0260", "0.0110", "0.0024", "0.0015",
      "0.1300", "0.1500", "0.0360",
      "5512.50", "8050.00", "556.00", "2000.00", "0.6619", "25.00",
      "SGB IV / SGB V / SGB VI / SGB XI / § 1 SvEV (2025)"
    );
    seedRuleIfMissing(
      "DE_SV_2026", "SV_2026_V1", 2026, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31),
      "0.1460", "0.1400", "0.0290", "0.0360", "0.0060", "0.0025",
      "0.1860", "0.0260", "0.0110", "0.0024", "0.0015",
      "0.1300", "0.1500", "0.0360",
      "5812.50", "8450.00", "603.00", "2000.00", "0.6683", "25.00",
      "SGB IV / SGB V / SGB VI / SGB XI / § 1 SvEV (2026)"
    );
    seedRuleIfMissing(
      "DE_SV_2027", "SV_2027_V1", 2027, LocalDate.of(2027, 1, 1), null,
      "0.1460", "0.1400", "0.0300", "0.0360", "0.0060", "0.0025",
      "0.1860", "0.0260", "0.0110", "0.0024", "0.0015",
      "0.1300", "0.1500", "0.0360",
      "6000.00", "8700.00", "633.00", "2000.00", "0.6750", "25.00",
      "SGB IV / § 1 SvEV (2027)"
    );
    em.flush();
  }

  private void seedFundIfMissing(String code, String name, String type, String status, String rate) {
    long cnt = em.createQuery(
      "select count(f) from HealthInsuranceFundEntity f where upper(f.fundCode)=:code", Long.class
    ).setParameter("code", code).getSingleResult();
    if (cnt == 0) {
      HealthInsuranceFundEntity f = new HealthInsuranceFundEntity();
      f.fundCode = code;
      f.fundDisplayName = name;
      f.fundType = type;
      f.approvalStatus = status;
      f.additionalContributionRate = new BigDecimal(rate);
      em.persist(f);
    }
  }

  private void seedRuleIfMissing(
    String code, String version, int year, LocalDate from, LocalDate to,
    String kvGen, String kvRed, String kvAdd, String pvBase, String pvChildless, String pvChildDisc,
    String rv, String av, String u1, String u2, String u3,
    String mjKvEr, String mjRvEr, String mjRvEeTopup,
    String bbgKvPv, String bbgRvAv, String miniThresh, String midiUpper, String midiF, String svevCap,
    String sourceRef
  ) {
    long cnt = em.createQuery(
      "select count(r) from SocialInsuranceRuleEntity r where r.ruleCode=:c and r.ruleVersion=:v", Long.class
    ).setParameter("c", code).setParameter("v", version).getSingleResult();
    if (cnt == 0) {
      SocialInsuranceRuleEntity r = new SocialInsuranceRuleEntity();
      r.ruleCode = code;
      r.ruleVersion = version;
      r.validYear = year;
      r.effectiveFrom = from;
      r.effectiveTo = to;
      r.kvGeneralRate = new BigDecimal(kvGen);
      r.kvReducedRate = new BigDecimal(kvRed);
      r.defaultKvAdditionalRate = new BigDecimal(kvAdd);
      r.pvBaseRate = new BigDecimal(pvBase);
      r.pvChildlessSurchargeRate = new BigDecimal(pvChildless);
      r.pvChildDiscountPerChild = new BigDecimal(pvChildDisc);
      r.rvRate = new BigDecimal(rv);
      r.avRate = new BigDecimal(av);
      r.u1Rate = new BigDecimal(u1);
      r.u2Rate = new BigDecimal(u2);
      r.insolvencyU3Rate = new BigDecimal(u3);
      r.minijobKvEmployerFlatRate = new BigDecimal(mjKvEr);
      r.minijobRvEmployerFlatRate = new BigDecimal(mjRvEr);
      r.minijobRvEmployeeTopupRate = new BigDecimal(mjRvEeTopup);
      r.bbgKvPvMonthlyEur = new BigDecimal(bbgKvPv);
      r.bbgRvAvMonthlyEur = new BigDecimal(bbgRvAv);
      r.minijobThresholdEur = new BigDecimal(miniThresh);
      r.midijobUpperEur = new BigDecimal(midiUpper);
      r.midijobFactorF = new BigDecimal(midiF);
      r.sfnSvevHourlyCapEur = new BigDecimal(svevCap);
      r.validationStatus = "APPROVED";
      r.sourceReference = sourceRef;
      r.active = true;
      em.persist(r);
    }
  }

  public Map<String, Object> overview(String legalEntityId, Long payrollRunId) {
    List<String> entityIds = resolveEntityIds(legalEntityId);
    ensureSvReferenceDefaults();

    List<HealthInsuranceFundEntity> funds = em.createQuery(
      "select f from HealthInsuranceFundEntity f order by f.fundId asc", HealthInsuranceFundEntity.class
    ).getResultList();
    Map<Long, HealthInsuranceFundEntity> fundMap = new LinkedHashMap<>();
    for (HealthInsuranceFundEntity f : funds) fundMap.put(f.fundId, f);

    List<SocialInsuranceRuleEntity> rules = em.createQuery(
      "select r from SocialInsuranceRuleEntity r order by r.validYear desc, r.ruleId desc", SocialInsuranceRuleEntity.class
    ).getResultList();

    Map<Long, EmployeeEntity> empMap = loadEmployees(entityIds);
    Set<Long> empIds = empMap.keySet();

    List<InsuranceProfileDto> profiles = empIds.isEmpty() ? List.of() : em.createQuery(
      "select p from EmployeeInsuranceProfileEntity p where p.employeeId in :eids order by p.employeeId asc, p.validFrom desc, p.insuranceProfileId desc",
      EmployeeInsuranceProfileEntity.class
    ).setParameter("eids", empIds).getResultList().stream().map(p -> toProfileDto(p, empMap.get(p.employeeId), fundMap.get(p.fundId))).toList();

    List<EmployeeDeductionDto> deductions = empIds.isEmpty() ? List.of() : em.createQuery(
      "select d from EmployeeDeductionEntity d where d.employeeId in :eids order by d.deductionId desc",
      EmployeeDeductionEntity.class
    ).setParameter("eids", empIds).getResultList().stream().map(d -> toDeductionDto(d, empMap.get(d.employeeId))).toList();

    SvRunResultDto runResult = payrollRunId == null ? null : getSvRunDetailInternal(payrollRunId, empMap);

    return Map.of(
      "funds", funds,
      "rules", rules,
      "profiles", profiles,
      "deductions", deductions,
      "runResult", runResult != null ? runResult : Map.of()
    );
  }

  /** Creates a health insurance fund entry. */
  public HealthInsuranceFundEntity createFund(FundInput in) {
    access.require("payroll.write");
    HealthInsuranceFundEntity f = new HealthInsuranceFundEntity();
    applyFundFields(f, in, null);
    f.approvalStatus = "APPROVED";
    em.persist(f);
    em.flush();
    auth.audit(auth.current(), "SV_FUND_CREATED", f.fundId.toString(), null, f.fundCode);
    return f;
  }

  /** Updates a health insurance fund metadata and additional contribution rate. */
  public HealthInsuranceFundEntity updateFund(Long fundId, FundInput in) {
    access.require("payroll.write");
    HealthInsuranceFundEntity f = em.find(HealthInsuranceFundEntity.class, fundId);
    if (f == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy quỹ bảo hiểm y tế.");
    applyFundFields(f, in, fundId);
    em.flush();
    auth.audit(auth.current(), "SV_FUND_UPDATED", fundId.toString(), null, f.fundCode);
    return f;
  }

  /** Safely deletes a health insurance fund when unused by employee SV profiles. */
  public void deleteFund(Long fundId) {
    access.require("payroll.write");
    HealthInsuranceFundEntity f = em.find(HealthInsuranceFundEntity.class, fundId);
    if (f == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy quỹ bảo hiểm y tế.");
    long profileRefs = em.createQuery(
      "select count(p) from EmployeeInsuranceProfileEntity p where p.fundId=:fid", Long.class
    ).setParameter("fid", fundId).getSingleResult();
    if (profileRefs > 0) {
      throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Không thể xóa quỹ bảo hiểm y tế này vì đang có hồ sơ bảo hiểm nhân viên tham chiếu."
      );
    }
    em.remove(f);
    em.flush();
    auth.audit(auth.current(), "SV_FUND_DELETED", fundId.toString(), null, f.fundCode);
  }

  private void applyFundFields(HealthInsuranceFundEntity f, FundInput in, Long excludeId) {
    if (in == null || in.fundCode() == null || in.fundCode().isBlank()) bad("Krankenkassen-Code ist erforderlich.");
    if (in.fundDisplayName() == null || in.fundDisplayName().isBlank()) bad("Name der Krankenkasse ist erforderlich.");
    String code = in.fundCode().trim().toUpperCase(Locale.ROOT);
    long dup = em.createQuery(
      "select count(f) from HealthInsuranceFundEntity f where upper(f.fundCode)=:c and (:excl is null or f.fundId<>:excl)",
      Long.class
    )
      .setParameter("c", code)
      .setParameter("excl", excludeId)
      .getSingleResult();
    if (dup > 0) bad("Krankenkasse existiert bereits.");

    f.fundCode = code;
    f.fundDisplayName = in.fundDisplayName().trim();
    f.fundType = List.of("STATUTORY", "PRIVATE", "MINIJOB_CENTRAL").contains(in.fundType()) ? in.fundType() : "STATUTORY";
    f.additionalContributionRate = in.additionalContributionRate() != null
      ? in.additionalContributionRate().setScale(4, RoundingMode.HALF_UP)
      : new BigDecimal("0.0250");
  }

  public SocialInsuranceRuleEntity createRule(SvRuleInput in) {
    access.require("payroll.write");
    if (in == null || in.ruleCode() == null || in.ruleCode().isBlank() || in.ruleVersion() == null || in.ruleVersion().isBlank()) {
      bad("Regelwerkscode und Version sind erforderlich.");
    }
    if (in.validYear() == null || in.effectiveFrom() == null) bad("Gültigkeitsjahr und Startdatum sind erforderlich.");
    if (in.effectiveTo() != null && in.effectiveTo().isBefore(in.effectiveFrom())) bad("Enddatum darf nicht vor Startdatum liegen.");
    String code = in.ruleCode().trim().toUpperCase(Locale.ROOT);
    String ver = in.ruleVersion().trim().toUpperCase(Locale.ROOT);
    long dup = em.createQuery(
      "select count(r) from SocialInsuranceRuleEntity r where r.ruleCode=:c and r.ruleVersion=:v", Long.class
    ).setParameter("c", code).setParameter("v", ver).getSingleResult();
    if (dup > 0) bad("Diese SV-Regelversion existiert bereits.");

    SocialInsuranceRuleEntity r = new SocialInsuranceRuleEntity();
    r.ruleCode = code;
    r.ruleVersion = ver;
    r.validYear = in.validYear();
    r.effectiveFrom = in.effectiveFrom();
    r.effectiveTo = in.effectiveTo();
    r.kvGeneralRate = reqRate(in.kvGeneralRate(), "0.1460");
    r.kvReducedRate = reqRate(in.kvReducedRate(), "0.1400");
    r.defaultKvAdditionalRate = reqRate(in.defaultKvAdditionalRate(), "0.0290");
    r.pvBaseRate = reqRate(in.pvBaseRate(), "0.0360");
    r.pvChildlessSurchargeRate = reqRate(in.pvChildlessSurchargeRate(), "0.0060");
    r.pvChildDiscountPerChild = reqRate(in.pvChildDiscountPerChild(), "0.0025");
    r.rvRate = reqRate(in.rvRate(), "0.1860");
    r.avRate = reqRate(in.avRate(), "0.0260");
    r.u1Rate = reqRate(in.u1Rate(), "0.0110");
    r.u2Rate = reqRate(in.u2Rate(), "0.0024");
    r.insolvencyU3Rate = reqRate(in.insolvencyU3Rate(), "0.0015");
    r.minijobKvEmployerFlatRate = reqRate(in.minijobKvEmployerFlatRate(), "0.1300");
    r.minijobRvEmployerFlatRate = reqRate(in.minijobRvEmployerFlatRate(), "0.1500");
    r.minijobRvEmployeeTopupRate = reqRate(in.minijobRvEmployeeTopupRate(), "0.0360");
    r.bbgKvPvMonthlyEur = money(in.bbgKvPvMonthlyEur() != null ? in.bbgKvPvMonthlyEur() : new BigDecimal("5812.50"));
    r.bbgRvAvMonthlyEur = money(in.bbgRvAvMonthlyEur() != null ? in.bbgRvAvMonthlyEur() : new BigDecimal("8450.00"));
    r.minijobThresholdEur = money(in.minijobThresholdEur() != null ? in.minijobThresholdEur() : new BigDecimal("603.00"));
    r.midijobUpperEur = money(in.midijobUpperEur() != null ? in.midijobUpperEur() : new BigDecimal("2000.00"));
    r.midijobFactorF = in.midijobFactorF() != null ? in.midijobFactorF().setScale(6, RoundingMode.HALF_UP) : new BigDecimal("0.668300");
    r.sfnSvevHourlyCapEur = money(in.sfnSvevHourlyCapEur() != null ? in.sfnSvevHourlyCapEur() : new BigDecimal("25.00"));
    r.sourceReference = in.sourceReference();
    r.validationStatus = "APPROVED";
    r.active = true;
    em.persist(r);
    em.flush();
    auth.audit(auth.current(), "SV_RULE_CREATED", r.ruleId.toString(), null, r.ruleVersion);
    return r;
  }

  public InsuranceProfileDto upsertProfile(InsuranceProfileInput in) {
    access.require("payroll.write");
    if (in == null || in.employeeId() == null) bad("Mitarbeitender ist erforderlich.");
    access.requireManagedEmployee(in.employeeId());
    EmployeeEntity emp = em.find(EmployeeEntity.class, in.employeeId());
    if (emp == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mitarbeitender nicht gefunden.");
    if (in.validFrom() == null) bad("Gültigkeitsdatum ist erforderlich.");
    if (in.validTo() != null && in.validTo().isBefore(in.validFrom())) bad("Enddatum darf nicht vor Startdatum liegen.");
    if (in.legalBasis() == null || in.legalBasis().trim().length() < 3) {
      bad("Rechtsgrundlage oder Begründung für die SV-Einstufung ist erforderlich.");
    }
    int childCnt = in.eligibleChildrenCount() == null ? 0 : in.eligibleChildrenCount();
    if (childCnt < 0 || childCnt > 20) bad("Kinderanzahl muss zwischen 0 und 20 liegen.");

    ensureSvReferenceDefaults();
    String category = normalizeInsuranceCategory(in.insuranceCategory());
    HealthInsuranceFundEntity fund = in.fundId() != null ? em.find(HealthInsuranceFundEntity.class, in.fundId()) : null;

    // Update exact matching employeeId + validFrom row if already seeded (uq_ins_emp_start), otherwise close open prior profiles cleanly
    Optional<EmployeeInsuranceProfileEntity> sameStart = em.createQuery(
      "select p from EmployeeInsuranceProfileEntity p where p.employeeId=:eid and p.validFrom=:vf",
      EmployeeInsuranceProfileEntity.class
    ).setParameter("eid", emp.employeeId).setParameter("vf", in.validFrom()).setMaxResults(1).getResultStream().findFirst();

    EmployeeInsuranceProfileEntity profile;
    if (sameStart.isPresent()) {
      profile = sameStart.get();
    } else {
      List<EmployeeInsuranceProfileEntity> open = em.createQuery(
        "select p from EmployeeInsuranceProfileEntity p where p.employeeId=:eid and (p.validTo is null or p.validTo>=:vf)",
        EmployeeInsuranceProfileEntity.class
      ).setParameter("eid", emp.employeeId).setParameter("vf", in.validFrom()).getResultList();
      for (EmployeeInsuranceProfileEntity old : open) {
        if (old.validFrom.isBefore(in.validFrom())) {
          old.validTo = in.validFrom().minusDays(1);
        }
      }
      profile = new EmployeeInsuranceProfileEntity();
      profile.employeeId = emp.employeeId;
      profile.validFrom = in.validFrom();
      em.persist(profile);
    }

    profile.fundId = fund != null ? fund.fundId : null;
    profile.validTo = in.validTo();
    profile.insuranceCategory = category;
    profile.pensionCategory = defaultSubCategory(in.pensionCategory(), "MINIJOB".equals(category) ? "MINIJOB_TOPUP" : "SUBJECT");
    profile.unemploymentCategory = defaultSubCategory(in.unemploymentCategory(), "MINIJOB".equals(category) || "PRIVATE_EXEMPT".equals(category) ? "EXEMPT" : "SUBJECT");
    profile.careInsuranceCategory = defaultSubCategory(in.careInsuranceCategory(), "MINIJOB".equals(category) ? "EXEMPT" : "SUBJECT");
    profile.verificationStatus = List.of("VERIFIED", "PENDING_REVIEW", "REJECTED").contains(in.verificationStatus())
      ? in.verificationStatus() : "VERIFIED";
    profile.legalBasis = in.legalBasis().trim();
    profile.isChildlessSurcharge = Boolean.TRUE.equals(in.isChildlessSurcharge()) && childCnt == 0;
    profile.eligibleChildrenCount = childCnt;
    profile.kvAdditionalRateOverride = in.kvAdditionalRateOverride() != null ? in.kvAdditionalRateOverride().setScale(4, RoundingMode.HALF_UP) : null;
    profile.rvExemptionMinijob = Boolean.TRUE.equals(in.rvExemptionMinijob());
    profile.notes = in.notes();
    em.flush();

    auth.audit(auth.current(), "SV_PROFILE_UPDATED", profile.insuranceProfileId.toString(), null, emp.displayName + " · " + category);
    return toProfileDto(profile, emp, fund);
  }

  public EmployeeDeductionDto createDeduction(DeductionInput in) {
    access.require("payroll.write");
    if (in == null || in.employeeId() == null) bad("Mitarbeitender ist erforderlich.");
    access.requireManagedEmployee(in.employeeId());
    EmployeeEntity emp = em.find(EmployeeEntity.class, in.employeeId());
    if (emp == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mitarbeitender nicht gefunden.");
    if (in.deductionCode() == null || in.deductionCode().isBlank()) bad("Abzugscode ist erforderlich.");
    if (in.description() == null || in.description().isBlank()) bad("Bezeichnung ist erforderlich.");
    if (in.legalBasis() == null || in.legalBasis().trim().length() < 5) {
      bad("Abzüge erfordern eine nachvollziehbare Rechtsgrundlage oder Vereinbarung (mind. 5 Zeichen).");
    }
    if (in.amountEur() == null || in.amountEur().compareTo(BigDecimal.ZERO) <= 0) bad("Betrag muss größer als 0 sein.");
    if (in.validFrom() == null) bad("Gültigkeitsdatum ist erforderlich.");
    if (in.validTo() != null && in.validTo().isBefore(in.validFrom())) bad("Enddatum darf nicht vor Startdatum liegen.");
    if (in.maxPercentOfNet() != null && (in.maxPercentOfNet().compareTo(BigDecimal.ZERO) <= 0 || in.maxPercentOfNet().compareTo(ONE_HUNDRED) > 0)) {
      bad("Maximaler Netto-Anteil muss zwischen 0 und 100 Prozent liegen.");
    }

    EmployeeDeductionEntity d = new EmployeeDeductionEntity();
    d.employeeId = emp.employeeId;
    d.deductionCode = in.deductionCode().trim().toUpperCase(Locale.ROOT);
    d.deductionCategory = List.of("ADVANCE_REPAYMENT", "MEAL_CO_PAY", "GARNISHMENT", "DAMAGE_RECOVERY", "UNION_DUES", "OTHER").contains(in.deductionCategory())
      ? in.deductionCategory() : "OTHER";
    d.description = in.description().trim();
    d.legalBasis = in.legalBasis().trim();
    d.amountEur = money(in.amountEur());
    d.maxPercentOfNet = in.maxPercentOfNet() != null ? in.maxPercentOfNet().setScale(2, RoundingMode.HALF_UP) : null;
    d.validFrom = in.validFrom();
    d.validTo = in.validTo();
    d.targetPeriodId = in.targetPeriodId();
    d.approvalStatus = "PENDING_REVIEW";
    em.persist(d);
    em.flush();

    auth.audit(auth.current(), "DEDUCTION_CREATED", d.deductionId.toString(), null, d.deductionCode + " · " + d.amountEur + " EUR");
    return toDeductionDto(d, emp);
  }

  public EmployeeDeductionDto approveDeduction(Long deductionId) {
    access.require("payroll.write");
    EmployeeDeductionEntity d = em.find(EmployeeDeductionEntity.class, deductionId);
    if (d == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Abzug nicht gefunden.");
    access.requireManagedEmployee(d.employeeId);
    if (d.legalBasis == null || d.legalBasis.trim().length() < 5) {
      bad("Abzug ohne dokumentierte Rechtsgrundlage kann nicht genehmigt werden.");
    }
    d.approvalStatus = "APPROVED";
    d.approvedByUserId = access.actorId();
    d.approvedAtUtc = Instant.now();
    d.rejectionReason = null;
    em.flush();
    auth.audit(auth.current(), "DEDUCTION_APPROVED", deductionId.toString(), null, d.deductionCode);
    return toDeductionDto(d, em.find(EmployeeEntity.class, d.employeeId));
  }

  public EmployeeDeductionDto rejectDeduction(Long deductionId, DeductionDecisionInput in) {
    access.require("payroll.write");
    EmployeeDeductionEntity d = em.find(EmployeeDeductionEntity.class, deductionId);
    if (d == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Abzug nicht gefunden.");
    access.requireManagedEmployee(d.employeeId);
    String reason = in == null || in.reason() == null ? "" : in.reason().trim();
    if (reason.length() < 5) bad("Bitte eine Ablehnungsbegründung angeben.");
    d.approvalStatus = "REJECTED";
    d.approvedByUserId = access.actorId();
    d.approvedAtUtc = Instant.now();
    d.rejectionReason = reason;
    em.flush();
    auth.audit(auth.current(), "DEDUCTION_REJECTED", deductionId.toString(), null, reason);
    return toDeductionDto(d, em.find(EmployeeEntity.class, d.employeeId));
  }

  public SvRunResultDto calculateSocialInsurance(CalculateSvInput in) {
    access.require("payroll.write");
    if (in == null || in.payrollRunId() == null) bad("Entgeltlauf ist erforderlich.");
    PayrollRunEntity run = em.find(PayrollRunEntity.class, in.payrollRunId());
    if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltlauf nicht gefunden.");
    PayrollPeriodEntity period = em.find(PayrollPeriodEntity.class, run.periodId);
    if (period == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Abrechnungsperiode nicht gefunden.");
    access.entity(period.legalEntityId);
    if (run.status == null || run.status.startsWith("DRAFT")) conflict("Brutto-Entgeltlauf wurde noch nicht berechnet.");
    if ("LOCKED".equals(run.status)) conflict("Entgeltlauf ist bereits gesperrt.");

    ensureSvReferenceDefaults();
    SocialInsuranceRuleEntity rule = resolveRuleForPeriod(period.periodEnd, in.ruleVersion());

    // Clear previous SV calculation details and SV validations for this payrollRunId
    em.createQuery("delete from SvContributionDetailEntity s where s.payrollRunId=:rid").setParameter("rid", run.payrollRunId).executeUpdate();
    em.createQuery("delete from EmployerContributionDetailEntity e where e.payrollRunId=:rid").setParameter("rid", run.payrollRunId).executeUpdate();
    em.createQuery("delete from SvTaxReconciliationEntity t where t.payrollRunId=:rid").setParameter("rid", run.payrollRunId).executeUpdate();
    em.createQuery("delete from PayrollValidationEntity v where v.payrollRunId=:rid and v.phase='SV'").setParameter("rid", run.payrollRunId).executeUpdate();
    em.flush();

    List<PayrollEmployeeResultEntity> empResults = em.createQuery(
      "select r from PayrollEmployeeResultEntity r where r.payrollRunId=:rid order by r.resultId asc",
      PayrollEmployeeResultEntity.class
    ).setParameter("rid", run.payrollRunId).getResultList();

    for (PayrollEmployeeResultEntity res : empResults) {
      EmployeeEntity emp = em.find(EmployeeEntity.class, res.employeeId);
      List<PayrollItemEntity> items = em.createQuery(
        "select i from PayrollItemEntity i where i.resultId=:resId", PayrollItemEntity.class
      ).setParameter("resId", res.resultId).getResultList();

      EmployeeInsuranceProfileEntity insProfile = resolveInsuranceProfileForPeriod(res.employeeId, period.periodStart, period.periodEnd);
      if (insProfile == null || "NOT_DETERMINED".equalsIgnoreCase(insProfile.insuranceCategory)) {
        emitSvValidation(
          run.payrollRunId, res.employeeId, "MISSING_SV_PROFILE", "BLOCKER", false,
          (emp != null ? emp.displayName : "#" + res.employeeId) + ": Chưa phân loại đối tượng bảo hiểm xã hội (SV).",
          (emp != null ? emp.displayName : "#" + res.employeeId) + ": SV-Versicherungsstatus fehlt."
        );
        res.employeeSocialContributionsEur = ZERO;
        res.employerSocialContributionsEur = ZERO;
        continue;
      }

      if ("PENDING_REVIEW".equalsIgnoreCase(insProfile.verificationStatus)) {
        emitSvValidation(
          run.payrollRunId, res.employeeId, "UNVERIFIED_SV_PROFILE", "WARNING", true,
          (emp != null ? emp.displayName : "#" + res.employeeId) + ": Hồ sơ bảo hiểm đang chờ xác minh chính thức.",
          (emp != null ? emp.displayName : "#" + res.employeeId) + ": SV-Profil befindet sich in Prüfung."
        );
      }

      BigDecimal hourlyBaseRate = resolveHourlyBaseRate(items, res.employeeId, period.periodStart, period.periodEnd);
      BigDecimal svBaseGross = computeSvSubjectBaseAndReconciliations(
        run.payrollRunId, res.employeeId, items, hourlyBaseRate, rule.sfnSvevHourlyCapEur
      );

      HealthInsuranceFundEntity fund = insProfile.fundId == null ? null : em.find(HealthInsuranceFundEntity.class, insProfile.fundId);
      BigDecimal kvAddRate = insProfile.kvAdditionalRateOverride != null
        ? insProfile.kvAdditionalRateOverride
        : (fund != null && fund.additionalContributionRate != null ? fund.additionalContributionRate : rule.defaultKvAdditionalRate);

      String category = insProfile.insuranceCategory.toUpperCase(Locale.ROOT);
      BigDecimal eeTotal = ZERO;
      BigDecimal erTotal = ZERO;
      Long primaryCcId = items.stream().map(i -> i.costCenterId).filter(Objects::nonNull).findFirst().orElse(null);

      if ("MINIJOB".equals(category)) {
        BigDecimal base = money(svBaseGross);
        // Employer flat KV 13% (statutory) + RV 15% + U1/U2/U3
        if (base.compareTo(BigDecimal.ZERO) > 0) {
          boolean privateFund = fund != null && "PRIVATE".equalsIgnoreCase(fund.fundType);
          if (!privateFund) {
            erTotal = erTotal.add(saveEr(run.payrollRunId, res.employeeId, insProfile.insuranceProfileId, rule.ruleVersion,
              "MINIJOB_KV_PAUSCHAL", base, rule.minijobKvEmployerFlatRate, primaryCcId,
              "Phí khoán BHYT Minijob người sử dụng lao động đóng (" + pct(rule.minijobKvEmployerFlatRate) + ")"));
          }
          erTotal = erTotal.add(saveEr(run.payrollRunId, res.employeeId, insProfile.insuranceProfileId, rule.ruleVersion,
            "MINIJOB_RV_PAUSCHAL", base, rule.minijobRvEmployerFlatRate, primaryCcId,
            "Phí khoán Hưu trí Minijob doanh nghiệp đóng (" + pct(rule.minijobRvEmployerFlatRate) + ")"));
          erTotal = erTotal.add(saveUmlagen(run.payrollRunId, res.employeeId, insProfile.insuranceProfileId, rule, base, primaryCcId));

          if (!Boolean.TRUE.equals(insProfile.rvExemptionMinijob) && !"EXEMPT".equalsIgnoreCase(insProfile.pensionCategory)) {
            eeTotal = eeTotal.add(saveEe(run.payrollRunId, res.employeeId, insProfile.insuranceProfileId, rule.ruleVersion,
              "MINIJOB_RV_TOPUP", base, rule.minijobRvEmployeeTopupRate, null,
              "Phần bù bảo hiểm hưu trí nhân viên Minijob (" + pct(rule.minijobRvEmployeeTopupRate) + ")"));
          } else {
            saveEe(run.payrollRunId, res.employeeId, insProfile.insuranceProfileId, rule.ruleVersion,
              "MINIJOB_RV_TOPUP", base, BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP), null,
              "Đã miễn đóng hưu trí Minijob theo đơn hợp lệ");
          }
        }
      } else if ("MIDIJOB".equals(category) && svBaseGross.compareTo(rule.minijobThresholdEur) > 0 && svBaseGross.compareTo(rule.midijobUpperEur) <= 0) {
        // § 20 Abs. 2a SGB IV Übergangsbereich (parameters strictly from SocialInsuranceRuleEntity!)
        BigDecimal G = rule.minijobThresholdEur;
        BigDecimal O = rule.midijobUpperEur;
        BigDecimal F = rule.midijobFactorF;
        BigDecimal denom = O.subtract(G);
        BigDecimal ratioFromMin = svBaseGross.subtract(G).divide(denom, 8, RoundingMode.HALF_UP);
        BigDecimal beTotal = F.multiply(G).add(O.subtract(F.multiply(G)).multiply(ratioFromMin)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal beEmployee = O.multiply(ratioFromMin).setScale(2, RoundingMode.HALF_UP).max(ZERO).min(beTotal);

        BigDecimal[] eeErKv = computeRegularKv(run.payrollRunId, res.employeeId, insProfile, rule, kvAddRate, beTotal, beEmployee, primaryCcId, emp, "Midijob § 20 Abs. 2a SGB IV");
        BigDecimal[] eeErPv = computePv(run.payrollRunId, res.employeeId, insProfile, rule, beTotal, beEmployee, primaryCcId, emp);
        BigDecimal[] eeErRv = computeRv(run.payrollRunId, res.employeeId, insProfile, rule, beTotal, beEmployee, primaryCcId);
        BigDecimal[] eeErAv = computeAv(run.payrollRunId, res.employeeId, insProfile, rule, beTotal, beEmployee, primaryCcId);
        eeTotal = eeErKv[0].add(eeErPv[0]).add(eeErRv[0]).add(eeErAv[0]);
        erTotal = eeErKv[1].add(eeErPv[1]).add(eeErRv[1]).add(eeErAv[1])
          .add(saveUmlagen(run.payrollRunId, res.employeeId, insProfile.insuranceProfileId, rule, beTotal, primaryCcId));
      } else {
        // Standard REGULAR_COMPULSORY, VOLUNTARY_STATUTORY, PRIVATE_EXEMPT (capped at rule.bbgKvPvMonthlyEur & rule.bbgRvAvMonthlyEur)
        BigDecimal baseKvPv = svBaseGross.min(rule.bbgKvPvMonthlyEur);
        BigDecimal baseRvAv = svBaseGross.min(rule.bbgRvAvMonthlyEur);
        String capKvNote = svBaseGross.compareTo(rule.bbgKvPvMonthlyEur) > 0
          ? "Áp trần đóng BHYT/CS (" + rule.bbgKvPvMonthlyEur + " EUR/tháng)" : null;

        BigDecimal[] eeErKv = !"PRIVATE_EXEMPT".equals(category)
          ? computeRegularKv(run.payrollRunId, res.employeeId, insProfile, rule, kvAddRate, baseKvPv, baseKvPv, primaryCcId, emp, capKvNote)
          : new BigDecimal[] { ZERO, ZERO };
        BigDecimal[] eeErPv = (!"EXEMPT".equalsIgnoreCase(insProfile.careInsuranceCategory) && !"PRIVATE_EXEMPT".equals(category))
          ? computePv(run.payrollRunId, res.employeeId, insProfile, rule, baseKvPv, baseKvPv, primaryCcId, emp)
          : new BigDecimal[] { ZERO, ZERO };
        BigDecimal[] eeErRv = !"EXEMPT".equalsIgnoreCase(insProfile.pensionCategory)
          ? computeRv(run.payrollRunId, res.employeeId, insProfile, rule, baseRvAv, baseRvAv, primaryCcId)
          : new BigDecimal[] { ZERO, ZERO };
        BigDecimal[] eeErAv = !"EXEMPT".equalsIgnoreCase(insProfile.unemploymentCategory)
          ? computeAv(run.payrollRunId, res.employeeId, insProfile, rule, baseRvAv, baseRvAv, primaryCcId)
          : new BigDecimal[] { ZERO, ZERO };

        eeTotal = eeErKv[0].add(eeErPv[0]).add(eeErRv[0]).add(eeErAv[0]);
        erTotal = eeErKv[1].add(eeErPv[1]).add(eeErRv[1]).add(eeErAv[1])
          .add(saveUmlagen(run.payrollRunId, res.employeeId, insProfile.insuranceProfileId, rule, baseRvAv, primaryCcId));
      }

      res.employeeSocialContributionsEur = money(eeTotal);
      res.employerSocialContributionsEur = money(erTotal);
      // Re-sync netPay provisionally before Net Run finalizes deductions
      res.netPayEur = money(money(res.grossPayEur).subtract(money(res.incomeTaxEur)).subtract(res.employeeSocialContributionsEur).subtract(money(res.otherDeductionsEur)));
    }

    em.flush();
    auth.audit(auth.current(), "SV_CONTRIBUTIONS_CALCULATED", run.payrollRunId.toString(), null, rule.ruleVersion);
    return getSvRunDetailInternal(run.payrollRunId, loadEmployees(List.of(period.legalEntityId)));
  }

  private BigDecimal[] computeRegularKv(
    Long runId, Long empId, EmployeeInsuranceProfileEntity p, SocialInsuranceRuleEntity r,
    BigDecimal kvAddRate, BigDecimal totalBase, BigDecimal eeBase, Long ccId, EmployeeEntity emp, String extraNote
  ) {
    BigDecimal kvHalf = r.kvGeneralRate.divide(TWO, 4, RoundingMode.HALF_UP);
    BigDecimal addHalf = kvAddRate.divide(TWO, 4, RoundingMode.HALF_UP);
    BigDecimal totalKv = money(totalBase.multiply(r.kvGeneralRate));
    BigDecimal eeKv = money(eeBase.multiply(kvHalf));
    BigDecimal erKv = "MIDIJOB".equalsIgnoreCase(p.insuranceCategory)
      ? totalKv.subtract(eeKv).max(ZERO)
      : money(totalBase.multiply(kvHalf));

    saveEe(runId, empId, p.insuranceProfileId, r.ruleVersion, "KV", eeBase, kvHalf,
      totalBase.compareTo(r.bbgKvPvMonthlyEur) >= 0 ? r.bbgKvPvMonthlyEur : null,
      extraNote != null ? extraNote : "Bảo hiểm y tế bắt buộc (phần nhân viên)");
    saveErExact(runId, empId, p.insuranceProfileId, r.ruleVersion, "KV", totalBase, kvHalf, erKv, ccId,
      "Bảo hiểm y tế bắt buộc (phần doanh nghiệp)");

    BigDecimal totalAdd = money(totalBase.multiply(kvAddRate));
    BigDecimal eeAdd = money(eeBase.multiply(addHalf));
    BigDecimal erAdd = "MIDIJOB".equalsIgnoreCase(p.insuranceCategory)
      ? totalAdd.subtract(eeAdd).max(ZERO)
      : money(totalBase.multiply(addHalf));

    saveEe(runId, empId, p.insuranceProfileId, r.ruleVersion, "KV_ZUSATZ", eeBase, addHalf, null,
      "Phụ thu quỹ BHYT (Zusatzbeitrag · phần nhân viên)");
    saveErExact(runId, empId, p.insuranceProfileId, r.ruleVersion, "KV_ZUSATZ", totalBase, addHalf, erAdd, ccId,
      "Phụ thu quỹ BHYT (Zusatzbeitrag · phần doanh nghiệp)");

    return new BigDecimal[] { eeKv.add(eeAdd), erKv.add(erAdd) };
  }

  private BigDecimal[] computePv(
    Long runId, Long empId, EmployeeInsuranceProfileEntity p, SocialInsuranceRuleEntity r,
    BigDecimal totalBase, BigDecimal eeBase, Long ccId, EmployeeEntity emp
  ) {
    BigDecimal halfBase = r.pvBaseRate.divide(TWO, 4, RoundingMode.HALF_UP);
    BigDecimal eeRate = halfBase;
    boolean age23Plus = emp == null || emp.dateOfBirth == null || Period.between(emp.dateOfBirth, LocalDate.now(BERLIN)).getYears() >= 23;
    int children = p.eligibleChildrenCount == null ? 0 : p.eligibleChildrenCount;
    StringBuilder note = new StringBuilder("Bảo hiểm chăm sóc (PV)");

    if (Boolean.TRUE.equals(p.isChildlessSurcharge) && children == 0 && age23Plus) {
      eeRate = eeRate.add(r.pvChildlessSurchargeRate);
      note.append(" + phụ thu không con (").append(pct(r.pvChildlessSurchargeRate)).append(")");
    } else if (children >= 2) {
      int discountSteps = Math.min(4, children - 1);
      BigDecimal discount = r.pvChildDiscountPerChild.multiply(BigDecimal.valueOf(discountSteps));
      eeRate = eeRate.subtract(discount).max(BigDecimal.ZERO);
      note.append(" - miễn giảm ").append(children).append(" con (").append(pct(discount)).append(")");
    }

    BigDecimal eePv = saveEe(runId, empId, p.insuranceProfileId, r.ruleVersion, "PV", eeBase, eeRate, null, note.toString());
    BigDecimal erPv = "MIDIJOB".equalsIgnoreCase(p.insuranceCategory)
      ? saveErExact(runId, empId, p.insuranceProfileId, r.ruleVersion, "PV", totalBase, halfBase,
          money(totalBase.multiply(r.pvBaseRate).divide(TWO, 4, RoundingMode.HALF_UP)), ccId,
          "Bảo hiểm chăm sóc (PV · phần doanh nghiệp không gồm phụ thu không con)")
      : saveEr(runId, empId, p.insuranceProfileId, r.ruleVersion, "PV", totalBase, halfBase, ccId,
          "Bảo hiểm chăm sóc (PV · phần doanh nghiệp)");
    return new BigDecimal[] { eePv, erPv };
  }

  private BigDecimal[] computeRv(
    Long runId, Long empId, EmployeeInsuranceProfileEntity p, SocialInsuranceRuleEntity r,
    BigDecimal totalBase, BigDecimal eeBase, Long ccId
  ) {
    BigDecimal half = r.rvRate.divide(TWO, 4, RoundingMode.HALF_UP);
    BigDecimal eeRv = saveEe(runId, empId, p.insuranceProfileId, r.ruleVersion, "RV", eeBase, half,
      totalBase.compareTo(r.bbgRvAvMonthlyEur) >= 0 ? r.bbgRvAvMonthlyEur : null, "Bảo hiểm hưu trí (RV · phần nhân viên)");
    BigDecimal totalRv = money(totalBase.multiply(r.rvRate));
    BigDecimal erAmount = "MIDIJOB".equalsIgnoreCase(p.insuranceCategory) ? totalRv.subtract(eeRv).max(ZERO) : money(totalBase.multiply(half));
    BigDecimal erRv = saveErExact(runId, empId, p.insuranceProfileId, r.ruleVersion, "RV", totalBase, half, erAmount, ccId,
      "Bảo hiểm hưu trí (RV · phần doanh nghiệp)");
    return new BigDecimal[] { eeRv, erRv };
  }

  private BigDecimal[] computeAv(
    Long runId, Long empId, EmployeeInsuranceProfileEntity p, SocialInsuranceRuleEntity r,
    BigDecimal totalBase, BigDecimal eeBase, Long ccId
  ) {
    BigDecimal half = r.avRate.divide(TWO, 4, RoundingMode.HALF_UP);
    BigDecimal eeAv = saveEe(runId, empId, p.insuranceProfileId, r.ruleVersion, "AV", eeBase, half,
      totalBase.compareTo(r.bbgRvAvMonthlyEur) >= 0 ? r.bbgRvAvMonthlyEur : null, "Bảo hiểm thất nghiệp (AV · phần nhân viên)");
    BigDecimal totalAv = money(totalBase.multiply(r.avRate));
    BigDecimal erAmount = "MIDIJOB".equalsIgnoreCase(p.insuranceCategory) ? totalAv.subtract(eeAv).max(ZERO) : money(totalBase.multiply(half));
    BigDecimal erAv = saveErExact(runId, empId, p.insuranceProfileId, r.ruleVersion, "AV", totalBase, half, erAmount, ccId,
      "Bảo hiểm thất nghiệp (AV · phần doanh nghiệp)");
    return new BigDecimal[] { eeAv, erAv };
  }

  private BigDecimal saveUmlagen(
    Long runId, Long empId, Long insProfileId, SocialInsuranceRuleEntity r, BigDecimal base, Long ccId
  ) {
    BigDecimal u1 = saveEr(runId, empId, insProfileId, r.ruleVersion, "UMLAGE_U1", base, r.u1Rate, ccId, "Quỹ ốm đau doanh nghiệp (U1)");
    BigDecimal u2 = saveEr(runId, empId, insProfileId, r.ruleVersion, "UMLAGE_U2", base, r.u2Rate, ccId, "Quỹ thai sản doanh nghiệp (U2)");
    BigDecimal u3 = saveEr(runId, empId, insProfileId, r.ruleVersion, "INSOLVENZ_U3", base, r.insolvencyU3Rate, ccId, "Quỹ mất khả năng thanh toán (U3)");
    return u1.add(u2).add(u3);
  }

  private BigDecimal computeSvSubjectBaseAndReconciliations(
    Long payrollRunId,
    Long employeeId,
    List<PayrollItemEntity> items,
    BigDecimal hourlyBaseRate,
    BigDecimal svevCapEur
  ) {
    BigDecimal svBase = ZERO;
    for (PayrollItemEntity item : items) {
      BigDecimal amt = money(item.amountEur);
      BigDecimal taxEx = money(item.taxExemptAmountEur).min(amt);
      BigDecimal svEx = money(item.svExemptAmountEur).min(amt);

      // F11.05: Separate assessment under § 3b EStG (Tax) vs § 1 SvEV (25 EUR/h SV cap) for SFN allowances!
      if ("ALLOWANCE".equalsIgnoreCase(item.itemType) && taxEx.compareTo(BigDecimal.ZERO) > 0) {
        if (hourlyBaseRate != null && hourlyBaseRate.compareTo(svevCapEur) > 0 && hourlyBaseRate.compareTo(SFN_ESTG_HOURLY_CAP_EUR) <= 0) {
          BigDecimal allowedSvRatio = svevCapEur.divide(hourlyBaseRate, 6, RoundingMode.HALF_UP);
          BigDecimal maxSvExemptBySvev = money(taxEx.multiply(allowedSvRatio));
          if (svEx.compareTo(maxSvExemptBySvev) > 0 || svEx.compareTo(taxEx) < 0) {
            svEx = svEx.min(maxSvExemptBySvev);
          }
        }
        BigDecimal taxExYetSv = taxEx.subtract(svEx).max(ZERO);
        if (taxExYetSv.compareTo(BigDecimal.ZERO) > 0) {
          SvTaxReconciliationEntity rec = new SvTaxReconciliationEntity();
          rec.payrollRunId = payrollRunId;
          rec.employeeId = employeeId;
          rec.itemCode = item.itemCode;
          rec.grossAmountEur = amt;
          rec.taxExemptAmountEur = taxEx;
          rec.svExemptAmountEur = svEx;
          rec.taxExemptButSvSubjectEur = taxExYetSv;
          rec.svevCapEur = svevCapEur;
          rec.explanationVi = "Phụ cấp SFN được miễn thuế theo § 3b EStG (" + taxEx + " EUR), nhưng vượt trần lương cơ sở "
            + svevCapEur + " EUR/giờ theo § 1 SvEV (lương giờ " + money(hourlyBaseRate) + " EUR/h) nên phần chênh "
            + taxExYetSv + " EUR vẫn phải tính đóng BHXH — miễn thuế không đồng nghĩa miễn bảo hiểm.";
          rec.explanationDe = "SFN-Zuschlag nach § 3b EStG steuerfrei (" + taxEx + " EUR), überschreitet jedoch die SvEV-Grenze von "
            + svevCapEur + " EUR/Std — Differenz " + taxExYetSv + " EUR ist SV-pflichtig (§ 1 SvEV).";
          rec.legalBasis = "§ 3b EStG / § 1 Abs. 1 Nr. 1 SvEV";
          em.persist(rec);
        } else if (taxEx.compareTo(BigDecimal.ZERO) > 0) {
          SvTaxReconciliationEntity rec = new SvTaxReconciliationEntity();
          rec.payrollRunId = payrollRunId;
          rec.employeeId = employeeId;
          rec.itemCode = item.itemCode;
          rec.grossAmountEur = amt;
          rec.taxExemptAmountEur = taxEx;
          rec.svExemptAmountEur = svEx;
          rec.taxExemptButSvSubjectEur = ZERO;
          rec.svevCapEur = svevCapEur;
          rec.explanationVi = "Lương giờ cơ sở (" + money(hourlyBaseRate) + " EUR/h) nằm trong ngưỡng "
            + svevCapEur + " EUR/giờ nên phần SFN miễn thuế cũng được miễn BHXH đồng bộ.";
          rec.explanationDe = "Grundlohn innerhalb der " + svevCapEur + " EUR-Grenze: steuerfreie Anteile bleiben SV-frei.";
          rec.legalBasis = "§ 3b EStG / § 1 SvEV";
          em.persist(rec);
        }
      } else if (taxEx.compareTo(svEx) > 0) {
        BigDecimal diff = taxEx.subtract(svEx).max(ZERO);
        SvTaxReconciliationEntity rec = new SvTaxReconciliationEntity();
        rec.payrollRunId = payrollRunId;
        rec.employeeId = employeeId;
        rec.itemCode = item.itemCode;
        rec.grossAmountEur = amt;
        rec.taxExemptAmountEur = taxEx;
        rec.svExemptAmountEur = svEx;
        rec.taxExemptButSvSubjectEur = diff;
        rec.svevCapEur = svevCapEur;
        rec.explanationVi = "Khoản thu nhập " + item.itemCode + " được miễn thuế TNCN (" + taxEx + " EUR) nhưng vẫn thuộc diện tính đóng BHXH (" + diff + " EUR) theo § 1 SvEV / § 14 SGB IV.";
        rec.explanationDe = item.itemCode + " ist steuerfrei (" + taxEx + " EUR), jedoch SV-pflichtig (" + diff + " EUR) gemäß § 1 SvEV.";
        rec.legalBasis = "§ 14 SGB IV / § 1 SvEV";
        em.persist(rec);
      }

      if (!"SV_EXEMPT".equalsIgnoreCase(item.socialInsuranceTreatment) || svEx.compareTo(amt) < 0) {
        svBase = svBase.add(amt.subtract(svEx).max(ZERO));
      }
    }
    return money(svBase);
  }

  public SvRunResultDto getSvRunDetail(Long payrollRunId) {
    access.require("payroll.read");
    PayrollRunEntity run = em.find(PayrollRunEntity.class, payrollRunId);
    if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltlauf nicht gefunden.");
    PayrollPeriodEntity period = em.find(PayrollPeriodEntity.class, run.periodId);
    access.entity(period != null ? period.legalEntityId : run.legalEntityId);
    return getSvRunDetailInternal(payrollRunId, loadEmployees(List.of(period != null ? period.legalEntityId : run.legalEntityId)));
  }

  private SvRunResultDto getSvRunDetailInternal(Long payrollRunId, Map<Long, EmployeeEntity> empMap) {
    PayrollRunEntity run = em.find(PayrollRunEntity.class, payrollRunId);
    PayrollPeriodEntity period = run == null ? null : em.find(PayrollPeriodEntity.class, run.periodId);

    List<SvContributionDetailEntity> eeRows = em.createQuery(
      "select s from SvContributionDetailEntity s where s.payrollRunId=:rid order by s.employeeId asc, s.svDetailId asc",
      SvContributionDetailEntity.class
    ).setParameter("rid", payrollRunId).getResultList();

    List<EmployerContributionDetailEntity> erRows = em.createQuery(
      "select e from EmployerContributionDetailEntity e where e.payrollRunId=:rid order by e.employeeId asc, e.employerSvId asc",
      EmployerContributionDetailEntity.class
    ).setParameter("rid", payrollRunId).getResultList();

    List<SvTaxReconciliationEntity> recRows = em.createQuery(
      "select t from SvTaxReconciliationEntity t where t.payrollRunId=:rid order by t.employeeId asc, t.reconId asc",
      SvTaxReconciliationEntity.class
    ).setParameter("rid", payrollRunId).getResultList();

    String usedRuleVer = eeRows.stream().map(r -> r.ruleVersion).findFirst()
      .or(() -> erRows.stream().map(r -> r.ruleVersion).findFirst()).orElse("SV_2026_V1");

    BigDecimal totalEe = ZERO;
    BigDecimal totalEr = ZERO;
    BigDecimal totalDiff = ZERO;
    Map<Long, BigDecimal[]> empSums = new LinkedHashMap<>();

    List<ContributionDetailDto> eeDtos = new ArrayList<>();
    for (SvContributionDetailEntity s : eeRows) {
      EmployeeEntity emp = empMap.get(s.employeeId);
      eeDtos.add(new ContributionDetailDto(
        s.svDetailId, s.payrollRunId, s.employeeId,
        emp != null ? emp.employeeCode : "#" + s.employeeId,
        emp != null ? emp.displayName : "#" + s.employeeId,
        s.ruleVersion, s.branchType, s.assessmentBaseEur, s.appliedRate, s.amountEur, s.capAppliedEur, s.calculationNote
      ));
      totalEe = totalEe.add(s.amountEur);
      BigDecimal[] agg = empSums.computeIfAbsent(s.employeeId, k -> new BigDecimal[] { ZERO, ZERO });
      agg[0] = agg[0].add(s.amountEur);
    }

    List<ContributionDetailDto> erDtos = new ArrayList<>();
    for (EmployerContributionDetailEntity e : erRows) {
      EmployeeEntity emp = empMap.get(e.employeeId);
      erDtos.add(new ContributionDetailDto(
        e.employerSvId, e.payrollRunId, e.employeeId,
        emp != null ? emp.employeeCode : "#" + e.employeeId,
        emp != null ? emp.displayName : "#" + e.employeeId,
        e.ruleVersion, e.branchType, e.assessmentBaseEur, e.appliedRate, e.amountEur, null, e.calculationNote
      ));
      totalEr = totalEr.add(e.amountEur);
      BigDecimal[] agg = empSums.computeIfAbsent(e.employeeId, k -> new BigDecimal[] { ZERO, ZERO });
      agg[1] = agg[1].add(e.amountEur);
    }

    List<SvTaxReconciliationDto> recDtos = new ArrayList<>();
    for (SvTaxReconciliationEntity t : recRows) {
      EmployeeEntity emp = empMap.get(t.employeeId);
      recDtos.add(new SvTaxReconciliationDto(
        t.reconId, t.payrollRunId, t.employeeId,
        emp != null ? emp.employeeCode : "#" + t.employeeId,
        emp != null ? emp.displayName : "#" + t.employeeId,
        t.itemCode, t.grossAmountEur, t.taxExemptAmountEur, t.svExemptAmountEur,
        t.taxExemptButSvSubjectEur, t.svevCapEur, t.explanationVi, t.explanationDe, t.legalBasis
      ));
      totalDiff = totalDiff.add(t.taxExemptButSvSubjectEur);
    }

    List<SvEmployeeSummaryDto> summaries = new ArrayList<>();
    for (Map.Entry<Long, BigDecimal[]> entry : empSums.entrySet()) {
      Long empId = entry.getKey();
      EmployeeEntity emp = empMap.get(empId);
      EmployeeInsuranceProfileEntity p = period != null ? resolveInsuranceProfileForPeriod(empId, period.periodStart, period.periodEnd) : null;
      summaries.add(new SvEmployeeSummaryDto(
        empId,
        emp != null ? emp.employeeCode : "#" + empId,
        emp != null ? emp.displayName : "#" + empId,
        p != null ? p.insuranceCategory : "NOT_DETERMINED",
        money(entry.getValue()[0]),
        money(entry.getValue()[1])
      ));
    }

    return new SvRunResultDto(
      payrollRunId,
      period != null ? period.periodCode : String.valueOf(payrollRunId),
      usedRuleVer,
      money(totalEe),
      money(totalEr),
      money(totalDiff),
      summaries,
      eeDtos,
      erDtos,
      recDtos
    );
  }

  public SocialInsuranceRuleEntity resolveRuleForPeriod(LocalDate periodEnd, String requestedVersion) {
    if (requestedVersion != null && !requestedVersion.isBlank()) {
      Optional<SocialInsuranceRuleEntity> byVer = em.createQuery(
        "select r from SocialInsuranceRuleEntity r where r.ruleVersion=:rv and r.active=true order by r.ruleId desc",
        SocialInsuranceRuleEntity.class
      ).setParameter("rv", requestedVersion.trim()).setMaxResults(1).getResultStream().findFirst();
      if (byVer.isPresent()) return byVer.get();
    }
    List<SocialInsuranceRuleEntity> matching = em.createQuery(
      "select r from SocialInsuranceRuleEntity r where r.active=true and r.effectiveFrom<=:d and (r.effectiveTo is null or r.effectiveTo>=:d) order by r.ruleId desc",
      SocialInsuranceRuleEntity.class
    ).setParameter("d", periodEnd).setMaxResults(1).getResultList();
    if (!matching.isEmpty()) return matching.getFirst();
    return em.createQuery("select r from SocialInsuranceRuleEntity r order by r.validYear desc, r.ruleId desc", SocialInsuranceRuleEntity.class)
      .setMaxResults(1).getResultList().getFirst();
  }

  public EmployeeInsuranceProfileEntity resolveInsuranceProfileForPeriod(Long employeeId, LocalDate pStart, LocalDate pEnd) {
    List<EmployeeInsuranceProfileEntity> list = em.createQuery(
      """
      select p from EmployeeInsuranceProfileEntity p
      where p.employeeId=:eid and p.verificationStatus<>'REJECTED'
        and p.validFrom<=:pEnd and (p.validTo is null or p.validTo>=:pStart)
      order by p.validFrom desc, p.insuranceProfileId desc
      """, EmployeeInsuranceProfileEntity.class
    ).setParameter("eid", employeeId).setParameter("pEnd", pEnd).setParameter("pStart", pStart).setMaxResults(1).getResultList();
    return list.isEmpty() ? null : list.getFirst();
  }

  private BigDecimal resolveHourlyBaseRate(List<PayrollItemEntity> items, Long employeeId, LocalDate pStart, LocalDate pEnd) {
    for (PayrollItemEntity i : items) {
      if ("BASE_HOURLY".equals(i.itemCode) && i.rateEur != null && i.rateEur.compareTo(BigDecimal.ZERO) > 0) {
        return i.rateEur;
      }
    }
    List<EmploymentContractEntity> contracts = em.createQuery(
      "select c from EmploymentContractEntity c where c.employeeId=:eid order by c.startDate desc, c.contractId desc",
      EmploymentContractEntity.class
    ).setParameter("eid", employeeId).setMaxResults(1).getResultList();
    if (!contracts.isEmpty()) {
      EmploymentContractEntity c = contracts.getFirst();
      List<WageRateEntity> wages = em.createQuery(
        "select w from WageRateEntity w where w.contractId=:cid and w.validFrom<=:pEnd order by w.validFrom desc, w.wageRateId desc",
        WageRateEntity.class
      ).setParameter("cid", c.contractId).setParameter("pEnd", pEnd).setMaxResults(1).getResultList();
      if (!wages.isEmpty()) {
        WageRateEntity w = wages.getFirst();
        if (w.grossHourlyEur != null) return w.grossHourlyEur;
        if (w.grossMonthlyEur != null) {
          int weekly = c.standardWeeklyMinutes == null || c.standardWeeklyMinutes <= 0 ? 2400 : c.standardWeeklyMinutes;
          return w.grossMonthlyEur.multiply(BigDecimal.valueOf(60))
            .divide(BigDecimal.valueOf(weekly).multiply(new BigDecimal("4.3333")), 2, RoundingMode.HALF_UP);
        }
      }
    }
    return BigDecimal.ZERO;
  }

  private BigDecimal saveEe(
    Long runId, Long empId, Long profileId, String ruleVer, String branch,
    BigDecimal base, BigDecimal rate, BigDecimal capApplied, String note
  ) {
    BigDecimal amt = money(base.multiply(rate));
    SvContributionDetailEntity e = new SvContributionDetailEntity();
    e.payrollRunId = runId;
    e.employeeId = empId;
    e.insuranceProfileId = profileId;
    e.ruleVersion = ruleVer;
    e.branchType = branch;
    e.assessmentBaseEur = money(base);
    e.appliedRate = rate.setScale(4, RoundingMode.HALF_UP);
    e.amountEur = amt;
    e.capAppliedEur = capApplied;
    e.calculationNote = note;
    em.persist(e);
    return amt;
  }

  private BigDecimal saveEr(
    Long runId, Long empId, Long profileId, String ruleVer, String branch,
    BigDecimal base, BigDecimal rate, Long ccId, String note
  ) {
    return saveErExact(runId, empId, profileId, ruleVer, branch, base, rate, money(base.multiply(rate)), ccId, note);
  }

  private BigDecimal saveErExact(
    Long runId, Long empId, Long profileId, String ruleVer, String branch,
    BigDecimal base, BigDecimal rate, BigDecimal amount, Long ccId, String note
  ) {
    EmployerContributionDetailEntity e = new EmployerContributionDetailEntity();
    e.payrollRunId = runId;
    e.employeeId = empId;
    e.insuranceProfileId = profileId;
    e.ruleVersion = ruleVer;
    e.branchType = branch;
    e.assessmentBaseEur = money(base);
    e.appliedRate = rate.setScale(4, RoundingMode.HALF_UP);
    e.amountEur = money(amount);
    e.accountingCostCenterId = ccId;
    e.calculationNote = note;
    em.persist(e);
    return e.amountEur;
  }

  private void emitSvValidation(
    Long runId, Long empId, String ruleCode, String severity, boolean overridable, String msgVi, String msgDe
  ) {
    PayrollValidationEntity v = new PayrollValidationEntity();
    v.payrollRunId = runId;
    v.employeeId = empId;
    v.phase = "SV";
    v.ruleCode = ruleCode;
    v.severity = severity;
    v.overridable = overridable;
    v.messageVi = msgVi;
    v.messageDe = msgDe;
    v.status = "OPEN";
    em.persist(v);
  }

  private static String normalizeInsuranceCategory(String v) {
    String val = (v == null || v.isBlank()) ? "REGULAR_COMPULSORY" : v.trim().toUpperCase(Locale.ROOT);
    if (!List.of("REGULAR_COMPULSORY", "MIDIJOB", "MINIJOB", "VOLUNTARY_STATUTORY", "PRIVATE_EXEMPT", "NOT_DETERMINED").contains(val)) {
      bad("Ungültige SV-Kategorie.");
    }
    return val;
  }

  private static String defaultSubCategory(String requested, String fallback) {
    if (requested == null || requested.isBlank()) return fallback;
    String val = requested.trim().toUpperCase(Locale.ROOT);
    return List.of("SUBJECT", "EXEMPT", "MINIJOB_TOPUP", "REVIEW_REQUIRED").contains(val) ? val : fallback;
  }

  private static BigDecimal reqRate(BigDecimal v, String fallback) {
    BigDecimal res = v != null ? v : new BigDecimal(fallback);
    if (res.compareTo(BigDecimal.ZERO) < 0 || res.compareTo(BigDecimal.ONE) > 0) bad("Beitragssatz muss zwischen 0 und 1 liegen.");
    return res.setScale(4, RoundingMode.HALF_UP);
  }

  private static String pct(BigDecimal rate) {
    return rate.multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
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

  private InsuranceProfileDto toProfileDto(EmployeeInsuranceProfileEntity p, EmployeeEntity emp, HealthInsuranceFundEntity f) {
    return new InsuranceProfileDto(
      p.insuranceProfileId, p.employeeId,
      emp != null ? emp.employeeCode : "#" + p.employeeId,
      emp != null ? emp.displayName : "#" + p.employeeId,
      emp != null ? emp.legalEntityId : null,
      p.fundId,
      f != null ? f.fundCode : null,
      f != null ? f.fundDisplayName : null,
      f != null ? f.additionalContributionRate : null,
      p.validFrom, p.validTo, p.insuranceCategory, p.pensionCategory,
      p.unemploymentCategory, p.careInsuranceCategory, p.verificationStatus,
      p.legalBasis, p.isChildlessSurcharge, p.eligibleChildrenCount,
      p.kvAdditionalRateOverride, p.rvExemptionMinijob, p.notes
    );
  }

  private EmployeeDeductionDto toDeductionDto(EmployeeDeductionEntity d, EmployeeEntity emp) {
    return new EmployeeDeductionDto(
      d.deductionId, d.employeeId,
      emp != null ? emp.employeeCode : "#" + d.employeeId,
      emp != null ? emp.displayName : "#" + d.employeeId,
      d.deductionCode, d.deductionCategory, d.description, d.legalBasis,
      d.amountEur, d.maxPercentOfNet, d.validFrom, d.validTo, d.targetPeriodId,
      d.approvalStatus, d.approvedByUserId, d.approvedAtUtc, d.rejectionReason
    );
  }
}
