package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.entity.PayrollCloseReportEntity;
import com.restaurant.hrpayroll.entity.PayrollRunEntity;
import com.restaurant.hrpayroll.entity.StatutorySubmissionEntity;
import com.restaurant.hrpayroll.service.PayrollOperationsService;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({"/api/v1/payroll-ops", "/api/payroll-ops"})
@Transactional(noRollbackFor = ResponseStatusException.class)
public class PayrollOperationsController {

  private final PayrollOperationsService ops;

  public PayrollOperationsController(PayrollOperationsService ops) {
    this.ops = ops;
  }

  public record RejectInput(String reason) {}

  public record BatchCreateInput(Long payrollRunId, String bankChannel) {}

  public record ResubmitInput(boolean simulateRejection) {}

  @GetMapping("/attendance-dashboard")
  public PayrollOperationsService.AttendanceDashboardDto getAttendanceDashboard(
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
    @RequestParam(required = false) String legalEntityId,
    @RequestParam(required = false) String branchId
  ) {
    return ops.getAttendanceDashboard(fromDate, toDate, legalEntityId, branchId);
  }

  @GetMapping("/overview")
  public Map<String, Object> overview(
    @RequestParam(required = false) String legalEntityId,
    @RequestParam(required = false) Long payrollRunId
  ) {
    return ops.getOperationsOverview(legalEntityId, payrollRunId);
  }

  @PostMapping("/runs/{runId}/validate")
  public PayrollOperationsService.ValidationReportDto validateRun(@PathVariable Long runId) {
    return ops.validateRunForClose(runId);
  }

  @PostMapping("/runs/{runId}/approve")
  public PayrollRunEntity approveRun(@PathVariable Long runId) {
    return ops.approveRunLifecycle(runId);
  }

  @PostMapping("/runs/{runId}/lock")
  public PayrollCloseReportEntity lockRun(@PathVariable Long runId) {
    return ops.lockRunLifecycle(runId);
  }

  @PostMapping("/runs/{runId}/export")
  public PayrollCloseReportEntity exportRun(@PathVariable Long runId) {
    return ops.exportRunLifecycle(runId);
  }

  @PostMapping("/adjustments")
  public PayrollOperationsService.AdjustmentDto createAdjustment(@RequestBody PayrollOperationsService.AdjustmentCreateInput input) {
    return ops.createRetroAdjustment(input);
  }

  @PostMapping("/adjustments/{adjustmentId}/approve")
  public PayrollOperationsService.AdjustmentDto approveAdjustment(@PathVariable Long adjustmentId) {
    return ops.approveAdjustment(adjustmentId);
  }

  @PostMapping("/adjustments/{adjustmentId}/reject")
  public PayrollOperationsService.AdjustmentDto rejectAdjustment(
    @PathVariable Long adjustmentId,
    @RequestBody RejectInput input
  ) {
    return ops.rejectAdjustment(adjustmentId, input != null ? input.reason() : null);
  }

  @PostMapping("/employees/{employeeId}/bank")
  public PayrollOperationsService.BankAccountDto updateBankAccount(
    @PathVariable Long employeeId,
    @RequestBody PayrollOperationsService.BankAccountInput input
  ) {
    return ops.updateEmployeeBankAccount(employeeId, input);
  }

  @PostMapping("/payment-batches")
  public PayrollOperationsService.PaymentBatchDto prepareBatch(@RequestBody BatchCreateInput input) {
    return ops.preparePaymentBatch(input != null ? input.payrollRunId() : null, input != null ? input.bankChannel() : null);
  }

  @PostMapping("/payment-batches/{batchId}/approve")
  public PayrollOperationsService.PaymentBatchDto approveBatch(@PathVariable Long batchId) {
    return ops.approvePaymentBatch(batchId);
  }

  @PostMapping("/payment-batches/{batchId}/reject")
  public PayrollOperationsService.PaymentBatchDto rejectBatch(
    @PathVariable Long batchId,
    @RequestBody RejectInput input
  ) {
    return ops.rejectPaymentBatch(batchId, input != null ? input.reason() : null);
  }

  @GetMapping(value = "/payment-batches/{batchId}/sepa-xml", produces = MediaType.APPLICATION_XML_VALUE)
  public ResponseEntity<String> exportSepaXml(@PathVariable Long batchId) {
    String xml = ops.exportSepaXml(batchId);
    return ResponseEntity.ok()
      .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=sepa-batch-" + batchId + ".xml")
      .contentType(MediaType.APPLICATION_XML)
      .body(xml);
  }

  @PostMapping("/close-reports/{runId}")
  public PayrollCloseReportEntity generateCloseReport(@PathVariable Long runId) {
    return ops.generateCloseReport(runId);
  }

  @GetMapping(value = "/close-reports/{runId}/document", produces = MediaType.TEXT_HTML_VALUE)
  public ResponseEntity<String> closeReportHtml(@PathVariable Long runId) {
    String html = ops.exportCloseReportHtml(runId);
    return ResponseEntity.ok()
      .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=payroll-close-" + runId + ".html")
      .contentType(MediaType.TEXT_HTML)
      .body(html);
  }

  @PostMapping("/submissions")
  public StatutorySubmissionEntity createAndSubmit(@RequestBody PayrollOperationsService.SubmissionCreateInput input) {
    return ops.createAndSubmitStatutory(input);
  }

  @PostMapping("/submissions/{submissionId}/resubmit")
  public StatutorySubmissionEntity resubmit(
    @PathVariable Long submissionId,
    @RequestBody(required = false) ResubmitInput input
  ) {
    return ops.resubmitStatutory(submissionId, input != null && input.simulateRejection());
  }
}
