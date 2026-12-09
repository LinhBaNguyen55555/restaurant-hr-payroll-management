package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "cost_centers")
public class CostCenterEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "cost_center_id")
  public Long costCenterId;

  @Column(name = "legal_entity_id", nullable = false, length = 255)
  public String legalEntityId;

  @Column(name = "branch_id", length = 255)
  public String branchId;

  @Column(name = "code", nullable = false, length = 40)
  public String code;

  @Column(name = "name_vi", nullable = false, length = 180)
  public String nameVi;

  @Column(name = "name_de", nullable = false, length = 180)
  public String nameDe;

  @Column(name = "department_code", length = 40)
  public String departmentCode;

  @Column(name = "active", nullable = false)
  public Boolean active = true;

  @Column(name = "created_at_utc", nullable = false)
  public Instant createdAtUtc = Instant.now();
}
