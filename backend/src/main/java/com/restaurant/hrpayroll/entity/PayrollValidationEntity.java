package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "payroll_validations")
public class PayrollValidationEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "validation_id")
  public Long validationId;

  @Column(name = "payroll_run_id", nullable = false)
  public Long payrollRunId;

  @Column(name = "tax_run_id")
  public Long taxRunId;

  @Column(name = "employee_id")
  public Long employeeId;

  @Column(name = "phase", nullable = false, length = 20)
  public String phase; // GROSS, TAX, LOCK

  @Column(name = "rule_code", nullable = false, length = 50)
  public String ruleCode;

  @Column(name = "severity", nullable = false, length = 20)
  public String severity; // BLOCKER, WARNING

  @Column(name = "overridable", nullable = false)
  public Boolean overridable = false;

  @Column(name = "message_vi", nullable = false, length = 500)
  public String messageVi;

  @Column(name = "message_de", nullable = false, length = 500)
  public String messageDe;

  @Column(name = "status", nullable = false, length = 25)
  public String status = "OPEN"; // OPEN, RESOLVED, OVERRIDDEN

  @Column(name = "override_reason", length = 500)
  public String overrideReason;

  @Column(name = "overridden_by_user_id", length = 255)
  public String overriddenByUserId;

  @Column(name = "overridden_at_utc")
  public Instant overriddenAtUtc;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
