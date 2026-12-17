package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "webauthn_challenges")
public class WebAuthnChallengeEntity {

  @Id
  @Column(name = "challenge_id", nullable = false, length = 64)
  public String challengeId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "flow_type", nullable = false, length = 20)
  public String flowType;

  @Column(name = "challenge_b64url", nullable = false, length = 128)
  public String challengeB64url;

  @Column(name = "rp_id", nullable = false, length = 255)
  public String rpId;

  @Column(name = "expected_origin", nullable = false, length = 255)
  public String expectedOrigin;

  @Column(name = "expires_at_utc", nullable = false)
  public Instant expiresAtUtc;

  @Column(name = "used_at_utc")
  public Instant usedAtUtc;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
