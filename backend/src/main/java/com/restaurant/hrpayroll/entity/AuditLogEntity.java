package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "audit_logs")
public class AuditLogEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "audit_id")
  public Long auditId;

  @Column(name = "actor_user_id")
  public Long actorUserId;

  @Column(name = "entity_name", nullable = false, length = 100)
  public String entityName;

  @Column(name = "entity_identifier", nullable = false, length = 100)
  public String entityIdentifier;

  @Column(name = "action_name", nullable = false, length = 80)
  public String actionName;

  @Column(name = "old_value_redacted_json", columnDefinition = "json")
  public String oldValueRedactedJson;

  @Column(name = "new_value_redacted_json", columnDefinition = "json")
  public String newValueRedactedJson;

  @Column(name = "occurred_at_utc", nullable = false)
  public Instant occurredAtUtc = Instant.now();

  @Column(name = "actor_email", length = 255)
  public String actorEmail;

  @Column(name = "actor_role", length = 100)
  public String actorRole;

  @Column(name = "module_category", length = 60)
  public String moduleCategory;

  @Column(name = "legal_entity_id", length = 255)
  public String legalEntityId;

  @Column(name = "summary_vi", length = 500)
  public String summaryVi;

  @Column(name = "summary_de", length = 500)
  public String summaryDe;

  @Column(name = "ip_address", length = 64)
  public String ipAddress;
}
