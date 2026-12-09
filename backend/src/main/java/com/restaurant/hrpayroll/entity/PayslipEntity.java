package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payslips")
public class PayslipEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "payslip_id")
  public Long payslipId;

  @Column(name = "result_id", nullable = false)
  public Long resultId;

  @Column(name = "payslip_number", nullable = false, unique = true, length = 60)
  public String payslipNumber;

  @Column(name = "document_object_key", length = 240)
  public String documentObjectKey;

  @Column(name = "issue_status", nullable = false, length = 25)
  public String issueStatus = "ISSUED"; // NOT_ISSUED, ISSUED, SUPERSEDED, CANCELLED

  @Column(name = "issued_at_utc")
  public Instant issuedAtUtc;

  @Column(name = "payroll_run_id")
  public Long payrollRunId;

  @Column(name = "period_id")
  public Long periodId;

  @Column(name = "employee_id")
  public Long employeeId;

  @Column(name = "version_number", nullable = false)
  public Integer versionNumber = 1;

  @Column(name = "legal_entity_name", length = 180)
  public String legalEntityName;

  @Column(name = "employee_name_snapshot", length = 180)
  public String employeeNameSnapshot;

  @Column(name = "employee_code_snapshot", length = 40)
  public String employeeCodeSnapshot;

  @Column(name = "tax_class_snapshot")
  public Integer taxClassSnapshot;

  @Column(name = "insurance_category_snapshot", length = 40)
  public String insuranceCategorySnapshot;

  @Column(name = "gross_pay_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal grossPayEur = BigDecimal.ZERO;

  @Column(name = "income_tax_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal incomeTaxEur = BigDecimal.ZERO;

  @Column(name = "employee_sv_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal employeeSvEur = BigDecimal.ZERO;

  @Column(name = "deductions_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal deductionsEur = BigDecimal.ZERO;

  @Column(name = "employer_sv_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal employerSvEur = BigDecimal.ZERO;

  @Column(name = "net_pay_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal netPayEur = BigDecimal.ZERO;

  @Column(name = "is_immutable", nullable = false)
  public Boolean isImmutable = true;

  @Column(name = "superseded_by_payslip_id")
  public Long supersededByPayslipId;

  @Column(name = "issued_by_user_id", length = 255)
  public String issuedByUserId;
}
