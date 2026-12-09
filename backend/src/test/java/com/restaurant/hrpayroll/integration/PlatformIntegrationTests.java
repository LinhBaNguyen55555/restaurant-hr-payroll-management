package com.restaurant.hrpayroll.integration;

import static com.restaurant.hrpayroll.entity.Domain.*;
import com.restaurant.hrpayroll.repository.Store;
import com.restaurant.hrpayroll.entity.*;
import com.restaurant.hrpayroll.service.Access;
import com.restaurant.hrpayroll.service.AuthService;
import com.restaurant.hrpayroll.service.MfaService;


import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@ActiveProfiles("test")
@SpringBootTest(
  properties = {
    "spring.datasource.url=jdbc:h2:mem:platformtests;DB_CLOSE_DELAY=-1",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "app.seed-demo=true",
    "app.mfa-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
  }
)
@AutoConfigureMockMvc
@Transactional
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PlatformIntegrationTests {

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

  @BeforeEach
  void resetRateLimitState() {
    auth.clearRateLimits();
  }

  @Test
  @Order(1)
  void actualCsrfCookieWorksForLogin() throws Exception {
    var first = mvc
      .perform(get("/api/v1/auth/csrf"))
      .andExpect(status().isOk())
      .andReturn();
    String token = json
      .readTree(first.getResponse().getContentAsString())
      .get("token")
      .asString();
    var cookie = first.getResponse().getCookie("XSRF-TOKEN");
    assertNotNull(cookie);
    mvc
      .perform(
        post("/api/v1/auth/login")
          .cookie(cookie)
          .header("X-XSRF-TOKEN", token)
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "email",
                "employee@atelier.local",
                "password",
                "Atelier!2026Demo"
              )
            )
          )
      )
      .andExpect(status().isOk());
  }

  @Test
  void kitchenWorkspaceUsesTheEmployeesOwnCurrentPosting() throws Exception {
    mvc.perform(get("/api/v1/workspace").session(login("kitchen@atelier.local")))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.selfPostings.length()").value(1))
      .andExpect(jsonPath("$.selfPostings[0].positionCode").value("KITCHEN"))
      .andExpect(jsonPath("$.selfPostings[0].branchName").value("Atelier Stuttgart"))
      .andExpect(jsonPath("$.employees.length()").value(0))
      .andExpect(jsonPath("$.branches.length()").value(0));
  }

  @Test
  void totpMatchesPublishedRfcVector() {
    assertEquals("287082", mfa.code("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", 1));
  }

  @Test
  void loginRequiresThePasswordStoredForThatAccount() throws Exception {
    mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType("application/json")
        .content(body(Map.of("email", "employee@atelier.local", "password", "Password123!"))))
      .andExpect(status().isUnauthorized());
    assertNotNull(login("employee@atelier.local"));
  }

  @Test
  void accountLocksAfterFiveFailures() throws Exception {
    for (int i = 0; i < 5; i++) mvc
      .perform(
        post("/api/v1/auth/login")
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "email",
                "employee@atelier.local",
                "password",
                "WrongPassword!"
              )
            )
          )
      )
      .andExpect(status().isUnauthorized());
    assertTrue(
      db.byEmail("employee@atelier.local").lockedUntil.isAfter(Instant.now())
    );
    mvc
      .perform(
        post("/api/v1/auth/login")
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "email",
                "employee@atelier.local",
                "password",
                "Atelier!2026Demo"
              )
            )
          )
      )
      .andExpect(status().isUnauthorized());
  }

  @Test
  void sessionCannotBeRevokedByAnotherUser() throws Exception {
    var manager = login("manager@atelier.local");
    var employee = login("employee@atelier.local");
    mvc
      .perform(
        delete("/api/v1/auth/sessions/" + manager.getAttribute("sessionId"))
          .session(employee)
          .with(csrf())
      )
      .andExpect(status().isForbidden());
    mvc
      .perform(get("/api/v1/workspace").session(manager))
      .andExpect(status().isOk());
  }

  @Test
  void authenticatorRotationKeepsOldSecretUntilNewCodeConfirmed() throws Exception {
    var s = login("admin@atelier.local");
    String old = enroll(s);
    String encrypted = db.byEmail("admin@atelier.local").mfaSecret;
    String response = mvc
      .perform(
        post("/api/v1/auth/mfa/rotate")
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "password",
                "Atelier!2026Demo",
                "code",
                mfa.code(old, Instant.now().getEpochSecond() / 30 + 1)
              )
            )
          )
      )
      .andExpect(status().isOk())
      .andReturn()
      .getResponse()
      .getContentAsString();
    assertEquals(encrypted, db.byEmail("admin@atelier.local").mfaSecret);
    String replacement = json.readTree(response).get("secret").asString();
    mvc
      .perform(
        post("/api/v1/auth/mfa/verify")
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "code",
                mfa.code(replacement, Instant.now().getEpochSecond() / 30),
                "enroll",
                true
              )
            )
          )
      )
      .andExpect(status().isOk());
    assertEquals(
      replacement,
      mfa.decrypt(db.byEmail("admin@atelier.local").mfaSecret)
    );
    mvc.perform(get("/api/v1/workspace").session(s)).andExpect(status().isOk());
  }

  @Test
  void transferRetainsLocationSnapshotAndHistory() throws Exception {
    var s = admin();
    EmployeeRef employee = db.all(EmployeeRef.class).getFirst();
    EmployeeAssignment previous = db
      .all(EmployeeAssignment.class)
      .stream()
      .filter(a -> a.employeeId.equals(employee.id))
      .findFirst()
      .orElseThrow();
    mvc
      .perform(
        put("/api/v1/org/assignments/" + previous.id + "/end")
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(Map.of("validTo", "2026-11-19", "version", previous.version))
          )
      )
      .andExpect(status().isOk());
    Branch target = db
      .all(Branch.class)
      .stream()
      .filter(b -> !b.id.equals(employee.homeBranchId))
      .findFirst()
      .orElseThrow();
    WorkLocation place = db
      .all(WorkLocation.class)
      .stream()
      .filter(l -> l.branchId.equals(target.id))
      .findFirst()
      .orElseThrow();
    var r = mvc
      .perform(
        post("/api/v1/org/assignments")
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "employeeId",
                employee.id,
                "branchId",
                target.id,
                "workLocationId",
                place.id,
                "validFrom",
                "2026-11-20",
                "kind",
                "TEMPORARY",
                "reason",
                "Unterstützung im Restaurant"
              )
            )
          )
      )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.stateCode").value(place.stateCode))
      .andReturn();
    String id = json
      .readTree(r.getResponse().getContentAsString())
      .get("id")
      .asString();
    String original = place.address;
    place.address = "Neue Adresse";
    assertEquals(
      original,
      db.get(EmployeeAssignment.class, id).addressSnapshot
    );
    assertEquals(
      2,
      db
        .all(EmployeeAssignment.class)
        .stream()
        .filter(a -> a.employeeId.equals(employee.id))
        .count()
    );
  }

  String body(Object o) {
    return json.writeValueAsString(o);
  }

  MockHttpSession login(String email) throws Exception {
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

  MockHttpSession admin() throws Exception {
    var session = login("admin@atelier.local");
    enroll(session);
    return session;
  }

  String enroll(MockHttpSession session) throws Exception {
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
            body(
              Map.of(
                "code",
                mfa.code(secret, Instant.now().getEpochSecond() / 30),
                "enroll",
                true
              )
            )
          )
      )
      .andExpect(status().isOk());
    return secret;
  }

  @Test
  void anonymousAndCsrfAreRejected() throws Exception {
    mvc.perform(get("/api/v1/workspace")).andExpect(status().isUnauthorized());
    mvc
      .perform(
        post("/api/v1/auth/login")
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "email",
                "admin@atelier.local",
                "password",
                "Atelier!2026Demo"
              )
            )
          )
      )
      .andExpect(status().isForbidden());
  }

  @Test
  void sensitiveAccountCannotBypassMfa() throws Exception {
    var s = login("admin@atelier.local");
    mvc
      .perform(get("/api/v1/workspace").session(s))
      .andExpect(status().isForbidden());
    mvc
      .perform(
        post("/api/v1/auth/mfa/verify")
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(body(Map.of("code", "000000", "enroll", true)))
      )
      .andExpect(status().isBadRequest());
  }

  @Test
  void totpEnrollIsEncryptedAndCodeCannotBeReplayed() throws Exception {
    var s = login("admin@atelier.local");
    String secret = enroll(s);
    assertNotEquals(secret, db.byEmail("admin@atelier.local").mfaSecret);
    mvc
      .perform(get("/api/v1/workspace").session(s))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.users[0].passwordHash").doesNotExist());
    mvc
      .perform(
        post("/api/v1/auth/mfa/verify")
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "code",
                mfa.code(secret, Instant.now().getEpochSecond() / 30),
                "enroll",
                false
              )
            )
          )
      )
      .andExpect(status().isBadRequest());
  }

  @Test
  void managerSeesOnlyAssignedBranchAndCannotWrite() throws Exception {
    var s = login("manager@atelier.local");
    mvc
      .perform(get("/api/v1/workspace").session(s))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.branches.length()").value(1))
      .andExpect(jsonPath("$.branches[0].city").value("Stuttgart"))
      .andExpect(jsonPath("$.users.length()").value(0));
    mvc
      .perform(
        post("/api/v1/org/entities")
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(body(entityPayload("TEST")))
      )
      .andExpect(status().isForbidden());
  }

  @Test
  void employeeGetsNoOrganizationOrCoworkerData() throws Exception {
    var s = login("employee@atelier.local");
    mvc
      .perform(get("/api/v1/workspace").session(s))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.branches.length()").value(0))
      .andExpect(jsonPath("$.employees.length()").value(0))
      .andExpect(jsonPath("$.users.length()").value(0));
  }

  Map<String, Object> entityPayload(String code) {
    return Map.of(
      "code",
      code,
      "name",
      "Test GmbH",
      "registrationNumber",
      "HRB 123",
      "address",
      "Teststraße 1, Stuttgart",
      "active",
      true,
      "version",
      0
    );
  }

  @Test
  void entityCreateDuplicateAndOptimisticConflict() throws Exception {
    var s = admin();
    var result = mvc
      .perform(
        post("/api/v1/org/entities")
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(body(entityPayload("NEW-01")))
      )
      .andExpect(status().isOk())
      .andReturn();
    String id = json
      .readTree(result.getResponse().getContentAsString())
      .get("id")
      .asString();
    mvc
      .perform(
        put("/api/v1/org/entities/" + id)
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              new HashMap<>(entityPayload("NEW-01")) {
                {
                  put("version", 99);
                }
              }
            )
          )
      )
      .andExpect(status().isConflict());
  }

  @Test
  void hrScopeRejectsForeignLegalEntity() throws Exception {
    LegalEntity foreign = new LegalEntity();
    foreign.code = "FOREIGN";
    foreign.name = "Other";
    db.save(foreign);
    var s = login("hr@atelier.local");
    enroll(s);
    mvc
      .perform(
        put("/api/v1/org/entities/" + foreign.id)
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(body(entityPayload("FOREIGN")))
      )
      .andExpect(status().isForbidden());
  }

  @Test
  void overlappingEmployeeAssignmentIsRejected() throws Exception {
    var s = admin();
    EmployeeRef e = db.all(EmployeeRef.class).getFirst();
    Branch b = db.get(Branch.class, e.homeBranchId);
    WorkLocation l = db
      .all(WorkLocation.class)
      .stream()
      .filter(w -> w.branchId.equals(b.id))
      .findFirst()
      .orElseThrow();
    mvc
      .perform(
        post("/api/v1/org/assignments")
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "employeeId",
                e.id,
                "branchId",
                b.id,
                "workLocationId",
                l.id,
                "validFrom",
                "2026-11-20",
                "kind",
                "TEMPORARY",
                "reason",
                "Test"
              )
            )
          )
      )
      .andExpect(status().isBadRequest());
  }

  @Test
  void branchManagerDatesCannotOverlap() throws Exception {
    var s = admin();
    var original = db.all(ManagerAssignment.class).getFirst();
    mvc
      .perform(
        post("/api/v1/org/managers")
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "managerId",
                original.managerId,
                "branchId",
                original.branchId,
                "validFrom",
                "2026-11-20"
              )
            )
          )
      )
      .andExpect(status().isBadRequest());
  }

  @Test
  void deactivationRevokesExistingSession() throws Exception {
    var employee = login("employee@atelier.local");
    var s = admin();
    var u = db.byEmail("employee@atelier.local");
    mvc
      .perform(
        put("/api/v1/iam/users/" + u.id)
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "name",
                u.name,
                "email",
                u.email,
                "roles",
                List.of("EMPLOYEE"),
                "active",
                false,
                "version",
                u.version
              )
            )
          )
      )
      .andExpect(status().isOk());
    mvc
      .perform(get("/api/v1/workspace").session(employee))
      .andExpect(status().isUnauthorized());
  }

  @Test
  void selfAdminCannotBeDeactivated() throws Exception {
    var s = admin();
    var u = db.byEmail("admin@atelier.local");
    mvc
      .perform(
        put("/api/v1/iam/users/" + u.id)
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "name",
                u.name,
                "email",
                u.email,
                "roles",
                List.of("SYSTEM_ADMIN"),
                "active",
                false,
                "version",
                u.version
              )
            )
          )
      )
      .andExpect(status().isBadRequest());
  }

  @Test
  void resetTokenSingleUseAndSessionRevocation() throws Exception {
    var employee = login("employee@atelier.local");
    var s = admin();
    var u = db.byEmail("employee@atelier.local");
    var response = mvc
      .perform(
        post("/api/v1/iam/users/" + u.id + "/reset-link")
          .session(s)
          .with(csrf())
      )
      .andExpect(status().isOk())
      .andReturn();
    String url = json
      .readTree(response.getResponse().getContentAsString())
      .get("url")
      .asString();
    String token = url.substring(url.indexOf("reset=") + 6);
    String payload = body(
      Map.of("token", token, "password", "NewPassword!2026")
    );
    mvc
      .perform(
        post("/api/v1/auth/reset")
          .with(csrf())
          .contentType("application/json")
          .content(payload)
      )
      .andExpect(status().isOk());
    mvc
      .perform(get("/api/v1/workspace").session(employee))
      .andExpect(status().isUnauthorized());
    mvc
      .perform(
        post("/api/v1/auth/reset")
          .with(csrf())
          .contentType("application/json")
          .content(payload)
      )
      .andExpect(status().isBadRequest());
  }

  @Test
  void revokeOwnSessionTakesEffectImmediately() throws Exception {
    var s = login("employee@atelier.local");
    String id = (String) s.getAttribute("sessionId");
    mvc
      .perform(
        delete("/api/v1/auth/sessions/" + id)
          .session(s)
          .with(csrf())
      )
      .andExpect(status().isOk());
    mvc
      .perform(get("/api/v1/workspace").session(s))
      .andExpect(status().isUnauthorized());
  }

  @Test
  void badCredentialsDoNotRevealAccountExistence() throws Exception {
    String a = mvc
      .perform(
        post("/api/v1/auth/login")
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "email",
                "unknown@atelier.local",
                "password",
                "Wrong!Password"
              )
            )
          )
      )
      .andExpect(status().isUnauthorized())
      .andReturn()
      .getResponse()
      .getContentAsString();
    String b = mvc
      .perform(
        post("/api/v1/auth/login")
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "email",
                "admin@atelier.local",
                "password",
                "Wrong!Password"
              )
            )
          )
      )
      .andExpect(status().isUnauthorized())
      .andReturn()
      .getResponse()
      .getContentAsString();
    assertEquals(a, b);
  }

  @Test
  void sodRulePayrollAndFinanceCannotBeCombined() throws Exception {
    var s = admin();
    mvc
      .perform(
        post("/api/v1/iam/users")
          .session(s)
          .with(csrf())
          .contentType("application/json")
          .content(
            body(
              Map.of(
                "name",
                "Conflict User",
                "email",
                "conflict@atelier.local",
                "password",
                "Atelier!2026Conflict",
                "roles",
                List.of("PAYROLL_OFFICER", "FINANCE_APPROVER"),
                "active",
                true
              )
            )
          )
      )
      .andExpect(status().isBadRequest());
  }

  @Test
  void sodMatrixEndpointReturnsRulesAndPairs() throws Exception {
    var s = admin();
    mvc
      .perform(get("/api/v1/iam/sod-matrix").session(s))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.rules").isArray())
      .andExpect(jsonPath("$.rules[0].code").value("SOD-01"))
      .andExpect(jsonPath("$.incompatibleRoles[0].roleA").value("PAYROLL_OFFICER"))
      .andExpect(jsonPath("$.incompatibleRoles[0].roleB").value("FINANCE_APPROVER"));
  }

  @Test
  void germanHolidaysEndpointReturnsAccurateHolidays() throws Exception {
    var s = admin();
    // Baden-Württemberg has Heilige Drei Könige (Jan 6) and Allerheiligen (Nov 1)
    mvc
      .perform(get("/api/v1/org/holidays?stateCode=BW&year=2026").session(s))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.stateCode").value("BW"))
      .andExpect(jsonPath("$.holidays[?(@.name == 'Heilige Drei Könige')]").exists())
      .andExpect(jsonPath("$.holidays[?(@.name == 'Allerheiligen')]").exists())
      .andExpect(jsonPath("$.holidays[?(@.name == 'Internationaler Frauentag')]").doesNotExist());

    // Berlin has Internationaler Frauentag (Mar 8), but not Heilige Drei Könige or Allerheiligen
    mvc
      .perform(get("/api/v1/org/holidays?stateCode=BE&year=2026").session(s))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.stateCode").value("BE"))
      .andExpect(jsonPath("$.holidays[?(@.name == 'Internationaler Frauentag')]").exists())
      .andExpect(jsonPath("$.holidays[?(@.name == 'Heilige Drei Könige')]").doesNotExist())
      .andExpect(jsonPath("$.holidays[?(@.name == 'Allerheiligen')]").doesNotExist());
  }

  private MockHttpSession hr() throws Exception {
    var session = login("hr@atelier.local");
    enroll(session);
    return session;
  }

  private Branch demoBranch(String code) {
    return db.all(Branch.class).stream().filter(b -> code.equals(b.code)).findFirst().orElseThrow();
  }

  private EmployeeEntity demoEmployee() {
    return db.all(EmployeeEntity.class).stream().filter(e -> "employee@atelier.local".equals(e.email)).findFirst().orElseThrow();
  }

  private tools.jackson.databind.JsonNode okJson(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
    return json.readTree(mvc.perform(request).andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString());
  }

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder submit(String path, MockHttpSession session, Object input) {
    return post(path).session(session).with(csrf()).contentType("application/json").content(body(input));
  }

  @Test
  void f00OperationalApiRequiresMfaForSensitiveAccount() throws Exception {
    var session = login("hr@atelier.local");
    mvc.perform(get("/api/v1/workforce/employees").session(session)).andExpect(status().isForbidden());
  }

  @Test
  void f02EmployeeContractAndUuidBranchAreConnected() throws Exception {
    var session = hr();
    var branch = demoBranch("STR-01");
    var input = Map.of("branchId", branch.id, "legalEntityId", branch.legalEntityId, "employeeCode", "NEW-301",
      "firstName", "Sam", "lastName", "Bauer", "hireDate", "2026-01-01", "hourlyWage", 13.90);
    long id = okJson(submit("/api/v1/workforce/employees", session, input)).get("employeeId").asLong();
    mvc.perform(get("/api/v1/workforce/employees/{id}", id).session(session))
      .andExpect(status().isOk()).andExpect(jsonPath("$.profile.branchId").value(branch.id))
      .andExpect(jsonPath("$.wageRates[0].grossHourlyEur").value(13.90));
    mvc.perform(get("/api/v1/workforce/employees").param("branchId", branch.id).session(login("manager@atelier.local")))
      .andExpect(status().isOk()).andExpect(jsonPath("$[0].currentHourlyWage").isEmpty());
  }

  @Test
  void f02ImportDryRunValidatesWageAndLeavesDataUntouched() throws Exception {
    var session = hr();
    var branch = demoBranch("STR-01");
    String csv = "employee_code;first_name;last_name;email;date_of_birth;hire_date;branch_id;position_id;contract_type;pay_type;weekly_hours;hourly_wage\n"
      + "CSV-1;Sam;Bauer;;;2026-01-01;" + branch.id + ";;UNLIMITED;HOURLY;40;13.89";
    mvc.perform(submit("/api/v1/workforce/import", session, Map.of("csv", csv, "dryRun", true)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.errors[0].fieldName").value("hourly_wage"));
    assertTrue(db.all(EmployeeEntity.class).stream().noneMatch(e -> e.employeeCode.equals("CSV-1")));
  }

  @Test
  void f03PublishedShiftAndSwapWorkWithScopedAccounts() throws Exception {
    var manager = login("manager@atelier.local");
    var employeeSession = login("employee@atelier.local");
    var employee = demoEmployee();
    var branch = demoBranch("STR-01");
    LocalDate futureDay = LocalDate.now(ZoneId.of("Europe/Berlin")).plusDays(3);
    String start = futureDay + "T08:00:00Z";
    String end = futureDay + "T14:00:00Z";
    long id = okJson(submit("/api/v1/scheduling/shifts", manager, Map.of("branchId", branch.id,
      "employeeId", employee.employeeId, "start", start, "end", end, "breakMinutes", 30))).get("shiftId").asLong();
    var period = get("/api/v1/scheduling/shifts").param("start", start).param("end", end).session(employeeSession);
    mvc.perform(period).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    okJson(submit("/api/v1/scheduling/publish", manager, Map.of("branchId", branch.id,
      "start", start, "end", end, "changeReason", "Test schedule")));
    mvc.perform(period).andExpect(status().isOk()).andExpect(jsonPath("$[0].shiftId").value(id));
    var coworkers = okJson(get("/api/v1/scheduling/shifts/{id}/colleagues", id).session(employeeSession));
    long colleague = coworkers.get(0).get("employeeId").asLong();
    long swap = okJson(submit("/api/v1/scheduling/swap-requests", employeeSession,
      Map.of("sourceShiftId", id, "targetEmployeeId", colleague, "reason", "Abgesprochen"))).get("swapRequestId").asLong();
    mvc.perform(submit("/api/v1/scheduling/swap-requests/" + swap + "/approve", manager, Map.of()))
      .andExpect(status().isOk());
    assertEquals(colleague, db.all(ShiftScheduleEntity.class).stream()
      .filter(shift -> shift.shiftId.equals(id)).findFirst().orElseThrow().employeeId);
  }

  @Test
  void f04ClockAndBreakEventsRemainAssociatedWithOwnTimesheet() throws Exception {
    var session = login("employee@atelier.local");
    long id = okJson(submit("/api/v1/attendance/check-in", session, Map.of())).get("timesheetId").asLong();
    assertEquals(demoEmployee().employeeId, db.all(AttendanceExceptionEntity.class).stream()
      .filter(e -> e.timesheetId.equals(id)).findFirst().orElseThrow().employeeId);
    okJson(submit("/api/v1/attendance/breaks/start", session, Map.of("breakType", "STATUTORY_BREAK")));
    okJson(submit("/api/v1/attendance/breaks/end", session, Map.of()));
    okJson(submit("/api/v1/attendance/check-out", session, Map.of()));
    mvc.perform(get("/api/v1/attendance/my-timesheet").session(session)).andExpect(status().isOk())
      .andExpect(jsonPath("$[0].breaks[0].breakType").value("STATUTORY_BREAK"));
  }

  @Test
  void f05OwnCorrectionCanBeApprovedAndPeriodLocked() throws Exception {
    var manager = login("manager@atelier.local");
    var session = login("employee@atelier.local");
    var branch = demoBranch("STR-01");
    String start = "2026-11-20T08:00:00Z";
    long id = okJson(submit("/api/v1/attendance/manual-entry", manager, Map.of("branchId", branch.id, "employeeId",
      demoEmployee().employeeId, "workDate", "2026-11-20", "startUtc", start, "endUtc", "2026-11-20T13:00:00Z",
      "breakMinutes", 0, "reason", "Terminal offline"))).get("timesheetId").asLong();
    long request = okJson(submit("/api/v1/reconciliation/change-requests", session, Map.of(
      "timesheetId", id, "requestedEndUtc", "2026-11-20T13:15:00Z", "reason", "Schichtübergabe")))
      .get("requestId").asLong();
    mvc.perform(submit("/api/v1/reconciliation/change-requests/" + request + "/approve", manager, Map.of()))
      .andExpect(status().isOk());
    okJson(submit("/api/v1/reconciliation/lock-period", manager, Map.of("branchId", branch.id, "lockUpToDate", "2026-11-20")));
    assertTrue(db.all(AttendanceTimesheetEntity.class).stream()
      .anyMatch(t -> t.timesheetId.equals(id) && Boolean.TRUE.equals(t.isLocked) && t.workedMinutes == 315));
  }

  @Test
  void f05ManagerRequiresBranchScope() throws Exception {
    var manager = login("manager@atelier.local");
    mvc.perform(get("/api/v1/reconciliation/kpis").session(manager).param("branchId", demoBranch("MUC-05").id))
      .andExpect(status().isForbidden());
  }

  @Test
  void f06AnnualLeaveApprovesAndDebitsOwnBalance() throws Exception {
    var employee = login("employee@atelier.local");
    var manager = login("manager@atelier.local");
    var type = db.all(LeaveTypeEntity.class).stream().filter(t -> t.leaveCode.equals("ANNUAL")).findFirst().orElseThrow();
    long id = okJson(submit("/api/v1/leaves/requests", employee,
      Map.of("leaveTypeId", type.leaveTypeId, "startDate", "2026-11-30", "endDate", "2026-12-01")))
      .get("leaveRequestId").asLong();
    mvc.perform(submit("/api/v1/leaves/requests/" + id + "/approve", manager, Map.of("notes", "Geprüft")))
      .andExpect(status().isOk());
    mvc.perform(get("/api/v1/leaves/balances").param("year", "2026").session(employee))
      .andExpect(status().isOk()).andExpect(jsonPath("$[0].remainingDays").value(23));
    mvc.perform(get("/api/v1/leaves/requests").session(employee))
      .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("APPROVED"));
  }

  @Test
  void f06HrCanSetBalanceAndRecordChildSicknessWithoutPayrollApproval() throws Exception {
    var hrSession = hr();
    long employeeId = demoEmployee().employeeId;
    mvc.perform(submit("/api/v1/leaves/balances", hrSession, Map.of(
      "employeeId", employeeId, "year", 2026, "entitledDays", 26, "carriedDays", 2)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.remainingDays").value(28));
    mvc.perform(submit("/api/v1/leaves/sickness", hrSession, Map.of(
      "employeeId", employeeId, "startDate", "2026-11-25", "endDate", "2026-11-26", "isChildSickLeave", true)))
      .andExpect(status().isOk()).andExpect(jsonPath("$.verificationStatus").value("PENDING_REVIEW"));
    mvc.perform(get("/api/v1/leaves/sickness").session(login("employee@atelier.local")))
      .andExpect(status().isOk()).andExpect(jsonPath("$[0].isChildSickLeave").value(true))
      .andExpect(jsonPath("$[0].isContinuedPayEligible").value(false));
  }

  @Test
  void f06SundayWorkProducesRestObligationWhenApproved() throws Exception {
    var manager = login("manager@atelier.local");
    var branch = demoBranch("STR-01");
    var entry = okJson(submit("/api/v1/attendance/manual-entry", manager, Map.of(
      "branchId", branch.id, "employeeId", demoEmployee().employeeId, "workDate", "2026-11-22",
      "startUtc", "2026-11-22T10:00:00Z", "endUtc", "2026-11-22T16:30:00Z",
      "breakMinutes", 30, "breakStartUtc", "2026-11-22T12:30:00Z", "reason", "Terminal offline")));
    mvc.perform(submit("/api/v1/reconciliation/timesheets/" + entry.get("timesheetId").asLong() + "/approve", manager, Map.of()))
      .andExpect(status().isOk());
    var rests = okJson(get("/api/v1/leaves/compensatory-rests").session(manager).param("branchId", branch.id));
    assertEquals("2026-12-06", rests.get(0).get("deadlineDate").asString());
    long restId = rests.get(0).get("restId").asLong();
    mvc.perform(submit("/api/v1/leaves/compensatory-rests/" + restId + "/fulfill", manager, Map.of("restDate", "2026-11-23")))
      .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
  }

  @Test
  void f07UsesStateHolidayNightRatesAndActualBreakWithoutWritingOnRead() throws Exception {
    var hrSession = hr();
    var stuttgart = demoBranch("STR-01");
    var munich = demoBranch("MUC-05");
    mvc.perform(get("/api/v1/allowances/holidays").param("branchId", munich.id).param("year", "2026").session(hrSession))
      .andExpect(status().isOk()).andExpect(jsonPath("$[0].stateCode").value("BY"));
    var t = new AttendanceTimesheetEntity();
    t.employeeId = demoEmployee().employeeId;
    t.branchId = stuttgart.id;
    t.workDate = LocalDate.of(2026, 1, 4);
    t.actualStartUtc = Instant.parse("2026-01-04T21:00:00Z"); // Sunday 22:00 in Berlin
    t.actualEndUtc = Instant.parse("2026-01-05T04:00:00Z");
    t.actualBreakMinutes = 30;
    t.workedMinutes = 390;
    t.status = "APPROVED";
    db.save(t);
    var rest = new BreakRecordEntity();
    rest.employeeId = t.employeeId;
    rest.startTimeUtc = Instant.parse("2026-01-05T00:00:00Z");
    rest.endTimeUtc = Instant.parse("2026-01-05T00:30:00Z");
    rest.durationMinutes = 30;
    db.save(rest);
    long existing = db.all(AllowanceCalculationEntity.class).size();
    mvc.perform(get("/api/v1/allowances/timesheets/{id}", t.timesheetId).session(hrSession))
      .andExpect(status().isOk()).andExpect(jsonPath("$.workedMinutes").value(390))
      .andExpect(jsonPath("$.segments[?(@.isDeepNight == true)]").isNotEmpty())
      .andExpect(jsonPath("$.totalPaidAmountEur").value(78.40));
    assertEquals(existing, db.all(AllowanceCalculationEntity.class).size());
    mvc.perform(submit("/api/v1/allowances/calculate/" + t.timesheetId, hrSession, Map.of()))
      .andExpect(status().isOk()).andExpect(jsonPath("$.totalPaidAmountEur").value(78.40));
    assertTrue(db.all(AllowanceCalculationEntity.class).size() > existing);
    t.isLocked = true;
    db.flush();
    mvc.perform(get("/api/v1/allowances/timesheets/{id}", t.timesheetId).session(hrSession))
      .andExpect(status().isOk()).andExpect(jsonPath("$.locked").value(true));
  }

  @Test
  void auditFixesLockoutBackToBackRestAndMuSchG() throws Exception {
    for (int i = 0; i < 5; i++) {
      mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType("application/json")
          .content(body(Map.of("email", "employee@atelier.local", "password", "WrongPassword!"))))
        .andExpect(status().isUnauthorized());
    }
    var lockedUser = db.byEmail("employee@atelier.local");
    Instant firstLock = lockedUser.lockedUntil;
    assertEquals(5, lockedUser.failures);
    mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType("application/json")
        .content(body(Map.of("email", "employee@atelier.local", "password", "WrongPassword!"))))
      .andExpect(status().isUnauthorized());
    var afterRetry = db.byEmail("employee@atelier.local");
    assertEquals(5, afterRetry.failures);
    assertEquals(firstLock, afterRetry.lockedUntil);

    var hrSession = hr();
    var manager = login("manager@atelier.local");
    var branch = demoBranch("STR-01");
    long pregnantEmpId = okJson(submit("/api/v1/workforce/employees", hrSession, Map.of(
      "branchId", branch.id, "legalEntityId", branch.legalEntityId, "employeeCode", "MUSCHG-1",
      "firstName", "Lena", "lastName", "Keller", "dateOfBirth", "1996-05-01", "hireDate", "2026-01-01", "hourlyWage", 14.50
    ))).get("employeeId").asLong();
    mvc.perform(submit("/api/v1/workforce/employees/" + pregnantEmpId + "/restrictions", hrSession, Map.of(
      "restrictionType", "MATERNITY_PROTECTION", "validFrom", "2026-11-01",
      "allowNightShift", false, "allowSunday", false, "schedulingRuleSummary", "MuSchG §5"
    ))).andExpect(status().isOk());
    // Ending at 20:30 Berlin (19:30 UTC) violates MuSchG night work ban (>= 20:00)
    mvc.perform(submit("/api/v1/scheduling/shifts", manager, Map.of(
      "branchId", branch.id, "employeeId", pregnantEmpId,
      "start", "2026-11-10T12:00:00Z", "end", "2026-11-10T19:30:00Z", "breakMinutes", 30
    ))).andExpect(status().isBadRequest());

    // Back-to-back shifts with 0m gap violate ArbZG §5 11h rest period
    long empId = demoEmployee().employeeId;
    okJson(submit("/api/v1/scheduling/shifts", manager, Map.of(
      "branchId", branch.id, "employeeId", empId,
      "start", "2026-11-12T07:00:00Z", "end", "2026-11-12T11:00:00Z", "breakMinutes", 0
    )));
    mvc.perform(submit("/api/v1/scheduling/shifts", manager, Map.of(
      "branchId", branch.id, "employeeId", empId,
      "start", "2026-11-12T11:00:00Z", "end", "2026-11-12T15:00:00Z", "breakMinutes", 0
    ))).andExpect(status().isBadRequest());
  }

  @Test
  void branchScopeBreakSyncAndLeaveGuardsWorkEndToEnd() throws Exception {
    var hrSession = hr();
    var manager = login("manager@atelier.local");
    var empSession = login("employee@atelier.local");
    var stuttgart = demoBranch("STR-01");
    var munich = demoBranch("MUC-05");
    long stuttgartEmp = demoEmployee().employeeId;

    // Create timesheet in Munich (foreign branch) with pending change request and verify Stuttgart doesn't see it
    long munichEmp = okJson(submit("/api/v1/workforce/employees", hrSession, Map.of(
      "branchId", munich.id, "legalEntityId", munich.legalEntityId, "employeeCode", "MUC-901",
      "firstName", "Paul", "lastName", "Meier", "hireDate", "2026-01-01", "email", "muc901@atelier.local", "hourlyWage", 15.00
    ))).get("employeeId").asLong();
    long mucTsId = okJson(submit("/api/v1/attendance/manual-entry", hrSession, Map.of(
      "branchId", munich.id, "employeeId", munichEmp, "workDate", "2026-11-18",
      "startUtc", "2026-11-18T08:00:00Z", "endUtc", "2026-11-18T13:00:00Z",
      "breakMinutes", 0, "reason", "Kiosk offline"
    ))).get("timesheetId").asLong();
    var foreignReq = new AttendanceChangeRequestEntity();
    foreignReq.timesheetId = mucTsId;
    foreignReq.employeeId = munichEmp;
    foreignReq.requestedEndUtc = Instant.parse("2026-11-18T13:15:00Z");
    foreignReq.reason = "Foreign branch test";
    foreignReq.deltaMinutes = 15;
    foreignReq.status = "PENDING";
    db.save(foreignReq);
    db.flush();

    mvc.perform(get("/api/v1/reconciliation/change-requests").param("branchId", stuttgart.id).session(manager))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.length()").value(0));
    mvc.perform(get("/api/v1/reconciliation/kpis").param("branchId", stuttgart.id).session(manager))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.pendingRequestsCount").value(0));

    // Break adjustment sync + SFN recalculation resets recalculationRequired and stores UUID approver ID
    long tsId = okJson(submit("/api/v1/attendance/manual-entry", manager, Map.of(
      "branchId", stuttgart.id, "employeeId", stuttgartEmp, "workDate", "2026-11-19",
      "startUtc", "2026-11-19T15:00:00Z", "endUtc", "2026-11-19T22:30:00Z",
      "breakMinutes", 30, "reason", "Terminal offline"
    ))).get("timesheetId").asLong();
    long reqId = okJson(submit("/api/v1/reconciliation/change-requests", empSession, Map.of(
      "timesheetId", tsId, "requestedBreakMinutes", 45, "reason", "Extended statutory break"
    ))).get("requestId").asLong();
    mvc.perform(submit("/api/v1/reconciliation/change-requests/" + reqId + "/approve", hrSession, Map.of()))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.decidedByUserId").isNotEmpty());
    // Already-approved request cannot be rejected afterward
    mvc.perform(submit("/api/v1/reconciliation/change-requests/" + reqId + "/reject", hrSession, Map.of()))
      .andExpect(status().isBadRequest());
    // SFN calculation succeeds with synced BreakRecordEntity & resets recalculationRequired
    mvc.perform(submit("/api/v1/allowances/calculate/" + tsId, hrSession, Map.of()))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.totalPaidAmountEur").isNumber());
    assertFalse(Boolean.TRUE.equals(db.all(AttendanceTimesheetEntity.class).stream()
      .filter(t -> t.timesheetId.equals(tsId)).findFirst().orElseThrow().recalculationRequired));

    // Locked period rejects manual-entry for locked dates
    okJson(submit("/api/v1/reconciliation/lock-period", manager, Map.of(
      "branchId", stuttgart.id, "lockUpToDate", "2026-11-19"
    )));
    mvc.perform(submit("/api/v1/attendance/manual-entry", manager, Map.of(
      "branchId", stuttgart.id, "employeeId", stuttgartEmp, "workDate", "2026-11-19",
      "startUtc", "2026-11-19T06:00:00Z", "endUtc", "2026-11-19T10:00:00Z",
      "breakMinutes", 0, "reason", "After lock attempt"
    ))).andExpect(status().isConflict());

    // BUrlG §7(3): Carried-over days expire after March 31 and leave/sickness overlaps are blocked
    mvc.perform(submit("/api/v1/leaves/balances", hrSession, Map.of(
      "employeeId", stuttgartEmp, "year", 2026, "entitledDays", 20, "carriedDays", 5
    ))).andExpect(status().isOk()).andExpect(jsonPath("$.expiryDate").value("2026-03-31"));
    var annualType = db.all(LeaveTypeEntity.class).stream().filter(t -> t.leaveCode.equals("ANNUAL")).findFirst().orElseThrow();
    mvc.perform(submit("/api/v1/leaves/requests", empSession, Map.of(
      "leaveTypeId", annualType.leaveTypeId, "startDate", "2026-06-01", "endDate", "2026-06-30"
    ))).andExpect(status().isConflict()); // Needs 22 business days > 20 entitled (5 carried expired after 31.03)
    mvc.perform(submit("/api/v1/leaves/sickness", hrSession, Map.of(
      "employeeId", stuttgartEmp, "startDate", "2026-11-24", "endDate", "2026-11-25"
    ))).andExpect(status().isOk());
    mvc.perform(submit("/api/v1/leaves/sickness", hrSession, Map.of(
      "employeeId", stuttgartEmp, "startDate", "2026-11-25", "endDate", "2026-11-26"
    ))).andExpect(status().isConflict());
    mvc.perform(submit("/api/v1/leaves/requests", empSession, Map.of(
      "leaveTypeId", annualType.leaveTypeId, "startDate", "2026-11-24", "endDate", "2026-11-24"
    ))).andExpect(status().isConflict());
  }

  @Test
  void corsPreflightAllowsConfiguredFrontendOrigin() throws Exception {
    mvc.perform(
      options("/api/v1/auth/identity")
        .header("Origin", "http://localhost:5173")
        .header("Access-Control-Request-Method", "GET")
    )
      .andExpect(status().isOk())
      .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
      .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
  }

  @Test
  void minijobMilogValidationAndMonthlySfnAndSvEvCapWork() throws Exception {
    var hrSession = hr();
    var stuttgart = demoBranch("STR-01");
    long servicePos = db.all(PositionEntity.class).stream()
      .filter(p -> "SERVICE".equals(p.positionCode)).findFirst().orElseThrow().positionId;

    // 1. MINIJOB exceeding 603 EUR/mo limit is rejected
    mvc.perform(submit("/api/v1/workforce/employees", hrSession, Map.of(
      "employeeCode", "AT-MJ99",
      "legalEntityId", stuttgart.legalEntityId,
      "branchId", stuttgart.id,
      "positionId", servicePos,
      "firstName", "Lena",
      "lastName", "Kurz",
      "contractType", "MINIJOB",
      "payType", "HOURLY",
      "weeklyMinutes", 900,
      "hourlyWage", 15.00
    ))).andExpect(status().isBadRequest());

    // 2. MONTHLY contract computes approved hourly SFN base and calculates allowances cleanly
    var monthlyCreated = okJson(submit("/api/v1/workforce/employees", hrSession, Map.ofEntries(
      Map.entry("employeeCode", "AT-MO01"),
      Map.entry("legalEntityId", stuttgart.legalEntityId),
      Map.entry("branchId", stuttgart.id),
      Map.entry("positionId", servicePos),
      Map.entry("firstName", "Tobias"),
      Map.entry("lastName", "Monat"),
      Map.entry("hireDate", "2026-01-01"),
      Map.entry("contractType", "UNLIMITED"),
      Map.entry("payType", "MONTHLY"),
      Map.entry("weeklyMinutes", 2340),
      Map.entry("monthlyWage", 2800.00)
    )));
    long monthlyEmpId = monthlyCreated.get("employeeId").asLong();

    var sundayTs = new AttendanceTimesheetEntity();
    sundayTs.employeeId = monthlyEmpId;
    sundayTs.branchId = stuttgart.id;
    sundayTs.workDate = LocalDate.of(2026, 11, 29);
    sundayTs.actualStartUtc = Instant.parse("2026-11-29T08:00:00Z");
    sundayTs.actualEndUtc = Instant.parse("2026-11-29T12:00:00Z");
    sundayTs.actualBreakMinutes = 0;
    sundayTs.workedMinutes = 240;
    sundayTs.status = "APPROVED";
    db.save(sundayTs);

    mvc.perform(submit("/api/v1/allowances/calculate/" + sundayTs.timesheetId, hrSession, Map.of()))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.totalPaidAmountEur").value(org.hamcrest.Matchers.greaterThan(0.0)));

    // 3. Holiday (100% rate < 125% §3b cap) at 30 EUR/h respects §1 SvEV 25 EUR/h cap (25.00 instead of 30.00)
    var highWageCreated = okJson(submit("/api/v1/workforce/employees", hrSession, Map.ofEntries(
      Map.entry("employeeCode", "AT-SV25"),
      Map.entry("legalEntityId", stuttgart.legalEntityId),
      Map.entry("branchId", stuttgart.id),
      Map.entry("positionId", servicePos),
      Map.entry("firstName", "Klara"),
      Map.entry("lastName", "Spitze"),
      Map.entry("hireDate", "2026-01-01"),
      Map.entry("contractType", "UNLIMITED"),
      Map.entry("payType", "HOURLY"),
      Map.entry("weeklyMinutes", 2400),
      Map.entry("hourlyWage", 30.00)
    )));
    long highEmpId = highWageCreated.get("employeeId").asLong();

    var holidayTs = new AttendanceTimesheetEntity();
    holidayTs.employeeId = highEmpId;
    holidayTs.branchId = stuttgart.id;
    holidayTs.workDate = LocalDate.of(2026, 1, 1);
    holidayTs.actualStartUtc = Instant.parse("2026-01-01T09:00:00Z");
    holidayTs.actualEndUtc = Instant.parse("2026-01-01T10:00:00Z");
    holidayTs.actualBreakMinutes = 0;
    holidayTs.workedMinutes = 60;
    holidayTs.status = "APPROVED";
    db.save(holidayTs);

    mvc.perform(submit("/api/v1/allowances/calculate/" + holidayTs.timesheetId, hrSession, Map.of()))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.totalPaidAmountEur").value(30.0))
      .andExpect(jsonPath("$.totalTaxExemptAmountEur").value(30.0))
      .andExpect(jsonPath("$.totalSvExemptAmountEur").value(25.0));
  }

  @Test
  void shiftSwapEnforcesTargetWorkRestriction() throws Exception {
    var manager = login("manager@atelier.local");
    var empSession = login("employee@atelier.local");
    var stuttgart = demoBranch("STR-01");
    long requester = demoEmployee().employeeId;
    long kitchen = db.all(EmployeeEntity.class).stream()
      .filter(e -> "kitchen@atelier.local".equals(e.email)).findFirst().orElseThrow().employeeId;

    LocalDate futureSun = LocalDate.now(ZoneId.of("Europe/Berlin"))
      .with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.SUNDAY)).plusWeeks(1);
    Instant shiftStart = futureSun.atTime(10, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    Instant shiftEnd = futureSun.atTime(16, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    Instant weekStart = futureSun.minusDays(6).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant();
    Instant weekEnd = futureSun.plusDays(1).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant();

    var created = okJson(submit("/api/v1/scheduling/shifts", manager, Map.of(
      "branchId", stuttgart.id,
      "employeeId", requester,
      "start", shiftStart.toString(),
      "end", shiftEnd.toString(),
      "breakMinutes", 30
    )));
    long shiftId = created.get("shiftId").asLong();

    okJson(submit("/api/v1/scheduling/publish", manager, Map.of(
      "branchId", stuttgart.id,
      "start", weekStart.toString(),
      "end", weekEnd.toString(),
      "changeReason", "Sunday test schedule"
    )));

    var restriction = new WorkRestrictionEntity();
    restriction.employeeId = kitchen;
    restriction.restrictionType = "MEDICAL_LIMIT";
    restriction.validFrom = LocalDate.of(2026, 1, 1);
    restriction.allowNightShift = true;
    restriction.allowSunday = false;
    restriction.schedulingRuleSummary = "Kein Sonntag";
    db.save(restriction);

    long swapId = okJson(submit("/api/v1/scheduling/swap-requests", empSession, Map.of(
      "sourceShiftId", shiftId,
      "targetEmployeeId", kitchen,
      "reason", "Family dinner"
    ))).get("swapRequestId").asLong();

    mvc.perform(submit("/api/v1/scheduling/swap-requests/" + swapId + "/approve", manager, Map.of()))
      .andExpect(status().isConflict());
  }

  @Test
  void leaveHolidayExclusionSundayRestBlockAndCumulativeEntgfg() throws Exception {
    var hrSession = hr();
    var manager = login("manager@atelier.local");
    var empSession = login("employee@atelier.local");
    var stuttgart = demoBranch("STR-01");
    long empId = demoEmployee().employeeId;
    long kitchenId = db.all(EmployeeEntity.class).stream()
      .filter(e -> "kitchen@atelier.local".equals(e.email)).findFirst().orElseThrow().employeeId;

    var annualType = db.all(LeaveTypeEntity.class).stream()
      .filter(t -> "ANNUAL".equals(t.leaveCode)).findFirst().orElseThrow();

    // Apr 30 (Thu) - May 4 (Mon) includes Fri May 1 (Tag der Arbeit in BW) -> 2 chargeable days
    mvc.perform(submit("/api/v1/leaves/requests", empSession, Map.of(
      "leaveTypeId", annualType.leaveTypeId,
      "startDate", "2026-04-30",
      "endDate", "2026-05-04",
      "reason", "Brückentag"
    )))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.requestedDays").value(2));

    // Compensatory rest on Sunday (2026-11-29) is blocked under ArbZG §11 Werktag rule
    var sunTs = new AttendanceTimesheetEntity();
    sunTs.employeeId = empId;
    sunTs.branchId = stuttgart.id;
    sunTs.workDate = LocalDate.of(2026, 11, 22);
    sunTs.actualStartUtc = Instant.parse("2026-11-22T09:00:00Z");
    sunTs.actualEndUtc = Instant.parse("2026-11-22T17:00:00Z");
    sunTs.workedMinutes = 480;
    sunTs.status = "PENDING_APPROVAL";
    db.save(sunTs);

    mvc.perform(submit("/api/v1/reconciliation/timesheets/" + sunTs.timesheetId + "/approve", manager, Map.of()))
      .andExpect(status().isOk());
    long restId = db.all(CompensatoryRestDayEntity.class).stream()
      .filter(r -> r.employeeId.equals(empId) && r.relatedWorkDate.equals(LocalDate.of(2026, 11, 22)))
      .findFirst().orElseThrow().restId;

    mvc.perform(submit("/api/v1/leaves/compensatory-rests/" + restId + "/fulfill", manager, Map.of("restDate", "2026-11-29")))
      .andExpect(status().isConflict());
    mvc.perform(submit("/api/v1/leaves/compensatory-rests/" + restId + "/fulfill", manager, Map.of("restDate", "2026-11-24")))
      .andExpect(status().isOk());

    // Cumulative EntgFG 42-day limit within trailing 6 months
    mvc.perform(submit("/api/v1/leaves/sickness", hrSession, Map.of(
      "employeeId", kitchenId,
      "startDate", "2026-07-01",
      "endDate", "2026-07-30",
      "hasMedicalCertificate", true,
      "notes", "LFZ 30d"
    ))).andExpect(status().isOk()).andExpect(jsonPath("$.grossPayImpactPercent").value(100.0));

    mvc.perform(submit("/api/v1/leaves/sickness", hrSession, Map.of(
      "employeeId", kitchenId,
      "startDate", "2026-09-01",
      "endDate", "2026-09-20",
      "hasMedicalCertificate", true,
      "notes", "LFZ 12/20 remainder"
    ))).andExpect(status().isOk()).andExpect(jsonPath("$.grossPayImpactPercent").value(60.0));
  }

  @Test
  void reconciliationExceptionSoDAndManualEntryBreakSynthesis() throws Exception {
    var hrSession = hr();
    var manager = login("manager@atelier.local");
    var stuttgart = demoBranch("STR-01");
    long empId = demoEmployee().employeeId;

    // Manual entry with breakMinutes=30 and breakStartUtc=null synthesizes break record so SFN passes
    var createdTs = okJson(submit("/api/v1/attendance/manual-entry", manager, Map.of(
      "branchId", stuttgart.id,
      "employeeId", empId,
      "workDate", "2026-11-18",
      "startUtc", "2026-11-18T08:00:00Z",
      "endUtc", "2026-11-18T16:30:00Z",
      "breakMinutes", 30,
      "reason", "Quên chấm công ca tiêu chuẩn"
    )));
    long manualTsId = createdTs.get("timesheetId").asLong();
    mvc.perform(submit("/api/v1/reconciliation/timesheets/" + manualTsId + "/approve", manager, Map.of()))
      .andExpect(status().isOk());
    mvc.perform(submit("/api/v1/allowances/calculate/" + manualTsId, hrSession, Map.of()))
      .andExpect(status().isOk());

    // Self-SoD check on exception resolution
    var mgrUser = new UserAccount();
    mgrUser.email = "employee@atelier.local".equals(demoEmployee().email) ? "emp-mgr@atelier.local" : "emp-mgr2@atelier.local";
    mgrUser.name = "Self Mgr";
    mgrUser.roles = "RESTAURANT_MANAGER";
    mgrUser.branchIds = stuttgart.id;
    mgrUser.passwordHash = auth.hash("Atelier!2026Demo");
    db.save(mgrUser);

    var mgrEmp = new EmployeeEntity();
    mgrEmp.employeeCode = "AT-SM1";
    mgrEmp.legalEntityId = stuttgart.legalEntityId;
    mgrEmp.firstName = "Self";
    mgrEmp.lastName = "Mgr";
    mgrEmp.displayName = "Self Mgr";
    mgrEmp.email = mgrUser.email;
    mgrEmp.hireDate = LocalDate.of(2026, 1, 1);
    db.save(mgrEmp);

    var ownTs = new AttendanceTimesheetEntity();
    ownTs.employeeId = mgrEmp.employeeId;
    ownTs.branchId = stuttgart.id;
    ownTs.workDate = LocalDate.of(2026, 11, 17);
    ownTs.actualStartUtc = Instant.parse("2026-11-17T08:00:00Z");
    ownTs.actualEndUtc = Instant.parse("2026-11-17T16:00:00Z");
    ownTs.workedMinutes = 480;
    ownTs.hasException = true;
    ownTs.status = "PENDING_APPROVAL";
    db.save(ownTs);

    var exc = new AttendanceExceptionEntity();
    exc.timesheetId = ownTs.timesheetId;
    exc.employeeId = mgrEmp.employeeId;
    exc.exceptionType = "LATE_ARRIVAL";
    exc.severity = "WARNING";
    exc.descriptionVi = "Đi muộn test";
    exc.descriptionDe = "Test";
    exc.status = "OPEN";
    db.save(exc);

    var ownMgrSession = login(mgrUser.email);
    // Note: use existing seeded manager@atelier.local fails 403 only for own, whereas ownMgrSession needs no MFA if admin/enrolled or login returns session
    // Ensure REST endpoint checks SoD for self employee exception
    mvc.perform(submit("/api/v1/reconciliation/exceptions/" + exc.exceptionId + "/resolve", ownMgrSession, Map.of("notes", "Self resolve")))
      .andExpect(status().isForbidden());
  }

  @Test
  void atelierSessionCookieSurvivesLostHttpSessionAndVerifiedMfa() throws Exception {
    var loginRes = mvc
      .perform(
        post("/api/v1/auth/login")
          .with(csrf())
          .contentType("application/json")
          .content(body(Map.of("email", "admin@atelier.local", "password", "Atelier!2026Demo")))
      )
      .andExpect(status().isOk())
      .andReturn();
    var sessionCookie = loginRes.getResponse().getCookie(AuthService.SESSION_COOKIE);
    assertNotNull(sessionCookie);

    var setupRes = mvc
      .perform(
        post("/api/v1/auth/mfa/setup")
          .cookie(sessionCookie)
          .with(csrf())
      )
      .andExpect(status().isOk())
      .andReturn();
    String secret = json.readTree(setupRes.getResponse().getContentAsString()).get("secret").asString();

    var verifyRes = mvc
      .perform(
        post("/api/v1/auth/mfa/verify")
          .cookie(sessionCookie)
          .with(csrf())
          .contentType("application/json")
          .content(body(Map.of("code", mfa.code(secret, Instant.now().getEpochSecond() / 30), "enroll", true)))
      )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.mfaVerified").value(true))
      .andReturn();
    var rotatedCookie = verifyRes.getResponse().getCookie(AuthService.SESSION_COOKIE);
    assertNotNull(rotatedCookie);
    assertNotEquals(sessionCookie.getValue(), rotatedCookie.getValue());

    // Simulate a server restart: pass ONLY the database-backed session cookie with NO HttpSession
    mvc
      .perform(get("/api/v1/auth/me").cookie(rotatedCookie))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.email").value("admin@atelier.local"))
      .andExpect(jsonPath("$.mfaVerified").value(true));

    mvc
      .perform(get("/api/v1/workspace").cookie(rotatedCookie))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.user.email").value("admin@atelier.local"));

    // Repeated/concurrent-style requests with only the DB cookie never fail optimistic version checks
    mvc.perform(get("/api/v1/auth/me").cookie(rotatedCookie)).andExpect(status().isOk());
    mvc.perform(get("/api/v1/workspace").cookie(rotatedCookie)).andExpect(status().isOk());
    mvc
      .perform(get("/api/v1/auth/me").cookie(sessionCookie))
      .andExpect(status().isUnauthorized());
  }

  @Test
  void orgHolidaysReadsVerifiedRowsFromDatabaseTable() throws Exception {
    var s = admin();
    var holiday = new PublicHolidayEntity();
    holiday.stateCode = "BW";
    holiday.holidayDate = LocalDate.of(2026, 7, 15);
    holiday.holidayCode = "UNITY_DAY";
    holiday.holidayNameDe = "DB Custom Feiertag BW";
    holiday.isStatutory = true;
    holiday.verificationStatus = "VERIFIED";
    db.save(holiday);
    db.flush();

    mvc
      .perform(get("/api/v1/org/holidays").param("stateCode", "BW").param("year", "2026").session(s))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.holidays[?(@.date == '2026-07-15')].name").value("DB Custom Feiertag BW"));
  }

  @Test
  void f08ComplianceMonitoring10hExceptionSundaysPrivacyAndBlockerSignoffWorkflow() throws Exception {
    var adminSession = admin();
    var hrSession = hr();
    var manager = login("manager@atelier.local");
    var stuttgart = demoBranch("STR-01");
    var emp = demoEmployee();

    // 1. Configure hospitality 10h exception & high free Sundays quota via LegalEntity API
    var entity = db.all(LegalEntity.class).stream()
      .filter(e -> e.id.equals(stuttgart.legalEntityId)).findFirst().orElseThrow();
    mvc.perform(
      put("/api/v1/org/entities/" + entity.id)
        .session(adminSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of(
          "code", entity.code,
          "name", entity.name,
          "registrationNumber", entity.registrationNumber,
          "address", entity.address,
          "active", entity.active,
          "restaurantRestExceptionEnabled", true,
          "minFreeSundaysPerYear", 50,
          "version", entity.version
        )))
    ).andExpect(status().isOk())
      .andExpect(jsonPath("$.restaurantRestExceptionEnabled").value(true))
      .andExpect(jsonPath("$.minFreeSundaysPerYear").value(50));

    // 2. Add confidential MATERNITY_PROTECTION restriction -> F08.04 masks confidential dossier from Manager
    mvc.perform(submit("/api/v1/workforce/employees/" + emp.employeeId + "/restrictions", hrSession, Map.of(
      "restrictionType", "MATERNITY_PROTECTION",
      "validFrom", "2026-01-01",
      "allowNightShift", false,
      "allowSunday", false,
      "schedulingRuleSummary", "Không trực sau 20:00",
      "confidentialNotes", "Hồ sơ thai sản mật #99"
    ))).andExpect(status().isOk());

    // Manager sees only non-sensitive schedulingRuleSummary in employee list and is blocked from sensitive detail dossier
    mvc.perform(get("/api/v1/workforce/employees").param("branchId", stuttgart.id).session(manager))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$[?(@.employeeId == " + emp.employeeId + ")].activeRestrictions[0]").value("Không trực sau 20:00"));
    mvc.perform(get("/api/v1/workforce/employees/" + emp.employeeId).session(manager))
      .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/workforce/employees/" + emp.employeeId).session(hrSession))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.restrictions[0].restrictionType").value("MATERNITY_PROTECTION"))
      .andExpect(jsonPath("$.restrictions[0].confidentialNotes").value("Hồ sơ thai sản mật #99"));

    // 3. Create consecutive timesheets with 10h15m rest gap (615m) + 3 Sunday sheets (<50 free Sundays -> BLOCKER)
    var sheetDates = List.of(
      new String[] { "2026-10-05", "2026-10-05T08:00:00Z", "2026-10-05T16:00:00Z" },
      new String[] { "2026-10-06", "2026-10-06T02:15:00Z", "2026-10-06T10:15:00Z" },
      new String[] { "2026-10-11", "2026-10-11T09:00:00Z", "2026-10-11T15:00:00Z" },
      new String[] { "2026-10-18", "2026-10-18T09:00:00Z", "2026-10-18T15:00:00Z" },
      new String[] { "2026-10-25", "2026-10-25T09:00:00Z", "2026-10-25T15:00:00Z" }
    );
    for (String[] row : sheetDates) {
      var ts = new AttendanceTimesheetEntity();
      ts.employeeId = emp.employeeId;
      ts.branchId = stuttgart.id;
      ts.workDate = LocalDate.parse(row[0]);
      ts.actualStartUtc = Instant.parse(row[1]);
      ts.actualEndUtc = Instant.parse(row[2]);
      ts.actualBreakMinutes = 30;
      ts.workedMinutes = 450;
      ts.status = "APPROVED";
      db.save(ts);
    }
    db.flush();

    mvc.perform(
      post("/api/v1/compliance/scan")
        .param("branchId", stuttgart.id)
        .param("fromDate", "2026-10-01")
        .param("toDate", "2026-10-31")
        .session(manager)
        .with(csrf())
    ).andExpect(status().isOk());

    // Dashboard checks F08.02 10h WARNING + F08.03 Sunday BLOCKER + F08.04 group masking for Manager
    var mgrDash = okJson(
      get("/api/v1/compliance/dashboard")
        .param("branchId", stuttgart.id)
        .param("fromDate", "2026-10-01")
        .param("toDate", "2026-10-31")
        .session(manager)
    );
    assertTrue(mgrDash.get("incidents").size() >= 2);
    long blockerId = -1;
    boolean found10hWarning = false;
    for (var inc : mgrDash.get("incidents")) {
      assertEquals("PROTECTED_GROUP", inc.get("employeeGroup").asString());
      if ("REST_BETWEEN_SHIFTS".equals(inc.get("ruleCode").asString()) && "WARNING".equals(inc.get("severity").asString())) {
        found10hWarning = true;
      }
      if ("BLOCKER".equals(inc.get("severity").asString()) && blockerId < 0) {
        blockerId = inc.get("incidentId").asLong();
      }
    }
    assertTrue(found10hWarning, "Expected ArbZG §5(2) 10h rest WARNING incident");
    assertTrue(blockerId > 0, "Expected BLOCKER compliance incident");

    // REST_10H_COMPENSATION auto-created
    var rests = okJson(get("/api/v1/leaves/compensatory-rests").session(hrSession));
    boolean has10hComp = false;
    for (var r : rests) {
      if ("REST_10H_COMPENSATION".equals(r.get("restKind").asString())) {
        has10hComp = true;
      }
    }
    assertTrue(has10hComp, "Expected REST_10H_COMPENSATION compensatory rest obligation");

    // 4. F08.05 Manager cannot close BLOCKER (403) -> submitting without close sets ESCALATED_HR, HR signs off, AC15 history immutable
    mvc.perform(submit("/api/v1/compliance/incidents/" + blockerId + "/justify", manager, Map.of(
      "justificationNotes", "Khai báo bù lịch tháng 11",
      "outcome", "RESOLVED_JUSTIFIED",
      "closeIncident", true
    ))).andExpect(status().isForbidden());

    mvc.perform(submit("/api/v1/compliance/incidents/" + blockerId + "/justify", manager, Map.of(
      "justificationNotes", "Khai báo bù lịch tháng 11",
      "outcome", "RESOLVED_JUSTIFIED",
      "closeIncident", false
    ))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ESCALATED_HR"));

    mvc.perform(submit("/api/v1/compliance/incidents/" + blockerId + "/signoff", hrSession, Map.of(
      "approve", true,
      "notes", "HR đã xác nhận lịch bù ArbZG §11",
      "outcome", "RESOLVED_JUSTIFIED"
    ))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED_JUSTIFIED"));

    mvc.perform(get("/api/v1/compliance/incidents/" + blockerId + "/history").session(hrSession))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(2)));

    // 5. F08.06 CSV export
    var csvRes = mvc.perform(
      get("/api/v1/compliance/export")
        .param("branchId", stuttgart.id)
        .param("fromDate", "2026-10-01")
        .param("toDate", "2026-10-31")
        .session(hrSession)
    ).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertTrue(csvRes.contains("WorkDate;Branch;EmployeeCode") && csvRes.contains("RESOLVED_JUSTIFIED"));
  }

  @Test
  void f03GapsOpenShiftClaimApprovalRecurringAndPublishedRevisionAudit() throws Exception {
    var manager = login("manager@atelier.local");
    var empSession = login("employee@atelier.local");
    var kitchenSession = login("kitchen@atelier.local");
    var stuttgart = demoBranch("STR-01");

    var tmpl = okJson(submit("/api/v1/scheduling/templates", manager, Map.of(
      "branchId", stuttgart.id,
      "templateCode", "OPEN-F03",
      "templateName", "Ca Tối Phục Vụ",
      "localStartTime", "17:00:00",
      "localEndTime", "22:00:00",
      "endsNextDay", false,
      "defaultBreakMinutes", 0,
      "requiredHeadcount", 2
    )));
    long tmplId = tmpl.get("templateId").asLong();

    LocalDate mon = LocalDate.now(ZoneId.of("Europe/Berlin"))
      .with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY)).plusWeeks(2);
    var rec = okJson(submit("/api/v1/scheduling/shifts/recurring", manager, Map.of(
      "branchId", stuttgart.id,
      "templateId", tmplId,
      "startDate", mon.toString(),
      "endDate", mon.plusDays(2).toString(),
      "daysOfWeek", List.of(1, 3),
      "headcount", 1
    )));
    assertEquals(2, rec.size());
    long openShiftId = rec.get(0).get("shiftId").asLong();
    assertEquals("OPEN", rec.get(0).get("status").asString());

    var claim1 = okJson(submit("/api/v1/scheduling/open-shifts/" + openShiftId + "/claim", empSession, Map.of(
      "note", "Em xin nhận ca"
    )));
    var claim2 = okJson(submit("/api/v1/scheduling/open-shifts/" + openShiftId + "/claim", kitchenSession, Map.of(
      "note", "Ứng tuyển cùng ca"
    )));

    mvc.perform(submit("/api/v1/scheduling/claim-requests/" + claim1.get("claimId").asLong() + "/approve", manager, Map.of(
      "reason", "Ưu tiên vị trí"
    ))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));

    // Competing claim is auto-rejected
    var claimsAfter = okJson(get("/api/v1/scheduling/claim-requests").param("branchId", stuttgart.id).session(manager));
    for (var c : claimsAfter) {
      if (c.get("claimId").asLong() == claim2.get("claimId").asLong()) {
        assertEquals("REJECTED", c.get("status").asString());
      }
    }

    // Editing PUBLISHED shift requires changeReason >= 5 chars and logs ShiftRevision
    String nextStart = mon.atTime(18, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toString();
    String nextEnd = mon.atTime(22, 30).atZone(ZoneId.of("Europe/Berlin")).toInstant().toString();
    mvc.perform(
      put("/api/v1/scheduling/shifts/" + openShiftId)
        .session(manager)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of("start", nextStart, "end", nextEnd, "breakMinutes", 0, "changeReason", "ngan")))
    ).andExpect(status().isBadRequest());

    mvc.perform(
      put("/api/v1/scheduling/shifts/" + openShiftId)
        .session(manager)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of("start", nextStart, "end", nextEnd, "breakMinutes", 0, "changeReason", "Khách đặt bàn đông buổi tối")))
    ).andExpect(status().isOk()).andExpect(jsonPath("$.lastChangeReason").value("Khách đặt bàn đông buổi tối"));

    mvc.perform(get("/api/v1/scheduling/revisions").param("branchId", stuttgart.id).session(manager))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(2)));
  }

  @Test
  void f04GapsIdempotencyOfflineSyncDriftAndMissingCheckoutDetection() throws Exception {
    var manager = login("manager@atelier.local");
    var kitchenSession = login("kitchen@atelier.local");
    var stuttgart = demoBranch("STR-01");
    long kitchenId = db.all(EmployeeEntity.class).stream()
      .filter(e -> "kitchen@atelier.local".equals(e.email)).findFirst().orElseThrow().employeeId;

    String reqId = "ac09-checkin-" + UUID.randomUUID();
    Instant checkInOfflineTime = Instant.now().minus(java.time.Duration.ofMinutes(25));
    var first = okJson(submit("/api/v1/attendance/check-in", kitchenSession, Map.of(
      "clientRequestId", reqId,
      "isOfflineSync", true,
      "clientEventTimeUtc", checkInOfflineTime.toString()
    )));
    var replay = okJson(submit("/api/v1/attendance/check-in", kitchenSession, Map.of(
      "clientRequestId", reqId,
      "isOfflineSync", true,
      "clientEventTimeUtc", checkInOfflineTime.toString()
    )));
    assertEquals(first.get("timesheetId").asLong(), replay.get("timesheetId").asLong());

    Instant drifted = Instant.now().minus(java.time.Duration.ofMinutes(15));
    mvc.perform(submit("/api/v1/attendance/check-out", kitchenSession, Map.of(
      "clientRequestId", "ac09-checkout-" + UUID.randomUUID(),
      "isOfflineSync", true,
      "clientEventTimeUtc", drifted.toString()
    ))).andExpect(status().isOk());

    // Create open timesheet overdue >4h for MISSING_CHECK_OUT scanner (AC08)
    var stale = new AttendanceTimesheetEntity();
    stale.employeeId = kitchenId;
    stale.branchId = stuttgart.id;
    stale.workDate = LocalDate.now(ZoneId.of("Europe/Berlin")).minusDays(2);
    stale.plannedStartUtc = Instant.now().minus(java.time.Duration.ofHours(54));
    stale.plannedEndUtc = Instant.now().minus(java.time.Duration.ofHours(46));
    stale.actualStartUtc = Instant.now().minus(java.time.Duration.ofHours(54));
    stale.actualEndUtc = null;
    stale.workedMinutes = 0;
    stale.status = "OPEN";
    db.save(stale);
    db.flush();

    mvc.perform(
      post("/api/v1/attendance/scan-missing-checkouts")
        .param("branchId", stuttgart.id)
        .session(manager)
        .with(csrf())
    ).andExpect(status().isOk())
      .andExpect(jsonPath("$.flaggedCount").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

    // AC08: actualEndUtc must NOT be auto-filled
    var reloaded = db.all(AttendanceTimesheetEntity.class).stream()
      .filter(t -> t.timesheetId.equals(stale.timesheetId)).findFirst().orElseThrow();
    assertNull(reloaded.actualEndUtc);
  }

  @Test
  void f06GapsHalfDayLeaveAndTwoStepCancelRefund() throws Exception {
    var hrSession = hr();
    var manager = login("manager@atelier.local");
    var empSession = login("employee@atelier.local");
    var emp = demoEmployee();

    mvc.perform(submit("/api/v1/leaves/balances", hrSession, Map.of(
      "employeeId", emp.employeeId,
      "year", 2026,
      "entitledDays", 20,
      "carriedDays", 0
    ))).andExpect(status().isOk());

    var annualType = db.all(LeaveTypeEntity.class).stream()
      .filter(t -> "ANNUAL".equals(t.leaveCode)).findFirst().orElseThrow();

    var created = okJson(submit("/api/v1/leaves/requests", empSession, Map.of(
      "leaveTypeId", annualType.leaveTypeId,
      "startDate", "2026-07-08",
      "endDate", "2026-07-08",
      "dayFraction", "HALF_DAY_AM",
      "reason", "Đi khám sáng"
    )));
    long reqId = created.get("leaveRequestId").asLong();
    assertEquals(0.5, created.get("requestedDays").asDouble(), 0.01);

    mvc.perform(submit("/api/v1/leaves/requests/" + reqId + "/approve", manager, Map.of("notes", "OK")))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("APPROVED"));

    // Step 1: employee initiates cancel on APPROVED -> CANCEL_REQUESTED
    mvc.perform(submit("/api/v1/leaves/requests/" + reqId + "/cancel", empSession, Map.of("reason", "Thay đổi kế hoạch")))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("CANCEL_REQUESTED"));

    // SoD: employee cannot approve their own cancellation
    mvc.perform(submit("/api/v1/leaves/requests/" + reqId + "/cancel/approve", empSession, Map.of("reason", "Self")))
      .andExpect(status().isForbidden());

    // Step 2: manager approves cancel -> CANCELLED and balance refunded to 20.0
    mvc.perform(submit("/api/v1/leaves/requests/" + reqId + "/cancel/approve", manager, Map.of("reason", "Đồng ý hoàn phép")))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("CANCELLED"));

    mvc.perform(get("/api/v1/leaves/balances").param("employeeId", emp.employeeId.toString()).param("year", "2026").session(hrSession))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$[0].remainingDays").value(20.0));
  }

  @Test
  void f07GapsPolicyVersioningAndStrictWorkLocationHolidayState() throws Exception {
    var adminSession = admin();
    var hrSession = hr();
    var stuttgart = demoBranch("STR-01");
    var emp = demoEmployee();

    // Create WorkLocation in Bavaria (BY) inside Stuttgart (BW) branch
    var loc = okJson(submit("/api/v1/org/locations", adminSession, Map.of(
      "branchId", stuttgart.id,
      "name", "Bayern Popup Event",
      "address", "Marienplatz 1, München",
      "stateCode", "BY",
      "timezone", "Europe/Berlin",
      "active", true,
      "version", 0
    )));
    String byLocId = loc.get("id").asString();

    var holiday = new PublicHolidayEntity();
    holiday.stateCode = "BY";
    holiday.holidayDate = LocalDate.of(2026, 8, 15);
    holiday.holidayCode = "MARIA_HIMMELFAHRT";
    holiday.holidayNameDe = "Mariä Himmelfahrt (BY)";
    holiday.isStatutory = true;
    holiday.verificationStatus = "VERIFIED";
    db.save(holiday);
    db.flush();

    // Policy versioning vN & vN+1
    var pol1 = okJson(submit("/api/v1/allowances/policies", hrSession, Map.of(
      "legalEntityId", stuttgart.legalEntityId,
      "policyCode", "SFN_CUSTOM_BY",
      "validFrom", "2026-01-01",
      "stackingMode", "PRIORITY_MAX",
      "referenceDocument", "DEHOGA BY",
      "rates", List.of(
        Map.of("allowanceCode", "HOLIDAY", "paymentPercent", 125, "stackingGroup", "SUNDAY_HOLIDAY", "stackingBehavior", "MAX_PRIORITY"),
        Map.of("allowanceCode", "NIGHT", "paymentPercent", 25, "stackingGroup", "NIGHT", "stackingBehavior", "STACKABLE")
      )
    )));
    int v1 = pol1.get("versionNumber").asInt();

    mvc.perform(submit("/api/v1/allowances/policies", hrSession, Map.of(
      "legalEntityId", stuttgart.legalEntityId,
      "policyCode", "SFN_CUSTOM_BY",
      "validFrom", "2026-06-01",
      "stackingMode", "PRIORITY_MAX",
      "referenceDocument", "DEHOGA BY v2",
      "rates", List.of(
        Map.of("allowanceCode", "HOLIDAY", "paymentPercent", 125, "stackingGroup", "SUNDAY_HOLIDAY", "stackingBehavior", "MAX_PRIORITY"),
        Map.of("allowanceCode", "NIGHT", "paymentPercent", 25, "stackingGroup", "NIGHT", "stackingBehavior", "STACKABLE")
      )
    ))).andExpect(status().isOk()).andExpect(jsonPath("$.versionNumber").value(v1 + 1));

    var ts = new AttendanceTimesheetEntity();
    ts.employeeId = emp.employeeId;
    ts.branchId = stuttgart.id;
    ts.workLocationId = byLocId;
    ts.workDate = LocalDate.of(2026, 8, 15);
    ts.actualStartUtc = Instant.parse("2026-08-15T10:00:00Z");
    ts.actualEndUtc = Instant.parse("2026-08-15T12:00:00Z");
    ts.actualBreakMinutes = 0;
    ts.workedMinutes = 120;
    ts.status = "APPROVED";
    db.save(ts);
    db.flush();

    mvc.perform(submit("/api/v1/allowances/calculate/" + ts.timesheetId, hrSession, Map.of()))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.totalPaidAmountEur").value(org.hamcrest.Matchers.greaterThan(0.0)));
  }

  @Test
  void f04EmployeePwaFaceBiometricsGpsGeofenceAndDsgvoWorkflow() throws Exception {
    var adminSession = admin();
    var hrSession = hr();
    var manager = login("manager@atelier.local");
    var empSession = login("employee@atelier.local");
    var kitchenSession = login("kitchen@atelier.local");
    var stuttgart = demoBranch("STR-01");
    var emp = demoEmployee();

    List<Double> enrolledVec = new ArrayList<>();
    for (int i = 0; i < 128; i++) enrolledVec.add(i == 0 ? 1.0 : 0.0);
    List<Double> mismatchVec = new ArrayList<>();
    for (int i = 0; i < 128; i++) mismatchVec.add(i == 1 ? 1.0 : 0.0);

    // 1. DSGVO Art. 9: enrolling without consent is rejected (409)
    mvc.perform(submit("/api/v1/attendance/biometrics/enroll", empSession, Map.of(
      "samples", List.of(enrolledVec),
      "livenessVerified", true
    ))).andExpect(status().isConflict());

    // Grant DSGVO consent
    mvc.perform(submit("/api/v1/attendance/biometrics/consent", empSession, Map.of(
      "granted", true,
      "consentVersion", "DSGVO_ART9_2026_V1"
    ))).andExpect(status().isOk())
      .andExpect(jsonPath("$.consentGranted").value(true));

    // Liveness=false rejected (400)
    mvc.perform(submit("/api/v1/attendance/biometrics/enroll", empSession, Map.of(
      "samples", List.of(enrolledVec),
      "livenessVerified", false
    ))).andExpect(status().isBadRequest());

    // Valid enrollment -> PENDING_APPROVAL
    mvc.perform(submit("/api/v1/attendance/biometrics/enroll", empSession, Map.of(
      "samples", List.of(enrolledVec, enrolledVec, enrolledVec),
      "livenessVerified", true
    ))).andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
      .andExpect(jsonPath("$.sampleCount").value(3));

    // Review list must NOT leak raw vector
    String reviewListJson = mvc.perform(get("/api/v1/attendance/biometrics/profiles")
        .param("branchId", stuttgart.id).session(manager))
      .andExpect(status().isOk())
      .andReturn().getResponse().getContentAsString();
    assertFalse(reviewListJson.contains("embeddingJson"));

    // HR approves employee face profile
    mvc.perform(submit("/api/v1/attendance/biometrics/profiles/" + emp.employeeId + "/approve", hrSession, Map.of(
      "notes", "Xác nhận CCCD hợp lệ"
    ))).andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("ACTIVE"));

    // Status endpoint exposes geofenceTarget & ACTIVE face status
    mvc.perform(get("/api/v1/attendance/status").session(empSession))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.faceProfileStatus").value("ACTIVE"))
      .andExpect(jsonPath("$.geofenceTarget.radiusMeters").value(150))
      .andExpect(jsonPath("$.geofenceTarget.latitude").value(48.7784));

    // 2. Check-in with matching face + liveness + GPS inside 150m Stuttgart target
    var checkedIn = okJson(submit("/api/v1/attendance/check-in", empSession, Map.ofEntries(
      Map.entry("source", "PWA_MOBILE"),
      Map.entry("clientRequestId", "pwa-in-" + UUID.randomUUID()),
      Map.entry("latitude", 48.7785),
      Map.entry("longitude", 9.1801),
      Map.entry("accuracyMeters", 12.0),
      Map.entry("faceEmbedding", enrolledVec),
      Map.entry("livenessVerified", true)
    )));
    assertEquals("IN_RANGE", checkedIn.get("checkinGeofenceStatus").asString());
    assertEquals("MATCHED", checkedIn.get("checkinFaceStatus").asString());
    assertTrue(checkedIn.get("checkinFaceScore").asDouble() >= 0.9);
    assertTrue(checkedIn.get("checkinDistanceMeters").asDouble() < 50.0);

    // 3. Check-out with MISMATCH face & OUT_OF_RANGE GPS under WARN_ONLY -> still records checkout + flags exceptions
    var checkedOut = okJson(submit("/api/v1/attendance/check-out", empSession, Map.ofEntries(
      Map.entry("source", "PWA_MOBILE"),
      Map.entry("clientRequestId", "pwa-out-" + UUID.randomUUID()),
      Map.entry("latitude", 48.8500),
      Map.entry("longitude", 9.2500),
      Map.entry("accuracyMeters", 15.0),
      Map.entry("faceEmbedding", mismatchVec),
      Map.entry("livenessVerified", true)
    )));
    assertEquals("OUT_OF_RANGE", checkedOut.get("checkoutGeofenceStatus").asString());
    assertEquals("MISMATCH", checkedOut.get("checkoutFaceStatus").asString());
    assertTrue(checkedOut.get("hasException").asBoolean());

    // 4. Switch Stuttgart geofence mode to STRICT -> out-of-range kitchen check-in blocked with 403
    mvc.perform(
      put("/api/v1/org/branches/" + stuttgart.id)
        .session(adminSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.ofEntries(
          Map.entry("code", stuttgart.code),
          Map.entry("name", stuttgart.name),
          Map.entry("legalEntityId", stuttgart.legalEntityId),
          Map.entry("city", stuttgart.city),
          Map.entry("address", stuttgart.address),
          Map.entry("stateCode", stuttgart.stateCode),
          Map.entry("timezone", stuttgart.timezone),
          Map.entry("active", true),
          Map.entry("version", stuttgart.version),
          Map.entry("latitude", 48.7784),
          Map.entry("longitude", 9.1800),
          Map.entry("geofenceRadiusMeters", 100),
          Map.entry("geofenceMode", "STRICT")
        )))
    ).andExpect(status().isOk());

    mvc.perform(submit("/api/v1/attendance/check-in", kitchenSession, Map.of(
      "source", "PWA_MOBILE",
      "clientRequestId", "pwa-strict-" + UUID.randomUUID(),
      "latitude", 49.5000,
      "longitude", 9.5000,
      "accuracyMeters", 10.0
    ))).andExpect(status().isForbidden());

    // 5. Revoke consent (DSGVO Art. 17) clears embedding & sets REVOKED
    mvc.perform(delete("/api/v1/attendance/biometrics/me").session(empSession).with(csrf()))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("REVOKED"))
      .andExpect(jsonPath("$.consentGranted").value(false));
  }

  @Test
  void changePasswordValidationAndResetDefaultPasswordWork() throws Exception {
    MockHttpSession adminSession = admin();
    UserAccount kitchen = db.byEmail("kitchen@atelier.local");

    // 1. Admin resets user's password directly to default Password123@
    mvc.perform(
      post("/api/v1/iam/users/" + kitchen.id + "/reset-default-password")
        .session(adminSession)
        .with(csrf())
    )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.defaultPassword").value("Password123@"))
      .andExpect(jsonPath("$.email").value("kitchen@atelier.local"));

    // 2. User logs in with default Password123@
    var loginRes = mvc.perform(
      post("/api/v1/auth/login")
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of("email", "kitchen@atelier.local", "password", "Password123@")))
    ).andExpect(status().isOk()).andReturn();
    MockHttpSession userSession = (MockHttpSession) loginRes.getRequest().getSession(false);
    assertNotNull(userSession);

    // 3. Wrong current password cleanly returns 400 (not 500 UnexpectedRollbackException)
    mvc.perform(
      submit("/api/v1/auth/change-password", userSession, Map.of(
        "currentPassword", "WrongPass!2026",
        "newPassword", "NewSecurePass!2026"
      ))
    )
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.message").value("Aktuelles Passwort ist nicht korrekt."));

    // 4. Same new password cleanly returns 400
    mvc.perform(
      submit("/api/v1/auth/change-password", userSession, Map.of(
        "currentPassword", "Password123@",
        "newPassword", "Password123@"
      ))
    )
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.message").value("Das neue Passwort muss sich vom bisherigen Passwort unterscheiden."));

    // 5. Valid password change succeeds and authenticates with new password
    mvc.perform(
      submit("/api/v1/auth/change-password", userSession, Map.of(
        "currentPassword", "Password123@",
        "newPassword", "UpdatedPass!2026"
      ))
    )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.ok").value(true));

    mvc.perform(
      post("/api/v1/auth/login")
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of("email", "kitchen@atelier.local", "password", "UpdatedPass!2026")))
    ).andExpect(status().isOk());
  }

  @Test
  void deleteContractRemovesContractAndAssociatedWages() throws Exception {
    MockHttpSession hrSession = hr();
    MockHttpSession kitchenSession = login("kitchen@atelier.local");

    var listRes = okJson(get("/api/v1/workforce/employees").session(hrSession));
    assertTrue(listRes.isArray() && listRes.size() > 0);
    long employeeId = listRes.get(0).get("employeeId").asLong();

    var detailBefore = okJson(get("/api/v1/workforce/employees/" + employeeId).session(hrSession));
    assertTrue(detailBefore.get("contracts").size() > 0);
    long contractId = detailBefore.get("contracts").get(0).get("contractId").asLong();

    // Non-HR employee cannot delete a contract
    mvc.perform(delete("/api/v1/workforce/contracts/" + contractId).session(kitchenSession).with(csrf()))
      .andExpect(status().isForbidden());

    // HR deletes contract -> removes contract + its wage rates cleanly
    mvc.perform(delete("/api/v1/workforce/contracts/" + contractId).session(hrSession).with(csrf()))
      .andExpect(status().isOk());

    var detailAfter = okJson(get("/api/v1/workforce/employees/" + employeeId).session(hrSession));
    for (var c : detailAfter.get("contracts")) {
      assertNotEquals(contractId, c.get("contractId").asLong());
    }
    for (var w : detailAfter.get("wageRates")) {
      assertNotEquals(contractId, w.get("contractId").asLong());
    }

    // Missing contract returns 404
    mvc.perform(delete("/api/v1/workforce/contracts/999999").session(hrSession).with(csrf()))
      .andExpect(status().isNotFound());
  }
}
