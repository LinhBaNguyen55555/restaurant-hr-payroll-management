package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "earning_types")
public class EarningTypeEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "earning_type_id")
  public Long earningTypeId;

  @Column(name = "legal_entity_id", nullable = false, length = 255)
  public String legalEntityId;

  @Column(name = "code", nullable = false, length = 60)
  public String code;

  @Column(name = "name_vi", nullable = false, length = 180)
  public String nameVi;

  @Column(name = "name_de", nullable = false, length = 180)
  public String nameDe;

  @Column(name = "frequency", nullable = false, length = 20)
  public String frequency = "RECURRING"; // RECURRING, ONE_TIME

  @Column(name = "default_amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal defaultAmountEur = BigDecimal.ZERO;

  @Column(name = "income_tax_treatment", nullable = false, length = 30)
  public String incomeTaxTreatment = "TAXABLE"; // TAXABLE, TAX_EXEMPT, FLAT_TAX, REVIEW_REQUIRED

  @Column(name = "social_insurance_treatment", nullable = false, length = 30)
  public String socialInsuranceTreatment = "SV_SUBJECT"; // SV_SUBJECT, SV_EXEMPT, REVIEW_REQUIRED

  @Column(name = "counts_for_min_wage", nullable = false)
  public Boolean countsForMinWage = true;

  @Column(name = "active", nullable = false)
  public Boolean active = true;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
