package com.restaurant.hrpayroll.service;

import static com.restaurant.hrpayroll.entity.Domain.*;

import com.restaurant.hrpayroll.repository.Store;
import jakarta.servlet.http.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class AuthService {

  public static final String SESSION_COOKIE = "ATELIER_SESSION";
  private static final String REQ_SESSION_ID_ATTR = "atelier.accountSessionId";
  private static final String REQ_MFA_VERIFIED_ATTR = "atelier.mfaVerified";

  final Store db;
  final MfaService mfa;
  final AuthThrottleService throttleService;
  final WorkbenchSyncService workbenchSync;
  final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
  private final String dummyHash;

  @Value("${app.base-url}")
  String baseUrl;

  @Value("${spring.profiles.active:dev}")
  String profile;

  @Value("${server.servlet.session.cookie.secure:false}")
  boolean secureCookie;

  public AuthService(
    Store db,
    MfaService mfa,
    AuthThrottleService throttleService,
    WorkbenchSyncService workbenchSync
  ) {
    this.db = db;
    this.mfa = mfa;
    this.throttleService = throttleService;
    this.workbenchSync = workbenchSync;
    dummyHash = encoder.encode(UUID.randomUUID().toString());
  }

  public String hash(String password) {
    validatePassword(password);
    return encoder.encode(password);
  }

  public static void validatePassword(String password) {
    if (
      password == null || password.isBlank() || password.length() < 12 || password.length() > 72
    ) bad("Das Passwort muss 12 bis 72 Zeichen enthalten und darf nicht nur aus Leerzeichen bestehen.");
    if (password.getBytes(StandardCharsets.UTF_8).length > 72) bad(
      "Das Passwort ist zu lang. Bitte weniger Sonderzeichen oder insgesamt weniger Zeichen verwenden."
    );
  }

  public static void bad(String message) {
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }

  public static void forbidden() {
    throw new ResponseStatusException(
      HttpStatus.FORBIDDEN,
      "Für diese Aktion fehlt die Berechtigung."
    );
  }

  public UserAccount current() {
    Object principal =
      SecurityContextHolder.getContext().getAuthentication() == null
        ? null
        : SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    if (!(principal instanceof UserAccount)) throw new ResponseStatusException(
      HttpStatus.UNAUTHORIZED,
      "Bitte anmelden."
    );
    return db.get(UserAccount.class, ((UserAccount) principal).id);
  }

  public boolean isMfaVerified(HttpServletRequest req) {
    Object verifiedAttr = req == null ? null : req.getAttribute(REQ_MFA_VERIFIED_ATTR);
    if (verifiedAttr instanceof Boolean b) return b;
    AccountSession row = resolveAccountSession(req);
    if (row != null) return row.mfaVerified;
    HttpSession s = req == null ? null : req.getSession(false);
    return s != null && Boolean.TRUE.equals(s.getAttribute("mfaVerified"));
  }

  public void complete(HttpServletRequest req) {
    UserAccount u = current();
    if (
      (u.mfaEnabled || sensitive(u)) &&
      (!u.mfaEnabled || !isMfaVerified(req))
    ) throw new ResponseStatusException(
      HttpStatus.FORBIDDEN,
      "Bitte zuerst die Zwei-Faktor-Anmeldung abschließen."
    );
  }

  public static boolean sensitive(UserAccount u) {
    return csv(u.roles)
      .stream()
      .anyMatch(r ->
        Set.of(
          "SYSTEM_ADMIN",
          "HR_OFFICER",
          "PAYROLL_OFFICER",
          "FINANCE_APPROVER",
          "DPO",
          "AUDITOR"
        ).contains(r)
      );
  }

  public Map<String, Object> view(UserAccount u, HttpServletRequest req) {
    return Map.of(
      "id",
      u.id,
      "name",
      u.name,
      "email",
      u.email,
      "roles",
      csv(u.roles),
      "mfaEnabled",
      u.mfaEnabled,
      "mfaRequired",
      sensitive(u),
      "mfaVerified",
      isMfaVerified(req),
      "legalEntityIds",
      csv(u.legalEntityIds),
      "branchIds",
      csv(u.branchIds)
    );
  }

  public Map<String, Object> view(UserAccount u, HttpSession session) {
    return Map.of(
      "id",
      u.id,
      "name",
      u.name,
      "email",
      u.email,
      "roles",
      csv(u.roles),
      "mfaEnabled",
      u.mfaEnabled,
      "mfaRequired",
      sensitive(u),
      "mfaVerified",
      session != null && Boolean.TRUE.equals(session.getAttribute("mfaVerified")),
      "legalEntityIds",
      csv(u.legalEntityIds),
      "branchIds",
      csv(u.branchIds)
    );
  }

  @Transactional(noRollbackFor = ResponseStatusException.class)
  public Map<String, Object> login(
    String email,
    String password,
    HttpServletRequest req,
    HttpServletResponse res
  ) {
    String attemptKey = "login:" + req.getRemoteAddr();
    throttleService.checkAndIncrement(attemptKey, 15);
    UserAccount u = workbenchSync.reconcileAccountFromWorkbench(email, password, encoder);
    boolean matches =
      password != null &&
      password.getBytes(StandardCharsets.UTF_8).length <= 72 &&
      encoder.matches(password, u == null ? dummyHash : u.passwordHash);
    Instant now = Instant.now();
    boolean currentlyLocked =
      u != null && u.lockedUntil != null && u.lockedUntil.isAfter(now);
    if (u != null && u.lockedUntil != null && !u.lockedUntil.isAfter(now)) {
      u.failures = 0;
      u.lockedUntil = null;
    }
    if (
      u == null ||
      !matches ||
      !u.active ||
      !workbenchSync.isAppUserActive(u) ||
      currentlyLocked
    ) {
      if (u != null && u.active && !currentlyLocked) {
        u.failures++;
        if (u.failures >= 5) u.lockedUntil = now.plusSeconds(900);
      }
      throw new ResponseStatusException(
        HttpStatus.UNAUTHORIZED,
        "Anmeldung nicht möglich. Zugangsdaten prüfen oder später erneut versuchen."
      );
    }
    u.failures = 0;
    u.lockedUntil = null;
    throttleService.clear(attemptKey);

    AccountSession previous = resolveAccountSession(req);
    if (previous != null) {
      previous.revoked = true;
      workbenchSync.mirrorRevokeSession(previous.sessionHash);
    }

    HttpSession session = req.getSession(true);
    Object prevAttr = session.getAttribute("sessionId");
    if (prevAttr instanceof String prevId && (previous == null || !prevId.equals(previous.id))) {
      AccountSession prevRow = db.find(AccountSession.class, prevId);
      if (prevRow != null) {
        prevRow.revoked = true;
        workbenchSync.mirrorRevokeSession(prevRow.sessionHash);
      }
    }
    req.changeSessionId();

    String rawToken = UUID.randomUUID() + "-" + UUID.randomUUID();
    AccountSession row = new AccountSession();
    row.userId = u.id;
    row.sessionHash = digest(rawToken);
    row.authVersion = u.authVersion;
    row.mfaVerified = false;
    row.expiresAt = now.plusSeconds(1800);
    String ua = Optional.ofNullable(req.getHeader("User-Agent")).orElse("Browser");
    row.agent = ua.substring(0, Math.min(200, ua.length()));
    db.save(row);
    db.flush();

    session.setAttribute("userId", u.id);
    session.setAttribute("sessionId", row.id);
    session.setAttribute("authVersion", u.authVersion);
    session.setAttribute("mfaVerified", false);
    session.removeAttribute("pendingSecret");
    session.removeAttribute("pendingExpiry");
    session.removeAttribute("pendingRotation");
    req.setAttribute(REQ_SESSION_ID_ATTR, row.id);
    req.setAttribute(REQ_MFA_VERIFIED_ATTR, false);
    writeSessionCookie(res, rawToken, 1800);

    if (!u.mfaEnabled && !sensitive(u)) {
      u.lastLogin = Instant.now();
      audit(u, "LOGIN", u.id, null, "Sitzung gestartet");
    }
    workbenchSync.mirrorLoginSession(u, row);
    return view(u, req);
  }

  public UserAccount identity(HttpServletRequest req, HttpServletResponse res) {
    if (req == null) return null;
    try {
      String cookieToken = extractSessionCookie(req);
      AccountSession row = null;
      if (cookieToken != null) {
        row = db.findSessionByHash(digest(cookieToken)).orElse(null);
      }
      HttpSession session = req.getSession(false);
      if (row == null && session != null) {
        Object sid = session.getAttribute("sessionId");
        if (sid instanceof String sessionRowId) {
          row = db.find(AccountSession.class, sessionRowId);
        }
      }
      if (row == null) {
        if (cookieToken != null) clearSessionCookie(res);
        return null;
      }

      UserAccount u = db.find(UserAccount.class, row.userId);
      Instant now = Instant.now();
      boolean expired = row.expiresAt != null && row.expiresAt.isBefore(now);
      boolean revokedInWorkbench = workbenchSync.isSessionRevokedInWorkbench(row.sessionHash);
      boolean valid =
        u != null &&
        u.active &&
        workbenchSync.isAppUserActive(u) &&
        row.authVersion == u.authVersion &&
        !row.revoked &&
        !revokedInWorkbench &&
        !expired;

      if (!valid) {
        if (!row.revoked && (expired || revokedInWorkbench)) {
          row.revoked = true;
          workbenchSync.mirrorRevokeSession(row.sessionHash);
        }
        if (cookieToken != null) clearSessionCookie(res);
        if (session != null) session.invalidate();
        return null;
      }

      boolean shouldExtend = row.expiresAt == null || row.expiresAt.isBefore(now.plusSeconds(1740));
      boolean mfaVerified = row.mfaVerified;
      String rowId = row.id;
      String rowHash = row.sessionHash;
      if (shouldExtend) {
        Instant nextExpiry = now.plusSeconds(1800);
        db.touchSession(rowId, nextExpiry);
        workbenchSync.mirrorTouchSession(rowHash, nextExpiry);
      }
      req.setAttribute(REQ_SESSION_ID_ATTR, rowId);
      req.setAttribute(REQ_MFA_VERIFIED_ATTR, mfaVerified);

      if (cookieToken != null) {
        HttpSession hydrated = req.getSession(true);
        hydrated.setAttribute("userId", u.id);
        hydrated.setAttribute("sessionId", rowId);
        hydrated.setAttribute("authVersion", u.authVersion);
        hydrated.setAttribute("mfaVerified", mfaVerified);
        if (shouldExtend) {
          writeSessionCookie(res, cookieToken, 1800);
        }
      }
      return u;
    } catch (IllegalStateException ignored) {
      return null;
    }
  }

  public Map<String, String> setup(HttpServletRequest req) {
    UserAccount u = current();
    if (u.mfaEnabled) bad("Zwei-Faktor-Anmeldung ist bereits eingerichtet.");
    String secret = mfa.newSecret();
    Instant expiry = Instant.now().plusSeconds(600);
    AccountSession row = resolveAccountSession(req);
    if (row != null) {
      row.pendingMfaSecret = mfa.encrypt(secret);
      row.pendingMfaExpiry = expiry;
      row.pendingMfaRotation = false;
      db.flush();
    }
    HttpSession s = req.getSession();
    s.setAttribute("pendingSecret", secret);
    s.setAttribute("pendingExpiry", expiry);
    s.removeAttribute("pendingRotation");
    String label = URLEncoder.encode(
      "Atelier:" + u.email,
      StandardCharsets.UTF_8
    );
    return Map.of(
      "secret",
      secret,
      "uri",
      "otpauth://totp/" +
        label +
        "?secret=" +
        secret +
        "&issuer=Atelier&algorithm=SHA1&digits=6&period=30"
    );
  }

  @Transactional(noRollbackFor = ResponseStatusException.class)
  public Map<String, Object> verify(
    String code,
    boolean enroll,
    HttpServletRequest req,
    HttpServletResponse res
  ) {
    UserAccount u = current();
    String attemptKey = "mfa:" + u.id;
    throttleService.checkAndIncrement(attemptKey, 8);
    AccountSession row = resolveAccountSession(req);
    HttpSession session = req.getSession();
    String secret;
    boolean rotation =
      (row != null && row.pendingMfaRotation) ||
      Boolean.TRUE.equals(session.getAttribute("pendingRotation"));

    if (enroll) {
      String dbPending = row != null ? row.pendingMfaSecret : null;
      Instant dbExpiry = row != null ? row.pendingMfaExpiry : null;
      Object sesPending = session.getAttribute("pendingSecret");
      Object sesExpiry = session.getAttribute("pendingExpiry");

      String resolvedSecret = null;
      Instant resolvedExpiry = null;
      if (dbPending != null && dbExpiry != null) {
        resolvedSecret = mfa.decrypt(dbPending);
        resolvedExpiry = dbExpiry;
      } else if (sesPending instanceof String str && sesExpiry instanceof Instant exp) {
        resolvedSecret = str;
        resolvedExpiry = exp;
      }

      if (
        (u.mfaEnabled && !rotation) ||
        resolvedSecret == null ||
        resolvedExpiry == null ||
        resolvedExpiry.isBefore(Instant.now())
      ) {
        bad("Einrichtung abgelaufen. Bitte neu starten.");
      }
      secret = resolvedSecret;
    } else {
      if (!u.mfaEnabled) bad("Bitte zuerst einen Authenticator einrichten.");
      secret = mfa.decrypt(u.mfaSecret);
    }

    db.lock(u);
    long step = mfa.verify(secret, code, enroll ? -1 : u.lastTotpStep);
    if (step < 0) bad(
      "Der Code ist ungültig oder bereits verwendet. Bitte den nächsten Code verwenden."
    );
    if (enroll) {
      u.mfaSecret = mfa.encrypt(secret);
      u.mfaEnabled = true;
      if (row != null) {
        row.pendingMfaSecret = null;
        row.pendingMfaExpiry = null;
        row.pendingMfaRotation = false;
      }
      session.removeAttribute("pendingSecret");
      session.removeAttribute("pendingExpiry");
      if (rotation) {
        u.authVersion++;
        session.setAttribute("authVersion", u.authVersion);
        session.removeAttribute("pendingRotation");
        if (row != null) row.authVersion = u.authVersion;
        db.revokeUserSessions(u.id, row != null ? row.id : null);
        workbenchSync.mirrorRevokeUserSessions(u, row != null ? row.sessionHash : null);
      }
    }
    throttleService.clear(attemptKey);
    u.lastTotpStep = step;
    u.lastLogin = Instant.now();
    session.setAttribute("mfaVerified", true);
    req.changeSessionId();
    if (row != null) {
      String oldHash = row.sessionHash;
      String nextToken = UUID.randomUUID() + "-" + UUID.randomUUID();
      row.mfaVerified = true;
      row.authVersion = u.authVersion;
      row.sessionHash = digest(nextToken);
      row.expiresAt = Instant.now().plusSeconds(1800);
      req.setAttribute(REQ_SESSION_ID_ATTR, row.id);
      req.setAttribute(REQ_MFA_VERIFIED_ATTR, true);
      db.flush();
      writeSessionCookie(res, nextToken, 1800);
      workbenchSync.mirrorSessionHashRotation(u, oldHash, row);
    }
    workbenchSync.mirrorUserSave(u);
    audit(
      u,
      enroll ? "MFA_ENROLLED" : "LOGIN",
      u.id,
      null,
      "Authenticator bestätigt"
    );
    return view(u, req);
  }

  public void logout(HttpServletRequest req, HttpServletResponse res) {
    UserAccount u = current();
    AccountSession row = resolveAccountSession(req);
    if (row != null) {
      row.revoked = true;
      db.flush();
      workbenchSync.mirrorRevokeSession(row.sessionHash);
    }
    audit(u, "LOGOUT", u.id, null, "Sitzung beendet");
    clearSessionCookie(res);
    HttpSession session = req.getSession(false);
    if (session != null) session.invalidate();
  }

  @Transactional(noRollbackFor = ResponseStatusException.class)
  public Map<String, String> rotate(
    String password,
    String code,
    HttpServletRequest req
  ) {
    complete(req);
    UserAccount u = current();
    String attemptKey = "mfa-rotate:" + u.id;
    throttleService.checkAndIncrement(attemptKey, 8);
    if (!u.mfaEnabled || !encoder.matches(password, u.passwordHash)) bad(
      "Bestätigung nicht möglich."
    );
    db.lock(u);
    long step = mfa.verify(mfa.decrypt(u.mfaSecret), code, u.lastTotpStep);
    if (step < 0) bad(
      "Bitte einen neuen gültigen Authenticator-Code verwenden."
    );
    throttleService.clear(attemptKey);
    u.lastTotpStep = step;
    String secret = mfa.newSecret();
    Instant expiry = Instant.now().plusSeconds(600);
    AccountSession row = resolveAccountSession(req);
    if (row != null) {
      row.pendingMfaSecret = mfa.encrypt(secret);
      row.pendingMfaExpiry = expiry;
      row.pendingMfaRotation = true;
    }
    HttpSession s = req.getSession();
    s.setAttribute("pendingSecret", secret);
    s.setAttribute("pendingExpiry", expiry);
    s.setAttribute("pendingRotation", true);
    audit(
      u,
      "MFA_ROTATION_STARTED",
      u.id,
      null,
      "Authenticator-Wechsel nach Passwort- und Codebestätigung begonnen"
    );
    return Map.of(
      "secret",
      secret,
      "uri",
      "otpauth://totp/Atelier?secret=" + secret + "&issuer=Atelier"
    );
  }

  public List<Map<String, Object>> sessions(HttpServletRequest req) {
    complete(req);
    UserAccount u = current();
    AccountSession active = resolveAccountSession(req);
    String currentId = active != null ? active.id : null;
    Instant now = Instant.now();
    return db
      .all(AccountSession.class)
      .stream()
      .filter(
        s ->
          s.userId.equals(u.id) &&
          !s.revoked &&
          !workbenchSync.isSessionRevokedInWorkbench(s.sessionHash) &&
          (s.expiresAt == null || s.expiresAt.isAfter(now))
      )
      .map(s ->
        Map.<String, Object>of(
          "id",
          s.id,
          "agent",
          s.agent,
          "createdAt",
          s.createdAt,
          "current",
          s.id.equals(currentId)
        )
      )
      .toList();
  }

  public void revoke(String id, HttpServletRequest req) {
    complete(req);
    UserAccount u = current();
    AccountSession s = db.get(AccountSession.class, id);
    if (!s.userId.equals(u.id)) forbidden();
    s.revoked = true;
    workbenchSync.mirrorRevokeSession(s.sessionHash);
    audit(u, "SESSION_REVOKED", id, null, "Sitzung widerrufen");
  }

  public Map<String, String> resetLink(UserAccount user) {
    db.invalidateUnusedResets(user.id);
    String token = UUID.randomUUID() + "-" + UUID.randomUUID();
    AccountReset r = new AccountReset();
    r.userId = user.id;
    r.tokenHash = digest(token);
    r.expiresAt = Instant.now().plusSeconds(1800);
    db.save(r);
    return Map.of(
      "url",
      baseUrl + "/?reset=" + token,
      "expiresAt",
      r.expiresAt.toString()
    );
  }

  @Transactional(noRollbackFor = ResponseStatusException.class)
  public void changePassword(
    String currentPassword,
    String newPassword,
    HttpServletRequest req
  ) {
    complete(req);
    UserAccount u = current();
    throttleService.checkAndIncrement("pwchange:" + u.id, 10);
    if (
      currentPassword == null ||
      currentPassword.getBytes(StandardCharsets.UTF_8).length > 72 ||
      !encoder.matches(currentPassword, u.passwordHash)
    ) {
      bad("Aktuelles Passwort ist nicht korrekt.");
    }
    if (currentPassword.equals(newPassword)) {
      bad("Das neue Passwort muss sich vom bisherigen Passwort unterscheiden.");
    }
    u.passwordHash = hash(newPassword);
    u.authVersion++;
    AccountSession active = resolveAccountSession(req);
    if (active != null) {
      active.authVersion = u.authVersion;
    }
    HttpSession session = req.getSession(false);
    if (session != null) {
      session.setAttribute("authVersion", u.authVersion);
    }
    db.revokeUserSessions(u.id, active != null ? active.id : null);
    workbenchSync.mirrorUserSave(u);
    workbenchSync.mirrorRevokeUserSessions(u, active != null ? active.sessionHash : null);
    audit(u, "PASSWORD_CHANGED", u.id, null, "Passwort vom Benutzer aktualisiert");
  }

  public static final String DEFAULT_RESET_PASSWORD = "Password123@";

  @Transactional(noRollbackFor = ResponseStatusException.class)
  public String resetDefaultPassword(UserAccount u, HttpServletRequest req) {
    UserAccount actor = current();
    boolean isSelf = actor.id.equals(u.id);
    u.passwordHash = hash(DEFAULT_RESET_PASSWORD);
    u.authVersion++;
    u.failures = 0;
    u.lockedUntil = null;
    AccountSession active = isSelf ? resolveAccountSession(req) : null;
    if (isSelf && active != null) {
      active.authVersion = u.authVersion;
    }
    HttpSession session = isSelf ? req.getSession(false) : null;
    if (isSelf && session != null) {
      session.setAttribute("authVersion", u.authVersion);
    }
    db.invalidateUnusedResets(u.id);
    db.revokeUserSessions(u.id, active != null ? active.id : null);
    workbenchSync.mirrorUserSave(u);
    workbenchSync.mirrorRevokeUserSessions(u, active != null ? active.sessionHash : null);
    return DEFAULT_RESET_PASSWORD;
  }

  @Transactional(noRollbackFor = ResponseStatusException.class)
  public void reset(String token, String password, HttpServletRequest req) {
    throttleService.checkAndIncrement("reset:" + req.getRemoteAddr(), 10);
    if (token == null || token.isBlank()) bad("Link ungültig oder abgelaufen.");
    AccountReset r = db
      .findResetByTokenHash(digest(token))
      .orElseThrow(() ->
        new ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "Link ungültig oder abgelaufen."
        )
      );
    db.lock(r);
    if (r.used || r.expiresAt.isBefore(Instant.now())) bad(
      "Link ungültig oder abgelaufen."
    );
    UserAccount u = db.get(UserAccount.class, r.userId);
    if (!u.active) bad("Das Konto ist deaktiviert. Bitte Administration kontaktieren.");
    u.passwordHash = hash(password);
    u.authVersion++;
    u.failures = 0;
    u.lockedUntil = null;
    throttleService.clear("login:" + req.getRemoteAddr());
    r.used = true;
    db.invalidateUnusedResets(u.id);
    db.revokeUserSessions(u.id, null);
    workbenchSync.mirrorUserSave(u);
    workbenchSync.mirrorRevokeUserSessions(u, null);
    audit(
      u,
      "PASSWORD_RESET",
      u.id,
      null,
      "Passwort erneuert, bisherige Sitzungen ungültig"
    );
  }

  public void syncUserToWorkbench(UserAccount u, boolean revokeSessions) {
    workbenchSync.mirrorUserSave(u);
    if (revokeSessions) {
      workbenchSync.mirrorRevokeUserSessions(u, null);
    }
  }

  public void clearRateLimits() {
    throttleService.clearAll();
  }

  public void audit(
    UserAccount actor,
    String action,
    String target,
    String branch,
    String detail
  ) {
    AuditEvent e = new AuditEvent();
    e.actorId = actor.id;
    e.actorName = actor.name;
    e.action = action;
    e.target = target;
    e.branchId = branch;
    e.detail = detail;
    db.save(e);
    workbenchSync.mirrorAudit(actor, e);
  }

  private AccountSession resolveAccountSession(HttpServletRequest req) {
    if (req == null) return null;
    Object cachedId = req.getAttribute(REQ_SESSION_ID_ATTR);
    if (cachedId instanceof String id) {
      return db.find(AccountSession.class, id);
    }

    String cookieToken = extractSessionCookie(req);
    if (cookieToken != null) {
      AccountSession row = db.findSessionByHash(digest(cookieToken)).orElse(null);
      if (row != null) {
        req.setAttribute(REQ_SESSION_ID_ATTR, row.id);
        return row;
      }
    }

    HttpSession session = req.getSession(false);
    if (session != null && session.getAttribute("sessionId") instanceof String sid) {
      AccountSession row = db.find(AccountSession.class, sid);
      if (row != null) {
        req.setAttribute(REQ_SESSION_ID_ATTR, row.id);
        return row;
      }
    }
    return null;
  }

  private String extractSessionCookie(HttpServletRequest req) {
    Cookie[] cookies = req.getCookies();
    if (cookies == null) return null;
    for (Cookie cookie : cookies) {
      if (SESSION_COOKIE.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
        return cookie.getValue().trim();
      }
    }
    return null;
  }

  private void writeSessionCookie(HttpServletResponse res, String rawToken, int maxAgeSeconds) {
    setCookieReplacingAtelierSession(
      res,
      ResponseCookie.from(SESSION_COOKIE, rawToken)
        .httpOnly(true)
        .secure(secureCookie)
        .sameSite("Lax")
        .path("/")
        .maxAge(maxAgeSeconds)
        .build()
        .toString()
    );
  }

  private void clearSessionCookie(HttpServletResponse res) {
    setCookieReplacingAtelierSession(
      res,
      ResponseCookie.from(SESSION_COOKIE, "")
        .httpOnly(true)
        .secure(secureCookie)
        .sameSite("Lax")
        .path("/")
        .maxAge(0)
        .build()
        .toString()
    );
  }

  private void setCookieReplacingAtelierSession(HttpServletResponse res, String cookieHeader) {
    if (res == null) return;
    Collection<String> existing = res.getHeaders(HttpHeaders.SET_COOKIE);
    List<String> preserved = new ArrayList<>();
    for (String header : existing) {
      if (header != null && !header.startsWith(SESSION_COOKIE + "=")) {
        preserved.add(header);
      }
    }
    res.setHeader(HttpHeaders.SET_COOKIE, cookieHeader);
    for (String other : preserved) {
      res.addHeader(HttpHeaders.SET_COOKIE, other);
    }
  }

  public static String digest(String value) {
    try {
      return HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest(
          value.getBytes(StandardCharsets.UTF_8)
        )
      );
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
