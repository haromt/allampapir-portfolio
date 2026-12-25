package hu.portfolio.bond.ui;

import hu.portfolio.bond.db.DatabaseManager;
import hu.portfolio.bond.dto.PositionSummaryDto;
import hu.portfolio.bond.fetcher.AllampapirPriceFetcher;
import hu.portfolio.bond.fetcher.MnbExchangeRateFetcher;
import hu.portfolio.bond.fetcher.RetailOfferFetcher;
import hu.portfolio.bond.model.CashBalance;
import hu.portfolio.bond.model.CouponPeriod;
import hu.portfolio.bond.model.MarketPrice;
import hu.portfolio.bond.model.Security;
import hu.portfolio.bond.model.Transaction;
import hu.portfolio.bond.service.BondCalculator;
import hu.portfolio.bond.service.CsvImporter;
import hu.portfolio.bond.service.CouponPeriodResolver;
import hu.portfolio.bond.service.MarketPriceImporter;
import hu.portfolio.bond.service.PortfolioForecastCalculator;
import hu.portfolio.bond.service.PortfolioSnapshotImporter;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

public class MainFrame extends JFrame {
    private final DatabaseManager db;
    private final AllampapirPriceFetcher fetcher;
    private final MnbExchangeRateFetcher exchangeRateFetcher;
    private final NumberFormat hufFormat;
    private final NumberFormat eurFormat;
    private final NumberFormat percentFormat;
    private final NumberFormat rateFormat;
    private BigDecimal totalGrossHuf = BigDecimal.ZERO;
    private BigDecimal totalGrossEur = BigDecimal.ZERO;
    private BigDecimal totalNetHuf = BigDecimal.ZERO;
    private BigDecimal totalNetEur = BigDecimal.ZERO;
    private BigDecimal totalAccruedHuf = BigDecimal.ZERO;
    private BigDecimal totalAccruedEur = BigDecimal.ZERO;
    private BigDecimal cashHuf = BigDecimal.ZERO;
    private BigDecimal cashEur = BigDecimal.ZERO;
    private BigDecimal eurHufRate;
    private LocalDate eurHufRateDate;
    private String cashBalanceDates = "";
    private boolean grossValueInHufOnly;
    private boolean netValueInHufOnly;
    private boolean accruedValueInHufOnly;
    private boolean currencyRateLoading;
    private boolean databaseMaintenanceRunning;
    private boolean portfolioSnapshotImportRunning;
    private int backgroundDatabaseJobs;
    private JButton databaseToolsButton;
    private List<Security> forecastSecurities = List.of();
    private List<Transaction> forecastTransactions = List.of();
    private Map<String, List<CouponPeriod>> forecastPeriodsByIsin = Map.of();
    private Map<String, MarketPrice> forecastMarketPricesByIsin = Map.of();
    private List<CashBalance> forecastCashBalances = List.of();

    private final DefaultTableModel hufPortfolioModel;
    private final DefaultTableModel eurPortfolioModel;
    private final DefaultTableModel txModel;
    private final PortfolioCompositionPanel portfolioCompositionPanel;
    private final CashFlowCalendarPanel cashFlowCalendarPanel;
    private final ReinvestmentPlannerPanel reinvestmentPlannerPanel;
    private final BondSwitchCalculatorPanel bondSwitchCalculatorPanel;
    private final PurchasableSecuritiesPanel purchasableSecuritiesPanel;
    private final JTabbedPane portfolioCurrencyTabs;
    private final JSlider forecastSlider = new JSlider(0, 120, 0);
    private final JLabel forecastDateLabel = new JLabel();
    private final JLabel forecastBalanceLabel = new JLabel("Várható számlaegyenleg: -");
    private final JLabel forecastAssumptionsLabel = new JLabel();
    private final JLabel demoDataBanner = new JLabel(
            "DEMOADATOKKAL FUT — saját állományodat az Adatbázis... menüpontból importálhatod."
    );
    private final JLabel totalGrossLabel = new JLabel("Összes bruttó érték: 0 Ft");
    private final JLabel totalNetLabel = new JLabel("Nettó portfólióérték: 0 Ft");
    private final JLabel totalAccruedLabel = new JLabel("Felhalmozott kamat: 0 Ft");
    private final JLabel statusLabel = new JLabel("Kész.");

