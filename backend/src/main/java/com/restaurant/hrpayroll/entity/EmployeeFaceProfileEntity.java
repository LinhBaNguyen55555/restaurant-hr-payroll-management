package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "employee_face_profiles")
public class EmployeeFaceProfileEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "profile_id")
  public Long profileId;

  @Column(name = "employee_id", nullable = false, unique = true)
  public Long employeeId;

  @Column(name = "embedding_json", length = 4000)
  public String embeddingJson;

  @Column(name = "consent_granted", nullable = false)
  public Boolean consentGranted = false;

  @Column(name = "consent_version", length = 40)
  public String consentVersion;

  @Column(name = "consent_granted_at_utc")
  public Instant consentGrantedAtUtc;

  @Column(name = "consent_revoked_at_utc")
  public Instant consentRevokedAtUtc;

  @Column(name = "consent_ip", length = 45)
  public String consentIp;

  @Column(name = "status", nullable = false, length = 30)
  public String status = "NOT_ENROLLED"; // NOT_ENROLLED, PENDING_APPROVAL, ACTIVE, REJECTED, REVOKED

  @Column(name = "sample_count", nullable = false)
  public Integer sampleCount = 0;

  @Column(name = "enrolled_at_utc")
  public Instant enrolledAtUtc;

  @Column(name = "reviewed_by_user_id", length = 255)
  public String reviewedByUserId;

  @Column(name = "reviewed_at_utc")
  public Instant reviewedAtUtc;

  @Column(name = "review_notes", length = 500)
  public String reviewNotes;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();

  @Column(name = "updated_at_utc", nullable = false)
  public Instant updatedAtUtc = Instant.now();
}
