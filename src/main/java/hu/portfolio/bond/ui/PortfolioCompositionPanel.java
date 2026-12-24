package hu.portfolio.bond.ui;

import hu.portfolio.bond.dto.PositionSummaryDto;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.geom.Arc2D;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class PortfolioCompositionPanel extends JPanel {
    private static final Color[] COLORS = {
            new Color(0x087FA5),
            new Color(0xFF8500),
            new Color(0x00AEB8),
            new Color(0x2149B8),
            new Color(0x7555A5),
            new Color(0x69A83B),
            new Color(0xD94B57)
    };

    private final NumberFormat hufFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
    private final NumberFormat eurFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("hu-HU"));
    private final NumberFormat percentFormat = NumberFormat.getPercentInstance(Locale.forLanguageTag("hu-HU"));
    private final DonutChart donutChart = new DonutChart();
    private final JPanel securityRows = createRowsPanel();
    private final JPanel cashRows = createRowsPanel();
    private final JLabel statusLabel = new JLabel(" ");

    private List<PositionSummaryDto> positions = List.of();
    private BigDecimal cashHuf = BigDecimal.ZERO;
    private BigDecimal cashEur = BigDecimal.ZERO;
    private BigDecimal eurHufRate;
    private LocalDate eurHufRateDate;

    public PortfolioCompositionPanel() {
        hufFormat.setMaximumFractionDigits(0);
        eurFormat.setMaximumFractionDigits(2);
        percentFormat.setMaximumFractionDigits(2);

        setLayout(new BorderLayout(20, 16));
        setBorder(BorderFactory.createEmptyBorder(18, 24, 18, 24));

        JLabel title = new JLabel("Portfólió összetétele");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 22f));
        title.setForeground(new Color(0x075268));
        JButton info = new JButton("i");
        info.setMargin(new Insets(0, 7, 0, 7));
        info.setFocusable(false);
        info.setToolTipText("Az arányok HUF-ban értendők; az EUR-tételeket az aktuális MNB EUR/HUF árfolyammal váltjuk át.");
        JPanel heading = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        heading.add(title);
        heading.add(info);
        add(heading, BorderLayout.NORTH);

        JPanel details = new JPanel(new GridLayout(1, 2, 24, 0));
        details.add(createGroup("Értékpapírok", securityRows));
        details.add(createGroup("Pénzegyenleg", cashRows));

        JPanel content = new JPanel(new BorderLayout(24, 0));
        content.add(donutChart, BorderLayout.WEST);
        content.add(details, BorderLayout.CENTER);

        JPanel center = new JPanel(new BorderLayout(0, 8));
        center.add(content, BorderLayout.CENTER);
        statusLabel.setForeground(Color.GRAY);
        center.add(statusLabel, BorderLayout.SOUTH);
        add(center, BorderLayout.CENTER);
        refreshComposition();
    }

    public void setPortfolioData(
            List<PositionSummaryDto> positions,
            BigDecimal cashHuf,
            BigDecimal cashEur,
            BigDecimal eurHufRate,
            LocalDate eurHufRateDate
    ) {
        this.positions = List.copyOf(positions);
        this.cashHuf = cashHuf;
        this.cashEur = cashEur;
        this.eurHufRate = eurHufRate;
        this.eurHufRateDate = eurHufRateDate;
        refreshComposition();
    }

    public void setExchangeRate(BigDecimal eurHufRate, LocalDate eurHufRateDate) {
        this.eurHufRate = eurHufRate;
        this.eurHufRateDate = eurHufRateDate;
        refreshComposition();
    }

    public boolean requiresEurExchangeRate() {
        if (cashEur.signum() != 0) {
            return true;
        }
        return positions.stream().anyMatch(position ->
                "EUR".equalsIgnoreCase(position.currency()) && position.grossValue().signum() != 0);
    }

    private void refreshComposition() {
        Map<String, BigDecimal> securityValues = new LinkedHashMap<>();
        Map<String, String> securityCurrencies = new LinkedHashMap<>();
        for (PositionSummaryDto position : positions) {
            BigDecimal value = position.grossValue();
            if (value.signum() <= 0) {
                continue;
            }
            String label = bondTypeLabel(position.bondType());
            String currency = position.currency().toUpperCase(Locale.ROOT);
            String key = label + "|" + currency;
            securityValues.merge(key, value, BigDecimal::add);
            securityCurrencies.put(key, currency);
        }

        List<Entry> securities = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> value : securityValues.entrySet()) {
            String key = value.getKey();
            String label = key.substring(0, key.lastIndexOf('|'));
            securities.add(new Entry(label, securityCurrencies.get(key), value.getValue()));
        }

        List<Entry> cash = new ArrayList<>();
        if (cashHuf.signum() > 0) {
            cash.add(new Entry("HUF", "HUF", cashHuf));
        }
        if (cashEur.signum() > 0) {
            cash.add(new Entry("EUR", "EUR", cashEur));
        }

        boolean conversionAvailable = !requiresEurExchangeRate() || eurHufRate != null;
        List<Entry> allEntries = new ArrayList<>(securities);
        allEntries.addAll(cash);
        if (conversionAvailable) {
            allEntries.sort(Comparator.comparing(this::hufValue).reversed());
        }

        BigDecimal totalHuf = BigDecimal.ZERO;
        if (conversionAvailable) {
            for (Entry entry : allEntries) {
                totalHuf = totalHuf.add(hufValue(entry));
            }
        }

        List<ChartSlice> slices = new ArrayList<>();
        Map<String, Color> colors = new LinkedHashMap<>();
        for (int i = 0; i < allEntries.size(); i++) {
            Entry entry = allEntries.get(i);
            BigDecimal share = conversionAvailable && totalHuf.signum() > 0
                    ? hufValue(entry).divide(totalHuf, 8, RoundingMode.HALF_UP)
                    : null;
            Color color = COLORS[i % COLORS.length];
            String key = entry.label() + "|" + entry.currency();
            colors.put(key, color);
            slices.add(new ChartSlice(
                    entry.label(), entry.currency(), entry.amount(), hufValue(entry), share, color
            ));
        }

        renderRows(securityRows, securities, colors, conversionAvailable, totalHuf);
        renderRows(cashRows, cash, colors, conversionAvailable, totalHuf);
        donutChart.setSlices(slices, totalHuf, conversionAvailable && totalHuf.signum() > 0);

        if (!conversionAvailable) {
            statusLabel.setText("Az EUR-tételek aránya az MNB EUR/HUF árfolyam lekérése után jelenik meg.");
        } else if (eurHufRateDate != null && requiresEurExchangeRate()) {
            statusLabel.setText("Az EUR átváltás MNB-árfolyamának dátuma: " + eurHufRateDate + ".");
        } else {
            statusLabel.setText("Az arányok a bruttó értékek és a szabad pénzegyenleg alapján készülnek.");
        }
    }

    private BigDecimal hufValue(Entry entry) {
        if ("HUF".equalsIgnoreCase(entry.currency())) {
            return entry.amount();
        }
        return eurHufRate == null
                ? BigDecimal.ZERO
                : entry.amount().multiply(eurHufRate);
    }

    private void renderRows(
            JPanel rows,
            List<Entry> entries,
            Map<String, Color> colors,
            boolean conversionAvailable,
            BigDecimal totalHuf
    ) {
        rows.removeAll();
        if (entries.isEmpty()) {
            JLabel emptyLabel = new JLabel("Nincs adat");
            emptyLabel.setForeground(Color.GRAY);
            rows.add(emptyLabel);
        } else {
            for (Entry entry : entries) {
                String key = entry.label() + "|" + entry.currency();
                BigDecimal share = conversionAvailable && totalHuf.signum() > 0
                        ? hufValue(entry).divide(totalHuf, 8, RoundingMode.HALF_UP)
                        : null;
                rows.add(createEntryRow(entry, colors.get(key), share));
                rows.add(Box.createVerticalStrut(16));
            }
        }
        rows.revalidate();
        rows.repaint();
    }

    private JPanel createEntryRow(Entry entry, Color color, BigDecimal share) {
        JPanel row = new JPanel(new BorderLayout(10, 4));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel swatch = new JPanel();
        swatch.setBackground(color);
        swatch.setPreferredSize(new Dimension(44, 44));
        row.add(swatch, BorderLayout.WEST);

        JPanel labels = new JPanel(new BorderLayout(2, 4));
        labels.setOpaque(false);
        JLabel name = new JLabel(entry.label());
        name.setFont(name.getFont().deriveFont(Font.BOLD, 15f));
        JLabel percentage = new JLabel(share == null ? "—" : percentFormat.format(share));
        percentage.setForeground(new Color(0x315B67));
        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.setOpaque(false);
        top.add(name, BorderLayout.WEST);
        top.add(percentage, BorderLayout.CENTER);
        labels.add(top, BorderLayout.NORTH);
        labels.add(new JLabel(formatAmount(entry.amount(), entry.currency())), BorderLayout.SOUTH);
        row.add(labels, BorderLayout.CENTER);
        return row;
    }

    private JPanel createGroup(String title, JPanel rows) {
        JPanel group = new JPanel(new BorderLayout(0, 18));
        JLabel heading = new JLabel(title);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, 16f));
        heading.setForeground(new Color(0x315B67));
        group.add(heading, BorderLayout.NORTH);
        group.add(rows, BorderLayout.CENTER);
        return group;
    }

    private JPanel createRowsPanel() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setOpaque(false);
        return panel;
    }

    private String formatAmount(BigDecimal amount, String currency) {
        if ("EUR".equalsIgnoreCase(currency)) {
            return eurFormat.format(amount) + " EUR";
        }
        return hufFormat.format(amount) + " HUF";
    }

    private String bondTypeLabel(String bondType) {
        return switch (bondType.toUpperCase(Locale.ROOT)) {
            case "BMAP" -> "BMÁP";
            case "FIXMAP" -> "FixMÁP";
            case "PMAP" -> "PMÁP";
            case "MAPP" -> "MÁP+";
            case "EMAP" -> "EMÁP";
            case "DKJ" -> "DKJ";
            default -> bondType;
        };
    }

    private record Entry(String label, String currency, BigDecimal amount) {}

    private record ChartSlice(
            String label,
            String currency,
            BigDecimal amount,
            BigDecimal hufValue,
            BigDecimal share,
            Color color
    ) {}

    private final class DonutChart extends JPanel {
        private List<ChartSlice> slices = List.of();
        private BigDecimal totalHuf = BigDecimal.ZERO;
        private boolean ready;

        private DonutChart() {
            setOpaque(false);
            setPreferredSize(new Dimension(440, 470));
            setMinimumSize(new Dimension(300, 360));
            addMouseMotionListener(new MouseMotionAdapter() {
                @Override
                public void mouseMoved(MouseEvent event) {
                    ChartSlice hovered = sliceAt(event.getX(), event.getY());
                    setToolTipText(hovered == null ? null : tooltipFor(hovered));
                }
            });
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseExited(MouseEvent event) {
                    setToolTipText(null);
                }
            });
        }

        private void setSlices(List<ChartSlice> slices, BigDecimal totalHuf, boolean ready) {
            this.slices = List.copyOf(slices);
            this.totalHuf = totalHuf;
            this.ready = ready;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int diameter = Math.min(getWidth() - 48, getHeight() - 48);
                int x = (getWidth() - diameter) / 2;
                int y = (getHeight() - diameter) / 2;
                if (!ready || slices.isEmpty()) {
                    g.setColor(new Color(0xE5ECEE));
                    g.fillOval(x, y, diameter, diameter);
                } else {
                    double startAngle = 90;
                    for (ChartSlice slice : slices) {
                        if (slice.share() == null || slice.share().signum() <= 0) {
                            continue;
                        }
                        double extent = slice.share().doubleValue() * 360;
                        g.setColor(slice.color());
                        g.fill(new Arc2D.Double(x, y, diameter, diameter,
                                startAngle, -extent, Arc2D.PIE));
                        startAngle -= extent;
                    }
                }

                int hole = (int) (diameter * 0.58);
                int holeX = x + (diameter - hole) / 2;
                int holeY = y + (diameter - hole) / 2;
                g.setColor(getBackground() == null ? Color.WHITE : getBackground());
                g.fillOval(holeX, holeY, hole, hole);

                g.setColor(new Color(0x315B67));
                g.setFont(getFont().deriveFont(Font.PLAIN, 14f));
                String label = slices.isEmpty() ? "Nincs aktív tétel"
                        : ready ? "Teljes érték" : "EUR arány";
                drawCentered(g, label, getWidth() / 2, getHeight() / 2 - 8);
                if (!slices.isEmpty()) {
                    g.setFont(getFont().deriveFont(Font.BOLD, 16f));
                    String value = ready ? hufFormat.format(totalHuf) + " Ft" : "MNB árfolyam szükséges";
                    drawCentered(g, value, getWidth() / 2, getHeight() / 2 + 16);
                }
            } finally {
                g.dispose();
            }
        }

        private void drawCentered(Graphics2D g, String text, int centerX, int baselineY) {
            FontMetrics metrics = g.getFontMetrics();
            g.drawString(text, centerX - metrics.stringWidth(text) / 2, baselineY);
        }

        private ChartSlice sliceAt(int mouseX, int mouseY) {
            if (!ready || slices.isEmpty()) {
                return null;
            }
            int diameter = Math.min(getWidth() - 48, getHeight() - 48);
            int centerX = getWidth() / 2;
            int centerY = getHeight() / 2;
            double dx = mouseX - centerX;
            double dy = mouseY - centerY;
            double radius = Math.hypot(dx, dy);
            if (radius < diameter * 0.29 || radius > diameter / 2.0) {
                return null;
            }

            double angle = Math.toDegrees(Math.atan2(-dy, dx));
            if (angle < 0) {
                angle += 360;
            }
            double clockwiseFromTop = (90 - angle + 360) % 360;
            double cumulativeExtent = 0;
            for (ChartSlice slice : slices) {
                if (slice.share() == null || slice.share().signum() <= 0) {
                    continue;
                }
                double extent = slice.share().doubleValue() * 360;
                if (clockwiseFromTop >= cumulativeExtent
                        && clockwiseFromTop < cumulativeExtent + extent) {
                    return slice;
                }
                cumulativeExtent += extent;
            }
            return null;
        }

        private String tooltipFor(ChartSlice slice) {
            return "<html><b>" + slice.label() + "</b><br>"
                    + "Arány: " + percentFormat.format(slice.share()) + "<br>"
                    + "Érték: " + formatAmount(slice.amount(), slice.currency()) + "<br>"
                    + "HUF-érték: " + hufFormat.format(slice.hufValue()) + " Ft</html>";
        }
    }
}
