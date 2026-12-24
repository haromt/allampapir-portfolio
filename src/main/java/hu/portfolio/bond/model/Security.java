package hu.portfolio.bond.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record Security(
    String isin,
    String name,
    String bondType,           // PMAP, BMAP, FIXMAP, MAPP, DKJ
    String currency,
    BigDecimal faceValue,
    LocalDate issueDate,
    LocalDate maturityDate,
    BigDecimal redemptionFeePct,
    String dayCountConv        // ACT/365 or ACT/ACT
) {}
