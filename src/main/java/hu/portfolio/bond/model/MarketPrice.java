package hu.portfolio.bond.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record MarketPrice(
        String isin,
        LocalDate priceDate,
        BigDecimal valuationPricePct
) {}
