package hu.portfolio.bond.service;

import org.junit.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class ReinvestmentScenarioCalculatorTest {
    @Test
    public void projectsPlanAndBaselineForEachOfThreeYears() {
        List<ReinvestmentScenarioCalculator.YearProjection> projections =
                ReinvestmentScenarioCalculator.projectThreeYears(
                        new BigDecimal("1000"),
                        LocalDate.of(2027, 6, 24),
                        List.of(new ReinvestmentScenarioCalculator.Allocation(
                                new BigDecimal("100"), new BigDecimal("0.12")
                        )),
                        BigDecimal.ZERO
                );

        assertEquals(3, projections.size());
        assertEquals(new BigDecimal("1126.83"), projections.get(0).planBalance());
        assertEquals(new BigDecimal("1269.73"), projections.get(1).planBalance());
        assertEquals(new BigDecimal("1430.77"), projections.get(2).planBalance());
        assertEquals(new BigDecimal("1000"), projections.get(0).baselineBalance());
    }

    @Test
    public void rejectsAllocationsThatDoNotAddToOneHundredPercent() {
        try {
            ReinvestmentScenarioCalculator.projectThreeYears(
                    new BigDecimal("1000"),
                    LocalDate.of(2027, 6, 24),
                    List.of(
                            new ReinvestmentScenarioCalculator.Allocation(
                                    new BigDecimal("50"), new BigDecimal("0.05")
                            ),
                            new ReinvestmentScenarioCalculator.Allocation(
                                    new BigDecimal("49"), new BigDecimal("0.06")
                            )
                    ),
                    new BigDecimal("0.06")
            );
            fail("Expected invalid allocation ratio to be rejected");
        } catch (IllegalArgumentException expected) {
            assertEquals("A befektetési részek arányának összege pontosan 100% legyen.",
                    expected.getMessage());
        }
    }
}
