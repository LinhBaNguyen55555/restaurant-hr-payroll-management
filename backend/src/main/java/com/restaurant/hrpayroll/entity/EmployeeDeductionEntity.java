package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "employee_deductions")
public class EmployeeDeductionEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "deduction_id")
  public Long deductionId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "deduction_code", nullable = false, length = 50)
  public String deductionCode;

  @Column(name = "description", nullable = false, length = 180)
  public String description;

  @Column(name = "amount_eur", nullable = false, precision = 14, scale = 2)
  public BigDecimal amountEur = BigDecimal.ZERO;

  @Column(name = "valid_from", nullable = false)
  public LocalDate validFrom;

  @Column(name = "valid_to")
  public LocalDate validTo;

  @Column(name = "approval_status", nullable = false, length = 30)
  public String approvalStatus = "PENDING_REVIEW"; // PENDING_REVIEW, APPROVED, REJECTED, CANCELLED

  @Column(name = "deduction_category", nullable = false, length = 40)
  public String deductionCategory = "OTHER"; // ADVANCE_REPAYMENT, MEAL_CO_PAY, GARNISHMENT, DAMAGE_RECOVERY, UNION_DUES, OTHER

  @Column(name = "legal_basis", nullable = false, length = 200)
  public String legalBasis = "";

  @Column(name = "max_percent_of_net", precision = 5, scale = 2)
  public BigDecimal maxPercentOfNet;

  @Column(name = "target_period_id")
  public Long targetPeriodId;

  @Column(name = "approved_by_user_id", length = 255)
  public String approvedByUserId;

  @Column(name = "approved_at_utc")
  public Instant approvedAtUtc;

  @Column(name = "rejection_reason", length = 400)
  public String rejectionReason;
}
