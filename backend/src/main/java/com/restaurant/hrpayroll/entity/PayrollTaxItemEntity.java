package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "payroll_tax_items")
public class PayrollTaxItemEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "tax_item_id")
  public Long taxItemId;

  @Column(name = "tax_run_id", nullable = false)
  public Long taxRunId;

  @Column(name = "result_id")
  public Long resultId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "tax_category", nullable = false, length = 30)
  public String taxCategory; // LOHNSTEUER, SOLIDARITAETSZUSCHLAG, KIRCHENSTEUER

  @Column(name = "taxable_basis_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal taxableBasisEur = BigDecimal.ZERO;

  @Column(name = "tax_free_allowance_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal taxFreeAllowanceEur = BigDecimal.ZERO;

  @Column(name = "applied_rate_info", length = 160)
  public String appliedRateInfo;

  @Column(name = "amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal amountEur = BigDecimal.ZERO;

  @Column(name = "federal_state_code", length = 4)
  public String federalStateCode;

  @Column(name = "church_tax_indicator", length = 20)
  public String churchTaxIndicator;

  @Column(name = "pap_version", nullable = false, length = 30)
  public String papVersion;
}
