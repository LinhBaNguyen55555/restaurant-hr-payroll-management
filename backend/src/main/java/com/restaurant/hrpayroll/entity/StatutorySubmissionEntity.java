package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "statutory_submissions")
public class StatutorySubmissionEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "submission_id")
  public Long submissionId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "submission_kind", nullable = false, length = 60)
  public String submissionKind; // LOHNSTEUER_ANMELDUNG, DEUEV, BEITRAGSNACHWEIS

  @Column(name = "external_reference", length = 140)
  public String externalReference;

  @Column(name = "status", nullable = false, length = 35)
  public String status = "DRAFT_NOT_SUBMITTED"; // DRAFT_NOT_SUBMITTED, PREPARED, SUBMITTED, ACCEPTED, REJECTED

  @Column(name = "channel", length = 60)
  public String channel; // ELSTER_ERiC_SANDBOX, SV_MELDEPORTAL, GKV_DAKOSY_SANDBOX

  @Column(name = "response_summary", length = 500)
  public String responseSummary;

  @Column(name = "legal_entity_id", length = 255)
  public String legalEntityId;

  @Column(name = "period_code", length = 20)
  public String periodCode;

  @Column(name = "request_payload_json", columnDefinition = "TEXT")
  public String requestPayloadJson;

  @Column(name = "response_payload_json", columnDefinition = "TEXT")
  public String responsePayloadJson;

  @Column(name = "rejection_code", length = 60)
  public String rejectionCode;

  @Column(name = "rejection_reason", length = 500)
  public String rejectionReason;

  @Column(name = "attempt_count", nullable = false)
  public Integer attemptCount = 0;

  @Column(name = "last_attempt_by_user_id", length = 255)
  public String lastAttemptByUserId;

  @Column(name = "last_attempt_at_utc")
  public Instant lastAttemptAtUtc;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
