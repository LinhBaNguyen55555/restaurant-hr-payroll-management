package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "employee_earnings")
public class EmployeeEarningEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "employee_earning_id")
  public Long employeeEarningId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "earning_type_id", nullable = false)
  public Long earningTypeId;

  @Column(name = "amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal amountEur = BigDecimal.ZERO;

  @Column(name = "valid_from", nullable = false)
  public LocalDate validFrom;

  @Column(name = "valid_to")
  public LocalDate validTo;

  @Column(name = "target_period_id")
  public Long targetPeriodId;

  @Column(name = "branch_id", length = 255)
  public String branchId;

  @Column(name = "notes", length = 400)
  public String notes;

  @Column(name = "status", nullable = false, length = 25)
  public String status = "ACTIVE"; // ACTIVE, CANCELLED

  @Column(name = "created_by_user_id", length = 255)
  public String createdByUserId;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
