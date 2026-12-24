package hu.portfolio.bond.ui;

import hu.portfolio.bond.model.CashBalance;
import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.MarketPrice;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;
import hu.portfolio.bond.service.FutureBalanceCalculator;
import hu.portfolio.bond.service.PortfolioForecastCalculator;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class CashFlowCalendarPanel extends JPanel {
    private final NumberFormat hufFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
    private final NumberFormat eurFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
    private final NumberFormat percentFormat = NumberFormat.getPercentInstance(Locale.forLanguageTag("hu-HU"));
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern(
            "yyyy. MMM d.", Locale.forLanguageTag("hu-HU")
    );
    private final JLabel assumptionsLabel = new JLabel("Töltsd be a portfólió adatait.");
    private final JLabel totalsLabel = new JLabel(" ");
    private final JTabbedPane yearTabs = new JTabbedPane();
    private final List<YearView> yearViews = new ArrayList<>();

    public CashFlowCalendarPanel() {
        hufFormat.setMaximumFractionDigits(0);
        eurFormat.setMaximumFractionDigits(2);
        eurFormat.setMinimumFractionDigits(2);
        percentFormat.setMaximumFractionDigits(2);

        setLayout(new BorderLayout(8, 12));
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        JLabel title = new JLabel("Kamat- és lejárati naptár");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 21f));
        title.setForeground(new Color(0x075268));
        assumptionsLabel.setForeground(Color.GRAY);
        totalsLabel.setFont(totalsLabel.getFont().deriveFont(Font.BOLD));

        JPanel header = new JPanel(new BorderLayout(4, 6));
        JPanel labels = new JPanel();
        labels.setLayout(new BoxLayout(labels, BoxLayout.Y_AXIS));
        labels.add(title);
        labels.add(Box.createVerticalStrut(8));
        labels.add(assumptionsLabel);
        header.add(labels, BorderLayout.NORTH);
        header.add(totalsLabel, BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);

        for (int year = 1; year <= 3; year++) {
            YearView yearView = new YearView();
            yearViews.add(yearView);
            yearTabs.addTab(year + ". év", yearView.panel);
        }
        add(yearTabs, BorderLayout.CENTER);
    }

    public void updateForecast(
            List<Security> securities,
            List<Transaction> transactions,
            Map<String, List<CouponPeriod>> periodsByIsin,
            Map<String, MarketPrice> marketPricesByIsin,
            List<CashBalance> cashBalances,
            LocalDate asOfDate
    ) {
        for (YearView yearView : yearViews) {
            yearView.clear();
        }

        MonthFlows totalFlows = new MonthFlows();
        MonthFlows[] yearlyFlows = {new MonthFlows(), new MonthFlows(), new MonthFlows()};
        BigDecimal[] finalCashHuf = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        BigDecimal[] finalCashEur = {BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        BigDecimal hufRate = BigDecimal.ZERO;
        BigDecimal eurRate = BigDecimal.ZERO;
        LocalDate previousDate = asOfDate;

        for (int month = 1; month <= 36; month++) {
            int yearIndex = (month - 1) / 12;
            LocalDate forecastDate = asOfDate.plusMonths(month);
            PortfolioForecastCalculator.Projection projection = PortfolioForecastCalculator.project(
                    securities, transactions, periodsByIsin, marketPricesByIsin,
                    cashBalances, asOfDate, forecastDate
            );
            hufRate = projection.hufReinvestmentRate();
            eurRate = projection.eurReinvestmentRate();
            MonthFlows flows = new MonthFlows();
            for (FutureBalanceCalculator.CashFlow cashFlow : projection.cashFlows()) {
                if (!cashFlow.paymentDate().isAfter(previousDate)
                        || cashFlow.paymentDate().isAfter(forecastDate)) {
                    continue;
                }
                flows.add(cashFlow);
            }

            yearlyFlows[yearIndex].add(flows);
            totalFlows.add(flows);
            finalCashHuf[yearIndex] = projection.cashHuf();
            finalCashEur[yearIndex] = projection.cashEur();
            yearViews.get(yearIndex).addMonth(forecastDate, flows, projection);
            previousDate = forecastDate;
        }

        for (int year = 0; year < 3; year++) {
            LocalDate periodStart = asOfDate.plusMonths(year * 12L);
            LocalDate periodEnd = asOfDate.plusMonths((year + 1L) * 12L);
            yearTabs.setTitleAt(year,
                    (year + 1) + ". év (" + periodStart.getYear() + "–" + periodEnd.getYear() + ")");
            yearViews.get(year).setSummary(
                    periodStart,
                    periodEnd,
                    yearlyFlows[year],
                    finalCashHuf[year],
                    finalCashEur[year]
            );
        }

        assumptionsLabel.setText("Becsült újrabefektetési éves kamat: HUF "
                + percentFormat.format(hufRate) + " | EUR " + percentFormat.format(eurRate)
                + ". Három év, évenként külön fülön; havonta gördülő időszakokkal.");
        totalsLabel.setText("<html>3 év összesen — HUF: kupon "
                + hufFormat.format(totalFlows.couponHuf) + " Ft, lejáró tőke "
                + hufFormat.format(totalFlows.principalHuf) + " Ft, záró egyenleg "
                + hufFormat.format(finalCashHuf[2]) + " Ft.<br>EUR: kupon "
                + eurFormat.format(totalFlows.couponEur) + " EUR, lejáró tőke "
                + eurFormat.format(totalFlows.principalEur) + " EUR, záró egyenleg "
                + eurFormat.format(finalCashEur[2]) + " EUR.</html>");
        assumptionsLabel.setToolTipText("A kamat devizánkénti, névértékkel súlyozott aktuális átlagkamat; "
                + "havi tőkésítést feltételez. A becsült egyenleg a beérkezett kuponokat és lejáró tőkét "
                + "is újrabefekteti.");
    }

    private static DefaultTableModel createTableModel() {
        return new DefaultTableModel(new String[]{
                "Időszak vége", "Kupon", "Lejáró tőke", "Becsült egyenleg"
        }, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
    }

    private JTable createTable(DefaultTableModel model) {
        JTable table = new JTable(model);
        table.setFillsViewportHeight(true);
        table.setRowHeight(26);
        table.getTableHeader().setReorderingAllowed(false);
        return table;
    }

    private JPanel createCurrencyTable(String currency, JTable table) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createTitledBorder(currency + " pénzáram"));
        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        return panel;
    }

    private String formatHuf(BigDecimal amount) {
        return hufFormat.format(amount) + " Ft";
    }

    private String formatEur(BigDecimal amount) {
        return eurFormat.format(amount) + " EUR";
    }

    private final class YearView {
        private final DefaultTableModel hufTableModel = createTableModel();
        private final DefaultTableModel eurTableModel = createTableModel();
        private final JLabel dateRangeLabel = new JLabel();
        private final JLabel yearlyTotalsLabel = new JLabel(" ");
        private final JPanel panel = createPanel();

        private JPanel createPanel() {
            JPanel panel = new JPanel(new BorderLayout(8, 10));
            JPanel header = new JPanel(new BorderLayout(4, 6));
            JPanel labels = new JPanel();
            labels.setLayout(new BoxLayout(labels, BoxLayout.Y_AXIS));
            labels.add(dateRangeLabel);
            labels.add(Box.createVerticalStrut(4));
            labels.add(yearlyTotalsLabel);
            header.add(labels, BorderLayout.NORTH);
            panel.add(header, BorderLayout.NORTH);

            JPanel currencyTables = new JPanel(new GridLayout(1, 2, 14, 0));
            currencyTables.add(createCurrencyTable("HUF", createTable(hufTableModel)));
            currencyTables.add(createCurrencyTable("EUR", createTable(eurTableModel)));
            panel.add(currencyTables, BorderLayout.CENTER);
            return panel;
        }

        private void clear() {
            hufTableModel.setRowCount(0);
            eurTableModel.setRowCount(0);
        }

        private void addMonth(
                LocalDate forecastDate,
                MonthFlows flows,
                PortfolioForecastCalculator.Projection projection
        ) {
            hufTableModel.addRow(new Object[]{
                    dateFormat.format(forecastDate),
                    formatHuf(flows.couponHuf),
                    formatHuf(flows.principalHuf),
                    formatHuf(projection.cashHuf())
            });
            eurTableModel.addRow(new Object[]{
                    dateFormat.format(forecastDate),
                    formatEur(flows.couponEur),
                    formatEur(flows.principalEur),
                    formatEur(projection.cashEur())
            });
        }

        private void setSummary(
                LocalDate periodStart,
                LocalDate periodEnd,
                MonthFlows flows,
                BigDecimal endCashHuf,
                BigDecimal endCashEur
        ) {
            dateRangeLabel.setText("Időszak: " + dateFormat.format(periodStart)
                    + " – " + dateFormat.format(periodEnd));
            yearlyTotalsLabel.setText("<html>HUF: kupon " + hufFormat.format(flows.couponHuf)
                    + " Ft, lejáró tőke " + hufFormat.format(flows.principalHuf)
                    + " Ft, év végi egyenleg " + hufFormat.format(endCashHuf)
                    + " Ft.<br>EUR: kupon " + eurFormat.format(flows.couponEur)
                    + " EUR, lejáró tőke " + eurFormat.format(flows.principalEur)
                    + " EUR, év végi egyenleg " + eurFormat.format(endCashEur) + " EUR.</html>");
        }
    }

    private static final class MonthFlows {
        private BigDecimal couponHuf = BigDecimal.ZERO;
        private BigDecimal principalHuf = BigDecimal.ZERO;
        private BigDecimal couponEur = BigDecimal.ZERO;
        private BigDecimal principalEur = BigDecimal.ZERO;

        private void add(MonthFlows other) {
            couponHuf = couponHuf.add(other.couponHuf);
            principalHuf = principalHuf.add(other.principalHuf);
            couponEur = couponEur.add(other.couponEur);
            principalEur = principalEur.add(other.principalEur);
        }

        private void add(FutureBalanceCalculator.CashFlow cashFlow) {
            if ("HUF".equalsIgnoreCase(cashFlow.currency())) {
                couponHuf = couponHuf.add(cashFlow.couponAmount());
                principalHuf = principalHuf.add(cashFlow.principalAmount());
            } else if ("EUR".equalsIgnoreCase(cashFlow.currency())) {
                couponEur = couponEur.add(cashFlow.couponAmount());
                principalEur = principalEur.add(cashFlow.principalAmount());
            }
        }
    }
}
