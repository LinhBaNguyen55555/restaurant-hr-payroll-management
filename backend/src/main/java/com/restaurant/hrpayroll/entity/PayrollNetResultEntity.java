package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payroll_net_results")
public class PayrollNetResultEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "net_result_id")
  public Long netResultId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "period_id", nullable = false)
  public Long periodId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "gross_pay_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal grossPayEur = BigDecimal.ZERO;

  @Column(name = "income_tax_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal incomeTaxEur = BigDecimal.ZERO;

  @Column(name = "employee_sv_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal employeeSvEur = BigDecimal.ZERO;

  @Column(name = "approved_deductions_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal approvedDeductionsEur = BigDecimal.ZERO;

  @Column(name = "employer_sv_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal employerSvEur = BigDecimal.ZERO;

  @Column(name = "net_pay_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal netPayEur = BigDecimal.ZERO;

  @Column(name = "total_employer_cost_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalEmployerCostEur = BigDecimal.ZERO;

  @Column(name = "balance_variance_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal balanceVarianceEur = BigDecimal.ZERO;

  @Column(name = "is_balanced", nullable = false)
  public Boolean isBalanced = true;

  @Column(name = "anomaly_flag", nullable = false, length = 35)
  public String anomalyFlag = "OK"; // OK, NEGATIVE_NET, HIGH_DEDUCTION, ZERO_GROSS, UNVERIFIED_SV_OR_TAX

  @Column(name = "anomaly_notes", length = 400)
  public String anomalyNotes;

  @Column(name = "calculated_by_user_id", length = 255)
  public String calculatedByUserId;

  @Column(name = "calculated_at_utc", nullable = false)
  public Instant calculatedAtUtc = Instant.now();
}
