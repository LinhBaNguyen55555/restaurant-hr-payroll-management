package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "employee_passkeys")
public class EmployeePasskeyEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "passkey_id")
  public Long passkeyId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "credential_id", nullable = false, unique = true, length = 360)
  public String credentialId;

  @Column(name = "rp_id", nullable = false, length = 255)
  public String rpId;

  @Column(name = "public_key_spki_b64", nullable = false, length = 2048)
  public String publicKeySpkiB64;

  @Column(name = "algorithm_cose", nullable = false)
  public Integer algorithmCose = -7;

  @Column(name = "sign_count", nullable = false)
  public Long signCount = 0L;

  @Column(name = "device_label", length = 120)
  public String deviceLabel;

  @Column(name = "aaguid", length = 64)
  public String aaguid;

  @Column(name = "transports", length = 120)
  public String transports;

  @Column(name = "active", nullable = false)
  public Boolean active = true;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();

  @Column(name = "last_used_at_utc")
  public Instant lastUsedAtUtc;
}
