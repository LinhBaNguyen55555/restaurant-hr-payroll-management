package com.restaurant.hrpayroll.service;

import static com.restaurant.hrpayroll.entity.Domain.*;

import com.restaurant.hrpayroll.entity.Domain;
import com.restaurant.hrpayroll.repository.Store;
import java.sql.DatabaseMetaData;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import javax.sql.DataSource;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Keeps JPA auth/audit entities (`user_accounts`, `account_sessions`, `audit_events`)
 * and MySQL Workbench schema tables (`app_users`, `auth_sessions`, `user_roles`,
 * `user_branch_scopes`, `audit_logs`, `federal_states`) synchronized on both reads
 * and writes, while safely acting as a no-op when running against minimal H2 test schemas.
 */
@Service
public class WorkbenchSyncService implements CommandLineRunner {

  private final JdbcTemplate jdbc;
  private final Store db;
  private final ObjectMapper json;
  private final Map<String, Boolean> tableCache = new ConcurrentHashMap<>();

  public WorkbenchSyncService(JdbcTemplate jdbc, Store db, ObjectMapper json) {
    this.jdbc = jdbc;
    this.db = db;
    this.json = json;
  }

  private boolean hasTable(String tableName) {
    return tableCache.computeIfAbsent(tableName.toLowerCase(Locale.ROOT), key -> {
      DataSource ds = jdbc.getDataSource();
      if (ds == null) return false;
      try (var conn = ds.getConnection()) {
        DatabaseMetaData meta = conn.getMetaData();
        String catalog = conn.getCatalog();
        try (var rs = meta.getTables(catalog, null, "%", new String[] {"TABLE"})) {
          while (rs.next()) {
            String found = rs.getString("TABLE_NAME");
            if (found != null && found.equalsIgnoreCase(key)) {
              return true;
            }
          }
        }
      } catch (Exception ignored) {
        return false;
      }
      return false;
    });
  }

  private boolean hasWorkbenchAuthSchema() {
    return hasTable("app_users") && hasTable("auth_sessions") && hasTable("roles") && hasTable("user_roles");
  }

  @Override
  @Transactional
  public void run(String... args) {
    if (!hasWorkbenchAuthSchema()) return;
    ensureDpoRoleRow();
    // Provision any Workbench app_users account missing in user_accounts first
    List<Map<String, Object>> appRows = jdbc.queryForList(
      "SELECT user_id, employee_id, username, password_hash, account_status, mfa_required FROM app_users ORDER BY user_id"
    );
    for (Map<String, Object> row : appRows) {
      String username = stringVal(row.get("username"));
      if (username == null || username.isBlank()) continue;
      if (db.byEmail(username) == null) {
        createUserAccountFromAppUser(row);
      }
    }
    // Mirror user_accounts -> app_users so logins, roles & audits always link cleanly
    for (UserAccount u : db.all(UserAccount.class)) {
      mirrorUserSave(u);
    }
  }

  private void ensureDpoRoleRow() {
    if (!hasTable("roles")) return;
    Integer cnt = jdbc.queryForObject("SELECT COUNT(*) FROM roles WHERE role_code = 'DPO'", Integer.class);
    if (cnt != null && cnt == 0) {
      Integer maxId = jdbc.queryForObject("SELECT COALESCE(MAX(role_id), 0) FROM roles", Integer.class);
      jdbc.update(
        "INSERT INTO roles (role_id, role_code, role_name) VALUES (?, 'DPO', 'Data Protection Officer')",
        (maxId == null ? 7 : maxId) + 1
      );
    }
  }

