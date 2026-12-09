package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "employer_contribution_details")
public class EmployerContributionDetailEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "employer_sv_id")
  public Long employerSvId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "insurance_profile_id")
  public Long insuranceProfileId;

  @Column(name = "rule_version", nullable = false, length = 40)
  public String ruleVersion;

  @Column(name = "branch_type", nullable = false, length = 30)
  public String branchType; // KV, KV_ZUSATZ, PV, RV, AV, MINIJOB_KV_PAUSCHAL, MINIJOB_RV_PAUSCHAL, UMLAGE_U1, UMLAGE_U2, INSOLVENZ_U3

  @Column(name = "assessment_base_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal assessmentBaseEur = BigDecimal.ZERO;

  @Column(name = "applied_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal appliedRate = BigDecimal.ZERO;

  @Column(name = "amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal amountEur = BigDecimal.ZERO;

  @Column(name = "accounting_cost_center_id")
  public Long accountingCostCenterId;

  @Column(name = "calculation_note", length = 300)
  public String calculationNote;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
