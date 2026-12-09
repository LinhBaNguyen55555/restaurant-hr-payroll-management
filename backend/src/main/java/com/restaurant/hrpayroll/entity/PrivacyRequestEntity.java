package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "privacy_requests")
public class PrivacyRequestEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "request_id")
  public Long requestId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "request_type", nullable = false, length = 40)
  public String requestType; // ACCESS_EXPORT, RECTIFICATION, ERASURE

  @Column(name = "data_category", nullable = false, length = 60)
  public String dataCategory; // PAYROLL_TAX, HR_MASTER, ATTENDANCE, BIOMETRIC

  @Column(name = "subject_reason", nullable = false, length = 500)
  public String subjectReason;

  @Column(name = "status", nullable = false, length = 40)
  public String status = "SUBMITTED"; // SUBMITTED, UNDER_DPO_REVIEW, APPROVED_FULFILLED, BLOCKED_STATUTORY_RETENTION, REJECTED

  @Column(name = "statutory_hold_reason", length = 500)
  public String statutoryHoldReason;

  @Column(name = "dpo_decision_notes", length = 500)
  public String dpoDecisionNotes;

  @Column(name = "exported_package_json", columnDefinition = "TEXT")
  public String exportedPackageJson;

  @Column(name = "reviewed_by_user_id", length = 255)
  public String reviewedByUserId;

  @Column(name = "requested_at_utc", nullable = false)
  public Instant requestedAtUtc = Instant.now();

  @Column(name = "reviewed_at_utc")
  public Instant reviewedAtUtc;
}
