package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.service.*;
import com.restaurant.hrpayroll.entity.AttendanceTimesheetEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Objects;
import com.restaurant.hrpayroll.service.HolidayAllowanceService.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/v1/allowances", "/api/allowances"})
@Transactional(noRollbackFor = ResponseStatusException.class)
public class AllowanceController {

  @PersistenceContext
  private EntityManager em;

  private final HolidayAllowanceService allowanceService;
  private final AuthService auth;
  private final Access access;
  private final WorkbenchSyncService workbenchSync;

  public AllowanceController(
    HolidayAllowanceService allowanceService,
    AuthService auth,
    Access access,
    WorkbenchSyncService workbenchSync
  ) {
    this.allowanceService = allowanceService;
    this.auth = auth;
    this.access = access;
    this.workbenchSync = workbenchSync;
  }

  // 1. Lấy danh sách ngày lễ của bang chi nhánh hoặc bang được chọn (F07.01)
  @GetMapping("/holidays")
  public List<PublicHolidayDto> getHolidays(
    @RequestParam(value = "branchId", required = false) String branchId,
    @RequestParam(value = "stateCode", required = false) String stateCode,
    @RequestParam(value = "year", required = false) Integer year
  ) {
    if (year != null && (year < 2000 || year > 2100)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ungültiges Jahr.");
    }
    if (stateCode != null && !stateCode.isBlank()) {
      String code = stateCode.trim().toUpperCase(java.util.Locale.ROOT);
      Map<String, String> dbStates = workbenchSync.loadStatesFromDb();
      Map<String, String> validStates = dbStates != null ? dbStates : PlatformController.STATES;
      if (!validStates.containsKey(code)) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ungültiges Bundesland.");
      }
      var perms = access.permissions(auth.current());
      if (!perms.contains("org.read") && !perms.contains("allowance.read") && access.selfEmployee() == null) {
        AuthService.forbidden();
      }
      return allowanceService.getHolidaysForState(code, year);
    }
    String targetBranchId = branchId;
    if (targetBranchId == null || targetBranchId.isBlank()) {
      Long selfId = access.selfEmployee();
      if (selfId != null) {
        var today = LocalDate.now(java.time.ZoneId.of("Europe/Berlin"));
        var active = access.assignments(selfId, today);
        if (!active.isEmpty()) targetBranchId = active.get(0).branchId;
      }
      if (targetBranchId == null) {
        targetBranchId = access.scopedBranch(null).id;
      }
    } else if (!access.assignedTo(access.selfEmployee(), targetBranchId, LocalDate.now(java.time.ZoneId.of("Europe/Berlin")))) {
      access.scopedBranch(targetBranchId);
    }
    return allowanceService.getHolidaysForBranch(targetBranchId, year);
  }

  // 2. Tính và lưu kết quả phụ cấp cho 1 ca làm việc (F07.02 - F07.06)
  @PostMapping("/calculate/{timesheetId}")
  public TimesheetAllowanceBreakdownDto calculateTimesheet(
    @PathVariable Long timesheetId
  ) {
    access.require("allowance.write");
    var timesheet = timesheet(timesheetId);
    access.scopedBranch(timesheet.branchId);
    var result = allowanceService.calculateAllowancesForTimesheet(timesheetId);
    auth.audit(auth.current(), "SFN_CALCULATED", timesheetId.toString(), timesheet.branchId, "");
    return result;
  }

  // 3. Tra cứu chi tiết phân đoạn phụ cấp và kiểm toán trace (F07.07)
  @GetMapping("/timesheets/{timesheetId}")
  public TimesheetAllowanceBreakdownDto getTimesheetAllowance(
    @PathVariable Long timesheetId
  ) {
    var timesheet = timesheet(timesheetId);
    if (!Objects.equals(timesheet.employeeId, access.selfEmployee())) {
      access.require("allowance.read");
      access.scopedBranch(timesheet.branchId);
    }
    return allowanceService.getTimesheetAllowance(timesheetId);
  }

  // 4. Báo cáo tổng hợp phụ cấp cho chi nhánh trong kỳ (F07.07)
  @GetMapping("/branch-summary")
  public BranchAllowanceSummaryDto getBranchSummary(
    @RequestParam("branchId") String branchId,
    @RequestParam(value = "fromDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
    @RequestParam(value = "toDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
  ) {
    if (fromDate != null && toDate != null && toDate.isBefore(fromDate)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ungültiger Zeitraum.");
    }
    access.require("allowance.read");
    access.scopedBranch(branchId);
    return allowanceService.getBranchAllowanceSummary(branchId, fromDate, toDate);
  }

  @GetMapping("/policies")
  public List<AllowancePolicyDto> listPolicies(@RequestParam(value = "legalEntityId", required = false) String legalEntityId) {
    access.require("allowance.read");
    if (legalEntityId != null && !legalEntityId.isBlank()) {
      access.entity(legalEntityId);
      return allowanceService.listPolicies(legalEntityId);
    }
    return allowanceService.listPolicies(null).stream()
      .filter(p -> access.entity(auth.current(), p.legalEntityId()))
      .toList();
  }

  public record SavePolicyInput(
    String legalEntityId,
    String policyCode,
    LocalDate validFrom,
    LocalDate validTo,
    String stackingMode,
    String referenceDocument,
    String description,
    List<AllowanceRateDto> rates
  ) {}

  @PostMapping("/policies")
  public AllowancePolicyDto savePolicyVersion(@RequestBody SavePolicyInput in) {
    access.require("allowance.write");
    if (in == null || in.legalEntityId() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu thông tin chính sách.");
    }
    access.entity(in.legalEntityId());
    var saved = allowanceService.savePolicyVersion(
      in.legalEntityId(), in.policyCode(), in.validFrom(), in.validTo(),
      in.stackingMode(), in.referenceDocument(), in.description(),
      access.actorId(), in.rates()
    );
    auth.audit(auth.current(), "ALLOWANCE_POLICY_SAVED", saved.policyId().toString(), null, saved.policyCode() + " v" + saved.versionNumber());
    return saved;
  }

  private AttendanceTimesheetEntity timesheet(Long id) {
    var timesheet = em.find(AttendanceTimesheetEntity.class, id);
    if (timesheet == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bảng công cần tính phụ cấp.");
    return timesheet;
  }
}
