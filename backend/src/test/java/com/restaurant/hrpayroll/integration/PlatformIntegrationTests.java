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

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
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
    LocalDate futureMuSchDay = LocalDate.now(ZoneId.of("Europe/Berlin")).plusDays(3);
    mvc.perform(submit("/api/v1/workforce/employees/" + pregnantEmpId + "/restrictions", hrSession, Map.of(
      "restrictionType", "MATERNITY_PROTECTION", "validFrom", futureMuSchDay.minusDays(5).toString(),
      "allowNightShift", false, "allowSunday", false, "schedulingRuleSummary", "MuSchG §5"
    ))).andExpect(status().isOk());
    // Ending at 20:30 Berlin violates MuSchG night work ban (>= 20:00)
    Instant muSchStart = futureMuSchDay.atTime(13, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    Instant muSchEnd = futureMuSchDay.atTime(20, 30).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    mvc.perform(submit("/api/v1/scheduling/shifts", manager, Map.of(
      "branchId", branch.id, "employeeId", pregnantEmpId,
      "start", muSchStart.toString(), "end", muSchEnd.toString(), "breakMinutes", 30
    ))).andExpect(status().isBadRequest());

    // Back-to-back shifts with 0m gap violate ArbZG §5 11h rest period
    long empId = demoEmployee().employeeId;
    LocalDate restDay = futureMuSchDay.plusDays(2);
    Instant firstStart = restDay.atTime(8, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    Instant firstEnd = restDay.atTime(12, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    Instant secondEnd = restDay.atTime(16, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    okJson(submit("/api/v1/scheduling/shifts", manager, Map.of(
      "branchId", branch.id, "employeeId", empId,
      "start", firstStart.toString(), "end", firstEnd.toString(), "breakMinutes", 0
    )));
    mvc.perform(submit("/api/v1/scheduling/shifts", manager, Map.of(
      "branchId", branch.id, "employeeId", empId,
      "start", firstEnd.toString(), "end", secondEnd.toString(), "breakMinutes", 0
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

    // WorkLocations inherited branch geofence (100m, STRICT) cleanly
    mvc.perform(get("/api/v1/attendance/status").session(empSession))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.geofenceTarget.radiusMeters").value(100))
      .andExpect(jsonPath("$.geofenceTarget.mode").value("STRICT"));

    // Explicit syncLocationsGeofence=true syncs even drifted WorkLocations to 500m STRICT, then 100m STRICT
    stuttgart = db.get(Branch.class, stuttgart.id);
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
          Map.entry("geofenceRadiusMeters", 500),
          Map.entry("geofenceMode", "STRICT"),
          Map.entry("syncLocationsGeofence", true)
        )))
    ).andExpect(status().isOk());
    mvc.perform(get("/api/v1/attendance/status").session(empSession))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.geofenceTarget.radiusMeters").value(500))
      .andExpect(jsonPath("$.geofenceTarget.mode").value("STRICT"));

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

  @Test
  void wageRateRevisionConflictUpdateAndDeleteWorkWithClearErrors() throws Exception {
    MockHttpSession hrSession = hr();
    MockHttpSession kitchenSession = login("kitchen@atelier.local");

    var listRes = okJson(get("/api/v1/workforce/employees").session(hrSession));
    assertTrue(listRes.isArray() && listRes.size() > 0);
    long employeeId = listRes.get(0).get("employeeId").asLong();

    var detailBefore = okJson(get("/api/v1/workforce/employees/" + employeeId).session(hrSession));
    long contractId = detailBefore.get("contracts").get(0).get("contractId").asLong();
    assertTrue(detailBefore.get("wageRates").size() > 0);
    var firstWage = detailBefore.get("wageRates").get(0);
    long existingWageId = firstWage.get("wageRateId").asLong();
    String existingFrom = firstWage.get("validFrom").asString();

    // 1. Overlapping/same validFrom returns 409 Conflict with explicit Vietnamese guidance
    mvc.perform(
      submit("/api/v1/workforce/contracts/" + contractId + "/wages", hrSession, Map.of(
        "validFrom", existingFrom,
        "grossHourlyEur", 20.00,
        "currencyCode", "EUR"
      ))
    )
      .andExpect(status().isConflict())
      .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Đã có mức lương hiệu lực từ ngày")));

    // 2. Add valid future wage rate starting later than existingFrom
    String futureFrom = LocalDate.parse(existingFrom).plusDays(30).toString();
    if (LocalDate.now(ZoneId.of("Europe/Berlin")).plusDays(30).isAfter(LocalDate.parse(existingFrom))) {
      futureFrom = LocalDate.now(ZoneId.of("Europe/Berlin")).plusDays(30).toString();
    }
    mvc.perform(
      submit("/api/v1/workforce/contracts/" + contractId + "/wages", hrSession, Map.of(
        "validFrom", futureFrom,
        "grossHourlyEur", 18.50,
        "currencyCode", "EUR"
      ))
    ).andExpect(status().isOk());

    var detailMid = okJson(get("/api/v1/workforce/employees/" + employeeId).session(hrSession));
    long createdWageId = -1L;
    for (var w : detailMid.get("wageRates")) {
      if (futureFrom.equals(w.get("validFrom").asString())) {
        createdWageId = w.get("wageRateId").asLong();
      }
    }
    assertTrue(createdWageId > 0);

    // 3. Employee without workforce.write cannot edit or delete wage rates
    mvc.perform(
      put("/api/v1/workforce/wages/" + createdWageId)
        .session(kitchenSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of("validFrom", futureFrom, "grossHourlyEur", 19.00, "currencyCode", "EUR")))
    ).andExpect(status().isForbidden());
    mvc.perform(delete("/api/v1/workforce/wages/" + createdWageId).session(kitchenSession).with(csrf()))
      .andExpect(status().isForbidden());

    // 4. Below minimum wage on update fails cleanly with 400
    mvc.perform(
      put("/api/v1/workforce/wages/" + createdWageId)
        .session(hrSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of("validFrom", futureFrom, "grossHourlyEur", 12.00, "currencyCode", "EUR")))
    )
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Lương giờ tối thiểu")));

    // 5. Overlapping date range against existingWageId fails with 409
    mvc.perform(
      put("/api/v1/workforce/wages/" + createdWageId)
        .session(hrSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of("validFrom", existingFrom, "grossHourlyEur", 19.00, "currencyCode", "EUR")))
    )
      .andExpect(status().isConflict())
      .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("bị chồng chéo")));

    // 6. Valid update succeeds
    mvc.perform(
      put("/api/v1/workforce/wages/" + createdWageId)
        .session(hrSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of("validFrom", futureFrom, "grossHourlyEur", 20.00, "currencyCode", "EUR")))
    ).andExpect(status().isOk());

    var detailUpdated = okJson(get("/api/v1/workforce/employees/" + employeeId).session(hrSession));
    boolean foundUpdated = false;
    for (var w : detailUpdated.get("wageRates")) {
      if (w.get("wageRateId").asLong() == createdWageId) {
        assertEquals(20.0, w.get("grossHourlyEur").asDouble(), 0.001);
        foundUpdated = true;
      }
    }
    assertTrue(foundUpdated);

    // 7. Delete created wage rate removes it cleanly without deleting other existing rates
    mvc.perform(delete("/api/v1/workforce/wages/" + createdWageId).session(hrSession).with(csrf()))
      .andExpect(status().isOk());

    var detailAfterDelete = okJson(get("/api/v1/workforce/employees/" + employeeId).session(hrSession));
    boolean stillExists = false;
    boolean oldStillExists = false;
    for (var w : detailAfterDelete.get("wageRates")) {
      if (w.get("wageRateId").asLong() == createdWageId) stillExists = true;
      if (w.get("wageRateId").asLong() == existingWageId) oldStillExists = true;
    }
    assertFalse(stillExists);
    assertTrue(oldStillExists);
  }

  @Test
  void optionalDevicePasskeyOptInEnrollAndAttendanceClockInWorkEndToEnd() throws Exception {
    MockHttpSession empSession = login("employee@atelier.local");

    // 1. Disabled by default; trying to obtain registration/assertion options before consent fails cleanly with 409 (no 500!)
    mvc.perform(get("/api/v1/attendance/biometrics/passkey/status").session(empSession))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.optInConsentGranted").value(false))
      .andExpect(jsonPath("$.credentialCount").value(0));

    mvc.perform(
      post("/api/v1/attendance/biometrics/passkey/register/options")
        .session(empSession)
        .with(csrf())
        .header("X-Forwarded-Origin", "https://atelier-test.trycloudflare.com")
    ).andExpect(status().isConflict());

    // 2. IP literal origin rejected with 400 (WebAuthn spec prohibits IP rpId)
    mvc.perform(
      submit("/api/v1/attendance/biometrics/passkey/consent", empSession, Map.of("granted", true))
    )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.optInConsentGranted").value(true));

    mvc.perform(
      post("/api/v1/attendance/biometrics/passkey/register/options")
        .session(empSession)
        .with(csrf())
        .header("X-Forwarded-Origin", "http://127.0.0.1:5173")
    ).andExpect(status().isBadRequest());

    // 3. Request registration options for valid HTTPS domain
    String origin = "https://atelier-test.trycloudflare.com";
    var regOptsResult = mvc.perform(
      post("/api/v1/attendance/biometrics/passkey/register/options")
        .session(empSession)
        .with(csrf())
        .header("X-Forwarded-Origin", origin)
    ).andExpect(status().isOk()).andReturn();
    var regOpts = json.readTree(regOptsResult.getResponse().getContentAsString());
    String regChallengeId = regOpts.get("challengeId").asString();
    String regChallenge = regOpts.get("challenge").asString();
    String rpId = regOpts.get("rpId").asString();
    assertEquals("atelier-test.trycloudflare.com", rpId);

    // Generate real EC P-256 key pair (ES256 / Face ID platform authenticator)
    KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
    kpg.initialize(new ECGenParameterSpec("secp256r1"));
    KeyPair kp = kpg.generateKeyPair();
    ECPublicKey ecPub = (ECPublicKey) kp.getPublic();
    byte[] credIdBytes = new byte[16];
    new SecureRandom().nextBytes(credIdBytes);
    String credIdB64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(credIdBytes);

    byte[] regClientDataBytes = json.writeValueAsBytes(Map.of(
      "type", "webauthn.create",
      "challenge", regChallenge,
      "origin", origin
    ));
    String regClientDataB64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(regClientDataBytes);
    byte[] attestationBytes = buildTestAttestationObject(rpId, credIdBytes, ecPub, (byte) 0x45, 1L);
    String attestationB64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(attestationBytes);
    String spkiB64 = Base64.getEncoder().encodeToString(ecPub.getEncoded());

    // Register verified credential
    mvc.perform(
      submit("/api/v1/attendance/biometrics/passkey/register/verify", empSession, Map.of(
        "challengeId", regChallengeId,
        "credentialId", credIdB64Url,
        "clientDataJson", regClientDataB64Url,
        "attestationObject", attestationB64Url,
        "publicKeySpkiBase64", spkiB64,
        "publicKeyAlgorithm", -7,
        "deviceLabel", "iPhone 16 Pro · Face ID",
        "transports", List.of("internal")
      ))
        .header("X-Forwarded-Origin", origin)
    )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.credentialCount").value(1))
      .andExpect(jsonPath("$.activeCredentials[0].deviceLabel").value("iPhone 16 Pro · Face ID"));

    // Replaying used registration challenge must fail with 409 Conflict
    mvc.perform(
      submit("/api/v1/attendance/biometrics/passkey/register/verify", empSession, Map.of(
        "challengeId", regChallengeId,
        "credentialId", credIdB64Url,
        "clientDataJson", regClientDataB64Url,
        "attestationObject", attestationB64Url
      ))
    ).andExpect(status().isConflict());

    // 4. Negative check-in test: UV=false (flags 0x01) must be rejected with 403 Forbidden
    var badAssertOpts = okJson(
      post("/api/v1/attendance/biometrics/passkey/assert/options")
        .session(empSession)
        .with(csrf())
        .header("X-Forwarded-Origin", origin)
    );
    byte[] badClientData = json.writeValueAsBytes(Map.of(
      "type", "webauthn.get",
      "challenge", badAssertOpts.get("challenge").asString(),
      "origin", origin
    ));
    byte[] badAuthData = buildTestAssertionAuthData(rpId, (byte) 0x01, 2L);
    byte[] badSig = signEs256(kp.getPrivate(), badAuthData, badClientData);
    mvc.perform(
      submit("/api/v1/attendance/check-in", empSession, Map.of(
        "source", "PWA_MOBILE",
        "clientRequestId", "pk-bad-" + UUID.randomUUID(),
        "passkeyVerification", Map.of(
          "challengeId", badAssertOpts.get("challengeId").asString(),
          "credentialId", credIdB64Url,
          "clientDataJson", Base64.getUrlEncoder().withoutPadding().encodeToString(badClientData),
          "authenticatorData", Base64.getUrlEncoder().withoutPadding().encodeToString(badAuthData),
          "signature", Base64.getUrlEncoder().withoutPadding().encodeToString(badSig)
        )
      ))
    ).andExpect(status().isForbidden());

    // 5. Valid Face ID assertion clock-in succeeds with PASSKEY_VERIFIED
    var assertOpts = okJson(
      post("/api/v1/attendance/biometrics/passkey/assert/options")
        .session(empSession)
        .with(csrf())
        .header("X-Forwarded-Origin", origin)
    );
    byte[] assertClientData = json.writeValueAsBytes(Map.of(
      "type", "webauthn.get",
      "challenge", assertOpts.get("challenge").asString(),
      "origin", origin
    ));
    byte[] assertAuthData = buildTestAssertionAuthData(rpId, (byte) 0x05, 3L);
    byte[] assertSig = signEs256(kp.getPrivate(), assertAuthData, assertClientData);
    mvc.perform(
      submit("/api/v1/attendance/check-in", empSession, Map.of(
        "source", "PWA_MOBILE",
        "clientRequestId", "pk-ok-" + UUID.randomUUID(),
        "latitude", 48.7784,
        "longitude", 9.1800,
        "accuracyMeters", 12.0,
        "passkeyVerification", Map.of(
          "challengeId", assertOpts.get("challengeId").asString(),
          "credentialId", credIdB64Url,
          "clientDataJson", Base64.getUrlEncoder().withoutPadding().encodeToString(assertClientData),
          "authenticatorData", Base64.getUrlEncoder().withoutPadding().encodeToString(assertAuthData),
          "signature", Base64.getUrlEncoder().withoutPadding().encodeToString(assertSig)
        )
      ))
    )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.checkinFaceStatus").value("PASSKEY_VERIFIED"))
      .andExpect(jsonPath("$.checkinFaceScore").value(1.0))
      .andExpect(jsonPath("$.checkinLivenessVerified").value(true));

    // 6. Disabling & erasing passkeys deletes credentials & resets consent
    mvc.perform(delete("/api/v1/attendance/biometrics/passkey").session(empSession).with(csrf()))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.optInConsentGranted").value(false))
      .andExpect(jsonPath("$.credentialCount").value(0));
  }

  private static byte[] signEs256(PrivateKey priv, byte[] authData, byte[] clientData) throws Exception {
    byte[] hash = MessageDigest.getInstance("SHA-256").digest(clientData);
    Signature sig = Signature.getInstance("SHA256withECDSA");
    sig.initSign(priv);
    sig.update(authData);
    sig.update(hash);
    return sig.sign();
  }

  private static byte[] buildTestAssertionAuthData(String rpId, byte flags, long signCount) throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(MessageDigest.getInstance("SHA-256").digest(rpId.getBytes(StandardCharsets.UTF_8)));
    out.write(flags);
    out.write((int) ((signCount >> 24) & 0xFF));
    out.write((int) ((signCount >> 16) & 0xFF));
    out.write((int) ((signCount >> 8) & 0xFF));
    out.write((int) (signCount & 0xFF));
    return out.toByteArray();
  }

  private static byte[] buildTestAttestationObject(
    String rpId,
    byte[] credId,
    ECPublicKey pubKey,
    byte flags,
    long signCount
  ) throws Exception {
    ByteArrayOutputStream auth = new ByteArrayOutputStream();
    auth.write(buildTestAssertionAuthData(rpId, flags, signCount));
    auth.write(new byte[16]); // AAGUID
    auth.write((credId.length >> 8) & 0xFF);
    auth.write(credId.length & 0xFF);
    auth.write(credId);

    // COSE EC2 P-256 map: {1: 2, 3: -7, -1: 1, -2: x32, -3: y32}
    ByteArrayOutputStream cose = new ByteArrayOutputStream();
    cose.write(0xa5);
    cose.write(0x01); cose.write(0x02);
    cose.write(0x03); cose.write(0x26);
    cose.write(0x20); cose.write(0x01);
    cose.write(0x21); cose.write(0x58); cose.write(32); cose.write(fixed32Bytes(pubKey.getW().getAffineX()));
    cose.write(0x22); cose.write(0x58); cose.write(32); cose.write(fixed32Bytes(pubKey.getW().getAffineY()));
    auth.write(cose.toByteArray());
    byte[] authBytes = auth.toByteArray();

    ByteArrayOutputStream att = new ByteArrayOutputStream();
    att.write(0xa3);
    cborText(att, "fmt");
    cborText(att, "none");
    cborText(att, "attStmt");
    att.write(0xa0);
    cborText(att, "authData");
    att.write(0x58);
    att.write(authBytes.length);
    att.write(authBytes);
    return att.toByteArray();
  }

  private static void cborText(ByteArrayOutputStream out, String text) {
    byte[] b = text.getBytes(StandardCharsets.UTF_8);
    out.write(0x60 | b.length);
    out.writeBytes(b);
  }

  private static byte[] fixed32Bytes(BigInteger bi) {
    byte[] raw = bi.toByteArray();
    byte[] out = new byte[32];
    if (raw.length >= 32) {
      System.arraycopy(raw, raw.length - 32, out, 0, 32);
    } else {
      System.arraycopy(raw, 0, out, 32 - raw.length, raw.length);
    }
    return out;
  }

  @Test
  void mandatoryRestBreaksAreHardBlockedOnCreateUpdateTemplateAndPublish() throws Exception {
    MockHttpSession managerSession = login("manager@atelier.local");
    MockHttpSession hrSession = hr();
    var stuttgart = demoBranch("STR-01");
    long employeeId = -1;
    for (var empNode : okJson(get("/api/v1/workforce/employees").session(hrSession))) {
      if ("employee@atelier.local".equals(empNode.get("email").asString())) {
        employeeId = empNode.get("employeeId").asLong();
        break;
      }
    }
    assertTrue(employeeId > 0);

    LocalDate futureDay = LocalDate.now(ZoneId.of("Europe/Berlin"))
      .with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.TUESDAY)).plusWeeks(4);
    Instant start6h30 = futureDay.atTime(8, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    Instant end6h30 = futureDay.atTime(14, 30).atZone(ZoneId.of("Europe/Berlin")).toInstant();

    // 1. Shift > 6h (08:00-14:30) with 0m break must be blocked (both assigned and open)
    mvc.perform(submit("/api/v1/scheduling/shifts", managerSession, Map.of(
      "branchId", stuttgart.id,
      "employeeId", employeeId,
      "start", start6h30.toString(),
      "end", end6h30.toString(),
      "breakMinutes", 0
    ))).andExpect(status().isBadRequest());

    mvc.perform(submit("/api/v1/scheduling/shifts", managerSession, Map.of(
      "branchId", stuttgart.id,
      "start", start6h30.toString(),
      "end", end6h30.toString(),
      "breakMinutes", 0
    ))).andExpect(status().isBadRequest());

    // 2. Shift > 9h (08:00-18:00) with only 30m break (net 9h30m > 9h) must be blocked
    Instant end10h = futureDay.atTime(18, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    mvc.perform(submit("/api/v1/scheduling/shifts", managerSession, Map.of(
      "branchId", stuttgart.id,
      "employeeId", employeeId,
      "start", start6h30.toString(),
      "end", end10h.toString(),
      "breakMinutes", 30
    ))).andExpect(status().isBadRequest());

    // 3. Shift template > 6h with 0m break must be blocked
    mvc.perform(submit("/api/v1/scheduling/templates", managerSession, Map.of(
      "branchId", stuttgart.id,
      "templateCode", "BAD-BREAK",
      "templateName", "Ca dài thiếu nghỉ",
      "localStartTime", "08:00:00",
      "localEndTime", "15:00:00",
      "endsNextDay", false,
      "defaultBreakMinutes", 0,
      "requiredHeadcount", 1
    ))).andExpect(status().isBadRequest());

    // 4. Compliant 08:00-14:30 with 30m break succeeds, and editing it down to 0m fails cleanly with 400
    var created = okJson(submit("/api/v1/scheduling/shifts", managerSession, Map.of(
      "branchId", stuttgart.id,
      "employeeId", employeeId,
      "start", start6h30.toString(),
      "end", end6h30.toString(),
      "breakMinutes", 30
    )));
    long shiftId = created.get("shiftId").asLong();

    mvc.perform(
      put("/api/v1/scheduling/shifts/" + shiftId)
        .session(managerSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of("start", start6h30.toString(), "end", end6h30.toString(), "breakMinutes", 0)))
    ).andExpect(status().isBadRequest());
  }

  @Test
  void restrictionContractEmployeeTemplateAndSicknessCrudFlow() throws Exception {
    MockHttpSession hrSession = hr();
    MockHttpSession managerSession = login("manager@atelier.local");
    var stuttgart = demoBranch("STR-01");
    var stuttgartEntityId = stuttgart.legalEntityId;

    // 1. Create a fresh employee, update master data, and delete cleanly when unused
    var empCreated = okJson(submit("/api/v1/workforce/employees", hrSession, Map.ofEntries(
      Map.entry("employeeCode", "TEST-CRUD-01"),
      Map.entry("legalEntityId", stuttgartEntityId),
      Map.entry("branchId", stuttgart.id),
      Map.entry("firstName", "Lukas"),
      Map.entry("lastName", "Testmann"),
      Map.entry("hireDate", "2026-02-01"),
      Map.entry("contractType", "UNLIMITED"),
      Map.entry("payType", "HOURLY"),
      Map.entry("weeklyMinutes", 2400),
      Map.entry("hourlyWage", 16.00)
    )));
    long empId = empCreated.get("employeeId").asLong();

    mvc.perform(
      put("/api/v1/workforce/employees/" + empId)
        .session(hrSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of(
          "firstName", "Lukas",
          "lastName", "Geaendert",
          "hireDate", "2026-02-01",
          "employmentStatus", "ON_LEAVE"
        )))
    ).andExpect(status().isOk()).andExpect(jsonPath("$.displayName").value("Lukas Geaendert"));

    // 2. Add, edit, and delete WorkRestriction
    mvc.perform(submit("/api/v1/workforce/employees/" + empId + "/restrictions", hrSession, Map.of(
      "restrictionType", "MEDICAL_LIMIT",
      "validFrom", "2026-03-01",
      "maxDailyMinutes", 480,
      "maxWeeklyMinutes", 2400,
      "allowNightShift", false,
      "allowSunday", false,
      "schedulingRuleSummary", "Tạm thời gõ nhầm"
    ))).andExpect(status().isOk());

    var detailBefore = okJson(get("/api/v1/workforce/employees/" + empId).session(hrSession));
    long restrId = detailBefore.get("restrictions").get(0).get("restrictionId").asLong();
    long contractId = detailBefore.get("contracts").get(0).get("contractId").asLong();

    mvc.perform(
      put("/api/v1/workforce/restrictions/" + restrId)
        .session(hrSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of(
          "restrictionType", "MATERNITY_PROTECTION",
          "validFrom", "2026-03-01",
          "maxDailyMinutes", 420,
          "maxWeeklyMinutes", 2100,
          "allowNightShift", false,
          "allowSunday", false,
          "schedulingRuleSummary", "Bảo vệ thai sản đã cập nhật"
        )))
    ).andExpect(status().isOk());

    var detailEdited = okJson(get("/api/v1/workforce/employees/" + empId).session(hrSession));
    assertEquals("Bảo vệ thai sản đã cập nhật", detailEdited.get("restrictions").get(0).get("schedulingRuleSummary").asString());
    assertEquals("MATERNITY_PROTECTION", detailEdited.get("restrictions").get(0).get("restrictionType").asString());

    mvc.perform(delete("/api/v1/workforce/restrictions/" + restrId).session(hrSession).with(csrf()))
      .andExpect(status().isOk());
    var detailDeletedRestr = okJson(get("/api/v1/workforce/employees/" + empId).session(hrSession));
    assertEquals(0, detailDeletedRestr.get("restrictions").size());

    // 3. Edit Contract (weekly hours & agreement ref succeeds; changing payType when wages exist returns 409)
    mvc.perform(
      put("/api/v1/workforce/contracts/" + contractId)
        .session(hrSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of(
          "contractType", "FIXED_TERM",
          "payType", "MONTHLY",
          "startDate", "2026-02-01",
          "standardWeeklyMinutes", 1800
        )))
    ).andExpect(status().isConflict());

    mvc.perform(
      put("/api/v1/workforce/contracts/" + contractId)
        .session(hrSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of(
          "contractType", "FIXED_TERM",
          "payType", "HOURLY",
          "startDate", "2026-02-01",
          "endDate", "2026-12-31",
          "standardWeeklyMinutes", 1800,
          "collectiveAgreementReference", "DEHOGA 2026"
        )))
    ).andExpect(status().isOk());
    var detailContractUpdated = okJson(get("/api/v1/workforce/employees/" + empId).session(hrSession));
    assertEquals(1800, detailContractUpdated.get("contracts").get(0).get("standardWeeklyMinutes").asInt());

    // 4. Record, edit, and delete SicknessAbsence; deleting employee succeeds once operational data is gone
    var sickCreated = okJson(submit("/api/v1/leaves/sickness", hrSession, Map.of(
      "employeeId", empId,
      "startDate", "2026-04-06",
      "endDate", "2026-04-07",
      "hasMedicalCertificate", true,
      "isChildSickLeave", false,
      "documentRef", "eAU-TMP-1"
    )));
    long absenceId = sickCreated.get("absenceId").asLong();

    // Deleting employee while operational sickness exists is rejected cleanly with 409
    mvc.perform(delete("/api/v1/workforce/employees/" + empId).session(hrSession).with(csrf()))
      .andExpect(status().isConflict());

    mvc.perform(
      put("/api/v1/leaves/sickness/" + absenceId)
        .session(hrSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of(
          "startDate", "2026-04-06",
          "endDate", "2026-04-08",
          "hasMedicalCertificate", true,
          "isChildSickLeave", false,
          "documentRef", "eAU-UPDATED-2"
        )))
    ).andExpect(status().isOk()).andExpect(jsonPath("$.confidentialDocumentRef").value("eAU-UPDATED-2"));

    mvc.perform(delete("/api/v1/leaves/sickness/" + absenceId).session(hrSession).with(csrf()))
      .andExpect(status().isOk());
    mvc.perform(delete("/api/v1/workforce/employees/" + empId).session(hrSession).with(csrf()))
      .andExpect(status().isOk());

    // 5. Create, update, and delete ShiftTemplate while detaching referencing shift
    var tmpl = okJson(submit("/api/v1/scheduling/templates", managerSession, Map.of(
      "branchId", stuttgart.id,
      "templateCode", "TMP-CRUD",
      "templateName", "Ca thử nghiệm",
      "localStartTime", "09:00:00",
      "localEndTime", "17:00:00",
      "endsNextDay", false,
      "defaultBreakMinutes", 30,
      "requiredHeadcount", 1
    )));
    long tmplId = tmpl.get("templateId").asLong();

    var tmplUpdated = okJson(
      put("/api/v1/scheduling/templates/" + tmplId)
        .session(managerSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of(
          "templateCode", "TMP-CRUD-V2",
          "templateName", "Ca thử nghiệm V2",
          "localStartTime", "10:00:00",
          "localEndTime", "18:00:00",
          "endsNextDay", false,
          "defaultBreakMinutes", 30,
          "requiredHeadcount", 2
        )))
    );
    assertEquals("TMP-CRUD-V2", tmplUpdated.get("templateCode").asString());

    LocalDate futureDay = LocalDate.now(ZoneId.of("Europe/Berlin"))
      .with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.THURSDAY)).plusWeeks(5);
    var shiftWithTmpl = okJson(submit("/api/v1/scheduling/shifts", managerSession, Map.of(
      "branchId", stuttgart.id,
      "templateId", tmplId,
      "start", futureDay.atTime(10, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toString(),
      "end", futureDay.atTime(18, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toString(),
      "breakMinutes", 30
    )));
    long detachedShiftId = shiftWithTmpl.get("shiftId").asLong();

    mvc.perform(delete("/api/v1/scheduling/templates/" + tmplId).session(managerSession).with(csrf()))
      .andExpect(status().isOk());
    var remainingShift = db.all(ShiftScheduleEntity.class).stream()
      .filter(s -> s.shiftId.equals(detachedShiftId)).findFirst().orElseThrow();
    assertNull(remainingShift.templateId);
  }

  @Test
  void openShiftExchangeReturnsOfferedShiftToMarketplace() throws Exception {
    MockHttpSession manager = login("manager@atelier.local");
    MockHttpSession empSession = login("employee@atelier.local");
    var stuttgart = demoBranch("STR-01");
    long empId = db.all(EmployeeEntity.class).stream()
      .filter(e -> "employee@atelier.local".equals(e.email)).findFirst().orElseThrow().employeeId;

    LocalDate sat = LocalDate.now(ZoneId.of("Europe/Berlin"))
      .with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.SATURDAY)).plusWeeks(6);
    LocalDate sun = sat.plusDays(1);

    // 1. Employee has a PUBLISHED shift on Sunday
    var sunShift = okJson(submit("/api/v1/scheduling/shifts", manager, Map.of(
      "branchId", stuttgart.id,
      "employeeId", empId,
      "start", sun.atTime(10, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toString(),
      "end", sun.atTime(18, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toString(),
      "breakMinutes", 30
    )));
    long sundayShiftId = sunShift.get("shiftId").asLong();
    mvc.perform(submit("/api/v1/scheduling/publish", manager, Map.of(
      "branchId", stuttgart.id,
      "start", sat.atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant().toString(),
      "end", sun.plusDays(1).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant().toString()
    ))).andExpect(status().isOk());

    // 2. Branch has an OPEN shift on Saturday
    var satOpen = okJson(submit("/api/v1/scheduling/shifts", manager, Map.of(
      "branchId", stuttgart.id,
      "start", sat.atTime(10, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toString(),
      "end", sat.atTime(18, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toString(),
      "breakMinutes", 30
    )));
    long saturdayOpenId = satOpen.get("shiftId").asLong();

    // 3. Employee requests to exchange Sunday shift -> Saturday open shift
    var claim = okJson(submit("/api/v1/scheduling/open-shifts/" + saturdayOpenId + "/claim", empSession, Map.of(
      "note", "Đổi ca Chủ nhật sang Thứ 7",
      "offeredShiftId", sundayShiftId
    )));
    long claimId = claim.get("claimId").asLong();

    // 4. Manager approves exchange -> Saturday becomes PUBLISHED for employee, Sunday returns to OPEN
    mvc.perform(submit("/api/v1/scheduling/claim-requests/" + claimId + "/approve", manager, Map.of(
      "reason", "Đồng ý đổi sang thứ 7"
    ))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));

    var satAfter = db.all(ShiftScheduleEntity.class).stream()
      .filter(s -> s.shiftId.equals(saturdayOpenId)).findFirst().orElseThrow();
    assertEquals("PUBLISHED", satAfter.status);
    assertEquals(empId, satAfter.employeeId);

    var sunAfter = db.all(ShiftScheduleEntity.class).stream()
      .filter(s -> s.shiftId.equals(sundayShiftId)).findFirst().orElseThrow();
    assertEquals("OPEN", sunAfter.status);
    assertNull(sunAfter.employeeId);
  }

  @Test
  void pastBerlinDatesAreBlockedAndOvernightTemplatesGenerateRecurringShifts() throws Exception {
    MockHttpSession managerSession = login("manager@atelier.local");
    var stuttgart = demoBranch("STR-01");
    LocalDate yesterdayBerlin = LocalDate.now(ZoneId.of("Europe/Berlin")).minusDays(1);
    LocalDate futureMonday = LocalDate.now(ZoneId.of("Europe/Berlin"))
      .with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY)).plusWeeks(5);

    Instant pastStart = yesterdayBerlin.atTime(9, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    Instant pastEnd = yesterdayBerlin.atTime(14, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();

    // Creating a shift on a passed Europe/Berlin date must be rejected
    mvc.perform(submit("/api/v1/scheduling/shifts", managerSession, Map.of(
      "branchId", stuttgart.id,
      "start", pastStart.toString(),
      "end", pastEnd.toString(),
      "breakMinutes", 0
    ))).andExpect(status().isBadRequest());

    // Moving an existing future shift to a passed Europe/Berlin date must be rejected
    Instant okStart = futureMonday.atTime(9, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    Instant okEnd = futureMonday.atTime(14, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    long createdId = okJson(submit("/api/v1/scheduling/shifts", managerSession, Map.of(
      "branchId", stuttgart.id,
      "start", okStart.toString(),
      "end", okEnd.toString(),
      "breakMinutes", 0
    ))).get("shiftId").asLong();
    mvc.perform(
      put("/api/v1/scheduling/shifts/" + createdId)
        .session(managerSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of("start", pastStart.toString(), "end", pastEnd.toString(), "breakMinutes", 0)))
    ).andExpect(status().isBadRequest());

    // Recurring shifts including a past Berlin day must be rejected cleanly
    var overnightTmpl = new ShiftTemplateEntity();
    overnightTmpl.branchId = stuttgart.id;
    overnightTmpl.templateCode = "NIGHT-WRAP";
    overnightTmpl.templateName = "Ca đêm qua 0h";
    overnightTmpl.localStartTime = LocalTime.of(22, 0);
    overnightTmpl.localEndTime = LocalTime.of(2, 0);
    overnightTmpl.endsNextDay = false;
    overnightTmpl.defaultBreakMinutes = 0;
    overnightTmpl.requiredHeadcount = 1;
    db.save(overnightTmpl);
    db.flush();

    assertEquals(LocalTime.of(22, 0), overnightTmpl.localStartTime);
    assertEquals(LocalTime.of(2, 0), overnightTmpl.localEndTime);

    mvc.perform(submit("/api/v1/scheduling/shifts/recurring", managerSession, Map.of(
      "branchId", stuttgart.id,
      "templateId", overnightTmpl.templateId,
      "startDate", yesterdayBerlin.toString(),
      "endDate", yesterdayBerlin.plusDays(6).toString(),
      "daysOfWeek", List.of(yesterdayBerlin.getDayOfWeek().getValue()),
      "headcount", 1
    ))).andExpect(status().isBadRequest());

    // Future recurring generation for overnight template succeeds cleanly with endUtc > startUtc
    var createdRec = okJson(submit("/api/v1/scheduling/shifts/recurring", managerSession, Map.of(
      "branchId", stuttgart.id,
      "templateId", overnightTmpl.templateId,
      "startDate", futureMonday.plusDays(1).toString(),
      "endDate", futureMonday.plusDays(1).toString(),
      "daysOfWeek", List.of(futureMonday.plusDays(1).getDayOfWeek().getValue()),
      "headcount", 1
    )));
    assertEquals(1, createdRec.size());
    assertTrue(Instant.parse(createdRec.get(0).get("plannedEndUtc").asString())
      .isAfter(Instant.parse(createdRec.get(0).get("plannedStartUtc").asString())));
  }

  @Test
  void busyScheduleCrudRoleConstraintsAndSchedulingIntegration() throws Exception {
    MockHttpSession empSession = login("employee@atelier.local");
    MockHttpSession kitchenSession = login("kitchen@atelier.local");
    MockHttpSession managerSession = login("manager@atelier.local");
    MockHttpSession hrSession = login("hr@atelier.local");
    enroll(hrSession);

    var stuttgart = demoBranch("STR-01");
    var munich = demoBranch("MUC-05");
    long empId = db.all(EmployeeEntity.class).stream()
      .filter(e -> "employee@atelier.local".equals(e.email)).findFirst().orElseThrow().employeeId;
    long kitchenId = db.all(EmployeeEntity.class).stream()
      .filter(e -> "kitchen@atelier.local".equals(e.email)).findFirst().orElseThrow().employeeId;

    LocalDate futureMonday = LocalDate.now(ZoneId.of("Europe/Berlin"))
      .with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY)).plusWeeks(7);
    LocalDate yesterday = LocalDate.now(ZoneId.of("Europe/Berlin")).minusDays(1);

    // 1. Employee cannot register past dates or view another employee's busy list
    mvc.perform(submit("/api/v1/scheduling/busy-schedules", empSession, Map.of(
      "employeeId", empId,
      "scheduleKind", "ONE_TIME",
      "startDate", yesterday.toString(),
      "isAllDay", true,
      "priorityLevel", "HARD",
      "reason", "Quá khứ không hợp lệ"
    ))).andExpect(status().isBadRequest());

    mvc.perform(get("/api/v1/scheduling/busy-schedules/my").session(empSession).param("employeeId", String.valueOf(kitchenId)))
      .andExpect(status().isForbidden());

    // 2. Employee cannot create a busy schedule under another employee's ID; Manager cannot create under employee's ID either
    mvc.perform(submit("/api/v1/scheduling/busy-schedules", managerSession, Map.of(
      "employeeId", empId,
      "scheduleKind", "ONE_TIME",
      "startDate", futureMonday.toString(),
      "isAllDay", false,
      "localStartTime", "09:00",
      "localEndTime", "15:00",
      "priorityLevel", "HARD",
      "reason", "Quản lý không được tạo thay"
    ))).andExpect(status().isForbidden());

    // 3. Employee creates ONE_TIME HARD + RECURRING_WEEKDAY PREFERRED busy schedules
    var hardBusy = okJson(submit("/api/v1/scheduling/busy-schedules", empSession, Map.of(
      "employeeId", empId,
      "scheduleKind", "ONE_TIME",
      "startDate", futureMonday.toString(),
      "endDate", futureMonday.toString(),
      "isAllDay", false,
      "localStartTime", "09:00",
      "localEndTime", "15:00",
      "priorityLevel", "HARD",
      "reason", "Lịch thi học kỳ buổi sáng"
    )));
    long hardBusyId = hardBusy.get("busyId").asLong();
    assertEquals("PENDING_REVIEW", hardBusy.get("reviewStatus").asString());

    var prefBusy = okJson(submit("/api/v1/scheduling/busy-schedules", empSession, Map.of(
      "scheduleKind", "RECURRING_WEEKDAY",
      "startDate", futureMonday.toString(),
      "dayOfWeek", 3,
      "isAllDay", false,
      "localStartTime", "18:00",
      "localEndTime", "22:00",
      "priorityLevel", "PREFERRED",
      "reason", "Ưu tiên học ngoại ngữ tối thứ 4"
    )));
    long prefBusyId = prefBusy.get("busyId").asLong();

    // Overlapping self busy registration must fail with 409 Conflict
    mvc.perform(submit("/api/v1/scheduling/busy-schedules", empSession, Map.of(
      "scheduleKind", "ONE_TIME",
      "startDate", futureMonday.toString(),
      "isAllDay", false,
      "localStartTime", "11:00",
      "localEndTime", "16:00",
      "priorityLevel", "PREFERRED",
      "reason", "Trùng lịch cũ"
    ))).andExpect(status().isConflict());

    // 4. Manager cannot alter or delete an employee's busy declaration
    mvc.perform(
      put("/api/v1/scheduling/busy-schedules/" + hardBusyId)
        .session(managerSession)
        .with(csrf())
        .contentType("application/json")
        .content(body(Map.of(
          "scheduleKind", "ONE_TIME",
          "startDate", futureMonday.toString(),
          "isAllDay", false,
          "localStartTime", "09:00",
          "localEndTime", "12:00",
          "priorityLevel", "PREFERRED",
          "reason", "Sửa trái phép"
        )))
    ).andExpect(status().isForbidden());
    mvc.perform(delete("/api/v1/scheduling/busy-schedules/" + hardBusyId).session(managerSession).with(csrf()))
      .andExpect(status().isForbidden());

    // 5. Branch scope enforcement: Employee blocked from /branch; Manager of STR-01 blocked from MUC-05
    mvc.perform(get("/api/v1/scheduling/busy-schedules/branch").session(empSession).param("branchId", stuttgart.id))
      .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/scheduling/busy-schedules/branch").session(managerSession).param("branchId", munich.id))
      .andExpect(status().isForbidden());

    var branchBusy = okJson(
      get("/api/v1/scheduling/busy-schedules/branch")
        .session(managerSession)
        .param("branchId", stuttgart.id)
        .param("from", futureMonday.toString())
        .param("to", futureMonday.plusDays(6).toString())
    );
    assertEquals(2, branchBusy.size());

    // 6. Availability endpoint ranks free staff first and marks HARD busy staff
    Instant monStart = futureMonday.atTime(10, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    Instant monEnd = futureMonday.atTime(14, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    var availability = okJson(
      get("/api/v1/scheduling/busy-schedules/availability")
        .session(managerSession)
        .param("branchId", stuttgart.id)
        .param("start", monStart.toString())
        .param("end", monEnd.toString())
    );
    assertTrue(availability.size() >= 2);
    String empStatus = "";
    String kitchenStatus = "";
    for (int i = 0; i < availability.size(); i++) {
      long id = availability.get(i).get("employeeId").asLong();
      if (id == empId) empStatus = availability.get(i).get("availabilityStatus").asString();
      if (id == kitchenId) kitchenStatus = availability.get(i).get("availabilityStatus").asString();
    }
    assertEquals("BUSY_HARD", empStatus);
    assertEquals("AVAILABLE", kitchenStatus);

    // 7. Shift creation & open-shift claim blocked for employee during HARD busy slot, succeeds for free kitchen colleague
    mvc.perform(submit("/api/v1/scheduling/shifts", managerSession, Map.of(
      "branchId", stuttgart.id,
      "employeeId", empId,
      "start", monStart.toString(),
      "end", monEnd.toString(),
      "breakMinutes", 0
    ))).andExpect(status().isBadRequest());

    var openMonShift = okJson(submit("/api/v1/scheduling/shifts", managerSession, Map.of(
      "branchId", stuttgart.id,
      "start", monStart.toString(),
      "end", monEnd.toString(),
      "breakMinutes", 0
    )));
    long monOpenId = openMonShift.get("shiftId").asLong();
    mvc.perform(submit("/api/v1/scheduling/open-shifts/" + monOpenId + "/claim", empSession, Map.of("note", "Xin nhận")))
      .andExpect(status().isConflict());
    mvc.perform(submit("/api/v1/scheduling/open-shifts/" + monOpenId + "/claim", kitchenSession, Map.of("note", "Tôi nhận ca")))
      .andExpect(status().isOk());

    // 8. Scheduling against PREFERRED busy slot succeeds with a WARNING visible on /scheduling/check
    Instant wedStart = futureMonday.plusDays(2).atTime(17, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    Instant wedEnd = futureMonday.plusDays(2).atTime(21, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant();
    mvc.perform(submit("/api/v1/scheduling/shifts", managerSession, Map.of(
      "branchId", stuttgart.id,
      "employeeId", empId,
      "start", wedStart.toString(),
      "end", wedEnd.toString(),
      "breakMinutes", 0
    ))).andExpect(status().isOk());
    var checkWed = okJson(submit("/api/v1/scheduling/check", managerSession, Map.of(
      "branchId", stuttgart.id,
      "start", futureMonday.plusDays(2).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant().toString(),
      "end", futureMonday.plusDays(3).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant().toString()
    )));
    assertTrue(checkWed.get("warningCount").asInt() >= 1);

    // 9. Role hierarchy constraint on Review: Manager CANNOT decline HARD (403), CAN decline PREFERRED (with note >=5 chars) & CAN acknowledge HARD
    mvc.perform(submit("/api/v1/scheduling/busy-schedules/" + hardBusyId + "/review", managerSession, Map.of(
      "decision", "DECLINED",
      "reviewNote", "Quản lý thử từ chối mức bắt buộc"
    ))).andExpect(status().isForbidden());

    var ackRes = okJson(submit("/api/v1/scheduling/busy-schedules/" + hardBusyId + "/review", managerSession, Map.of(
      "decision", "ACKNOWLEDGED",
      "reviewNote", "Đã ghi nhận lịch thi"
    )));
    assertEquals("ACKNOWLEDGED", ackRes.get("reviewStatus").asString());

    mvc.perform(submit("/api/v1/scheduling/busy-schedules/" + prefBusyId + "/review", managerSession, Map.of(
      "decision", "DECLINED",
      "reviewNote", "ngắn"
    ))).andExpect(status().isBadRequest());

    mvc.perform(submit("/api/v1/scheduling/busy-schedules/" + prefBusyId + "/review", managerSession, Map.of(
      "decision", "DECLINED",
      "reviewNote", "Thiếu nhân sự tối thứ 4 nên không đáp ứng được"
    ))).andExpect(status().isOk());

    // HR_OFFICER (has compliance.signoff) CAN decline HARD with mandatory reason >= 5 chars
    mvc.perform(submit("/api/v1/scheduling/busy-schedules/" + hardBusyId + "/review", hrSession, Map.of(
      "decision", "DECLINED",
      "reviewNote", "Đã thỏa thuận điều chỉnh khung thi trực tuyến"
    ))).andExpect(status().isOk());

    // Employee cancels their own preference busy schedule cleanly (and cannot cancel twice -> 409)
    mvc.perform(delete("/api/v1/scheduling/busy-schedules/" + prefBusyId).session(empSession).with(csrf()))
      .andExpect(status().isOk());
    mvc.perform(delete("/api/v1/scheduling/busy-schedules/" + prefBusyId).session(empSession).with(csrf()))
      .andExpect(status().isConflict());
  }

  @Test
  void busyScheduleRoleBoundariesAndSelfReviewSodAndPublishedGuardWork() throws Exception {
    MockHttpSession adminSession = admin();
    MockHttpSession managerSession = login("manager@atelier.local");
    MockHttpSession empSession = login("employee@atelier.local");
    var stuttgart = demoBranch("STR-01");

    // 1. Unrelated roles (AUDITOR, PAYROLL_OFFICER) must get 403 on all busy schedule endpoints
    mvc.perform(submit("/api/v1/iam/users", adminSession, Map.of(
      "name", "Kiểm toán viên",
      "email", "auditor.busytest@atelier.local",
      "password", "Atelier!2026Demo",
      "roles", List.of("AUDITOR"),
      "legalEntityIds", List.of(stuttgart.legalEntityId),
      "branchIds", List.of(stuttgart.id),
      "active", true,
      "version", 0
    ))).andExpect(status().isOk());
    MockHttpSession auditorSession = login("auditor.busytest@atelier.local");
    enroll(auditorSession);
    mvc.perform(get("/api/v1/scheduling/busy-schedules/my").session(auditorSession)).andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/scheduling/busy-schedules/branch").session(auditorSession).param("branchId", stuttgart.id))
      .andExpect(status().isForbidden());

    // 2. Published shift protection: employee cannot register HARD busy colliding with an already PUBLISHED shift
    long empId = db.all(EmployeeEntity.class).stream()
      .filter(e -> "employee@atelier.local".equals(e.email)).findFirst().orElseThrow().employeeId;
    LocalDate nextFri = LocalDate.now(ZoneId.of("Europe/Berlin"))
      .with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.FRIDAY)).plusWeeks(8);
    mvc.perform(submit("/api/v1/scheduling/shifts", managerSession, Map.of(
      "branchId", stuttgart.id,
      "employeeId", empId,
      "start", nextFri.atTime(12, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toString(),
      "end", nextFri.atTime(19, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant().toString(),
      "breakMinutes", 30
    ))).andExpect(status().isOk());
    mvc.perform(submit("/api/v1/scheduling/publish", managerSession, Map.of(
      "branchId", stuttgart.id,
      "start", nextFri.atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant().toString(),
      "end", nextFri.plusDays(1).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant().toString()
    ))).andExpect(status().isOk());

    mvc.perform(submit("/api/v1/scheduling/busy-schedules", empSession, Map.of(
      "scheduleKind", "ONE_TIME",
      "startDate", nextFri.toString(),
      "isAllDay", false,
      "localStartTime", "14:00",
      "localEndTime", "18:00",
      "priorityLevel", "HARD",
      "reason", "Trùng ca đã công bố"
    ))).andExpect(status().isConflict());

    // 3. SoD self-review prevention: a HR Officer who also has an active Employee profile cannot self-review their own busy schedule
    EmployeeEntity hrEmp = new EmployeeEntity();
    hrEmp.employeeCode = "HR-SOD-99";
    hrEmp.legalEntityId = stuttgart.legalEntityId;
    hrEmp.firstName = "Hanna";
    hrEmp.lastName = "Richter";
    hrEmp.displayName = "Hanna Richter";
    hrEmp.email = "hr@atelier.local";
    hrEmp.hireDate = LocalDate.of(2025, 1, 1);
    hrEmp.employmentStatus = "ACTIVE";
    db.save(hrEmp);
    db.flush();

    var hrAssign = new EmployeeAssignment();
    hrAssign.employeeId = hrEmp.employeeId.toString();
    hrAssign.branchId = stuttgart.id;
    hrAssign.validFrom = LocalDate.of(2025, 1, 1);
    hrAssign.kind = "HOME";
    db.save(hrAssign);
    db.flush();

    MockHttpSession hrSession = login("hr@atelier.local");
    enroll(hrSession);
    var hrBusy = okJson(submit("/api/v1/scheduling/busy-schedules", hrSession, Map.of(
      "scheduleKind", "ONE_TIME",
      "startDate", nextFri.plusDays(3).toString(),
      "isAllDay", true,
      "priorityLevel", "PREFERRED",
      "reason", "Lịch cá nhân của HR"
    )));
    long hrBusyId = hrBusy.get("busyId").asLong();

    mvc.perform(submit("/api/v1/scheduling/busy-schedules/" + hrBusyId + "/review", hrSession, Map.of(
      "decision", "ACKNOWLEDGED",
      "reviewNote", "Tự duyệt trái quy định SoD"
    ))).andExpect(status().isForbidden());
  }
}
