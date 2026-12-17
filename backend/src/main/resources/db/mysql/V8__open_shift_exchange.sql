-- Migration V8: Allow employees to offer an existing published shift when claiming an open shift
DROP PROCEDURE IF EXISTS _v8_add_col;

DELIMITER //
CREATE PROCEDURE _v8_add_col(IN tbl VARCHAR(64), IN col VARCHAR(64), IN colDef VARCHAR(300))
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

CALL _v8_add_col('shift_claim_requests', 'offered_shift_id', 'BIGINT NULL');

DROP PROCEDURE IF EXISTS _v8_add_col;
