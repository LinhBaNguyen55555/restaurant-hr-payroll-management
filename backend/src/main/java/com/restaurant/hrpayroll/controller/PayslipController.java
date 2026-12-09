package com.restaurant.hrpayroll.controller;

import com.restaurant.hrpayroll.service.NetPayAndPayslipService;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping({"/api/v1/payslips", "/api/payslips"})
@Transactional(noRollbackFor = ResponseStatusException.class)
public class PayslipController {

  private final NetPayAndPayslipService netService;

  public PayslipController(NetPayAndPayslipService netService) {
    this.netService = netService;
  }

  @GetMapping("/overview")
  public Map<String, Object> overview(
    @RequestParam(required = false) String legalEntityId,
    @RequestParam(required = false) Long payrollRunId
  ) {
    return netService.overview(legalEntityId, payrollRunId);
  }

  @PostMapping("/calculate-net")
  public List<NetPayAndPayslipService.NetResultDto> calculateNet(
    @RequestBody NetPayAndPayslipService.CalculateNetInput input
  ) {
    return netService.calculateNetPay(input != null ? input.payrollRunId() : null);
  }

  @PostMapping("/issue")
  public List<NetPayAndPayslipService.PayslipDto> issuePayslips(
    @RequestBody NetPayAndPayslipService.IssuePayslipsInput input
  ) {
    return netService.issuePayslipsForRun(input);
  }

  @PostMapping("/{payslipId}/revise")
  public NetPayAndPayslipService.PayslipDto revisePayslip(
    @PathVariable Long payslipId,
    @RequestBody NetPayAndPayslipService.RevisePayslipInput input
  ) {
    return netService.revisePayslip(payslipId, input);
  }

  @GetMapping("/my")
  public List<NetPayAndPayslipService.PayslipDto> myPayslips() {
    return netService.myPayslips();
  }

  @GetMapping("/{payslipId}")
  public NetPayAndPayslipService.PayslipDto viewPayslip(
    @PathVariable Long payslipId,
    HttpServletRequest req
  ) {
    return netService.viewPayslip(payslipId, req);
  }

  @GetMapping("/{payslipId}/document")
  public ResponseEntity<byte[]> downloadDocument(
    @PathVariable Long payslipId,
    HttpServletRequest req
  ) {
    var payload = netService.downloadPayslipDocument(payslipId, req);
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(new MediaType("text", "html", StandardCharsets.UTF_8));
    headers.setContentDisposition(ContentDisposition.attachment().filename(payload.filename(), StandardCharsets.UTF_8).build());
    return ResponseEntity.ok()
      .headers(headers)
      .body(payload.htmlContent().getBytes(StandardCharsets.UTF_8));
  }
}
