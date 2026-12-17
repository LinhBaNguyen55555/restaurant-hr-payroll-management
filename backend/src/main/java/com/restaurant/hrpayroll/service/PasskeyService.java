package com.restaurant.hrpayroll.service;

import static com.restaurant.hrpayroll.entity.Domain.UserAccount;

import com.restaurant.hrpayroll.entity.EmployeeEntity;
import com.restaurant.hrpayroll.entity.EmployeePasskeyEntity;
import com.restaurant.hrpayroll.entity.EmployeePasskeyPreferenceEntity;
import com.restaurant.hrpayroll.entity.WebAuthnChallengeEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigInteger;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class PasskeyService {

  public static final String CONSENT_VERSION = "WEBAUTHN_DEVICE_OPTIN_2026_V1";
  public static final long CHALLENGE_TTL_SECONDS = 300L;
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();
  private static final Pattern IPV4_PATTERN = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");

  @PersistenceContext
  private EntityManager em;

  private final Access access;
  private final GovernanceService governance;
  private final ObjectMapper json;
  private final String configuredBaseUrl;

  public PasskeyService(
    Access access,
    GovernanceService governance,
    ObjectMapper json,
    @Value("${app.base-url:http://localhost:5173}") String configuredBaseUrl
  ) {
    this.access = access;
    this.governance = governance;
    this.json = json;
    this.configuredBaseUrl = configuredBaseUrl;
  }

  public record PasskeyCredentialSummary(
    Long id,
    String credentialId,
    String rpId,
    String deviceLabel,
    Instant createdAtUtc,
    Instant lastUsedAtUtc
  ) {}

  public record PasskeyStatusDto(
    Long employeeId,
    boolean optInConsentGranted,
    String consentVersion,
    Instant consentGrantedAtUtc,
    Instant consentRevokedAtUtc,
    int credentialCount,
    int currentDomainCredentialCount,
    String currentRpId,
    boolean rpIdCompatible,
    List<PasskeyCredentialSummary> activeCredentials
  ) {}

  public record PasskeyUserDto(String id, String name, String displayName) {}

  public record PasskeyCredentialDescriptorDto(String id, String type, List<String> transports) {}

  public record PasskeyCreationOptionsDto(
    String challengeId,
    String challenge,
    String rpId,
    String rpName,
    String origin,
    PasskeyUserDto user,
    List<PasskeyCredentialDescriptorDto> excludeCredentials,
    long timeoutMs
  ) {}

  public record PasskeyRegisterVerifyRequest(
    String challengeId,
    String credentialId,
    String clientDataJson,
    String attestationObject,
    String publicKeySpkiBase64,
    Integer publicKeyAlgorithm,
    String deviceLabel,
    List<String> transports
  ) {}

  public record PasskeyAssertionOptionsDto(
    String challengeId,
    String challenge,
    String rpId,
    String origin,
    List<PasskeyCredentialDescriptorDto> allowCredentials,
    String userVerification,
    long timeoutMs
  ) {}

  public record PasskeyAssertionInput(
    String challengeId,
    String credentialId,
    String clientDataJson,
    String authenticatorData,
    String signature
  ) {}

  public record OriginContext(String origin, String rpId, boolean compatible) {}

  public PasskeyStatusDto getStatus(Long employeeId, HttpServletRequest httpReq) {
    requireEmployee(employeeId);
    EmployeePasskeyPreferenceEntity pref = findPreference(employeeId);
    List<EmployeePasskeyEntity> creds = findActivePasskeys(employeeId);
    OriginContext originCtx = tryResolveOriginContext(httpReq);
    String currentRpId = originCtx != null ? originCtx.rpId() : null;
    int currentDomainCount = currentRpId == null
      ? creds.size()
      : (int) creds.stream().filter(c -> currentRpId.equals(c.rpId)).count();

    return new PasskeyStatusDto(
      employeeId,
      pref != null && Boolean.TRUE.equals(pref.consentGranted),
      pref != null ? pref.consentVersion : null,
      pref != null ? pref.consentGrantedAtUtc : null,
      pref != null ? pref.consentRevokedAtUtc : null,
      creds.size(),
      currentDomainCount,
      currentRpId,
      originCtx != null && originCtx.compatible(),
      creds.stream()
        .map(c ->
          new PasskeyCredentialSummary(
            c.passkeyId,
            c.credentialId,
            c.rpId,
            c.deviceLabel,
            c.createdAtUtc,
            c.lastUsedAtUtc
          )
        )
        .toList()
    );
  }

  public PasskeyStatusDto updateConsent(
    Long employeeId,
    boolean granted,
    String consentVersion,
    HttpServletRequest httpReq
  ) {
    EmployeeEntity emp = requireEmployee(employeeId);
    Instant now = Instant.now();
    EmployeePasskeyPreferenceEntity pref = findPreference(employeeId);
    if (pref == null) {
      pref = new EmployeePasskeyPreferenceEntity();
      pref.employeeId = employeeId;
      pref.createdAtUtc = now;
      em.persist(pref);
    }

    if (granted) {
      if (!"ACTIVE".equals(emp.employmentStatus)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhân viên không ở trạng thái đang làm việc.");
      }
      pref.consentGranted = true;
      pref.consentVersion =
        consentVersion != null && !consentVersion.isBlank() ? consentVersion : CONSENT_VERSION;
      pref.consentGrantedAtUtc = now;
      pref.consentRevokedAtUtc = null;
      pref.updatedAtUtc = now;
      governance.recordAudit(
        "ATTENDANCE_PASSKEY",
        "EmployeePasskeyPreference",
        String.valueOf(employeeId),
        "PASSKEY_CONSENT_GRANTED",
        emp.legalEntityId,
        null,
        Map.of("consentVersion", pref.consentVersion),
        "Nhân viên đồng ý bật tùy chọn xác thực Face ID / Vân tay trên thiết bị.",
        "Mitarbeitende hat freiwilliger Passkey-/Gerätebiometrie-Anmeldung zugestimmt."
      );
    } else {
      pref.consentGranted = false;
      pref.consentRevokedAtUtc = now;
      pref.updatedAtUtc = now;
      int deletedCreds = deleteEmployeePasskeys(employeeId);
      deleteUnusedChallenges(employeeId);
      governance.recordAudit(
        "ATTENDANCE_PASSKEY",
        "EmployeePasskeyPreference",
        String.valueOf(employeeId),
        "PASSKEY_CONSENT_REVOKED",
        emp.legalEntityId,
        Map.of("removedCredentials", deletedCreds),
        Map.of("consentGranted", false),
        "Nhân viên đã tắt tùy chọn và xóa toàn bộ khóa Face ID / Vân tay đã lưu.",
        "Mitarbeitende hat Gerätebiometrie widerrufen und alle Passkeys gelöscht."
      );
    }

    return getStatus(employeeId, httpReq);
  }

  public PasskeyCreationOptionsDto createRegistrationOptions(
    Long employeeId,
    HttpServletRequest httpReq
  ) {
    EmployeeEntity emp = requireEmployee(employeeId);
    EmployeePasskeyPreferenceEntity pref = findPreference(employeeId);
    if (pref == null || !Boolean.TRUE.equals(pref.consentGranted)) {
      throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Vui lòng đồng ý bật tùy chọn Face ID / Vân tay trên thiết bị trước khi đăng ký."
      );
    }
    OriginContext ctx = requireCompatibleOriginContext(httpReq);
    String challengeB64Url = randomChallengeB64Url();
    Instant now = Instant.now();

    WebAuthnChallengeEntity ch = new WebAuthnChallengeEntity();
    ch.challengeId = UUID.randomUUID().toString();
    ch.employeeId = employeeId;
    ch.flowType = "REGISTER";
    ch.challengeB64url = challengeB64Url;
    ch.rpId = ctx.rpId();
    ch.expectedOrigin = ctx.origin();
    ch.createdAtUtc = now;
    ch.expiresAtUtc = now.plusSeconds(CHALLENGE_TTL_SECONDS);
    em.persist(ch);

    List<PasskeyCredentialDescriptorDto> exclude = findActivePasskeys(employeeId).stream()
      .filter(c -> ctx.rpId().equals(c.rpId))
      .map(c ->
        new PasskeyCredentialDescriptorDto(
          c.credentialId,
          "public-key",
          parseTransports(c.transports)
        )
      )
      .toList();

    UserAccount user = null;
    try {
      user = access.auth.current();
    } catch (Exception ignored) {
      // ignore
    }
    String userHandle = Base64.getUrlEncoder()
      .withoutPadding()
      .encodeToString(("emp:" + employeeId).getBytes(StandardCharsets.UTF_8));
    String accountName =
      emp.email != null && !emp.email.isBlank()
        ? emp.email
        : (user != null ? user.email : emp.employeeCode);

    return new PasskeyCreationOptionsDto(
      ch.challengeId,
      challengeB64Url,
      ctx.rpId(),
      "Atelier HR & Payroll",
      ctx.origin(),
      new PasskeyUserDto(userHandle, accountName, emp.displayName),
      exclude,
      60_000L
    );
  }

  public PasskeyStatusDto verifyAndSaveRegistration(
    Long employeeId,
    PasskeyRegisterVerifyRequest req,
    HttpServletRequest httpReq
  ) {
    EmployeeEntity emp = requireEmployee(employeeId);
    EmployeePasskeyPreferenceEntity pref = findPreference(employeeId);
    if (pref == null || !Boolean.TRUE.equals(pref.consentGranted)) {
      throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Vui lòng đồng ý bật tùy chọn Face ID / Vân tay trên thiết bị trước khi đăng ký."
      );
    }
    if (
      req == null ||
      isBlank(req.challengeId()) ||
      isBlank(req.credentialId()) ||
      isBlank(req.clientDataJson()) ||
      isBlank(req.attestationObject())
    ) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Dữ liệu đăng ký khóa thiết bị chưa đầy đủ."
      );
    }

    WebAuthnChallengeEntity challenge = consumeChallenge(req.challengeId(), employeeId, "REGISTER");
    byte[] clientDataBytes = decodeB64Url(req.clientDataJson(), "clientDataJSON");
    verifyClientData(clientDataBytes, "webauthn.create", challenge);

    byte[] attestationBytes = decodeB64Url(req.attestationObject(), "attestationObject");
    byte[] authData = extractAuthDataFromAttestation(attestationBytes);
    AuthDataParsed parsed = parseAndVerifyAuthData(authData, challenge.rpId, true);

    String authCredIdB64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(parsed.credentialId);
    if (!authCredIdB64Url.equals(req.credentialId().trim())) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Mã định danh khóa thiết bị không khớp với chứng thực WebAuthn."
      );
    }

    PublicKey derivedPublicKey = coseToPublicKey(parsed.coseKey);
    int coseAlg = parsed.coseAlgorithm;
    if (!isBlank(req.publicKeySpkiBase64())) {
      PublicKey suppliedKey = decodeSpkiPublicKey(req.publicKeySpkiBase64(), coseAlg);
      if (!Arrays.equals(derivedPublicKey.getEncoded(), suppliedKey.getEncoded())) {
        throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "Khóa công khai thiết bị không khớp với dữ liệu chứng thực."
        );
      }
    }

    List<EmployeePasskeyEntity> existingByCred = em
      .createQuery(
        "SELECT p FROM EmployeePasskeyEntity p WHERE p.credentialId = :cid",
        EmployeePasskeyEntity.class
      )
      .setParameter("cid", authCredIdB64Url)
      .getResultList();
    if (!existingByCred.isEmpty() && !employeeId.equals(existingByCred.getFirst().employeeId)) {
      throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Khóa thiết bị này đã được gắn với một nhân viên khác."
      );
    }

    Instant now = Instant.now();
    EmployeePasskeyEntity entity = existingByCred.isEmpty()
      ? new EmployeePasskeyEntity()
      : existingByCred.getFirst();
    entity.employeeId = employeeId;
    entity.credentialId = authCredIdB64Url;
    entity.rpId = challenge.rpId;
    entity.publicKeySpkiB64 = Base64.getEncoder().encodeToString(derivedPublicKey.getEncoded());
    entity.algorithmCose = coseAlg;
    entity.signCount = parsed.signCount;
    entity.deviceLabel = truncate(cleanLabel(req.deviceLabel()), 120);
    entity.aaguid = formatUuidHex(parsed.aaguid);
    entity.transports =
      req.transports() == null || req.transports().isEmpty()
        ? "internal"
        : truncate(String.join(",", req.transports()), 120);
    entity.active = true;
    if (entity.createdAtUtc == null) {
      entity.createdAtUtc = now;
    }
    if (existingByCred.isEmpty()) {
      em.persist(entity);
    }

    governance.recordAudit(
      "ATTENDANCE_PASSKEY",
      "EmployeePasskey",
      String.valueOf(employeeId),
      "PASSKEY_ENROLLED",
      emp.legalEntityId,
      null,
      Map.of(
        "rpId",
        entity.rpId,
        "algorithmCose",
        entity.algorithmCose,
        "deviceLabel",
        entity.deviceLabel != null ? entity.deviceLabel : "Thiết bị cá nhân"
      ),
      "Đăng ký khóa xác thực Face ID / Vân tay thành công.",
      "Geräte-Passkey (Face ID / Fingerabdruck) erfolgreich registriert."
    );

    return getStatus(employeeId, httpReq);
  }

  public PasskeyAssertionOptionsDto createAssertionOptions(
    Long employeeId,
    HttpServletRequest httpReq
  ) {
    requireEmployee(employeeId);
    EmployeePasskeyPreferenceEntity pref = findPreference(employeeId);
    if (pref == null || !Boolean.TRUE.equals(pref.consentGranted)) {
      throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Bạn chưa bật tùy chọn Face ID / Vân tay trên thiết bị."
      );
    }
    OriginContext ctx = requireCompatibleOriginContext(httpReq);
    List<EmployeePasskeyEntity> allCreds = findActivePasskeys(employeeId);
    if (allCreds.isEmpty()) {
      throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Bạn chưa đăng ký Face ID / Vân tay cho thiết bị nào."
      );
    }
    List<EmployeePasskeyEntity> matchingCreds = allCreds.stream()
      .filter(c -> ctx.rpId().equals(c.rpId))
      .toList();
    if (matchingCreds.isEmpty()) {
      throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Khóa Face ID / Vân tay đã lưu thuộc tên miền khác. Vui lòng đăng ký lại thiết bị trên liên kết hiện tại hoặc dùng Camera / Dự phòng."
      );
    }

    String challengeB64Url = randomChallengeB64Url();
    Instant now = Instant.now();
    WebAuthnChallengeEntity ch = new WebAuthnChallengeEntity();
    ch.challengeId = UUID.randomUUID().toString();
    ch.employeeId = employeeId;
    ch.flowType = "ASSERT";
    ch.challengeB64url = challengeB64Url;
    ch.rpId = ctx.rpId();
    ch.expectedOrigin = ctx.origin();
    ch.createdAtUtc = now;
    ch.expiresAtUtc = now.plusSeconds(CHALLENGE_TTL_SECONDS);
    em.persist(ch);

    List<PasskeyCredentialDescriptorDto> allow = matchingCreds.stream()
      .map(c ->
        new PasskeyCredentialDescriptorDto(
          c.credentialId,
          "public-key",
          parseTransports(c.transports)
        )
      )
      .toList();

    return new PasskeyAssertionOptionsDto(
      ch.challengeId,
      challengeB64Url,
      ctx.rpId(),
      ctx.origin(),
      allow,
      "required",
      60_000L
    );
  }

  public BiometricService.FaceMatchOutcome verifyAssertionForAttendance(
    Long employeeId,
    PasskeyAssertionInput input
  ) {
    EmployeeEntity emp = requireEmployee(employeeId);
    EmployeePasskeyPreferenceEntity pref = findPreference(employeeId);
    if (pref == null || !Boolean.TRUE.equals(pref.consentGranted)) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Tùy chọn Face ID / Vân tay chưa được kích hoạt cho tài khoản này."
      );
    }
    if (
      input == null ||
      isBlank(input.challengeId()) ||
      isBlank(input.credentialId()) ||
      isBlank(input.clientDataJson()) ||
      isBlank(input.authenticatorData()) ||
      isBlank(input.signature())
    ) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Dữ liệu xác thực Face ID / Vân tay chưa đầy đủ."
      );
    }

    WebAuthnChallengeEntity challenge = consumeChallenge(input.challengeId(), employeeId, "ASSERT");
    List<EmployeePasskeyEntity> matches = em
      .createQuery(
        "SELECT p FROM EmployeePasskeyEntity p WHERE p.credentialId = :cid AND p.employeeId = :eid AND p.active = true",
        EmployeePasskeyEntity.class
      )
      .setParameter("cid", input.credentialId().trim())
      .setParameter("eid", employeeId)
      .getResultList();
    if (matches.isEmpty()) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Không tìm thấy khóa thiết bị hợp lệ cho tài khoản nhân viên này."
      );
    }
    EmployeePasskeyEntity passkey = matches.getFirst();
    if (!challenge.rpId.equals(passkey.rpId)) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Tên miền khóa thiết bị không khớp với phiên xác thực hiện tại."
      );
    }

    byte[] clientDataBytes = decodeB64Url(input.clientDataJson(), "clientDataJSON");
    verifyClientData(clientDataBytes, "webauthn.get", challenge);

    byte[] authDataBytes = decodeB64Url(input.authenticatorData(), "authenticatorData");
    AuthDataParsed parsed = parseAndVerifyAuthData(authDataBytes, challenge.rpId, false);

    if (passkey.signCount > 0 && parsed.signCount <= passkey.signCount) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Bộ đếm bảo mật thiết bị không hợp lệ (nghi ngờ sao chép khóa)."
      );
    }

    byte[] clientDataHash = sha256(clientDataBytes);
    byte[] signedData = new byte[authDataBytes.length + clientDataHash.length];
    System.arraycopy(authDataBytes, 0, signedData, 0, authDataBytes.length);
    System.arraycopy(clientDataHash, 0, signedData, authDataBytes.length, clientDataHash.length);

    byte[] signatureBytes = decodeB64Url(input.signature(), "signature");
    verifySignature(passkey.publicKeySpkiB64, passkey.algorithmCose, signedData, signatureBytes);

    Instant now = Instant.now();
    if (parsed.signCount > passkey.signCount) {
      passkey.signCount = parsed.signCount;
    }
    passkey.lastUsedAtUtc = now;

    governance.recordAudit(
      "ATTENDANCE_PASSKEY",
      "EmployeePasskey",
      String.valueOf(employeeId),
      "PASSKEY_ASSERTION_VERIFIED",
      emp.legalEntityId,
      null,
      Map.of("passkeyId", passkey.passkeyId, "rpId", passkey.rpId),
      "Chấm công đã xác thực bằng Face ID / Vân tay trên thiết bị.",
      "Stempelung per Geräte-Passkey (Face ID / Fingerabdruck) kryptografisch verifiziert."
    );

    return new BiometricService.FaceMatchOutcome(
      "PASSKEY_VERIFIED",
      1.0,
      true,
      "Xác thực Face ID / Vân tay trên thiết bị thành công"
    );
  }

  public PasskeyStatusDto deleteCredential(
    Long employeeId,
    Long passkeyId,
    HttpServletRequest httpReq
  ) {
    EmployeeEntity emp = requireEmployee(employeeId);
    EmployeePasskeyEntity cred = em.find(EmployeePasskeyEntity.class, passkeyId);
    if (cred == null || !employeeId.equals(cred.employeeId)) {
      throw new ResponseStatusException(
        HttpStatus.NOT_FOUND,
        "Không tìm thấy khóa thiết bị cần xóa."
      );
    }
    String label = cred.deviceLabel != null ? cred.deviceLabel : cred.rpId;
    em.remove(cred);
    em.flush();

    governance.recordAudit(
      "ATTENDANCE_PASSKEY",
      "EmployeePasskey",
      String.valueOf(employeeId),
      "PASSKEY_REMOVED",
      emp.legalEntityId,
      Map.of("passkeyId", passkeyId, "label", label),
      null,
      "Đã gỡ bỏ một khóa Face ID / Vân tay khỏi thiết bị.",
      "Einzelnen Geräte-Passkey entfernt."
    );
    return getStatus(employeeId, httpReq);
  }

  public PasskeyStatusDto eraseAll(Long employeeId, HttpServletRequest httpReq) {
    return updateConsent(employeeId, false, CONSENT_VERSION, httpReq);
  }

  // ---- Internal helpers ----

  private EmployeeEntity requireEmployee(Long employeeId) {
    if (employeeId == null) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Tài khoản hiện tại chưa được gắn hồ sơ nhân viên."
      );
    }
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    if (emp == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ nhân viên.");
    }
    return emp;
  }

  private EmployeePasskeyPreferenceEntity findPreference(Long employeeId) {
    List<EmployeePasskeyPreferenceEntity> rows = em
      .createQuery(
        "SELECT p FROM EmployeePasskeyPreferenceEntity p WHERE p.employeeId = :eid",
        EmployeePasskeyPreferenceEntity.class
      )
      .setParameter("eid", employeeId)
      .getResultList();
    return rows.isEmpty() ? null : rows.getFirst();
  }

  private List<EmployeePasskeyEntity> findActivePasskeys(Long employeeId) {
    return em
      .createQuery(
        "SELECT p FROM EmployeePasskeyEntity p WHERE p.employeeId = :eid AND p.active = true ORDER BY p.createdAtUtc DESC, p.passkeyId DESC",
        EmployeePasskeyEntity.class
      )
      .setParameter("eid", employeeId)
      .getResultList();
  }

  private int deleteEmployeePasskeys(Long employeeId) {
    return em
      .createQuery("DELETE FROM EmployeePasskeyEntity p WHERE p.employeeId = :eid")
      .setParameter("eid", employeeId)
      .executeUpdate();
  }

  private void deleteUnusedChallenges(Long employeeId) {
    em.createQuery(
      "DELETE FROM WebAuthnChallengeEntity c WHERE c.employeeId = :eid AND c.usedAtUtc IS NULL"
    )
      .setParameter("eid", employeeId)
      .executeUpdate();
  }

  private WebAuthnChallengeEntity consumeChallenge(
    String challengeId,
    Long employeeId,
    String expectedFlow
  ) {
    WebAuthnChallengeEntity ch = em.find(WebAuthnChallengeEntity.class, challengeId.trim());
    if (ch == null || !employeeId.equals(ch.employeeId) || !expectedFlow.equals(ch.flowType)) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Phiên xác thực Face ID / Vân tay không hợp lệ hoặc không tồn tại."
      );
    }
    if (ch.usedAtUtc != null) {
      throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Thử thách xác thực Face ID / Vân tay đã được sử dụng. Vui lòng thử lại."
      );
    }
    Instant now = Instant.now();
    if (now.isAfter(ch.expiresAtUtc)) {
      throw new ResponseStatusException(
        HttpStatus.GONE,
        "Phiên xác thực Face ID / Vân tay đã hết hạn. Vui lòng thực hiện lại."
      );
    }
    ch.usedAtUtc = now;
    em.flush();
    return ch;
  }

  OriginContext tryResolveOriginContext(HttpServletRequest httpReq) {
    try {
      return resolveOriginContext(httpReq);
    } catch (ResponseStatusException ignored) {
      return null;
    }
  }

  private OriginContext requireCompatibleOriginContext(HttpServletRequest httpReq) {
    OriginContext ctx = resolveOriginContext(httpReq);
    if (!ctx.compatible()) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Trình duyệt không hỗ trợ khóa sinh trắc học thiết bị qua địa chỉ IP hoặc HTTP thường. Vui lòng mở qua localhost hoặc liên kết HTTPS."
      );
    }
    return ctx;
  }

  private OriginContext resolveOriginContext(HttpServletRequest httpReq) {
    String candidate = null;
    if (httpReq != null) {
      String fwdOrigin = trimOrNull(httpReq.getHeader("X-Forwarded-Origin"));
      String originHdr = trimOrNull(httpReq.getHeader("Origin"));
      if (fwdOrigin != null) {
        candidate = fwdOrigin;
      } else if (originHdr != null) {
        candidate = originHdr;
      } else {
        String host = trimOrNull(httpReq.getHeader("X-Forwarded-Host"));
        String proto = trimOrNull(httpReq.getHeader("X-Forwarded-Proto"));
        if (host != null) {
          String scheme = proto != null ? proto.split(",")[0].trim() : "https";
          candidate = scheme + "://" + host.split(",")[0].trim();
        }
      }
    }
    if (candidate == null) {
      candidate = configuredBaseUrl != null && !configuredBaseUrl.isBlank()
        ? configuredBaseUrl
        : "http://localhost:5173";
    }
    return parseOriginContext(candidate);
  }

  private OriginContext parseOriginContext(String rawOrigin) {
    URI uri;
    try {
      uri = URI.create(rawOrigin.trim());
    } catch (Exception ex) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Origin WebAuthn không hợp lệ.");
    }
    String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
    String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
    int port = uri.getPort();
    if (scheme.isBlank() || host.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Origin WebAuthn không đầy đủ.");
    }
    String normalizedOrigin = scheme + "://" + host + (port != -1 ? ":" + port : "");
    boolean isIp = isIpLiteral(host);
    boolean isLocalhost = "localhost".equals(host) || host.endsWith(".localhost");
    boolean compatible = !isIp && ("https".equals(scheme) || ("http".equals(scheme) && isLocalhost));
    return new OriginContext(normalizedOrigin, host, compatible);
  }

  private boolean isIpLiteral(String host) {
    if (host.contains(":")) return true; // IPv6 bracketed or bare
    return IPV4_PATTERN.matcher(host).matches();
  }

  private void verifyClientData(
    byte[] clientDataBytes,
    String expectedType,
    WebAuthnChallengeEntity challenge
  ) {
    JsonNode node;
    try {
      node = json.readTree(clientDataBytes);
    } catch (Exception ex) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "clientDataJSON không đúng định dạng JSON."
      );
    }
    String type = node.path("type").asString("");
    String ch = node.path("challenge").asString("");
    String origin = node.path("origin").asString("");
    if (!expectedType.equals(type)) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Loại sự kiện WebAuthn không khớp."
      );
    }
    if (!MessageDigest.isEqual(
      ch.getBytes(StandardCharsets.UTF_8),
      challenge.challengeB64url.getBytes(StandardCharsets.UTF_8)
    )) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Mã thử thách WebAuthn không khớp."
      );
    }
    if (!challenge.expectedOrigin.equalsIgnoreCase(origin)) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Tên miền xác thực WebAuthn không khớp (" + origin + ")."
      );
    }
  }

  private record AuthDataParsed(
    long signCount,
    byte[] aaguid,
    byte[] credentialId,
    Map<Long, Object> coseKey,
    int coseAlgorithm
  ) {}

  private AuthDataParsed parseAndVerifyAuthData(
    byte[] authData,
    String rpId,
    boolean expectAttestedCredentialData
  ) {
    if (authData == null || authData.length < 37) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Dữ liệu authenticatorData không hợp lệ."
      );
    }
    byte[] expectedRpHash = sha256(rpId.getBytes(StandardCharsets.UTF_8));
    byte[] actualRpHash = Arrays.copyOfRange(authData, 0, 32);
    if (!MessageDigest.isEqual(expectedRpHash, actualRpHash)) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Mã băm tên miền (rpIdHash) không khớp."
      );
    }
    int flags = authData[32] & 0xFF;
    boolean userPresent = (flags & 0x01) != 0;
    boolean userVerified = (flags & 0x04) != 0;
    boolean attested = (flags & 0x40) != 0;
    if (!userPresent) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Chưa ghi nhận tương tác người dùng trên thiết bị (UP)."
      );
    }
    if (!userVerified) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Thiết bị chưa hoàn tất xác thực Face ID / Vân tay người dùng (UV)."
      );
    }

    long signCount =
      ((long) (authData[33] & 0xFF) << 24)
      | ((long) (authData[34] & 0xFF) << 16)
      | ((long) (authData[35] & 0xFF) << 8)
      | (long) (authData[36] & 0xFF);

    if (!expectAttestedCredentialData) {
      return new AuthDataParsed(signCount, null, null, null, 0);
    }
    if (!attested || authData.length < 55) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Dữ liệu đăng ký thiếu khóa chứng thực thiết bị (AT)."
      );
    }
    byte[] aaguid = Arrays.copyOfRange(authData, 37, 53);
    int credLen = ((authData[53] & 0xFF) << 8) | (authData[54] & 0xFF);
    if (credLen <= 0 || credLen > 256 || authData.length < 55 + credLen) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Độ dài credentialId trong authenticatorData không hợp lệ."
      );
    }
    byte[] credId = Arrays.copyOfRange(authData, 55, 55 + credLen);
    int coseOffset = 55 + credLen;
    if (coseOffset >= authData.length) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Thiếu khóa công khai COSE trong authenticatorData."
      );
    }
    Object rawCose = new CborReader(authData, coseOffset).readValue();
    Map<Long, Object> coseMap = toLongKeyMap(rawCose);
    long alg = asLong(coseMap.get(3L), 0L);
    if (alg != -7L && alg != -257L) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Thuật toán khóa thiết bị chưa được hỗ trợ (chỉ hỗ trợ ES256 / RS256)."
      );
    }
    return new AuthDataParsed(signCount, aaguid, credId, coseMap, (int) alg);
  }

  @SuppressWarnings("unchecked")
  private byte[] extractAuthDataFromAttestation(byte[] attestationBytes) {
    try {
      Object parsed = new CborReader(attestationBytes, 0).readValue();
      if (!(parsed instanceof Map<?, ?> map)) {
        throw new IllegalArgumentException("attestationObject is not a CBOR map");
      }
      Object authDataObj = ((Map<Object, Object>) map).get("authData");
      if (!(authDataObj instanceof byte[] authData)) {
        throw new IllegalArgumentException("Missing authData in attestationObject");
      }
      return authData;
    } catch (ResponseStatusException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Không thể giải mã chứng thực WebAuthn từ thiết bị."
      );
    }
  }

  private PublicKey coseToPublicKey(Map<Long, Object> cose) {
    long kty = asLong(cose.get(1L), 0L);
    long alg = asLong(cose.get(3L), 0L);
    try {
      if (kty == 2L && alg == -7L) {
        long crv = asLong(cose.get(-1L), 0L);
        if (crv != 1L) {
          throw new IllegalArgumentException("Only P-256 curve is supported for ES256");
        }
        byte[] x = asBytes(cose.get(-2L));
        byte[] y = asBytes(cose.get(-3L));
        if (x.length != 32 || y.length != 32) {
          throw new IllegalArgumentException("Invalid EC coordinate byte length");
        }
        AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
        params.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec ecSpec = params.getParameterSpec(ECParameterSpec.class);
        ECPoint point = new ECPoint(new BigInteger(1, x), new BigInteger(1, y));
        return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, ecSpec));
      }
      if (kty == 3L && alg == -257L) {
        byte[] n = asBytes(cose.get(-1L));
        byte[] e = asBytes(cose.get(-2L));
        return KeyFactory.getInstance("RSA").generatePublic(
          new RSAPublicKeySpec(new BigInteger(1, n), new BigInteger(1, e))
        );
      }
      throw new IllegalArgumentException("Unsupported COSE kty/alg");
    } catch (Exception ex) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Không thể khôi phục khóa công khai từ thiết bị."
      );
    }
  }

  private PublicKey decodeSpkiPublicKey(String spkiB64OrB64Url, int algCose) {
    try {
      String cleaned = spkiB64OrB64Url.trim();
      byte[] der = cleaned.contains("-") || cleaned.contains("_")
        ? decodeB64Url(cleaned, "publicKeySpkiBase64")
        : Base64.getDecoder().decode(cleaned);
      String keyAlg = algCose == -257 ? "RSA" : "EC";
      return KeyFactory.getInstance(keyAlg).generatePublic(new X509EncodedKeySpec(der));
    } catch (Exception ex) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Định dạng khóa công khai SPKI không hợp lệ."
      );
    }
  }

  private void verifySignature(
    String spkiB64,
    int algCose,
    byte[] signedData,
    byte[] signatureBytes
  ) {
    try {
      byte[] der = Base64.getDecoder().decode(spkiB64);
      String keyAlg = algCose == -257 ? "RSA" : "EC";
      String sigAlg = algCose == -257 ? "SHA256withRSA" : "SHA256withECDSA";
      PublicKey pubKey = KeyFactory.getInstance(keyAlg).generatePublic(new X509EncodedKeySpec(der));
      Signature sig = Signature.getInstance(sigAlg);
      sig.initVerify(pubKey);
      sig.update(signedData);
      if (!sig.verify(signatureBytes)) {
        throw new ResponseStatusException(
          HttpStatus.FORBIDDEN,
          "Chữ ký Face ID / Vân tay không hợp lệ."
        );
      }
    } catch (ResponseStatusException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ResponseStatusException(
        HttpStatus.FORBIDDEN,
        "Không thể xác minh chữ ký sinh trắc học thiết bị."
      );
    }
  }

  private static String randomChallengeB64Url() {
    byte[] bytes = new byte[32];
    SECURE_RANDOM.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private static byte[] sha256(byte[] input) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(input);
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static byte[] decodeB64Url(String raw, String field) {
    try {
      return Base64.getUrlDecoder().decode(raw.trim());
    } catch (IllegalArgumentException ex) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Giá trị Base64URL của " + field + " không hợp lệ."
      );
    }
  }

  private static Map<Long, Object> toLongKeyMap(Object obj) {
    if (!(obj instanceof Map<?, ?> rawMap)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khóa COSE không đúng định dạng.");
    }
    Map<Long, Object> out = new LinkedHashMap<>();
    for (Map.Entry<?, ?> e : rawMap.entrySet()) {
      if (e.getKey() instanceof Number n) {
        out.put(n.longValue(), e.getValue());
      }
    }
    return out;
  }

  private static long asLong(Object o, long fallback) {
    return o instanceof Number n ? n.longValue() : fallback;
  }

  private static byte[] asBytes(Object o) {
    if (!(o instanceof byte[] b)) {
      throw new IllegalArgumentException("Expected byte string in COSE key");
    }
    return b;
  }

  private static List<String> parseTransports(String csv) {
    if (csv == null || csv.isBlank()) return List.of("internal");
    List<String> out = new ArrayList<>();
    for (String part : csv.split(",")) {
      String trimmed = part.trim();
      if (!trimmed.isEmpty()) out.add(trimmed);
    }
    return out.isEmpty() ? List.of("internal") : out;
  }

  private static String formatUuidHex(byte[] aaguid) {
    if (aaguid == null || aaguid.length != 16) return null;
    ByteBuffer bb = ByteBuffer.wrap(aaguid);
    return new UUID(bb.getLong(), bb.getLong()).toString();
  }

  private static String cleanLabel(String label) {
    if (label == null || label.isBlank()) return "Thiết bị cá nhân";
    return label.trim();
  }

  private static String truncate(String s, int max) {
    if (s == null) return null;
    return s.length() <= max ? s : s.substring(0, max);
  }

  private static boolean isBlank(String s) {
    return s == null || s.isBlank();
  }

  private static String trimOrNull(String s) {
    if (s == null) return null;
    String t = s.trim();
    return t.isEmpty() ? null : t;
  }

  /**
   * Minimal RFC 8949 CBOR reader covering integers, byte strings, UTF-8 text,
   * arrays, maps, booleans, and null required for WebAuthn attestationObject & COSE keys.
   */
  private static final class CborReader {
    private final byte[] data;
    private int pos;

    CborReader(byte[] data, int offset) {
      this.data = data;
      this.pos = offset;
    }

    Object readValue() {
      if (pos >= data.length) {
        throw new IllegalArgumentException("Unexpected end of CBOR");
      }
      int initial = data[pos++] & 0xFF;
      int major = initial >> 5;
      int ai = initial & 0x1F;
      return switch (major) {
        case 0 -> readLength(ai);
        case 1 -> -1L - readLength(ai);
        case 2 -> readBytes((int) readLength(ai));
        case 3 -> new String(readBytes((int) readLength(ai)), StandardCharsets.UTF_8);
        case 4 -> readArray((int) readLength(ai));
        case 5 -> readMap((int) readLength(ai));
        case 6 -> {
          readLength(ai);
          yield readValue();
        }
        case 7 -> switch (ai) {
          case 20 -> Boolean.FALSE;
          case 21 -> Boolean.TRUE;
          case 22, 23 -> null;
          default -> throw new IllegalArgumentException("Unsupported CBOR simple value: " + ai);
        };
        default -> throw new IllegalArgumentException("Unsupported CBOR major type: " + major);
      };
    }

    private long readLength(int ai) {
      if (ai < 24) return ai;
      if (ai == 24) {
        return readByte() & 0xFFL;
      }
      if (ai == 25) {
        return ((long) (readByte() & 0xFF) << 8) | (readByte() & 0xFFL);
      }
      if (ai == 26) {
        return ((long) (readByte() & 0xFF) << 24)
          | ((long) (readByte() & 0xFF) << 16)
          | ((long) (readByte() & 0xFF) << 8)
          | (readByte() & 0xFFL);
      }
      if (ai == 27) {
        long val = 0;
        for (int i = 0; i < 8; i++) {
          val = (val << 8) | (readByte() & 0xFFL);
        }
        return val;
      }
      throw new IllegalArgumentException("Unsupported CBOR length info: " + ai);
    }

    private int readByte() {
      if (pos >= data.length) throw new IllegalArgumentException("Unexpected EOF in CBOR");
      return data[pos++] & 0xFF;
    }

    private byte[] readBytes(int len) {
      if (len < 0 || pos + len > data.length) {
        throw new IllegalArgumentException("Invalid CBOR byte length: " + len);
      }
      byte[] slice = Arrays.copyOfRange(data, pos, pos + len);
      pos += len;
      return slice;
    }

    private List<Object> readArray(int len) {
      List<Object> list = new ArrayList<>(Math.min(len, 64));
      for (int i = 0; i < len; i++) {
        list.add(readValue());
      }
      return list;
    }

    private Map<Object, Object> readMap(int len) {
      Map<Object, Object> map = new LinkedHashMap<>();
      for (int i = 0; i < len; i++) {
        Object k = readValue();
        Object v = readValue();
        map.put(k, v);
      }
      return map;
    }
  }
}
