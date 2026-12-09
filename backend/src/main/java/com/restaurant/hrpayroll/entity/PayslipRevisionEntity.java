package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "payslip_revisions")
public class PayslipRevisionEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "revision_id")
  public Long revisionId;

  @Column(name = "payslip_id", nullable = false)
  public Long payslipId;

  @Column(name = "previous_payslip_id")
  public Long previousPayslipId;

  @Column(name = "revision_type", nullable = false, length = 30)
  public String revisionType; // INITIAL_ISSUE, CORRECTION_REISSUE, VOID_CANCEL

  @Column(name = "reason", nullable = false, length = 400)
  public String reason;

  @Column(name = "actor_user_id", nullable = false, length = 255)
  public String actorUserId;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
