package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "employee_busy_schedules")
public class EmployeeBusyScheduleEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "busy_id")
  public Long busyId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "schedule_kind", nullable = false, length = 30)
  public String scheduleKind = "ONE_TIME"; // ONE_TIME, RECURRING_WEEKDAY

  @Column(name = "start_date", nullable = false)
  public LocalDate startDate;

  @Column(name = "end_date")
  public LocalDate endDate;

  @Column(name = "day_of_week")
  public Integer dayOfWeek; // ISO-8601: 1 (Mon) .. 7 (Sun)

  @Column(name = "is_all_day", nullable = false)
  public Boolean isAllDay = false;

  @JdbcTypeCode(SqlTypes.LOCAL_TIME)
  @Column(name = "local_start_time")
  public LocalTime localStartTime;

  @JdbcTypeCode(SqlTypes.LOCAL_TIME)
  @Column(name = "local_end_time")
  public LocalTime localEndTime;

  @Column(name = "priority_level", nullable = false, length = 20)
  public String priorityLevel = "PREFERRED"; // HARD, PREFERRED

  @Column(name = "reason", nullable = false, length = 400)
  public String reason;

  @Column(name = "status", nullable = false, length = 20)
  public String status = "ACTIVE"; // ACTIVE, CANCELLED

  @Column(name = "review_status", nullable = false, length = 30)
  public String reviewStatus = "PENDING_REVIEW"; // PENDING_REVIEW, ACKNOWLEDGED, DECLINED

  @Column(name = "reviewed_by_user_id", length = 255)
  public String reviewedByUserId;

  @Column(name = "review_note", length = 500)
  public String reviewNote;

  @Column(name = "reviewed_at_utc")
  public Instant reviewedAtUtc;

  @Column(name = "created_by_user_id", nullable = false, length = 255)
  public String createdByUserId;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();

  @Column(name = "updated_at_utc", nullable = false)
  public Instant updatedAtUtc = Instant.now();
}
