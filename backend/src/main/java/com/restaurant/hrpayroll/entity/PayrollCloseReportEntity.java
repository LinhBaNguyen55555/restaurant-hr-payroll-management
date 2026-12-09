package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payroll_close_reports")
public class PayrollCloseReportEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "report_id")
  public Long reportId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "legal_entity_id", nullable = false, length = 255)
  public String legalEntityId;

  @Column(name = "period_id", nullable = false)
  public Long periodId;

  @Column(name = "period_code", nullable = false, length = 20)
  public String periodCode;

  @Column(name = "total_gross_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalGrossEur = BigDecimal.ZERO;

  @Column(name = "total_income_tax_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalIncomeTaxEur = BigDecimal.ZERO;

  @Column(name = "total_employee_sv_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalEmployeeSvEur = BigDecimal.ZERO;

  @Column(name = "total_approved_deductions_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalApprovedDeductionsEur = BigDecimal.ZERO;

  @Column(name = "total_net_pay_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalNetPayEur = BigDecimal.ZERO;

  @Column(name = "total_employer_sv_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalEmployerSvEur = BigDecimal.ZERO;

  @Column(name = "total_employer_cost_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalEmployerCostEur = BigDecimal.ZERO;

  @Column(name = "payable_tax_finanzamt_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal payableTaxFinanzamtEur = BigDecimal.ZERO;

  @Column(name = "payable_sv_total_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal payableSvTotalEur = BigDecimal.ZERO;

  @Column(name = "journal_variance_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal journalVarianceEur = BigDecimal.ZERO;

  @Column(name = "is_balanced", nullable = false)
  public Boolean isBalanced = true;

  @Column(name = "report_status", nullable = false, length = 30)
  public String reportStatus = "FINAL";

  @Column(name = "reconciliation_json", columnDefinition = "TEXT")
  public String reconciliationJson;

  @Column(name = "generated_by_user_id", length = 255)
  public String generatedByUserId;

  @Column(name = "generated_at_utc", nullable = false)
  public Instant generatedAtUtc = Instant.now();
}
