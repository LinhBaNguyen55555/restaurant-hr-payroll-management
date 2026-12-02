package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "attendance_idempotency_keys")
public class AttendanceIdempotencyEntity {

  @Id
  @Column(name = "idempotency_key", length = 120)
  public String idempotencyKey;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "action_type", nullable = false, length = 40)
  public String actionType;

  @Column(name = "target_id", nullable = false)
  public Long targetId;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
