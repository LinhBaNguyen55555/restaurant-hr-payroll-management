package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "compliance_rules")
public class ComplianceRuleEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "compliance_rule_id")
  public Long complianceRuleId;

  @Column(name = "rule_code", nullable = false, length = 60)
  public String ruleCode;

  @Column(name = "valid_from", nullable = false)
  public LocalDate validFrom;

  @Column(name = "valid_to")
  public LocalDate validTo;

  @Column(name = "legal_reference", nullable = false, length = 180)
  public String legalReference;

  @Column(name = "parameters_json", columnDefinition = "json")
  public String parametersJson;

  @Column(name = "review_status", nullable = false, length = 30)
  public String reviewStatus = "APPROVED";

  @Column(name = "title_vi", length = 180)
  public String titleVi;

  @Column(name = "title_de", length = 180)
  public String titleDe;

  @Column(name = "default_severity", nullable = false, length = 20)
  public String defaultSeverity = "WARNING";

  @Column(name = "legal_entity_id", length = 255)
  public String legalEntityId;

  @Column(name = "rule_version", nullable = false, length = 40)
  public String ruleVersion = "ARBZG_2026_V1";
}