  @Transactional
  public UserAccount reconcileAccountFromWorkbench(
    String identifier,
    String rawPassword,
    PasswordEncoder encoder
  ) {
    if (identifier == null || identifier.isBlank()) return null;
    String normalized = identifier.trim().toLowerCase(Locale.ROOT);
    UserAccount existing = db.byEmail(normalized);

    if (!hasWorkbenchAuthSchema()) {
      return existing;
    }

    Map<String, Object> appRow = findAppUserRowForIdentifier(normalized, existing);
    if (appRow == null) {
      return existing;
    }

    if (existing == null) {
      UserAccount created = createUserAccountFromAppUser(appRow);
      db.flush();
      return created;
    }

    String appPass = stringVal(appRow.get("password_hash"));
    boolean appActive = "ACTIVE".equalsIgnoreCase(stringVal(appRow.get("account_status")));
    if (
      appPass != null &&
      !appPass.isBlank() &&
      !Objects.equals(appPass, existing.passwordHash) &&
      rawPassword != null &&
      encoder != null
    ) {
      if (encoder.matches(rawPassword, existing.passwordHash)) {
        // user_accounts hash was edited directly in MySQL; push it into app_users
        mirrorUserSave(existing);
      } else if (encoder.matches(rawPassword, appPass)) {
        // app_users hash was edited directly in MySQL Workbench; sync into user_accounts
        existing.passwordHash = appPass;
        existing.authVersion++;
        db.flush();
      }
    }
    if (!appActive && existing.active) {
      existing.active = false;
      existing.authVersion++;
      db.flush();
    }
    return existing;
  }

  public boolean isAppUserActive(UserAccount u) {
    if (u == null || !hasWorkbenchAuthSchema()) return true;
    Long appUserId = resolveAppUserId(u);
    if (appUserId == null) return true;
    List<String> rows = jdbc.queryForList(
      "SELECT account_status FROM app_users WHERE user_id = ? LIMIT 1",
      String.class,
      appUserId
    );
    return rows.isEmpty() || "ACTIVE".equalsIgnoreCase(rows.getFirst());
  }

  private Map<String, Object> findAppUserRowForIdentifier(String normalized, UserAccount existing) {
    if (existing != null) {
      Long idMatch = resolveAppUserId(existing);
      if (idMatch != null) {
        List<Map<String, Object>> rows = jdbc.queryForList(
          "SELECT user_id, employee_id, username, password_hash, account_status, mfa_required FROM app_users WHERE user_id = ? LIMIT 1",
          idMatch
        );
        if (!rows.isEmpty()) return rows.getFirst();
      }
    }

    String local = normalized.contains("@") ? normalized.substring(0, normalized.indexOf('@')) : normalized;
    List<Map<String, Object>> byUsername = jdbc.queryForList(
      "SELECT user_id, employee_id, username, password_hash, account_status, mfa_required FROM app_users "
        + "WHERE LOWER(username) = ? OR LOWER(username) = ? ORDER BY CASE WHEN LOWER(username) = ? THEN 0 ELSE 1 END LIMIT 1",
      normalized,
      local,
      normalized
    );
    return byUsername.isEmpty() ? null : byUsername.getFirst();
  }

  private UserAccount createUserAccountFromAppUser(Map<String, Object> appRow) {
    Long userId = ((Number) appRow.get("user_id")).longValue();
    String username = stringVal(appRow.get("username"));
    Long employeeId = appRow.get("employee_id") instanceof Number n ? n.longValue() : null;
    String passwordHash = stringVal(appRow.get("password_hash"));
    boolean active = "ACTIVE".equalsIgnoreCase(stringVal(appRow.get("account_status")));

    String email = null;
    String fullName = username;
    String legalEntityId = null;

    if (employeeId != null && hasTable("employees")) {
      List<Map<String, Object>> empRows = jdbc.queryForList(
        "SELECT email, display_name, legal_entity_id FROM employees WHERE employee_id = ? LIMIT 1",
        employeeId
      );
      if (!empRows.isEmpty()) {
        email = stringVal(empRows.getFirst().get("email"));
        String disp = stringVal(empRows.getFirst().get("display_name"));
        if (disp != null && !disp.isBlank()) fullName = disp;
        legalEntityId = stringVal(empRows.getFirst().get("legal_entity_id"));
      }
    }

    if (email == null || email.isBlank()) {
      email = username.contains("@") ? username.toLowerCase(Locale.ROOT) : username.toLowerCase(Locale.ROOT) + "@restaurant.example";
    }

    List<String> roleCodes = jdbc.queryForList(
      "SELECT r.role_code FROM user_roles ur JOIN roles r ON r.role_id = ur.role_id WHERE ur.user_id = ? ORDER BY r.role_id",
      String.class,
      userId
    );
    List<String> branchIds = hasTable("user_branch_scopes")
      ? jdbc.queryForList("SELECT CAST(branch_id AS CHAR) FROM user_branch_scopes WHERE user_id = ? ORDER BY branch_id", String.class, userId)
      : List.of();

    UserAccount u = new UserAccount();
    String candidateId = String.valueOf(userId);
    u.id = db.find(UserAccount.class, candidateId) == null ? candidateId : UUID.randomUUID().toString();
    u.email = email.toLowerCase(Locale.ROOT);
    u.name = fullName;
    u.passwordHash = passwordHash != null && !passwordHash.isBlank() ? passwordHash : "$2a$12$invalidplaceholderhashdonotlogin000000000000000000";
    u.roles = roleCodes.isEmpty() ? "EMPLOYEE" : Domain.join(roleCodes);
    u.branchIds = branchIds.isEmpty() ? "" : String.join(",", branchIds);
    u.legalEntityIds = legalEntityId == null ? "" : legalEntityId;
    u.active = active;
    u.mfaEnabled = false;
    db.save(u);
    return u;
  }

