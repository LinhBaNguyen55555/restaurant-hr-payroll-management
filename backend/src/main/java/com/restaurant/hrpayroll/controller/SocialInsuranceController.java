package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.entity.HealthInsuranceFundEntity;
import com.restaurant.hrpayroll.entity.SocialInsuranceRuleEntity;
import com.restaurant.hrpayroll.service.SocialInsuranceService;
import java.util.Map;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({"/api/v1/social-insurance", "/api/social-insurance"})
@Transactional(noRollbackFor = ResponseStatusException.class)
public class SocialInsuranceController {

  private final SocialInsuranceService svService;

  public SocialInsuranceController(SocialInsuranceService svService) {
    this.svService = svService;
  }

  @GetMapping("/overview")
  public Map<String, Object> overview(
    @RequestParam(required = false) String legalEntityId,
    @RequestParam(required = false) Long payrollRunId
  ) {
    return svService.overview(legalEntityId, payrollRunId);
  }

  @PostMapping("/funds")
  public HealthInsuranceFundEntity createFund(@RequestBody SocialInsuranceService.FundInput input) {
    return svService.createFund(input);
  }

  @PutMapping("/funds/{fundId}")
  public HealthInsuranceFundEntity updateFund(
    @PathVariable Long fundId,
    @RequestBody SocialInsuranceService.FundInput input
  ) {
    return svService.updateFund(fundId, input);
  }

  @DeleteMapping("/funds/{fundId}")
  public void deleteFund(@PathVariable Long fundId) {
    svService.deleteFund(fundId);
  }

  @PostMapping("/rules")
  public SocialInsuranceRuleEntity createRule(@RequestBody SocialInsuranceService.SvRuleInput input) {
    return svService.createRule(input);
  }

  @PostMapping("/profiles")
  public SocialInsuranceService.InsuranceProfileDto saveProfile(
    @RequestBody SocialInsuranceService.InsuranceProfileInput input
  ) {
    return svService.upsertProfile(input);
  }

  @PostMapping("/calculate")
  public SocialInsuranceService.SvRunResultDto calculate(
    @RequestBody SocialInsuranceService.CalculateSvInput input
  ) {
    return svService.calculateSocialInsurance(input);
  }

  @GetMapping("/runs/{payrollRunId}")
  public SocialInsuranceService.SvRunResultDto getRunResult(@PathVariable Long payrollRunId) {
    return svService.getSvRunDetail(payrollRunId);
  }

  @PostMapping("/deductions")
  public SocialInsuranceService.EmployeeDeductionDto createDeduction(
    @RequestBody SocialInsuranceService.DeductionInput input
  ) {
    return svService.createDeduction(input);
  }

  @PostMapping("/deductions/{deductionId}/approve")
  public SocialInsuranceService.EmployeeDeductionDto approveDeduction(@PathVariable Long deductionId) {
    return svService.approveDeduction(deductionId);
  }

  @PostMapping("/deductions/{deductionId}/reject")
  public SocialInsuranceService.EmployeeDeductionDto rejectDeduction(
    @PathVariable Long deductionId,
    @RequestBody SocialInsuranceService.DeductionDecisionInput input
  ) {
    return svService.rejectDeduction(deductionId, input);
  }
}
