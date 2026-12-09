package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "integration_incidents")
public class IntegrationIncidentEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "incident_id")
  public Long incidentId;

  @Column(name = "channel", nullable = false, length = 50)
  public String channel; // CSV_IMPORT, ELSTAM, ELSTER, DEUEV, SEPA_BANK, ATTENDANCE_SYNC

  @Column(name = "severity", nullable = false, length = 30)
  public String severity = "WARNING"; // INFO, WARNING, CRITICAL

  @Column(name = "idempotency_key", length = 120)
  public String idempotencyKey;

  @Column(name = "summary_vi", nullable = false, length = 500)
  public String summaryVi;

  @Column(name = "summary_de", nullable = false, length = 500)
  public String summaryDe;

  @Column(name = "technical_detail", columnDefinition = "TEXT")
  public String technicalDetail;

  @Column(name = "status", nullable = false, length = 30)
  public String status = "OPEN"; // OPEN, RETRYING, RESOLVED

  @Column(name = "retry_count", nullable = false)
  public Integer retryCount = 0;

  @Column(name = "resolved_by_user_id", length = 255)
  public String resolvedByUserId;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();

  @Column(name = "resolved_at_utc")
  public Instant resolvedAtUtc;
}
