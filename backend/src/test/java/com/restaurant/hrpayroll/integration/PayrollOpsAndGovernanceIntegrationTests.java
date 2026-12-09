package com.restaurant.hrpayroll.integration;

import static com.restaurant.hrpayroll.entity.Domain.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.restaurant.hrpayroll.entity.*;
import com.restaurant.hrpayroll.repository.Store;
import com.restaurant.hrpayroll.service.AuthService;
import com.restaurant.hrpayroll.service.MfaService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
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
    "spring.datasource.url=jdbc:h2:mem:f13f14tests;DB_CLOSE_DELAY=-1",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "app.seed-demo=true",
    "app.mfa-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "app.elstam.live-enabled=false",
  }
)
@AutoConfigureMockMvc
@Transactional
class PayrollOpsAndGovernanceIntegrationTests {

  @Autowired MockMvc mvc;
  @Autowired Store db;
  @Autowired MfaService mfa;
  @Autowired ObjectMapper json;
  @Autowired AuthService auth;

  @PersistenceContext EntityManager em;

  @BeforeEach
  void resetRateLimits() {
    auth.clearRateLimits();
  }

  private String body(Object o) {
    return json.writeValueAsString(o);
  }

  private MockHttpSession login(String email, String password) throws Exception {
    return (MockHttpSession) mvc
      .perform(
        post("/api/v1/auth/login")
          .with(csrf())
          .contentType("application/json")
          .content(body(Map.of("email", email, "password", password)))
      )
      .andExpect(status().isOk())
      .andReturn()
      .getRequest()
      .getSession();
  }

