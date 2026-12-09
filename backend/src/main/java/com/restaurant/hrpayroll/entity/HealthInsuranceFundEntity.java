package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "health_insurance_funds")
public class HealthInsuranceFundEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "fund_id")
  public Long fundId;

  @Column(name = "fund_code", nullable = false, unique = true, length = 40)
  public String fundCode;

  @Column(name = "fund_display_name", nullable = false, length = 140)
  public String fundDisplayName;

  @Column(name = "fund_type", nullable = false, length = 30)
  public String fundType = "STATUTORY"; // STATUTORY, PRIVATE, MINIJOB_CENTRAL

  @Column(name = "approval_status", nullable = false, length = 30)
  public String approvalStatus = "APPROVED";

  @Column(name = "additional_contribution_rate", nullable = false, precision = 6, scale = 4)
  public BigDecimal additionalContributionRate = new BigDecimal("0.0250");
}
