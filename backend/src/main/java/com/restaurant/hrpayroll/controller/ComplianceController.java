package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.entity.Domain;
import com.restaurant.hrpayroll.repository.Store;
import com.restaurant.hrpayroll.service.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({"/api/v1/compliance", "/api/compliance"})
@Transactional(noRollbackFor = ResponseStatusException.class)
public class ComplianceController {

  private final ComplianceService complianceService;
  private final AuthService auth;
  private final Access access;
  private final Store db;

  public ComplianceController(ComplianceService complianceService, AuthService auth, Access access, Store db) {
    this.complianceService = complianceService;
    this.auth = auth;
    this.access = access;
    this.db = db;
  }

  private List<String> resolveScopedBranchIds(String branchId) {
    access.require("compliance.read");
    if (branchId != null && !branchId.isBlank() && !"ALL".equalsIgnoreCase(branchId)) {
      Domain.Branch branch = access.scopedBranch(branchId);
      return List.of(branch.id);
    }
    var user = auth.current();
    return db.all(Domain.Branch.class).stream()
      .filter(b -> access.branch(user, b))
      .map(b -> b.id)
      .toList();
  }

  @GetMapping("/dashboard")
  public ComplianceService.ComplianceDashboardDto getDashboard(
    @RequestParam(required = false) String branchId,
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
    @RequestParam(required = false, defaultValue = "ALL") String severity,
    @RequestParam(required = false, defaultValue = "ALL") String sourcePhase,
    @RequestParam(required = false, defaultValue = "ALL") String employeeGroup,
    @RequestParam(required = false, defaultValue = "ALL") String status
  ) {
    List<String> scoped = resolveScopedBranchIds(branchId);
    return complianceService.getDashboard(scoped, fromDate, toDate, severity, sourcePhase, employeeGroup, status);
  }

  @PostMapping("/scan")
  public Map<String, Object> triggerScan(
    @RequestParam(required = false) String branchId,
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
  ) {
    List<String> scoped = resolveScopedBranchIds(branchId);
    for (String b : scoped) {
      complianceService.syncBranchCompliance(b, fromDate, toDate);
    }
    auth.audit(auth.current(), "COMPLIANCE_SCANNED", branchId != null ? branchId : "ALL", null, "");
    return Map.of("success", true, "scannedBranches", scoped.size());
  }

  @GetMapping("/incidents/{id}/history")
  public List<ComplianceService.ComplianceHistoryDto> getHistory(@PathVariable Long id) {
    access.require("compliance.read");
    return complianceService.getIncidentHistory(id);
  }

  public record AcknowledgeInput(String notes) {}

  @PostMapping("/incidents/{id}/acknowledge")
  public Map<String, Object> acknowledge(
    @PathVariable Long id,
    @RequestBody(required = false) AcknowledgeInput in
  ) {
    access.require("compliance.resolve");
    var updated = complianceService.acknowledgeIncident(
      id, access.actorId(), auth.current().roles, access.selfEmployee(), in != null ? in.notes() : null
    );
    auth.audit(auth.current(), "COMPLIANCE_ACKNOWLEDGED", id.toString(), updated.branchId, "");
    return Map.of("success", true, "status", updated.status);
  }

  public record JustifyInput(
    String justificationNotes,
    String evidenceUrl,
    String outcome,
    boolean closeIncident
  ) {}

  @PostMapping("/incidents/{id}/justify")
  public Map<String, Object> justify(
    @PathVariable Long id,
    @RequestBody JustifyInput in
  ) {
    access.require("compliance.resolve");
    if (in == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu thông tin giải trình.");
    var updated = complianceService.submitJustification(
      id,
      access.actorId(),
      auth.current().roles,
      access.selfEmployee(),
      in.justificationNotes(),
      in.evidenceUrl(),
      in.outcome(),
      in.closeIncident()
    );
    auth.audit(auth.current(), "COMPLIANCE_JUSTIFIED", id.toString(), updated.branchId, updated.status);
    return Map.of("success", true, "status", updated.status);
  }

  public record SignOffInput(boolean approve, String notes, String outcome) {}

  @PostMapping("/incidents/{id}/signoff")
  public Map<String, Object> signOff(
    @PathVariable Long id,
    @RequestBody SignOffInput in
  ) {
    access.require("compliance.signoff");
    if (in == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng gửi đầy đủ thông tin phê duyệt tuân thủ.");
    var updated = complianceService.signOffIncident(
      id, access.actorId(), auth.current().roles, access.selfEmployee(), in.approve(), in.notes(), in.outcome()
    );
    auth.audit(auth.current(), in.approve() ? "COMPLIANCE_SIGNED_OFF" : "COMPLIANCE_RETURNED", id.toString(), updated.branchId, updated.status);
    return Map.of("success", true, "status", updated.status);
  }

  @GetMapping("/export")
  public ResponseEntity<byte[]> exportCompliance(
    @RequestParam(required = false) String branchId,
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
    @RequestParam(required = false, defaultValue = "ALL") String severity,
    @RequestParam(required = false, defaultValue = "ALL") String sourcePhase,
    @RequestParam(required = false, defaultValue = "ALL") String employeeGroup,
    @RequestParam(required = false, defaultValue = "ALL") String status
  ) {
    List<String> scoped = resolveScopedBranchIds(branchId);
    var dashboard = complianceService.getDashboard(scoped, fromDate, toDate, severity, sourcePhase, employeeGroup, status);
    byte[] bytes = complianceService.exportCsv(dashboard.incidents());
    auth.audit(auth.current(), "COMPLIANCE_EXPORTED", branchId != null ? branchId : "ALL", null, "rows=" + dashboard.incidents().size());
    return ResponseEntity.ok()
      .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=compliance-report.csv")
      .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
      .body(bytes);
  }
}
