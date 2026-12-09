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
import com.restaurant.hrpayroll.service.NetPayAndPayslipService;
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
    "spring.datasource.url=jdbc:h2:mem:svpaysliptests;DB_CLOSE_DELAY=-1",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "app.seed-demo=true",
    "app.mfa-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "app.elstam.live-enabled=false",
  }
)
@AutoConfigureMockMvc
@Transactional
class SocialInsurancePayslipIntegrationTests {

  @Autowired MockMvc mvc;
  @Autowired Store db;
  @Autowired MfaService mfa;
  @Autowired ObjectMapper json;
  @Autowired AuthService auth;
  @Autowired EmployeeService employeeService;

  @PersistenceContext EntityManager em;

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

  private EmployeeEntity employeeByEmail(String email) {
    return db.all(EmployeeEntity.class).stream().filter(e -> email.equals(e.email)).findFirst().orElseThrow();
  }

  @Test
  void f11VersionedRulesRegularMidiMiniChildCareAndSfnSvevDifferentialWorkEndToEnd() throws Exception {
    var hrSession = hr();
    var manager = login("manager@atelier.local");
    var strBranch = demoBranch("STR-01");
    EmployeeEntity emp = employeeByEmail("employee@atelier.local");
    PositionEntity pos = db.all(PositionEntity.class).stream().findFirst().orElseThrow();

    // Load overview -> seeds health funds & versioned SV rules (SV_2025_V1, SV_2026_V1, SV_2027_V1)
    JsonNode initOv = okJson(get("/api/v1/social-insurance/overview").param("legalEntityId", strBranch.legalEntityId).session(hrSession));
    assertTrue(initOv.get("rules").size() >= 3);
    long tkFundId = initOv.get("funds").get(0).get("fundId").asLong();

    // Test creating a custom DB-parameterized rule version (no hardcoding) & custom health insurance fund
    okJson(submit("/api/v1/social-insurance/funds", hrSession, Map.of(
      "fundCode", "IKK-SUD",
      "fundDisplayName", "IKK classic Südwest",
      "fundType", "STATUTORY",
      "additionalContributionRate", 0.0280
    )));
    Map<String, Object> customRule = new LinkedHashMap<>();
    customRule.put("ruleCode", "DE_SV_2026");
    customRule.put("ruleVersion", "SV_2026_CUSTOM");
    customRule.put("validYear", 2026);
    customRule.put("effectiveFrom", "2026-01-01");
    customRule.put("kvGeneralRate", 0.1460);
    customRule.put("kvReducedRate", 0.1400);
    customRule.put("defaultKvAdditionalRate", 0.0290);
    customRule.put("pvBaseRate", 0.0360);
    customRule.put("pvChildlessSurchargeRate", 0.0060);
    customRule.put("pvChildDiscountPerChild", 0.0025);
    customRule.put("rvRate", 0.1860);
    customRule.put("avRate", 0.0260);
    customRule.put("u1Rate", 0.0110);
    customRule.put("u2Rate", 0.0024);
    customRule.put("insolvencyU3Rate", 0.0015);
    customRule.put("minijobKvEmployerFlatRate", 0.1300);
    customRule.put("minijobRvEmployerFlatRate", 0.1500);
    customRule.put("minijobRvEmployeeTopupRate", 0.0360);
    customRule.put("bbgKvPvMonthlyEur", 5812.50);
    customRule.put("bbgRvAvMonthlyEur", 8450.00);
    customRule.put("minijobThresholdEur", 603.00);
    customRule.put("midijobUpperEur", 2000.00);
    customRule.put("midijobFactorF", 0.668300);
    customRule.put("sfnSvevHourlyCapEur", 25.00);
    customRule.put("sourceReference", "Custom Rule Version Test");
    okJson(submit("/api/v1/social-insurance/rules", hrSession, customRule));

    // Create 3 distinct contract archetypes: High-rate Hourly (>=25 EUR/h SFN test), Midijob Monthly (1200), Minijob Monthly (520)
    EmployeeEntity highSfnEmp = employeeService.createEmployee(new EmployeeService.EmployeeInput(
      "SV-HIGH-01", strBranch.legalEntityId, strBranch.id, pos.positionId,
      "Clara", "Highrate", LocalDate.of(1990, 4, 1), null,
      LocalDate.of(2026, 1, 1), "UNLIMITED", "HOURLY", 2400, new BigDecimal("35.00"), null
    ));
    EmployeeEntity midiEmp = employeeService.createEmployee(new EmployeeService.EmployeeInput(
      "SV-MIDI-01", strBranch.legalEntityId, strBranch.id, pos.positionId,
      "Lena", "Midijob", LocalDate.of(1992, 6, 15), null,
      LocalDate.of(2026, 1, 1), "UNLIMITED", "MONTHLY", 780, null, new BigDecimal("1200.00")
    ));
    EmployeeEntity miniEmp = employeeService.createEmployee(new EmployeeService.EmployeeInput(
      "SV-MINI-01", strBranch.legalEntityId, strBranch.id, pos.positionId,
      "Tim", "Minijob", LocalDate.of(1998, 9, 20), null,
      LocalDate.of(2026, 1, 1), "MINIJOB", "MONTHLY", 480, null, new BigDecimal("520.00")
    ));

    // Create approved night timesheet for highSfnEmp -> earns Tax-Exempt SFN bonus where 35 EUR/h > 25 EUR/h SvEV cap!
    long tsId = okJson(submit("/api/v1/attendance/manual-entry", manager, Map.of(
      "branchId", strBranch.id,
      "employeeId", highSfnEmp.employeeId,
      "workDate", "2026-10-12",
      "startUtc", "2026-10-12T21:00:00Z",
      "endUtc", "2026-10-13T05:30:00Z",
      "breakMinutes", 30,
      "reason", "Ca đêm quản lý bếp"
    ))).get("timesheetId").asLong();
    mvc.perform(submit("/api/v1/reconciliation/timesheets/" + tsId + "/approve", manager, Map.of())).andExpect(status().isOk());
    mvc.perform(submit("/api/v1/allowances/calculate/" + tsId, hrSession, Map.of())).andExpect(status().isOk());

    // Configure SV profiles: Regular childless (>=23), Regular parent 3 children (demo emp), Midijob, Minijob
    okJson(submit("/api/v1/social-insurance/profiles", hrSession, Map.ofEntries(
      Map.entry("employeeId", highSfnEmp.employeeId), Map.entry("fundId", tkFundId), Map.entry("validFrom", "2026-01-01"),
      Map.entry("insuranceCategory", "REGULAR_COMPULSORY"), Map.entry("pensionCategory", "SUBJECT"),
      Map.entry("unemploymentCategory", "SUBJECT"), Map.entry("careInsuranceCategory", "SUBJECT"),
      Map.entry("legalBasis", "Hợp đồng lao động chính thức"), Map.entry("isChildlessSurcharge", true), Map.entry("eligibleChildrenCount", 0),
      Map.entry("verificationStatus", "VERIFIED")
    )));
    okJson(submit("/api/v1/social-insurance/profiles", hrSession, Map.ofEntries(
      Map.entry("employeeId", emp.employeeId), Map.entry("fundId", tkFundId), Map.entry("validFrom", "2026-01-01"),
      Map.entry("insuranceCategory", "REGULAR_COMPULSORY"), Map.entry("pensionCategory", "SUBJECT"),
      Map.entry("unemploymentCategory", "SUBJECT"), Map.entry("careInsuranceCategory", "SUBJECT"),
      Map.entry("legalBasis", "Hợp đồng lao động 3 con nhỏ"), Map.entry("isChildlessSurcharge", false), Map.entry("eligibleChildrenCount", 3),
      Map.entry("verificationStatus", "VERIFIED")
    )));
    okJson(submit("/api/v1/social-insurance/profiles", hrSession, Map.of(
      "employeeId", midiEmp.employeeId, "fundId", tkFundId, "validFrom", "2026-01-01",
      "insuranceCategory", "MIDIJOB", "legalBasis", "Übergangsbereich § 20 Abs. 2a SGB IV",
      "isChildlessSurcharge", false, "eligibleChildrenCount", 1, "verificationStatus", "VERIFIED"
    )));
    okJson(submit("/api/v1/social-insurance/profiles", hrSession, Map.of(
      "employeeId", miniEmp.employeeId, "fundId", tkFundId, "validFrom", "2026-01-01",
      "insuranceCategory", "MINIJOB", "pensionCategory", "MINIJOB_TOPUP",
      "legalBasis", "Minijob § 8 SGB IV không miễn RV", "rvExemptionMinijob", false,
      "verificationStatus", "VERIFIED"
    )));

    // Run Gross Payroll 2026-10 & calculate SV using SV_2026_CUSTOM rule version
    long periodId = okJson(submit("/api/v1/payroll/periods", hrSession, Map.of(
      "legalEntityId", strBranch.legalEntityId, "periodCode", "2026-10",
      "periodStart", "2026-10-01", "periodEnd", "2026-10-31"
    ))).get("periodId").asLong();
    long runId = okJson(submit("/api/v1/payroll/runs", hrSession, Map.of(
      "periodId", periodId, "runType", "REGULAR"
    ))).get("run").get("payrollRunId").asLong();

    JsonNode svResult = okJson(submit("/api/v1/social-insurance/calculate", hrSession, Map.of(
      "payrollRunId", runId, "ruleVersion", "SV_2026_CUSTOM"
    )));
    assertEquals("SV_2026_CUSTOM", svResult.get("ruleVersion").asString());
    assertTrue(svResult.get("totalEmployeeSvEur").asDouble() > 0);
    assertTrue(svResult.get("totalEmployerSvEur").asDouble() > svResult.get("totalEmployeeSvEur").asDouble());

    // Assert Midijob EE contribution is strictly lower than normal 20% of 1200 (~240 EUR) & Minijob EE only pays ~3.6% of 520 = 18.72 EUR!
    JsonNode midiSum = null;
    JsonNode miniSum = null;
    for (JsonNode s : svResult.get("employeeSummaries")) {
      if (s.get("employeeId").asLong() == midiEmp.employeeId) midiSum = s;
      if (s.get("employeeId").asLong() == miniEmp.employeeId) miniSum = s;
    }
    assertNotNull(midiSum);
    assertNotNull(miniSum);
    assertTrue(midiSum.get("totalEmployeeSvEur").asDouble() < 180.0);
    assertEquals(18.72, miniSum.get("totalEmployeeSvEur").asDouble(), 0.05);
    assertTrue(miniSum.get("totalEmployerSvEur").asDouble() > 140.0);

    // Assert F11.05: highSfnEmp earning 35 EUR/h (> 25 EUR/h SvEV cap) triggers differential taxExemptButSvSubjectEur > 0!
    assertTrue(svResult.get("totalTaxExemptButSvSubjectEur").asDouble() > 0);
    boolean foundSvevDiff = false;
    for (JsonNode rec : svResult.get("reconciliations")) {
      if (rec.get("employeeId").asLong() == highSfnEmp.employeeId && rec.get("taxExemptButSvSubjectEur").asDouble() > 0) {
        assertTrue(rec.get("legalBasis").asString().contains("§ 1"));
        assertTrue(rec.get("explanationVi").asString().contains("không đồng nghĩa miễn bảo hiểm"));
        foundSvevDiff = true;
      }
    }
    assertTrue(foundSvevDiff);
  }

