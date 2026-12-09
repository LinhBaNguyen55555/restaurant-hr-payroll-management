package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "minimum_wage_checks")
public class MinimumWageCheckEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "check_id")
  public Long checkId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "period_code", nullable = false, length = 20)
  public String periodCode;

  @Column(name = "statutory_min_wage_eur", nullable = false, precision = 10, scale = 2)
  public BigDecimal statutoryMinWageEur;

  @Column(name = "effective_hourly_rate_eur", nullable = false, precision = 12, scale = 4)
  public BigDecimal effectiveHourlyRateEur;

  @Column(name = "qualifying_gross_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal qualifyingGrossEur;

  @Column(name = "total_hours", nullable = false, precision = 10, scale = 2)
  public BigDecimal totalHours;

  @Column(name = "shortfall_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal shortfallEur = BigDecimal.ZERO;

  @Column(name = "severity", nullable = false, length = 20)
  public String severity = "OK"; // OK, WARNING, RISK

  @Column(name = "review_status", nullable = false, length = 25)
  public String reviewStatus = "OK"; // OK, PENDING_REVIEW, RESOLVED, ACKNOWLEDGED

  @Column(name = "resolution_notes", length = 500)
  public String resolutionNotes;

  @Column(name = "reviewed_by_user_id", length = 255)
  public String reviewedByUserId;

  @Column(name = "reviewed_at_utc")
  public Instant reviewedAtUtc;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
