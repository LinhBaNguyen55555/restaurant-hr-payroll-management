-- Migration V9: Employee Busy Schedule / Unavailability Registration for Scheduling Optimization & Role Constraints
-- Target: MySQL 8.0 (`restaurant_hr_payroll_management`), compatible with Hibernate `ddl-auto=validate`.

CREATE TABLE IF NOT EXISTS employee_busy_schedules (
  busy_id BIGINT NOT NULL AUTO_INCREMENT,
  employee_id BIGINT NOT NULL,
  schedule_kind VARCHAR(30) NOT NULL DEFAULT 'ONE_TIME',
  start_date DATE NOT NULL,
  end_date DATE NULL,
  day_of_week INT NULL,
  is_all_day TINYINT(1) NOT NULL DEFAULT 0,
  local_start_time TIME NULL,
  local_end_time TIME NULL,
  priority_level VARCHAR(20) NOT NULL DEFAULT 'PREFERRED',
  reason VARCHAR(400) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  review_status VARCHAR(30) NOT NULL DEFAULT 'PENDING_REVIEW',
  reviewed_by_user_id VARCHAR(255) NULL,
  review_note VARCHAR(500) NULL,
  reviewed_at_utc DATETIME(6) NULL,
  created_by_user_id VARCHAR(255) NOT NULL,
  created_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (busy_id),
  INDEX idx_busy_emp_status_dates (employee_id, status, start_date, end_date),
  INDEX idx_busy_kind_day (schedule_kind, day_of_week)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
