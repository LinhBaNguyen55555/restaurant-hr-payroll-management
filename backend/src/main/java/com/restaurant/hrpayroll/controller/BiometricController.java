package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.service.Access;
import com.restaurant.hrpayroll.service.AuthService;
import com.restaurant.hrpayroll.service.BiometricService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({"/api/v1/attendance/biometrics", "/api/attendance/biometrics"})
@Transactional(noRollbackFor = ResponseStatusException.class)
public class BiometricController {

  private final BiometricService biometricService;
  private final AuthService auth;
  private final Access access;

  public BiometricController(BiometricService biometricService, AuthService auth, Access access) {
    this.biometricService = biometricService;
    this.auth = auth;
    this.access = access;
  }

  @GetMapping("/me")
  public BiometricService.FaceProfileDto getMyBiometricProfile() {
    Long selfEmp = access.requireSelf(null);
    return biometricService.getMyProfile(selfEmp);
  }

  public record ConsentInput(boolean granted, String consentVersion) {}

  @PostMapping("/consent")
  public BiometricService.FaceProfileDto updateConsent(
    @RequestBody ConsentInput input,
    HttpServletRequest httpReq
  ) {
    Long selfEmp = access.requireSelf(null);
    boolean granted = input != null && input.granted();
    String ver = input != null ? input.consentVersion() : null;
    var dto = biometricService.setConsent(selfEmp, granted, ver, httpReq.getRemoteAddr());
    auth.audit(
      auth.current(),
      granted ? "BIOMETRIC_CONSENT_GRANTED" : "BIOMETRIC_CONSENT_REVOKED",
      selfEmp.toString(),
      null,
      dto.status()
    );
    return dto;
  }

  public record EnrollInput(List<List<Double>> samples, boolean livenessVerified) {}

  @PostMapping("/enroll")
  public BiometricService.FaceProfileDto enroll(@RequestBody EnrollInput input) {
    Long selfEmp = access.requireSelf(null);
    var dto = biometricService.enrollSamples(
      selfEmp,
      input != null ? input.samples() : null,
      input != null && input.livenessVerified()
    );
    auth.audit(auth.current(), "FACE_PROFILE_ENROLLED", selfEmp.toString(), null, "samples=" + dto.sampleCount());
    return dto;
  }

  @DeleteMapping("/me")
  public BiometricService.FaceProfileDto eraseMyBiometrics() {
    Long selfEmp = access.requireSelf(null);
    var dto = biometricService.setConsent(selfEmp, false, null, null);
    auth.audit(auth.current(), "BIOMETRIC_DATA_ERASED", selfEmp.toString(), null, "self-service DSGVO Art. 17");
    return dto;
  }

  @GetMapping("/profiles")
  public List<BiometricService.FaceProfileDto> listProfiles(@RequestParam(required = false) String branchId) {
    access.require("biometric.read");
    if (branchId != null && !branchId.isBlank()) {
      access.scopedBranch(branchId);
    }
    return biometricService.listProfilesForReview(branchId);
  }

  public record ReviewInput(String notes) {}

  @PostMapping("/profiles/{employeeId}/approve")
  public BiometricService.FaceProfileDto approve(
    @PathVariable Long employeeId,
    @RequestBody(required = false) ReviewInput input
  ) {
    access.require("biometric.review");
    var dto = biometricService.approveProfile(
      employeeId, access.actorId(), access.selfEmployee(), input != null ? input.notes() : null
    );
    auth.audit(auth.current(), "FACE_PROFILE_APPROVED", employeeId.toString(), null, dto.reviewNotes());
    return dto;
  }

  @PostMapping("/profiles/{employeeId}/reject")
  public BiometricService.FaceProfileDto reject(
    @PathVariable Long employeeId,
    @RequestBody(required = false) ReviewInput input
  ) {
    access.require("biometric.review");
    var dto = biometricService.rejectProfile(
      employeeId, access.actorId(), access.selfEmployee(), input != null ? input.notes() : null
    );
    auth.audit(auth.current(), "FACE_PROFILE_REJECTED", employeeId.toString(), null, dto.reviewNotes());
    return dto;
  }

  @PostMapping("/profiles/{employeeId}/revoke")
  public BiometricService.FaceProfileDto revoke(
    @PathVariable Long employeeId,
    @RequestBody(required = false) ReviewInput input
  ) {
    access.require("biometric.review");
    var dto = biometricService.revokeProfile(
      employeeId, access.actorId(), access.selfEmployee(), input != null ? input.notes() : null
    );
    auth.audit(auth.current(), "FACE_PROFILE_REVOKED", employeeId.toString(), null, dto.reviewNotes());
    return dto;
  }
}
