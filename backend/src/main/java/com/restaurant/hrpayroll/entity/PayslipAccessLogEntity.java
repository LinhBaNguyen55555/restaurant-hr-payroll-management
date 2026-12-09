package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "payslip_access_logs")
public class PayslipAccessLogEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "access_log_id")
  public Long accessLogId;

  @Column(name = "payslip_id", nullable = false)
  public Long payslipId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "actor_user_id", nullable = false, length = 255)
  public String actorUserId;

  @Column(name = "action_type", nullable = false, length = 25)
  public String actionType; // VIEW, DOWNLOAD

  @Column(name = "ip_address", length = 80)
  public String ipAddress;

  @Column(name = "user_agent", length = 240)
  public String userAgent;

  @Column(name = "accessed_at_utc", nullable = false)
  public Instant accessedAtUtc = Instant.now();
}
