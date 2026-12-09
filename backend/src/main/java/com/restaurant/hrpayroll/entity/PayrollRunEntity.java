package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payroll_runs")
public class PayrollRunEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "payroll_run_id")
  public Long payrollRunId;

  @Column(name = "period_id", nullable = false)
  public Long periodId;

  @Column(name = "legal_entity_id", length = 255)
  public String legalEntityId;

  @Column(name = "run_number", nullable = false)
  public Integer runNumber = 1;

  @Column(name = "run_type", nullable = false, length = 25)
  public String runType = "REGULAR"; // REGULAR, RETRO

  @Column(name = "rule_set_id")
  public Long ruleSetId;

  @Column(name = "status", nullable = false, length = 35)
  public String status = "DRAFT"; // DRAFT, GROSS_CALCULATED, TAX_CALCULATED, LOCKED

  @Column(name = "total_gross_eur", precision = 14, scale = 2)
  public BigDecimal totalGrossEur = BigDecimal.ZERO;

  @Column(name = "notes", length = 500)
  public String notes;

  @Column(name = "created_by_user_id", nullable = false, length = 255)
  public String createdByUserId;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();

  @Column(name = "locked_at_utc")
  public Instant lockedAtUtc;

  @Column(name = "input_snapshot_json", columnDefinition = "TEXT")
  public String inputSnapshotJson;

  @Column(name = "rule_versions_json", columnDefinition = "TEXT")
  public String ruleVersionsJson;

  @Column(name = "validated_by_user_id", length = 255)
  public String validatedByUserId;

  @Column(name = "validated_at_utc")
  public Instant validatedAtUtc;

  @Column(name = "approved_by_user_id", length = 255)
  public String approvedByUserId;

  @Column(name = "approved_at_utc")
  public Instant approvedAtUtc;

  @Column(name = "exported_by_user_id", length = 255)
  public String exportedByUserId;

  @Column(name = "exported_at_utc")
  public Instant exportedAtUtc;
}
