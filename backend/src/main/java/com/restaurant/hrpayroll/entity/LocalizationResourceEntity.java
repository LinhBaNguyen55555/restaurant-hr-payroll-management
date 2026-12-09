package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "localization_resources")
public class LocalizationResourceEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "resource_id")
  public Long resourceId;

  @Column(name = "resource_key", nullable = false, unique = true, length = 120)
  public String resourceKey;

  @Column(name = "category", nullable = false, length = 50)
  public String category; // LOCALE_CONFIG, PAYSLIP_TERM, COMPLIANCE_WARNING

  @Column(name = "label_de", nullable = false, length = 400)
  public String labelDe;

  @Column(name = "label_vi", nullable = false, length = 400)
  public String labelVi;

  @Column(name = "date_format_pattern", nullable = false, length = 40)
  public String dateFormatPattern = "DD.MM.YYYY";

  @Column(name = "time_format_pattern", nullable = false, length = 30)
  public String timeFormatPattern = "24h (HH:mm)";

  @Column(name = "decimal_separator", nullable = false, length = 10)
  public String decimalSeparator = ",";

  @Column(name = "currency_code", nullable = false, length = 10)
  public String currencyCode = "EUR";

  @Column(name = "updated_by_user_id", length = 255)
  public String updatedByUserId;

  @Column(name = "updated_at_utc", nullable = false)
  public Instant updatedAtUtc = Instant.now();
}
