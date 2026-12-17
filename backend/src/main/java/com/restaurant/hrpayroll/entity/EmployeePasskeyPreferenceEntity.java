package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "employee_passkey_preferences")
public class EmployeePasskeyPreferenceEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "preference_id")
  public Long preferenceId;

  @Column(name = "employee_id", nullable = false, unique = true)
  public Long employeeId;

  @Column(name = "consent_granted", nullable = false)
  public Boolean consentGranted = false;

  @Column(name = "consent_version", length = 40)
  public String consentVersion;

  @Column(name = "consent_granted_at_utc")
  public Instant consentGrantedAtUtc;

  @Column(name = "consent_revoked_at_utc")
  public Instant consentRevokedAtUtc;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();

  @Column(name = "updated_at_utc", nullable = false)
  public Instant updatedAtUtc = Instant.now();
}
