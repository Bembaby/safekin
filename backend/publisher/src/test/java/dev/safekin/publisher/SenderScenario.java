package dev.safekin.publisher;

import dev.safekin.client.TrialSender;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Real Java sender and independent browser running in two processes. No credentials in logs or command
 * arguments.
 */
public final class SenderScenario {
    public static void main(String[] args) throws Exception {
        boolean hosted = "1".equals(System.getenv("SAFEKIN_HOSTED_CHECK"));
        boolean local = "1".equals(System.getenv("SAFEKIN_ISOLATED_TRIAL"));
        if (hosted != TrialBrowser.hosted() || hosted == local)
            throw new IllegalStateException("Use a matching, isolated test deployment");
        String script =
                hosted || "1".equals(System.getenv("SAFEKIN_UI_TRIAL"))
                        ? "trial/verify-ui.mjs"
                        : "trial/verify-sender.mjs";
        Process browser =
                new ProcessBuilder("node", script).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        var interruptions = script.endsWith("verify-sender.mjs") ? new InterruptedWrites() : null;
        try (var sender = interruptions == null ? TrialSender.desktop() : interruptions.start();
                var in = browser.inputReader(StandardCharsets.UTF_8);
                var out = browser.outputWriter(StandardCharsets.UTF_8)) {
            try (var login = new DesktopSignIn(sender)) {
                signal(out, DesktopSignIn.START);
                login.complete();
            }
            System.out.println("Sender identity verified");
            sender.invite(true, true, 14);
            signal(out, sender.view().invitation());
            var fingerprint = next(browser, in);
            if (!sender.review()) throw new AssertionError("Missing request");
            // Each side confirms with the code the other one displayed.
            signal(out, sender.view().comparison());
            expect(browser, in, "paired");
            try {
                sender.approve(fingerprint.substring(1) + "A");
                throw new AssertionError("Approved a different code");
            } catch (dev.safekin.client.TrialException mismatch) {
                if (sender.view().stage() != TrialSender.Stage.COMPARE) throw mismatch;
            }
            if (interruptions == null) sender.approve(fingerprint);
            else interruptions.confirmAfterInterruptedWrites(sender, fingerprint);
            System.out.println("Dual-metric publication delivered");
            signal(out, "ready");
            expect(browser, in, "correct");
            sender.revise(false);
            signal(out, "revised");
            expect(browser, in, "remove");
            sender.revise(true);
            signal(out, "removed");
            expect(browser, in, "revoke");
            sender.revoke();
            signal(out, "revoked");
            expect(browser, in, "done");
            if (!browser.waitFor(20, TimeUnit.SECONDS) || browser.exitValue() != 0)
                throw new AssertionError("Viewer check failed");
            System.out.println("PASS. Java publisher and browser interoperate.");
        } finally {
            if (browser.isAlive()) browser.destroy();
        }
    }

    private static void signal(Writer out, String value) throws IOException {
        out.write(value + "\n");
        out.flush();
    }

    private static void expect(Process child, BufferedReader in, String expected) throws Exception {
        if (!expected.equals(next(child, in))) throw new AssertionError("Unexpected verification step");
    }

    private static String next(Process child, BufferedReader in) throws Exception {
        boolean extended = TrialBrowser.hosted() && "1".equals(System.getenv("SAFEKIN_STAGING_SOAK"));
        long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(extended ? 245 : 75);
        while (!in.ready() && child.isAlive() && System.nanoTime() < timeout) Thread.sleep(30);
        if (!in.ready()) {
            if (!child.isAlive()) throw new AssertionError("Viewer exited before the next step");
            throw new AssertionError("Viewer timed out");
        }
        return in.readLine();
    }
}
