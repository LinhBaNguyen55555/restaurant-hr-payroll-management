package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "data_retention_policies")
public class DataRetentionPolicyEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "retention_policy_id")
  public Long retentionPolicyId;

  @Column(name = "record_category", nullable = false, unique = true, length = 90)
  public String recordCategory;

  @Column(name = "retention_months")
  public Integer retentionMonths;

  @Column(name = "legal_basis_reference", length = 300)
  public String legalBasisReference;

  @Column(name = "approval_status", nullable = false, length = 30)
  public String approvalStatus = "LEGAL_REVIEW_REQUIRED";

  @Column(name = "deletion_method", nullable = false, length = 60)
  public String deletionMethod = "REVIEW_BEFORE_ERASURE";

  @Column(name = "legal_hold_active", nullable = false)
  public Boolean legalHoldActive = false;

  @Column(name = "legal_hold_reason", length = 500)
  public String legalHoldReason;

  @Column(name = "pseudonymize_after_months")
  public Integer pseudonymizeAfterMonths;

  @Column(name = "last_reviewed_by_user_id", length = 255)
  public String lastReviewedByUserId;

  @Column(name = "last_reviewed_at_utc")
  public Instant lastReviewedAtUtc;
}
