package hu.portfolio.bond.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record PositionSummaryDto(
    String isin,
    String name,
    String bondType,
    String currency, 
    LocalDate maturityDate,
    BigDecimal faceValueHeld,
    BigDecimal accruedInterest,
    BigDecimal grossValue,
    BigDecimal redemptionFee,
    BigDecimal netExitValue,
    BigDecimal currentAnnualRatePct
) {}