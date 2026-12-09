package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "elstam_events")
public class ElstamEventEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "elstam_event_id")
  public Long elstamEventId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "tax_profile_id")
  public Long taxProfileId;

  @Column(name = "event_type", nullable = false, length = 40)
  public String eventType; // MANUAL_UPDATE, MOCK_RETRIEVAL, LIVE_SYNC_ATTEMPT

  @Column(name = "channel_mode", nullable = false, length = 30)
  public String channelMode; // MANUAL, ELSTAM_SIMULATOR, ELSTAM_LIVE

  @Column(name = "status", nullable = false, length = 35)
  public String status; // APPLIED, BLOCKED_LIVE_NOT_ENABLED, PENDING

  @Column(name = "source_version", nullable = false)
  public Integer sourceVersion = 1;

  @Column(name = "payload_json", columnDefinition = "json")
  public String payloadJson;

  @Column(name = "message", nullable = false, length = 500)
  public String message;

  @Column(name = "created_by_user_id", length = 255)
  public String createdByUserId;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