  @Test
  void f11DeductionsAndF12NetPayIssueImmutableEntgeltbescheinigungPrivacyLogsAndRevisions() throws Exception {
    var hrSession = hr();
    var empSession = login("employee@atelier.local");
    var otherEmpSession = login("kitchen@atelier.local");
    var strBranch = demoBranch("STR-01");
    EmployeeEntity emp = employeeByEmail("employee@atelier.local");

    // 1. Setup SV & Tax profile for emp and simulate tax profiles for all 20 employees cleanly
    JsonNode initOv = okJson(get("/api/v1/social-insurance/overview").param("legalEntityId", strBranch.legalEntityId).session(hrSession));
    long tkFundId = initOv.get("funds").get(0).get("fundId").asLong();

    List<EmployeeEntity> allEmps = em.createQuery(
      "select e from EmployeeEntity e where e.legalEntityId=:eid", EmployeeEntity.class
    ).setParameter("eid", strBranch.legalEntityId).getResultList();
    for (EmployeeEntity e : allEmps) {
      okJson(submit("/api/v1/tax/elstam/simulate", hrSession, Map.of(
        "employeeId", e.employeeId, "validFrom", "2026-08-01", "preferredTaxClass", 1, "federalStateCode", "BW"
      )));
      okJson(submit("/api/v1/social-insurance/profiles", hrSession, Map.of(
        "employeeId", e.employeeId, "fundId", tkFundId, "validFrom", "2026-08-01",
        "insuranceCategory", "REGULAR_COMPULSORY", "legalBasis", "Hợp đồng lao động toàn thời gian",
        "isChildlessSurcharge", true, "eligibleChildrenCount", 0, "verificationStatus", "VERIFIED"
      )));
    }

    // Give emp a Recurring Taxable Bonus of 1000 EUR so Net Pay is comfortably positive
    JsonNode payrollOv = okJson(get("/api/v1/payroll/overview").param("legalEntityId", strBranch.legalEntityId).session(hrSession));
    long mealTypeId = payrollOv.get("earningTypes").get(0).get("earningTypeId").asLong();
    okJson(submit("/api/v1/payroll/employee-earnings", hrSession, Map.of(
      "employeeId", emp.employeeId, "earningTypeId", mealTypeId, "amountEur", 1000.00,
      "validFrom", "2026-08-01", "branchId", strBranch.id
    )));

    // 2. Deduction without legalBasis (<5 chars) must be rejected; unapproved deduction must NOT deduct!
    mvc.perform(submit("/api/v1/social-insurance/deductions", hrSession, Map.of(
      "employeeId", emp.employeeId, "deductionCode", "BAD", "deductionCategory", "OTHER",
      "description", "Arbitrary fee", "legalBasis", "none", "amountEur", 50.00, "validFrom", "2026-08-01"
    ))).andExpect(status().isBadRequest());

    long dedId = okJson(submit("/api/v1/social-insurance/deductions", hrSession, Map.of(
      "employeeId", emp.employeeId, "deductionCode", "ADV-AUG", "deductionCategory", "ADVANCE_REPAYMENT",
      "description", "Hoàn trả tạm ứng tháng 7", "legalBasis", "Biên bản tạm ứng số TU-2026-07 đã ký",
      "amountEur", 150.00, "maxPercentOfNet", 40.00, "validFrom", "2026-08-01"
    ))).get("deductionId").asLong();

    long periodId = okJson(submit("/api/v1/payroll/periods", hrSession, Map.of(
      "legalEntityId", strBranch.legalEntityId, "periodCode", "2026-08",
      "periodStart", "2026-08-01", "periodEnd", "2026-08-31"
    ))).get("periodId").asLong();
    long runId = okJson(submit("/api/v1/payroll/runs", hrSession, Map.of("periodId", periodId))).get("run").get("payrollRunId").asLong();
    okJson(submit("/api/v1/tax/runs", hrSession, Map.of("payrollRunId", runId, "papVersion", "PAP_2026", "isRetroRecalculation", false)));
    okJson(submit("/api/v1/social-insurance/calculate", hrSession, Map.of("payrollRunId", runId, "ruleVersion", "SV_2026_V1")));

    // Before approving deduction -> approvedDeductionsEur == 0!
    JsonNode netBeforeApproval = okJson(submit("/api/v1/payslips/calculate-net", hrSession, Map.of("payrollRunId", runId)));
    JsonNode empNet1 = findByEmployee(netBeforeApproval, emp.employeeId);
    assertEquals(0.0, empNet1.get("approvedDeductionsEur").asDouble(), 0.01);
    assertTrue(empNet1.get("isBalanced").asBoolean());
    assertTrue(empNet1.get("totalEmployerCostEur").asDouble() > empNet1.get("grossPayEur").asDouble());

    // Approve deduction -> now calculate-net deducts 150 EUR
    okJson(submit("/api/v1/social-insurance/deductions/" + dedId + "/approve", hrSession, Map.of()));
    JsonNode netAfterApproval = okJson(submit("/api/v1/payslips/calculate-net", hrSession, Map.of("payrollRunId", runId)));
    JsonNode empNet2 = findByEmployee(netAfterApproval, emp.employeeId);
    assertEquals(150.0, empNet2.get("approvedDeductionsEur").asDouble(), 0.01);
    assertEquals(empNet1.get("netPayEur").asDouble() - 150.0, empNet2.get("netPayEur").asDouble(), 0.05);

    // 3. Issue immutable Entgeltbescheinigung payslips + privacy-safe Notifications (F12.02, F12.04)
    JsonNode issued = okJson(submit("/api/v1/payslips/issue", hrSession, Map.of("payrollRunId", runId, "notifyEmployees", true)));
    JsonNode empSlipV1 = findByEmployee(issued, emp.employeeId);
    long psIdV1 = empSlipV1.get("payslipId").asLong();
    assertEquals("ISSUED", empSlipV1.get("issueStatus").asString());
    assertEquals(1, empSlipV1.get("versionNumber").asInt());
    assertTrue(empSlipV1.get("isImmutable").asBoolean());
    assertTrue(empSlipV1.get("items").size() >= 4);

    // Verify F12.04 notification contains NO EUR/salary amount!
    JsonNode notifs = okJson(get("/api/v1/workforce/notifications").session(empSession));
    assertTrue(notifs.size() >= 1);
    for (JsonNode n : notifs) {
      if ("PAYSLIP_PUBLISHED".equals(n.get("notificationType").asString())) {
        String txt = n.get("title").asString() + " " + n.get("message").asString();
        assertFalse(NetPayAndPayslipService.containsSensitiveContent(txt), "Notification leaked sensitive amount: " + txt);
      }
    }

    // 4. Verify F12.03 privacy/ownership & access logs: owner accesses OK (logs VIEW & DOWNLOAD), other employee gets 403!
    JsonNode myList = okJson(get("/api/v1/payslips/my").session(empSession));
    assertTrue(myList.size() >= 1);
    mvc.perform(get("/api/v1/payslips/" + psIdV1).session(empSession)).andExpect(status().isOk());
    String docHtml = mvc.perform(get("/api/v1/payslips/" + psIdV1 + "/document").session(empSession))
      .andExpect(status().isOk())
      .andExpect(content().contentTypeCompatibleWith("text/html"))
      .andReturn().getResponse().getContentAsString();
    assertTrue(docHtml.contains("Entgeltbescheinigung"));

    // IDOR check: kitchen@atelier.local MUST get 403 Forbidden trying to read/download emp's payslip!
    mvc.perform(get("/api/v1/payslips/" + psIdV1).session(otherEmpSession)).andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/payslips/" + psIdV1 + "/document").session(otherEmpSession)).andExpect(status().isForbidden());

    // Access logs must record VIEW and DOWNLOAD
    JsonNode payslipOverview = okJson(get("/api/v1/payslips/overview").param("payrollRunId", String.valueOf(runId)).session(hrSession));
    assertTrue(payslipOverview.get("accessLogs").size() >= 2);

    // 5. Verify F12.05 Cancel/Adjust & Reissue creates v2 linked to v1 and marks v1 SUPERSEDED
    mvc.perform(submit("/api/v1/payslips/" + psIdV1 + "/revise", hrSession, Map.of("revisionType", "CORRECTION_REISSUE", "reason", "Ngắn")))
      .andExpect(status().isBadRequest());

    // Add an extra 50 EUR approved deduction -> revise & reissue -> v2 has net -50 while v1 stays unchanged!
    long extraDedId = okJson(submit("/api/v1/social-insurance/deductions", hrSession, Map.of(
      "employeeId", emp.employeeId, "deductionCode", "MEAL-CORR", "deductionCategory", "MEAL_CO_PAY",
      "description", "Bù chi phí suất ăn nhân viên", "legalBasis", "Thỏa thuận phụ cấp ăn trưa kỳ 08/2026",
      "amountEur", 50.00, "validFrom", "2026-08-01"
    ))).get("deductionId").asLong();
    okJson(submit("/api/v1/social-insurance/deductions/" + extraDedId + "/approve", hrSession, Map.of()));

    JsonNode slipV2 = okJson(submit("/api/v1/payslips/" + psIdV1 + "/revise", hrSession, Map.of(
      "revisionType", "CORRECTION_REISSUE",
      "reason", "Bổ sung khấu trừ tiền ăn ca tháng 08 đã duyệt muộn"
    )));
    assertEquals(2, slipV2.get("versionNumber").asInt());
    assertEquals("ISSUED", slipV2.get("issueStatus").asString());
    assertEquals(empSlipV1.get("netPayEur").asDouble() - 50.0, slipV2.get("netPayEur").asDouble(), 0.05);

    // Reload v1 -> immutable netPayEur unchanged, issueStatus == SUPERSEDED, linked to v2!
    JsonNode reloadedV1 = okJson(get("/api/v1/payslips/" + psIdV1).session(empSession));
    assertEquals("SUPERSEDED", reloadedV1.get("issueStatus").asString());
    assertEquals(slipV2.get("payslipId").asLong(), reloadedV1.get("supersededByPayslipId").asLong());
    assertEquals(empSlipV1.get("netPayEur").asDouble(), reloadedV1.get("netPayEur").asDouble(), 0.01);
  }

  private JsonNode findByEmployee(JsonNode arrayNode, long employeeId) {
    for (JsonNode n : arrayNode) {
      if (n.get("employeeId").asLong() == employeeId) return n;
    }
    fail("Employee " + employeeId + " not found in array");
    return null;
  }
}
