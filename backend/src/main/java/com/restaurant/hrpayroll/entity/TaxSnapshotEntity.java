package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "tax_snapshots")
public class TaxSnapshotEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "snapshot_id")
  public Long snapshotId;

  @Column(name = "tax_run_id", nullable = false)
  public Long taxRunId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "pap_version", nullable = false, length = 30)
  public String papVersion;

  @Column(name = "tax_profile_version", nullable = false)
  public Integer taxProfileVersion = 1;

  @Column(name = "taxable_basis_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal taxableBasisEur = BigDecimal.ZERO;

  @Column(name = "tax_free_allowance_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal taxFreeAllowanceEur = BigDecimal.ZERO;

  @Column(name = "lohnsteuer_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal lohnsteuerEur = BigDecimal.ZERO;

  @Column(name = "solz_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal solzEur = BigDecimal.ZERO;

  @Column(name = "kist_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal kistEur = BigDecimal.ZERO;

  @Column(name = "total_tax_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalTaxEur = BigDecimal.ZERO;

  @Column(name = "input_snapshot_json", nullable = false, columnDefinition = "json")
  public String inputSnapshotJson;

  @Column(name = "trace_json", nullable = false, columnDefinition = "json")
  public String traceJson;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
