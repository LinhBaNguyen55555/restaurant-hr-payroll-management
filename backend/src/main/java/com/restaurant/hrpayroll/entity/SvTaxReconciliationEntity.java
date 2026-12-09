package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "sv_tax_reconciliations")
public class SvTaxReconciliationEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "recon_id")
  public Long reconId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "item_code", nullable = false, length = 60)
  public String itemCode;

  @Column(name = "gross_amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal grossAmountEur = BigDecimal.ZERO;

  @Column(name = "tax_exempt_amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal taxExemptAmountEur = BigDecimal.ZERO;

  @Column(name = "sv_exempt_amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal svExemptAmountEur = BigDecimal.ZERO;

  @Column(name = "tax_exempt_but_sv_subject_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal taxExemptButSvSubjectEur = BigDecimal.ZERO;

  @Column(name = "svev_cap_eur", nullable = false, precision = 10, scale = 2)
  public BigDecimal svevCapEur = new BigDecimal("25.00");

  @Column(name = "explanation_vi", nullable = false, length = 500)
  public String explanationVi;

  @Column(name = "explanation_de", nullable = false, length = 500)
  public String explanationDe;

  @Column(name = "legal_basis", nullable = false, length = 120)
  public String legalBasis;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
