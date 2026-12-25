package hu.portfolio.bond.ui;

import hu.portfolio.bond.dto.PositionSummaryDto;
import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.service.BondSwitchCalculator;
import hu.portfolio.bond.service.CouponPeriodResolver;

import javax.swing.*;
import java.awt.*;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class BondSwitchCalculatorPanel extends JPanel {
    private final JComboBox<HeldOption> sourceSelector = new JComboBox<>();
    private final JComboBox<Security> targetSelector = new JComboBox<>();
    private final JComboBox<Integer> horizonSelector = new JComboBox<>(new Integer[]{1, 2, 3, 5, 10});
    private final JTextField sourceRateField = new JTextField("5,00", 8);
    private final JTextField targetRateField = new JTextField("6,00", 8);
    private final JTextField redemptionFeeField = new JTextField("1,00", 8);
    private final JTextField targetPriceField = new JTextField("100,00", 8);
    private final JLabel redemptionCostLabel = new JLabel("Visszaváltás költsége: -");
    private final JLabel purchaseBudgetLabel = new JLabel("Új papírra fordítható összeg: -");
    private final JLabel targetFaceLabel = new JLabel("Megvásárolható névérték: -");
    private final JLabel breakEvenLabel = new JLabel("Megtérülési pont: -");
    private final JLabel horizonLabel = new JLabel("Összehasonlítás: -");
    private final JLabel averageRateLabel = new JLabel("Mai súlyozott átlagkamat: -");
    private final JLabel statusLabel = new JLabel("Válassz egy meglévő és egy célpapírt.");
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern(
            "yyyy. MMM d.", Locale.forLanguageTag("hu-HU")
    );

    private List<Security> securities = List.of();
    private List<HeldOption> heldOptions = List.of();
    private Map<String, List<CouponPeriod>> periodsByIsin = Map.of();
    private LocalDate asOfDate = LocalDate.now();
    private boolean updatingSelectors;

    public BondSwitchCalculatorPanel() {
        setLayout(new BorderLayout(10, 12));
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        targetSelector.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    JList<?> list, Object value, int index, boolean selected, boolean focus
            ) {
                Component component = super.getListCellRendererComponent(
                        list, value, index, selected, focus
                );
                if (value instanceof Security security) {
                    setText(security.isin() + " — " + security.name()
                            + " (" + security.maturityDate() + ")");
                }
                return component;
            }
        });

        JLabel title = new JLabel("Visszaváltási csere kalkulátor");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 21f));
        title.setForeground(new Color(0x075268));
        JLabel description = new JLabel(
                "A meglévő papír megtartását hasonlítja össze a visszaváltással és új papír vásárlásával."
        );
        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.add(title);
        header.add(Box.createVerticalStrut(6));
        header.add(description);
        header.add(Box.createVerticalStrut(14));

        JPanel inputs = new JPanel(new GridBagLayout());
        inputs.setBorder(BorderFactory.createTitledBorder("Papírok és feltételezések"));
        addInput(inputs, 0, "Meglévő állomány:", sourceSelector);
        addInput(inputs, 1, "Célpapír:", targetSelector);
        addInput(inputs, 2, "Időtáv (év):", horizonSelector);
        addInput(inputs, 3, "Meglévő papír várható kamata (%):", sourceRateField);
        addInput(inputs, 4, "Célpapír várható kamata (%):", targetRateField);
        addInput(inputs, 5, "Visszaváltási díj (%):", redemptionFeeField);
        addInput(inputs, 6, "Célpapír vételi árfolyama (%):", targetPriceField);
        header.add(inputs);
        add(header, BorderLayout.NORTH);

        JPanel results = new JPanel(new GridLayout(0, 1, 4, 8));
        results.setBorder(BorderFactory.createTitledBorder("Becslés"));
        results.add(redemptionCostLabel);
        results.add(purchaseBudgetLabel);
        results.add(targetFaceLabel);
        results.add(breakEvenLabel);
        results.add(horizonLabel);
        results.add(averageRateLabel);
        add(results, BorderLayout.CENTER);

        JButton calculateButton = new JButton("Számítás frissítése");
        calculateButton.addActionListener(event -> calculate());
        statusLabel.setForeground(Color.GRAY);
        JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.add(statusLabel, BorderLayout.CENTER);
        footer.add(calculateButton, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);

        sourceSelector.addActionListener(event -> {
            if (!updatingSelectors) {
                updateTargets(null);
                updateDefaultRates();
                clearResults();
            }
        });
        targetSelector.addActionListener(event -> {
            if (!updatingSelectors) {
                updateTargetRate();
                clearResults();
            }
        });
    }

    public void updateData(
            List<Security> securities,
            List<PositionSummaryDto> positions,
            Map<String, List<CouponPeriod>> periodsByIsin,
            LocalDate asOfDate
    ) {
        String oldSourceIsin = selectedSourceIsin();
        String oldTargetIsin = selectedTargetIsin();
        this.securities = List.copyOf(securities);
        this.periodsByIsin = Map.copyOf(periodsByIsin);
        this.asOfDate = asOfDate;
        Map<String, Security> securitiesByIsin = new HashMap<>();
        securities.forEach(security -> securitiesByIsin.put(security.isin(), security));
        List<HeldOption> options = new ArrayList<>();
        for (PositionSummaryDto position : positions) {
            Security security = securitiesByIsin.get(position.isin());
            if (security != null && position.faceValueHeld().signum() > 0
                    && security.maturityDate().isAfter(asOfDate)
                    && CouponPeriodResolver.couponIntervalMonths(security.bondType()) > 0) {
                options.add(new HeldOption(security, position, this.periodsByIsin.getOrDefault(
                        security.isin(), List.of()
                )));
            }
        }
        options.sort(Comparator.comparing(option -> option.security().name()));
        heldOptions = List.copyOf(options);

        updatingSelectors = true;
        sourceSelector.removeAllItems();
        for (HeldOption option : heldOptions) {
            sourceSelector.addItem(option);
        }
        selectSource(oldSourceIsin);
        updatingSelectors = false;

        updateTargets(oldTargetIsin);
        if (!oldSourceIsin.equals(selectedSourceIsin())) {
            updateDefaultRates();
        } else if (oldTargetIsin == null || !oldTargetIsin.equals(selectedTargetIsin())) {
            updateTargetRate();
        }
        clearResults();
        statusLabel.setText(heldOptions.isEmpty()
                ? "Nincs a kalkulátorral összehasonlítható, kamatfizető állomány."
                : targetSelector.getItemCount() == 0
                        ? "Nincs azonos devizájú, választható célpapír."
                        : "A hiányzó jövőbeli kamatot a megadott éves kamattal becsüli.");
    }

    private void addInput(JPanel panel, int row, String label, JComponent input) {
        GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0;
        labelConstraints.gridy = row;
        labelConstraints.anchor = GridBagConstraints.LINE_START;
        labelConstraints.insets = new Insets(4, 8, 4, 10);
        panel.add(new JLabel(label), labelConstraints);

        GridBagConstraints inputConstraints = new GridBagConstraints();
        inputConstraints.gridx = 1;
        inputConstraints.gridy = row;
        inputConstraints.weightx = 1;
        inputConstraints.fill = GridBagConstraints.HORIZONTAL;
        inputConstraints.insets = new Insets(4, 0, 4, 8);
        panel.add(input, inputConstraints);
    }

    private void selectSource(String isin) {
        if (isin != null) {
            for (int index = 0; index < sourceSelector.getItemCount(); index++) {
                if (sourceSelector.getItemAt(index).security().isin().equals(isin)) {
                    sourceSelector.setSelectedIndex(index);
                    return;
                }
            }
        }
        if (sourceSelector.getItemCount() > 0) {
            sourceSelector.setSelectedIndex(0);
        }
    }

    private void updateTargets(String preferredTargetIsin) {
        HeldOption source = (HeldOption) sourceSelector.getSelectedItem();
        updatingSelectors = true;
        targetSelector.removeAllItems();
        if (source != null) {
            securities.stream()
                    .filter(security -> !security.isin().equals(source.security().isin()))
                    .filter(security -> security.currency().equalsIgnoreCase(source.security().currency()))
                    .filter(security -> security.maturityDate().isAfter(asOfDate))
                    .filter(security -> CouponPeriodResolver.couponIntervalMonths(security.bondType()) > 0)
                    .sorted(Comparator.comparing(Security::maturityDate).thenComparing(Security::name))
                    .forEach(targetSelector::addItem);
        }
        if (preferredTargetIsin != null) {
            for (int index = 0; index < targetSelector.getItemCount(); index++) {
                if (targetSelector.getItemAt(index).isin().equals(preferredTargetIsin)) {
                    targetSelector.setSelectedIndex(index);
                    break;
                }
            }
        }
        if (targetSelector.getSelectedIndex() < 0 && targetSelector.getItemCount() > 0) {
            targetSelector.setSelectedIndex(0);
        }
        updatingSelectors = false;
        if (targetSelector.getItemCount() == 0) {
            targetRateField.setText("0,00");
            statusLabel.setText("Nincs azonos devizájú, választható célpapír.");
        }
    }

    private void updateDefaultRates() {
        HeldOption source = (HeldOption) sourceSelector.getSelectedItem();
        if (source == null) {
            return;
        }
        sourceRateField.setText(formatRate(source.position().currentAnnualRatePct()));
        redemptionFeeField.setText(formatRate(defaultRedemptionFeePct(source)));
        updateTargetRate();
    }

    private void updateTargetRate() {
        Security target = (Security) targetSelector.getSelectedItem();
        if (target == null) {
            return;
        }
        targetRateField.setText(formatRate(currentRatePct(target)));
    }

    private void calculate() {
        try {
            HeldOption source = (HeldOption) sourceSelector.getSelectedItem();
            Security target = (Security) targetSelector.getSelectedItem();
            if (source == null || target == null) {
                throw new IllegalArgumentException("Válassz meglévő és célpapírt.");
            }
            BigDecimal sourceRate = parseDecimal(sourceRateField.getText());
            BigDecimal targetRate = parseDecimal(targetRateField.getText());
            BigDecimal redemptionFee = parseDecimal(redemptionFeeField.getText());
            BigDecimal purchasePrice = parseDecimal(targetPriceField.getText());
            List<BondSwitchCalculator.PortfolioHolding> portfolio = heldOptions.stream()
                    .map(option -> new BondSwitchCalculator.PortfolioHolding(
                            option.security(),
                            option.position().faceValueHeld(),
                            option.position().currentAnnualRatePct()
                    ))
                    .toList();
            BondSwitchCalculator.HeldPosition heldPosition = new BondSwitchCalculator.HeldPosition(
                    source.security(),
                    source.position().faceValueHeld(),
                    source.position().grossValue(),
                    source.position().currentAnnualRatePct(),
                    source.periods()
            );
            BondSwitchCalculator.Result result = BondSwitchCalculator.calculate(
                    heldPosition,
                    redemptionFee,
                    portfolio,
                    target,
                    periodsByIsin.getOrDefault(target.isin(), List.of()),
                    sourceRate,
                    targetRate,
                    currentRatePct(target),
                    purchasePrice,
                    asOfDate,
                    (Integer) horizonSelector.getSelectedItem()
            );
            String currency = source.security().currency();
            redemptionCostLabel.setText("Becsült visszaváltási költség: "
                    + formatAmount(result.redemptionCost(), currency));
            purchaseBudgetLabel.setText("Új papírra fordítható összeg: "
                    + formatAmount(result.purchaseBudget(), currency));
            targetFaceLabel.setText("Megvásárolható névérték: "
                    + formatAmount(result.targetFaceValue(), currency));
            breakEvenLabel.setText(result.breakEvenDate() == null
                    ? "Megtérülési pont: a megadott időtávon belül nem éri el."
                    : "Becsült megtérülési pont: " + dateFormat.format(result.breakEvenDate()));
            horizonLabel.setText("Érték " + result.horizonDate().getYear() + "-ig — megtartás: "
                    + formatAmount(result.keepValueAtHorizon(), currency) + ", csere: "
                    + formatAmount(result.switchValueAtHorizon(), currency) + ", eltérés: "
                    + formatAmount(result.differenceAtHorizon(), currency));
            averageRateLabel.setText("Mai súlyozott átlagkamat: "
                    + formatRate(result.weightedAverageBeforePct()) + "% → "
                    + formatRate(result.weightedAverageAfterPct()) + "%");
            statusLabel.setText("A díj felülírható. A kuponok és lejáró tőke készpénzben maradnak; "
                    + "a hiányzó jövőbeli kamat állandó.");
        } catch (NumberFormatException ex) {
            statusLabel.setText("A kamatokat és a vételi árfolyamot számmal add meg.");
        } catch (IllegalArgumentException ex) {
            statusLabel.setText(ex.getMessage());
        }
    }

    private void clearResults() {
        redemptionCostLabel.setText("Becsült visszaváltási költség: -");
        purchaseBudgetLabel.setText("Új papírra fordítható összeg: -");
        targetFaceLabel.setText("Megvásárolható névérték: -");
        breakEvenLabel.setText("Megtérülési pont: -");
        horizonLabel.setText("Összehasonlítás: -");
        averageRateLabel.setText("Mai súlyozott átlagkamat: -");
    }

    private String selectedSourceIsin() {
        HeldOption source = (HeldOption) sourceSelector.getSelectedItem();
        return source == null ? "" : source.security().isin();
    }

    private String selectedTargetIsin() {
        Security target = (Security) targetSelector.getSelectedItem();
        return target == null ? null : target.isin();
    }

    private String formatAmount(BigDecimal amount, String currency) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
        if ("EUR".equalsIgnoreCase(currency)) {
            format.setMinimumFractionDigits(2);
            format.setMaximumFractionDigits(2);
        } else {
            format.setMaximumFractionDigits(0);
        }
        return format.format(amount) + " " + currency;
    }

    private BigDecimal currentRatePct(Security security) {
        return CouponPeriodResolver.resolveCurrentPeriod(
                        security, periodsByIsin.getOrDefault(security.isin(), List.of()), null, asOfDate
                )
                .map(period -> period.annualRate().multiply(new BigDecimal("100")))
                .orElse(BigDecimal.ZERO);
    }

    private BigDecimal defaultRedemptionFeePct(HeldOption source) {
        BigDecimal fee = source.position().grossValue().subtract(source.position().netExitValue());
        if (fee.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return fee.multiply(new BigDecimal("100"))
                .divide(source.position().faceValueHeld(), 2, java.math.RoundingMode.HALF_UP);
    }

    private String formatRate(BigDecimal rate) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
        format.setMinimumFractionDigits(2);
        format.setMaximumFractionDigits(2);
        return format.format(rate);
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

    private record HeldOption(
            Security security,
            PositionSummaryDto position,
            List<CouponPeriod> periods
    ) {
        private HeldOption {
            periods = List.copyOf(periods);
        }

        @Override
        public String toString() {
            return security.isin() + " — " + security.name() + " ("
                    + position.faceValueHeld().toPlainString() + " " + security.currency() + ")";
        }
    }
}
