package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "compliance_resolution_history")
public class ComplianceResolutionHistoryEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "history_id")
  public Long historyId;

  @Column(name = "incident_id", nullable = false)
  public Long incidentId;

  @Column(name = "action_type", nullable = false, length = 40)
  public String actionType; // DETECTED, ACKNOWLEDGED, JUSTIFIED, ESCALATED_HR, RESOLVED, REMEDIATED

  @Column(name = "previous_status", length = 25)
  public String previousStatus;

  @Column(name = "new_status", nullable = false, length = 25)
  public String newStatus;

  @Column(name = "actor_user_id", nullable = false, length = 255)
  public String actorUserId;

  @Column(name = "actor_role", length = 100)
  public String actorRole;

  @Column(name = "justification_notes", length = 1000)
  public String justificationNotes;

  @Column(name = "evidence_url", length = 255)
  public String evidenceUrl;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
