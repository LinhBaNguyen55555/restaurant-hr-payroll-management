package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.entity.*;
import com.restaurant.hrpayroll.service.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
@Transactional(noRollbackFor = ResponseStatusException.class)
public class WorkforceSchedulingController {

  @PersistenceContext
  private EntityManager em;

  private final EmployeeService employeeService;
  private final ImportService importService;
  private final SchedulingService schedulingService;
  private final BusyScheduleService busyScheduleService;
  private final LaborLawChecker lawChecker;
  private final AuthService auth;
  private final Access access;

  public WorkforceSchedulingController(
    EmployeeService employeeService,
    ImportService importService,
    SchedulingService schedulingService,
    BusyScheduleService busyScheduleService,
    LaborLawChecker lawChecker,
    AuthService auth,
    Access access
  ) {
    this.employeeService = employeeService;
    this.importService = importService;
    this.schedulingService = schedulingService;
    this.busyScheduleService = busyScheduleService;
    this.lawChecker = lawChecker;
    this.auth = auth;
    this.access = access;
  }

  // --- F02: EMPLOYEES & WORKFORCE ---

  @GetMapping("/workforce/employees")
  public List<EmployeeService.EmployeeDto> listEmployees(
    @RequestParam(required = false) String branchId,
    @RequestParam(required = false) String search,
    @RequestParam(required = false, defaultValue = "ALL") String status
  ) {
    access.require("workforce.read");
    if (branchId != null) access.scopedBranch(branchId);
    return employeeService.listEmployees(branchId, search, status, null, access.permissions(auth.current()).contains("workforce.write"));
  }

  @GetMapping("/workforce/employees/{id}")
  public EmployeeService.EmployeeDetailDto getEmployeeDetail(@PathVariable Long id) {
    access.require("workforce.write");
    access.requireManagedEmployee(id);
    return employeeService.getEmployeeDetail(id);
  }

  @PostMapping("/workforce/employees")
  public EmployeeEntity createEmployee(@RequestBody EmployeeService.EmployeeInput input) {
    access.require("workforce.write");
    access.scopedBranch(input.branchId());
    return employeeService.createEmployee(input);
  }

  @PutMapping("/workforce/employees/{id}")
  public EmployeeEntity updateEmployee(
    @PathVariable Long id,
    @RequestBody EmployeeService.EmployeeUpdateInput input
  ) {
    access.require("workforce.write");
    access.requireManagedEmployee(id);
    EmployeeEntity updated = employeeService.updateEmployee(id, input);
    auth.audit(auth.current(), "EMPLOYEE_UPDATED", String.valueOf(id), null, updated.displayName);
    return updated;
  }

  @DeleteMapping("/workforce/employees/{id}")
  public void deleteEmployee(@PathVariable Long id) {
    access.require("workforce.write");
    access.requireManagedEmployee(id);
    employeeService.deleteEmployee(id);
    auth.audit(auth.current(), "EMPLOYEE_DELETED", String.valueOf(id), null, "");
  }

  @PostMapping("/workforce/employees/{id}/contracts")
  public void addContractRevision(
    @PathVariable Long id,
    @RequestBody EmploymentContractEntity contract
  ) {
    access.require("workforce.write");
    access.requireManagedEmployee(id);
    employeeService.addContractRevision(id, contract);
  }

