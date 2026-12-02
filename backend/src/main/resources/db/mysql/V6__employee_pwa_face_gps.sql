-- Migration V6: Employee PWA (Face Biometrics DSGVO Art. 9 + GPS Geofencing)
-- Target: MySQL 8.0 (`restaurant_hr_payroll_management`), compatible with Hibernate `ddl-auto=validate`.

DROP PROCEDURE IF EXISTS _v6_add_col;

DELIMITER //
CREATE PROCEDURE _v6_add_col(IN tbl VARCHAR(64), IN col VARCHAR(64), IN colDef VARCHAR(300))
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
DELIMITER ;

-- 1. Branch & WorkLocation GPS Geofencing fields
CALL _v6_add_col('branches', 'latitude', 'DOUBLE NULL');
CALL _v6_add_col('branches', 'longitude', 'DOUBLE NULL');
CALL _v6_add_col('branches', 'geofence_radius_meters', 'INT NOT NULL DEFAULT 150');
CALL _v6_add_col('branches', 'geofence_mode', "VARCHAR(20) NOT NULL DEFAULT 'WARN_ONLY'");

CALL _v6_add_col('work_locations', 'latitude', 'DOUBLE NULL');
CALL _v6_add_col('work_locations', 'longitude', 'DOUBLE NULL');
CALL _v6_add_col('work_locations', 'geofence_radius_meters', 'INT NOT NULL DEFAULT 150');
CALL _v6_add_col('work_locations', 'geofence_mode', "VARCHAR(20) NOT NULL DEFAULT 'WARN_ONLY'");

-- Populate default German restaurant coordinates where missing (both DemoData & Live MySQL seed codes)
UPDATE branches SET latitude = 48.7784, longitude = 9.1800 WHERE code IN ('STR-01', 'STU-01') AND latitude IS NULL;
UPDATE branches SET latitude = 49.4122, longitude = 8.6956 WHERE code = 'HD-02' AND latitude IS NULL;
UPDATE branches SET latitude = 47.9977, longitude = 7.8522 WHERE code IN ('FR-03', 'FRE-01') AND latitude IS NULL;
UPDATE branches SET latitude = 49.0094, longitude = 8.4040 WHERE code IN ('KA-04', 'KAR-01') AND latitude IS NULL;
UPDATE branches SET latitude = 52.5200, longitude = 13.4050 WHERE code = 'BER-01' AND latitude IS NULL;
UPDATE branches SET latitude = 48.1351, longitude = 11.5820 WHERE code IN ('MUC-05', 'MUC-01') AND latitude IS NULL;

UPDATE work_locations wl
JOIN branches b ON wl.branch_id = b.id
SET wl.latitude = b.latitude, wl.longitude = b.longitude
WHERE wl.latitude IS NULL AND b.latitude IS NOT NULL;

-- 2. DSGVO Art. 9 Employee Biometric Face Profiles (128D numerical embeddings only, revocable)
CREATE TABLE IF NOT EXISTS employee_face_profiles (
  profile_id BIGINT NOT NULL AUTO_INCREMENT,
  employee_id BIGINT NOT NULL,
  embedding_json VARCHAR(4000) NULL,
  consent_granted TINYINT(1) NOT NULL DEFAULT 0,
  consent_version VARCHAR(40) NULL,
  consent_granted_at_utc DATETIME(6) NULL,
  consent_revoked_at_utc DATETIME(6) NULL,
  consent_ip VARCHAR(45) NULL,
  status VARCHAR(30) NOT NULL DEFAULT 'NOT_ENROLLED',
  sample_count INT NOT NULL DEFAULT 0,
  enrolled_at_utc DATETIME(6) NULL,
  reviewed_by_user_id VARCHAR(255) NULL,
  reviewed_at_utc DATETIME(6) NULL,
  review_notes VARCHAR(500) NULL,
  created_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (profile_id),
  UNIQUE KEY uq_face_profile_emp (employee_id),
  INDEX idx_face_profile_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 3. Attendance Event GPS + Face verification telemetry (DSGVO minimized — no raw photos)
CALL _v6_add_col('attendance_events', 'latitude', 'DOUBLE NULL');
CALL _v6_add_col('attendance_events', 'longitude', 'DOUBLE NULL');
CALL _v6_add_col('attendance_events', 'gps_accuracy_meters', 'DOUBLE NULL');
CALL _v6_add_col('attendance_events', 'geofence_distance_meters', 'DOUBLE NULL');
CALL _v6_add_col('attendance_events', 'geofence_status', 'VARCHAR(30) NULL');
CALL _v6_add_col('attendance_events', 'face_match_score', 'DOUBLE NULL');
CALL _v6_add_col('attendance_events', 'face_verification_status', 'VARCHAR(30) NULL');
CALL _v6_add_col('attendance_events', 'liveness_verified', 'TINYINT(1) NOT NULL DEFAULT 0');
CALL _v6_add_col('attendance_events', 'fallback_reason', 'VARCHAR(500) NULL');

-- 4. Attendance Timesheet summary columns for Check-in & Check-out GPS/Face verification
CALL _v6_add_col('attendance_timesheets', 'checkin_latitude', 'DOUBLE NULL');
CALL _v6_add_col('attendance_timesheets', 'checkin_longitude', 'DOUBLE NULL');
CALL _v6_add_col('attendance_timesheets', 'checkin_accuracy_meters', 'DOUBLE NULL');
CALL _v6_add_col('attendance_timesheets', 'checkin_distance_meters', 'DOUBLE NULL');
CALL _v6_add_col('attendance_timesheets', 'checkin_geofence_status', 'VARCHAR(30) NULL');
CALL _v6_add_col('attendance_timesheets', 'checkin_face_status', 'VARCHAR(30) NULL');
CALL _v6_add_col('attendance_timesheets', 'checkin_face_score', 'DOUBLE NULL');
CALL _v6_add_col('attendance_timesheets', 'checkin_liveness_verified', 'TINYINT(1) NOT NULL DEFAULT 0');

CALL _v6_add_col('attendance_timesheets', 'checkout_latitude', 'DOUBLE NULL');
CALL _v6_add_col('attendance_timesheets', 'checkout_longitude', 'DOUBLE NULL');
CALL _v6_add_col('attendance_timesheets', 'checkout_accuracy_meters', 'DOUBLE NULL');
CALL _v6_add_col('attendance_timesheets', 'checkout_distance_meters', 'DOUBLE NULL');
CALL _v6_add_col('attendance_timesheets', 'checkout_geofence_status', 'VARCHAR(30) NULL');
CALL _v6_add_col('attendance_timesheets', 'checkout_face_status', 'VARCHAR(30) NULL');
CALL _v6_add_col('attendance_timesheets', 'checkout_face_score', 'DOUBLE NULL');
CALL _v6_add_col('attendance_timesheets', 'checkout_liveness_verified', 'TINYINT(1) NOT NULL DEFAULT 0');

DROP PROCEDURE IF EXISTS _v6_add_col;
