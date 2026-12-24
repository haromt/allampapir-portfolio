package hu.portfolio.bond.ui;

import hu.portfolio.bond.service.FutureBalanceCalculator;
import hu.portfolio.bond.service.PortfolioForecastCalculator;
import hu.portfolio.bond.service.ReinvestmentScenarioCalculator;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ReinvestmentPlannerPanel extends JPanel {
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
    private static final String[] ALLOCATION_NAMES = {"Rövid", "Fix", "Változó"};

    private final NumberFormat amountFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
    private final NumberFormat eurAmountFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
    private final NumberFormat inputRateFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
    private final NumberFormat percentFormat = NumberFormat.getPercentInstance(Locale.forLanguageTag("hu-HU"));
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern(
            "yyyy. MMM d.", Locale.forLanguageTag("hu-HU")
    );
    private final JComboBox<MaturityOption> maturitySelector = new JComboBox<>();
    private final JTextField amountField = new JTextField(14);
    private final JTextField dateField = new JTextField(11);
    private final JLabel currencyLabel = new JLabel("HUF");
    private final JSlider shortAllocationSlider = new JSlider(0, 100, 34);
    private final JSlider fixedAllocationSlider = new JSlider(0, 100, 33);
    private final JLabel[] allocationValueLabels = {new JLabel(), new JLabel(), new JLabel()};
    private final JTextField[] rateFields = new JTextField[3];
    private final JLabel baselineLabel = new JLabel(" ");
    private final JLabel statusLabel = new JLabel("Válassz egy lejáró tőkeösszeget, vagy adj meg saját összeget.");
    private final DefaultTableModel resultModel = new DefaultTableModel(new String[]{
            "Időtáv", "Terv egyenlege", "Terv hozama", "Portfólió-átlag alap", "Eltérés"
    }, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };

    private BigDecimal hufBaselineRate = BigDecimal.ZERO;
    private BigDecimal eurBaselineRate = BigDecimal.ZERO;
    private LocalDate asOfDate = LocalDate.now();
    private boolean updatingMaturities;
    private boolean updatingAllocations;

    public ReinvestmentPlannerPanel() {
        amountFormat.setMaximumFractionDigits(2);
        eurAmountFormat.setMinimumFractionDigits(2);
        eurAmountFormat.setMaximumFractionDigits(2);
        inputRateFormat.setMinimumFractionDigits(2);
        inputRateFormat.setMaximumFractionDigits(2);
        percentFormat.setMaximumFractionDigits(2);

        setLayout(new BorderLayout(10, 12));
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        JLabel title = new JLabel("Újrabefektetési terv");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 21f));
        title.setForeground(new Color(0x075268));

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(title);
        top.add(Box.createVerticalStrut(12));
        top.add(createSourcePanel());
        top.add(Box.createVerticalStrut(8));
        top.add(createAllocationPanel());
        top.add(Box.createVerticalStrut(8));
        top.add(baselineLabel);
        add(top, BorderLayout.NORTH);

        JTable results = new JTable(resultModel);
        results.setRowHeight(28);
        results.getTableHeader().setReorderingAllowed(false);
        add(new JScrollPane(results), BorderLayout.CENTER);

        JButton calculateButton = new JButton("Terv kiszámítása");
        calculateButton.addActionListener(event -> calculateScenario());
        JPanel footer = new JPanel(new BorderLayout(8, 0));
        statusLabel.setForeground(Color.GRAY);
        footer.add(statusLabel, BorderLayout.CENTER);
        footer.add(calculateButton, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);

        maturitySelector.addActionListener(event -> {
            if (!updatingMaturities) {
                loadSelectedMaturity();
            }
        });
    }

    public void updateForecast(
            PortfolioForecastCalculator.Projection forecast,
            LocalDate asOfDate
    ) {
        this.asOfDate = asOfDate;
        hufBaselineRate = forecast.hufReinvestmentRate();
        eurBaselineRate = forecast.eurReinvestmentRate();
        baselineLabel.setText("Összehasonlítás: a teljes összeg a jelenlegi devizánkénti portfólió-átlagkamattal "
                + "újrabefektetve (" + percentFormat.format(hufBaselineRate) + " HUF / "
                + percentFormat.format(eurBaselineRate) + " EUR).");

        Map<String, MaturityOption> optionsByKey = new LinkedHashMap<>();
        for (FutureBalanceCalculator.CashFlow cashFlow : forecast.cashFlows()) {
            if (!cashFlow.paymentDate().isAfter(asOfDate) || cashFlow.principalAmount().signum() <= 0) {
                continue;
            }
            String currency = cashFlow.currency().toUpperCase(Locale.ROOT);
            String key = cashFlow.paymentDate() + "|" + currency;
            MaturityOption previous = optionsByKey.get(key);
            BigDecimal amount = cashFlow.principalAmount()
                    .add(previous == null ? BigDecimal.ZERO : previous.amount());
            optionsByKey.put(key, new MaturityOption(cashFlow.paymentDate(), currency, amount, false));
        }
        List<MaturityOption> options = new ArrayList<>(optionsByKey.values());
        options.sort(Comparator.comparing(MaturityOption::date)
                .thenComparing(MaturityOption::currency));

        updatingMaturities = true;
        maturitySelector.removeAllItems();
        if (options.isEmpty()) {
            maturitySelector.addItem(new MaturityOption(asOfDate, "HUF", BigDecimal.ZERO, true));
        } else {
            for (MaturityOption option : options) {
                maturitySelector.addItem(option);
            }
        }
        maturitySelector.setSelectedIndex(0);
        updatingMaturities = false;
        loadSelectedMaturity();
        if (options.isEmpty()) {
            statusLabel.setText("A következő három évben nem találtam lejáró tőkét; kézzel is megadhatsz összeget.");
        }
    }

    private JPanel createSourcePanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 5));
        panel.setBorder(BorderFactory.createTitledBorder("Lejáró tőke"));
        maturitySelector.setPreferredSize(new Dimension(330, maturitySelector.getPreferredSize().height));
        panel.add(new JLabel("Portfólió-esemény:"));
        panel.add(maturitySelector);
        panel.add(new JLabel("Dátum:"));
        panel.add(dateField);
        panel.add(new JLabel("Összeg:"));
        panel.add(amountField);
        panel.add(currencyLabel);
        return panel;
    }

    private JPanel createAllocationPanel() {
        JPanel panel = new JPanel(new GridLayout(4, 3, 8, 5));
        panel.setBorder(BorderFactory.createTitledBorder("Megosztás és becsült éves kamat"));
        panel.add(new JLabel("Rész"));
        panel.add(new JLabel("Arány (%)"));
        panel.add(new JLabel("Éves kamat (%)"));

        shortAllocationSlider.setPaintTicks(true);
        shortAllocationSlider.setMajorTickSpacing(20);
        fixedAllocationSlider.setPaintTicks(true);
        fixedAllocationSlider.setMajorTickSpacing(20);
        shortAllocationSlider.addChangeListener(event -> updateAllocationRemainder(0));
        fixedAllocationSlider.addChangeListener(event -> updateAllocationRemainder(1));

        for (int i = 0; i < ALLOCATION_NAMES.length; i++) {
            panel.add(new JLabel(ALLOCATION_NAMES[i] + (i == 2 ? " (maradék)" : "")));
            if (i == 0) {
                panel.add(createAllocationControl(shortAllocationSlider, allocationValueLabels[i]));
            } else if (i == 1) {
                panel.add(createAllocationControl(fixedAllocationSlider, allocationValueLabels[i]));
            } else {
                panel.add(allocationValueLabels[i]);
            }
            rateFields[i] = new JTextField(8);
            panel.add(rateFields[i]);
        }
        updateAllocationRemainder(0);
        return panel;
    }

    private JPanel createAllocationControl(JSlider slider, JLabel valueLabel) {
        JPanel control = new JPanel(new BorderLayout(6, 0));
        control.add(slider, BorderLayout.CENTER);
        control.add(valueLabel, BorderLayout.EAST);
        return control;
    }

    private void updateAllocationRemainder(int changedSlider) {
        if (updatingAllocations) {
            return;
        }
        updatingAllocations = true;
        int shortPercentage = shortAllocationSlider.getValue();
        int fixedPercentage = fixedAllocationSlider.getValue();
        if (shortPercentage + fixedPercentage > 100) {
            if (changedSlider == 0) {
                fixedAllocationSlider.setValue(100 - shortPercentage);
            } else {
                shortAllocationSlider.setValue(100 - fixedPercentage);
            }
        }
        shortPercentage = shortAllocationSlider.getValue();
        fixedPercentage = fixedAllocationSlider.getValue();
        allocationValueLabels[0].setText(shortPercentage + "%");
        allocationValueLabels[1].setText(fixedPercentage + "%");
        allocationValueLabels[2].setText((100 - shortPercentage - fixedPercentage) + "%");
        updatingAllocations = false;
    }

    private void loadSelectedMaturity() {
        MaturityOption option = (MaturityOption) maturitySelector.getSelectedItem();
        if (option == null) {
            return;
        }
        dateField.setText(option.date().toString());
        amountField.setText(formatNumber(option.amount(), option.currency()));
        currencyLabel.setText(option.currency());
        BigDecimal baselineRate = "EUR".equals(option.currency()) ? eurBaselineRate : hufBaselineRate;
        String rate = inputRateFormat.format(baselineRate.multiply(ONE_HUNDRED));
        for (JTextField rateField : rateFields) {
            rateField.setText(rate);
        }
        if (option.amount().signum() > 0) {
            calculateScenario();
        }
    }

    private void calculateScenario() {
        resultModel.setRowCount(0);
        try {
            BigDecimal startingAmount = parseAmount(amountField.getText());
            if (startingAmount.signum() <= 0) {
                statusLabel.setText("Az összegnek nullánál nagyobbnak kell lennie.");
                return;
            }

            LocalDate investmentDate = LocalDate.parse(dateField.getText().trim());
            if (investmentDate.isBefore(asOfDate)) {
                statusLabel.setText("A befektetés dátuma nem lehet korábbi a mai napnál.");
                return;
            }

            BigDecimal[] allocations = {
                    BigDecimal.valueOf(shortAllocationSlider.getValue()),
                    BigDecimal.valueOf(fixedAllocationSlider.getValue()),
                    BigDecimal.valueOf(100 - shortAllocationSlider.getValue() - fixedAllocationSlider.getValue())
            };
            BigDecimal[] rates = new BigDecimal[3];
            for (int i = 0; i < allocations.length; i++) {
                rates[i] = parseDecimal(rateFields[i].getText());
                if (rates[i].signum() < 0) {
                    statusLabel.setText("A kamatok nem lehetnek negatívak.");
                    return;
                }
            }

            BigDecimal baselineRate = "EUR".equals(currencyLabel.getText())
                    ? eurBaselineRate
                    : hufBaselineRate;
            List<ReinvestmentScenarioCalculator.Allocation> scenario = new ArrayList<>();
            for (int part = 0; part < allocations.length; part++) {
                scenario.add(new ReinvestmentScenarioCalculator.Allocation(
                        allocations[part],
                        rates[part].divide(ONE_HUNDRED, 12, RoundingMode.HALF_UP)
                ));
            }
            List<ReinvestmentScenarioCalculator.YearProjection> projections =
                    ReinvestmentScenarioCalculator.projectThreeYears(
                            startingAmount, investmentDate, scenario, baselineRate
                    );
            for (ReinvestmentScenarioCalculator.YearProjection projection : projections) {
                resultModel.addRow(new Object[]{
                        projection.year() + ". év (" + dateFormat.format(projection.projectionDate()) + ")",
                        formatAmount(projection.planBalance()),
                        formatAmount(projection.planReturn()),
                        formatAmount(projection.baselineBalance()),
                        formatAmount(projection.difference())
                });
            }

            statusLabel.setText("Becslés a megadott kamatokkal; a rövid és változó rész jövőbeli kamata is állandónak számít.");
        } catch (NumberFormatException ex) {
            statusLabel.setText("Ellenőrizd az összeget, az arányokat és a kamatokat; tizedesvessző vagy pont is használható.");
        } catch (DateTimeParseException ex) {
            statusLabel.setText("A befektetés dátumát ÉÉÉÉ-HH-NN formátumban add meg.");
        } catch (IllegalArgumentException ex) {
            statusLabel.setText(ex.getMessage());
        }
    }

    private BigDecimal parseAmount(String input) {
        String cleaned = input.replace("Ft", "").replace("EUR", "").trim();
        return parseDecimal(cleaned);
    }

    private BigDecimal parseDecimal(String input) {
        String cleaned = input.replace("\u00A0", "").replace("\u202F", "")
                .replace(" ", "").trim();
        int comma = cleaned.lastIndexOf(',');
        int period = cleaned.lastIndexOf('.');
        if (comma >= 0 && period >= 0) {
            if (comma > period) {
                cleaned = cleaned.replace(".", "").replace(',', '.');
            } else {
                cleaned = cleaned.replace(",", "");
            }
        } else if (comma >= 0) {
            cleaned = cleaned.replace(',', '.');
        }
        return new BigDecimal(cleaned);
    }

    private String formatAmount(BigDecimal amount) {
        NumberFormat formatter = "EUR".equals(currencyLabel.getText()) ? eurAmountFormat : amountFormat;
        return formatter.format(amount) + " " + currencyLabel.getText();
    }

    private String formatNumber(BigDecimal amount, String currency) {
        NumberFormat formatter = "EUR".equals(currency) ? eurAmountFormat : amountFormat;
        return formatter.format(amount);
    }

    private record MaturityOption(LocalDate date, String currency, BigDecimal amount, boolean placeholder) {
        @Override
        public String toString() {
            if (placeholder) {
                return "Kézi összeg megadása";
            }
            NumberFormat formatter = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
            if ("EUR".equals(currency)) {
                formatter.setMinimumFractionDigits(2);
                formatter.setMaximumFractionDigits(2);
            } else {
                formatter.setMaximumFractionDigits(0);
            }
            return date + " — " + formatter.format(amount) + " " + currency;
        }
    }
}
