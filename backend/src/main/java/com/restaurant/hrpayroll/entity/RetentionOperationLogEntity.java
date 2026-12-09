package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "retention_operation_logs")
public class RetentionOperationLogEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "log_id")
  public Long logId;

  @Column(name = "retention_policy_id", nullable = false)
  public Long retentionPolicyId;

  @Column(name = "record_category", nullable = false, length = 90)
  public String recordCategory;

  @Column(name = "operation_type", nullable = false, length = 50)
  public String operationType;

  @Column(name = "affected_records_count", nullable = false)
  public Integer affectedRecordsCount = 0;

  @Column(name = "skipped_legal_hold_count", nullable = false)
  public Integer skippedLegalHoldCount = 0;

  @Column(name = "summary_vi", nullable = false, length = 500)
  public String summaryVi;

  @Column(name = "summary_de", nullable = false, length = 500)
  public String summaryDe;

  @Column(name = "executed_by_user_id", nullable = false, length = 255)
  public String executedByUserId;

  @Column(name = "executed_at_utc", nullable = false)
  public Instant executedAtUtc = Instant.now();
}
