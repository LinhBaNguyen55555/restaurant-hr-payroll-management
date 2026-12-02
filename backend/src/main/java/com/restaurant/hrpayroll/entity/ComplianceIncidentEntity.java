package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "compliance_incidents")
public class ComplianceIncidentEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "incident_id")
  public Long incidentId;

  @Column(name = "employee_id", nullable = false)
  public Long employeeId;

  @Column(name = "branch_id", nullable = false, length = 255)
  public String branchId = "";

  @Column(name = "attendance_id")
  public Long attendanceId;

  @Column(name = "shift_id")
  public Long shiftId;

  @Column(name = "timesheet_id")
  public Long timesheetId;

  @Column(name = "compliance_rule_id")
  public Long complianceRuleId;

  @Column(name = "source_phase", nullable = false, length = 20)
  public String sourcePhase = "ACTUAL"; // PLANNED, ACTUAL

  @Column(name = "rule_code", nullable = false, length = 60)
  public String ruleCode = "GENERAL";

  @Column(name = "legal_reference", length = 180)
  public String legalReference;

  @Column(name = "rule_version", nullable = false, length = 40)
  public String ruleVersion = "ARBZG_2026_V1";

  @Column(name = "employee_group", nullable = false, length = 40)
  public String employeeGroup = "ADULT"; // ADULT, YOUTH, MATERNITY, RESTRICTED

  @Column(name = "work_date")
  public LocalDate workDate;

  @Column(name = "severity", nullable = false, length = 20)
  public String severity = "WARNING"; // INFO, WARNING, BLOCKER

  @Column(name = "status", nullable = false, length = 25)
  public String status = "OPEN"; // OPEN, ACKNOWLEDGED, IN_REVIEW, RESOLVED_JUSTIFIED, REMEDIATED, ESCALATED_HR

  @Column(name = "details", nullable = false, length = 800)
  public String details;

  @Column(name = "details_de", length = 800)
  public String detailsDe;

  @Column(name = "justification_notes", length = 1000)
  public String justificationNotes;

  @Column(name = "evidence_url", length = 255)
  public String evidenceUrl;

  @Column(name = "resolution_outcome", length = 80)
  public String resolutionOutcome;

  @Column(name = "requires_hr_signoff", nullable = false)
  public boolean requiresHrSignoff = false;

  @Column(name = "resolved_by_user_id", length = 255)
  public String resolvedByUserId;

  @Column(name = "resolved_at_utc")
  public Instant resolvedAtUtc;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
