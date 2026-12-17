package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.entity.CostCenterEntity;
import com.restaurant.hrpayroll.entity.EarningTypeEntity;
import com.restaurant.hrpayroll.service.GrossPayrollService;
import java.util.List;
import java.util.Map;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({"/api/v1/payroll", "/api/payroll"})
@Transactional(noRollbackFor = ResponseStatusException.class)
public class PayrollController {

  private final GrossPayrollService payrollService;

  public PayrollController(GrossPayrollService payrollService) {
    this.payrollService = payrollService;
  }

  @GetMapping("/overview")
  public Map<String, Object> overview(@RequestParam(required = false) String legalEntityId) {
    return payrollService.overview(legalEntityId);
  }

  @PostMapping("/periods")
  public GrossPayrollService.PeriodDto createPeriod(@RequestBody GrossPayrollService.PeriodInput input) {
    return payrollService.createPeriod(input);
  }

  @PostMapping("/runs")
  public GrossPayrollService.RunDetailDto createAndComputeRun(@RequestBody GrossPayrollService.RunCreateInput input) {
    return payrollService.createAndComputeRun(input);
  }

  @PostMapping("/runs/{runId}/compute")
  public GrossPayrollService.RunDetailDto computeRun(@PathVariable Long runId) {
    return payrollService.computeGrossRun(runId);
  }

  @GetMapping("/runs/{runId}")
  public GrossPayrollService.RunDetailDto getRunDetail(@PathVariable Long runId) {
    return payrollService.getRunDetail(runId);
  }

  @GetMapping("/runs/{runId}/reconciliation")
  public GrossPayrollService.ReconciliationReportDto getReconciliation(@PathVariable Long runId) {
    return payrollService.getReconciliation(runId);
  }

  @PostMapping("/runs/{runId}/lock")
  public GrossPayrollService.RunDto lockRun(@PathVariable Long runId) {
    return payrollService.lockRun(runId);
  }

  @PostMapping("/earning-types")
  public EarningTypeEntity createEarningType(@RequestBody GrossPayrollService.EarningTypeInput input) {
    return payrollService.createEarningType(input);
  }

  @PutMapping("/earning-types/{id}")
  public EarningTypeEntity updateEarningType(
    @PathVariable Long id,
    @RequestBody GrossPayrollService.EarningTypeInput input
  ) {
    return payrollService.updateEarningType(id, input);
  }

  @DeleteMapping("/earning-types/{id}")
  public void deleteEarningType(@PathVariable Long id) {
    payrollService.deleteEarningType(id);
  }

  @PostMapping("/employee-earnings")
  public GrossPayrollService.EmployeeEarningView createEmployeeEarning(
    @RequestBody GrossPayrollService.EmployeeEarningInput input
  ) {
    return payrollService.createEmployeeEarning(input);
  }

  @PostMapping("/employee-earnings/{id}/cancel")
  public Map<String, Object> cancelEmployeeEarning(@PathVariable Long id) {
    payrollService.cancelEmployeeEarning(id);
    return Map.of("success", true);
  }

  @PostMapping("/minimum-wage/{checkId}/review")
  public GrossPayrollService.MinWageCheckDto reviewMinWage(
    @PathVariable Long checkId,
    @RequestBody GrossPayrollService.MinWageReviewInput input
  ) {
    return payrollService.reviewMinWageCheck(checkId, input);
  }

  @PostMapping("/cost-centers")
  public CostCenterEntity createCostCenter(@RequestBody GrossPayrollService.CostCenterInput input) {
    return payrollService.createCostCenter(input);
  }

  @PutMapping("/cost-centers/{id}")
  public CostCenterEntity updateCostCenter(
    @PathVariable Long id,
    @RequestBody GrossPayrollService.CostCenterInput input
  ) {
    return payrollService.updateCostCenter(id, input);
  }

  @DeleteMapping("/cost-centers/{id}")
  public void deleteCostCenter(@PathVariable Long id) {
    payrollService.deleteCostCenter(id);
  }

  @GetMapping("/my")
  public List<GrossPayrollService.MyPayslipRowDto> myPayslips() {
    return payrollService.myPayslips();
  }
}
