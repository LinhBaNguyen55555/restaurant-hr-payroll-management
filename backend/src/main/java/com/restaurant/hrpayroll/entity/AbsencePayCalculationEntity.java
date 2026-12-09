package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "absence_pay_calculations")
public class AbsencePayCalculationEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "calc_id")
  public Long calcId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "source_type", nullable = false, length = 30)
  public String sourceType; // LEAVE, SICKNESS, PUBLIC_HOLIDAY

  @Column(name = "source_ref_id")
  public Long sourceRefId;

  @Column(name = "absence_date", nullable = false)
  public LocalDate absenceDate;

  @Column(name = "paid_minutes", nullable = false)
  public Integer paidMinutes = 0;

  @Column(name = "hourly_rate_eur", nullable = false, precision = 12, scale = 4)
  public BigDecimal hourlyRateEur = BigDecimal.ZERO;

  @Column(name = "gross_amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal grossAmountEur = BigDecimal.ZERO;

  @Column(name = "dedup_reason", length = 300)
  public String dedupReason;

  @Column(name = "status", nullable = false, length = 35)
  public String status = "PAID"; // PAID, SKIPPED_WORKED_SAME_DAY, UNPAID

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
