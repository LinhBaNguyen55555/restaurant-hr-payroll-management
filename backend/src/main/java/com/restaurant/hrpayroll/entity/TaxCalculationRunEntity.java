package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "tax_calculation_runs")
public class TaxCalculationRunEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "tax_run_id")
  public Long taxRunId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "period_id", nullable = false)
  public Long periodId;

  @Column(name = "legal_entity_id", nullable = false, length = 255)
  public String legalEntityId;

  @Column(name = "pap_version", nullable = false, length = 30)
  public String papVersion; // PAP_2025, PAP_2026, PAP_2027

  @Column(name = "tax_year", nullable = false)
  public Integer taxYear;

  @Column(name = "is_retro_recalculation", nullable = false)
  public Boolean isRetroRecalculation = false;

  @Column(name = "status", nullable = false, length = 30)
  public String status = "CALCULATED"; // CALCULATED, BLOCKED, OVERRIDDEN

  @Column(name = "total_taxable_basis_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalTaxableBasisEur = BigDecimal.ZERO;

  @Column(name = "total_lohnsteuer_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalLohnsteuerEur = BigDecimal.ZERO;

  @Column(name = "total_solz_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalSolzEur = BigDecimal.ZERO;

  @Column(name = "total_kist_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalKistEur = BigDecimal.ZERO;

  @Column(name = "calculated_by_user_id", nullable = false, length = 255)
  public String calculatedByUserId;

  @Column(name = "calculated_at_utc", nullable = false)
  public Instant calculatedAtUtc = Instant.now();
}
