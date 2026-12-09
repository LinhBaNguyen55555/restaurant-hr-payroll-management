package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payroll_cost_allocations")
public class PayrollCostAllocationEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "allocation_id")
  public Long allocationId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "cost_center_id")
  public Long costCenterId;

  @Column(name = "legal_entity_id", nullable = false, length = 255)
  public String legalEntityId;

  @Column(name = "actual_branch_id", nullable = false, length = 255)
  public String actualBranchId;

  @Column(name = "worked_hours", nullable = false, precision = 10, scale = 2)
  public BigDecimal workedHours = BigDecimal.ZERO;

  @Column(name = "base_gross_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal baseGrossEur = BigDecimal.ZERO;

  @Column(name = "absence_pay_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal absencePayEur = BigDecimal.ZERO;

  @Column(name = "allowances_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal allowancesEur = BigDecimal.ZERO;

  @Column(name = "other_earnings_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal otherEarningsEur = BigDecimal.ZERO;

  @Column(name = "total_gross_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalGrossEur = BigDecimal.ZERO;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
