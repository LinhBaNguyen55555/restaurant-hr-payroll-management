package com.restaurant.hrpayroll.service;

import static com.restaurant.hrpayroll.entity.Domain.*;

import tools.jackson.databind.ObjectMapper;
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
public class GermanTaxService {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

  @PersistenceContext
  private EntityManager em;

  private final Store db;
  private final Access access;
  private final AuthService auth;
  private final ObjectMapper mapper;
  private final ElstamChannelAdapter elstam;
  private final PapLohnsteuerEngine papEngine;

  public GermanTaxService(
    Store db,
    Access access,
    AuthService auth,
    ObjectMapper mapper,
    ElstamChannelAdapter elstam,
    PapLohnsteuerEngine papEngine
  ) {
    this.db = db;
    this.access = access;
    this.auth = auth;
    this.mapper = mapper;
    this.elstam = elstam;
    this.papEngine = papEngine;
  }

  public record TaxProfileInput(
    Long employeeId,
    LocalDate validFrom,
    LocalDate validTo,
    Integer taxClass,
    String churchTaxIndicator,
    BigDecimal childAllowanceFactor,
    String taxIdNr,
    String federalStateCode,
    BigDecimal taxFactor,
    BigDecimal taxFreeAllowanceAnnualEur,
    BigDecimal additionalAnnualAmountEur,
    Boolean singleParentRelief,
    String verificationStatus,
    String notes
  ) {}

  public record ElstamSimulateInput(Long employeeId, LocalDate validFrom, Integer preferredTaxClass, String federalStateCode) {}

  public record ElstamLiveSyncInput(String legalEntityId, Long employeeId) {}

  public record TaxRunInput(Long payrollRunId, String papVersion, Boolean isRetroRecalculation) {}

  public record ValidationOverrideInput(String reason) {}

  public record TaxProfileDto(
    Long taxProfileId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String legalEntityId,
    LocalDate validFrom,
    LocalDate validTo,
    Integer taxClass,
    String churchTaxIndicator,
    BigDecimal childAllowanceFactor,
    String elstamStatus,
    String verificationStatus,
    String taxIdNr,
    String federalStateCode,
    String source,
    Integer versionNumber,
    BigDecimal taxFactor,
    BigDecimal taxFreeAllowanceAnnualEur,
    BigDecimal additionalAnnualAmountEur,
    Boolean singleParentRelief,
    String notes
  ) {}

  public record ElstamEventDto(
    Long elstamEventId,
    Long employeeId,
    String employeeName,
    Long taxProfileId,
    String eventType,
    String channelMode,
    String status,
    Integer sourceVersion,
    String payloadJson,
    String message,
    String createdByUserId,
    Instant createdAtUtc
  ) {}

  public record TaxRunDto(
    Long taxRunId,
    Long payrollRunId,
    Long periodId,
    String periodCode,
    String legalEntityId,
    String papVersion,
    Integer taxYear,
    Boolean isRetroRecalculation,
    String status,
    BigDecimal totalTaxableBasisEur,
    BigDecimal totalLohnsteuerEur,
    BigDecimal totalSolzEur,
    BigDecimal totalKistEur,
    String calculatedByUserId,
    Instant calculatedAtUtc
  ) {}

  public record TaxItemDto(
    Long taxItemId,
    Long taxRunId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String taxCategory,
    BigDecimal taxableBasisEur,
    BigDecimal taxFreeAllowanceEur,
    String appliedRateInfo,
    BigDecimal amountEur,
    String federalStateCode,
    String churchTaxIndicator,
    String papVersion
  ) {}

  public record ValidationDto(
    Long validationId,
    Long payrollRunId,
    Long taxRunId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String phase,
    String ruleCode,
    String severity,
    Boolean overridable,
    String messageVi,
    String messageDe,
    String status,
    String overrideReason,
    String overriddenByUserId,
    Instant overriddenAtUtc,
    Instant createdAtUtc
  ) {}

  public record TaxSnapshotDto(
    Long snapshotId,
    Long taxRunId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String papVersion,
    Integer taxProfileVersion,
    BigDecimal taxableBasisEur,
    BigDecimal taxFreeAllowanceEur,
    BigDecimal lohnsteuerEur,
    BigDecimal solzEur,
    BigDecimal kistEur,
    BigDecimal totalTaxEur,
    String inputSnapshotJson,
    String traceJson,
    Instant createdAtUtc
  ) {}

