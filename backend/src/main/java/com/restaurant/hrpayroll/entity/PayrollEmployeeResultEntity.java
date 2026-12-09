package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "payroll_employee_results")
public class PayrollEmployeeResultEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "result_id")
  public Long resultId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "gross_pay_eur", precision = 14, scale = 2)
  public BigDecimal grossPayEur = BigDecimal.ZERO;

  @Column(name = "income_tax_eur", precision = 14, scale = 2)
  public BigDecimal incomeTaxEur = BigDecimal.ZERO;

  @Column(name = "employee_social_contributions_eur", precision = 14, scale = 2)
  public BigDecimal employeeSocialContributionsEur = BigDecimal.ZERO;

  @Column(name = "other_deductions_eur", precision = 14, scale = 2)
  public BigDecimal otherDeductionsEur = BigDecimal.ZERO;

  @Column(name = "net_pay_eur", precision = 14, scale = 2)
  public BigDecimal netPayEur = BigDecimal.ZERO;

  @Column(name = "employer_social_contributions_eur", precision = 14, scale = 2)
  public BigDecimal employerSocialContributionsEur = BigDecimal.ZERO;

  @Column(name = "result_status", nullable = false, length = 30)
  public String resultStatus = "NOT_CALCULATED"; // NOT_CALCULATED, GROSS_CALCULATED, TAX_CALCULATED, BLOCKED
}
