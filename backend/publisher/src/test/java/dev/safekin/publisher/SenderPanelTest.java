package dev.safekin.publisher;

import static org.junit.jupiter.api.Assertions.*;

import dev.safekin.client.TrialSender;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.junit.jupiter.api.Test;

class SenderPanelTest {
    @Test
    void stagesAreOperableAndOnlyTheChosenWithdrawalCanBeRetried() throws Exception {
        try (var sender = TrialSender.desktop()) {
            SwingUtilities.invokeAndWait(() -> {
                TrialPublisher.theme();
                var panel = new SenderPanel(sender);
                for (var stage : TrialSender.Stage.values()) {
                    inspect(panel, stage, false, false);
                }
                inspect(panel, TrialSender.Stage.ACTIVE, true, false);
                inspect(panel, TrialSender.Stage.ACTIVE, true, true);
            });
        }
    }

    private void inspect(SenderPanel panel, TrialSender.Stage stage, boolean pending, boolean erase) {
        var view =
                new TrialSender.View(
                        stage,
                        true,
                        "A".repeat(43),
                        "B".repeat(43),
                        "a0000001",
                        "c0000002",
                        "2026-11-30",
                        "2026-12-13",
                        "2026-12-14T17:42:00Z",
                        27,
                        true,
                        true,
                        pending,
                        erase,
                        null);
        panel.present(view, "", false);
        var width = 582;
        int height = Math.max(755, panel.getPreferredSize().height);
        panel.setSize(width, height);
        var buttons = new ArrayList<JButton>();
        layout(panel, buttons);
        var labels = buttons.stream().map(JButton::getText).toList();
        if (stage != TrialSender.Stage.STOPPED) assertFalse(buttons.isEmpty());
        if (pending) {
            assertEquals(
                    List.of(
                            erase ? "Retry stop and remove records" : "Retry caregiver withdrawal",
                            "Sign in again"),
                    labels);
        } else if (stage == TrialSender.Stage.COMPARE) {
            var approve =
                    buttons.stream()
                            .filter(b -> b.getText().equals("Approve and publish"))
                            .findFirst()
                            .orElseThrow();
            var code = find(panel, JTextField.class);
            var box = find(panel, JCheckBox.class);
            // The field is never filled with this sender's own code. It has to come from the browser.
            assertEquals("", code.getText());
            assertFalse(approve.isEnabled());
            box.doClick();
            assertFalse(approve.isEnabled());
            code.setText("C".repeat(42));
            assertFalse(approve.isEnabled());
            code.setText("CCCC ".repeat(10) + "CCC");
            assertTrue(approve.isEnabled());
            box.doClick();
            assertFalse(approve.isEnabled());
        }
        if ("1".equals(System.getenv("SAFEKIN_UI_REVIEW")) && System.getenv("LOCALAPPDATA") != null) {
            var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            var g = image.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            panel.printAll(g);
            g.dispose();
            String name =
                    pending ? (erase ? "erase" : "revoke") : stage.name().toLowerCase(java.util.Locale.ROOT);
            try {
                var dest = Path.of(System.getenv("LOCALAPPDATA"), "SafeKin", "run", "swing-" + name + ".png");
                java.nio.file.Files.createDirectories(dest.getParent());
                assertTrue(ImageIO.write(image, "png", dest.toFile()));
            } catch (Exception failed) {
                fail("Could not save synthetic UI review output");
            }
        }
    }

    private static <T extends JComponent> T find(Container parent, Class<T> type) {
        for (var item : parent.getComponents()) {
            if (type.isInstance(item)) return type.cast(item);
            if (item instanceof Container inner) {
                T found = find(inner, type);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void layout(Container parent, List<JButton> buttons) {
        parent.doLayout();
        for (var item : parent.getComponents()) {
            if (item instanceof JButton button && !button.getText().isEmpty()) {
                buttons.add(button);
                assertTrue(button.getHeight() >= 44);
                assertTrue(
                        button.getWidth()
                                > button.getFontMetrics(button.getFont()).stringWidth(button.getText()) + 20);
            }
            if (item instanceof JPanel p) layout(p, buttons);
        }
    }
}
