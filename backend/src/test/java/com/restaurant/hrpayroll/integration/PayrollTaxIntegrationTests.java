package com.restaurant.hrpayroll.integration;

import static com.restaurant.hrpayroll.entity.Domain.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.restaurant.hrpayroll.entity.*;
import com.restaurant.hrpayroll.repository.Store;
import com.restaurant.hrpayroll.service.AuthService;
import com.restaurant.hrpayroll.service.EmployeeService;
import com.restaurant.hrpayroll.service.MfaService;
import com.restaurant.hrpayroll.service.PapLohnsteuerEngine;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@ActiveProfiles("test")
@SpringBootTest(
  properties = {
    "spring.datasource.url=jdbc:h2:mem:payrolltaxtests;DB_CLOSE_DELAY=-1",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "app.seed-demo=true",
    "app.mfa-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "app.elstam.live-enabled=false",
  }
)
@AutoConfigureMockMvc
@Transactional
class PayrollTaxIntegrationTests {

  @Autowired
  MockMvc mvc;

  @Autowired
  Store db;

  @Autowired
  MfaService mfa;

  @Autowired
  ObjectMapper json;

  @Autowired
  AuthService auth;

  @Autowired
  EmployeeService employeeService;

  @Autowired
  PapLohnsteuerEngine papEngine;

  @PersistenceContext
  EntityManager em;

  @BeforeEach
  void resetRateLimitState() {
    auth.clearRateLimits();
  }

