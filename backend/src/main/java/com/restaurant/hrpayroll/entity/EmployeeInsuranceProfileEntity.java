package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "employee_insurance_profiles")
public class EmployeeInsuranceProfileEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "insurance_profile_id")
  public Long insuranceProfileId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "fund_id")
  public Long fundId;

  @Column(name = "valid_from", nullable = false)
  public LocalDate validFrom;

  @Column(name = "valid_to")
  public LocalDate validTo;

  @Column(name = "insurance_category", nullable = false, length = 40)
  public String insuranceCategory = "REGULAR_COMPULSORY"; // REGULAR_COMPULSORY, MIDIJOB, MINIJOB, VOLUNTARY_STATUTORY, PRIVATE_EXEMPT, NOT_DETERMINED

  @Column(name = "pension_category", nullable = false, length = 30)
  public String pensionCategory = "SUBJECT"; // SUBJECT, EXEMPT, MINIJOB_TOPUP, REVIEW_REQUIRED

  @Column(name = "unemployment_category", nullable = false, length = 30)
  public String unemploymentCategory = "SUBJECT"; // SUBJECT, EXEMPT, REVIEW_REQUIRED

  @Column(name = "care_insurance_category", nullable = false, length = 30)
  public String careInsuranceCategory = "SUBJECT"; // SUBJECT, EXEMPT, REVIEW_REQUIRED

  @Column(name = "verification_status", nullable = false, length = 30)
  public String verificationStatus = "PENDING_REVIEW"; // PENDING_REVIEW, VERIFIED, REJECTED

  @Column(name = "legal_basis", length = 200)
  public String legalBasis;

  @Column(name = "is_childless_surcharge", nullable = false)
  public Boolean isChildlessSurcharge = false;

  @Column(name = "eligible_children_count", nullable = false)
  public Integer eligibleChildrenCount = 0;

  @Column(name = "kv_additional_rate_override", precision = 6, scale = 4)
  public BigDecimal kvAdditionalRateOverride;

  @Column(name = "rv_exemption_minijob", nullable = false)
  public Boolean rvExemptionMinijob = false;

  @Column(name = "notes", length = 400)
  public String notes;
}