    public MainFrame() {
        this.db = new DatabaseManager();
        this.fetcher = new AllampapirPriceFetcher();
        this.exchangeRateFetcher = new MnbExchangeRateFetcher();
        this.purchasableSecuritiesPanel = new PurchasableSecuritiesPanel(new RetailOfferFetcher());
        demoDataBanner.setOpaque(true);
        demoDataBanner.setBackground(new Color(0xFFF3CD));
        demoDataBanner.setForeground(new Color(0x664D03));
        demoDataBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(0xFFECB5)),
                BorderFactory.createEmptyBorder(7, 10, 7, 10)
        ));
        demoDataBanner.setVisible(db.isDemoData());
        this.hufFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
        this.hufFormat.setMaximumFractionDigits(0);
        this.eurFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
        this.eurFormat.setMaximumFractionDigits(2);
        this.eurFormat.setMinimumFractionDigits(2);
        this.percentFormat = NumberFormat.getPercentInstance(Locale.forLanguageTag("hu-HU"));
        this.percentFormat.setMaximumFractionDigits(2);
        this.rateFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
        this.rateFormat.setMinimumFractionDigits(2);
        this.rateFormat.setMaximumFractionDigits(2);

        setTitle("Magyar Állampapír Portfóliókövető v1.0");
        setSize(1050, 680);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        JTabbedPane tabs = new JTabbedPane();
        portfolioCompositionPanel = new PortfolioCompositionPanel();
        cashFlowCalendarPanel = new CashFlowCalendarPanel();
        reinvestmentPlannerPanel = new ReinvestmentPlannerPanel();
        bondSwitchCalculatorPanel = new BondSwitchCalculatorPanel();

        JPanel portfolioPanel = new JPanel(new BorderLayout(8, 8));
        portfolioPanel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        
        hufPortfolioModel = createPortfolioTableModel();
        eurPortfolioModel = createPortfolioTableModel();
        JTable hufPortfolioTable = createPortfolioTable(hufPortfolioModel, false);
        JTable eurPortfolioTable = createPortfolioTable(eurPortfolioModel, true);
        portfolioCurrencyTabs = new JTabbedPane();
        portfolioCurrencyTabs.addTab("HUF állomány", new JScrollPane(hufPortfolioTable));
        portfolioCurrencyTabs.addTab("EUR állomány", new JScrollPane(eurPortfolioTable));
        JPanel summaryPanel = new JPanel(new GridLayout(1, 3, 10, 10));
        configureCurrencyToggle(totalGrossLabel, SummaryMetric.GROSS);
        configureCurrencyToggle(totalNetLabel, SummaryMetric.NET);
        configureCurrencyToggle(totalAccruedLabel, SummaryMetric.ACCRUED);
        summaryPanel.add(createCard("Bruttó érték", totalGrossLabel));
        summaryPanel.add(createCard("Nettó portfólióérték", totalNetLabel));
        summaryPanel.add(createCard("Felhalmozott kamat", totalAccruedLabel));
        JPanel summaryAndForecast = new JPanel(new BorderLayout(8, 8));
        summaryAndForecast.add(summaryPanel, BorderLayout.NORTH);
        summaryAndForecast.add(createFutureBalancePanel(), BorderLayout.CENTER);
        portfolioPanel.add(summaryAndForecast, BorderLayout.NORTH);
        portfolioPanel.add(portfolioCurrencyTabs, BorderLayout.CENTER);

        JPanel bottomBar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton refreshBtn = new JButton("Adatok frissítése");
        JButton syncBtn = new JButton("Kamatadatok frissítése (allampapir.hu)");
        JButton addTxBtn = new JButton("+ Új tranzakció");
        JButton addSecBtn = new JButton("+ Új sorozat");
        JButton cashBtn = new JButton("Szabad pénzegyenleg...");
        JButton importMarketPricesBtn = new JButton("WebK árfolyam import...");
        databaseToolsButton = new JButton("Adatbázis...");

        refreshBtn.addActionListener(e -> refreshAll());
        syncBtn.addActionListener(e -> syncPricesAsync());
        addTxBtn.addActionListener(e -> showAddTransactionDialog());
        addSecBtn.addActionListener(e -> showAddSecurityDialog());
        cashBtn.addActionListener(e -> showCashBalanceDialog());
        importMarketPricesBtn.addActionListener(e -> showImportMarketPricesDialog());
        databaseToolsButton.addActionListener(e -> showDatabaseToolsMenu());

        bottomBar.add(refreshBtn);
        bottomBar.add(syncBtn);
        bottomBar.add(addTxBtn);
        bottomBar.add(addSecBtn);
        bottomBar.add(cashBtn);
        bottomBar.add(importMarketPricesBtn);
        bottomBar.add(databaseToolsButton);

        JButton importBtn = new JButton("CSV Import...");
        importBtn.addActionListener(e -> {
            if (databaseMaintenanceRunning) return;
            JFileChooser fc = new JFileChooser();
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                java.io.File selectedFile = fc.getSelectedFile();
                importBtn.setEnabled(false);
                backgroundDatabaseJobs++;
                statusLabel.setText("CSV importálása...");
                new SwingWorker<CsvImporter.ImportResult, Void>() {
                    @Override
                    protected CsvImporter.ImportResult doInBackground() throws Exception {
                        return CsvImporter.importTransactions(selectedFile, db);
                    }

                    @Override
                    protected void done() {
                        backgroundDatabaseJobs--;
                        importBtn.setEnabled(true);
                        try {
                            CsvImporter.ImportResult result = get();
                            statusLabel.setText("Importálva: " + result.imported()
                                    + ", duplikátum kihagyva: " + result.duplicatesSkipped() + ".");
                            refreshAll();
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            statusLabel.setText("A CSV import megszakadt.");
                        } catch (ExecutionException ex) {
                            Throwable cause = ex.getCause();
                            String message = cause == null ? ex.getMessage() : cause.getMessage();
                            statusLabel.setText("CSV import hiba (" + selectedFile.getName()
                                    + ", az adatbázis változatlan): " + message);
                            JOptionPane.showMessageDialog(MainFrame.this, statusLabel.getText(),
                                    "Import hiba", JOptionPane.ERROR_MESSAGE);
                        }
                    }
                }.execute();
            }
        });
        bottomBar.add(importBtn);

        bottomBar.add(Box.createHorizontalStrut(20));
        bottomBar.add(statusLabel);

        portfolioPanel.add(bottomBar, BorderLayout.SOUTH);

        tabs.addTab("Portfólió összegzés", portfolioPanel);
        tabs.addTab("Portfólió összetétele", portfolioCompositionPanel);
        tabs.addTab("Kamat- és lejárati naptár", cashFlowCalendarPanel);
        tabs.addTab("Újrabefektetési terv", reinvestmentPlannerPanel);
        tabs.addTab("Csere-kalkulátor", bondSwitchCalculatorPanel);
        tabs.addTab("Vásárolható állampapírok", purchasableSecuritiesPanel);
        tabs.addChangeListener(e -> {
            if (tabs.getSelectedComponent() == portfolioCompositionPanel) {
                ensureCompositionExchangeRate();
            }
            if (tabs.getSelectedComponent() == purchasableSecuritiesPanel) {
                purchasableSecuritiesPanel.loadIfNeeded();
            }
        });

        // 2. Tranzakciók tab
        txModel = new DefaultTableModel(new String[]{
                "ID", "Dátum", "ISIN", "Típus", "Mennyiség", "Árfolyam %", "Összesen"
        }, 0) {
            @Override
            public boolean isCellEditable(int row, int column) { return false; }
        };
        JTable txTable = new JTable(txModel);
        txTable.setAutoCreateRowSorter(true);
        txTable.setRowHeight(24);
        tabs.addTab("Tranzakciók", new JScrollPane(txTable));

        JPanel content = new JPanel(new BorderLayout(0, 4));
        content.add(demoDataBanner, BorderLayout.NORTH);
        content.add(tabs, BorderLayout.CENTER);
        add(content);
        refreshAll();
        syncPricesAsync(); // Indításkor egyszer automatikusan lefut
    }

    public void showFirstRunInfo() {
        if (!db.wasCreatedOnFirstRun()) {
            return;
        }
        String message = """
                Az első indításhoz valós állampapír-sorozatokkal és kamatadatokkal demo portfólió készült.
                Ezek nem a saját adataid.

                Saját állomány importálása:
                1. Az Adatbázis... menüben mentsd el az Állomány CSV-sablont.
                2. Töltsd ki az ISIN;Névérték oszlopokat minden megtartandó sorozattal.
                3. A még nem ismert sorozatokat előbb add hozzá a + Új sorozat gombbal.
                4. Az Adatbázis... menüben válaszd a Jelenlegi állomány importálása... pontot.

                Az import teljes pillanatkép: a kihagyott sorozatok állománya nullára csökken.
                A szabad pénzegyenleget a Szabad pénzegyenleg... gombbal állíthatod be.
                """;
        JOptionPane.showMessageDialog(this, message, "Demo adatok és importálás", JOptionPane.INFORMATION_MESSAGE);
    }

    private JPanel createCard(String title, JLabel valueLabel) {
        JPanel card = new JPanel(new BorderLayout(5, 5));
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Color.LIGHT_GRAY, 1, true),
                BorderFactory.createEmptyBorder(10, 15, 10, 15)
        ));
        JLabel titleLbl = new JLabel(title);
        titleLbl.setForeground(Color.GRAY);
        card.add(titleLbl, BorderLayout.NORTH);
        card.add(valueLabel, BorderLayout.CENTER);
        return card;
    }

    private DefaultTableModel createPortfolioTableModel() {
        return new DefaultTableModel(new String[]{
                "ISIN / tétel", "Típus", "Lejárat", "Névérték", "Kamat %",
                "Felhalm. kamat", "Bruttó érték", "Visszav. díj", "Nettó érték"
        }, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(int columnIndex) {
                return switch (columnIndex) {
                    case 2 -> LocalDate.class;
                    case 3, 4, 5, 6, 7, 8 -> BigDecimal.class;
                    default -> String.class;
                };
            }
        };
    }

    private JTable createPortfolioTable(DefaultTableModel model, boolean euro) {
        JTable table = new JTable(model);
        table.setRowHeight(26);
        table.setAutoCreateRowSorter(true);
        table.setDefaultRenderer(BigDecimal.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(
                    JTable source,
                    Object value,
                    boolean selected,
                    boolean focused,
                    int row,
                    int column
            ) {
                Component component = super.getTableCellRendererComponent(
                        source, value, selected, focused, row, column
                );
                setHorizontalAlignment(SwingConstants.RIGHT);
                if (value instanceof BigDecimal amount) {
                    int modelColumn = source.convertColumnIndexToModel(column);
                    if (modelColumn == 4) {
                        setText(rateFormat.format(amount) + "%");
                    } else {
                        NumberFormat valueFormat = euro ? eurFormat : hufFormat;
                        setText(valueFormat.format(amount) + (euro ? " EUR" : " Ft"));
                    }
                }
                return component;
            }
        });
        return table;
    }

    private JPanel createFutureBalancePanel() {
        JPanel panel = new JPanel(new BorderLayout(8, 4));
        JPanel header = new JPanel(new BorderLayout());
        header.add(new JLabel("Jövőbeli számlaegyenleg"), BorderLayout.WEST);
        header.add(forecastDateLabel, BorderLayout.EAST);

        forecastSlider.setMajorTickSpacing(12);
        forecastSlider.setMinorTickSpacing(3);
        forecastSlider.setPaintTicks(true);
        forecastSlider.setToolTipText("Hónapok a mai naptól");
        forecastSlider.addChangeListener(e -> updateFutureForecast());

        forecastAssumptionsLabel.setForeground(Color.GRAY);
        JPanel details = new JPanel(new BorderLayout());
        details.add(forecastBalanceLabel, BorderLayout.NORTH);
        details.add(forecastAssumptionsLabel, BorderLayout.SOUTH);

        panel.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        panel.add(header, BorderLayout.NORTH);
        panel.add(forecastSlider, BorderLayout.CENTER);
        panel.add(details, BorderLayout.SOUTH);
        return panel;
    }

    private void refreshAll() {
        if (databaseMaintenanceRunning) {
            return;
        }
        demoDataBanner.setVisible(db.isDemoData());
        hufPortfolioModel.setRowCount(0);
        eurPortfolioModel.setRowCount(0);
        txModel.setRowCount(0);

        List<Security> securities = db.getAllSecurities();
        List<Transaction> transactions = db.getAllTransactions();
        LocalDate today = LocalDate.now();
        Map<String, List<CouponPeriod>> periodsByIsin = new HashMap<>();
        List<PositionSummaryDto> compositionPositions = new ArrayList<>();

        totalGrossHuf = BigDecimal.ZERO;
        totalGrossEur = BigDecimal.ZERO;
        totalNetHuf = BigDecimal.ZERO;
        totalNetEur = BigDecimal.ZERO;
        totalAccruedHuf = BigDecimal.ZERO;
        totalAccruedEur = BigDecimal.ZERO;
        cashHuf = BigDecimal.ZERO;
        cashEur = BigDecimal.ZERO;
        List<CashBalance> cashBalances = db.getCashBalances();
        Map<String, MarketPrice> marketPrices = db.getMarketPricesForDate(today);
        forecastSecurities = securities;
        forecastTransactions = transactions;
        forecastPeriodsByIsin = periodsByIsin;
        forecastMarketPricesByIsin = marketPrices;
        forecastCashBalances = cashBalances;
        cashBalanceDates = cashBalances.stream()
                .map(balance -> balance.currency() + ": " + balance.asOfDate())
                .collect(Collectors.joining(", "));
        for (CashBalance balance : cashBalances) {
            if ("EUR".equalsIgnoreCase(balance.currency())) {
                cashEur = cashEur.add(balance.amount());
            } else if ("HUF".equalsIgnoreCase(balance.currency())) {
                cashHuf = cashHuf.add(balance.amount());
            }
        }

        for (Security s : securities) {
            List<CouponPeriod> periods = db.getPeriodsForIsin(s.isin());
            periodsByIsin.put(s.isin(), periods);
            BigDecimal held = BondCalculator.calculateHeldFaceValue(transactions, s.isin(), today);
            if (held.compareTo(BigDecimal.ZERO) <= 0) continue;

            List<CouponPeriod> calculationPeriods = CouponPeriodResolver
                    .resolveCurrentPeriod(s, periods, null, today)
                    .map(List::of)
                    .orElse(periods);
            PositionSummaryDto pos = BondCalculator.evaluatePosition(
                    s, calculationPeriods, held, today, marketPrices.get(s.isin())
            );
            compositionPositions.add(pos);

            if ("EUR".equalsIgnoreCase(pos.currency())) {
                totalGrossEur = totalGrossEur.add(pos.grossValue());
                totalNetEur = totalNetEur.add(pos.netExitValue());
                totalAccruedEur = totalAccruedEur.add(pos.accruedInterest());
            } else {
                totalGrossHuf = totalGrossHuf.add(pos.grossValue());
                totalNetHuf = totalNetHuf.add(pos.netExitValue());
                totalAccruedHuf = totalAccruedHuf.add(pos.accruedInterest());
            }

            DefaultTableModel currencyModel = "EUR".equalsIgnoreCase(pos.currency())
                    ? eurPortfolioModel
                    : hufPortfolioModel;
            currencyModel.addRow(new Object[]{
                    pos.isin(),
                    pos.bondType(),
                    pos.maturityDate(),
                    pos.faceValueHeld(),
                    pos.currentAnnualRatePct(),
                    pos.accruedInterest(),
                    pos.grossValue(),
                    pos.redemptionFee(),
                    pos.netExitValue()
            });
        }
        appendCashBalanceRow(eurPortfolioModel, cashEur);
        portfolioCurrencyTabs.setTitleAt(0, "HUF állomány (" + hufPortfolioModel.getRowCount() + ")");
        portfolioCurrencyTabs.setTitleAt(1, "EUR állomány (" + eurPortfolioModel.getRowCount() + ")");

        for (Transaction t : transactions) {
            txModel.addRow(new Object[]{
                    t.id(), t.txDate(), t.isin(), t.txType(),
                    hufFormat.format(t.quantity()),
                    t.cleanPricePct(),
                    hufFormat.format(t.totalAmount())
            });
        }
        portfolioCompositionPanel.setPortfolioData(
                compositionPositions, cashHuf, cashEur, eurHufRate, eurHufRateDate
        );
        cashFlowCalendarPanel.updateForecast(
                forecastSecurities,
                forecastTransactions,
                forecastPeriodsByIsin,
                forecastMarketPricesByIsin,
                forecastCashBalances,
                today
        );
        PortfolioForecastCalculator.Projection reinvestmentForecast = PortfolioForecastCalculator.project(
                forecastSecurities,
                forecastTransactions,
                forecastPeriodsByIsin,
                forecastMarketPricesByIsin,
                forecastCashBalances,
                today,
                today.plusMonths(36)
        );
        reinvestmentPlannerPanel.updateForecast(reinvestmentForecast, today);
        bondSwitchCalculatorPanel.updateData(
                forecastSecurities, compositionPositions, forecastPeriodsByIsin, today
        );
        updateFutureForecast();
    }

    static void appendCashBalanceRow(DefaultTableModel model, BigDecimal amount) {
        if (amount.signum() == 0) {
            return;
        }
        model.addRow(new Object[]{
                "Pénzegyenleg",
                "Készpénz",
                null,
                amount,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                amount,
                BigDecimal.ZERO,
                amount
        });
    }

    private void configureCurrencyToggle(JLabel label, SummaryMetric metric) {
        label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        label.setToolTipText("Kattints a HUF/EUR nézet váltásához.");
        label.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                toggleCurrencyView(metric);
            }
        });
    }

    private void updateSummaryLabels() {
        String tooltip = "Kattints a HUF/EUR nézet váltásához. Az eltérő dátumú WebK-árfolyamok "
                + "nem kerülnek az aktuális értékelésbe.";
        if (!cashBalanceDates.isBlank()) {
            tooltip += " Pénzegyenleg dátumai: " + cashBalanceDates + ".";
        }
        if (eurHufRateDate != null) {
            tooltip += " Az EUR átváltás MNB-árfolyamának dátuma: " + eurHufRateDate + ".";
        }
        totalGrossLabel.setToolTipText(tooltip);
        totalNetLabel.setToolTipText(tooltip);
        totalAccruedLabel.setToolTipText(tooltip);
        updateCurrencyLabel(totalGrossLabel, totalGrossHuf, totalGrossEur, grossValueInHufOnly);
        updateCurrencyLabel(totalNetLabel, totalNetHuf, totalNetEur, netValueInHufOnly);
        updateCurrencyLabel(totalAccruedLabel, totalAccruedHuf, totalAccruedEur, accruedValueInHufOnly);
    }

    private void updateFutureForecast() {
        LocalDate asOfDate = LocalDate.now();
        LocalDate forecastDate = asOfDate.plusMonths(forecastSlider.getValue());
        PortfolioForecastCalculator.Projection summary = PortfolioForecastCalculator.project(
                forecastSecurities,
                forecastTransactions,
                forecastPeriodsByIsin,
                forecastMarketPricesByIsin,
                forecastCashBalances,
                asOfDate,
                forecastDate
        );
        totalGrossHuf = summary.grossHuf();
        totalGrossEur = summary.grossEur();
        totalNetHuf = summary.netHuf();
        totalNetEur = summary.netEur();
        totalAccruedHuf = summary.accruedHuf();
        totalAccruedEur = summary.accruedEur();
        updateSummaryLabels();

        forecastDateLabel.setText(forecastDate.toString());
        forecastBalanceLabel.setText("Becsült egyenleg: "
                + hufFormat.format(summary.cashHuf()) + " Ft | "
                + eurFormat.format(summary.cashEur()) + " EUR");
        forecastAssumptionsLabel.setText("Újrabefektetés havi tőkésítéssel, súlyozott átlagkamat: HUF "
                + percentFormat.format(summary.hufReinvestmentRate()) + " | EUR "
                + percentFormat.format(summary.eurReinvestmentRate())
                + ". A még ismeretlen kötvénykamat az utolsó ismert; jövőbeli tranzakció nincs.");
    }

    private void updateCurrencyLabel(JLabel label, BigDecimal huf, BigDecimal eur, boolean hufOnly) {
        if (hufOnly && (eurHufRate != null || eur.signum() == 0)) {
            BigDecimal converted = huf.add(eur.signum() == 0 ? BigDecimal.ZERO : eur.multiply(eurHufRate));
            label.setText(hufFormat.format(converted) + " Ft");
            return;
        }
        label.setText("<html>" + hufFormat.format(huf) + " Ft<br>"
                + eurFormat.format(eur) + " EUR</html>");
    }

    private void toggleCurrencyView(SummaryMetric metric) {
        if (currencyRateLoading) {
            return;
        }
        if (isHufOnly(metric)) {
            setHufOnly(metric, false);
            updateSummaryLabels();
            return;
        }

        if (metricEur(metric).signum() == 0) {
            setHufOnly(metric, true);
            updateSummaryLabels();
            return;
        }

        currencyRateLoading = true;
        setCurrencyLabelsEnabled(false);
        statusLabel.setText("MNB EUR/HUF árfolyam lekérése...");
        new SwingWorker<MnbExchangeRateFetcher.ExchangeRate, Void>() {
            @Override
            protected MnbExchangeRateFetcher.ExchangeRate doInBackground() throws Exception {
                return exchangeRateFetcher.fetchCurrentEurHufRate();
            }

            @Override
            protected void done() {
                currencyRateLoading = false;
                setCurrencyLabelsEnabled(true);
                try {
                    MnbExchangeRateFetcher.ExchangeRate rate = get();
                    eurHufRate = rate.hufPerEur();
                    eurHufRateDate = rate.rateDate();
                    portfolioCompositionPanel.setExchangeRate(eurHufRate, eurHufRateDate);
                    setHufOnly(metric, true);
                    updateSummaryLabels();
                    statusLabel.setText(metric.displayName + " MNB árfolyammal forintra váltva ("
                            + rate.rateDate() + ").");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("Megszakadt az MNB árfolyam lekérése.");
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String message = cause == null ? ex.getMessage() : cause.getMessage();
                    statusLabel.setText("MNB árfolyam hiba: " + message);
                    JOptionPane.showMessageDialog(MainFrame.this, statusLabel.getText(),
                            "Árfolyamhiba", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void ensureCompositionExchangeRate() {
        if (eurHufRate != null || currencyRateLoading
                || !portfolioCompositionPanel.requiresEurExchangeRate()) {
            return;
        }

        currencyRateLoading = true;
        setCurrencyLabelsEnabled(false);
        statusLabel.setText("MNB EUR/HUF árfolyam lekérése a portfólió összetételéhez...");
        new SwingWorker<MnbExchangeRateFetcher.ExchangeRate, Void>() {
            @Override
            protected MnbExchangeRateFetcher.ExchangeRate doInBackground() throws Exception {
                return exchangeRateFetcher.fetchCurrentEurHufRate();
            }

            @Override
            protected void done() {
                currencyRateLoading = false;
                setCurrencyLabelsEnabled(true);
                try {
                    MnbExchangeRateFetcher.ExchangeRate rate = get();
                    eurHufRate = rate.hufPerEur();
                    eurHufRateDate = rate.rateDate();
                    portfolioCompositionPanel.setExchangeRate(eurHufRate, eurHufRateDate);
                    updateSummaryLabels();
                    statusLabel.setText("Portfólió-összetétel EUR-értéke MNB-árfolyammal számolva ("
                            + rate.rateDate() + ").");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("Megszakadt az MNB árfolyam lekérése.");
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String message = cause == null ? ex.getMessage() : cause.getMessage();
                    statusLabel.setText("MNB árfolyam hiba: " + message);
                    JOptionPane.showMessageDialog(MainFrame.this, statusLabel.getText(),
                            "Árfolyamhiba", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private boolean isHufOnly(SummaryMetric metric) {
        return switch (metric) {
            case GROSS -> grossValueInHufOnly;
            case NET -> netValueInHufOnly;
            case ACCRUED -> accruedValueInHufOnly;
        };
    }

    private BigDecimal metricEur(SummaryMetric metric) {
        return switch (metric) {
            case GROSS -> totalGrossEur;
            case NET -> totalNetEur;
            case ACCRUED -> totalAccruedEur;
        };
    }

    private void setHufOnly(SummaryMetric metric, boolean hufOnly) {
        switch (metric) {
            case GROSS -> grossValueInHufOnly = hufOnly;
            case NET -> netValueInHufOnly = hufOnly;
            case ACCRUED -> accruedValueInHufOnly = hufOnly;
        }
    }

    private void setCurrencyLabelsEnabled(boolean enabled) {
        totalGrossLabel.setEnabled(enabled);
        totalNetLabel.setEnabled(enabled);
        totalAccruedLabel.setEnabled(enabled);
    }

    private enum SummaryMetric {
        GROSS("Bruttó érték"),
        NET("Nettó portfólióérték"),
        ACCRUED("Felhalmozott kamat");

        private final String displayName;

        SummaryMetric(String displayName) {
            this.displayName = displayName;
        }
    }

    private void showCashBalanceDialog() {
        if (databaseMaintenanceRunning) return;
        JTextField hufField = new JTextField(cashHuf.toPlainString());
        JTextField eurField = new JTextField(cashEur.toPlainString());
        LocalDate existingDate = db.getCashBalances().stream()
                .map(CashBalance::asOfDate)
                .max(LocalDate::compareTo)
                .orElse(LocalDate.now());
        JTextField dateField = new JTextField(existingDate.toString());

        JPanel panel = new JPanel(new GridLayout(0, 2, 5, 5));
        panel.add(new JLabel("Szabad egyenleg (HUF):")); panel.add(hufField);
        panel.add(new JLabel("Szabad egyenleg (EUR):")); panel.add(eurField);
        panel.add(new JLabel("Kivonat dátuma (ÉÉÉÉ-HH-NN):")); panel.add(dateField);

        int result = JOptionPane.showConfirmDialog(this, panel, "Szabad pénzegyenleg",
                JOptionPane.OK_CANCEL_OPTION);
        if (result != JOptionPane.OK_OPTION) {
            return;
        }

        try {
            BigDecimal huf = parseCashAmount(hufField.getText());
            BigDecimal eur = parseCashAmount(eurField.getText());
            if (huf.signum() < 0 || eur.signum() < 0) {
                throw new IllegalArgumentException("A szabad pénzegyenleg nem lehet negatív.");
            }
            LocalDate asOfDate = LocalDate.parse(dateField.getText().trim());
            db.updateCashBalance("HUF", huf, asOfDate);
            db.updateCashBalance("EUR", eur, asOfDate);
            refreshAll();
            statusLabel.setText("Szabad pénzegyenleg frissítve (" + asOfDate + ").");
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Hibás pénzegyenleg-adat: " + ex.getMessage(),
                    "Hibás adat", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void showImportMarketPricesDialog() {
        if (databaseMaintenanceRunning) return;
        JTextArea statementArea = new JTextArea(14, 72);
        statementArea.setLineWrap(false);
        JTextField dateField = new JTextField(LocalDate.now().toString());

        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.add(new JLabel("Illeszd be a WebKincstár táblázatát (tabulátorral tagolt sorok):"),
                BorderLayout.NORTH);
        panel.add(new JScrollPane(statementArea), BorderLayout.CENTER);
        JPanel datePanel = new JPanel(new BorderLayout(5, 0));
        datePanel.add(new JLabel("Értékelés dátuma (ÉÉÉÉ-HH-NN):"), BorderLayout.WEST);
        datePanel.add(dateField, BorderLayout.CENTER);
        panel.add(datePanel, BorderLayout.SOUTH);

        int result = JOptionPane.showConfirmDialog(this, panel, "WebKincstár-árfolyamok importálása",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (result != JOptionPane.OK_OPTION) {
            return;
        }

        try {
            LocalDate priceDate = LocalDate.parse(dateField.getText().trim());
            String statement = statementArea.getText();
            backgroundDatabaseJobs++;
            statusLabel.setText("WebKincstár-árfolyamok ellenőrzése és mentése...");
            new SwingWorker<MarketPriceImportSummary, Void>() {
                @Override
                protected MarketPriceImportSummary doInBackground() {
                    MarketPriceImporter.ImportResult result = MarketPriceImporter.parseWithReport(
                            statement, db.getAllSecurities(), priceDate
                    );
                    db.upsertMarketPrices(result.prices());
                    return new MarketPriceImportSummary(
                            result.prices().size(), result.ignoredLines(), priceDate
                    );
                }

                @Override
                protected void done() {
                    backgroundDatabaseJobs--;
                    try {
                        MarketPriceImportSummary summary = get();
                        forecastSlider.setValue(0);
                        refreshAll();
                        statusLabel.setText("Importálva: " + summary.importedPrices()
                                + " WebK-árfolyam (" + summary.priceDate() + "); kihagyott "
                                + summary.ignoredLines() + " nem árfolyamsor.");
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        statusLabel.setText("A WebK-árfolyamimport megszakadt.");
                    } catch (ExecutionException ex) {
                        Throwable cause = ex.getCause();
                        String message = cause == null ? ex.getMessage() : cause.getMessage();
                        statusLabel.setText("Árfolyamimport-hiba (nem történt mentés): " + message);
                        JOptionPane.showMessageDialog(MainFrame.this, statusLabel.getText(),
                                "Hibás adat", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }.execute();
        } catch (Exception ex) {
            statusLabel.setText("Árfolyamimport-hiba (nem történt mentés): " + ex.getMessage());
            JOptionPane.showMessageDialog(this, statusLabel.getText(),
                    "Hibás adat", JOptionPane.ERROR_MESSAGE);
        }
    }

    private BigDecimal parseCashAmount(String value) {
        return new BigDecimal(value.trim().replace("\u00A0", "").replace(" ", "").replace(",", "."));
    }

    private void syncPricesAsync() {
        if (databaseMaintenanceRunning) return;
        backgroundDatabaseJobs++;
        statusLabel.setText("Kamatadatok letöltése...");
        new SwingWorker<SyncResult, Void>() {
            @Override
            protected SyncResult doInBackground() throws Exception {
                Set<String> isins = db.getAllSecurities().stream()
                        .map(Security::isin).collect(Collectors.toSet());
                AllampapirPriceFetcher.FetchedBondData fetchedData = fetcher.fetchBondData(isins);
                List<AllampapirPriceFetcher.SeriesMetadata> seriesMetadata = fetchedData.seriesMetadata();
                Map<String, LocalDate> maturityDates = new HashMap<>();
                for (AllampapirPriceFetcher.SeriesMetadata metadata : seriesMetadata) {
                    if (metadata.maturityDate() != null) {
                        maturityDates.put(metadata.isin(), metadata.maturityDate());
                    }
                }

                List<CouponPeriod> periodUpdates = new java.util.ArrayList<>();
                for (List<CouponPeriod> publishedPeriods : fetchedData.publishedCouponPeriods().values()) {
                    periodUpdates.addAll(publishedPeriods);
                }

                LocalDate today = LocalDate.now();
                for (Security security : db.getAllSecurities()) {
                    CouponPeriod officialPeriod = fetchedData.currentCouponPeriods().get(security.isin());
                    var currentPeriod = CouponPeriodResolver.resolveCurrentPeriod(
                            security,
                            db.getPeriodsForIsin(security.isin()),
                            officialPeriod,
                            today
                    );
                    if (currentPeriod.isPresent()) {
                        periodUpdates.add(currentPeriod.get());
                    }
                }
                db.applyBondDataUpdates(maturityDates, periodUpdates);
                return new SyncResult(seriesMetadata.size(), periodUpdates.size(), fetchedData.warnings());
            }

            @Override
            protected void done() {
                backgroundDatabaseJobs--;
                try {
                    SyncResult result = get();
                    String message = "Frissítve: " + result.updatedSeries() + " sorozatadat, "
                            + result.updatedPeriods() + " kamatperiódus. A piaci árfolyamot a WebK-import adja.";
                    if (!result.warnings().isEmpty()) {
                        message += " Figyelmeztetés: " + result.warnings().get(0);
                        statusLabel.setToolTipText(String.join("\n", result.warnings()));
                    } else {
                        statusLabel.setToolTipText(null);
                    }
                    statusLabel.setText(message);
                    refreshAll();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("A kamatadat-frissítés megszakadt; az adatbázis változatlan.");
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String message = cause == null ? ex.getMessage() : cause.getMessage();
                    statusLabel.setText("Kamatadat-frissítési hiba (az adatbázis változatlan): " + message);
                    JOptionPane.showMessageDialog(MainFrame.this, statusLabel.getText(),
                            "Frissítési hiba", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private record SyncResult(int updatedSeries, int updatedPeriods, List<String> warnings) {}

    private record MarketPriceImportSummary(int importedPrices, int ignoredLines, LocalDate priceDate) {}

    private void showDatabaseToolsMenu() {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem backupItem = new JMenuItem("Biztonsági mentés készítése...");
        backupItem.addActionListener(e -> createDatabaseBackup());
        JMenuItem restoreItem = new JMenuItem("Mentés visszaállítása...");
        restoreItem.addActionListener(e -> restoreDatabaseBackup());
        JMenuItem importSnapshotItem = new JMenuItem("Jelenlegi állomány importálása...");
        importSnapshotItem.addActionListener(e -> showImportPortfolioSnapshotDialog());
        JMenuItem saveSnapshotTemplateItem = new JMenuItem("Állomány CSV-sablon mentése...");
        saveSnapshotTemplateItem.addActionListener(e -> savePortfolioSnapshotTemplate());
        menu.add(backupItem);
        menu.add(restoreItem);
        menu.addSeparator();
        menu.add(importSnapshotItem);
        menu.add(saveSnapshotTemplateItem);
        menu.show(databaseToolsButton, 0, databaseToolsButton.getHeight());
    }

    private void showImportPortfolioSnapshotDialog() {
        if (databaseMaintenanceRunning || portfolioSnapshotImportRunning) {
            return;
        }
        JTextArea instructions = new JTextArea(
                "A fájl teljes állomány-pillanatkép legyen, ISIN;Névérték oszlopokkal. "
                        + "Az import dátumán a fájlban nem szereplő sorozatok állománya nullára csökken. "
                        + "A program korrekciós tranzakciókat rögzít, korábbi vételi előzményeket nem állít vissza. "
                        + "A szabad HUF/EUR pénzegyenleget ez az import nem módosítja. "
                        + "Csak a már felvett értékpapírok ISIN-jei használhatók."
        );
        instructions.setEditable(false);
        instructions.setLineWrap(true);
        instructions.setWrapStyleWord(true);
        instructions.setOpaque(false);
        instructions.setColumns(52);
        instructions.setRows(5);
        int choice = JOptionPane.showConfirmDialog(this, instructions,
                "Teljes állomány importálása", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) {
            return;
        }

        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("CSV-fájl (*.csv)", "csv"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        java.io.File selectedFile = chooser.getSelectedFile();
        portfolioSnapshotImportRunning = true;
        backgroundDatabaseJobs++;
        statusLabel.setText("Jelenlegi állomány importálása...");
        new SwingWorker<PortfolioSnapshotImporter.ImportResult, Void>() {
            @Override
            protected PortfolioSnapshotImporter.ImportResult doInBackground() throws Exception {
                return PortfolioSnapshotImporter.importSnapshot(selectedFile, db);
            }

            @Override
            protected void done() {
                backgroundDatabaseJobs--;
                portfolioSnapshotImportRunning = false;
                try {
                    PortfolioSnapshotImporter.ImportResult result = get();
                    statusLabel.setText("Állomány importálva (" + result.asOfDate() + "): "
                            + result.positionsAdjusted() + " sorozat igazítva, "
                            + result.adjustmentsAdded() + " korrekciós tranzakció rögzítve.");
                    refreshAll();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("Az állományimport megszakadt.");
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause();
                    String message = cause == null ? exception.getMessage() : cause.getMessage();
                    statusLabel.setText("Állományimport-hiba (" + selectedFile.getName()
                            + ", az import nem fejeződött be): " + message);
                    JOptionPane.showMessageDialog(MainFrame.this, statusLabel.getText(),
                            "Import hiba", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void savePortfolioSnapshotTemplate() {
        if (databaseMaintenanceRunning) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Állomány CSV-sablon mentése");
        chooser.setSelectedFile(new java.io.File("allomany_sablon.csv"));
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("CSV-fájl (*.csv)", "csv"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        java.io.File selectedFile = chooser.getSelectedFile();
        if (!selectedFile.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
            selectedFile = new java.io.File(selectedFile.getParentFile(), selectedFile.getName() + ".csv");
        }
        try {
            PortfolioSnapshotImporter.writeTemplate(selectedFile);
            statusLabel.setText("CSV-sablon mentve: " + selectedFile.getName()
                    + ". Töltsd fel minden megtartandó sorozat ISIN-jével és névértékével.");
        } catch (java.io.IOException exception) {
            statusLabel.setText("A CSV-sablon mentése nem sikerült: " + exception.getMessage());
            JOptionPane.showMessageDialog(this, statusLabel.getText(),
                    "Sablon mentési hiba", JOptionPane.ERROR_MESSAGE);
        }
    }

    private boolean beginDatabaseMaintenance() {
        if (databaseMaintenanceRunning || backgroundDatabaseJobs > 0) {
            JOptionPane.showMessageDialog(this,
                    "Várd meg a folyamatban lévő adatbázis-művelet végét.",
                    "Adatbázis foglalt", JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        databaseMaintenanceRunning = true;
        databaseToolsButton.setEnabled(false);
        return true;
    }

    private void endDatabaseMaintenance() {
        databaseMaintenanceRunning = false;
        databaseToolsButton.setEnabled(true);
    }

    private void createDatabaseBackup() {
        if (!beginDatabaseMaintenance()) return;

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogType(JFileChooser.SAVE_DIALOG);
        String timestamp = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        chooser.setSelectedFile(new java.io.File("portfolio-backup-" + timestamp + ".db"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            endDatabaseMaintenance();
            return;
        }
        java.nio.file.Path target = chooser.getSelectedFile().toPath();
        statusLabel.setText("Adatbázis biztonsági mentése...");
        new SwingWorker<java.nio.file.Path, Void>() {
            @Override
            protected java.nio.file.Path doInBackground() throws Exception {
                return db.createBackup(target);
            }

            @Override
            protected void done() {
                try {
                    statusLabel.setText("Biztonsági mentés elkészült: " + get());
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("A biztonsági mentés megszakadt.");
                } catch (ExecutionException ex) {
                    String message = ex.getCause() == null ? ex.getMessage() : ex.getCause().getMessage();
                    statusLabel.setText("Adatbázismentési hiba: " + message);
                    JOptionPane.showMessageDialog(MainFrame.this, statusLabel.getText(),
                            "Adatbázishiba", JOptionPane.ERROR_MESSAGE);
                } finally {
                    endDatabaseMaintenance();
                }
            }
        }.execute();
    }

    private void restoreDatabaseBackup() {
        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        java.nio.file.Path source = chooser.getSelectedFile().toPath();
        int answer = JOptionPane.showConfirmDialog(this,
                "A kiválasztott mentés lecseréli az aktív adatbázist. A jelenlegi adatbázisról "
                        + "automatikus biztonsági mentés készül. Folytatod?",
                "Adatbázis visszaállítása", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer != JOptionPane.YES_OPTION || !beginDatabaseMaintenance()) {
            return;
        }

        statusLabel.setText("Adatbázis ellenőrzése és visszaállítása...");
        new SwingWorker<java.nio.file.Path, Void>() {
            @Override
            protected java.nio.file.Path doInBackground() throws Exception {
                return db.restoreFrom(source);
            }

            @Override
            protected void done() {
                java.nio.file.Path safetyBackup = null;
                try {
                    safetyBackup = get();
                    statusLabel.setText("Visszaállítás kész. Az előző adatbázis mentése: " + safetyBackup);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("Az adatbázis-visszaállítás megszakadt.");
                } catch (ExecutionException ex) {
                    String message = ex.getCause() == null ? ex.getMessage() : ex.getCause().getMessage();
                    statusLabel.setText("Adatbázis-visszaállítási hiba: " + message);
                    JOptionPane.showMessageDialog(MainFrame.this, statusLabel.getText(),
                            "Adatbázishiba", JOptionPane.ERROR_MESSAGE);
                } finally {
                    endDatabaseMaintenance();
                }
                if (safetyBackup != null) {
                    refreshAll();
                }
            }
        }.execute();
    }

    private void showAddTransactionDialog() {
        if (databaseMaintenanceRunning) return;
        List<Security> secs = db.getAllSecurities();
        if (secs.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Előbb vegyél fel legalább egy értékpapír-sorozatot!");
            return;
        }
        JComboBox<String> isinBox = new JComboBox<>(secs.stream().map(Security::isin).toArray(String[]::new));
        JComboBox<String> typeBox = new JComboBox<>(new String[]{"BUY", "SELL", "COUPON", "MATURITY"});
        JTextField dateField = new JTextField(LocalDate.now().toString());
        JTextField qtyField = new JTextField("100000");
        JTextField priceField = new JTextField("100.00");

        JPanel p = new JPanel(new GridLayout(0, 2, 5, 5));
        p.add(new JLabel("ISIN:")); p.add(isinBox);
        p.add(new JLabel("Típus:")); p.add(typeBox);
        p.add(new JLabel("Dátum (ÉÉÉÉ-HH-NN):")); p.add(dateField);
        p.add(new JLabel("Mennyiség:")); p.add(qtyField);
        p.add(new JLabel("Árfolyam (%):")); p.add(priceField);

        int res = JOptionPane.showConfirmDialog(this, p, "Új tranzakció", JOptionPane.OK_CANCEL_OPTION);
        if (res == JOptionPane.OK_OPTION) {
            try {
                BigDecimal qty = new BigDecimal(qtyField.getText().trim());
                BigDecimal price = new BigDecimal(priceField.getText().trim());
                BigDecimal total = qty.multiply(price).divide(new BigDecimal("100"));
                db.insertTransaction(new Transaction(null, (String) isinBox.getSelectedItem(),
                        LocalDate.parse(dateField.getText().trim()),
                        (String) typeBox.getSelectedItem(),
                        qty, price, BigDecimal.ZERO, total));
                refreshAll();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Hibás adat: " + ex.getMessage());
            }
        }
    }

    private void showAddSecurityDialog() {
        if (databaseMaintenanceRunning) return;
        JTextField isinField = new JTextField("HU0000");
        JTextField nameField = new JTextField("FixMÁP 2029/Q1");
        JComboBox<String> typeBox = new JComboBox<>(new String[]{"FIXMAP", "PMAP", "BMAP", "MAPP", "DKJ"});
        JTextField issueField = new JTextField(LocalDate.now().toString());
        JTextField matField = new JTextField(LocalDate.now().plusYears(3).toString());
        JTextField rateField = new JTextField("0.0650");

        JPanel p = new JPanel(new GridLayout(0, 2, 5, 5));
        p.add(new JLabel("ISIN:")); p.add(isinField);
        p.add(new JLabel("Név:")); p.add(nameField);
        p.add(new JLabel("Típus:")); p.add(typeBox);
        p.add(new JLabel("Kibocsátás:")); p.add(issueField);
        p.add(new JLabel("Lejárat:")); p.add(matField);
        p.add(new JLabel("Induló éves kamat (pl. 0.0650):")); p.add(rateField);

        int res = JOptionPane.showConfirmDialog(this, p, "Új állampapír sorozat", JOptionPane.OK_CANCEL_OPTION);
        if (res == JOptionPane.OK_OPTION) {
            try {
                String isin = isinField.getText().trim();
                LocalDate issue = LocalDate.parse(issueField.getText().trim());
                LocalDate mat = LocalDate.parse(matField.getText().trim());
                db.insertSecurity(new Security(isin, nameField.getText().trim(), (String) typeBox.getSelectedItem(),
                        "HUF", BigDecimal.ONE, issue, mat, new BigDecimal("0.0100"), "ACT/365"));
                db.insertCouponPeriod(new CouponPeriod(null, isin, issue, mat, new BigDecimal(rateField.getText().trim())));
                refreshAll();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Hibás adat: " + ex.getMessage());
            }
        }
    }
}