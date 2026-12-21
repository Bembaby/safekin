package dev.safekin.publisher;

import static dev.safekin.client.TrialTargets.HOSTED;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import dev.safekin.client.TrialException;
import dev.safekin.client.TrialSender;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class SenderPanel extends JPanel {
    private static final Color BG = new Color(0xF4F8F5),
            INK = new Color(0x142F36),
            TEAL = new Color(0x075F58),
            SLATE = new Color(0x435C62),
            RED = new Color(0x981F32);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.US);
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("h:mm a z", Locale.US).withZone(ZoneId.of(WireZone.EAST));

    private static final class WireZone {
        static final String EAST = "America/New_York";
    }

    private final TrialSender sender;
    private final JCheckBox steps = choice("Combined daily steps");
    private final JCheckBox sleep = choice("Recorded sleep session time");
    private final JComboBox<String> length = new JComboBox<>(new String[] {"7 days", "14 days", "30 days"});
    private final JPanel page = new JPanel();
    private final JTextArea feedback = text("", 16, TEAL);
    private JButton first;
    private boolean busy;

    SenderPanel(TrialSender sender) {
        this.sender = sender;
        setLayout(new BorderLayout());
        setBackground(BG);
        var heading = new JPanel(new BorderLayout(18, 0));
        heading.setBackground(TEAL);
        heading.setBorder(new EmptyBorder(22, 28, 22, 28));
        heading.add(title("SafeKin", 24, Color.WHITE), BorderLayout.WEST);
        heading.add(
                title(
                        HOSTED ? "Fictional phone  /  Hosted trial" : "Fictional phone  /  Local trial",
                        15,
                        Color.WHITE),
                BorderLayout.EAST);
        add(heading, BorderLayout.NORTH);
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.setBackground(BG);
        page.setBorder(new EmptyBorder(23, 28, 20, 28));
        add(page, BorderLayout.CENTER);
        var footer =
                text(
                        "Synthetic data only. No alerts or medical decisions.\nClosing this window discards the sender’s private keys.",
                        14,
                        SLATE);
        footer.setBorder(new EmptyBorder(14, 28, 20, 28));
        add(footer, BorderLayout.SOUTH);
        length.setSelectedIndex(1);
        length.getAccessibleContext().setAccessibleName("Closed days");
        render("", false);
    }

    private static JTextArea text(String value, int size, Color color) {
        var t = new JTextArea(value);
        t.setEditable(false);
        t.setOpaque(false);
        t.setFocusable(false);
        t.setLineWrap(true);
        t.setWrapStyleWord(true);
        t.setForeground(color);
        t.setFont(new Font("Segoe UI", Font.PLAIN, size));
        t.setColumns(43);
        t.setBorder(null);
        return t;
    }

    private static JCheckBox choice(String name) {
        var field = new JCheckBox(name, true);
        field.setOpaque(false);
        field.setForeground(INK);
        field.setPreferredSize(new Dimension(440, 36));
        return field;
    }

    private static JLabel title(String label, int size, Color color) {
        var t = new JLabel(label);
        t.setFont(new Font("Segoe UI", Font.BOLD, size));
        t.setForeground(color);
        return t;
    }

    private void row(JComponent item, int height) {
        item.setAlignmentX(LEFT_ALIGNMENT);
        item.setMaximumSize(new Dimension(Short.MAX_VALUE, height));
        item.setPreferredSize(new Dimension(484, height));
        item.setMinimumSize(new Dimension(390, height));
        page.add(item);
    }

    private void gap(int space) {
        page.add(Box.createVerticalStrut(space));
    }

    private void intro(String stage, String heading, String detail) {
        row(title(stage, 14, TEAL), 24);
        gap(6);
        row(title(heading, 25, INK), 38);
        gap(6);
        row(text(detail, 16, SLATE), 66);
        gap(10);
    }

    private JButton button(String label, Runnable action, Color color, boolean filled) {
        var control = new JButton(label);
        control.setForeground(filled ? Color.WHITE : color);
        control.setBackground(filled ? color : Color.WHITE);
        control.setFont(new Font("Segoe UI", Font.BOLD, 16));
        control.setFocusPainted(true);
        control.addActionListener(event -> {
            if (!busy) action.run();
        });
        if (first == null) first = control;
        row(control, 46);
        gap(10);
        return control;
    }

    private void primary(String name, Work work) {
        button(name, () -> run(work), TEAL, true);
    }

    private void secondary(String name, Work work) {
        button(name, () -> run(work), TEAL, false);
    }

    private void stop(String name, boolean erase) {
        button(
                name,
                () -> {
                    String question =
                            erase
                                    ? "End all outgoing access and remove the published fictional records?"
                                    : "End this caregiver’s access and remove its wrapped keys?";
                    if (JOptionPane.showConfirmDialog(
                                    this,
                                    question,
                                    name,
                                    JOptionPane.OK_CANCEL_OPTION,
                                    JOptionPane.WARNING_MESSAGE)
                            == JOptionPane.OK_OPTION) {
                        run(() -> {
                            if (erase) sender.stopAll();
                            else sender.revoke();
                            return "The server confirmed the withdrawal.";
                        });
                    }
                },
                RED,
                false);
    }

    private String signIn() throws Exception {
        try (var auth = new DesktopSignIn(sender)) {
            TrialBrowser.WEARER.open();
            auth.complete();
        }
        return "Signed in. Review the next step.";
    }

    void focusAction() {
        if (first != null) first.requestFocusInWindow();
    }

    boolean mayClose() {
        if (busy)
            return JOptionPane.showConfirmDialog(
                            this,
                            "A request is in progress. Its outcome may be unconfirmed. Close anyway?",
                            "Close test sender",
                            JOptionPane.OK_CANCEL_OPTION)
                    == JOptionPane.OK_OPTION;
        var state = sender.view().stage();
        if (state == TrialSender.Stage.STOPPED || state == TrialSender.Stage.SIGN_IN) return true;
        return JOptionPane.showConfirmDialog(
                        this,
                        "Closing discards the sender keys. Access stays open until revoked or expired.\n"
                                + (HOSTED
                                        ? "Revoke access before closing if you want sharing to end now. Close anyway?"
                                        : "Stop the family trial to reset the disposable server. Close the window?"),
                        "Close test sender",
                        JOptionPane.OK_CANCEL_OPTION,
                        JOptionPane.WARNING_MESSAGE)
                == JOptionPane.OK_OPTION;
    }

    private static String qrText(String digest) {
        return "safekin:trial:v1:" + digest;
    }

    private void comparison(TrialSender.View v) {
        var line = new JPanel(new BorderLayout(18, 2));
        line.setOpaque(false);
        try {
            var matrix = new QRCodeWriter().encode(qrText(v.comparison()), BarcodeFormat.QR_CODE, 126, 126);
            var image = new BufferedImage(126, 126, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 126; y++)
                for (int x = 0; x < 126; x++) image.setRGB(x, y, matrix.get(x, y) ? 0 : 0xffffff);
            var qr = new JLabel(new ImageIcon(image));
            qr.getAccessibleContext().setAccessibleName("Code printed alongside");
            line.add(qr, BorderLayout.WEST);
        } catch (Exception unavailable) {
            /* The full text remains available without a camera. */
        }
        var label =
                text(
                        "Caregiver "
                                + v.viewerLabel().toUpperCase(Locale.ROOT)
                                + "\n"
                                + v.comparison().replaceAll("(.{4})", "$1 "),
                        18,
                        INK);
        label.setFont(new Font("Monospaced", Font.BOLD, 17));
        label.setFocusable(true);
        label.getAccessibleContext().setAccessibleName("Full comparison code and caregiver");
        line.add(label, BorderLayout.CENTER);
        row(line, 134);
        gap(12);
    }

    private void render(String message, boolean error) {
        present(sender.view(), message, error);
    }

    void present(TrialSender.View view, String message, boolean error) {
        page.removeAll();
        first = null;
        String range =
                view.from() == null
                        ? ""
                        : DATE.format(LocalDate.parse(view.from()))
                                + " to "
                                + DATE.format(LocalDate.parse(view.to()));
        String scope =
                (view.steps() ? "Steps" : "")
                        + (view.steps() && view.sleep() ? " and " : "")
                        + (view.sleep() ? "sleep sessions" : "");
        String approval =
                view.expires() == null
                        ? ""
                        : scope
                                + " · "
                                + range
                                + "\nSharing expires at "
                                + TIME.format(Instant.parse(view.expires()))
                                + ".";
        if (view.pendingStop()) {
            intro(
                    "WITHDRAWAL PENDING",
                    "Check the withdrawal",
                    "Do not assume access has ended. Reconnect and confirm the withdrawal with the server.");
            if (view.erasing()) stop("Retry stop and remove records", true);
            else stop("Retry caregiver withdrawal", false);
        } else
            switch (view.stage()) {
                case SIGN_IN -> {
                    intro(
                            "01   /   WEARER",
                            "Sign in to the test sender",
                            "This window plays the part of the wearer’s phone. It only publishes fictional daily summaries.");
                    row(
                            text(
                                    HOSTED
                                            ? "Use the wearer row in Staging-Accounts.cmd. This test uses Railway and Vercel. Keep this window open."
                                            : "Use the wearer row from Test-Accounts.cmd in the Chrome window that opens at localhost:18880. Keep this sender open.",
                                    16,
                                    SLATE),
                            74);
                    gap(12);
                    primary("Sign in as wearer", this::signIn);
                }
                case CHOOSE -> {
                    intro(
                            "02   /   REVIEW",
                            "Choose what to share",
                            "Select completed days in New York time. Missing days stay blank. No notes, check-ins or individual readings are included.");
                    row(steps, 36);
                    row(sleep, 36);
                    gap(6);
                    row(title("Publish and retain", 15, SLATE), 25);
                    row(length, 42);
                    gap(10);
                    int count = Integer.parseInt(length.getSelectedItem().toString().split(" ")[0]);
                    var now = LocalDate.now(ZoneId.of(WireZone.EAST));
                    row(
                            text(
                                    DATE.format(now.minusDays(count))
                                            + " through "
                                            + DATE.format(now.minusDays(1))
                                            + "\n"
                                            + "One caregiver, one browser, one hour. The server can see dates, relationships and categories.",
                                    15,
                                    SLATE),
                            76);
                    gap(10);
                    for (var a : length.getActionListeners()) length.removeActionListener(a);
                    length.addActionListener(e -> {
                        if (!busy) render("", false);
                    });
                    primary(
                            "Create invitation",
                            () -> {
                                sender.invite(steps.isSelected(), sleep.isSelected(), count);
                                return "Invitation created.";
                            });
                }
                case INVITED -> {
                    intro("03   /   INVITE", "Give the caregiver this code", approval);
                    row(text("Select and copy the full code. It works once for 15 minutes.", 15, SLATE), 40);
                    var code = new JTextField(view.invitation());
                    code.setEditable(false);
                    code.setFont(new Font("Monospaced", Font.BOLD, 16));
                    code.getAccessibleContext().setAccessibleName("One-time invitation");
                    row(code, 46);
                    gap(12);
                    button(
                            "Copy invitation",
                            () -> {
                                code.selectAll();
                                code.copy();
                                feedback.setText(
                                        HOSTED
                                                ? "Code copied. Use it only at safekin-staging.vercel.app/family."
                                                : "Code copied. Use it only in the local caregiver view.");
                            },
                            TEAL,
                            false);
                    secondary(
                            "Open caregiver view",
                            () -> {
                                TrialBrowser.CAREGIVER.open();
                                return "Use the caregiver row in the separate Chrome window. Keep it open.";
                            });
                    primary(
                            "Check for request",
                            () ->
                                    sender.review()
                                            ? "Review both endpoints."
                                            : "No request yet. Use the code in the caregiver view first.");
                    stop("Cancel invitation and stop", true);
                }
                case COMPARE -> {
                    intro("04   /   COMPARE", "Check both screens in person", approval);
                    comparison(view);
                    row(
                            text(
                                    "Enter the full code from the caregiver screen. This sender approves only when it equals the code above.",
                                    16,
                                    SLATE),
                            56);
                    var entered = new JTextField();
                    entered.setFont(new Font("Monospaced", Font.PLAIN, 16));
                    entered.setToolTipText("Type or paste all 43 characters. Spaces are ignored.");
                    entered.getAccessibleContext().setAccessibleName("Code on the caregiver screen");
                    row(entered, 40);
                    gap(6);
                    var checked = new JCheckBox("I verified the person and dates");
                    checked.setOpaque(false);
                    row(checked, 38);
                    gap(8);
                    var approve =
                            button(
                                    "Approve and publish",
                                    () ->
                                            run(() -> {
                                                // The code comes from the other screen, never from this view.
                                                sender.approve(entered.getText());
                                                return "Encrypted delivery confirmed.";
                                            }),
                                    TEAL,
                                    true);
                    approve.setEnabled(false);
                    Runnable ready =
                            () ->
                                    approve.setEnabled(
                                            checked.isSelected()
                                                    && TrialSender.code(entered.getText()).length()
                                                            == TrialSender.CODE_LENGTH);
                    checked.addActionListener(e -> ready.run());
                    entered.getDocument()
                            .addDocumentListener(
                                    new javax.swing.event.DocumentListener() {
                                        @Override
                                        public void insertUpdate(javax.swing.event.DocumentEvent e) {
                                            ready.run();
                                        }

                                        @Override
                                        public void removeUpdate(javax.swing.event.DocumentEvent e) {
                                            ready.run();
                                        }

                                        @Override
                                        public void changedUpdate(javax.swing.event.DocumentEvent e) {
                                            ready.run();
                                        }
                                    });
                    stop("Reject request", false);
                }
                case CONTROLS -> {
                    intro(
                            "04   /   VERIFY",
                            "Delivery disabled",
                            "Sharing expired or changed. Your caregiver may still have access. You can still ask to end access or remove records.");
                    stop("Revoke caregiver access", false);
                    stop("Stop publishing and remove records", true);
                }
                case RESUME -> {
                    intro(
                            "04   /   VERIFY",
                            "Check the approval",
                            "The last response was interrupted. Verify current access before sending any encrypted records.");
                    primary(
                            "Check current sharing",
                            () -> {
                                sender.resume();
                                return "Checked the current request. Review the next step.";
                            });
                    stop("Revoke caregiver access", false);
                    stop("Stop publishing and remove records", true);
                }
                case ACTIVE -> {
                    intro("05   /   SHARING", "Caregiver access approved", approval);
                    row(
                            text(
                                    view.count() > 0
                                            ? view.count()
                                                    + " encrypted daily summaries delivered.\nCheck the caregiver view after each change."
                                            : "Delivery is incomplete. Retry before making another change.",
                                    16,
                                    INK),
                            60);
                    gap(6);
                    if (view.count() > 0) {
                        String metric = view.steps() ? "steps" : "sleep";
                        primary(
                                "Correct latest " + metric + " day",
                                () -> {
                                    sender.revise(false);
                                    return "The corrected summary is available.";
                                });
                        secondary(
                                "Withdraw latest " + metric + " day",
                                () -> {
                                    sender.revise(true);
                                    return "The server confirmed the day’s removal.";
                                });
                    } else
                        primary(
                                "Retry delivery",
                                () -> {
                                    sender.publish();
                                    return "Encrypted delivery confirmed.";
                                });
                    stop("Revoke caregiver access", false);
                    stop("Stop publishing and remove records", true);
                }
                case STOPPED -> {
                    intro(
                            "DONE   /   ACCESS ENDED",
                            "Sharing has ended",
                            "A caregiver can keep a copy they already saw. No further keys will be delivered from this window.");
                    row(
                            text(
                                    HOSTED
                                            ? "For another test, choose an unused wearer in Staging-Accounts.cmd and reopen Test-Staging.cmd. Old sharing stays closed."
                                            : "To repeat the full exercise, close this window and use Reset-Family.cmd. That resets the temporary accounts and fictional server records.",
                                    16,
                                    SLATE),
                            90);
                }
            }
        if (view.stage() != TrialSender.Stage.SIGN_IN && view.stage() != TrialSender.Stage.STOPPED)
            secondary("Sign in again", this::signIn);
        gap(4);
        feedback.setText(
                view.pendingStop()
                        ? "Pending. Your caregiver may still have access. Retry withdrawal."
                        : message);
        feedback.setForeground(error || view.pendingStop() ? RED : TEAL);
        row(feedback, 62);
        page.add(Box.createVerticalGlue());
        revalidate();
        repaint();
    }

    private interface Work {
        String execute() throws Exception;
    }

    private void run(Work task) {
        busy = true;
        for (Component item : page.getComponents())
            if (item instanceof AbstractButton || item instanceof JComboBox<?>) item.setEnabled(false);
        feedback.setForeground(TEAL);
        feedback.setText("Working. If the sign-in page opened, finish both steps in the browser.");
        Thread.ofVirtual()
                .name("publisher-operation")
                .start(() -> {
                    try {
                        String result = task.execute();
                        SwingUtilities.invokeLater(() -> finish(result, false));
                    } catch (Exception error) {
                        String safe =
                                error instanceof TrialException
                                        ? error.getMessage()
                                        : HOSTED
                                                ? "Unable to complete this step. Check your connection and try again."
                                                : "Unable to complete this step. Check that the local family service is running.";
                        SwingUtilities.invokeLater(() -> finish(safe, true));
                    }
                });
    }

    private void finish(String message, boolean error) {
        busy = false;
        render(message, error);
        focusAction();
    }
}
