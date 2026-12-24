package hu.portfolio.bond;

import com.formdev.flatlaf.FlatLightLaf;
import hu.portfolio.bond.ui.MainFrame;

import javax.swing.*;

public class Main {
    public static void main(String[] args) {
        FlatLightLaf.setup();
        SwingUtilities.invokeLater(() -> {
            MainFrame frame = new MainFrame();
            frame.setVisible(true);
            frame.showFirstRunInfo();
        });
    }
}
