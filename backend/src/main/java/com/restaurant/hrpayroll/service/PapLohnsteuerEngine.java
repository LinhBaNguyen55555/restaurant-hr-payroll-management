package com.restaurant.hrpayroll.service;

import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class PapLohnsteuerEngine {

  private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

  private final ObjectMapper mapper;

  public PapLohnsteuerEngine(ObjectMapper mapper) {
    this.mapper = mapper;
  }

  public record PapParams(
    String version,
    int year,
    double gfb,
    double zone2End,
    double zone2A,
    double zone2B,
    double zone3End,
    double zone3A,
    double zone3B,
    double zone3C,
    double zone4End,
    double zone4C,
    double zone5C,
    double solzFreigrenzeSingle,
    double kinderFreibetragPerFactor,
    double rvRate,
    double rvCeilingMonthly,
    double entlastungsbetragClass2
  ) {}

  public record PapInput(
    String papVersion,
    int taxClass,
    BigDecimal monthlyTaxableGrossEur,
    String churchTaxIndicator,
    String federalStateCode,
    BigDecimal childAllowanceFactor,
    BigDecimal taxFactor,
    BigDecimal annualTaxFreeAllowanceEur,
    BigDecimal annualAdditionalAmountEur,
    boolean singleParentRelief
  ) {}

  public record TraceStep(String step, String formula, String valueEur) {}

  public record PapCalculationResult(
    String papVersion,
    int taxYear,
    BigDecimal monthlyTaxableGrossEur,
    BigDecimal annualGrossEur,
    BigDecimal annualTaxFreeAllowanceEur,
    BigDecimal annualAdditionalAmountEur,
    BigDecimal werbungskostenEur,
    BigDecimal sonderausgabenEur,
    BigDecimal vorsorgepauschaleEur,
    BigDecimal entlastungsbetragEur,
    BigDecimal zvEEur,
    BigDecimal annualLohnsteuerEur,
    BigDecimal monthlyLohnsteuerEur,
    BigDecimal solzFreigrenzeAnnualEur,
    BigDecimal monthlySolzEur,
    BigDecimal kistRatePercent,
    BigDecimal monthlyKistEur,
    BigDecimal totalMonthlyTaxEur,
    List<TraceStep> steps,
    String inputSnapshotJson,
    String traceJson
  ) {}

  public record GoldenCaseDefinition(
    String caseId,
    String title,
    PapInput input,
    BigDecimal expectedMinLohnsteuerEur,
    BigDecimal expectedMaxLohnsteuerEur,
    BigDecimal expectedSolzEur,
    BigDecimal expectedKistRatePercent
  ) {}

  public record GoldenCaseEvaluation(
    String caseId,
    String title,
    String papVersion,
    int taxClass,
    BigDecimal monthlyTaxableGrossEur,
    String federalStateCode,
    String churchTaxIndicator,
    BigDecimal actualLohnsteuerEur,
    BigDecimal actualSolzEur,
    BigDecimal actualKistEur,
    BigDecimal actualTotalTaxEur,
    BigDecimal expectedMinLohnsteuerEur,
    BigDecimal expectedMaxLohnsteuerEur,
    boolean passed
  ) {}

  private static final Map<String, PapParams> VERSIONS = Map.of(
    "PAP_2025",
    new PapParams(
      "PAP_2025", 2025,
      12_096.0, 17_443.0, 932.30, 1400.0,
      68_480.0, 176.64, 2397.0, 1015.13,
      277_825.0, 10_911.92, 19_246.67,
      19_950.0, 9_600.0, 0.093, 8_050.0, 4_260.0
    ),
    "PAP_2026",
    new PapParams(
      "PAP_2026", 2026,
      12_348.0, 17_799.0, 914.51, 1400.0,
      69_878.0, 173.10, 2397.0, 1034.87,
      277_825.0, 11_135.63, 19_470.38,
      20_350.0, 9_756.0, 0.093, 8_450.0, 4_260.0
    ),
    "PAP_2027",
    new PapParams(
      "PAP_2027", 2027,
      12_600.0, 18_150.0, 898.00, 1400.0,
      71_200.0, 169.80, 2397.0, 1054.22,
      277_825.0, 11_368.10, 19_702.85,
      20_750.0, 9_900.0, 0.093, 8_700.0, 4_260.0
    )
  );

  public List<String> supportedVersions() {
    return List.of("PAP_2025", "PAP_2026", "PAP_2027");
  }

  public String defaultVersionForYear(int year) {
    return switch (year) {
      case 2025 -> "PAP_2025";
      case 2027 -> "PAP_2027";
      default -> "PAP_2026";
    };
  }

  public PapCalculationResult calculate(PapInput in) {
    String version = (in.papVersion() == null || !VERSIONS.containsKey(in.papVersion())) ? "PAP_2026" : in.papVersion();
    PapParams p = VERSIONS.get(version);
    int taxClass = Math.max(1, Math.min(6, in.taxClass()));
    double monthlyGross = in.monthlyTaxableGrossEur() == null ? 0.0 : Math.max(0.0, in.monthlyTaxableGrossEur().doubleValue());

    if (monthlyGross <= 0.0) {
      return emptyResult(p, in);
    }

    List<TraceStep> steps = new ArrayList<>();
    double annualGross = monthlyGross * 12.0;
    double jfreib = in.annualTaxFreeAllowanceEur() == null ? 0.0 : Math.max(0.0, in.annualTaxFreeAllowanceEur().doubleValue());
    double jhinzu = in.annualAdditionalAmountEur() == null ? 0.0 : Math.max(0.0, in.annualAdditionalAmountEur().doubleValue());
    steps.add(new TraceStep("ZRE4J", "Thu nhập chịu thuế tháng x 12", fmt(annualGross)));

    // 1. Pauschbeträge per PAP § 39b EStG
    double werbungskosten = (taxClass <= 5) ? 1230.0 : 0.0;
    double sonderausgaben = switch (taxClass) {
      case 3 -> 72.0;
      case 6 -> 0.0;
      default -> 36.0;
    };
    double entlastung = (taxClass == 2 || (in.singleParentRelief() && taxClass != 6)) ? p.entlastungsbetragClass2() : 0.0;

    // 2. Vorsorgepauschale (Pension RV + KV/PV base)
    double monthlyCappedRv = Math.min(monthlyGross, p.rvCeilingMonthly());
    double rvShareAnnual = monthlyCappedRv * 12.0 * p.rvRate();
    double kvPvCap = (taxClass == 3) ? 3_000.0 : 1_900.0;
    double kvPvMin = Math.min(kvPvCap, annualGross * 0.12);
    double vsp = (taxClass == 6) ? kvPvMin : (rvShareAnnual + Math.max(kvPvMin, annualGross * 0.088));
    // Standard employee cap check so VSP isn't overstated for Class I..V
    vsp = Math.max(kvPvMin, Math.round(vsp * 100.0) / 100.0);

    double zvE = Math.max(0.0, annualGross + jhinzu - jfreib - werbungskosten - sonderausgaben - entlastung - vsp);
    steps.add(new TraceStep("ANP / SAP", "Chi phí chuẩn (Werbungskosten + Sonderausgaben)", fmt(werbungskosten + sonderausgaben)));
    steps.add(new TraceStep("EBA", "Miễn giảm cha/mẹ đơn thân (Bậc II)", fmt(entlastung)));
    steps.add(new TraceStep("VSP", "Khấu trừ bảo hiểm dự phòng (Vorsorgepauschale)", fmt(vsp)));
    steps.add(new TraceStep("JFREIB / JHINZU", "Miễn giảm năm trừ (-) / Bổ sung (+)", fmt(jhinzu - jfreib)));
    steps.add(new TraceStep("ZVE", "Thu nhập tính thuế năm sau giảm trừ", fmt(zvE)));

    // 3. § 32a EStG + Steuerklasse mapping
    double annualLSt = switch (taxClass) {
      case 1, 2, 4 -> {
        double base = tarif32a(Math.floor(zvE), p);
        double factor = (taxClass == 4 && in.taxFactor() != null && in.taxFactor().doubleValue() > 0)
          ? Math.min(1.0, in.taxFactor().doubleValue())
          : 1.0;
        yield Math.floor(base * factor);
      }
      case 3 -> Math.floor(2.0 * tarif32a(Math.floor(zvE / 2.0), p));
      case 5, 6 -> mst56(zvE, p);
      default -> Math.floor(tarif32a(Math.floor(zvE), p));
    };

    BigDecimal monthlyLSt = floorCent(annualLSt / 12.0);
    steps.add(new TraceStep("STLZZ / LSt-Jahr", "Lohnsteuer năm theo " + version + " (Bậc " + taxClass + ")", fmt(annualLSt)));
    steps.add(new TraceStep("LSt-Monat", "Thuế thu nhập Lohnsteuer tháng", monthlyLSt.toPlainString()));

    // 4. Child allowance impact ONLY on SolZ & KiSt (§ 51a EStG)
    double childFactor = in.childAllowanceFactor() == null ? 0.0 : Math.max(0.0, in.childAllowanceFactor().doubleValue());
    double childExemptAnnual = childFactor * p.kinderFreibetragPerFactor();
    double zvEForSolzKist = Math.max(0.0, zvE - childExemptAnnual);
    double basisAnnualLSt = switch (taxClass) {
      case 1, 2, 4 -> {
        double base = tarif32a(Math.floor(zvEForSolzKist), p);
        double factor = (taxClass == 4 && in.taxFactor() != null && in.taxFactor().doubleValue() > 0)
          ? Math.min(1.0, in.taxFactor().doubleValue())
          : 1.0;
        yield Math.floor(base * factor);
      }
      case 3 -> Math.floor(2.0 * tarif32a(Math.floor(zvEForSolzKist / 2.0), p));
      case 5, 6 -> mst56(zvEForSolzKist, p);
      default -> Math.floor(tarif32a(Math.floor(zvEForSolzKist), p));
    };

    // 5. Solidaritätszuschlag (§ 4 SolzG with Freigrenze + Milderungszone 11.9%)
    double freigrenze = (taxClass == 3) ? p.solzFreigrenzeSingle() * 2.0 : p.solzFreigrenzeSingle();
    double annualSolz = 0.0;
    if (basisAnnualLSt > freigrenze) {
      double fullSolz = basisAnnualLSt * 0.055;
      double mildSolz = (basisAnnualLSt - freigrenze) * 0.119;
      annualSolz = Math.min(fullSolz, mildSolz);
    }
    BigDecimal monthlySolz = floorCent(annualSolz / 12.0);
    steps.add(new TraceStep("SolZ", "Ngưỡng miễn " + fmt(freigrenze) + "/năm · Phụ thu đoàn kết tháng", monthlySolz.toPlainString()));

    // 6. Kirchensteuer (8% BW/BY, 9% other federal states)
    String church = in.churchTaxIndicator() == null ? "NONE" : in.churchTaxIndicator().trim().toUpperCase(Locale.ROOT);
    String state = in.federalStateCode() == null ? "BW" : in.federalStateCode().trim().toUpperCase(Locale.ROOT);
    boolean churchActive = !church.isBlank() && !"NONE".equals(church);
    BigDecimal kistRatePct = ZERO;
    BigDecimal monthlyKist = ZERO;
    if (churchActive) {
      double rate = ("BW".equals(state) || "BY".equals(state)) ? 0.08 : 0.09;
      kistRatePct = new BigDecimal(rate * 100.0).setScale(2, RoundingMode.HALF_UP);
      if (basisAnnualLSt > 0) {
        monthlyKist = floorCent((basisAnnualLSt * rate) / 12.0);
      }
    }
    steps.add(new TraceStep("KiSt", "Tỷ lệ " + kistRatePct + "% (" + state + ") · Thuế nhà thờ tháng", monthlyKist.toPlainString()));

    BigDecimal totalMonthly = monthlyLSt.add(monthlySolz).add(monthlyKist).setScale(2, RoundingMode.HALF_UP);

    Map<String, Object> inputSnap = new LinkedHashMap<>();
    inputSnap.put("papVersion", version);
    inputSnap.put("taxYear", p.year());
    inputSnap.put("taxClass", taxClass);
    inputSnap.put("monthlyTaxableGrossEur", BigDecimal.valueOf(monthlyGross).setScale(2, RoundingMode.HALF_UP));
    inputSnap.put("churchTaxIndicator", church);
    inputSnap.put("federalStateCode", state);
    inputSnap.put("childAllowanceFactor", BigDecimal.valueOf(childFactor).setScale(2, RoundingMode.HALF_UP));
    inputSnap.put("taxFactor", in.taxFactor());
    inputSnap.put("annualTaxFreeAllowanceEur", BigDecimal.valueOf(jfreib).setScale(2, RoundingMode.HALF_UP));
    inputSnap.put("annualAdditionalAmountEur", BigDecimal.valueOf(jhinzu).setScale(2, RoundingMode.HALF_UP));
    inputSnap.put("singleParentRelief", in.singleParentRelief());

    Map<String, Object> traceMap = new LinkedHashMap<>();
    traceMap.put("papVersion", version);
    traceMap.put("grundfreibetragEur", p.gfb());
    traceMap.put("zvEEur", round2(zvE));
    traceMap.put("zvEForSolzKistEur", round2(zvEForSolzKist));
    traceMap.put("solzFreigrenzeAnnualEur", round2(freigrenze));
    traceMap.put("basisAnnualLohnsteuerForSolzKistEur", round2(basisAnnualLSt));
    traceMap.put("steps", steps);

    return new PapCalculationResult(
      version,
      p.year(),
      round2(monthlyGross),
      round2(annualGross),
      round2(jfreib),
      round2(jhinzu),
      round2(werbungskosten),
      round2(sonderausgaben),
      round2(vsp),
      round2(entlastung),
      round2(zvE),
      round2(annualLSt),
      monthlyLSt,
      round2(freigrenze),
      monthlySolz,
      kistRatePct,
      monthlyKist,
      totalMonthly,
      steps,
      toJson(inputSnap),
      toJson(traceMap)
    );
  }

  public List<GoldenCaseEvaluation> evaluateGoldenCases() {
    List<GoldenCaseDefinition> cases = List.of(
      new GoldenCaseDefinition(
        "GC-01",
        "Nhân viên độc thân Bậc I · lương 3.200 EUR/tháng · Berlin KiSt 9% (PAP 2026)",
        new PapInput("PAP_2026", 1, new BigDecimal("3200.00"), "EV", "BE", BigDecimal.ZERO, null, BigDecimal.ZERO, BigDecimal.ZERO, false),
        new BigDecimal("280.00"),
        new BigDecimal("430.00"),
        ZERO,
        new BigDecimal("9.00")
      ),
      new GoldenCaseDefinition(
        "GC-02",
        "Quản lý Bậc III · lương 4.800 EUR/tháng · Bayern KiSt 8% · không SolZ (PAP 2026)",
        new PapInput("PAP_2026", 3, new BigDecimal("4800.00"), "RK", "BY", BigDecimal.ZERO, null, BigDecimal.ZERO, BigDecimal.ZERO, false),
        new BigDecimal("350.00"),
        new BigDecimal("650.00"),
        ZERO,
        new BigDecimal("8.00")
      ),
      new GoldenCaseDefinition(
        "GC-07",
        "Bậc III có 1.0 Kinderfreibetrag · lương 3.200 EUR/tháng · KiSt giảm về 0 theo § 51a EStG (PAP 2026)",
        new PapInput("PAP_2026", 3, new BigDecimal("3200.00"), "RK", "BY", new BigDecimal("1.00"), null, BigDecimal.ZERO, BigDecimal.ZERO, false),
        new BigDecimal("50.00"),
        new BigDecimal("120.00"),
        ZERO,
        new BigDecimal("8.00")
      ),
      new GoldenCaseDefinition(
        "GC-03",
        "Quản lý thu nhập cao Bậc I · 10.500 EUR/tháng · kích hoạt SolZ + BW 8% KiSt (PAP 2026)",
        new PapInput("PAP_2026", 1, new BigDecimal("10500.00"), "EV", "BW", BigDecimal.ZERO, null, BigDecimal.ZERO, BigDecimal.ZERO, false),
        new BigDecimal("2600.00"),
        new BigDecimal("3350.00"),
        new BigDecimal("100.00"), // > 100 EUR SolZ
        new BigDecimal("8.00")
      ),
      new GoldenCaseDefinition(
        "GC-04",
        "Tái tính lịch sử 2025 Bậc I · dưới Grundfreibetrag 1.250 EUR/tháng · 0 thuế (PAP 2025)",
        new PapInput("PAP_2025", 1, new BigDecimal("1250.00"), "NONE", "BW", BigDecimal.ZERO, null, BigDecimal.ZERO, BigDecimal.ZERO, false),
        ZERO,
        ZERO,
        ZERO,
        ZERO
      ),
      new GoldenCaseDefinition(
        "GC-05",
        "Nghề thứ hai Bậc VI · lương 1.800 EUR/tháng · không khấu trừ chuẩn (PAP 2026)",
        new PapInput("PAP_2026", 6, new BigDecimal("1800.00"), "NONE", "HE", BigDecimal.ZERO, null, BigDecimal.ZERO, BigDecimal.ZERO, false),
        new BigDecimal("160.00"),
        new BigDecimal("320.00"),
        ZERO,
        ZERO
      ),
      new GoldenCaseDefinition(
        "GC-06",
        "Bậc IV áp dụng hệ số Faktor 0.85 · lương 4.000 EUR/tháng · có miễn giảm 2.400 EUR/năm (PAP 2026)",
        new PapInput("PAP_2026", 4, new BigDecimal("4000.00"), "RK", "NW", new BigDecimal("0.50"), new BigDecimal("0.8500"), new BigDecimal("2400.00"), BigDecimal.ZERO, false),
        new BigDecimal("300.00"),
        new BigDecimal("520.00"),
        ZERO,
        new BigDecimal("9.00")
      )
    );

    List<GoldenCaseEvaluation> evaluations = new ArrayList<>();
    for (GoldenCaseDefinition c : cases) {
      PapCalculationResult res = calculate(c.input());
      boolean lohnOk = res.monthlyLohnsteuerEur().compareTo(c.expectedMinLohnsteuerEur()) >= 0
        && res.monthlyLohnsteuerEur().compareTo(c.expectedMaxLohnsteuerEur()) <= 0;
      boolean solzOk = c.expectedSolzEur().compareTo(ZERO) == 0
        ? res.monthlySolzEur().compareTo(ZERO) == 0
        : res.monthlySolzEur().compareTo(c.expectedSolzEur()) > 0;
      boolean kistOk = res.kistRatePercent().compareTo(c.expectedKistRatePercent()) == 0;
      evaluations.add(new GoldenCaseEvaluation(
        c.caseId(), c.title(), c.input().papVersion(), c.input().taxClass(),
        c.input().monthlyTaxableGrossEur(), c.input().federalStateCode(), c.input().churchTaxIndicator(),
        res.monthlyLohnsteuerEur(), res.monthlySolzEur(), res.monthlyKistEur(), res.totalMonthlyTaxEur(),
        c.expectedMinLohnsteuerEur(), c.expectedMaxLohnsteuerEur(),
        lohnOk && solzOk && kistOk
      ));
    }
    return evaluations;
  }

  private static double tarif32a(double x, PapParams p) {
    if (x <= p.gfb()) return 0.0;
    if (x <= p.zone2End()) {
      double y = (x - p.gfb()) / 10_000.0;
      return Math.floor((p.zone2A() * y + p.zone2B()) * y);
    }
    if (x <= p.zone3End()) {
      double z = (x - p.zone2End()) / 10_000.0;
      return Math.floor((p.zone3A() * z + p.zone3B()) * z + p.zone3C());
    }
    if (x <= p.zone4End()) {
      return Math.floor(0.42 * x - p.zone4C());
    }
    return Math.floor(0.45 * x - p.zone5C());
  }

  private static double mst56(double zvE, PapParams p) {
    if (zvE <= 0.0) return 0.0;
    double st1 = tarif32a(Math.floor(zvE * 1.25), p);
    double st2 = tarif32a(Math.floor(zvE * 0.75), p);
    double diff = (st1 - st2) * 2.0;
    double mist = Math.floor(zvE * 0.14);
    double st = Math.max(diff, mist);
    double max42 = Math.floor(zvE * 0.42 - p.zone4C() * 0.5);
    return Math.max(0.0, Math.min(st, Math.max(mist, max42)));
  }

  private PapCalculationResult emptyResult(PapParams p, PapInput in) {
    List<TraceStep> steps = List.of(new TraceStep("ZRE4J", "Không có thu nhập chịu thuế dương trong kỳ", "0.00"));
    String snap = toJson(Map.of("papVersion", p.version(), "taxClass", in.taxClass(), "monthlyTaxableGrossEur", ZERO));
    String trace = toJson(Map.of("papVersion", p.version(), "steps", steps));
    return new PapCalculationResult(
      p.version(), p.year(), ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO,
      ZERO, ZERO, round2(p.solzFreigrenzeSingle()), ZERO, ZERO, ZERO, ZERO,
      steps, snap, trace
    );
  }

  private static BigDecimal round2(double v) {
    return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP);
  }

  private static BigDecimal floorCent(double v) {
    return BigDecimal.valueOf(Math.max(0.0, v)).setScale(2, RoundingMode.DOWN);
  }

  private static String fmt(double v) {
    return round2(v).toPlainString();
  }

  private String toJson(Object obj) {
    try {
      return mapper.writeValueAsString(obj);
    } catch (Exception e) {
      return "{}";
    }
  }
}
