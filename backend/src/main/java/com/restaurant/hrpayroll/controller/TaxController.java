package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.service.GermanTaxService;
import com.restaurant.hrpayroll.service.PapLohnsteuerEngine;
import java.util.List;
import java.util.Map;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({"/api/v1/tax", "/api/tax"})
@Transactional(noRollbackFor = ResponseStatusException.class)
public class TaxController {

  private final GermanTaxService taxService;

  public TaxController(GermanTaxService taxService) {
    this.taxService = taxService;
  }

  @GetMapping("/overview")
  public Map<String, Object> overview(
    @RequestParam(required = false) String legalEntityId,
    @RequestParam(required = false) Long payrollRunId
  ) {
    return taxService.overview(legalEntityId, payrollRunId);
  }

  @PostMapping("/profiles")
  public GermanTaxService.TaxProfileDto saveProfile(@RequestBody GermanTaxService.TaxProfileInput input) {
    return taxService.upsertProfile(input);
  }

  @PostMapping("/elstam/simulate")
  public GermanTaxService.TaxProfileDto simulateElstam(@RequestBody GermanTaxService.ElstamSimulateInput input) {
    return taxService.simulateElstam(input);
  }

  @PostMapping("/elstam/sync-live")
  public Map<String, Object> syncLive(@RequestBody(required = false) GermanTaxService.ElstamLiveSyncInput input) {
    return taxService.attemptLiveElstamSync(input);
  }

  @PostMapping("/runs")
  public GermanTaxService.TaxRunDetailDto calculateTax(@RequestBody GermanTaxService.TaxRunInput input) {
    return taxService.runTaxCalculation(input);
  }

  @GetMapping("/runs/{taxRunId}")
  public GermanTaxService.TaxRunDetailDto getTaxRunDetail(@PathVariable Long taxRunId) {
    return taxService.getTaxRunDetail(taxRunId);
  }

  @PostMapping("/validations/{validationId}/override")
  public GermanTaxService.ValidationDto overrideValidation(
    @PathVariable Long validationId,
    @RequestBody GermanTaxService.ValidationOverrideInput input
  ) {
    return taxService.overrideValidation(validationId, input);
  }

  @GetMapping("/pap/golden-cases")
  public List<PapLohnsteuerEngine.GoldenCaseEvaluation> goldenCases() {
    return taxService.getGoldenCases();
  }
}
