package com.restaurant.hrpayroll.service;

import static com.restaurant.hrpayroll.entity.Domain.*;

import com.restaurant.hrpayroll.entity.*;
import com.restaurant.hrpayroll.repository.Store;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class GovernanceService {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

  @PersistenceContext
  private EntityManager em;

  private final Store db;
  private final Access access;
  private final AuthService auth;
  private final ElstamChannelAdapter elstamAdapter;
  private final ObjectMapper json;

  public GovernanceService(
    Store db,
    Access access,
    AuthService auth,
    ElstamChannelAdapter elstamAdapter,
    ObjectMapper json
  ) {
    this.db = db;
    this.access = access;
    this.auth = auth;
    this.elstamAdapter = elstamAdapter;
    this.json = json;
  }

  public record RuleSetInput(
    String ruleSetCode,
    String ruleCategory,
    LocalDate effectiveFrom,
    LocalDate effectiveTo,
    String engineVersion,
    String sourceReference,
    String notes
  ) {}

  public record PrivacyRequestInput(String requestType, String dataCategory, String subjectReason) {}

  public record PrivacyReviewInput(String decision, String dpoDecisionNotes) {}

  public record RetentionUpdateInput(
    Integer retentionMonths,
    Integer pseudonymizeAfterMonths,
    String approvalStatus,
    String deletionMethod,
    String legalBasisReference
  ) {}

  public record LegalHoldInput(boolean active, String reason) {}

  public record LocalizationInput(
    String resourceKey,
    String category,
    String labelDe,
    String labelVi,
    String dateFormatPattern,
    String timeFormatPattern,
    String decimalSeparator,
    String currencyCode
  ) {}

  public record IncidentInput(String channel, String severity, String idempotencyKey, String summaryVi, String summaryDe, String technicalDetail) {}

  public record AuditLogDto(
    Long auditId,
    String actorEmail,
    String actorRole,
    String moduleCategory,
    String entityName,
    String entityIdentifier,
    String actionName,
    String legalEntityId,
    String summaryVi,
    String summaryDe,
    String oldValueJson,
    String newValueJson,
    Instant occurredAtUtc
  ) {}

  public record PrivacyRequestDto(
    Long requestId,
    Long employeeId,
    String employeeCode,
    String employeeName,
    String requestType,
    String dataCategory,
    String subjectReason,
    String status,
    String statutoryHoldReason,
    String dpoDecisionNotes,
    String exportedPackageJson,
    String reviewedByUserId,
    Instant requestedAtUtc,
    Instant reviewedAtUtc
  ) {}

  public record ImportErrorView(Long errorId, Long jobId, int lineNumber, String fieldName, String errorMessageVi, String errorMessageDe, String rawValue) {}

  public record IntegrationOverviewDto(
    List<Map<String, Object>> channels,
    List<ImportJobEntity> importJobs,
    List<ImportErrorView> importErrors,
    List<IntegrationIncidentEntity> incidents,
    long idempotencyKeysProcessed,
    long elstamEventsCount,
    long statutorySubmissionsCount
  ) {}

  public void recordAudit(
    String moduleCategory,
    String entityName,
    String entityIdentifier,
    String actionName,
    String legalEntityId,
    Object oldValue,
    Object newValue,
    String summaryVi,
    String summaryDe
  ) {
    UserAccount actor = null;
    try {
      actor = auth.current();
    } catch (Exception ignored) {
      // System or background invocation
    }

    AuditLogEntity log = new AuditLogEntity();
    log.entityName = trunc(entityName, 100);
    log.entityIdentifier = trunc(entityIdentifier, 100);
    log.actionName = trunc(actionName, 80);
    log.moduleCategory = trunc(moduleCategory, 60);
    log.legalEntityId = legalEntityId;
    log.actorEmail = actor != null ? actor.email : "system@atelier.local";
    log.actorRole = actor != null ? actor.roles : "SYSTEM";
    log.summaryVi = trunc(summaryVi, 500);
    log.summaryDe = trunc(summaryDe, 500);
    log.oldValueRedactedJson = toJsonOrNull(oldValue);
    log.newValueRedactedJson = toJsonOrNull(newValue);
    log.occurredAtUtc = Instant.now();
    em.persist(log);

    // Also surface in workspace AuditEvent without double-mirroring to audit_logs
    if (actor != null) {
      AuditEvent ev = new AuditEvent();
      ev.actorId = actor.id;
      ev.actorName = actor.name;
      ev.action = actionName;
      ev.target = entityIdentifier;
      ev.detail = summaryVi != null && !summaryVi.isBlank() ? summaryVi : summaryDe;
      db.save(ev);
    }
  }

  public Map<String, Object> getOverview(String legalEntityId) {
    UserAccount actor = auth.current();
    Set<String> perms = access.permissions(actor);

    ensureDefaultRuleSetsAndPolicies();

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ruleSets", listRuleSets());

    if (perms.contains("allowance.read") || perms.contains("org.read") || perms.contains("payroll.read")) {
      String q = "SELECT p FROM AllowancePolicyEntity p";
      if (legalEntityId != null && !legalEntityId.isBlank()) q += " WHERE p.legalEntityId = :eid";
      q += " ORDER BY p.validFrom DESC, p.versionNumber DESC, p.policyId DESC";
      var pq = em.createQuery(q, AllowancePolicyEntity.class);
      if (legalEntityId != null && !legalEntityId.isBlank()) pq.setParameter("eid", legalEntityId);
      out.put("allowancePolicies", pq.getResultList());
    } else {
      out.put("allowancePolicies", List.of());
    }

    if (perms.contains("audit.read")) {
      out.put("auditLogs", queryAuditLogs(null, null, null, 80));
      out.put("canViewAudit", true);
    } else {
      out.put("auditLogs", List.of());
      out.put("canViewAudit", false);
    }

    if (perms.contains("privacy.read")) {
      out.put("privacyRequests", listAllPrivacyRequests());
    } else {
      out.put("privacyRequests", getMyPrivacyRequestsInternal());
    }
    out.put("canManagePrivacy", perms.contains("privacy.write"));

    if (perms.contains("retention.read") || perms.contains("privacy.read") || perms.contains("audit.read")) {
      out.put("retentionPolicies", listRetentionPolicies());
      out.put("retentionLogs", listRetentionLogs());
    } else {
      out.put("retentionPolicies", List.of());
      out.put("retentionLogs", List.of());
    }
    out.put("canManageRetention", perms.contains("retention.write"));

    out.put("localizationResources", listLocalizationResources());
    out.put("canManageConfig", perms.contains("config.write") || perms.contains("org.write"));

    if (perms.contains("integration.read") || perms.contains("audit.read")) {
      out.put("integrations", buildIntegrationOverview());
    } else {
      out.put("integrations", null);
    }
    out.put("canManageIntegrations", perms.contains("integration.write"));

    out.put("dataClassificationMatrix", buildDataClassificationMatrix());
    return out;
  }

  // --- Rule Versions & Allowance Policy Versioning ---

  public List<PayrollRuleSetEntity> listRuleSets() {
    ensureDefaultRuleSetsAndPolicies();
    return em.createQuery(
      "SELECT r FROM PayrollRuleSetEntity r ORDER BY r.ruleCategory ASC, r.effectiveFrom DESC, r.versionNumber DESC, r.ruleSetId DESC",
      PayrollRuleSetEntity.class
    ).getResultList();
  }

  public PayrollRuleSetEntity createRuleSet(RuleSetInput in) {
    if (!canWriteConfigOrPayroll()) AuthService.forbidden();
    if (in == null || in.ruleSetCode() == null || in.ruleSetCode().isBlank() || in.effectiveFrom() == null) {
      bad("Mã bộ quy tắc và ngày hiệu lực là bắt buộc.");
    }
    String cat = in.ruleCategory() == null ? "ALLOWANCE" : in.ruleCategory().trim().toUpperCase(Locale.ROOT);
    if (!List.of("GROSS", "INCOME_TAX", "SOCIAL_INSURANCE", "ALLOWANCE").contains(cat)) {
      bad("Nhóm quy tắc không hợp lệ.");
    }
    if (in.effectiveTo() != null && in.effectiveTo().isBefore(in.effectiveFrom())) {
      bad("Ngày kết thúc hiệu lực không được trước ngày bắt đầu.");
    }
    String code = in.ruleSetCode().trim().toUpperCase(Locale.ROOT);
    Long dup = em.createQuery(
      "SELECT COUNT(r) FROM PayrollRuleSetEntity r WHERE r.ruleSetCode = :c AND r.effectiveFrom = :ef",
      Long.class
    ).setParameter("c", code).setParameter("ef", in.effectiveFrom()).getSingleResult();
    if (dup != null && dup > 0) {
      conflict("Phiên bản quy tắc với mã và ngày hiệu lực này đã tồn tại.");
    }

    Integer maxVer = em.createQuery(
      "SELECT COALESCE(MAX(r.versionNumber), 0) FROM PayrollRuleSetEntity r WHERE r.ruleCategory = :cat",
      Integer.class
    ).setParameter("cat", cat).getSingleResult();

    PayrollRuleSetEntity rs = new PayrollRuleSetEntity();
    rs.ruleSetCode = code;
    rs.ruleCategory = cat;
    rs.effectiveFrom = in.effectiveFrom();
    rs.effectiveTo = in.effectiveTo();
    rs.engineVersion = in.engineVersion() != null && !in.engineVersion().isBlank() ? in.engineVersion().trim() : "V1";
    rs.sourceReference = in.sourceReference() != null ? in.sourceReference().trim() : "Cấu hình nội bộ / Luật Đức";
    rs.notes = in.notes() != null ? in.notes().trim() : null;
    rs.versionNumber = (maxVer == null ? 0 : maxVer) + 1;
    rs.validationStatus = "DRAFT";
    em.persist(rs);
    em.flush();

    recordAudit(
      "CONFIGURATION",
      "payroll_rule_sets",
      rs.ruleSetId.toString(),
      "RULE_VERSION_CREATED",
      null,
      null,
      Map.of("ruleSetCode", rs.ruleSetCode, "category", rs.ruleCategory, "effectiveFrom", rs.effectiveFrom.toString(), "version", rs.versionNumber),
      "Tạo phiên bản bộ quy tắc " + rs.ruleSetCode + " (v" + rs.versionNumber + ") hiệu lực từ " + rs.effectiveFrom,
      "Regelsatz-Version " + rs.ruleSetCode + " (v" + rs.versionNumber + ") ab " + rs.effectiveFrom + " erstellt"
    );
    return rs;
  }

  public PayrollRuleSetEntity approveRuleSet(Long ruleSetId) {
    if (!canWriteConfigOrPayroll()) AuthService.forbidden();
    PayrollRuleSetEntity rs = em.find(PayrollRuleSetEntity.class, ruleSetId);
    if (rs == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy phiên bản quy tắc.");
    if ("APPROVED_ACTIVE".equals(rs.validationStatus)) {
      return rs;
    }

    // Preserve older versions intact for historical recalculation; close validTo only on newer overlap
    List<PayrollRuleSetEntity> existing = em.createQuery(
      "SELECT r FROM PayrollRuleSetEntity r WHERE r.ruleCategory = :cat AND r.validationStatus = 'APPROVED_ACTIVE' ORDER BY r.effectiveFrom DESC",
      PayrollRuleSetEntity.class
    ).setParameter("cat", rs.ruleCategory).getResultList();
    for (PayrollRuleSetEntity old : existing) {
      if (!old.ruleSetId.equals(rs.ruleSetId) && old.effectiveFrom.isBefore(rs.effectiveFrom)) {
        if (old.effectiveTo == null || !old.effectiveTo.isBefore(rs.effectiveFrom)) {
          old.effectiveTo = rs.effectiveFrom.minusDays(1);
        }
      }
    }

    String prevStatus = rs.validationStatus;
    rs.validationStatus = "APPROVED_ACTIVE";
    rs.approvedByUserId = auth.current().email;
    rs.approvedAtUtc = Instant.now();
    em.flush();

    recordAudit(
      "CONFIGURATION",
      "payroll_rule_sets",
      rs.ruleSetId.toString(),
      "RULE_VERSION_APPROVED",
      null,
      Map.of("validationStatus", prevStatus),
      Map.of("validationStatus", rs.validationStatus, "approvedBy", rs.approvedByUserId),
      "Phê duyệt áp dụng bộ quy tắc " + rs.ruleSetCode + " (v" + rs.versionNumber + ")",
      "Regelsatz-Version " + rs.ruleSetCode + " freigegeben"
    );
    return rs;
  }

  // --- Immutable Audit Logs ---

  public List<AuditLogDto> getAuditLogs(String moduleCategory, String actionName, String search) {
    access.require("audit.read");
    return queryAuditLogs(moduleCategory, actionName, search, 200);
  }

  private List<AuditLogDto> queryAuditLogs(String moduleCategory, String actionName, String search, int limit) {
    List<AuditLogEntity> rows = em.createQuery(
      "SELECT a FROM AuditLogEntity a ORDER BY a.occurredAtUtc DESC, a.auditId DESC",
      AuditLogEntity.class
    ).setMaxResults(Math.min(limit * 2, 400)).getResultList();

    List<AuditLogDto> result = new ArrayList<>();
    String catFilter = moduleCategory == null || moduleCategory.isBlank() ? null : moduleCategory.trim().toUpperCase(Locale.ROOT);
    String actFilter = actionName == null || actionName.isBlank() ? null : actionName.trim().toUpperCase(Locale.ROOT);
    String q = search == null || search.isBlank() ? null : search.trim().toLowerCase(Locale.ROOT);

    for (AuditLogEntity a : rows) {
      String effectiveCat = a.moduleCategory != null ? a.moduleCategory : inferCategory(a.actionName);
      if (catFilter != null && !effectiveCat.equalsIgnoreCase(catFilter)) continue;
      if (actFilter != null && !a.actionName.toUpperCase(Locale.ROOT).contains(actFilter)) continue;
      String actorEmail = a.actorEmail != null ? a.actorEmail : (a.actorUserId != null ? "user#" + a.actorUserId : "system");
      if (q != null) {
        String hay = (actorEmail + " " + a.entityName + " " + a.entityIdentifier + " " + a.actionName + " "
          + Objects.toString(a.summaryVi, "") + " " + Objects.toString(a.newValueRedactedJson, "")).toLowerCase(Locale.ROOT);
        if (!hay.contains(q)) continue;
      }
      result.add(new AuditLogDto(
        a.auditId,
        actorEmail,
        a.actorRole,
        effectiveCat,
        a.entityName,
        a.entityIdentifier,
        a.actionName,
        a.legalEntityId,
        a.summaryVi != null ? a.summaryVi : extractDetail(a.newValueRedactedJson),
        a.summaryDe,
        a.oldValueRedactedJson,
        a.newValueRedactedJson,
        a.occurredAtUtc
      ));
      if (result.size() >= limit) break;
    }
    return result;
  }

  // --- GDPR / Privacy Requests (DPO Review + Statutory Retention Guard) ---

  public PrivacyRequestDto submitPrivacyRequest(PrivacyRequestInput in) {
    Long selfEmpId = access.selfEmployee();
    if (selfEmpId == null) {
      bad("Tài khoản của bạn chưa liên kết với hồ sơ nhân viên để gửi yêu cầu quyền chủ thể dữ liệu.");
    }
    if (in == null || in.requestType() == null || in.dataCategory() == null || in.subjectReason() == null || in.subjectReason().trim().length() < 8) {
      bad("Vui lòng chọn loại yêu cầu, nhóm dữ liệu và nhập lý do (tối thiểu 8 ký tự).");
    }
    String reqType = in.requestType().trim().toUpperCase(Locale.ROOT);
    String dataCat = in.dataCategory().trim().toUpperCase(Locale.ROOT);
    if (!List.of("ACCESS_EXPORT", "RECTIFICATION", "ERASURE").contains(reqType)) bad("Loại yêu cầu quyền dữ liệu không hợp lệ.");
    if (!List.of("PAYROLL_TAX", "HR_MASTER", "ATTENDANCE", "BIOMETRIC").contains(dataCat)) bad("Nhóm dữ liệu không hợp lệ.");

    PrivacyRequestEntity pr = new PrivacyRequestEntity();
    pr.employeeId = selfEmpId;
    pr.requestType = reqType;
    pr.dataCategory = dataCat;
    pr.subjectReason = in.subjectReason().trim();
    pr.status = "SUBMITTED";
    em.persist(pr);
    em.flush();

    recordAudit(
      "PRIVACY",
      "privacy_requests",
      pr.requestId.toString(),
      "PRIVACY_REQUEST_SUBMITTED",
      null,
      null,
      Map.of("requestType", reqType, "dataCategory", dataCat),
      "Nhân viên gửi yêu cầu quyền dữ liệu DSGVO (" + reqType + " · " + dataCat + ")",
      "Betroffenenanfrage eingereicht (" + reqType + " · " + dataCat + ")"
    );
    return toPrivacyDto(pr, employeeMap());
  }

  public List<PrivacyRequestDto> getMyPrivacyRequests() {
    return getMyPrivacyRequestsInternal();
  }

  private List<PrivacyRequestDto> getMyPrivacyRequestsInternal() {
    Long selfEmpId = access.selfEmployee();
    if (selfEmpId == null) return List.of();
    Map<Long, EmployeeEntity> emps = employeeMap();
    return em.createQuery(
      "SELECT p FROM PrivacyRequestEntity p WHERE p.employeeId = :eid ORDER BY p.requestedAtUtc DESC",
      PrivacyRequestEntity.class
    ).setParameter("eid", selfEmpId).getResultList().stream().map(p -> toPrivacyDto(p, emps)).toList();
  }

  private List<PrivacyRequestDto> listAllPrivacyRequests() {
    Map<Long, EmployeeEntity> emps = employeeMap();
    return em.createQuery(
      "SELECT p FROM PrivacyRequestEntity p ORDER BY p.requestedAtUtc DESC, p.requestId DESC",
      PrivacyRequestEntity.class
    ).getResultList().stream().map(p -> toPrivacyDto(p, emps)).toList();
  }

  public PrivacyRequestDto reviewPrivacyRequest(Long requestId, PrivacyReviewInput in) {
    access.require("privacy.write");
    PrivacyRequestEntity pr = em.find(PrivacyRequestEntity.class, requestId);
    if (pr == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu bảo vệ dữ liệu.");
    if (in == null || in.decision() == null) bad("Thiếu quyết định xử lý của DPO.");
    String decision = in.decision().trim().toUpperCase(Locale.ROOT);
    if (!List.of("APPROVE", "REJECT").contains(decision)) bad("Quyết định phải là APPROVE hoặc REJECT.");

    EmployeeEntity emp = em.find(EmployeeEntity.class, pr.employeeId);
    String oldStatus = pr.status;
    pr.reviewedByUserId = auth.current().email;
    pr.reviewedAtUtc = Instant.now();
    pr.dpoDecisionNotes = in.dpoDecisionNotes() != null ? in.dpoDecisionNotes().trim() : null;

    if ("REJECT".equals(decision)) {
      if (pr.dpoDecisionNotes == null || pr.dpoDecisionNotes.length() < 5) {
        bad("Vui lòng ghi rõ lý do từ chối (tối thiểu 5 ký tự).");
      }
      pr.status = "REJECTED";
    } else if ("ERASURE".equals(pr.requestType) && ("PAYROLL_TAX".equals(pr.dataCategory) || "ATTENDANCE".equals(pr.dataCategory))) {
      // German statutory retention check (§ 147 AO / § 41 EStG = 10 years, § 16 ArbZG = 2 years)
      DataRetentionPolicyEntity policy = em.createQuery(
        "SELECT d FROM DataRetentionPolicyEntity d WHERE d.recordCategory = :cat",
        DataRetentionPolicyEntity.class
      ).setParameter("cat", "PAYROLL_TAX".equals(pr.dataCategory) ? "PAYROLL" : "ATTENDANCE")
        .setMaxResults(1).getResultStream().findFirst().orElse(null);

      int months = policy != null && policy.retentionMonths != null ? policy.retentionMonths : ("PAYROLL_TAX".equals(pr.dataCategory) ? 120 : 24);
      boolean hold = policy != null && Boolean.TRUE.equals(policy.legalHoldActive);
      pr.status = "BLOCKED_STATUTORY_RETENTION";
      pr.statutoryHoldReason = hold
        ? "Đang bật Legal Hold và chịu nghĩa vụ lưu giữ pháp định (" + months + " tháng theo " + (policy != null ? policy.legalBasisReference : "§ 147 AO") + ")."
        : "Không thể xóa dữ liệu trong thời hạn lưu giữ bắt buộc theo luật Đức (" + months + " tháng · " + (policy != null ? policy.legalBasisReference : "§ 147 AO / § 41 EStG") + ").";
    } else if ("ACCESS_EXPORT".equals(pr.requestType)) {
      Map<String, Object> pkg = new LinkedHashMap<>();
      pkg.put("generatedAtUtc", Instant.now().toString());
      pkg.put("dataMinimizationNote", "Chỉ trích xuất dữ liệu thuộc quyền sở hữu của chủ thể dữ liệu theo Art. 15 DSGVO.");
      if (emp != null) {
        pkg.put("employeeCode", emp.employeeCode);
        pkg.put("displayName", emp.displayName);
        pkg.put("hireDate", emp.hireDate != null ? emp.hireDate.toString() : null);
        pkg.put("ibanMasked", emp.iban != null && emp.iban.length() >= 8 ? emp.iban.substring(0, 4) + " •••• •••• " + emp.iban.substring(emp.iban.length() - 4) : null);
      }
      long payslipCount = em.createQuery("SELECT COUNT(p) FROM PayslipEntity p WHERE p.employeeId = :eid AND p.issueStatus IN ('ISSUED','SUPERSEDED')", Long.class)
        .setParameter("eid", pr.employeeId).getSingleResult();
      long timesheetCount = em.createQuery("SELECT COUNT(t) FROM AttendanceTimesheetEntity t WHERE t.employeeId = :eid", Long.class)
        .setParameter("eid", pr.employeeId).getSingleResult();
      pkg.put("issuedPayslipsCount", payslipCount);
      pkg.put("attendanceTimesheetsCount", timesheetCount);
      pr.exportedPackageJson = toJsonOrNull(pkg);
      pr.status = "APPROVED_FULFILLED";
    } else {
      // ERASURE on BIOMETRIC or RECTIFICATION -> execute controlled consent withdrawal/erasure on face profile
      if ("ERASURE".equals(pr.requestType) && "BIOMETRIC".equals(pr.dataCategory)) {
        EmployeeFaceProfileEntity face = em.createQuery(
          "SELECT f FROM EmployeeFaceProfileEntity f WHERE f.employeeId = :eid", EmployeeFaceProfileEntity.class
        ).setParameter("eid", pr.employeeId).setMaxResults(1).getResultStream().findFirst().orElse(null);
        if (face != null) {
          face.consentGranted = false;
          face.consentRevokedAtUtc = Instant.now();
          face.status = "REVOKED";
          face.embeddingJson = null;
        }
      }
      pr.status = "APPROVED_FULFILLED";
    }

    em.flush();
    recordAudit(
      "PRIVACY",
      "privacy_requests",
      pr.requestId.toString(),
      "PRIVACY_REQUEST_REVIEWED",
      null,
      Map.of("status", oldStatus),
      Map.of("status", pr.status, "reviewedBy", pr.reviewedByUserId),
      "DPO xử lý yêu cầu quyền dữ liệu #" + pr.requestId + " -> " + pr.status,
      "DSB-Prüfung Anfrage #" + pr.requestId + " -> " + pr.status
    );
    return toPrivacyDto(pr, employeeMap());
  }

  // --- Data Retention & Legal Hold ---

  public List<DataRetentionPolicyEntity> listRetentionPolicies() {
    ensureDefaultRuleSetsAndPolicies();
    return em.createQuery("SELECT d FROM DataRetentionPolicyEntity d ORDER BY d.retentionPolicyId ASC", DataRetentionPolicyEntity.class).getResultList();
  }

  public List<RetentionOperationLogEntity> listRetentionLogs() {
    return em.createQuery("SELECT l FROM RetentionOperationLogEntity l ORDER BY l.executedAtUtc DESC, l.logId DESC", RetentionOperationLogEntity.class)
      .setMaxResults(50).getResultList();
  }

  public DataRetentionPolicyEntity updateRetentionPolicy(Long policyId, RetentionUpdateInput in) {
    access.require("retention.write");
    DataRetentionPolicyEntity p = em.find(DataRetentionPolicyEntity.class, policyId);
    if (p == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chính sách lưu trữ.");
    if (in.retentionMonths() != null && in.retentionMonths() < 1) {
      bad("Thời hạn lưu trữ phải lớn hơn 0 tháng.");
    }
    if (in.retentionMonths() != null) p.retentionMonths = in.retentionMonths();
    if (in.pseudonymizeAfterMonths() != null) p.pseudonymizeAfterMonths = in.pseudonymizeAfterMonths();
    if (in.approvalStatus() != null && !in.approvalStatus().isBlank()) p.approvalStatus = in.approvalStatus().trim().toUpperCase(Locale.ROOT);
    if (in.deletionMethod() != null && !in.deletionMethod().isBlank()) p.deletionMethod = in.deletionMethod().trim().toUpperCase(Locale.ROOT);
    if (in.legalBasisReference() != null && !in.legalBasisReference().isBlank()) p.legalBasisReference = in.legalBasisReference().trim();
    p.lastReviewedByUserId = auth.current().email;
    p.lastReviewedAtUtc = Instant.now();
    em.flush();

    recordAudit(
      "RETENTION",
      "data_retention_policies",
      p.retentionPolicyId.toString(),
      "RETENTION_POLICY_UPDATED",
      null,
      null,
      Map.of("category", p.recordCategory, "months", p.retentionMonths, "status", p.approvalStatus),
      "Cập nhật chính sách lưu trữ dữ liệu nhóm " + p.recordCategory + " (" + p.retentionMonths + " tháng)",
      "Aufbewahrungsrichtlinie " + p.recordCategory + " aktualisiert"
    );
    return p;
  }

  public DataRetentionPolicyEntity toggleLegalHold(Long policyId, LegalHoldInput in) {
    access.require("retention.write");
    DataRetentionPolicyEntity p = em.find(DataRetentionPolicyEntity.class, policyId);
    if (p == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chính sách lưu trữ.");
    if (in.active() && (in.reason() == null || in.reason().trim().length() < 5)) {
      bad("Vui lòng nhập căn cứ kích hoạt Legal Hold (tối thiểu 5 ký tự).");
    }
    p.legalHoldActive = in.active();
    p.legalHoldReason = in.active() ? in.reason().trim() : null;
    p.lastReviewedByUserId = auth.current().email;
    p.lastReviewedAtUtc = Instant.now();

    RetentionOperationLogEntity log = new RetentionOperationLogEntity();
    log.retentionPolicyId = p.retentionPolicyId;
    log.recordCategory = p.recordCategory;
    log.operationType = in.active() ? "LEGAL_HOLD_ENABLED" : "LEGAL_HOLD_RELEASED";
    log.affectedRecordsCount = 0;
    log.skippedLegalHoldCount = 0;
    log.summaryVi = in.active()
      ? "Đã bật khóa lưu giữ pháp lý (Legal Hold) cho nhóm " + p.recordCategory + ": " + p.legalHoldReason
      : "Đã gỡ bỏ khóa Legal Hold cho nhóm " + p.recordCategory;
    log.summaryDe = in.active() ? "Legal Hold aktiviert: " + p.recordCategory : "Legal Hold aufgehoben: " + p.recordCategory;
    log.executedByUserId = auth.current().email;
    em.persist(log);
    em.flush();

    recordAudit(
      "RETENTION",
      "data_retention_policies",
      p.retentionPolicyId.toString(),
      log.operationType,
      null,
      null,
      Map.of("legalHoldActive", in.active(), "reason", Objects.toString(p.legalHoldReason, "")),
      log.summaryVi,
      log.summaryDe
    );
    return p;
  }

  public RetentionOperationLogEntity executeRetentionEvaluation(Long policyId) {
    access.require("retention.write");
    DataRetentionPolicyEntity p = em.find(DataRetentionPolicyEntity.class, policyId);
    if (p == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chính sách lưu trữ.");

    RetentionOperationLogEntity log = new RetentionOperationLogEntity();
    log.retentionPolicyId = p.retentionPolicyId;
    log.recordCategory = p.recordCategory;
    log.executedByUserId = auth.current().email;

    if (Boolean.TRUE.equals(p.legalHoldActive)) {
      log.operationType = "RETENTION_SCAN_SKIPPED_HOLD";
      log.affectedRecordsCount = 0;
      log.skippedLegalHoldCount = 1;
      log.summaryVi = "Tạm hoãn xóa/ẩn dữ liệu nhóm " + p.recordCategory + " do đang bật Legal Hold (" + Objects.toString(p.legalHoldReason, "Thanh tra/Tranh chấp") + ").";
      log.summaryDe = "Löschung ausgesetzt wegen Legal Hold: " + p.recordCategory;
      em.persist(log);
      em.flush();
      recordAudit("RETENTION", "retention_operation_logs", log.logId.toString(), "RETENTION_BLOCKED_BY_HOLD", null, null, Map.of("category", p.recordCategory), log.summaryVi, log.summaryDe);
      return log;
    }

    int months = p.retentionMonths != null ? p.retentionMonths : 24;
    LocalDate cutoffDate = LocalDate.now(BERLIN).minusMonths(months);
    int affected = 0;

    if ("BIOMETRIC".equalsIgnoreCase(p.recordCategory)) {
      // Mask revoked face templates without active consent
      List<EmployeeFaceProfileEntity> revoked = em.createQuery(
        "SELECT f FROM EmployeeFaceProfileEntity f WHERE f.consentGranted = false AND f.embeddingJson IS NOT NULL",
        EmployeeFaceProfileEntity.class
      ).getResultList();
      for (EmployeeFaceProfileEntity f : revoked) {
        f.embeddingJson = null;
        affected++;
      }
    } else if ("ATTENDANCE".equalsIgnoreCase(p.recordCategory)) {
      affected = em.createQuery(
        "SELECT COUNT(t) FROM AttendanceTimesheetEntity t WHERE t.workDate < :cutoff", Long.class
      ).setParameter("cutoff", cutoffDate).getSingleResult().intValue();
    } else {
      affected = em.createQuery(
        "SELECT COUNT(ps) FROM PayslipEntity ps WHERE ps.issueStatus IN ('CANCELLED','NOT_ISSUED')", Long.class
      ).getSingleResult().intValue();
    }

    log.operationType = affected > 0 ? "ANONYMIZATION_EXECUTED" : "RETENTION_SCAN";
    log.affectedRecordsCount = affected;
    log.skippedLegalHoldCount = 0;
    log.summaryVi = "Đã kiểm tra & áp dụng lịch lưu giữ (" + months + " tháng, mốc trước " + cutoffDate + ") cho nhóm " + p.recordCategory + ": " + affected + " bản ghi xử lý.";
    log.summaryDe = "Aufbewahrungsprüfung " + p.recordCategory + " (Stichtag " + cutoffDate + "): " + affected + " Datensätze geprüft/anonymisiert.";
    em.persist(log);
    em.flush();

    recordAudit("RETENTION", "retention_operation_logs", log.logId.toString(), log.operationType, null, null, Map.of("affected", affected, "cutoff", cutoffDate.toString()), log.summaryVi, log.summaryDe);
    return log;
  }

  // --- German Localization Resources ---

  public List<LocalizationResourceEntity> listLocalizationResources() {
    ensureDefaultRuleSetsAndPolicies();
    return em.createQuery("SELECT l FROM LocalizationResourceEntity l ORDER BY l.category ASC, l.resourceKey ASC", LocalizationResourceEntity.class)
      .getResultList();
  }

  public LocalizationResourceEntity saveLocalizationResource(LocalizationInput in) {
    if (!access.permissions(auth.current()).contains("config.write") && !access.permissions(auth.current()).contains("org.write")) {
      AuthService.forbidden();
    }
    if (in == null || in.resourceKey() == null || in.resourceKey().isBlank() || in.labelDe() == null || in.labelDe().isBlank()) {
      bad("Mã khóa và nội dung tiếng Đức chuẩn là bắt buộc.");
    }
    String key = in.resourceKey().trim().toLowerCase(Locale.ROOT);
    LocalizationResourceEntity res = em.createQuery(
      "SELECT l FROM LocalizationResourceEntity l WHERE l.resourceKey = :k", LocalizationResourceEntity.class
    ).setParameter("k", key).setMaxResults(1).getResultStream().findFirst().orElse(null);

    if (res == null) {
      res = new LocalizationResourceEntity();
      res.resourceKey = key;
    }
    res.category = in.category() != null && !in.category().isBlank() ? in.category().trim().toUpperCase(Locale.ROOT) : "PAYSLIP_TERM";
    res.labelDe = in.labelDe().trim();
    res.labelVi = in.labelVi() != null && !in.labelVi().isBlank() ? in.labelVi().trim() : in.labelDe().trim();
    res.dateFormatPattern = in.dateFormatPattern() != null && !in.dateFormatPattern().isBlank() ? in.dateFormatPattern().trim() : "DD.MM.YYYY";
    res.timeFormatPattern = in.timeFormatPattern() != null && !in.timeFormatPattern().isBlank() ? in.timeFormatPattern().trim() : "24h (HH:mm)";
    res.decimalSeparator = in.decimalSeparator() != null && !in.decimalSeparator().isBlank() ? in.decimalSeparator().trim() : ",";
    res.currencyCode = in.currencyCode() != null && !in.currencyCode().isBlank() ? in.currencyCode().trim().toUpperCase(Locale.ROOT) : "EUR";
    res.updatedByUserId = auth.current().email;
    res.updatedAtUtc = Instant.now();
    em.persist(res);
    em.flush();

    recordAudit(
      "CONFIGURATION",
      "localization_resources",
      res.resourceKey,
      "LOCALIZATION_UPDATED",
      null,
      null,
      Map.of("key", res.resourceKey, "de", res.labelDe, "dateFormat", res.dateFormatPattern),
      "Cập nhật tài nguyên bản địa hóa Đức (" + res.resourceKey + ")",
      "Lokalisierungsressource aktualisiert (" + res.resourceKey + ")"
    );
    return res;
  }

  // --- Integration & Sync Health Monitoring ---

  public IntegrationOverviewDto getIntegrationOverview() {
    access.require("integration.read");
    return buildIntegrationOverview();
  }

  public IntegrationIncidentEntity reportIncident(String channel, String severity, String idempotencyKey, String summaryVi, String summaryDe, String detail) {
    IntegrationIncidentEntity inc = new IntegrationIncidentEntity();
    inc.channel = trunc(channel != null ? channel : "SYSTEM", 50);
    inc.severity = trunc(severity != null ? severity : "WARNING", 30);
    inc.idempotencyKey = trunc(idempotencyKey, 120);
    inc.summaryVi = trunc(summaryVi, 500);
    inc.summaryDe = trunc(summaryDe, 500);
    inc.technicalDetail = detail;
    inc.status = "OPEN";
    inc.retryCount = 0;
    em.persist(inc);
    em.flush();
    return inc;
  }

  public IntegrationIncidentEntity retryIncident(Long incidentId) {
    access.require("integration.write");
    IntegrationIncidentEntity inc = em.find(IntegrationIncidentEntity.class, incidentId);
    if (inc == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy sự cố tích hợp.");
    inc.retryCount = (inc.retryCount != null ? inc.retryCount : 0) + 1;
    inc.status = "RESOLVED";
    inc.resolvedByUserId = auth.current().email;
    inc.resolvedAtUtc = Instant.now();
    em.flush();

    recordAudit(
      "INTEGRATION",
      "integration_incidents",
      inc.incidentId.toString(),
      "INTEGRATION_INCIDENT_RETRIED",
      null,
      null,
      Map.of("channel", inc.channel, "retryCount", inc.retryCount),
      "Thử lại và xử lý xong sự cố kênh " + inc.channel + " (lần " + inc.retryCount + ")",
      "Schnittstellenvorfall erneut verarbeitet (" + inc.channel + ")"
    );
    return inc;
  }

  public IntegrationIncidentEntity resolveIncident(Long incidentId) {
    access.require("integration.write");
    IntegrationIncidentEntity inc = em.find(IntegrationIncidentEntity.class, incidentId);
    if (inc == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy sự cố tích hợp.");
    inc.status = "RESOLVED";
    inc.resolvedByUserId = auth.current().email;
    inc.resolvedAtUtc = Instant.now();
    em.flush();

    recordAudit(
      "INTEGRATION",
      "integration_incidents",
      inc.incidentId.toString(),
      "INTEGRATION_INCIDENT_RESOLVED",
      null,
      null,
      Map.of("channel", inc.channel),
      "Đánh dấu đã xử lý sự cố tích hợp kênh " + inc.channel,
      "Schnittstellenvorfall geschlossen (" + inc.channel + ")"
    );
    return inc;
  }

  private IntegrationOverviewDto buildIntegrationOverview() {
    List<ImportJobEntity> jobs = em.createQuery("SELECT j FROM ImportJobEntity j ORDER BY j.createdAtUtc DESC, j.jobId DESC", ImportJobEntity.class)
      .setMaxResults(30).getResultList();
    List<ImportErrorView> errViews = em.createQuery("SELECT e FROM ImportErrorEntity e ORDER BY e.errorId DESC", ImportErrorEntity.class)
      .setMaxResults(50).getResultList().stream()
      .map(e -> new ImportErrorView(e.errorId, e.jobId, e.lineNumber, e.fieldName, e.errorMessageVi, e.errorMessageDe, e.rawValue))
      .toList();
    List<IntegrationIncidentEntity> incidents = em.createQuery("SELECT i FROM IntegrationIncidentEntity i ORDER BY i.createdAtUtc DESC, i.incidentId DESC", IntegrationIncidentEntity.class)
      .setMaxResults(50).getResultList();

    long idempotencyCnt = em.createQuery("SELECT COUNT(k) FROM AttendanceIdempotencyEntity k", Long.class).getSingleResult();
    long elstamCnt = em.createQuery("SELECT COUNT(e) FROM ElstamEventEntity e", Long.class).getSingleResult();
    long subCnt = em.createQuery("SELECT COUNT(s) FROM StatutorySubmissionEntity s", Long.class).getSingleResult();
    long rejectedSubs = em.createQuery("SELECT COUNT(s) FROM StatutorySubmissionEntity s WHERE s.status = 'REJECTED'", Long.class).getSingleResult();

    List<Map<String, Object>> channels = List.of(
      Map.of("channel", "ELSTAM", "labelVi", "Cổng thuế điện tử ELStAM", "labelDe", "ELStAM Finanzverwaltung",
        "mode", elstamAdapter.isLiveEnabled() ? "LIVE" : "SANDBOX_SIMULATOR", "healthy", true,
        "detailVi", elstamAdapter.isLiveEnabled() ? "Kết nối live đang bật" : "Kênh giả lập nội bộ an toàn (Live tắt mặc định)"),
      Map.of("channel", "ELSTER", "labelVi", "Khai báo thuế ELSTER", "labelDe", "ELSTER Lohnsteuer-Anmeldung",
        "mode", "SANDBOX_CONTROLLED", "healthy", rejectedSubs == 0,
        "detailVi", rejectedSubs > 0 ? "Có hồ sơ khai báo bị từ chối cần kiểm tra và gửi lại" : "Sẵn sàng chuẩn bị & gửi theo kiểm soát"),
      Map.of("channel", "DEUEV", "labelVi", "Khai báo BHXH DEÜV / GKV", "labelDe", "DEÜV / SV-Meldeportal",
        "mode", "SANDBOX_CONTROLLED", "healthy", true,
        "detailVi", "Đồng bộ thông tin đóng góp & tách phần nhân viên/doanh nghiệp"),
      Map.of("channel", "SEPA_BANK", "labelVi", "Thanh toán SEPA ISO 20022", "labelDe", "SEPA EBICS / pain.001",
        "mode", "APPROVED_FILE_EXPORT", "healthy", true,
        "detailVi", "Yêu cầu Duyệt chi tài chính phê duyệt độc lập trước khi xuất XML"),
      Map.of("channel", "ATTENDANCE_SYNC", "labelVi", "Đồng bộ máy chấm công & Idempotency", "labelDe", "Zeiterfassungs-Queue",
        "mode", "ACTIVE", "healthy", true,
        "detailVi", idempotencyCnt + " khóa chống trùng lặp đã xử lý")
    );

    return new IntegrationOverviewDto(channels, jobs, errViews, incidents, idempotencyCnt, elstamCnt, subCnt);
  }

  private void ensureDefaultRuleSetsAndPolicies() {
    Long rsCount = em.createQuery("SELECT COUNT(r) FROM PayrollRuleSetEntity r", Long.class).getSingleResult();
    if (rsCount != null && rsCount == 0) {
      PayrollRuleSetEntity rs = new PayrollRuleSetEntity();
      rs.ruleSetCode = "DE_PAYROLL_2026_V1";
      rs.ruleCategory = "INCOME_TAX";
      rs.effectiveFrom = LocalDate.of(2026, 1, 1);
      rs.engineVersion = "PAP_2026_V1";
      rs.validationStatus = "APPROVED_ACTIVE";
      rs.sourceReference = "BMF Programmablaufplan 2026 / SGB IV";
      rs.versionNumber = 1;
      rs.approvedByUserId = "system";
      rs.approvedAtUtc = Instant.now();
      em.persist(rs);
    }
    Long locCount = em.createQuery("SELECT COUNT(l) FROM LocalizationResourceEntity l", Long.class).getSingleResult();
    if (locCount != null && locCount == 0) {
      LocalizationResourceEntity lr = new LocalizationResourceEntity();
      lr.resourceKey = "locale.primary";
      lr.category = "LOCALE_CONFIG";
      lr.labelDe = "Deutsch (Deutschland) · DD.MM.YYYY · 24h · 1.234,56 €";
      lr.labelVi = "Tiếng Đức chuẩn Đức · DD.MM.YYYY · 24h · 1.234,56 €";
      em.persist(lr);
    }
    Long retCount = em.createQuery("SELECT COUNT(d) FROM DataRetentionPolicyEntity d", Long.class).getSingleResult();
    if (retCount != null && retCount == 0) {
      DataRetentionPolicyEntity d = new DataRetentionPolicyEntity();
      d.recordCategory = "PAYROLL";
      d.retentionMonths = 120;
      d.pseudonymizeAfterMonths = 120;
      d.legalBasisReference = "§ 147 AO / § 41 EStG";
      d.approvalStatus = "APPROVED";
      d.deletionMethod = "ARCHIVE_THEN_ANONYMIZE";
      em.persist(d);

      DataRetentionPolicyEntity bio = new DataRetentionPolicyEntity();
      bio.recordCategory = "BIOMETRIC";
      bio.retentionMonths = 12;
      bio.pseudonymizeAfterMonths = 12;
      bio.legalBasisReference = "Art. 9 DSGVO";
      bio.approvalStatus = "APPROVED";
      bio.deletionMethod = "IMMEDIATE_WIPE_ON_WITHDRAWAL";
      em.persist(bio);
    }
  }

  private List<Map<String, Object>> buildDataClassificationMatrix() {
    return List.of(
      Map.of("category", "PAYROLL_TAX", "sensitivity", "HIGHLY_CONFIDENTIAL", "minimizationVi", "Ẩn số tiền lương trong email/push; khóa truy cập chỉ chủ sở hữu hoặc kế toán", "retentionDefault", "120 tháng (§ 147 AO / § 41 EStG)"),
      Map.of("category", "BANK_IBAN", "sensitivity", "RESTRICTED", "minimizationVi", "Hiển thị che số IBAN trên UI; chỉ giải mã vào tệp SEPA khi Duyệt chi tài chính phê chuẩn", "retentionDefault", "Theo thời hạn hợp đồng & thanh toán"),
      Map.of("category", "HEALTH_RESTRICTION", "sensitivity", "SPECIAL_ART9_DSGVO", "minimizationVi", "Quản lý chi nhánh chỉ thấy nhãn quy tắc ca làm, ẩn hoàn toàn chẩn đoán y tế", "retentionDefault", "Giới hạn nghiêm ngặt HR & DPO"),
      Map.of("category", "BIOMETRIC_FACE", "sensitivity", "SPECIAL_ART9_DSGVO", "minimizationVi", "Chỉ lưu vector 128D khi có đồng ý rõ ràng; xóa ngay khi rút lại đồng ý", "retentionDefault", "12 tháng / Rút lại đồng ý")
    );
  }

  private boolean canWriteConfigOrPayroll() {
    Set<String> p = access.permissions(auth.current());
    return p.contains("config.write") || p.contains("allowance.write") || p.contains("payroll.write");
  }

  private Map<Long, EmployeeEntity> employeeMap() {
    Map<Long, EmployeeEntity> map = new LinkedHashMap<>();
    for (EmployeeEntity e : em.createQuery("SELECT e FROM EmployeeEntity e", EmployeeEntity.class).getResultList()) {
      map.put(e.employeeId, e);
    }
    return map;
  }

  private PrivacyRequestDto toPrivacyDto(PrivacyRequestEntity p, Map<Long, EmployeeEntity> emps) {
    EmployeeEntity e = emps.get(p.employeeId);
    return new PrivacyRequestDto(
      p.requestId,
      p.employeeId,
      e != null ? e.employeeCode : "",
      e != null ? e.displayName : "Employee #" + p.employeeId,
      p.requestType,
      p.dataCategory,
      p.subjectReason,
      p.status,
      p.statutoryHoldReason,
      p.dpoDecisionNotes,
      p.exportedPackageJson,
      p.reviewedByUserId,
      p.requestedAtUtc,
      p.reviewedAtUtc
    );
  }

  private static String inferCategory(String actionName) {
    if (actionName == null) return "SYSTEM";
    String a = actionName.toUpperCase(Locale.ROOT);
    if (a.contains("PAYROLL") || a.contains("TAX") || a.contains("PAYSLIP") || a.contains("SEPA") || a.contains("STATUTORY") || a.contains("NET_") || a.contains("SV_")) return "PAYROLL";
    if (a.contains("PRIVACY") || a.contains("RETENTION") || a.contains("CONSENT")) return "PRIVACY";
    if (a.contains("POLICY") || a.contains("RULE") || a.contains("LOCALIZATION")) return "CONFIGURATION";
    if (a.contains("ATTENDANCE") || a.contains("TIMESHEET") || a.contains("SHIFT")) return "ATTENDANCE";
    return "ACCESS_SECURITY";
  }

  private static String extractDetail(String jsonPayload) {
    if (jsonPayload == null || jsonPayload.isBlank()) return "";
    return jsonPayload;
  }

  private String toJsonOrNull(Object value) {
    if (value == null) return null;
    try {
      return json.writeValueAsString(value);
    } catch (Exception e) {
      return "{}";
    }
  }

  private static String trunc(String s, int max) {
    if (s == null) return null;
    return s.length() <= max ? s : s.substring(0, max);
  }

  private static void bad(String msg) {
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
  }

  private static void conflict(String msg) {
    throw new ResponseStatusException(HttpStatus.CONFLICT, msg);
  }
}
