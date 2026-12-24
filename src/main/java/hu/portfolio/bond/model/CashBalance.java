package hu.portfolio.bond.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CashBalance(String currency, BigDecimal amount, LocalDate asOfDate) {}
