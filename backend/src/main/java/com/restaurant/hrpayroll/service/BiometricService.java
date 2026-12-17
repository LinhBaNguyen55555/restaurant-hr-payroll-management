package com.restaurant.hrpayroll.service;

import com.restaurant.hrpayroll.entity.Domain;
import com.restaurant.hrpayroll.entity.EmployeeEntity;
import com.restaurant.hrpayroll.entity.EmployeeFaceProfileEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Handles DSGVO Art. 9 biometric consent, 128D facial embedding enrollment/approval/revocation,
 * and server-side Euclidean distance matching for attendance punches.
 */
@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class BiometricService {

  public static final int EMBEDDING_DIMENSION = 128;
  public static final double FACE_DISTANCE_THRESHOLD = 0.55;
  public static final String CONSENT_VERSION = "DSGVO_ART9_2026_V1";

  @PersistenceContext
  private EntityManager em;

  private final Access access;

  public BiometricService(Access access) {
    this.access = access;
  }

  public record FaceProfileDto(
    Long employeeId,
    String employeeName,
    String employeeCode,
    String branchId,
    String branchName,
    String status,
    boolean consentGranted,
    String consentVersion,
    Instant consentGrantedAtUtc,
    Instant consentRevokedAtUtc,
    int sampleCount,
    Instant enrolledAtUtc,
    String reviewedByUserId,
    Instant reviewedAtUtc,
    String reviewNotes
  ) {}

  public record FaceMatchOutcome(
    String status, // MATCHED, MISMATCH, LIVENESS_FAILED, FALLBACK, BIOMETRIC_OPT_OUT, NOT_ENROLLED
    Double score,
    boolean livenessVerified,
    String notes
  ) {}

  public FaceProfileDto getMyProfile(Long employeeId) {
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    if (emp == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ nhân viên.");
    }
    EmployeeFaceProfileEntity prof = findByEmployee(employeeId);
    return toDto(emp, prof, null, null);
  }

  public FaceProfileDto setConsent(Long employeeId, boolean granted, String consentVersion, String clientIp) {
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId, LockModeType.PESSIMISTIC_WRITE);
    if (emp == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ nhân viên.");
    }
    EmployeeFaceProfileEntity prof = getOrCreate(employeeId);
    Instant now = Instant.now();
    prof.consentVersion = (consentVersion != null && !consentVersion.isBlank()) ? consentVersion.trim() : CONSENT_VERSION;
    prof.consentIp = clientIp;
    prof.updatedAtUtc = now;

    if (granted) {
      prof.consentGranted = true;
      prof.consentGrantedAtUtc = now;
      prof.consentRevokedAtUtc = null;
      if ("REVOKED".equals(prof.status)) {
        prof.status = "NOT_ENROLLED";
      }
    } else {
      // DSGVO Art. 7(3) & Art. 17: revoking consent immediately erases stored biometric vector
      wipeBiometricData(prof, now, "Nhân viên tự thu hồi đồng ý sinh trắc học (DSGVO Art. 7)");
    }
    return toDto(emp, prof, null, null);
  }

  public FaceProfileDto enrollSamples(Long employeeId, List<List<Double>> samples, boolean livenessVerified) {
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId, LockModeType.PESSIMISTIC_WRITE);
    if (emp == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ nhân viên.");
    }
    EmployeeFaceProfileEntity prof = findByEmployee(employeeId);
    if (prof == null || !Boolean.TRUE.equals(prof.consentGranted)) {
      throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Vui lòng đồng ý điều khoản sinh trắc học (DSGVO Art. 9) trước khi đăng ký khuôn mặt."
      );
    }
    if (!livenessVerified) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Chưa vượt qua kiểm tra thực thể sống (Liveness). Vui lòng chớp mắt hoặc xoay nhẹ khuôn mặt trước camera."
      );
    }
    if (samples == null || samples.isEmpty() || samples.size() > 5) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cần cung cấp 1–5 mẫu vector khuôn mặt (128D).");
    }

    double[] centroid = computeNormalizedCentroid(samples);
    Instant now = Instant.now();
    prof.embeddingJson = serializeVector(centroid);
    prof.sampleCount = samples.size();
    prof.status = "PENDING_APPROVAL";
    prof.enrolledAtUtc = now;
    prof.reviewedByUserId = null;
    prof.reviewedAtUtc = null;
    prof.reviewNotes = null;
    prof.updatedAtUtc = now;
    return toDto(emp, prof, null, null);
  }

  public List<FaceProfileDto> listProfilesForReview(String branchId) {
    List<EmployeeEntity> employees = em.createQuery(
      "SELECT e FROM EmployeeEntity e ORDER BY e.displayName ASC",
      EmployeeEntity.class
    ).getResultList();

    List<EmployeeFaceProfileEntity> profiles = em.createQuery(
      "SELECT p FROM EmployeeFaceProfileEntity p",
      EmployeeFaceProfileEntity.class
    ).getResultList();
    Map<Long, EmployeeFaceProfileEntity> byEmp = new HashMap<>();
    for (var p : profiles) byEmp.put(p.employeeId, p);

    java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Berlin"));
    boolean globalDpo = isDpoOrGlobal();

    List<FaceProfileDto> out = new ArrayList<>();
    for (EmployeeEntity emp : employees) {
      if (!globalDpo && !access.managesEmployee(emp.employeeId)) continue;
      var assignments = access.assignments(emp.employeeId, today);
      String empBranchId = assignments.isEmpty() ? null : assignments.getFirst().branchId;
      if (branchId != null && !branchId.isBlank() && !branchId.equals(empBranchId)) continue;
      Domain.Branch br = empBranchId != null ? em.find(Domain.Branch.class, empBranchId) : null;
      EmployeeFaceProfileEntity prof = byEmp.get(emp.employeeId);
      if (prof != null) {
        out.add(toDto(emp, prof, empBranchId, br != null ? br.name : null));
      } else {
        out.add(new FaceProfileDto(
          emp.employeeId, emp.displayName, emp.employeeCode,
          empBranchId, br != null ? br.name : null,
          "NOT_ENROLLED", false, null, null, null, 0, null, null, null, null
        ));
      }
    }
    return out;
  }

  public FaceProfileDto approveProfile(Long employeeId, String reviewerUserId, Long reviewerEmpId, String notes) {
    requireReviewPermission(employeeId, reviewerEmpId, true);
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    EmployeeFaceProfileEntity prof = findByEmployee(employeeId);
    if (prof == null || prof.embeddingJson == null || !Boolean.TRUE.equals(prof.consentGranted)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhân viên chưa có mẫu khuôn mặt hợp lệ để kích hoạt.");
    }
    if (!"PENDING_APPROVAL".equals(prof.status) && !"ACTIVE".equals(prof.status)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Trạng thái hồ sơ sinh trắc học không thể kích hoạt.");
    }
    Instant now = Instant.now();
    prof.status = "ACTIVE";
    prof.reviewedByUserId = reviewerUserId;
    prof.reviewedAtUtc = now;
    prof.reviewNotes = trunc(notes, 500, "Đã xác nhận đúng nhân sự & đồng ý DSGVO Art. 9");
    prof.updatedAtUtc = now;
    return toDto(emp, prof, null, null);
  }

  public FaceProfileDto rejectProfile(Long employeeId, String reviewerUserId, Long reviewerEmpId, String notes) {
    requireReviewPermission(employeeId, reviewerEmpId, true);
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    EmployeeFaceProfileEntity prof = findByEmployee(employeeId);
    if (prof == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ sinh trắc học.");
    }
    Instant now = Instant.now();
    prof.status = "REJECTED";
    prof.embeddingJson = null;
    prof.sampleCount = 0;
    prof.reviewedByUserId = reviewerUserId;
    prof.reviewedAtUtc = now;
    prof.reviewNotes = trunc(notes, 500, "Mẫu khuôn mặt chưa đạt chuẩn, vui lòng đăng ký lại");
    prof.updatedAtUtc = now;
    return toDto(emp, prof, null, null);
  }

  public FaceProfileDto revokeProfile(Long employeeId, String reviewerUserId, Long reviewerEmpId, String notes) {
    requireReviewPermission(employeeId, reviewerEmpId, false);
    EmployeeEntity emp = em.find(EmployeeEntity.class, employeeId);
    EmployeeFaceProfileEntity prof = getOrCreate(employeeId);
    Instant now = Instant.now();
    wipeBiometricData(prof, now, trunc(notes, 500, "Thu hồi & xóa dữ liệu sinh trắc theo DSGVO Art. 17"));
    prof.reviewedByUserId = reviewerUserId;
    prof.reviewedAtUtc = now;
    return toDto(emp, prof, null, null);
  }

  public FaceMatchOutcome verifyForAttendance(
    Long employeeId,
    List<Double> capturedEmbedding,
    boolean livenessVerified,
    String fallbackReason
  ) {
    EmployeeFaceProfileEntity prof = findByEmployee(employeeId);
    if (prof == null || !Boolean.TRUE.equals(prof.consentGranted) || "REVOKED".equals(prof.status)) {
      return new FaceMatchOutcome("BIOMETRIC_OPT_OUT", null, false, fallbackReason);
    }
    if (!"ACTIVE".equals(prof.status) || prof.embeddingJson == null || prof.embeddingJson.isBlank()) {
      return new FaceMatchOutcome("NOT_ENROLLED", null, livenessVerified, fallbackReason);
    }
    if (capturedEmbedding == null || capturedEmbedding.isEmpty()) {
      return new FaceMatchOutcome("FALLBACK", null, false, fallbackReason);
    }
    if (!livenessVerified) {
      return new FaceMatchOutcome("LIVENESS_FAILED", 0.0, false, "Không vượt qua kiểm tra thực thể sống (Liveness)");
    }

    double[] enrolled = parseVector(prof.embeddingJson);
    double[] captured = normalizeVector(capturedEmbedding);
    double distance = euclideanDistance(enrolled, captured);
    double similarityScore = Math.max(0.0, Math.round((1.0 - Math.min(distance, 1.0)) * 1000.0) / 1000.0);

    if (distance <= FACE_DISTANCE_THRESHOLD) {
      return new FaceMatchOutcome("MATCHED", similarityScore, true, null);
    }
    return new FaceMatchOutcome(
      "MISMATCH",
      similarityScore,
      true,
      "Độ tương đồng khuôn mặt dưới ngưỡng an toàn (score=" + similarityScore + ")"
    );
  }

  private void requireReviewPermission(Long targetEmpId, Long actorEmpId, boolean enforceSoD) {
    if (!isDpoOrGlobal()) {
      access.requireManagedEmployee(targetEmpId);
    }
    if (enforceSoD && actorEmpId != null && actorEmpId.equals(targetEmpId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Vi phạm SoD: Không thể tự phê duyệt hồ sơ khuôn mặt của chính mình.");
    }
  }

  private boolean isDpoOrGlobal() {
    var user = access.auth.current();
    var roles = Domain.csv(user.roles);
    return access.global(user) || roles.contains("DPO");
  }

  private EmployeeFaceProfileEntity findByEmployee(Long employeeId) {
    return em.createQuery(
      "SELECT p FROM EmployeeFaceProfileEntity p WHERE p.employeeId = :e",
      EmployeeFaceProfileEntity.class
    ).setParameter("e", employeeId).setMaxResults(1).getResultList().stream().findFirst().orElse(null);
  }

  private EmployeeFaceProfileEntity getOrCreate(Long employeeId) {
    EmployeeFaceProfileEntity existing = findByEmployee(employeeId);
    if (existing != null) return existing;
    EmployeeFaceProfileEntity created = new EmployeeFaceProfileEntity();
    created.employeeId = employeeId;
    created.status = "NOT_ENROLLED";
    created.consentGranted = false;
    created.sampleCount = 0;
    em.persist(created);
    return created;
  }

  private void wipeBiometricData(EmployeeFaceProfileEntity prof, Instant now, String note) {
    prof.consentGranted = false;
    prof.consentRevokedAtUtc = now;
    prof.embeddingJson = null;
    prof.sampleCount = 0;
    prof.status = "REVOKED";
    prof.reviewNotes = note;
    prof.updatedAtUtc = now;
  }

  private double[] computeNormalizedCentroid(List<List<Double>> samples) {
    double[] sum = new double[EMBEDDING_DIMENSION];
    for (List<Double> sample : samples) {
      double[] vec = normalizeVector(sample);
      for (int i = 0; i < EMBEDDING_DIMENSION; i++) {
        sum[i] += vec[i];
      }
    }
    for (int i = 0; i < EMBEDDING_DIMENSION; i++) {
      sum[i] /= samples.size();
    }
    return l2Normalize(sum);
  }

  private double[] normalizeVector(List<Double> values) {
    if (values == null || values.size() != EMBEDDING_DIMENSION) {
      throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST,
        "Vector đặc trưng khuôn mặt phải có đúng " + EMBEDDING_DIMENSION + " chiều."
      );
    }
    double[] out = new double[EMBEDDING_DIMENSION];
    for (int i = 0; i < EMBEDDING_DIMENSION; i++) {
      Double v = values.get(i);
      if (v == null || !Double.isFinite(v) || Math.abs(v) > 5.0) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giá trị vector khuôn mặt không hợp lệ.");
      }
      out[i] = v;
    }
    return l2Normalize(out);
  }

  private double[] l2Normalize(double[] vec) {
    double normSq = 0.0;
    for (double v : vec) normSq += v * v;
    double norm = Math.sqrt(normSq);
    if (norm <= 1e-9) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vector đặc trưng khuôn mặt bằng 0 không hợp lệ.");
    }
    double[] res = new double[vec.length];
    for (int i = 0; i < vec.length; i++) res[i] = vec[i] / norm;
    return res;
  }

  private double euclideanDistance(double[] a, double[] b) {
    double sum = 0.0;
    for (int i = 0; i < a.length; i++) {
      double d = a[i] - b[i];
      sum += d * d;
    }
    return Math.sqrt(sum);
  }

  private String serializeVector(double[] vec) {
    StringBuilder sb = new StringBuilder(vec.length * 10);
    for (int i = 0; i < vec.length; i++) {
      if (i > 0) sb.append(',');
      sb.append(String.format(Locale.US, "%.6f", vec[i]));
    }
    return sb.toString();
  }

  private double[] parseVector(String raw) {
    String cleaned = raw.trim();
    if (cleaned.startsWith("[") && cleaned.endsWith("]")) {
      cleaned = cleaned.substring(1, cleaned.length() - 1);
    }
    String[] parts = cleaned.split(",");
    if (parts.length != EMBEDDING_DIMENSION) {
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Dữ liệu vector lưu trữ không khớp kích thước 128D.");
    }
    double[] vec = new double[EMBEDDING_DIMENSION];
    for (int i = 0; i < EMBEDDING_DIMENSION; i++) {
      vec[i] = Double.parseDouble(parts[i].trim());
    }
    return vec;
  }

  private String trunc(String s, int max, String fallback) {
    if (s == null || s.isBlank()) return fallback;
    String t = s.trim();
    return t.length() > max ? t.substring(0, max) : t;
  }

  private FaceProfileDto toDto(EmployeeEntity emp, EmployeeFaceProfileEntity p, String branchId, String branchName) {
    if (p == null) {
      return new FaceProfileDto(
        emp.employeeId, emp.displayName, emp.employeeCode, branchId, branchName,
        "NOT_ENROLLED", false, null, null, null, 0, null, null, null, null
      );
    }
    return new FaceProfileDto(
      emp.employeeId, emp.displayName, emp.employeeCode, branchId, branchName,
      p.status, Boolean.TRUE.equals(p.consentGranted), p.consentVersion,
      p.consentGrantedAtUtc, p.consentRevokedAtUtc, p.sampleCount != null ? p.sampleCount : 0,
      p.enrolledAtUtc, p.reviewedByUserId, p.reviewedAtUtc, p.reviewNotes
    );
  }
}