  public Long resolveAppUserId(UserAccount u) {
    if (u == null || !hasWorkbenchAuthSchema()) return null;
    try {
      Long numericId = Long.valueOf(u.id);
      Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM app_users WHERE user_id = ?", Integer.class, numericId);
      if (count != null && count > 0) return numericId;
    } catch (NumberFormatException ignored) {
      // Non-numeric ID (e.g. UUID or demo-*), resolve by email or username below
    }

    String email = u.email.toLowerCase(Locale.ROOT);
    List<Long> byEmailUser = jdbc.queryForList(
      "SELECT user_id FROM app_users WHERE LOWER(username) = ? LIMIT 1",
      Long.class,
      email
    );
    if (!byEmailUser.isEmpty()) return byEmailUser.getFirst();

    if (email.endsWith("@restaurant.example")) {
      String local = email.substring(0, email.indexOf('@'));
      List<Long> byLocal = jdbc.queryForList(
        "SELECT user_id FROM app_users WHERE LOWER(username) = ? LIMIT 1",
        Long.class,
        local
      );
      if (!byLocal.isEmpty()) return byLocal.getFirst();
    }

    if (hasTable("employees")) {
      List<Long> byEmp = jdbc.queryForList(
        "SELECT a.user_id FROM app_users a JOIN employees e ON e.employee_id = a.employee_id WHERE LOWER(e.email) = ? LIMIT 1",
        Long.class,
        email
      );
      if (!byEmp.isEmpty()) return byEmp.getFirst();
    }
    return null;
  }

  public void mirrorUserSave(UserAccount u) {
    if (u == null || !hasWorkbenchAuthSchema()) return;
    ensureDpoRoleRow();
    Long appUserId = resolveAppUserId(u);
    String email = u.email.toLowerCase(Locale.ROOT);
    String local = email.contains("@") ? email.substring(0, email.indexOf('@')) : email;
    String status = u.active ? "ACTIVE" : "DISABLED";
    boolean mfaReq = u.mfaEnabled || AuthService.sensitive(u);
    Timestamp lastLoginTs = u.lastLogin == null ? null : Timestamp.from(u.lastLogin);

    if (appUserId == null) {
      String preferredUsername = email.endsWith("@restaurant.example") ? local : email;
      Integer clash = jdbc.queryForObject("SELECT COUNT(*) FROM app_users WHERE LOWER(username) = ?", Integer.class, preferredUsername);
      String finalUsername = (clash != null && clash > 0) ? email : preferredUsername;

      Long linkedEmpId = findUnassignedEmployeeIdByEmail(email);
      jdbc.update(
        "INSERT INTO app_users (employee_id, username, password_hash, account_status, mfa_required, last_login_at_utc, created_at_utc) VALUES (?, ?, ?, ?, ?, ?, NOW(6))",
        linkedEmpId,
        finalUsername,
        u.passwordHash,
        status,
        mfaReq ? 1 : 0,
        lastLoginTs
      );
      appUserId = resolveAppUserId(u);
      if (appUserId == null) return;
    } else {
      jdbc.update(
        "UPDATE app_users SET password_hash = ?, account_status = ?, mfa_required = ?, last_login_at_utc = COALESCE(?, last_login_at_utc) WHERE user_id = ?",
        u.passwordHash,
        status,
        mfaReq ? 1 : 0,
        lastLoginTs,
        appUserId
      );
    }

    // Sync user_roles
    jdbc.update("DELETE FROM user_roles WHERE user_id = ?", appUserId);
    for (String roleCode : Domain.csv(u.roles)) {
      List<Integer> roleIds = jdbc.queryForList("SELECT role_id FROM roles WHERE role_code = ? LIMIT 1", Integer.class, roleCode);
      if (!roleIds.isEmpty()) {
        jdbc.update("INSERT IGNORE INTO user_roles (user_id, role_id) VALUES (?, ?)", appUserId, roleIds.getFirst());
      }
    }

    // Sync numeric branch scopes into user_branch_scopes
    if (hasTable("user_branch_scopes")) {
      jdbc.update("DELETE FROM user_branch_scopes WHERE user_id = ?", appUserId);
      for (String branchId : Domain.csv(u.branchIds)) {
        try {
          long bid = Long.parseUnsignedLong(branchId.trim());
          jdbc.update("INSERT IGNORE INTO user_branch_scopes (user_id, branch_id) VALUES (?, ?)", appUserId, bid);
        } catch (NumberFormatException ignored) {
          // UUID branches reside in user_accounts.branch_ids directly
        }
      }
    }
  }