  public record TaxRunDetailDto(
    TaxRunDto run,
    List<TaxItemDto> items,
    List<ValidationDto> validations,
    List<TaxSnapshotDto> snapshots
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
    Map<Long, EmployeeEntity> empMap = loadEmployeesForEntities(entityIds);
    Set<Long> empIds = empMap.keySet();

    List<TaxProfileDto> profiles = empIds.isEmpty() ? List.of() : em.createQuery(
      "select p from EmployeeTaxProfileEntity p where p.employeeId in :eids order by p.employeeId asc, p.validFrom desc, p.taxProfileId desc",
      EmployeeTaxProfileEntity.class
    ).setParameter("eids", empIds).getResultList().stream().map(p -> toProfileDto(p, empMap.get(p.employeeId))).toList();

    List<ElstamEventDto> events = empIds.isEmpty() ? List.of() : em.createQuery(
      "select ev from ElstamEventEntity ev where ev.employeeId in :eids order by ev.elstamEventId desc",
      ElstamEventEntity.class
    ).setParameter("eids", empIds).setMaxResults(40).getResultList().stream().map(ev -> toElstamEventDto(ev, empMap.get(ev.employeeId))).toList();

    List<TaxRunDto> taxRuns = entityIds.isEmpty() ? List.of() : em.createQuery(
      "select r from TaxCalculationRunEntity r where r.legalEntityId in :eids order by r.taxRunId desc",
      TaxCalculationRunEntity.class
    ).setParameter("eids", entityIds).getResultList().stream().map(this::toTaxRunDto).toList();

    List<ValidationDto> validations = payrollRunId == null ? List.of() : listValidationsForPayrollRun(payrollRunId, empMap);

    return Map.of(
      "elstamLiveEnabled", elstam.isLiveEnabled(),
      "supportedPapVersions", papEngine.supportedVersions(),
      "profiles", profiles,
      "elstamEvents", events,
      "taxRuns", taxRuns,
      "validations", validations
    );
  }