  private MockHttpSession login(String email) throws Exception {
    return login(email, "Atelier!2026Demo");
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
          .content(body(Map.of("code", mfa.code(secret, Instant.now().getEpochSecond() / 30), "enroll", true)))
      )
      .andExpect(status().isOk());
  }

  private MockHttpSession admin() throws Exception {
    var s = login("admin@atelier.local");
    enroll(s);
    return s;
  }

  private MockHttpSession hr() throws Exception {
    var s = login("hr@atelier.local");
    enroll(s);
    return s;
  }

  private MockHttpSession createAccountAndLogin(MockHttpSession adminSession, String email, List<String> roles, String entityId, String branchId) throws Exception {
    mvc.perform(
      post("/api/v1/iam/users").session(adminSession).with(csrf()).contentType("application/json").content(body(Map.of(
        "name", email,
        "email", email,
        "password", "Atelier!2026Demo",
        "roles", roles,
        "legalEntityIds", List.of(entityId),
        "branchIds", branchId != null ? List.of(branchId) : List.of(),
        "active", true,
        "version", 0
      )))
    ).andExpect(status().isOk());
    var s = login(email);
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
  void f13FullPayrollOperationsAndF14GovernanceWorkEndToEnd() throws Exception {
    var adminSession = admin();
    var hrSession = hr();
    var managerSession = login("manager@atelier.local");
    var empSession = login("employee@atelier.local");

    var strBranch = demoBranch("STR-01");
    EmployeeEntity emp = employeeByEmail("employee@atelier.local");

    var financeSession = createAccountAndLogin(adminSession, "finance@atelier.local", List.of("FINANCE_APPROVER"), strBranch.legalEntityId, strBranch.id);
    var dpoSession = createAccountAndLogin(adminSession, "dpo@atelier.local", List.of("DPO"), strBranch.legalEntityId, strBranch.id);
    var auditorSession = createAccountAndLogin(adminSession, "auditor@atelier.local", List.of("AUDITOR"), strBranch.legalEntityId, strBranch.id);

    // 1. Setup manual attendance in Oct 2026 (kept unapproved initially to trigger F13.01 & F13.03!)
    long tsId = okJson(submit("/api/v1/attendance/manual-entry", managerSession, Map.of(
      "branchId", strBranch.id,
      "employeeId", emp.employeeId,
      "workDate", "2026-10-14",
      "startUtc", "2026-10-14T18:00:00Z",
      "endUtc", "2026-10-15T02:30:00Z",
      "breakMinutes", 30,
      "reason", "Ca tối phục vụ kiểm tra F13"
    ))).get("timesheetId").asLong();

    // F13.01 Role-scoped Attendance Dashboard: Employee sees self only; Manager sees branch; HR sees chain
    JsonNode empDash = okJson(get("/api/v1/payroll-ops/attendance-dashboard?fromDate=2026-10-01&toDate=2026-10-31").session(empSession));
    assertEquals("EMPLOYEE", empDash.get("scopeRole").asString());
    assertTrue(empDash.get("totalPendingUnapprovedMinutes").asInt() > 0);
    assertFalse(empDash.get("readyForPayroll").asBoolean());

    JsonNode mgrDash = okJson(get("/api/v1/payroll-ops/attendance-dashboard?fromDate=2026-10-01&toDate=2026-10-31").session(managerSession));
    assertEquals("BRANCH_MANAGER", mgrDash.get("scopeRole").asString());

    // 2. Setup Tax + SV verified profiles + active AllowancePolicy + compute Gross -> Tax -> SV -> Net
    JsonNode svOv = okJson(get("/api/v1/social-insurance/overview").param("legalEntityId", strBranch.legalEntityId).session(hrSession));
    long tkFundId = svOv.get("funds").get(0).get("fundId").asLong();

    List<EmployeeEntity> scopedEmps = em.createQuery(
      "SELECT e FROM EmployeeEntity e WHERE e.legalEntityId = :eid", EmployeeEntity.class
    ).setParameter("eid", strBranch.legalEntityId).getResultList();
    for (EmployeeEntity e : scopedEmps) {
      okJson(submit("/api/v1/tax/elstam/simulate", hrSession, Map.of(
        "employeeId", e.employeeId, "validFrom", "2026-01-01", "preferredTaxClass", 1, "federalStateCode", "BW"
      )));
      okJson(submit("/api/v1/social-insurance/profiles", hrSession, Map.of(
        "employeeId", e.employeeId, "fundId", tkFundId, "validFrom", "2026-01-01",
        "insuranceCategory", "REGULAR_COMPULSORY", "legalBasis", "Hợp đồng lao động chính thức",
        "isChildlessSurcharge", true, "eligibleChildrenCount", 0, "verificationStatus", "VERIFIED"
      )));
    }

    okJson(submit("/api/v1/allowances/policies", hrSession, Map.of(
      "legalEntityId", strBranch.legalEntityId,
      "policyCode", "SFN-STD-2026",
      "validFrom", "2026-01-01",
      "stackingMode", "PRIORITY_MAX",
      "referenceDocument", "Hausvereinbarung 2026",
      "rates", List.of(Map.of("allowanceCode", "NIGHT", "paymentPercent", 25, "stackingGroup", "NIGHT", "stackingBehavior", "STACKABLE"))
    )));

    long octPeriodId = okJson(submit("/api/v1/payroll/periods", hrSession, Map.of(
      "legalEntityId", strBranch.legalEntityId, "periodCode", "2026-10",
      "periodStart", "2026-10-01", "periodEnd", "2026-10-31"
    ))).get("periodId").asLong();
    long novPeriodId = okJson(submit("/api/v1/payroll/periods", hrSession, Map.of(
      "legalEntityId", strBranch.legalEntityId, "periodCode", "2026-11",
      "periodStart", "2026-11-01", "periodEnd", "2026-11-30"
    ))).get("periodId").asLong();

    // Ensure non-zero Gross earnings so Net Pay > 0 for SEPA
    JsonNode payOv = okJson(get("/api/v1/payroll/overview").param("legalEntityId", strBranch.legalEntityId).session(hrSession));
    long earnTypeId = payOv.get("earningTypes").get(0).get("earningTypeId").asLong();
    okJson(submit("/api/v1/payroll/employee-earnings", hrSession, Map.of(
      "employeeId", emp.employeeId, "earningTypeId", earnTypeId, "amountEur", 2200.00,
      "validFrom", "2026-10-01", "branchId", strBranch.id
    )));

    long runId = okJson(submit("/api/v1/payroll/runs", hrSession, Map.of(
      "periodId", octPeriodId, "runType", "REGULAR"
    ))).get("run").get("payrollRunId").asLong();
    okJson(submit("/api/v1/tax/runs", hrSession, Map.of("payrollRunId", runId, "papVersion", "PAP_2026_V1", "isRetroRecalculation", false)));
    okJson(submit("/api/v1/social-insurance/calculate", hrSession, Map.of("payrollRunId", runId, "ruleVersion", "SV_2026_V1")));
    okJson(submit("/api/v1/payslips/calculate-net", hrSession, Map.of("payrollRunId", runId)));

    // F13.03 Gate MUST block closing because timesheet tsId is NOT approved yet!
    JsonNode failedValidation = okJson(submit("/api/v1/payroll-ops/runs/" + runId + "/validate", hrSession, Map.of()));
    assertFalse(failedValidation.get("canClose").asBoolean());
    assertTrue(failedValidation.get("blockerCount").asInt() >= 1);
    mvc.perform(submit("/api/v1/payroll-ops/runs/" + runId + "/approve", hrSession, Map.of())).andExpect(status().isConflict());

    // Approve timesheet & re-validate -> passes cleanly, stores snapshot & rule versions, transitions VALIDATED -> APPROVED -> LOCKED!
    mvc.perform(submit("/api/v1/reconciliation/timesheets/" + tsId + "/approve", managerSession, Map.of())).andExpect(status().isOk());
    mvc.perform(submit("/api/v1/allowances/calculate/" + tsId, hrSession, Map.of())).andExpect(status().isOk());

    JsonNode passedValidation = okJson(submit("/api/v1/payroll-ops/runs/" + runId + "/validate", hrSession, Map.of()));
    assertTrue(passedValidation.get("canClose").asBoolean());
    assertEquals("VALIDATED", passedValidation.get("runStatus").asString());

    JsonNode approvedRun = okJson(submit("/api/v1/payroll-ops/runs/" + runId + "/approve", hrSession, Map.of()));
    assertEquals("APPROVED", approvedRun.get("status").asString());

    // F13.06 Lock generates balanced PayrollCloseReport (journalVarianceEur == 0.00)
    JsonNode closeReport = okJson(submit("/api/v1/payroll-ops/runs/" + runId + "/lock", hrSession, Map.of()));
    assertTrue(closeReport.get("isBalanced").asBoolean());
    assertEquals(0.0, closeReport.get("journalVarianceEur").asDouble(), 0.001);
    assertEquals(
      closeReport.get("totalNetPayEur").asDouble() + closeReport.get("payableTaxFinanzamtEur").asDouble() + closeReport.get("payableSvTotalEur").asDouble() + closeReport.get("totalApprovedDeductionsEur").asDouble(),
      closeReport.get("totalEmployerCostEur").asDouble(),
      0.01
    );

    // Locked run cannot be overwritten via /compute!
    mvc.perform(submit("/api/v1/payroll/runs/" + runId + "/compute", hrSession, Map.of())).andExpect(status().isConflict());

    // F13.04 Retro Adjustment on locked run -> calculates variance & approves without mutating history
    JsonNode adj = okJson(submit("/api/v1/payroll-ops/adjustments", hrSession, Map.of(
      "sourceRunId", runId, "targetPeriodId", novPeriodId, "employeeId", emp.employeeId,
      "adjustmentType", "RETRO_CORRECTION", "recalculatedGrossEur", 2500.00, "recalculatedNetEur", 1700.00,
      "reason", "Điều chỉnh bổ sung phụ cấp ca đêm kỳ 2026-10"
    )));
    long adjId = adj.get("payrollAdjustmentId").asLong();
    assertNotEquals(0.0, adj.get("netVarianceEur").asDouble());
    JsonNode approvedAdj = okJson(submit("/api/v1/payroll-ops/adjustments/" + adjId + "/approve", financeSession, Map.of()));
    assertEquals("APPROVED", approvedAdj.get("status").asString());

    // F13.05 SEPA Batch: Update IBAN -> HR prepares -> HR FORBIDDEN from self-approving -> export blocked -> Finance approves -> SEPA pain.001 XML exports!
    for (EmployeeEntity e : scopedEmps) {
      okJson(submit("/api/v1/payroll-ops/employees/" + e.employeeId + "/bank", hrSession, Map.of(
        "iban", "DE89370400440532013000", "bic", "COBADEFFXXX"
      )));
    }
    JsonNode batch = okJson(submit("/api/v1/payroll-ops/payment-batches", hrSession, Map.of(
      "payrollRunId", runId, "bankChannel", "SEPA_EBICS_DE"
    )));
    long batchId = batch.get("paymentBatchId").asLong();
    assertEquals("PENDING_FINANCE_APPROVAL", batch.get("status").asString());
    assertTrue(batch.get("totalAmountEur").asDouble() > 0);

    // HR lacks finance.approve (403) and export fails prior to independent Finance approval (409)
    mvc.perform(submit("/api/v1/payroll-ops/payment-batches/" + batchId + "/approve", hrSession, Map.of())).andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/payroll-ops/payment-batches/" + batchId + "/sepa-xml").session(hrSession)).andExpect(status().isConflict());

    // Independent FINANCE_APPROVER approves -> HR/Finance exports authentic ISO 20022 SEPA XML!
    JsonNode approvedBatch = okJson(submit("/api/v1/payroll-ops/payment-batches/" + batchId + "/approve", financeSession, Map.of()));
    assertEquals("FINANCE_APPROVED", approvedBatch.get("status").asString());
    String sepaXml = mvc.perform(get("/api/v1/payroll-ops/payment-batches/" + batchId + "/sepa-xml").session(hrSession))
      .andExpect(status().isOk())
      .andReturn().getResponse().getContentAsString();
    assertTrue(sepaXml.contains("urn:iso:std:iso:20022:tech:xsd:pain.001.001.09"));
    assertTrue(sepaXml.contains("DE89370400440532013000"));

    // F13.07 Statutory Reporting: simulate rejection (logs F14.06 IntegrationIncident!) -> controlled resubmit ACCEPTED
    JsonNode rejectedSub = okJson(submit("/api/v1/payroll-ops/submissions", hrSession, Map.of(
      "payrollRunId", runId, "submissionKind", "LOHNSTEUER_ANMELDUNG", "channel", "ELSTER_ERIC_SANDBOX", "simulateRejection", true
    )));
    long subId = rejectedSub.get("submissionId").asLong();
    assertEquals("REJECTED", rejectedSub.get("status").asString());
    assertEquals(1, rejectedSub.get("attemptCount").asInt());

    JsonNode acceptedSub = okJson(submit("/api/v1/payroll-ops/submissions/" + subId + "/resubmit", hrSession, Map.of("simulateRejection", false)));
    assertEquals("ACCEPTED", acceptedSub.get("status").asString());
    assertEquals(2, acceptedSub.get("attemptCount").asInt());
    assertNotNull(acceptedSub.get("externalReference").asString());

    // F14.01 RuleSet versioning & approval
    JsonNode ruleSet = okJson(submit("/api/v1/governance/rule-sets", adminSession, Map.of(
      "ruleSetCode", "DE_PAP_2027_V1", "ruleCategory", "INCOME_TAX", "effectiveFrom", "2027-01-01",
      "engineVersion", "PAP_2027_V1", "sourceReference", "BMF Programmablaufplan 2027"
    )));
    long ruleSetId = ruleSet.get("ruleSetId").asLong();
    JsonNode approvedRs = okJson(submit("/api/v1/governance/rule-sets/" + ruleSetId + "/approve", adminSession, Map.of()));
    assertEquals("APPROVED_ACTIVE", approvedRs.get("validationStatus").asString());

    // F14.02 Audit Logs restricted: Employee 403, Auditor 200 containing sensitive payroll & SEPA audit trail
    mvc.perform(get("/api/v1/governance/audit-logs").session(empSession)).andExpect(status().isForbidden());
    JsonNode audits = okJson(get("/api/v1/governance/audit-logs").session(auditorSession));
    assertTrue(audits.size() >= 4);

    // F14.03 GDPR Requests + Statutory Hold (§ 147 AO)
    long accessReqId = okJson(submit("/api/v1/governance/privacy-requests", empSession, Map.of(
      "requestType", "ACCESS_EXPORT", "dataCategory", "HR_MASTER", "subjectReason", "Tôi muốn kiểm tra toàn bộ dữ liệu cá nhân của mình."
    ))).get("requestId").asLong();
    long erasureTaxReqId = okJson(submit("/api/v1/governance/privacy-requests", empSession, Map.of(
      "requestType", "ERASURE", "dataCategory", "PAYROLL_TAX", "subjectReason", "Đề nghị xóa toàn bộ hồ sơ tính lương thuế TNCN."
    ))).get("requestId").asLong();

    JsonNode fulfilledPr = okJson(submit("/api/v1/governance/privacy-requests/" + accessReqId + "/review", dpoSession, Map.of(
      "decision", "APPROVE", "dpoDecisionNotes", "Chấp thuận trích xuất hồ sơ theo Art. 15 DSGVO"
    )));
    assertEquals("APPROVED_FULFILLED", fulfilledPr.get("status").asString());
    assertNotNull(fulfilledPr.get("exportedPackageJson").asString());

    JsonNode blockedErasure = okJson(submit("/api/v1/governance/privacy-requests/" + erasureTaxReqId + "/review", dpoSession, Map.of(
      "decision", "APPROVE", "dpoDecisionNotes", "Kiểm tra nghĩa vụ lưu giữ chứng từ thuế Đức"
    )));
    assertEquals("BLOCKED_STATUTORY_RETENTION", blockedErasure.get("status").asString());
    assertTrue(blockedErasure.get("statutoryHoldReason").asString().contains("147 AO"));

    // F14.04 Data Retention & Legal Hold protection
    JsonNode dpoOv = okJson(get("/api/v1/governance/overview").session(dpoSession));
    long payrollPolicyId = dpoOv.get("retentionPolicies").get(0).get("retentionPolicyId").asLong();
    okJson(submit("/api/v1/governance/retention/" + payrollPolicyId + "/legal-hold", dpoSession, Map.of(
      "active", true, "reason", "Kiểm tra thanh tra bảo hiểm & thuế 2026"
    )));
    JsonNode retRunLog = okJson(submit("/api/v1/governance/retention/" + payrollPolicyId + "/execute", dpoSession, Map.of()));
    assertEquals("RETENTION_SCAN_SKIPPED_HOLD", retRunLog.get("operationType").asString());
    assertEquals(1, retRunLog.get("skippedLegalHoldCount").asInt());

    // F14.05 Localization & F14.06 Integration Incident Resolution
    JsonNode locSaved = okJson(submit("/api/v1/governance/localization", adminSession, Map.of(
      "resourceKey", "payslip.footer", "category", "PAYSLIP_TERM",
      "labelDe", "Gültig ohne Unterschrift · Alle Beträge in EUR",
      "labelVi", "Chứng từ điện tử hợp lệ · Đơn vị EUR",
      "dateFormatPattern", "DD.MM.YYYY", "timeFormatPattern", "24h (HH:mm)",
      "decimalSeparator", ",", "currencyCode", "EUR"
    )));
    assertEquals("DD.MM.YYYY", locSaved.get("dateFormatPattern").asString());

    JsonNode intOv = okJson(get("/api/v1/governance/integrations").session(adminSession));
    assertTrue(intOv.get("incidents").size() >= 1);
    long incId = intOv.get("incidents").get(0).get("incidentId").asLong();
    JsonNode resolvedInc = okJson(submit("/api/v1/governance/integrations/incidents/" + incId + "/retry", adminSession, Map.of()));
    assertEquals("RESOLVED", resolvedInc.get("status").asString());
    assertEquals(1, resolvedInc.get("retryCount").asInt());
  }
}