  private String body(Object o) {
    return json.writeValueAsString(o);
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession) mvc
      .perform(
        post("/api/v1/auth/login")
          .with(csrf())
          .contentType("application/json")
          .content(body(Map.of("email", email, "password", "Atelier!2026Demo")))
      )
      .andExpect(status().isOk())
      .andReturn()
      .getRequest()
      .getSession();
  }

  private void enroll(MockHttpSession session) throws Exception {
    String response = mvc
      .perform(post("/api/v1/auth/mfa/setup").session(session).with(csrf()))
      .andExpect(status().isOk())
      .andReturn()
      .getResponse()
      .getContentAsString();
    String secret = json.readTree(response).get("secret").asString();
    mvc
      .perform(
        post("/api/v1/auth/mfa/verify")
          .session(session)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(Map.of("code", mfa.code(secret, Instant.now().getEpochSecond() / 30), "enroll", true))
          )
      )
      .andExpect(status().isOk());
  }

  private MockHttpSession hr() throws Exception {
    var s = login("hr@atelier.local");
    enroll(s);
    return s;
  }

  private MockHttpSession admin() throws Exception {
    var s = login("admin@atelier.local");
    enroll(s);
    return s;
  }

  private JsonNode okJson(MockHttpServletRequestBuilder req) throws Exception {
    String content = mvc.perform(req).andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString();
    return json.readTree(content);
  }

  private MockHttpServletRequestBuilder submit(String path, MockHttpSession session, Object input) {
    return post(path).session(session).with(csrf()).contentType("application/json").content(body(input));
  }

  private Branch demoBranch(String code) {
    return db.all(Branch.class).stream().filter(b -> code.equals(b.code)).findFirst().orElseThrow();
  }

  private EmployeeEntity demoEmployee() {
    return db.all(EmployeeEntity.class).stream().filter(e -> "employee@atelier.local".equals(e.email)).findFirst().orElseThrow();
  }

  @Test
  void f09AndF10RespectRbacForAdminAndEmployee() throws Exception {
    var adminSession = admin();
    var empSession = login("employee@atelier.local");

    // System admin cannot access payroll runs or employee tax profiles (SoD)
    mvc.perform(get("/api/v1/payroll/overview").session(adminSession)).andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/tax/overview").session(adminSession)).andExpect(status().isForbidden());

    // Employee cannot run payroll or view company tax panel, only their own payslips
    mvc.perform(get("/api/v1/payroll/overview").session(empSession)).andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/tax/overview").session(empSession)).andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/payroll/my").session(empSession)).andExpect(status().isOk());
  }

  @Test
  void f09GrossPayrollComputesHourlyMonthlySfnEarningsAbsenceDedupAndCostReconciliation() throws Exception {
    var hrSession = hr();
    var manager = login("manager@atelier.local");
    var empSession = login("employee@atelier.local");
    var strBranch = demoBranch("STR-01");
    var mucBranch = demoBranch("MUC-05");
    EmployeeEntity hourlyEmp = demoEmployee();

    // Create a MONTHLY salary employee in MUC-05
    PositionEntity leadPos = db.all(PositionEntity.class).stream().filter(p -> "LEAD".equals(p.positionCode)).findFirst().orElseThrow();
    EmployeeEntity monthlyEmp = employeeService.createEmployee(new EmployeeService.EmployeeInput(
      "AT-MONTHLY-01",
      strBranch.legalEntityId,
      mucBranch.id,
      leadPos.positionId,
      "Lukas",
      "Monthly",
      LocalDate.of(1988, 5, 10),
      null,
      LocalDate.of(2026, 1, 1),
      "UNLIMITED",
      "MONTHLY",
      2400,
      null,
      new BigDecimal("3500.00")
    ));

    // Create payroll period 2026-11 (contains Nov 1 Allerheiligen BW/BY and Mon..Fri weekdays)
    JsonNode periodNode = okJson(submit("/api/v1/payroll/periods", hrSession, Map.of(
      "legalEntityId", strBranch.legalEntityId,
      "periodCode", "2026-11",
      "periodStart", "2026-11-01",
      "periodEnd", "2026-11-30",
      "paymentDueDate", "2026-12-05"
    )));
    long periodId = periodNode.get("periodId").asLong();

    // Record worked night timesheet on 2026-11-02 for hourlyEmp (8h net + 30m break -> clean ArbZG + SFN night allowance!)
    long tsId = okJson(submit("/api/v1/attendance/manual-entry", manager, Map.of(
      "branchId", strBranch.id,
      "employeeId", hourlyEmp.employeeId,
      "workDate", "2026-11-02",
      "startUtc", "2026-11-02T21:00:00Z",
      "endUtc", "2026-11-03T05:30:00Z",
      "breakMinutes", 30,
      "reason", "Ca đêm khai trương"
    ))).get("timesheetId").asLong();
    mvc.perform(submit("/api/v1/reconciliation/timesheets/" + tsId + "/approve", manager, Map.of()))
      .andExpect(status().isOk());

    // Ensure hourlyEmp has SFN allowance calculated on tsId
    mvc.perform(post("/api/v1/allowances/calculate/" + tsId).session(hrSession).with(csrf()))
      .andExpect(status().isOk());

    // Leave request covering both 2026-11-02 (ALREADY WORKED -> must be deduplicated!) and 2026-11-03 (unworked Tuesday -> PAID!)
    var annualType = db.all(LeaveTypeEntity.class).stream().filter(t -> "ANNUAL".equals(t.leaveCode)).findFirst().orElseThrow();
    long leaveId = okJson(submit("/api/v1/leaves/requests", empSession, Map.of(
      "leaveTypeId", annualType.leaveTypeId,
      "startDate", "2026-11-02",
      "endDate", "2026-11-03"
    ))).get("leaveRequestId").asLong();
    mvc.perform(submit("/api/v1/leaves/requests/" + leaveId + "/approve", manager, Map.of("notes", "OK"))).andExpect(status().isOk());

    // Seed a weekday public holiday in BW (Buß- und Bettag test date on 2026-11-18) so hourlyEmp gets holiday pay without duplicate
    PublicHolidayEntity extraHoliday = new PublicHolidayEntity();
    extraHoliday.stateCode = "BW";
    extraHoliday.holidayDate = LocalDate.of(2026, 11, 18);
    extraHoliday.holidayCode = "TEST_HOLIDAY";
    extraHoliday.holidayNameDe = "Testfeiertag";
    extraHoliday.isStatutory = true;
    extraHoliday.verificationStatus = "VERIFIED";
    db.save(extraHoliday);
    em.flush();

    // Load overview for default earningTypes and add RECURRING + ONE_TIME earnings
    JsonNode overview = okJson(get("/api/v1/payroll/overview").param("legalEntityId", strBranch.legalEntityId).session(hrSession));
    long bonusTypeId = -1;
    long transitTypeId = -1;
    for (JsonNode et : overview.get("earningTypes")) {
      if ("PERFORMANCE_BONUS".equals(et.get("code").asString())) bonusTypeId = et.get("earningTypeId").asLong();
      if ("TRANSIT_PASS".equals(et.get("code").asString())) transitTypeId = et.get("earningTypeId").asLong();
    }
    assertTrue(bonusTypeId > 0 && transitTypeId > 0);

    okJson(submit("/api/v1/payroll/employee-earnings", hrSession, Map.of(
      "employeeId", hourlyEmp.employeeId,
      "earningTypeId", bonusTypeId,
      "amountEur", 200.00,
      "validFrom", "2026-11-01",
      "targetPeriodId", periodId,
      "branchId", strBranch.id,
      "notes", "Thưởng doanh số tháng 11"
    )));
    okJson(submit("/api/v1/payroll/employee-earnings", hrSession, Map.of(
      "employeeId", monthlyEmp.employeeId,
      "earningTypeId", transitTypeId,
      "amountEur", 49.00,
      "validFrom", "2026-01-01",
      "branchId", mucBranch.id
    )));

    // Compute Gross Payroll Run (F09.01..F09.05)
    JsonNode detail = okJson(submit("/api/v1/payroll/runs", hrSession, Map.of(
      "periodId", periodId,
      "runType", "REGULAR",
      "notes", "Chạy bảng lương gộp kiểm thử"
    )));
    assertEquals("GROSS_CALCULATED", detail.get("run").get("status").asString());
    assertTrue(detail.get("reconciliation").get("balanced").asBoolean());

    // Assert hourly employee has BASE_PAY + ALLOWANCE + PAID_ABSENCE + BONUS, and same-day leave 2026-11-02 was SKIPPED_WORKED_SAME_DAY
    JsonNode hourlyResult = null;
    JsonNode monthlyResult = null;
    for (JsonNode res : detail.get("employeeResults")) {
      if (res.get("employeeId").asLong() == hourlyEmp.employeeId) hourlyResult = res;
      if (res.get("employeeId").asLong() == monthlyEmp.employeeId) monthlyResult = res;
    }
    assertNotNull(hourlyResult);
    assertNotNull(monthlyResult);
    assertTrue(hourlyResult.get("basePayEur").asDouble() > 100.0);
    assertTrue(hourlyResult.get("allowancesEur").asDouble() > 0.0);
    assertTrue(hourlyResult.get("paidAbsenceEur").asDouble() > 200.0); // 1 leave day + 1 holiday = 16h * 16 = 256 EUR!
    assertEquals(200.00, hourlyResult.get("otherEarningsEur").asDouble(), 0.01);
    assertEquals(3549.00, monthlyResult.get("grossPayEur").asDouble(), 0.01);

    boolean foundSameDayDedup = false;
    boolean foundUnworkedLeavePaid = false;
    for (JsonNode ap : detail.get("absencePayCalculations")) {
      if (ap.get("employeeId").asLong() == hourlyEmp.employeeId && "2026-11-02".equals(ap.get("absenceDate").asString())) {
        assertEquals("SKIPPED_WORKED_SAME_DAY", ap.get("status").asString());
        assertEquals(0.0, ap.get("grossAmountEur").asDouble(), 0.001);
        foundSameDayDedup = true;
      }
      if (ap.get("employeeId").asLong() == hourlyEmp.employeeId && "2026-11-03".equals(ap.get("absenceDate").asString())) {
        assertEquals("PAID", ap.get("status").asString());
        assertEquals(128.00, ap.get("grossAmountEur").asDouble(), 0.01);
        foundUnworkedLeavePaid = true;
      }
    }
    assertTrue(foundSameDayDedup);
    assertTrue(foundUnworkedLeavePaid);

    // Employee self payslip shows calculated gross breakdown
    JsonNode myPayslips = okJson(get("/api/v1/payroll/my").session(empSession));
    assertTrue(myPayslips.isArray() && myPayslips.size() >= 1);
  }

  @Test
  void f09MinimumWageFlagsRiskWhenNonQualifyingOrLowImpliedRateAndSupportsReview() throws Exception {
    var hrSession = hr();
    var strBranch = demoBranch("STR-01");
    PositionEntity pos = db.all(PositionEntity.class).stream().findFirst().orElseThrow();

    // Create a monthly employee whose wage rate is bypassed via manual low monthly rate in DB so MiLoG triggers RISK (<13.90/h)
    EmployeeEntity lowEmp = employeeService.createEmployee(new EmployeeService.EmployeeInput(
      "AT-LOW-01", strBranch.legalEntityId, strBranch.id, pos.positionId,
      "Felix", "Lowwage", LocalDate.of(1999, 3, 12), null,
      LocalDate.of(2026, 1, 1), "UNLIMITED", "MONTHLY", 2400, null, new BigDecimal("2500.00")
    ));
    // Simulate a legacy or erroneous approved wage of 2000 EUR/month (~11.54 EUR/h < 13.90 MiLoG)
    WageRateEntity wr = em.createQuery(
      "select w from WageRateEntity w join EmploymentContractEntity c on c.contractId=w.contractId where c.employeeId=:eid",
      WageRateEntity.class
    ).setParameter("eid", lowEmp.employeeId).getSingleResult();
    wr.grossMonthlyEur = new BigDecimal("2000.00");
    em.flush();

    long periodId = okJson(submit("/api/v1/payroll/periods", hrSession, Map.of(
      "legalEntityId", strBranch.legalEntityId,
      "periodCode", "2026-10",
      "periodStart", "2026-10-01",
      "periodEnd", "2026-10-31",
      "paymentDueDate", "2026-11-05"
    ))).get("periodId").asLong();

    JsonNode detail = okJson(submit("/api/v1/payroll/runs", hrSession, Map.of(
      "periodId", periodId, "runType", "REGULAR", "notes", "Check MiLoG"
    )));

    JsonNode riskCheck = null;
    for (JsonNode mw : detail.get("minimumWageChecks")) {
      if (mw.get("employeeId").asLong() == lowEmp.employeeId) riskCheck = mw;
    }
    assertNotNull(riskCheck);
    assertEquals("RISK", riskCheck.get("severity").asString());
    assertEquals("PENDING_REVIEW", riskCheck.get("reviewStatus").asString());
    assertTrue(riskCheck.get("shortfallEur").asDouble() > 100.0);

    long checkId = riskCheck.get("checkId").asLong();
    JsonNode reviewed = okJson(submit("/api/v1/payroll/minimum-wage/" + checkId + "/review", hrSession, Map.of(
      "status", "RESOLVED",
      "notes", "Đã lập phiếu truy lĩnh điều chỉnh đạt chuẩn 13,90 EUR/h"
    )));
    assertEquals("RESOLVED", reviewed.get("reviewStatus").asString());
  }

  @Test
  void f10ElstamLiveDisabledByDefaultSimulatorPapGoldenCasesBlockersOverrideAndLock() throws Exception {
    var hrSession = hr();
    var strBranch = demoBranch("STR-01");
    EmployeeEntity emp = demoEmployee();

    // 1. ELStAM Live Sync MUST fail with 409 Conflict when app.elstam.live-enabled=false & audit row persisted
    mvc.perform(submit("/api/v1/tax/elstam/sync-live", hrSession, Map.of(
      "legalEntityId", strBranch.legalEntityId,
      "employeeId", emp.employeeId
    ))).andExpect(status().isConflict());

    JsonNode taxOverviewAfterLive = okJson(get("/api/v1/tax/overview").param("legalEntityId", strBranch.legalEntityId).session(hrSession));
    assertFalse(taxOverviewAfterLive.get("elstamLiveEnabled").asBoolean());
    boolean blockedLogged = false;
    for (JsonNode ev : taxOverviewAfterLive.get("elstamEvents")) {
      if ("BLOCKED_LIVE_NOT_ENABLED".equals(ev.get("status").asString())) blockedLogged = true;
    }
    assertTrue(blockedLogged);

    // 2. Golden Cases from tax specialist must 100% PASS across 2025/2026, SolZ & BY/BW 8% vs BE 9%
    JsonNode golden = okJson(get("/api/v1/tax/pap/golden-cases").session(hrSession));
    assertTrue(golden.size() >= 6);
    for (JsonNode g : golden) {
      assertTrue(g.get("passed").asBoolean(), "Golden case failed: " + g.get("caseId"));
    }

    // Verify KiSt BY 8% vs BE 9% & Class III < Class I directly on engine
    var resBe = papEngine.calculate(new PapLohnsteuerEngine.PapInput(
      "PAP_2026", 1, new BigDecimal("3500.00"), "EV", "BE", BigDecimal.ZERO, null, BigDecimal.ZERO, BigDecimal.ZERO, false));
    var resBy = papEngine.calculate(new PapLohnsteuerEngine.PapInput(
      "PAP_2026", 1, new BigDecimal("3500.00"), "EV", "BY", BigDecimal.ZERO, null, BigDecimal.ZERO, BigDecimal.ZERO, false));
    var resClass3 = papEngine.calculate(new PapLohnsteuerEngine.PapInput(
      "PAP_2026", 3, new BigDecimal("3500.00"), "EV", "BY", BigDecimal.ZERO, null, BigDecimal.ZERO, BigDecimal.ZERO, false));
    assertEquals(new BigDecimal("9.00"), resBe.kistRatePercent());
    assertEquals(new BigDecimal("8.00"), resBy.kistRatePercent());
    assertTrue(resBe.monthlyKistEur().compareTo(resBy.monthlyKistEur()) > 0);
    assertTrue(resClass3.monthlyLohnsteuerEur().compareTo(resBy.monthlyLohnsteuerEur()) < 0);

    // 3. Create period & gross payroll run (no tax profiles yet -> must create MISSING_TAX_PROFILE blocker)
    long periodId = okJson(submit("/api/v1/payroll/periods", hrSession, Map.of(
      "legalEntityId", strBranch.legalEntityId,
      "periodCode", "2026-09",
      "periodStart", "2026-09-01",
      "periodEnd", "2026-09-30",
      "paymentDueDate", "2026-10-05"
    ))).get("periodId").asLong();

    long runId = okJson(submit("/api/v1/payroll/runs", hrSession, Map.of(
      "periodId", periodId, "runType", "REGULAR", "notes", "Test F10 validation"
    ))).get("run").get("payrollRunId").asLong();

    // Give 19 other demo employees valid simulated ELStAM profiles, leave emp (employee@atelier.local) missing tax class
    List<EmployeeEntity> allEmps = em.createQuery(
      "select e from EmployeeEntity e where e.legalEntityId=:eid", EmployeeEntity.class
    ).setParameter("eid", strBranch.legalEntityId).getResultList();
    for (EmployeeEntity other : allEmps) {
      if (!other.employeeId.equals(emp.employeeId)) {
        okJson(submit("/api/v1/tax/elstam/simulate", hrSession, Map.of(
          "employeeId", other.employeeId, "validFrom", "2026-09-01", "preferredTaxClass", 1, "federalStateCode", "BW"
        )));
      }
    }

    // Create a draft tax profile WITHOUT taxClass for emp via entity (like initial NOT_SYNCED rows in DB), or simulate missing profile:
    // Running Tax now should flag MISSING_TAX_PROFILE (overridable=false) for emp!
    JsonNode blockedTaxRun = okJson(submit("/api/v1/tax/runs", hrSession, Map.of(
      "payrollRunId", runId, "papVersion", "PAP_2026", "isRetroRecalculation", false
    )));
    assertEquals("BLOCKED", blockedTaxRun.get("run").get("status").asString());

    long missingValId = -1;
    for (JsonNode v : blockedTaxRun.get("validations")) {
      if (emp.employeeId.equals(v.get("employeeId").asLong()) && "MISSING_TAX_PROFILE".equals(v.get("ruleCode").asString())) {
        missingValId = v.get("validationId").asLong();
      }
    }
    assertTrue(missingValId > 0);

    // Non-overridable blocker rejects override with 400 Bad Request; Lock rejects with 409 Conflict!
    mvc.perform(submit("/api/v1/tax/validations/" + missingValId + "/override", hrSession, Map.of(
      "reason", "Cố gắng bỏ qua thiếu bậc thuế"
    ))).andExpect(status().isBadRequest());
    mvc.perform(submit("/api/v1/payroll/runs/" + runId + "/lock", hrSession, Map.of()))
      .andExpect(status().isConflict());

    // Now simulate ELStAM for emp + add an overlapping profile that is PENDING_REVIEW to test legitimate override workflow!
    okJson(submit("/api/v1/tax/profiles", hrSession, Map.of(
      "employeeId", emp.employeeId,
      "validFrom", "2026-09-01",
      "taxClass", 1,
      "churchTaxIndicator", "EV",
      "childAllowanceFactor", 0.5,
      "federalStateCode", "BW",
      "verificationStatus", "VERIFIED"
    )));
    okJson(submit("/api/v1/tax/profiles", hrSession, Map.of(
      "employeeId", emp.employeeId,
      "validFrom", "2026-09-10",
      "taxClass", 1,
      "churchTaxIndicator", "EV",
      "federalStateCode", "BW",
      "verificationStatus", "VERIFIED"
    )));

    JsonNode conflictTaxRun = okJson(submit("/api/v1/tax/runs", hrSession, Map.of(
      "payrollRunId", runId, "papVersion", "PAP_2026", "isRetroRecalculation", false
    )));
    assertEquals("BLOCKED", conflictTaxRun.get("run").get("status").asString());

    long conflictValId = -1;
    for (JsonNode v : conflictTaxRun.get("validations")) {
      if (emp.employeeId.equals(v.get("employeeId").asLong())
        && "TAX_PROFILE_DATE_CONFLICT".equals(v.get("ruleCode").asString())
        && "OPEN".equals(v.get("status").asString())) {
        conflictValId = v.get("validationId").asLong();
      }
    }
    assertTrue(conflictValId > 0);

    // Short override reason (<10 chars) is rejected; valid >=10 char reason succeeds!
    mvc.perform(submit("/api/v1/tax/validations/" + conflictValId + "/override", hrSession, Map.of("reason", "Ngắn")))
      .andExpect(status().isBadRequest());
    okJson(submit("/api/v1/tax/validations/" + conflictValId + "/override", hrSession, Map.of(
      "reason", "Đã xác minh hồ sơ thuế mới nhất bậc I đúng hiệu lực từ ngày 10/09."
    )));

    // Re-run tax -> OVERRIDDEN -> Snapshot & Trace populated -> Lock succeeds -> Historical Retro PAP_2025 recalculation succeeds!
    JsonNode cleanTaxRun = okJson(submit("/api/v1/tax/runs", hrSession, Map.of(
      "payrollRunId", runId, "papVersion", "PAP_2026", "isRetroRecalculation", false
    )));
    assertEquals("OVERRIDDEN", cleanTaxRun.get("run").get("status").asString());
    assertTrue(cleanTaxRun.get("snapshots").size() >= 1);
    assertTrue(cleanTaxRun.get("snapshots").get(0).get("traceJson").asString().contains("PAP_2026"));

    JsonNode lockedRun = okJson(submit("/api/v1/payroll/runs/" + runId + "/lock", hrSession, Map.of()));
    assertEquals("LOCKED", lockedRun.get("status").asString());

    JsonNode retroRun = okJson(submit("/api/v1/tax/runs", hrSession, Map.of(
      "payrollRunId", runId, "papVersion", "PAP_2025", "isRetroRecalculation", true
    )));
    assertTrue(retroRun.get("run").get("isRetroRecalculation").asBoolean());
    assertEquals("PAP_2025", retroRun.get("run").get("papVersion").asString());
  }

  @Test
  void catalogEarningTypeCostCenterAndFundCrudFlow() throws Exception {
    MockHttpSession hrSession = hr();
    LegalEntity entity = db.all(LegalEntity.class).stream().findFirst().orElseThrow();

    // EarningType create -> update -> delete
    JsonNode et = okJson(submit("/api/v1/payroll/earning-types", hrSession, Map.of(
      "legalEntityId", entity.id,
      "code", "CRUD_BONUS_01",
      "nameVi", "Thưởng tạm",
      "nameDe", "Bonus Temp",
      "frequency", "ONE_TIME",
      "defaultAmountEur", 50,
      "incomeTaxTreatment", "TAXABLE",
      "socialInsuranceTreatment", "SV_SUBJECT",
      "countsForMinWage", true
    )));
    long etId = et.get("earningTypeId").asLong();
    mvc.perform(
      put("/api/v1/payroll/earning-types/" + etId)
        .session(hrSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of(
          "legalEntityId", entity.id,
          "code", "CRUD_BONUS_02",
          "nameVi", "Thưởng đã sửa",
          "nameDe", "Bonus Updated",
          "frequency", "RECURRING",
          "defaultAmountEur", 75,
          "incomeTaxTreatment", "TAXABLE",
          "socialInsuranceTreatment", "SV_SUBJECT",
          "countsForMinWage", false
        )))
    ).andExpect(status().isOk()).andExpect(jsonPath("$.nameVi").value("Thưởng đã sửa"));
    mvc.perform(delete("/api/v1/payroll/earning-types/" + etId).session(hrSession).with(csrf()))
      .andExpect(status().isOk());

    // CostCenter create -> update -> delete
    JsonNode cc = okJson(submit("/api/v1/payroll/cost-centers", hrSession, Map.of(
      "legalEntityId", entity.id,
      "code", "CC-CRUD-01",
      "nameVi", "Quầy tạm",
      "departmentCode", "BAR"
    )));
    long ccId = cc.get("costCenterId").asLong();
    mvc.perform(
      put("/api/v1/payroll/cost-centers/" + ccId)
        .session(hrSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of(
          "legalEntityId", entity.id,
          "code", "CC-CRUD-02",
          "nameVi", "Quầy bar đã sửa",
          "departmentCode", "SERVICE"
        )))
    ).andExpect(status().isOk()).andExpect(jsonPath("$.nameVi").value("Quầy bar đã sửa"));
    mvc.perform(delete("/api/v1/payroll/cost-centers/" + ccId).session(hrSession).with(csrf()))
      .andExpect(status().isOk());

    // HealthInsuranceFund create -> update -> delete
    JsonNode fund = okJson(submit("/api/v1/social-insurance/funds", hrSession, Map.of(
      "fundCode", "KK-TMP-01",
      "fundDisplayName", "BKK Test",
      "fundType", "STATUTORY",
      "additionalContributionRate", 0.025
    )));
    long fundId = fund.get("fundId").asLong();
    mvc.perform(
      put("/api/v1/social-insurance/funds/" + fundId)
        .session(hrSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of(
          "fundCode", "KK-TMP-02",
          "fundDisplayName", "BKK Test Geaendert",
          "fundType", "STATUTORY",
          "additionalContributionRate", 0.031
        )))
    ).andExpect(status().isOk()).andExpect(jsonPath("$.fundDisplayName").value("BKK Test Geaendert"));
    mvc.perform(delete("/api/v1/social-insurance/funds/" + fundId).session(hrSession).with(csrf()))
      .andExpect(status().isOk());
  }

  @Test
  void upsertingTaxProfileWithSameValidFromUpdatesExistingVersionCleanly() throws Exception {
    MockHttpSession hrSession = hr();
    EmployeeEntity emp = db.all(EmployeeEntity.class).stream().findFirst().orElseThrow();

    okJson(submit("/api/v1/tax/profiles", hrSession, Map.of(
      "employeeId", emp.employeeId,
      "validFrom", "2026-01-01",
      "taxClass", 1,
      "churchTaxIndicator", "NONE",
      "federalStateCode", "BW",
      "taxIdNr", "23424243245",
      "verificationStatus", "PENDING_REVIEW"
    )));

    JsonNode updated = okJson(submit("/api/v1/tax/profiles", hrSession, Map.of(
      "employeeId", emp.employeeId,
      "validFrom", "2026-01-01",
      "taxClass", 2,
      "churchTaxIndicator", "NONE",
      "federalStateCode", "BW",
      "taxIdNr", "23424243245",
      "singleParentRelief", true,
      "verificationStatus", "VERIFIED"
    )));
    assertEquals(2, updated.get("taxClass").asInt());
    assertTrue(updated.get("singleParentRelief").asBoolean());
  }
}
