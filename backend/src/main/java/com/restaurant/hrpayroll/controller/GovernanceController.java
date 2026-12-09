package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.entity.*;
import com.restaurant.hrpayroll.service.GovernanceService;
import java.util.List;
import java.util.Map;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({"/api/v1/governance", "/api/governance"})
@Transactional(noRollbackFor = ResponseStatusException.class)
public class GovernanceController {

  private final GovernanceService governance;

  public GovernanceController(GovernanceService governance) {
    this.governance = governance;
  }

  @GetMapping("/overview")
  public Map<String, Object> overview(@RequestParam(required = false) String legalEntityId) {
    return governance.getOverview(legalEntityId);
  }

  @GetMapping("/rule-sets")
  public List<PayrollRuleSetEntity> listRuleSets() {
    return governance.listRuleSets();
  }

  @PostMapping("/rule-sets")
  public PayrollRuleSetEntity createRuleSet(@RequestBody GovernanceService.RuleSetInput input) {
    return governance.createRuleSet(input);
  }

  @PostMapping("/rule-sets/{ruleSetId}/approve")
  public PayrollRuleSetEntity approveRuleSet(@PathVariable Long ruleSetId) {
    return governance.approveRuleSet(ruleSetId);
  }

  @GetMapping("/audit-logs")
  public List<GovernanceService.AuditLogDto> auditLogs(
    @RequestParam(required = false) String category,
    @RequestParam(required = false) String action,
    @RequestParam(required = false) String search
  ) {
    return governance.getAuditLogs(category, action, search);
  }

  @PostMapping("/privacy-requests")
  public GovernanceService.PrivacyRequestDto submitPrivacyRequest(@RequestBody GovernanceService.PrivacyRequestInput input) {
    return governance.submitPrivacyRequest(input);
  }

  @GetMapping("/privacy-requests/my")
  public List<GovernanceService.PrivacyRequestDto> myPrivacyRequests() {
    return governance.getMyPrivacyRequests();
  }

  @PostMapping("/privacy-requests/{requestId}/review")
  public GovernanceService.PrivacyRequestDto reviewPrivacyRequest(
    @PathVariable Long requestId,
    @RequestBody GovernanceService.PrivacyReviewInput input
  ) {
    return governance.reviewPrivacyRequest(requestId, input);
  }

  @PutMapping("/retention/{policyId}")
  public DataRetentionPolicyEntity updateRetention(
    @PathVariable Long policyId,
    @RequestBody GovernanceService.RetentionUpdateInput input
  ) {
    return governance.updateRetentionPolicy(policyId, input);
  }

  @PostMapping("/retention/{policyId}/legal-hold")
  public DataRetentionPolicyEntity toggleLegalHold(
    @PathVariable Long policyId,
    @RequestBody GovernanceService.LegalHoldInput input
  ) {
    return governance.toggleLegalHold(policyId, input);
  }

  @PostMapping("/retention/{policyId}/execute")
  public RetentionOperationLogEntity executeRetention(@PathVariable Long policyId) {
    return governance.executeRetentionEvaluation(policyId);
  }

  @GetMapping("/localization")
  public List<LocalizationResourceEntity> listLocalization() {
    return governance.listLocalizationResources();
  }

  @PostMapping("/localization")
  public LocalizationResourceEntity saveLocalization(@RequestBody GovernanceService.LocalizationInput input) {
    return governance.saveLocalizationResource(input);
  }

  @GetMapping("/integrations")
  public GovernanceService.IntegrationOverviewDto integrationOverview() {
    return governance.getIntegrationOverview();
  }

  @PostMapping("/integrations/incidents")
  public IntegrationIncidentEntity reportIncident(@RequestBody GovernanceService.IncidentInput input) {
    return governance.reportIncident(
      input.channel(), input.severity(), input.idempotencyKey(),
      input.summaryVi(), input.summaryDe(), input.technicalDetail()
    );
  }

  @PostMapping("/integrations/incidents/{incidentId}/retry")
  public IntegrationIncidentEntity retryIncident(@PathVariable Long incidentId) {
    return governance.retryIncident(incidentId);
  }

  @PostMapping("/integrations/incidents/{incidentId}/resolve")
  public IntegrationIncidentEntity resolveIncident(@PathVariable Long incidentId) {
    return governance.resolveIncident(incidentId);
  }
}
