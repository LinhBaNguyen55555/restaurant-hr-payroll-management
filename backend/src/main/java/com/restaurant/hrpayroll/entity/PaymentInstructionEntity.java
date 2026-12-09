package com.restaurant.hrpayroll.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "payment_instructions")
public class PaymentInstructionEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "payment_instruction_id")
  public Long paymentInstructionId;

  @Column(name = "payment_batch_id", nullable = false)
  public Long paymentBatchId;

  @Column(name = "result_id", nullable = false)
  public Long resultId;

  @Column(name = "beneficiary_account_token", length = 180)
  public String beneficiaryAccountToken;

  @Column(name = "amount_eur", precision = 14, scale = 2)
  public BigDecimal amountEur;

  @Column(name = "status", nullable = false, length = 30)
  public String status = "PENDING_VERIFICATION"; // READY, EXPORTED, BLOCKED_NO_ACCOUNT_OR_NET_PAY

  @Column(name = "employee_id")
  public Long employeeId;

  @Column(name = "employee_name_snapshot", length = 180)
  public String employeeNameSnapshot;

  @Column(name = "iban_masked", length = 60)
  public String ibanMasked;

  @Column(name = "bic", length = 20)
  public String bic;

  @Column(name = "end_to_end_id", length = 80)
  public String endToEndId;

  @Column(name = "remittance_info", length = 200)
  public String remittanceInfo;
}
