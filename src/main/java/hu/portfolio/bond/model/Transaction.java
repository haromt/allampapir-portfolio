package hu.portfolio.bond.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record Transaction(
    Long id,
    String isin,
    LocalDate txDate,
    String txType,             // BUY, SELL, COUPON, MATURITY
    BigDecimal quantity,
    BigDecimal cleanPricePct,
    BigDecimal accruedInterest,
    BigDecimal totalAmount
) {}
