package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "payroll_rule_sets")
public class PayrollRuleSetEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "rule_set_id")
  public Long ruleSetId;

  @Column(name = "rule_set_code", nullable = false, length = 60)
  public String ruleSetCode;

  @Column(name = "rule_category", nullable = false, length = 30)
  public String ruleCategory; // GROSS, INCOME_TAX, SOCIAL_INSURANCE, ALLOWANCE

  @Column(name = "effective_from", nullable = false)
  public LocalDate effectiveFrom;

  @Column(name = "effective_to")
  public LocalDate effectiveTo;

  @Column(name = "engine_version", length = 40)
  public String engineVersion;

  @Column(name = "validation_status", nullable = false, length = 35)
  public String validationStatus = "NOT_VALIDATED"; // DRAFT, NOT_VALIDATED, APPROVED_ACTIVE, SUPERSEDED

  @Column(name = "source_reference", length = 500)
  public String sourceReference;

  @Column(name = "version_number", nullable = false)
  public Integer versionNumber = 1;

  @Column(name = "approved_by_user_id", length = 255)
  public String approvedByUserId;

  @Column(name = "approved_at_utc")
  public Instant approvedAtUtc;

  @Column(name = "notes", length = 500)
  public String notes;
}