  public TaxProfileDto upsertProfile(TaxProfileInput in) {
    access.require("payroll.tax.write");
    if (in == null || in.employeeId() == null) bad("Mitarbeitender ist erforderlich.");
    access.requireManagedEmployee(in.employeeId());
    EmployeeEntity emp = em.find(EmployeeEntity.class, in.employeeId());
    if (emp == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mitarbeitender nicht gefunden.");
    if (in.validFrom() == null) bad("Gültigkeitsdatum ist erforderlich.");
    if (in.validTo() != null && in.validTo().isBefore(in.validFrom())) bad("Enddatum darf nicht vor Startdatum liegen.");
    if (in.taxClass() == null || in.taxClass() < 1 || in.taxClass() > 6) bad("Steuerklasse muss zwischen 1 und 6 liegen.");

    String cleanTaxId = in.taxIdNr() == null ? null : in.taxIdNr().replaceAll("\\s+", "");
    if (cleanTaxId != null && !cleanTaxId.isBlank() && !cleanTaxId.matches("\\d{11}")) {
      bad("Steuer-ID muss aus genau 11 Ziffern bestehen.");
    }

    Integer maxVersion = em.createQuery(
      "select coalesce(max(p.versionNumber), 0) from EmployeeTaxProfileEntity p where p.employeeId=:eid", Integer.class
    ).setParameter("eid", emp.employeeId).getSingleResult();

    EmployeeTaxProfileEntity existingSameStart = em.createQuery(
      "select p from EmployeeTaxProfileEntity p where p.employeeId=:eid and p.validFrom=:vf",
      EmployeeTaxProfileEntity.class
    )
      .setParameter("eid", emp.employeeId)
      .setParameter("vf", in.validFrom())
      .setMaxResults(1)
      .getResultStream()
      .findFirst()
      .orElse(null);

    EmployeeTaxProfileEntity p = existingSameStart != null ? existingSameStart : new EmployeeTaxProfileEntity();
    p.employeeId = emp.employeeId;
    p.validFrom = in.validFrom();
    p.validTo = in.validTo();
    p.taxClass = in.taxClass();
    p.churchTaxIndicator = normalizeChurch(in.churchTaxIndicator());
    p.childAllowanceFactor = in.childAllowanceFactor() == null ? BigDecimal.ZERO : in.childAllowanceFactor().setScale(2, RoundingMode.HALF_UP);
    p.taxIdNr = (cleanTaxId != null && !cleanTaxId.isBlank()) ? cleanTaxId : null;
    p.federalStateCode = normalizeState(in.federalStateCode(), emp.employeeId);
    p.taxFactor = in.taxFactor();
    p.taxFreeAllowanceAnnualEur = money(in.taxFreeAllowanceAnnualEur());
    p.additionalAnnualAmountEur = money(in.additionalAnnualAmountEur());
    p.singleParentRelief = Boolean.TRUE.equals(in.singleParentRelief());
    p.source = "MANUAL";
    p.elstamStatus = "MANUAL_VERIFIED";
    p.verificationStatus = List.of("VERIFIED", "PENDING_REVIEW", "REJECTED").contains(in.verificationStatus())
      ? in.verificationStatus()
      : "VERIFIED";
    p.versionNumber = (maxVersion == null ? 0 : maxVersion) + 1;
    p.notes = in.notes();
    if (existingSameStart == null) {
      em.persist(p);
    }
    em.flush();

    recordElstamEvent(
      emp.employeeId,
      p.taxProfileId,
      "MANUAL_UPDATE",
      "MANUAL",
      "APPLIED",
      p.versionNumber,
      Map.of("taxClass", p.taxClass, "churchTax", p.churchTaxIndicator, "state", p.federalStateCode, "version", p.versionNumber),
      "Hồ sơ thuế cập nhật thủ công (v" + p.versionNumber + ", bậc " + p.taxClass + ")."
    );
    auth.audit(auth.current(), "TAX_PROFILE_UPDATED", p.taxProfileId.toString(), null, emp.displayName + " · StKl " + p.taxClass);
    return toProfileDto(p, emp);
  }

  public TaxProfileDto simulateElstam(ElstamSimulateInput in) {
    access.require("payroll.tax.write");
    if (in == null || in.employeeId() == null) bad("Mitarbeitender ist erforderlich.");
    access.requireManagedEmployee(in.employeeId());
    EmployeeEntity emp = em.find(EmployeeEntity.class, in.employeeId());
    if (emp == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mitarbeitender nicht gefunden.");

    LocalDate effFrom = in.validFrom() != null ? in.validFrom() : LocalDate.now(BERLIN).withDayOfMonth(1);
    String state = normalizeState(in.federalStateCode(), emp.employeeId);
    var sim = elstam.simulateLookup(emp.employeeId, state, in.preferredTaxClass());

    // Close open active prior profiles strictly before effFrom so simulator update is non-conflicting
    List<EmployeeTaxProfileEntity> priorOpen = em.createQuery(
      "select p from EmployeeTaxProfileEntity p where p.employeeId=:eid and (p.validTo is null or p.validTo>=:effFrom)",
      EmployeeTaxProfileEntity.class
    ).setParameter("eid", emp.employeeId).setParameter("effFrom", effFrom).getResultList();
    EmployeeTaxProfileEntity sameStart = null;
    int maxVer = 0;
    for (EmployeeTaxProfileEntity old : priorOpen) {
      maxVer = Math.max(maxVer, old.versionNumber == null ? 1 : old.versionNumber);
      if (old.validFrom.isBefore(effFrom)) {
        old.validTo = effFrom.minusDays(1);
      } else if (old.validFrom.equals(effFrom)) {
        sameStart = old;
      } else if (old.taxClass == null) {
        old.verificationStatus = "REJECTED";
        old.validTo = effFrom.minusDays(1);
      }
    }

    EmployeeTaxProfileEntity next = sameStart != null ? sameStart : new EmployeeTaxProfileEntity();
    next.employeeId = emp.employeeId;
    next.validFrom = effFrom;
    next.validTo = null;
    next.taxClass = sim.taxClass();
    next.churchTaxIndicator = sim.churchTaxIndicator();
    next.childAllowanceFactor = sim.childAllowanceFactor();
    next.federalStateCode = sim.federalStateCode();
    next.taxFactor = sim.taxFactor();
    next.source = "ELSTAM_SIMULATOR";
    next.elstamStatus = "SIMULATED";
    next.verificationStatus = "VERIFIED";
    next.versionNumber = maxVer + 1;
    next.notes = sim.referenceCode();
    if (sameStart == null) {
      em.persist(next);
    }
    em.flush();

    recordElstamEvent(
      emp.employeeId,
      next.taxProfileId,
      "MOCK_RETRIEVAL",
      "ELSTAM_SIMULATOR",
      "APPLIED",
      next.versionNumber,
      Map.of(
        "reference", sim.referenceCode(),
        "taxClass", next.taxClass,
        "churchTax", next.churchTaxIndicator,
        "childFactor", next.childAllowanceFactor
      ),
      sim.message()
    );
    auth.audit(auth.current(), "ELSTAM_SIMULATED", next.taxProfileId.toString(), null, sim.referenceCode());
    return toProfileDto(next, emp);
  }

  public Map<String, Object> attemptLiveElstamSync(ElstamLiveSyncInput in) {
    access.require("payroll.tax.write");
    Long empId = in != null ? in.employeeId() : null;
    if (empId == null) {
      List<String> eids = resolveEntityIds(in != null ? in.legalEntityId() : null);
      empId = eids.isEmpty() ? null : em.createQuery(
        "select e.employeeId from EmployeeEntity e where e.legalEntityId in :eids order by e.employeeId asc", Long.class
      ).setParameter("eids", eids).setMaxResults(1).getResultStream().findFirst().orElse(null);
    } else {
      access.requireManagedEmployee(empId);
    }

    if (!elstam.isLiveEnabled()) {
      if (empId != null) {
        recordElstamEvent(
          empId,
          null,
          "LIVE_SYNC_ATTEMPT",
          "ELSTAM_LIVE",
          "BLOCKED_LIVE_NOT_ENABLED",
          0,
          Map.of("liveEnabled", false, "reason", "LIVE_INTEGRATION_NOT_APPROVED"),
          "Đồng bộ ELStAM trực tuyến bị chặn vì kênh live chưa được cấp phép kích hoạt trên hệ thống."
        );
        em.flush();
      }
      conflict("ELStAM-Live-Synchronisation ist nicht aktiviert. Bitte Genehmigung konfigurieren oder Simulator nutzen.");
    }

    if (empId != null) {
      recordElstamEvent(
        empId, null, "LIVE_SYNC_ATTEMPT", "ELSTAM_LIVE", "APPLIED", 1,
        Map.of("liveEnabled", true), "Đồng bộ ELStAM live đã sẵn sàng."
      );
      em.flush();
    }
    return Map.of("success", true, "liveEnabled", true);
  }

  public TaxRunDetailDto runTaxCalculation(TaxRunInput in) {
    access.require("payroll.tax.write");
    if (in == null || in.payrollRunId() == null) bad("Entgeltlauf ist erforderlich.");
    PayrollRunEntity payrollRun = em.find(PayrollRunEntity.class, in.payrollRunId());
    if (payrollRun == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltlauf nicht gefunden.");
    PayrollPeriodEntity period = em.find(PayrollPeriodEntity.class, payrollRun.periodId);
    if (period == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Abrechnungsperiode nicht gefunden.");
    access.entity(period.legalEntityId);

    if (payrollRun.status == null || payrollRun.status.startsWith("DRAFT")) conflict("Brutto-Entgeltlauf wurde noch nicht berechnet.");
    if ("LOCKED".equals(payrollRun.status) && !Boolean.TRUE.equals(in.isRetroRecalculation())) {
      conflict("Gesperrter Lauf kann nur als historische Nachberechnung (Retro) neu gerechnet werden.");
    }

    String papVersion = (in.papVersion() != null && papEngine.supportedVersions().contains(in.papVersion()))
      ? in.papVersion()
      : papEngine.defaultVersionForYear(period.periodEnd.getYear());
    int papYear = Integer.parseInt(papVersion.substring("PAP_".length()));

    List<PayrollEmployeeResultEntity> empResults = em.createQuery(
      "select r from PayrollEmployeeResultEntity r where r.payrollRunId=:rid order by r.resultId asc",
      PayrollEmployeeResultEntity.class
    ).setParameter("rid", payrollRun.payrollRunId).getResultList();

    TaxCalculationRunEntity taxRun = new TaxCalculationRunEntity();
    taxRun.payrollRunId = payrollRun.payrollRunId;
    taxRun.periodId = period.periodId;
    taxRun.legalEntityId = period.legalEntityId;
    taxRun.papVersion = papVersion;
    taxRun.taxYear = papYear;
    taxRun.isRetroRecalculation = Boolean.TRUE.equals(in.isRetroRecalculation()) || "RETRO".equals(payrollRun.runType);
    taxRun.status = "CALCULATED";
    taxRun.calculatedByUserId = access.actorId();
    em.persist(taxRun);
    em.flush();

    // Preserve OVERRIDDEN statuses from prior validations for the same rule+employee in this payrollRun
    List<PayrollValidationEntity> existingValidations = em.createQuery(
      "select v from PayrollValidationEntity v where v.payrollRunId=:rid and v.phase='TAX'",
      PayrollValidationEntity.class
    ).setParameter("rid", payrollRun.payrollRunId).getResultList();
    Map<String, PayrollValidationEntity> overriddenMap = new HashMap<>();
    List<PayrollValidationEntity> toDelete = new ArrayList<>();
    for (PayrollValidationEntity v : existingValidations) {
      if ("OVERRIDDEN".equals(v.status)) {
        overriddenMap.put(v.employeeId + ":" + v.ruleCode, v);
      } else {
        toDelete.add(v);
      }
    }
    for (PayrollValidationEntity old : toDelete) em.remove(old);
    em.flush();

    BigDecimal sumBasis = ZERO;
    BigDecimal sumLst = ZERO;
    BigDecimal sumSolz = ZERO;
    BigDecimal sumKist = ZERO;
    int openBlockersCount = 0;

    for (PayrollEmployeeResultEntity res : empResults) {
      EmployeeEntity emp = em.find(EmployeeEntity.class, res.employeeId);
      List<PayrollItemEntity> items = em.createQuery(
        "select i from PayrollItemEntity i where i.resultId=:resId", PayrollItemEntity.class
      ).setParameter("resId", res.resultId).getResultList();

      BigDecimal taxableBasis = computeTaxableMonthlyBasis(items);
      List<EmployeeTaxProfileEntity> overlapping = em.createQuery(
        """
        select p from EmployeeTaxProfileEntity p
        where p.employeeId=:eid and p.verificationStatus<>'REJECTED'
          and p.validFrom<=:pEnd and (p.validTo is null or p.validTo>=:pStart)
        order by p.validFrom desc, p.versionNumber desc, p.taxProfileId desc
        """, EmployeeTaxProfileEntity.class
      )
        .setParameter("eid", res.employeeId)
        .setParameter("pEnd", period.periodEnd)
        .setParameter("pStart", period.periodStart)
        .getResultList();

      boolean empBlocked = false;
      EmployeeTaxProfileEntity chosen = null;

      if (overlapping.isEmpty()) {
        empBlocked = createOrKeepValidation(
          overriddenMap, payrollRun.payrollRunId, taxRun.taxRunId, res.employeeId,
          "TAX", "MISSING_TAX_PROFILE", "BLOCKER", false,
          (emp != null ? emp.displayName : "#" + res.employeeId) + ": Chưa có hồ sơ thuế hiệu lực trong kỳ " + period.periodCode + ".",
          (emp != null ? emp.displayName : "#" + res.employeeId) + ": Kein gültiges Steuerprofil im Zeitraum " + period.periodCode + "."
        );
      } else {
        chosen = overlapping.getFirst();
        if (overlapping.size() > 1) {
          boolean conflictOpen = createOrKeepValidation(
            overriddenMap, payrollRun.payrollRunId, taxRun.taxRunId, res.employeeId,
            "TAX", "TAX_PROFILE_DATE_CONFLICT", "BLOCKER", true,
            (emp != null ? emp.displayName : "#" + res.employeeId) + ": Xung đột " + overlapping.size() + " hồ sơ thuế trùng ngày hiệu lực trong kỳ.",
            (emp != null ? emp.displayName : "#" + res.employeeId) + ": Konflikt durch überlappende Steuerprofile im Zeitraum."
          );
          if (conflictOpen) empBlocked = true;
        }
        if (chosen.taxClass == null || chosen.taxClass < 1 || chosen.taxClass > 6) {
          empBlocked = true;
          createOrKeepValidation(
            overriddenMap, payrollRun.payrollRunId, taxRun.taxRunId, res.employeeId,
            "TAX", "MISSING_TAX_CLASS", "BLOCKER", false,
            (emp != null ? emp.displayName : "#" + res.employeeId) + ": Thiếu bậc thuế (Steuerklasse 1–6) bắt buộc.",
            (emp != null ? emp.displayName : "#" + res.employeeId) + ": Steuerklasse (1–6) fehlt im Steuerprofil."
          );
        } else if ("PENDING_REVIEW".equalsIgnoreCase(chosen.verificationStatus)) {
          boolean reviewOpen = createOrKeepValidation(
            overriddenMap, payrollRun.payrollRunId, taxRun.taxRunId, res.employeeId,
            "TAX", "UNVERIFIED_TAX_PROFILE", "BLOCKER", true,
            (emp != null ? emp.displayName : "#" + res.employeeId) + ": Hồ sơ thuế đang ở trạng thái chờ xác minh ELStAM.",
            (emp != null ? emp.displayName : "#" + res.employeeId) + ": Steuerprofil ist noch nicht verifiziert."
          );
          if (reviewOpen) empBlocked = true;
        }
      }

      if (empBlocked || chosen == null || chosen.taxClass == null) {
        openBlockersCount++;
        res.resultStatus = "BLOCKED";
        res.incomeTaxEur = ZERO;
        res.netPayEur = money(res.grossPayEur);
        continue;
      }

      String state = normalizeState(chosen.federalStateCode, res.employeeId);
      PapLohnsteuerEngine.PapCalculationResult papRes = papEngine.calculate(
        new PapLohnsteuerEngine.PapInput(
          papVersion,
          chosen.taxClass,
          taxableBasis,
          chosen.churchTaxIndicator,
          state,
          chosen.childAllowanceFactor,
          chosen.taxFactor,
          chosen.taxFreeAllowanceAnnualEur,
          chosen.additionalAnnualAmountEur,
          Boolean.TRUE.equals(chosen.singleParentRelief)
        )
      );

      // Persist Lohnsteuer, SolZ, KiSt items (F10.03)
      persistTaxItem(taxRun.taxRunId, res.resultId, res.employeeId, "LOHNSTEUER", taxableBasis,
        papRes.annualTaxFreeAllowanceEur(), papVersion + " · Bậc " + chosen.taxClass,
        papRes.monthlyLohnsteuerEur(), state, chosen.churchTaxIndicator, papVersion);

      if (papRes.monthlySolzEur().compareTo(BigDecimal.ZERO) > 0) {
        persistTaxItem(taxRun.taxRunId, res.resultId, res.employeeId, "SOLIDARITAETSZUSCHLAG", taxableBasis,
          papRes.solzFreigrenzeAnnualEur(), "5,5% / Milderungszone",
          papRes.monthlySolzEur(), state, chosen.churchTaxIndicator, papVersion);
      }

      if (papRes.monthlyKistEur().compareTo(BigDecimal.ZERO) > 0) {
        persistTaxItem(taxRun.taxRunId, res.resultId, res.employeeId, "KIRCHENSTEUER", taxableBasis,
          ZERO, papRes.kistRatePercent() + "% (" + state + " · " + chosen.churchTaxIndicator + ")",
          papRes.monthlyKistEur(), state, chosen.churchTaxIndicator, papVersion);
      }

      // Persist Tax Snapshot & Trace (F10.05)
      TaxSnapshotEntity snap = new TaxSnapshotEntity();
      snap.taxRunId = taxRun.taxRunId;
      snap.employeeId = res.employeeId;
      snap.papVersion = papVersion;
      snap.taxProfileVersion = chosen.versionNumber == null ? 1 : chosen.versionNumber;
      snap.taxableBasisEur = papRes.monthlyTaxableGrossEur();
      snap.taxFreeAllowanceEur = papRes.annualTaxFreeAllowanceEur();
      snap.lohnsteuerEur = papRes.monthlyLohnsteuerEur();
      snap.solzEur = papRes.monthlySolzEur();
      snap.kistEur = papRes.monthlyKistEur();
      snap.totalTaxEur = papRes.totalMonthlyTaxEur();
      snap.inputSnapshotJson = papRes.inputSnapshotJson();
      snap.traceJson = papRes.traceJson();
      em.persist(snap);

      res.incomeTaxEur = papRes.totalMonthlyTaxEur();
      res.netPayEur = money(res.grossPayEur.subtract(res.incomeTaxEur).subtract(money(res.employeeSocialContributionsEur)).subtract(money(res.otherDeductionsEur)));
      res.resultStatus = "TAX_CALCULATED";

      sumBasis = sumBasis.add(papRes.monthlyTaxableGrossEur());
      sumLst = sumLst.add(papRes.monthlyLohnsteuerEur());
      sumSolz = sumSolz.add(papRes.monthlySolzEur());
      sumKist = sumKist.add(papRes.monthlyKistEur());
    }

    taxRun.totalTaxableBasisEur = money(sumBasis);
    taxRun.totalLohnsteuerEur = money(sumLst);
    taxRun.totalSolzEur = money(sumSolz);
    taxRun.totalKistEur = money(sumKist);
    taxRun.status = openBlockersCount > 0 ? "BLOCKED" : (!overriddenMap.isEmpty() ? "OVERRIDDEN" : "CALCULATED");

    if (!"LOCKED".equals(payrollRun.status)) {
      payrollRun.status = openBlockersCount > 0 ? "GROSS_CALCULATED" : "TAX_CALCULATED";
    }
    em.flush();

    auth.audit(auth.current(), "TAX_CALCULATION_EXECUTED", taxRun.taxRunId.toString(), null, papVersion + " · blockers=" + openBlockersCount);
    return getTaxRunDetail(taxRun.taxRunId);
  }

  public ValidationDto overrideValidation(Long validationId, ValidationOverrideInput in) {
    access.require("payroll.tax.write");
    PayrollValidationEntity v = em.find(PayrollValidationEntity.class, validationId);
    if (v == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Validierung nicht gefunden.");
    PayrollRunEntity run = em.find(PayrollRunEntity.class, v.payrollRunId);
    if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Entgeltlauf nicht gefunden.");
    access.entity(run.legalEntityId);
    if (!Boolean.TRUE.equals(v.overridable)) {
      bad("Pflichtdaten-Blocker (z. B. fehlende Steuerklasse) können nicht per Override umgangen werden.");
    }
    String reason = in == null || in.reason() == null ? "" : in.reason().trim();
    if (reason.length() < 10) bad("Bitte geben Sie eine Begründung mit mindestens 10 Zeichen an.");

    v.status = "OVERRIDDEN";
    v.overrideReason = reason;
    v.overriddenByUserId = access.actorId();
    v.overriddenAtUtc = Instant.now();
    em.flush();

    auth.audit(auth.current(), "TAX_VALIDATION_OVERRIDDEN", v.validationId.toString(), null, reason);
    EmployeeEntity emp = v.employeeId == null ? null : em.find(EmployeeEntity.class, v.employeeId);
    return toValidationDto(v, emp);
  }

  public TaxRunDetailDto getTaxRunDetail(Long taxRunId) {
    access.require("payroll.read");
    TaxCalculationRunEntity run = em.find(TaxCalculationRunEntity.class, taxRunId);
    if (run == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Steuerberechnung nicht gefunden.");
    access.entity(run.legalEntityId);

    Map<Long, EmployeeEntity> empMap = loadEmployeesForEntities(List.of(run.legalEntityId));

    List<TaxItemDto> items = em.createQuery(
      "select i from PayrollTaxItemEntity i where i.taxRunId=:tid order by i.employeeId asc, i.taxItemId asc",
      PayrollTaxItemEntity.class
    ).setParameter("tid", taxRunId).getResultList().stream().map(i -> {
      EmployeeEntity emp = empMap.get(i.employeeId);
      return new TaxItemDto(
        i.taxItemId, i.taxRunId, i.employeeId,
        emp != null ? emp.employeeCode : "#" + i.employeeId,
        emp != null ? emp.displayName : "#" + i.employeeId,
        i.taxCategory, i.taxableBasisEur, i.taxFreeAllowanceEur,
        i.appliedRateInfo, i.amountEur, i.federalStateCode, i.churchTaxIndicator, i.papVersion
      );
    }).toList();

    List<ValidationDto> validations = listValidationsForPayrollRun(run.payrollRunId, empMap);

    List<TaxSnapshotDto> snapshots = em.createQuery(
      "select s from TaxSnapshotEntity s where s.taxRunId=:tid order by s.employeeId asc", TaxSnapshotEntity.class
    ).setParameter("tid", taxRunId).getResultList().stream().map(s -> {
      EmployeeEntity emp = empMap.get(s.employeeId);
      return new TaxSnapshotDto(
        s.snapshotId, s.taxRunId, s.employeeId,
        emp != null ? emp.employeeCode : "#" + s.employeeId,
        emp != null ? emp.displayName : "#" + s.employeeId,
        s.papVersion, s.taxProfileVersion, s.taxableBasisEur, s.taxFreeAllowanceEur,
        s.lohnsteuerEur, s.solzEur, s.kistEur, s.totalTaxEur, s.inputSnapshotJson, s.traceJson, s.createdAtUtc
      );
    }).toList();

    return new TaxRunDetailDto(toTaxRunDto(run), items, validations, snapshots);
  }

  public List<PapLohnsteuerEngine.GoldenCaseEvaluation> getGoldenCases() {
    access.require("payroll.read");
    return papEngine.evaluateGoldenCases();
  }

  private boolean createOrKeepValidation(
    Map<String, PayrollValidationEntity> overriddenMap,
    Long payrollRunId,
    Long taxRunId,
    Long employeeId,
    String phase,
    String ruleCode,
    String severity,
    boolean overridable,
    String messageVi,
    String messageDe
  ) {
    PayrollValidationEntity existing = overriddenMap.get(employeeId + ":" + ruleCode);
    if (existing != null) {
      existing.taxRunId = taxRunId;
      return false; // Overridden -> not blocking!
    }
    PayrollValidationEntity v = new PayrollValidationEntity();
    v.payrollRunId = payrollRunId;
    v.taxRunId = taxRunId;
    v.employeeId = employeeId;
    v.phase = phase;
    v.ruleCode = ruleCode;
    v.severity = severity;
    v.overridable = overridable;
    v.messageVi = messageVi;
    v.messageDe = messageDe;
    v.status = "OPEN";
    em.persist(v);
    return "BLOCKER".equals(severity);
  }

  private void persistTaxItem(
    Long taxRunId,
    Long resultId,
    Long employeeId,
    String category,
    BigDecimal basis,
    BigDecimal allowance,
    String rateInfo,
    BigDecimal amount,
    String stateCode,
    String churchIndicator,
    String papVersion
  ) {
    PayrollTaxItemEntity ti = new PayrollTaxItemEntity();
    ti.taxRunId = taxRunId;
    ti.resultId = resultId;
    ti.employeeId = employeeId;
    ti.taxCategory = category;
    ti.taxableBasisEur = money(basis);
    ti.taxFreeAllowanceEur = money(allowance);
    ti.appliedRateInfo = rateInfo;
    ti.amountEur = money(amount);
    ti.federalStateCode = stateCode;
    ti.churchTaxIndicator = churchIndicator;
    ti.papVersion = papVersion;
    em.persist(ti);
  }

  private BigDecimal computeTaxableMonthlyBasis(List<PayrollItemEntity> items) {
    BigDecimal basis = ZERO;
    for (PayrollItemEntity i : items) {
      if ("TAX_EXEMPT".equalsIgnoreCase(i.incomeTaxTreatment) || "FLAT_TAX".equalsIgnoreCase(i.incomeTaxTreatment)) continue;
      BigDecimal netTaxable = money(i.amountEur).subtract(money(i.taxExemptAmountEur)).max(ZERO);
      basis = basis.add(netTaxable);
    }
    return money(basis);
  }

  private List<ValidationDto> listValidationsForPayrollRun(Long payrollRunId, Map<Long, EmployeeEntity> empMap) {
    return em.createQuery(
      "select v from PayrollValidationEntity v where v.payrollRunId=:rid order by v.status asc, v.severity asc, v.validationId asc",
      PayrollValidationEntity.class
    ).setParameter("rid", payrollRunId).getResultList().stream().map(v -> toValidationDto(v, empMap.get(v.employeeId))).toList();
  }

  private void recordElstamEvent(
    Long employeeId,
    Long taxProfileId,
    String eventType,
    String channelMode,
    String status,
    int sourceVersion,
    Map<String, Object> payload,
    String message
  ) {
    ElstamEventEntity ev = new ElstamEventEntity();
    ev.employeeId = employeeId;
    ev.taxProfileId = taxProfileId;
    ev.eventType = eventType;
    ev.channelMode = channelMode;
    ev.status = status;
    ev.sourceVersion = sourceVersion;
    try {
      ev.payloadJson = mapper.writeValueAsString(payload);
    } catch (Exception ignored) {
      ev.payloadJson = "{}";
    }
    ev.message = message;
    ev.createdByUserId = access.actorId();
    em.persist(ev);
  }

  private String normalizeChurch(String v) {
    if (v == null || v.isBlank()) return "NONE";
    String c = v.trim().toUpperCase(Locale.ROOT);
    return List.of("NONE", "EV", "RK", "AK").contains(c) ? c : "NONE";
  }

  private String normalizeState(String requested, Long employeeId) {
    if (requested != null && !requested.isBlank()) return requested.trim().toUpperCase(Locale.ROOT);
    if (employeeId != null) {
      var assigns = access.assignments(employeeId, LocalDate.now(BERLIN));
      if (!assigns.isEmpty() && assigns.getFirst().branchId != null) {
        Branch b = em.find(Branch.class, assigns.getFirst().branchId);
        if (b != null && b.stateCode != null && !b.stateCode.isBlank()) return b.stateCode.toUpperCase(Locale.ROOT);
      }
    }
    return "BW";
  }

  private List<String> resolveEntityIds(String requestedEntityId) {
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

  private Map<Long, EmployeeEntity> loadEmployeesForEntities(List<String> entityIds) {
    if (entityIds.isEmpty()) return Map.of();
    Map<Long, EmployeeEntity> map = new LinkedHashMap<>();
    for (EmployeeEntity e : em.createQuery(
      "select e from EmployeeEntity e where e.legalEntityId in :eids order by e.employeeCode asc",
      EmployeeEntity.class
    ).setParameter("eids", entityIds).getResultList()) {
      map.put(e.employeeId, e);
    }
    return map;
  }

  private TaxProfileDto toProfileDto(EmployeeTaxProfileEntity p, EmployeeEntity emp) {
    return new TaxProfileDto(
      p.taxProfileId, p.employeeId,
      emp != null ? emp.employeeCode : "#" + p.employeeId,
      emp != null ? emp.displayName : "#" + p.employeeId,
      emp != null ? emp.legalEntityId : null,
      p.validFrom, p.validTo, p.taxClass, p.churchTaxIndicator, p.childAllowanceFactor,
      p.elstamStatus, p.verificationStatus, p.taxIdNr, p.federalStateCode, p.source,
      p.versionNumber, p.taxFactor, p.taxFreeAllowanceAnnualEur, p.additionalAnnualAmountEur,
      p.singleParentRelief, p.notes
    );
  }

  private ElstamEventDto toElstamEventDto(ElstamEventEntity ev, EmployeeEntity emp) {
    return new ElstamEventDto(
      ev.elstamEventId, ev.employeeId,
      emp != null ? emp.displayName : "#" + ev.employeeId,
      ev.taxProfileId, ev.eventType, ev.channelMode, ev.status, ev.sourceVersion,
      ev.payloadJson, ev.message, ev.createdByUserId, ev.createdAtUtc
    );
  }

  private TaxRunDto toTaxRunDto(TaxCalculationRunEntity r) {
    PayrollPeriodEntity p = em.find(PayrollPeriodEntity.class, r.periodId);
    return new TaxRunDto(
      r.taxRunId, r.payrollRunId, r.periodId,
      p != null ? p.periodCode : String.valueOf(r.periodId),
      r.legalEntityId, r.papVersion, r.taxYear, r.isRetroRecalculation, r.status,
      r.totalTaxableBasisEur, r.totalLohnsteuerEur, r.totalSolzEur, r.totalKistEur,
      r.calculatedByUserId, r.calculatedAtUtc
    );
  }

  private ValidationDto toValidationDto(PayrollValidationEntity v, EmployeeEntity emp) {
    return new ValidationDto(
      v.validationId, v.payrollRunId, v.taxRunId, v.employeeId,
      emp != null ? emp.employeeCode : (v.employeeId != null ? "#" + v.employeeId : ""),
      emp != null ? emp.displayName : (v.employeeId != null ? "#" + v.employeeId : "Toàn kỳ"),
      v.phase, v.ruleCode, v.severity, v.overridable,
      v.messageVi, v.messageDe, v.status, v.overrideReason, v.overriddenByUserId, v.overriddenAtUtc, v.createdAtUtc
    );
  }
}
