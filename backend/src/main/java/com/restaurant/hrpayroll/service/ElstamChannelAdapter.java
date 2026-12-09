package com.restaurant.hrpayroll.service;

import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ElstamChannelAdapter {

  @Value("${app.elstam.live-enabled:false}")
  private boolean liveEnabled;

  public record ElstamSimulationResult(
    int taxClass,
    String churchTaxIndicator,
    BigDecimal childAllowanceFactor,
    String federalStateCode,
    BigDecimal taxFactor,
    String referenceCode,
    String message
  ) {}

  public boolean isLiveEnabled() {
    return liveEnabled;
  }

  public ElstamSimulationResult simulateLookup(Long employeeId, String federalStateCode, Integer preferredTaxClass) {
    int cls = (preferredTaxClass != null && preferredTaxClass >= 1 && preferredTaxClass <= 6)
      ? preferredTaxClass
      : (int) ((employeeId % 5) + 1);
    String state = (federalStateCode != null && !federalStateCode.isBlank()) ? federalStateCode.trim().toUpperCase() : "BW";
    String church = (employeeId % 3 == 0) ? "EV" : (employeeId % 3 == 1 ? "RK" : "NONE");
    BigDecimal childFactor = (employeeId % 2 == 0) ? new BigDecimal("1.00") : BigDecimal.ZERO;
    BigDecimal factor = (cls == 4) ? new BigDecimal("1.0000") : null;
    String ref = "ELSTAM-MOCK-" + employeeId + "-" + System.currentTimeMillis();
    return new ElstamSimulationResult(
      cls,
      church,
      childFactor,
      state,
      factor,
      ref,
      "Mô phỏng tiếp nhận dữ liệu ELStAM thành công (" + ref + ")."
    );
  }
}
