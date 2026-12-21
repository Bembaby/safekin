package dev.safekin.publisher;

import dev.safekin.client.TrialTargets;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Open only the interactive trial's fixed Windows destinations. No URL or credential in arguments. */
enum TrialBrowser {
    WEARER("Wearer"),
    CAREGIVER("Caregiver");

    private final String role;

    TrialBrowser(String role) {
        this.role = role;
    }

    static boolean hosted() {
        return TrialTargets.HOSTED;
    }

    List<String> command(Path windows, Path root) {
        return List.of(
                windows.resolve("System32/WindowsPowerShell/v1.0/powershell.exe").toString(),
                "-NoProfile",
                "-NonInteractive",
                "-WindowStyle",
                "Hidden",
                "-ExecutionPolicy",
                "RemoteSigned",
                "-File",
                root.resolve(hosted() ? "infra/staging/DesktopBrowser.ps1" : "infra/local/DesktopBrowser.ps1")
                        .toString(),
                "-Role",
                role);
    }

    void open() throws IOException, InterruptedException {
        String windows = System.getenv("SystemRoot");
        if (windows == null) throw new IOException("Use the Windows test launcher");
        var launch =
                new ProcessBuilder(command(Path.of(windows), Path.of("").toAbsolutePath()))
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start();
        try {
            if (!launch.waitFor(30, TimeUnit.SECONDS) || launch.exitValue() != 0)
                throw new IOException("Could not verify the trial window");
        } finally {
            if (launch.isAlive()) launch.destroy();
        }
    }
}