  private Long findUnassignedEmployeeIdByEmail(String email) {
    if (!hasTable("employees")) return null;
    List<Long> ids = jdbc.queryForList(
      "SELECT e.employee_id FROM employees e WHERE LOWER(e.email) = ? "
        + "AND NOT EXISTS (SELECT 1 FROM app_users a WHERE a.employee_id = e.employee_id) LIMIT 1",
      Long.class,
      email
    );
    return ids.isEmpty() ? null : ids.getFirst();
  }

  public void mirrorLoginSession(UserAccount u, AccountSession session) {
    if (u == null || session == null || !hasWorkbenchAuthSchema()) return;
    Long appUserId = resolveAppUserId(u);
    if (appUserId == null) {
      mirrorUserSave(u);
      appUserId = resolveAppUserId(u);
    }
    if (appUserId == null) return;

    Instant issued = session.createdAt != null ? session.createdAt : Instant.now();
    Instant expires = session.expiresAt != null && session.expiresAt.isAfter(issued)
      ? session.expiresAt
      : issued.plusSeconds(1800);

    jdbc.update(
      "INSERT INTO auth_sessions (user_id, refresh_token_hash, issued_at_utc, expires_at_utc, revoked_at_utc) VALUES (?, ?, ?, ?, ?)",
      appUserId,
      session.sessionHash,
      Timestamp.from(issued),
      Timestamp.from(expires),
      session.revoked ? Timestamp.from(Instant.now()) : null
    );
    if (u.lastLogin != null) {
      jdbc.update("UPDATE app_users SET last_login_at_utc = ? WHERE user_id = ?", Timestamp.from(u.lastLogin), appUserId);
    }
  }

  public void mirrorSessionHashRotation(UserAccount u, String oldHash, AccountSession session) {
    if (session == null || !hasWorkbenchAuthSchema()) return;
    if (oldHash != null && !oldHash.equals(session.sessionHash)) {
      jdbc.update(
        "UPDATE auth_sessions SET refresh_token_hash = ?, expires_at_utc = ? WHERE refresh_token_hash = ?",
        session.sessionHash,
        Timestamp.from(session.expiresAt),
        oldHash
      );
    }
    if (u != null && u.lastLogin != null) {
      Long appUserId = resolveAppUserId(u);
      if (appUserId != null) {
        jdbc.update("UPDATE app_users SET last_login_at_utc = ? WHERE user_id = ?", Timestamp.from(u.lastLogin), appUserId);
      }
    }
  }

  public void mirrorTouchSession(String sessionHash, Instant expiresAt) {
    if (sessionHash == null || expiresAt == null || !hasWorkbenchAuthSchema()) return;
    jdbc.update(
      "UPDATE auth_sessions SET expires_at_utc = ? WHERE refresh_token_hash = ? AND revoked_at_utc IS NULL",
      Timestamp.from(expiresAt),
      sessionHash
    );
  }

  public void mirrorRevokeSession(String sessionHash) {
    if (sessionHash == null || !hasWorkbenchAuthSchema()) return;
    jdbc.update(
      "UPDATE auth_sessions SET revoked_at_utc = NOW(6) WHERE refresh_token_hash = ? AND revoked_at_utc IS NULL",
      sessionHash
    );
  }

