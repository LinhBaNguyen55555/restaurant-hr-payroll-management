package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "social_insurance_rules")
public class SocialInsuranceRuleEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "rule_id")
  public Long ruleId;

  @Column(name = "rule_code", nullable = false, length = 60)
  public String ruleCode;

  @Column(name = "rule_version", nullable = false, length = 40)
  public String ruleVersion;

  @Column(name = "valid_year", nullable = false)
  public Integer validYear;

  @Column(name = "effective_from", nullable = false)
  public LocalDate effectiveFrom;

  @Column(name = "effective_to")
  public LocalDate effectiveTo;

  @Column(name = "kv_general_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal kvGeneralRate;

  @Column(name = "kv_reduced_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal kvReducedRate;

  @Column(name = "default_kv_additional_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal defaultKvAdditionalRate;

  @Column(name = "pv_base_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal pvBaseRate;

  @Column(name = "pv_childless_surcharge_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal pvChildlessSurchargeRate;

  @Column(name = "pv_child_discount_per_child", nullable = false, precision = 6, scale = 4)
  public BigDecimal pvChildDiscountPerChild;

  @Column(name = "rv_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal rvRate;

  @Column(name = "av_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal avRate;

  @Column(name = "u1_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal u1Rate;

  @Column(name = "u2_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal u2Rate;

  @Column(name = "insolvency_u3_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal insolvencyU3Rate;

  @Column(name = "minijob_kv_employer_flat_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal minijobKvEmployerFlatRate;

  @Column(name = "minijob_rv_employer_flat_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal minijobRvEmployerFlatRate;

  @Column(name = "minijob_rv_employee_topup_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal minijobRvEmployeeTopupRate;

  @Column(name = "bbg_kv_pv_monthly_eur", nullable = false, precision = 12, scale = 2)
  public BigDecimal bbgKvPvMonthlyEur;

  @Column(name = "bbg_rv_av_monthly_eur", nullable = false, precision = 12, scale = 2)
  public BigDecimal bbgRvAvMonthlyEur;

  @Column(name = "minijob_threshold_eur", nullable = false, precision = 12, scale = 2)
  public BigDecimal minijobThresholdEur;

  @Column(name = "midijob_upper_eur", nullable = false, precision = 12, scale = 2)
  public BigDecimal midijobUpperEur;

  @Column(name = "midijob_factor_f", nullable = false, precision = 8, scale = 6)
  public BigDecimal midijobFactorF;

  @Column(name = "sfn_svev_hourly_cap_eur", nullable = false, precision = 10, scale = 2)
  public BigDecimal sfnSvevHourlyCapEur = new BigDecimal("25.00");

  @Column(name = "validation_status", nullable = false, length = 35)
  public String validationStatus = "APPROVED";

  @Column(name = "source_reference", length = 300)
  public String sourceReference;

  @Column(name = "active", nullable = false)
  public Boolean active = true;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
