-- Migration V7: Optional Device Passkey / Face ID / Fingerprint Biometrics (WebAuthn opt-in)
-- Target: MySQL 8.0 (`restaurant_hr_payroll_management`), compatible with Hibernate `ddl-auto=validate`.

CREATE TABLE IF NOT EXISTS employee_passkey_preferences (
  preference_id BIGINT NOT NULL AUTO_INCREMENT,
  employee_id BIGINT NOT NULL,
  consent_granted TINYINT(1) NOT NULL DEFAULT 0,
  consent_version VARCHAR(40) NULL,
  consent_granted_at_utc DATETIME(6) NULL,
  consent_revoked_at_utc DATETIME(6) NULL,
  created_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (preference_id),
  UNIQUE KEY uq_passkey_pref_emp (employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS employee_passkeys (
  passkey_id BIGINT NOT NULL AUTO_INCREMENT,
  employee_id BIGINT NOT NULL,
  credential_id VARCHAR(360) NOT NULL,
  rp_id VARCHAR(255) NOT NULL,
  public_key_spki_b64 VARCHAR(2048) NOT NULL,
  algorithm_cose INT NOT NULL DEFAULT -7,
  sign_count BIGINT NOT NULL DEFAULT 0,
  device_label VARCHAR(120) NULL,
  aaguid VARCHAR(64) NULL,
  transports VARCHAR(120) NULL,
  active TINYINT(1) NOT NULL DEFAULT 1,
  created_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  last_used_at_utc DATETIME(6) NULL,
  PRIMARY KEY (passkey_id),
  UNIQUE KEY uq_passkey_cred_id (credential_id),
  INDEX idx_passkey_emp (employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS webauthn_challenges (
  challenge_id VARCHAR(64) NOT NULL,
  employee_id BIGINT NOT NULL,
  flow_type VARCHAR(20) NOT NULL,
  challenge_b64url VARCHAR(128) NOT NULL,
  rp_id VARCHAR(255) NOT NULL,
  expected_origin VARCHAR(255) NOT NULL,
  expires_at_utc DATETIME(6) NOT NULL,
  used_at_utc DATETIME(6) NULL,
  created_at_utc DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (challenge_id),
  INDEX idx_webauthn_ch_emp (employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
