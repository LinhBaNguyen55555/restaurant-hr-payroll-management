package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "shift_revisions")
public class ShiftRevisionEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "revision_id")
  public Long revisionId;

  @Column(name = "shift_id", nullable = false)
  public Long shiftId;

  @Column(name = "branch_id", nullable = false)
  public String branchId;

  @Column(name = "version_number", nullable = false)
  public Integer versionNumber = 1;

  @Column(name = "action_type", nullable = false, length = 40)
  public String actionType; // CREATED, PUBLISHED, UPDATED, CANCELLED, CLAIMED, SWAPPED

  @Column(name = "changed_by_user_id", length = 255)
  public String changedByUserId;

  @Column(name = "change_reason", length = 500)
  public String changeReason;

  @Column(name = "previous_start_utc")
  public Instant previousStartUtc;

  @Column(name = "previous_end_utc")
  public Instant previousEndUtc;

  @Column(name = "previous_employee_id")
  public Long previousEmployeeId;

  @Column(name = "new_start_utc")
  public Instant newStartUtc;

  @Column(name = "new_end_utc")
  public Instant newEndUtc;

  @Column(name = "new_employee_id")
  public Long newEmployeeId;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
