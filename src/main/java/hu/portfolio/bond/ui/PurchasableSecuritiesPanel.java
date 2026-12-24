package hu.portfolio.bond.ui;

import hu.portfolio.bond.fetcher.RetailOfferFetcher;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ExecutionException;

public final class PurchasableSecuritiesPanel extends JPanel {
    private static final DateTimeFormatter REFRESH_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private final RetailOfferFetcher offerFetcher;
    private final DefaultTableModel tableModel = new DefaultTableModel(new String[]{
            "Pontszám", "Helyezés", "Típus", "Sorozat", "Deviza", "Aktuális kamat",
            "EHM", "Futamidő", "Lejárat", "Érvényesség vége"
    }, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JButton refreshButton = new JButton("Ajánlatok frissítése");
    private final JLabel statusLabel = new JLabel("Az adatok még nincsenek betöltve.");
    private boolean hasLoaded;
    private boolean loading;

    public PurchasableSecuritiesPanel(RetailOfferFetcher offerFetcher) {
        this.offerFetcher = offerFetcher;
        setLayout(new BorderLayout(8, 8));
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        toolbar.add(refreshButton);
        toolbar.add(statusLabel);
        refreshButton.addActionListener(event -> refreshOffers());
        add(toolbar, BorderLayout.NORTH);

        JTable table = new JTable(tableModel);
        table.setAutoCreateRowSorter(true);
        table.setRowHeight(26);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] columnWidths = {85, 100, 180, 130, 65, 135, 95, 100, 100, 125};
        for (int column = 0; column < columnWidths.length; column++) {
            table.getColumnModel().getColumn(column).setPreferredWidth(columnWidths[column]);
        }
        add(new JScrollPane(table), BorderLayout.CENTER);

        JLabel explanation = new JLabel("<html>"
                + "Pontszám: az EHM, ennek hiányában az aktuális kamat alapján számolt relatív rangsor "
                + "azonos devizában (1–5); azonos hozamszint azonos pontot és helyezést kap. A változó kamat "
                + "később módosulhat. A forgalmazási csatorna és jogosultság termékenként eltérhet "
                + "(például Babakötvény csak Start-számlára). A visszaváltási feltételeket vásárlás előtt "
                + "ellenőrizd a hivatalos tájékoztatóban. Ez nem személyre szabott befektetési tanács. "
                + "Adatforrás: allampapir.hu."
                + "</html>");
        explanation.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        add(explanation, BorderLayout.SOUTH);
    }

    public void loadIfNeeded() {
        if (!hasLoaded && !loading) {
            refreshOffers();
        }
    }

    private void refreshOffers() {
        if (loading) {
            return;
        }
        loading = true;
        refreshButton.setEnabled(false);
        statusLabel.setText("Aktuális ajánlatok lekérése...");
        new SwingWorker<List<RetailOfferFetcher.Offer>, Void>() {
            @Override
            protected List<RetailOfferFetcher.Offer> doInBackground() throws Exception {
                return offerFetcher.fetchAvailableOffers();
            }

            @Override
            protected void done() {
                loading = false;
                refreshButton.setEnabled(true);
                try {
                    List<RetailOfferFetcher.Offer> offers = get();
                    tableModel.setRowCount(0);
                    for (RetailOfferFetcher.Offer offer : offers) {
                        tableModel.addRow(new Object[]{
                                offer.score() + "/5",
                                offer.rank() + " / " + offer.rankCount(),
                                offer.type(),
                                offer.series(),
                                offer.currency(),
                                offer.currentRate() + (offer.variableRate() ? " (változó)" : ""),
                                offer.ehm(),
                                offer.duration(),
                                displayDate(offer.maturity()),
                                displayDate(offer.validTo())
                        });
                    }
                    hasLoaded = true;
                    statusLabel.setText("Frissítve: " + LocalDateTime.now().format(REFRESH_TIME_FORMAT)
                            + " · " + offers.size() + " forgalmazott sorozat.");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    statusLabel.setText("Az ajánlatok lekérése megszakadt.");
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause();
                    String message = cause == null ? exception.getMessage() : cause.getMessage();
                    statusLabel.setText("Az ajánlatok frissítése sikertelen: " + message);
                }
            }
        }.execute();
    }

    private String displayDate(LocalDate date) {
        return date == null ? "—" : date.toString();
    }
}
