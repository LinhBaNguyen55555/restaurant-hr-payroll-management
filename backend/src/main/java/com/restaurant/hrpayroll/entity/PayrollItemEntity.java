package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "payroll_items")
public class PayrollItemEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "item_id")
  public Long itemId;

  @Column(name = "result_id", nullable = false)
  public Long resultId;

  @Column(name = "item_code", nullable = false, length = 60)
  public String itemCode;

  @Column(name = "item_type", nullable = false, length = 25)
  public String itemType; // BASE_PAY, ALLOWANCE, EARNING, BONUS, PAID_ABSENCE

  @Column(name = "description", nullable = false, length = 180)
  public String description;

  @Column(name = "quantity", precision = 12, scale = 4)
  public BigDecimal quantity;

  @Column(name = "rate_eur", precision = 12, scale = 4)
  public BigDecimal rateEur;

  @Column(name = "amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal amountEur = BigDecimal.ZERO;

  @Column(name = "income_tax_treatment", nullable = false, length = 30)
  public String incomeTaxTreatment = "TAXABLE"; // TAXABLE, TAX_EXEMPT, FLAT_TAX, REVIEW_REQUIRED

  @Column(name = "social_insurance_treatment", nullable = false, length = 30)
  public String socialInsuranceTreatment = "SV_SUBJECT"; // SV_SUBJECT, SV_EXEMPT, REVIEW_REQUIRED

  @Column(name = "source_reference", length = 100)
  public String sourceReference;

  @Column(name = "branch_id", length = 255)
  public String branchId;

  @Column(name = "cost_center_id")
  public Long costCenterId;

  @Column(name = "earning_type_id")
  public Long earningTypeId;

  @Column(name = "tax_exempt_amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal taxExemptAmountEur = BigDecimal.ZERO;

  @Column(name = "sv_exempt_amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal svExemptAmountEur = BigDecimal.ZERO;
}
