package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "payroll_periods")
public class PayrollPeriodEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "period_id")
  public Long periodId;

  @Column(name = "legal_entity_id", nullable = false, length = 255)
  public String legalEntityId;

  @Column(name = "period_code", nullable = false, length = 20)
  public String periodCode;

  @Column(name = "period_start", nullable = false)
  public LocalDate periodStart;

  @Column(name = "period_end", nullable = false)
  public LocalDate periodEnd;

  @Column(name = "payment_due_date")
  public LocalDate paymentDueDate;

  @Column(name = "status", nullable = false, length = 25)
  public String status = "OPEN"; // OPEN, PLANNED, LOCKED
}
