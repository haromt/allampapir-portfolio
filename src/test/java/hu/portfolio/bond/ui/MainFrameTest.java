package hu.portfolio.bond.ui;

import org.junit.Test;

import javax.swing.table.DefaultTableModel;
import java.math.BigDecimal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class MainFrameTest {
    @Test
    public void cashBalanceIsShownAsCurrencyPositionUnlessItIsZero() {
        DefaultTableModel model = new DefaultTableModel(0, 9);

        MainFrame.appendCashBalanceRow(model, new BigDecimal("330.00"));
        MainFrame.appendCashBalanceRow(model, BigDecimal.ZERO);

        assertEquals(1, model.getRowCount());
        assertEquals("Pénzegyenleg", model.getValueAt(0, 0));
        assertEquals("Készpénz", model.getValueAt(0, 1));
        assertNull(model.getValueAt(0, 2));
        assertEquals(new BigDecimal("330.00"), model.getValueAt(0, 3));
        assertEquals(new BigDecimal("330.00"), model.getValueAt(0, 6));
        assertEquals(new BigDecimal("330.00"), model.getValueAt(0, 8));
    }
}
