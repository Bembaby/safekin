package dev.safekin.publisher;

import com.formdev.flatlaf.FlatLightLaf;
import dev.safekin.client.TrialSender;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.*;

public final class TrialPublisher {
    private TrialPublisher() {}

    static void theme() {
        FlatLightLaf.setup();
        UIManager.put("defaultFont", new Font("Segoe UI", Font.PLAIN, 16));
        UIManager.put("Button.arc", 16);
        UIManager.put("Component.arc", 14);
        UIManager.put("TextComponent.arc", 14);
        UIManager.put("Component.focusColor", new Color(0x007F75));
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 0) throw new IllegalArgumentException("Use the local family launcher");
        final TrialSender sender;
        try {
            sender = TrialSender.desktop();
        } catch (java.io.IOException unavailable) {
            JOptionPane.showMessageDialog(
                    null,
                    "Check the computer clock and connection, then reopen the sender.",
                    "SafeKin staging unavailable",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        SwingUtilities.invokeLater(() -> {
            theme();
            var frame = new JFrame("SafeKin | Test sender");
            var panel = new SenderPanel(sender);
            frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            frame.addWindowListener(
                    new WindowAdapter() {
                        @Override
                        public void windowClosing(WindowEvent event) {
                            if (!panel.mayClose()) return;
                            frame.dispose();
                            Thread.ofPlatform().name("publisher-signout").start(sender::close);
                        }
                    });
            var scroll =
                    new JScrollPane(
                            panel,
                            ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
            scroll.setBorder(null);
            scroll.getVerticalScrollBar().setUnitIncrement(18);
            frame.setContentPane(scroll);
            var screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            frame.setSize(Math.min(610, screen.width), Math.min(804, screen.height));
            frame.setLocation(
                    screen.x + Math.min(40, Math.max(0, screen.width - frame.getWidth())),
                    screen.y + Math.max(0, (screen.height - frame.getHeight()) / 2));
            frame.setVisible(true);
            panel.focusAction();
        });
    }
}
