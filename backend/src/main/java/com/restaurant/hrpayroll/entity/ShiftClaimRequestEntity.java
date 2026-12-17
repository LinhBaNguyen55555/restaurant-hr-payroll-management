package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "shift_claim_requests")
public class ShiftClaimRequestEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "claim_id")
  public Long claimId;

  @Column(name = "shift_id", nullable = false)
  public Long shiftId;

  @Column(name = "offered_shift_id")
  public Long offeredShiftId;

  @Column(name = "branch_id", nullable = false)
  public String branchId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "status", nullable = false, length = 30)
  public String status = "PENDING_MANAGER"; // PENDING_MANAGER, APPROVED, REJECTED, CANCELLED

  @Column(name = "note", length = 500)
  public String note;

  @Column(name = "reviewed_by_user_id", length = 255)
  public String reviewedByUserId;

  @Column(name = "decision_notes", length = 500)
  public String decisionNotes;

  @Column(name = "reviewed_at_utc")
  public Instant reviewedAtUtc;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
