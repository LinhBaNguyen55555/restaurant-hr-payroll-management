package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "sv_contribution_details")
public class SvContributionDetailEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "sv_detail_id")
  public Long svDetailId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "insurance_profile_id")
  public Long insuranceProfileId;

  @Column(name = "rule_version", nullable = false, length = 40)
  public String ruleVersion;

  @Column(name = "branch_type", nullable = false, length = 30)
  public String branchType; // KV, KV_ZUSATZ, PV, RV, AV, MINIJOB_RV_TOPUP

  @Column(name = "assessment_base_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal assessmentBaseEur = BigDecimal.ZERO;

  @Column(name = "applied_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal appliedRate = BigDecimal.ZERO;

  @Column(name = "amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal amountEur = BigDecimal.ZERO;

  @Column(name = "cap_applied_eur", precision = 12, scale = 2)
  public BigDecimal capAppliedEur;

  @Column(name = "calculation_note", length = 300)
  public String calculationNote;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
