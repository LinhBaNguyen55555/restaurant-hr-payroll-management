package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "payslip_items")
public class PayslipItemEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "payslip_item_id")
  public Long payslipItemId;

  @Column(name = "payslip_id", nullable = false)
  public Long payslipId;

  @Column(name = "section", nullable = false, length = 35)
  public String section; // EARNING, TAX, SOCIAL_INSURANCE, DEDUCTION, EMPLOYER_CONTRIBUTION

  @Column(name = "item_code", nullable = false, length = 60)
  public String itemCode;

  @Column(name = "label_vi", nullable = false, length = 200)
  public String labelVi;

  @Column(name = "label_de", nullable = false, length = 200)
  public String labelDe;

  @Column(name = "quantity", precision = 12, scale = 4)
  public BigDecimal quantity;

  @Column(name = "rate_eur", precision = 12, scale = 4)
  public BigDecimal rateEur;

  @Column(name = "amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal amountEur = BigDecimal.ZERO;

  @Column(name = "tax_treatment", length = 30)
  public String taxTreatment;

  @Column(name = "sv_treatment", length = 30)
  public String svTreatment;
}
