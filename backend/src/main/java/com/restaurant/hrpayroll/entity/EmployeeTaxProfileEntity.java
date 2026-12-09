package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "employee_tax_profiles")
public class EmployeeTaxProfileEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "tax_profile_id")
  public Long taxProfileId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "valid_from", nullable = false)
  public LocalDate validFrom;

  @Column(name = "valid_to")
  public LocalDate validTo;

  @Column(name = "tax_class")
  public Integer taxClass; // 1..6

  @Column(name = "church_tax_indicator", length = 20)
  public String churchTaxIndicator = "NONE"; // NONE, EV, RK, AK

  @Column(name = "child_allowance_factor", precision = 5, scale = 2)
  public BigDecimal childAllowanceFactor = BigDecimal.ZERO;

  @Column(name = "elstam_status", nullable = false, length = 30)
  public String elstamStatus = "NOT_SYNCED"; // NOT_SYNCED, SIMULATED, MANUAL_VERIFIED, LIVE_SYNCED

  @Column(name = "verification_status", nullable = false, length = 30)
  public String verificationStatus = "PENDING_REVIEW"; // PENDING_REVIEW, VERIFIED, REJECTED

  @Column(name = "tax_id_nr", length = 20)
  public String taxIdNr;

  @Column(name = "federal_state_code", length = 4)
  public String federalStateCode;

  @Column(name = "source", nullable = false, length = 30)
  public String source = "MANUAL"; // MANUAL, ELSTAM_SIMULATOR, ELSTAM_LIVE

  @Column(name = "version_number", nullable = false)
  public Integer versionNumber = 1;

  @Column(name = "tax_factor", precision = 5, scale = 4)
  public BigDecimal taxFactor;

  @Column(name = "tax_free_allowance_annual_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal taxFreeAllowanceAnnualEur = BigDecimal.ZERO;

  @Column(name = "additional_annual_amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal additionalAnnualAmountEur = BigDecimal.ZERO;

  @Column(name = "single_parent_relief", nullable = false)
  public Boolean singleParentRelief = false;

  @Column(name = "notes", length = 400)
  public String notes;
}
