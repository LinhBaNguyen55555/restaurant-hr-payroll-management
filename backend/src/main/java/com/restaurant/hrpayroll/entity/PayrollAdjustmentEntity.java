package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payroll_adjustments")
public class PayrollAdjustmentEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "payroll_adjustment_id")
  public Long payrollAdjustmentId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "source_period_id", nullable = false)
  public Long sourcePeriodId;

  @Column(name = "target_period_id", nullable = false)
  public Long targetPeriodId;

  @Column(name = "reason", nullable = false, length = 700)
  public String reason;

  @Column(name = "adjustment_amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal adjustmentAmountEur = BigDecimal.ZERO;

  @Column(name = "status", nullable = false, length = 30)
  public String status = "PENDING_REVIEW"; // PENDING_REVIEW, APPROVED, REJECTED, APPLIED

  @Column(name = "approved_by_user_id")
  public Long approvedByUserId;

  @Column(name = "source_run_id")
  public Long sourceRunId;

  @Column(name = "correction_run_id")
  public Long correctionRunId;

  @Column(name = "adjustment_type", nullable = false, length = 40)
  public String adjustmentType = "RETRO_CORRECTION";

  @Column(name = "original_gross_eur", precision = 14, scale = 2)
  public BigDecimal originalGrossEur;

  @Column(name = "recalculated_gross_eur", precision = 14, scale = 2)
  public BigDecimal recalculatedGrossEur;

  @Column(name = "original_net_eur", precision = 14, scale = 2)
  public BigDecimal originalNetEur;

  @Column(name = "recalculated_net_eur", precision = 14, scale = 2)
  public BigDecimal recalculatedNetEur;

  @Column(name = "net_variance_eur", precision = 14, scale = 2)
  public BigDecimal netVarianceEur;

  @Column(name = "requested_by_user_id", length = 255)
  public String requestedByUserId;

  @Column(name = "approved_by_actor_id", length = 255)
  public String approvedByActorId;

  @Column(name = "approved_at_utc")
  public Instant approvedAtUtc;

  @Column(name = "rejected_reason", length = 500)
  public String rejectedReason;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
