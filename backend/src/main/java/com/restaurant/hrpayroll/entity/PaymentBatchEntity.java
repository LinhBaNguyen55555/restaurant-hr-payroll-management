package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "payment_batches")
public class PaymentBatchEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "payment_batch_id")
  public Long paymentBatchId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "batch_reference", nullable = false, unique = true, length = 60)
  public String batchReference;

  @Column(name = "status", nullable = false, length = 30)
  public String status = "DRAFT"; // DRAFT, DRAFT_BLOCKED, PENDING_FINANCE_APPROVAL, FINANCE_APPROVED, EXPORTED, REJECTED

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();

  @Column(name = "legal_entity_id", length = 255)
  public String legalEntityId;

  @Column(name = "period_code", length = 20)
  public String periodCode;

  @Column(name = "total_amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal totalAmountEur = BigDecimal.ZERO;

  @Column(name = "instruction_count", nullable = false)
  public Integer instructionCount = 0;

  @Column(name = "bank_channel", length = 60)
  public String bankChannel;

  @Column(name = "prepared_by_user_id", length = 255)
  public String preparedByUserId;

  @Column(name = "approved_by_user_id", length = 255)
  public String approvedByUserId;

  @Column(name = "approved_at_utc")
  public Instant approvedAtUtc;

  @Column(name = "exported_by_user_id", length = 255)
  public String exportedByUserId;

  @Column(name = "exported_at_utc")
  public Instant exportedAtUtc;

  @Column(name = "sepa_xml_checksum", length = 128)
  public String sepaXmlChecksum;

  @Column(name = "rejection_reason", length = 500)
  public String rejectionReason;
}
