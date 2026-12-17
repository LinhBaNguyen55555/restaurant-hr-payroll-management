package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.service.Access;
import com.restaurant.hrpayroll.service.PasskeyService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({"/api/v1/attendance/biometrics/passkey", "/api/attendance/biometrics/passkey"})
@Transactional(noRollbackFor = ResponseStatusException.class)
public class PasskeyController {

  private final PasskeyService passkeyService;
  private final Access access;

  public PasskeyController(PasskeyService passkeyService, Access access) {
    this.passkeyService = passkeyService;
    this.access = access;
  }

  public record PasskeyConsentRequest(boolean granted, String consentVersion) {}

  @GetMapping("/status")
  public PasskeyService.PasskeyStatusDto getStatus(
    @RequestParam(required = false) Long employeeId,
    HttpServletRequest httpReq
  ) {
    Long targetEmpId = access.requireSelf(employeeId);
    return passkeyService.getStatus(targetEmpId, httpReq);
  }

  @PostMapping("/consent")
  public PasskeyService.PasskeyStatusDto updateConsent(
    @RequestBody(required = false) PasskeyConsentRequest req,
    HttpServletRequest httpReq
  ) {
    Long empId = access.requireSelf(null);
    boolean granted = req != null && req.granted();
    String version = req != null ? req.consentVersion() : PasskeyService.CONSENT_VERSION;
    return passkeyService.updateConsent(empId, granted, version, httpReq);
  }

  @PostMapping("/register/options")
  public PasskeyService.PasskeyCreationOptionsDto registrationOptions(HttpServletRequest httpReq) {
    Long empId = access.requireSelf(null);
    return passkeyService.createRegistrationOptions(empId, httpReq);
  }

  @PostMapping("/register/verify")
  public PasskeyService.PasskeyStatusDto verifyRegistration(
    @RequestBody PasskeyService.PasskeyRegisterVerifyRequest req,
    HttpServletRequest httpReq
  ) {
    Long empId = access.requireSelf(null);
    return passkeyService.verifyAndSaveRegistration(empId, req, httpReq);
  }

  @PostMapping("/assert/options")
  public PasskeyService.PasskeyAssertionOptionsDto assertionOptions(HttpServletRequest httpReq) {
    Long empId = access.requireSelf(null);
    return passkeyService.createAssertionOptions(empId, httpReq);
  }

  @DeleteMapping("/{passkeyId}")
  public PasskeyService.PasskeyStatusDto deleteCredential(
    @PathVariable Long passkeyId,
    HttpServletRequest httpReq
  ) {
    Long empId = access.requireSelf(null);
    return passkeyService.deleteCredential(empId, passkeyId, httpReq);
  }

  @DeleteMapping
  public PasskeyService.PasskeyStatusDto eraseAll(HttpServletRequest httpReq) {
    Long empId = access.requireSelf(null);
    return passkeyService.eraseAll(empId, httpReq);
  }
}