  public void mirrorRevokeUserSessions(UserAccount u, String keepHash) {
    if (u == null || !hasWorkbenchAuthSchema()) return;
    Long appUserId = resolveAppUserId(u);
    if (appUserId == null) return;
    if (keepHash == null) {
      jdbc.update(
        "UPDATE auth_sessions SET revoked_at_utc = NOW(6) WHERE user_id = ? AND revoked_at_utc IS NULL",
        appUserId
      );
    } else {
      jdbc.update(
        "UPDATE auth_sessions SET revoked_at_utc = NOW(6) WHERE user_id = ? AND refresh_token_hash <> ? AND revoked_at_utc IS NULL",
        appUserId,
        keepHash
      );
    }
  }

  public boolean isSessionRevokedInWorkbench(String sessionHash) {
    if (sessionHash == null || !hasWorkbenchAuthSchema()) return false;
    List<Timestamp> rows = jdbc.queryForList(
      "SELECT revoked_at_utc FROM auth_sessions WHERE refresh_token_hash = ? LIMIT 1",
      Timestamp.class,
      sessionHash
    );
    return !rows.isEmpty() && rows.getFirst() != null;
  }

  public void mirrorAudit(UserAccount actor, AuditEvent ev) {
    if (ev == null || !hasTable("audit_logs")) return;
    Long actorUserId = resolveAppUserId(actor);
    String payload;
    try {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("actorName", ev.actorName);
      if (ev.branchId != null) body.put("branchId", ev.branchId);
      body.put("detail", ev.detail == null ? "" : ev.detail);
      payload = json.writeValueAsString(body);
    } catch (Exception ignored) {
      payload = "{}";
    }
    jdbc.update(
      "INSERT INTO audit_logs (actor_user_id, entity_name, entity_identifier, action_name, new_value_redacted_json, occurred_at_utc) "
        + "VALUES (?, 'workspace_event', ?, ?, ?, ?)",
      actorUserId,
      trunc(ev.target != null ? ev.target : (actor != null ? actor.id : "system"), 100),
      trunc(ev.action, 80),
      payload,
      Timestamp.from(ev.createdAt != null ? ev.createdAt : Instant.now())
    );
  }

  public void linkEmployeeEmail(Long employeeId, String email) {
    if (employeeId == null || email == null || email.isBlank() || !hasWorkbenchAuthSchema()) return;
    String normalized = email.trim().toLowerCase(Locale.ROOT);
    UserAccount u = db.byEmail(normalized);
    if (u == null) return;
    Long appUserId = resolveAppUserId(u);
    if (appUserId == null) return;
    Integer used = jdbc.queryForObject(
      "SELECT COUNT(*) FROM app_users WHERE employee_id = ? AND user_id <> ?",
      Integer.class,
      employeeId,
      appUserId
    );
    if (used != null && used == 0) {
      jdbc.update(
        "UPDATE app_users SET employee_id = ? WHERE user_id = ? AND employee_id IS NULL",
        employeeId,
        appUserId
      );
    }
  }

  /** Detaches any mirrored Workbench account referencing a deleted employee profile. */
  public void unlinkEmployee(Long employeeId) {
    if (employeeId == null || !hasWorkbenchAuthSchema()) return;
    jdbc.update("UPDATE app_users SET employee_id = NULL WHERE employee_id = ?", employeeId);
  }

  public Map<String, String> loadStatesFromDb() {
    if (!hasTable("federal_states")) return null;
    List<Map<String, Object>> rows = jdbc.queryForList(
      "SELECT state_code, name_de FROM federal_states WHERE is_active = 1 ORDER BY state_code"
    );
    if (rows.isEmpty()) return null;
    Map<String, String> out = new LinkedHashMap<>();
    for (Map<String, Object> r : rows) {
      String code = stringVal(r.get("state_code"));
      String name = stringVal(r.get("name_de"));
      if (code != null && name != null) out.put(code, name);
    }
    return out.isEmpty() ? null : out;
  }

  private static String stringVal(Object v) {
    return v == null ? null : String.valueOf(v);
  }

  private static String trunc(String val, int max) {
    if (val == null) return "";
    return val.length() <= max ? val : val.substring(0, max);
  }
}
