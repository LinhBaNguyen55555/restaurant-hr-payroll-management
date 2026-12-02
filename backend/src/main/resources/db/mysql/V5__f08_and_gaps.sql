-- Migration V5: Complete F08 (Compliance Monitoring) & close F00-F07 gaps
-- Target: MySQL 8.0 (`restaurant_hr_payroll_management`), compatible with Hibernate `ddl-auto=validate`.

DROP PROCEDURE IF EXISTS _v5_add_col;
DROP PROCEDURE IF EXISTS _v5_drop_fk;

DELIMITER //
CREATE PROCEDURE _v5_add_col(IN tbl VARCHAR(64), IN col VARCHAR(64), IN colDef VARCHAR(300))
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl AND COLUMN_NAME = col
  ) THEN
    SET @sql = CONCAT('ALTER TABLE `', tbl, '` ADD COLUMN `', col, '` ', colDef);
    PREPARE stmt FROM @sql;
    EXECUTE stmt;
    DEALLOCATE PREPARE stmt;
  END IF;
END //

CREATE PROCEDURE _v5_drop_fk(IN tbl VARCHAR(64), IN fkName VARCHAR(64))
BEGIN
  IF EXISTS (
    SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = tbl AND CONSTRAINT_NAME = fkName AND CONSTRAINT_TYPE = 'FOREIGN KEY'
  ) THEN
    SET @sql = CONCAT('ALTER TABLE `', tbl, '` DROP FOREIGN KEY `', fkName, '`');
    PREPARE stmt FROM @sql;
    EXECUTE stmt;
    DEALLOCATE PREPARE stmt;
  END IF;
END //
DELIMITER ;

-- 1. Legal Entity Compliance Settings (F08.02 Restaurant rest 10h exception & F08.03 min free Sundays)
CALL _v5_add_col('legal_entities', 'restaurant_rest_exception_enabled', 'TINYINT(1) NOT NULL DEFAULT 0');
CALL _v5_add_col('legal_entities', 'min_free_sundays_per_year', 'INT NOT NULL DEFAULT 15');

-- 2. F01.02 / F03 Gaps: Shift location, headcount demand, OPEN shifts, revision log & open shift claims
ALTER TABLE shift_schedules MODIFY COLUMN employee_id BIGINT UNSIGNED NULL;
CALL _v5_add_col('shift_schedules', 'work_location_id', 'VARCHAR(255) NULL');
CALL _v5_add_col('shift_schedules', 'last_change_reason', 'VARCHAR(500) NULL');

CALL _v5_add_col('shift_templates', 'required_headcount', 'INT NOT NULL DEFAULT 1');