  @PutMapping("/workforce/contracts/{id}")
  public void updateContract(
    @PathVariable Long id,
    @RequestBody EmploymentContractEntity contract
  ) {
    access.require("workforce.write");
    var existing = em.find(EmploymentContractEntity.class, id);
    if (existing == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hợp đồng.");
    access.requireManagedEmployee(existing.employeeId);
    employeeService.updateContract(id, contract);
    auth.audit(auth.current(), "CONTRACT_UPDATED", String.valueOf(id), null, existing.contractNumber);
  }

  @PostMapping("/workforce/contracts/{id}/wages")
  public void addWageRateRevision(
    @PathVariable Long id,
    @RequestBody WageRateEntity wageRate
  ) {
    access.require("workforce.write");
    var contract = em.find(EmploymentContractEntity.class, id);
    if (contract == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hợp đồng.");
    access.requireManagedEmployee(contract.employeeId);
    employeeService.addWageRateRevision(id, wageRate);
  }

  @DeleteMapping("/workforce/contracts/{id}")
  public void deleteContract(@PathVariable Long id) {
    access.require("workforce.write");
    var contract = em.find(EmploymentContractEntity.class, id);
    if (contract == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hợp đồng.");
    access.requireManagedEmployee(contract.employeeId);
    employeeService.deleteContract(id);
  }

  @PutMapping("/workforce/wages/{wageRateId}")
  public void updateWageRate(
    @PathVariable Long wageRateId,
    @RequestBody WageRateEntity wageRate
  ) {
    requireManagedWageContract(wageRateId);
    employeeService.updateWageRate(wageRateId, wageRate);
  }

  @DeleteMapping("/workforce/wages/{wageRateId}")
  public void deleteWageRate(@PathVariable Long wageRateId) {
    requireManagedWageContract(wageRateId);
    employeeService.deleteWageRate(wageRateId);
  }

  private EmploymentContractEntity requireManagedWageContract(Long wageRateId) {
    access.require("workforce.write");
    var wage = em.find(WageRateEntity.class, wageRateId);
    if (wage == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy mức lương.");
    }
    var contract = em.find(EmploymentContractEntity.class, wage.contractId);
    if (contract == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hợp đồng gắn với mức lương này.");
    }
    access.requireManagedEmployee(contract.employeeId);
    return contract;
  }

  @PostMapping("/workforce/employees/{id}/restrictions")
  public void addWorkRestriction(
    @PathVariable Long id,
    @RequestBody WorkRestrictionEntity restriction
  ) {
    access.require("workforce.write");
    access.requireManagedEmployee(id);
    employeeService.addWorkRestriction(id, restriction);
    auth.audit(auth.current(), "WORK_RESTRICTION_CREATED", String.valueOf(id), null, restriction.restrictionType);
  }

  @PutMapping("/workforce/restrictions/{restrictionId}")
  public void updateWorkRestriction(
    @PathVariable Long restrictionId,
    @RequestBody WorkRestrictionEntity restriction
  ) {
    access.require("workforce.write");
    var existing = em.find(WorkRestrictionEntity.class, restrictionId);
    if (existing == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy điều kiện bảo vệ cần sửa.");
    }
    access.requireManagedEmployee(existing.employeeId);
    employeeService.updateWorkRestriction(restrictionId, restriction, access.canViewSensitiveRestrictions());
    auth.audit(auth.current(), "WORK_RESTRICTION_UPDATED", String.valueOf(restrictionId), null, restriction.restrictionType);
  }

  @DeleteMapping("/workforce/restrictions/{restrictionId}")
  public void deleteWorkRestriction(@PathVariable Long restrictionId) {
    access.require("workforce.write");
    var existing = em.find(WorkRestrictionEntity.class, restrictionId);
    if (existing == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy điều kiện bảo vệ cần xóa.");
    }
    access.requireManagedEmployee(existing.employeeId);
    employeeService.deleteWorkRestriction(restrictionId);
    auth.audit(auth.current(), "WORK_RESTRICTION_DELETED", String.valueOf(restrictionId), null, existing.restrictionType);
  }

  public record ImportPayload(String csv, boolean dryRun) {}

  @PostMapping("/workforce/import")
  public ImportService.ImportResult importEmployees(
    @RequestBody ImportPayload payload,
    HttpServletRequest req
  ) {
    access.require("workforce.write");
    if (payload == null || payload.csv() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nội dung CSV không được để trống.");
    }
    var result = importService.processEmployeeCsv(payload.csv(), access.actorId(), payload.dryRun());
    if (!payload.dryRun()) {
      auth.audit(auth.current(), "WORKFORCE_IMPORTED", String.valueOf(result.jobId()), null, "rows=" + result.totalRows() + ",ok=" + result.successRows());
    }
    return result;
  }

  @GetMapping("/workforce/positions")
  public List<PositionEntity> listPositions() {
    access.require("workforce.read");
    return em.createQuery("SELECT p FROM PositionEntity p WHERE p.active = true ORDER BY p.positionId", PositionEntity.class)
      .getResultList();
  }

  // --- F03: SCHEDULING & SHIFTS ---

  @GetMapping("/scheduling/templates")
  public List<ShiftTemplateEntity> listTemplates(@RequestParam(required = false) String branchId) {
    if (branchId != null && !branchId.isBlank()) {
      access.requireScheduleBranch(branchId);
      return schedulingService.listTemplates(branchId);
    }
    access.require("schedule.write");
    return schedulingService.listTemplates(null).stream()
      .filter(t -> access.canScheduleBranch(t.branchId))
      .toList();
  }

  @PostMapping("/scheduling/templates")
  public ShiftTemplateEntity createTemplate(@RequestBody ShiftTemplateEntity template) {
    if (template == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mẫu ca không hợp lệ.");
    access.requireScheduleBranch(template.branchId);
    return schedulingService.createTemplate(template);
  }

  @PutMapping("/scheduling/templates/{templateId}")
  public ShiftTemplateEntity updateTemplate(
    @PathVariable Long templateId,
    @RequestBody ShiftTemplateEntity template
  ) {
    var existing = em.find(ShiftTemplateEntity.class, templateId);
    if (existing == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy mẫu ca cần cập nhật.");
    access.requireScheduleBranch(existing.branchId);
    var saved = schedulingService.updateTemplate(templateId, template);
    auth.audit(auth.current(), "SHIFT_TEMPLATE_UPDATED", String.valueOf(templateId), existing.branchId, saved.templateCode);
    return saved;
  }

  @DeleteMapping("/scheduling/templates/{templateId}")
  public void deleteTemplate(@PathVariable Long templateId) {
    var existing = em.find(ShiftTemplateEntity.class, templateId);
    if (existing == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy mẫu ca cần xóa.");
    access.requireScheduleBranch(existing.branchId);
    schedulingService.deleteTemplate(templateId);
    auth.audit(auth.current(), "SHIFT_TEMPLATE_DELETED", String.valueOf(templateId), existing.branchId, existing.templateCode);
  }

  @GetMapping("/scheduling/shifts")
  public List<SchedulingService.ShiftDto> listShifts(
    @RequestParam(required = false) String branchId,
    @RequestParam String start,
    @RequestParam String end
  ) {
    access.require("schedule.read");
    Instant s = parseInstant(start);
    Instant e = parseInstant(end);
    if (!e.isAfter(s)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng thời gian không hợp lệ.");
    String cleanBranch = (branchId != null && !branchId.isBlank()) ? branchId : null;
    if (cleanBranch != null) {
      if (access.canScheduleBranch(cleanBranch)) {
        return schedulingService.listShifts(cleanBranch, s, e, null);
      }
      Long employee = access.requireSelf(null);
      if (!assignedInRange(employee, cleanBranch, s, e)) AuthService.forbidden();
      return schedulingService.listShifts(cleanBranch, s, e, employee);
    }
    if (access.permissions(auth.current()).contains("schedule.write")) {
      return schedulingService.listShifts(null, s, e, null).stream()
        .filter(dto -> access.canScheduleBranch(dto.branchId()))
        .toList();
    }
    Long employee = access.requireSelf(null);
    return schedulingService.listShifts(null, s, e, employee);
  }

  public record CreateShiftInput(
    String branchId,
    Long employeeId,
    Long templateId,
    String workLocationId,
    String start,
    String end,
    Integer breakMinutes
  ) {}

  @PostMapping("/scheduling/shifts")
  public ShiftScheduleEntity createShift(@RequestBody CreateShiftInput in) {
    if (in == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nhập đầy đủ thông tin ca làm việc.");
    access.requireScheduleBranch(in.branchId());
    Instant s = parseInstant(in.start());
    Instant e = parseInstant(in.end());
    if (!e.isAfter(s)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giờ kết thúc ca phải sau giờ bắt đầu.");
    if (in.employeeId() != null) {
      LocalDate startDay = s.atZone(java.time.ZoneId.of("Europe/Berlin")).toLocalDate();
      LocalDate endDay = e.minusNanos(1).atZone(java.time.ZoneId.of("Europe/Berlin")).toLocalDate();
      if (!access.assignedTo(in.employeeId(), in.branchId(), startDay) || !access.assignedTo(in.employeeId(), in.branchId(), endDay)) {
        AuthService.forbidden();
      }
    }
    var created = schedulingService.createShift(in.branchId(), in.employeeId(), in.templateId(), in.workLocationId(), s, e, in.breakMinutes(), access.actorId());
    auth.audit(auth.current(), "SHIFT_CREATED", created.shiftId.toString(), in.branchId(), "");
    return created;
  }

  public record RecurringShiftInput(
    String branchId,
    Long employeeId,
    Long templateId,
    String workLocationId,
    String startDate,
    String endDate,
    List<Integer> daysOfWeek,
    Integer headcount
  ) {}

  @PostMapping("/scheduling/shifts/recurring")
  public List<ShiftScheduleEntity> createRecurringShifts(@RequestBody RecurringShiftInput in) {
    if (in == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nhập đầy đủ thông tin xếp ca lặp lại.");
    access.requireScheduleBranch(in.branchId());
    LocalDate startD = LocalDate.parse(in.startDate().trim());
    LocalDate endD = LocalDate.parse(in.endDate().trim());
    if (in.employeeId() != null) {
      if (!access.assignedTo(in.employeeId(), in.branchId(), startD) || !access.assignedTo(in.employeeId(), in.branchId(), endD)) {
        AuthService.forbidden();
      }
    }
    var list = schedulingService.createRecurringShifts(
      in.branchId(), in.employeeId(), in.templateId(), in.workLocationId(),
      startD, endD, in.daysOfWeek(), in.headcount(), access.actorId()
    );
    auth.audit(auth.current(), "RECURRING_SHIFTS_CREATED", in.branchId(), in.branchId(), "count=" + list.size());
    return list;
  }

  public record UpdateShiftInput(
    String start,
    String end,
    Integer breakMinutes,
    String workLocationId,
    String changeReason
  ) {}

  @PutMapping("/scheduling/shifts/{id}")
  public ShiftScheduleEntity updateShift(@PathVariable Long id, @RequestBody UpdateShiftInput in) {
    var existing = shift(id);
    access.requireScheduleBranch(existing.branchId);
    if (in == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nhập đầy đủ thông tin chỉnh sửa ca làm việc.");
    Instant s = in.start() != null && !in.start().isBlank() ? parseInstant(in.start()) : null;
    Instant e = in.end() != null && !in.end().isBlank() ? parseInstant(in.end()) : null;
    var updated = schedulingService.updateShift(id, s, e, in.breakMinutes(), in.workLocationId(), in.changeReason(), access.actorId());
    auth.audit(auth.current(), "SHIFT_UPDATED", id.toString(), existing.branchId, in.changeReason() != null ? in.changeReason() : "");
    return updated;
  }

  @DeleteMapping("/scheduling/shifts/{id}")
  public void deleteShift(@PathVariable Long id, @RequestParam(required = false) String reason) {
    var existing = shift(id);
    access.requireScheduleBranch(existing.branchId);
    schedulingService.deleteOrCancelShift(id, reason, access.actorId());
    auth.audit(auth.current(), "SHIFT_REMOVED_OR_CANCELLED", id.toString(), existing.branchId, reason != null ? reason : "");
  }

  @GetMapping("/scheduling/revisions")
  public List<SchedulingService.ShiftRevisionDto> listRevisions(@RequestParam String branchId) {
    access.requireScheduleBranch(branchId);
    return schedulingService.listShiftRevisions(branchId);
  }

  @GetMapping("/scheduling/open-shifts")
  public List<SchedulingService.ShiftDto> listOpenShifts(
    @RequestParam(required = false) String branchId,
    @RequestParam String start,
    @RequestParam String end
  ) {
    access.require("schedule.read");
    Instant s = parseInstant(start);
    Instant e = parseInstant(end);
    if (!e.isAfter(s)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng thời gian không hợp lệ.");
    if (branchId != null && !branchId.isBlank()) {
      if (access.canScheduleBranch(branchId) || assignedInRange(access.requireSelf(null), branchId, s, e)) {
        return schedulingService.listOpenShifts(List.of(branchId), s, e);
      }
      AuthService.forbidden();
    }
    Long selfEmp = access.requireSelf(null);
    LocalDate today = LocalDate.now(java.time.ZoneId.of("Europe/Berlin"));
    List<String> branches = access.assignments(selfEmp, today).stream().map(a -> a.branchId).distinct().toList();
    return schedulingService.listOpenShifts(branches, s, e);
  }

  public record ClaimOpenShiftInput(String note, Long offeredShiftId) {}

  @PostMapping("/scheduling/open-shifts/{id}/claim")
  public ShiftClaimRequestEntity claimOpenShift(@PathVariable Long id, @RequestBody(required = false) ClaimOpenShiftInput in) {
    access.require("schedule.read");
    Long selfEmp = access.requireSelf(null);
    return schedulingService.claimOpenShift(
      id,
      selfEmp,
      in != null ? in.note() : null,
      in != null ? in.offeredShiftId() : null
    );
  }

  @GetMapping("/scheduling/claim-requests")
  public List<SchedulingService.ClaimRequestDto> listClaimRequests(@RequestParam(required = false) String branchId) {
    access.require("schedule.read");
    String clean = (branchId != null && !branchId.isBlank()) ? branchId : null;
    if (clean != null) {
      if (access.canScheduleBranch(clean)) return schedulingService.listClaimRequests(clean, null);
      Long emp = access.requireSelf(null);
      return schedulingService.listClaimRequests(clean, emp);
    }
    if (access.permissions(auth.current()).contains("schedule.write")) {
      return schedulingService.listClaimRequests(null, null).stream()
        .filter(c -> access.canScheduleBranch(c.branchId())).toList();
    }
    return schedulingService.listClaimRequests(null, access.requireSelf(null));
  }

  @PostMapping("/scheduling/claim-requests/{id}/approve")
  public ShiftClaimRequestEntity approveClaim(@PathVariable Long id, @RequestBody(required = false) DecisionInput decision) {
    var claim = em.find(ShiftClaimRequestEntity.class, id);
    if (claim == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu nhận ca.");
    access.requireScheduleBranch(claim.branchId);
    var res = schedulingService.approveClaimRequest(id, access.actorId(), access.selfEmployee(), decision != null ? decision.reason() : null);
    auth.audit(auth.current(), "OPEN_SHIFT_CLAIM_APPROVED", id.toString(), claim.branchId, "");
    return res;
  }

  @PostMapping("/scheduling/claim-requests/{id}/reject")
  public ShiftClaimRequestEntity rejectClaim(@PathVariable Long id, @RequestBody(required = false) DecisionInput decision) {
    var claim = em.find(ShiftClaimRequestEntity.class, id);
    if (claim == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu nhận ca.");
    access.requireScheduleBranch(claim.branchId);
    var res = schedulingService.rejectClaimRequest(id, access.actorId(), access.selfEmployee(), decision != null ? decision.reason() : null);
    auth.audit(auth.current(), "OPEN_SHIFT_CLAIM_REJECTED", id.toString(), claim.branchId, "");
    return res;
  }

  public record CheckPayload(String branchId, String start, String end) {}

  @PostMapping("/scheduling/check")
  public LaborLawChecker.CheckSummary checkSchedule(@RequestBody CheckPayload in) {
    if (in == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nhập thông tin kiểm tra lịch ca.");
    access.requireScheduleBranch(in.branchId());
    Instant s = parseInstant(in.start());
    Instant e = parseInstant(in.end());
    if (!e.isAfter(s)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng thời gian không hợp lệ.");
    return lawChecker.validateSchedule(in.branchId(), s, e);
  }

  public record PublishPayload(String branchId, String start, String end, String changeReason) {}

  @PostMapping("/scheduling/publish")
  public SchedulingService.PublishResult publishSchedule(@RequestBody PublishPayload in) {
    if (in == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nhập thông tin công bố lịch làm việc.");
    access.requireScheduleBranch(in.branchId());
    Instant s = parseInstant(in.start());
    Instant e = parseInstant(in.end());
    var result = schedulingService.publishSchedule(in.branchId(), s, e, access.actorId(), in.changeReason());
    auth.audit(auth.current(), "SCHEDULE_PUBLISHED", s.toString(), in.branchId(), "");
    return result;
  }

  // --- SHIFT SWAP ---

  @GetMapping("/scheduling/swap-requests")
  public List<SchedulingService.SwapRequestDto> listSwapRequests(@RequestParam(required = false) String branchId) {
    access.require("schedule.read");
    String cleanBranch = (branchId != null && !branchId.isBlank()) ? branchId : null;
    if (cleanBranch != null) {
      if (access.canScheduleBranch(cleanBranch)) {
        return schedulingService.listSwapRequests(cleanBranch, null);
      }
      Long employee = access.requireSelf(null);
      return schedulingService.listSwapRequests(cleanBranch, employee);
    }
    if (access.permissions(auth.current()).contains("schedule.write")) {
      return schedulingService.listSwapRequests(null, null).stream()
        .filter(r -> {
          var s = em.find(ShiftScheduleEntity.class, r.sourceShiftId());
          return s != null && access.canScheduleBranch(s.branchId);
        })
        .toList();
    }
    Long employee = access.requireSelf(null);
    return schedulingService.listSwapRequests(null, employee);
  }

  public record SwapRequestInput(Long sourceShiftId, Long targetEmployeeId, String reason) {}

  @PostMapping("/scheduling/swap-requests")
  public ShiftSwapRequestEntity requestSwap(@RequestBody SwapRequestInput in) {
    access.require("schedule.read");
    if (in == null || in.targetEmployeeId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu thông tin người nhận ca.");
    Long empId = access.requireSelf(null);
    var shift = shift(in.sourceShiftId());
    var tz = java.time.ZoneId.of("Europe/Berlin");
    LocalDate startDay = shift.plannedStartUtc.atZone(tz).toLocalDate();
    LocalDate endDay = shift.plannedEndUtc.minusNanos(1).atZone(tz).toLocalDate();
    if (!access.assignedTo(in.targetEmployeeId(), shift.branchId, startDay) || !access.assignedTo(in.targetEmployeeId(), shift.branchId, endDay)) {
      AuthService.forbidden();
    }
    return schedulingService.requestSwap(in.sourceShiftId(), in.targetEmployeeId(), empId, in.reason());
  }

  // --- BUSY SCHEDULES & AVAILABILITY OPTIMIZATION ---

  @GetMapping("/scheduling/busy-schedules/my")
  public List<BusyScheduleService.BusyScheduleDto> listMyBusySchedules(
    @RequestParam(required = false) Long employeeId,
    @RequestParam(required = false) String from,
    @RequestParam(required = false) String to,
    @RequestParam(required = false, defaultValue = "false") boolean includeCancelled
  ) {
    return busyScheduleService.listMyBusySchedules(employeeId, parseOptionalDate(from), parseOptionalDate(to), includeCancelled);
  }

  @PostMapping("/scheduling/busy-schedules")
  public BusyScheduleService.BusyScheduleDto createBusySchedule(@RequestBody BusyScheduleService.BusyScheduleInput in) {
    return busyScheduleService.createBusySchedule(in);
  }

  @PutMapping("/scheduling/busy-schedules/{busyId}")
  public BusyScheduleService.BusyScheduleDto updateBusySchedule(
    @PathVariable Long busyId,
    @RequestBody BusyScheduleService.BusyScheduleInput in
  ) {
    return busyScheduleService.updateBusySchedule(busyId, in);
  }

  @DeleteMapping("/scheduling/busy-schedules/{busyId}")
  public void cancelBusySchedule(@PathVariable Long busyId) {
    busyScheduleService.cancelBusySchedule(busyId);
  }

  @GetMapping("/scheduling/busy-schedules/branch")
  public List<BusyScheduleService.BusyScheduleDto> listBranchBusySchedules(
    @RequestParam String branchId,
    @RequestParam(required = false) String from,
    @RequestParam(required = false) String to,
    @RequestParam(required = false) Long employeeId,
    @RequestParam(required = false) String priorityLevel,
    @RequestParam(required = false) String reviewStatus,
    @RequestParam(required = false, defaultValue = "false") boolean includeCancelled
  ) {
    return busyScheduleService.listBranchBusySchedules(
      branchId, parseOptionalDate(from), parseOptionalDate(to), employeeId, priorityLevel, reviewStatus, includeCancelled
    );
  }

  public record ReviewBusyInput(String decision, String reviewNote) {}

  @PostMapping("/scheduling/busy-schedules/{busyId}/review")
  public BusyScheduleService.BusyScheduleDto reviewBusySchedule(
    @PathVariable Long busyId,
    @RequestBody ReviewBusyInput in
  ) {
    if (in == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng chọn kết quả xem xét lịch bận.");
    }
    return busyScheduleService.reviewBusySchedule(busyId, in.decision(), in.reviewNote());
  }

  @GetMapping("/scheduling/busy-schedules/availability")
  public List<BusyScheduleService.EmployeeAvailabilityDto> checkEmployeeAvailability(
    @RequestParam String branchId,
    @RequestParam String start,
    @RequestParam String end,
    @RequestParam(required = false) Long excludeShiftId
  ) {
    return busyScheduleService.checkEmployeeAvailabilityForBranch(branchId, parseInstant(start), parseInstant(end), excludeShiftId);
  }

  private LocalDate parseOptionalDate(String value) {
    if (value == null || value.isBlank()) return null;
    try {
      return LocalDate.parse(value.trim());
    } catch (java.time.format.DateTimeParseException ex) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Định dạng ngày không hợp lệ: " + value);
    }
  }

  private Instant parseInstant(String value) {
    if (value == null || value.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu mốc thời gian ISO-8601.");
    }
    try {
      return Instant.parse(value.trim());
    } catch (java.time.format.DateTimeParseException ex) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Định dạng thời gian không hợp lệ: " + value);
    }
  }

  private boolean assignedInRange(Long employeeId, String branchId, Instant start, Instant end) {
    var tz = java.time.ZoneId.of("Europe/Berlin");
    LocalDate from = start.atZone(tz).toLocalDate();
    LocalDate to = end.minusNanos(1).atZone(tz).toLocalDate();
    return access.assignedTo(employeeId, branchId, LocalDate.now(tz))
      || access.assignedTo(employeeId, branchId, from)
      || access.assignedTo(employeeId, branchId, to);
  }

  public record DecisionInput(String reason) {}

  @PostMapping("/scheduling/swap-requests/{id}/approve")
  public void approveSwap(@PathVariable Long id, @RequestBody(required = false) DecisionInput decision) {
    var shift = swapShift(id);
    access.requireScheduleBranch(shift.branchId);
    schedulingService.approveSwap(id, access.actorId(), decision != null ? decision.reason() : null);
    auth.audit(auth.current(), "approveSwap", id.toString(), shift.branchId, "");
  }

  @PostMapping("/scheduling/swap-requests/{id}/reject")
  public void rejectSwap(@PathVariable Long id, @RequestBody(required = false) DecisionInput decision) {
    var shift = swapShift(id);
    access.requireScheduleBranch(shift.branchId);
    schedulingService.rejectSwap(id, access.actorId(), decision != null ? decision.reason() : null);
    auth.audit(auth.current(), "rejectSwap", id.toString(), shift.branchId, "");
  }

  @GetMapping("/workforce/notifications")
  public List<NotificationEntity> listNotifications() {
    Long userId = access.selfEmployee();
    if (userId == null) return List.of();
    return em.createQuery(
      "SELECT n FROM NotificationEntity n WHERE n.recipientUserId = :u ORDER BY n.createdAtUtc DESC",
      NotificationEntity.class
    )
    .setParameter("u", userId)
    .setMaxResults(20)
    .getResultList();
  }

  public record Colleague(Long employeeId, String displayName) {}

  @GetMapping("/scheduling/shifts/{id}/colleagues")
  public List<Colleague> colleagues(@PathVariable Long id) {
    var shift = shift(id);
    if (!"PUBLISHED".equals(shift.status) || !access.requireSelf(null).equals(shift.employeeId)) AuthService.forbidden();
    return em.createQuery("""
      select e from EmployeeEntity e where e.employmentStatus='ACTIVE' and e.employeeId<>:id
      order by e.displayName
      """, EmployeeEntity.class).setParameter("id", shift.employeeId).getResultList().stream()
      .filter(e -> access.assignedTo(e.employeeId, shift.branchId, shift.plannedStartUtc.atZone(java.time.ZoneId.of("Europe/Berlin")).toLocalDate()))
      .map(e -> new Colleague(e.employeeId, e.displayName)).toList();
  }

  private ShiftScheduleEntity shift(Long id) {
    var shift = id == null ? null : em.find(ShiftScheduleEntity.class, id);
    if (shift == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy ca làm việc.");
    return shift;
  }

  private ShiftScheduleEntity swapShift(Long id) {
    var request = em.find(ShiftSwapRequestEntity.class, id);
    if (request == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy yêu cầu đổi ca.");
    return shift(request.sourceShiftId);
  }
}
