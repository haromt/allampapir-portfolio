package hu.portfolio.bond.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CouponPeriod(
    Long id,
    String isin,
    LocalDate startDate,
    LocalDate endDate,
    BigDecimal annualRate
) {}