CREATE TABLE IF NOT EXISTS shift_revisions (
  revision_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  shift_id BIGINT UNSIGNED NOT NULL,
  branch_id VARCHAR(255) NOT NULL,
  version_number INT NOT NULL,
  action_type VARCHAR(40) NOT NULL,
  changed_by_user_id VARCHAR(255) NULL,
  change_reason VARCHAR(500) NULL,
  previous_start_utc DATETIME(6) NULL,
  previous_end_utc DATETIME(6) NULL,
  previous_employee_id BIGINT UNSIGNED NULL,
  new_start_utc DATETIME(6) NULL,
  new_end_utc DATETIME(6) NULL,
  new_employee_id BIGINT UNSIGNED NULL,
  created_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (revision_id),
  INDEX idx_shift_rev_shift (shift_id),
  INDEX idx_shift_rev_branch (branch_id, created_at_utc)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS shift_claim_requests (
  claim_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  shift_id BIGINT UNSIGNED NOT NULL,
  branch_id VARCHAR(255) NOT NULL,
  employee_id BIGINT UNSIGNED NOT NULL,
  status VARCHAR(30) NOT NULL DEFAULT 'PENDING_MANAGER',
  note VARCHAR(500) NULL,
  reviewed_by_user_id VARCHAR(255) NULL,
  decision_notes VARCHAR(500) NULL,
  reviewed_at_utc DATETIME(6) NULL,
  created_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (claim_id),
  INDEX idx_claim_shift (shift_id),
  INDEX idx_claim_branch_status (branch_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 3. F04 Gaps: Attendance Idempotency, Offline sync metadata, WorkLocation on Timesheets
CALL _v5_add_col('attendance_events', 'client_request_id', 'VARCHAR(80) NULL');
CALL _v5_add_col('attendance_events', 'client_event_time_utc', 'DATETIME(6) NULL');
CALL _v5_add_col('attendance_events', 'server_received_at_utc', 'DATETIME(6) NULL');

CALL _v5_add_col('attendance_timesheets', 'work_location_id', 'VARCHAR(255) NULL');

CREATE TABLE IF NOT EXISTS attendance_idempotency_keys (
  idempotency_key VARCHAR(120) NOT NULL,
  employee_id BIGINT UNSIGNED NOT NULL,
  action_type VARCHAR(40) NOT NULL,
  target_id BIGINT UNSIGNED NOT NULL,
  created_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (idempotency_key),
  INDEX idx_att_idemp_emp (employee_id, created_at_utc)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 4. F06 Gaps: Half-day leave & 2-step cancellation workflow
CALL _v5_add_col('leave_requests', 'day_fraction', "VARCHAR(20) NOT NULL DEFAULT 'FULL_DAY'");
CALL _v5_add_col('leave_requests', 'cancel_reason', 'VARCHAR(500) NULL');
CALL _v5_add_col('leave_requests', 'cancelled_by_user_id', 'VARCHAR(255) NULL');
CALL _v5_add_col('leave_requests', 'cancelled_at_utc', 'DATETIME(6) NULL');

-- 5. F07 / F14.01 Gap: Allowance Policy Stacking Mode & Versioning
CALL _v5_add_col('allowance_policies', 'stacking_mode', "VARCHAR(30) NOT NULL DEFAULT 'ADDITIVE'");
CALL _v5_add_col('allowance_policies', 'version_number', 'INT NOT NULL DEFAULT 1');
CALL _v5_add_col('allowance_policies', 'description', 'VARCHAR(300) NULL');

-- 6. F08 Compliance Monitoring: Rules, Incidents & Immutable Resolution Audit
CALL _v5_add_col('compliance_rules', 'title_vi', 'VARCHAR(180) NULL');
CALL _v5_add_col('compliance_rules', 'title_de', 'VARCHAR(180) NULL');
CALL _v5_add_col('compliance_rules', 'default_severity', "VARCHAR(20) NOT NULL DEFAULT 'WARNING'");
CALL _v5_add_col('compliance_rules', 'legal_entity_id', 'VARCHAR(255) NULL');
CALL _v5_add_col('compliance_rules', 'rule_version', "VARCHAR(40) NOT NULL DEFAULT 'ARBZG_2026_V1'");

UPDATE compliance_rules SET
  title_vi = 'Nghỉ giải lao tối thiểu trong ca (ArbZG §4 / JArbSchG §11)',
  title_de = 'Gesetzliche Ruhepausen (ArbZG §4 / JArbSchG §11)',
  default_severity = 'WARNING',
  review_status = 'APPROVED'
WHERE rule_code = 'BREAK_MINIMUM';

UPDATE compliance_rules SET
  title_vi = 'Thời gian nghỉ tối thiểu giữa hai ca (ArbZG §5 / Ngoại lệ nhà hàng)',
  title_de = 'Ununterbrochene Ruhezeit zwischen Schichten (ArbZG §5)',
  default_severity = 'BLOCKER',
  review_status = 'APPROVED'
WHERE rule_code = 'REST_BETWEEN_SHIFTS';

UPDATE compliance_rules SET
  title_vi = 'Giới hạn giờ làm theo ngày & kỳ bình quân 24 tuần (ArbZG §3)',
  title_de = 'Tägliche Höchstarbeitszeit & 24-Wochen-Ausgleich (ArbZG §3)',
  default_severity = 'WARNING',
  review_status = 'APPROVED'
WHERE rule_code = 'MAX_DAILY_WORK';

UPDATE compliance_rules SET
  title_vi = 'Chủ nhật, ngày lễ, nghĩa vụ nghỉ bù & tối thiểu 15 Chủ nhật nghỉ/năm (ArbZG §11)',
  title_de = 'Sonntags-/Feiertagsruhe & Ersatzruhetag (ArbZG §11)',
  default_severity = 'WARNING',
  review_status = 'APPROVED'
WHERE rule_code = 'SUNDAY_COMP_REST';

INSERT INTO compliance_rules (rule_code, valid_from, legal_reference, review_status, title_vi, title_de, default_severity, rule_version)
SELECT 'SPECIAL_GROUP_RESTRICTION', '2026-01-01', 'JArbSchG §8,§14 / MuSchG §4,§5', 'APPROVED',
       'Bảo vệ nhóm lao động đặc biệt (Vị thành niên, Thai sản, Hạn chế y tế)',
       'Schutzvorschriften für besondere Beschäftigtengruppen',
       'BLOCKER', 'ARBZG_2026_V1'
WHERE NOT EXISTS (SELECT 1 FROM compliance_rules WHERE rule_code = 'SPECIAL_GROUP_RESTRICTION');

INSERT INTO compliance_rules (rule_code, valid_from, legal_reference, review_status, title_vi, title_de, default_severity, rule_version)
SELECT 'AVERAGING_WINDOW_48H', '2026-01-01', 'ArbZG §3 Satz 2', 'APPROVED',
       'Giới hạn bình quân 8h/ngày (48h/tuần) trong 24 tuần / 6 tháng',
       'Durchschnittliche Arbeitszeit 8h/Werktag in 24 Wochen (ArbZG §3)',
       'WARNING', 'ARBZG_2026_V1'
WHERE NOT EXISTS (SELECT 1 FROM compliance_rules WHERE rule_code = 'AVERAGING_WINDOW_48H');

CALL _v5_drop_fk('compliance_incidents', 'fk_ci_att');
CALL _v5_drop_fk('compliance_incidents', 'fk_ci_resolver');
CALL _v5_drop_fk('compliance_incidents', 'fk_ci_rule');
ALTER TABLE compliance_incidents MODIFY COLUMN compliance_rule_id BIGINT UNSIGNED NULL;
ALTER TABLE compliance_incidents MODIFY COLUMN resolved_by_user_id VARCHAR(255) NULL;

CALL _v5_add_col('compliance_incidents', 'branch_id', "VARCHAR(255) NOT NULL DEFAULT ''");
CALL _v5_add_col('compliance_incidents', 'shift_id', 'BIGINT UNSIGNED NULL');
CALL _v5_add_col('compliance_incidents', 'timesheet_id', 'BIGINT UNSIGNED NULL');
CALL _v5_add_col('compliance_incidents', 'source_phase', "VARCHAR(20) NOT NULL DEFAULT 'ACTUAL'");
CALL _v5_add_col('compliance_incidents', 'rule_code', "VARCHAR(60) NOT NULL DEFAULT 'GENERAL'");
CALL _v5_add_col('compliance_incidents', 'legal_reference', 'VARCHAR(180) NULL');
CALL _v5_add_col('compliance_incidents', 'rule_version', "VARCHAR(40) NOT NULL DEFAULT 'ARBZG_2026_V1'");
CALL _v5_add_col('compliance_incidents', 'employee_group', "VARCHAR(40) NOT NULL DEFAULT 'ADULT'");
CALL _v5_add_col('compliance_incidents', 'work_date', 'DATE NULL');
CALL _v5_add_col('compliance_incidents', 'details_de', 'VARCHAR(800) NULL');
CALL _v5_add_col('compliance_incidents', 'justification_notes', 'VARCHAR(1000) NULL');
CALL _v5_add_col('compliance_incidents', 'evidence_url', 'VARCHAR(255) NULL');
CALL _v5_add_col('compliance_incidents', 'resolution_outcome', 'VARCHAR(80) NULL');
CALL _v5_add_col('compliance_incidents', 'requires_hr_signoff', 'TINYINT(1) NOT NULL DEFAULT 0');
CALL _v5_add_col('compliance_incidents', 'resolved_at_utc', 'DATETIME(6) NULL');

UPDATE compliance_incidents ci
LEFT JOIN compliance_rules cr ON ci.compliance_rule_id = cr.compliance_rule_id
SET
  ci.branch_id = COALESCE(NULLIF(ci.branch_id, ''), (SELECT ea.branch_id FROM employee_assignments ea WHERE ea.employee_id = CAST(ci.employee_id AS CHAR) LIMIT 1), '1'),
  ci.rule_code = COALESCE(cr.rule_code, 'SUNDAY_COMP_REST'),
  ci.legal_reference = COALESCE(cr.legal_reference, 'ArbZG §11'),
  ci.details_de = COALESCE(ci.details_de, ci.details),
  ci.work_date = COALESCE(ci.work_date, DATE(ci.created_at_utc))
WHERE ci.branch_id = '' OR ci.details_de IS NULL;

CREATE TABLE IF NOT EXISTS compliance_resolution_history (
  history_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  incident_id BIGINT UNSIGNED NOT NULL,
  action_type VARCHAR(40) NOT NULL,
  previous_status VARCHAR(25) NULL,
  new_status VARCHAR(25) NOT NULL,
  actor_user_id VARCHAR(255) NOT NULL,
  actor_role VARCHAR(100) NULL,
  justification_notes VARCHAR(1000) NULL,
  evidence_url VARCHAR(255) NULL,
  created_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (history_id),
  INDEX idx_comp_hist_incident (incident_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DROP PROCEDURE IF EXISTS _v5_add_col;
DROP PROCEDURE IF EXISTS _v5_drop_fk;
