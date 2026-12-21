package dev.safekin.publisher;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.Headers;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrialBrowserTest {
    @Test
    void launcherPassesOnlyAFixedRoleToTheScript() {
        var root = Path.of("trial with spaces");
        var windows = Path.of("system");
        for (var role : TrialBrowser.values()) {
            var args = role.command(windows, root);
            assertEquals(
                    windows.resolve("System32/WindowsPowerShell/v1.0/powershell.exe").toString(),
                    args.getFirst());
            assertEquals(
                    root.resolve("infra/local/DesktopBrowser.ps1").toString(),
                    args.get(args.indexOf("-File") + 1));
            assertEquals(role == TrialBrowser.WEARER ? "Wearer" : "Caregiver", args.getLast());
            assertTrue(args.stream().noneMatch(s -> s.contains("://") || s.contains("?")));
        }
    }

    @Test
    void theLocalBrowserStartIsABodylessNavigationToOneExactAddress() {
        var headers = new Headers();
        headers.add("Host", "127.0.0.1:18882");
        var start = URI.create("/start");
        assertEquals("http://127.0.0.1:18882/start", DesktopSignIn.START);
        assertTrue(DesktopSignIn.validRequest("GET", headers, start));
        assertTrue(DesktopSignIn.browserStart(headers, start));
        assertFalse(DesktopSignIn.validRequest("POST", headers, start));
        for (String bad :
                List.of("//invalid.example/start", "http://127.0.0.1:18882/start", "/start#fragment")) {
            assertFalse(DesktopSignIn.validRequest("GET", headers, URI.create(bad)));
        }
        for (String bad : List.of("/start/", "/start?", "/start?next=other", "/%73tart")) {
            assertFalse(DesktopSignIn.browserStart(headers, URI.create(bad)));
        }
        for (String bad : List.of("Host", "Transfer-Encoding", "Content-Length", "Origin")) {
            headers.add(bad, "other");
            assertFalse(DesktopSignIn.validRequest("GET", headers, start));
            headers.remove(bad);
            headers.set("Host", "127.0.0.1:18882");
        }
        for (String bad : List.of("Referer", "Sec-Fetch-Site", "Sec-Fetch-Dest")) {
            headers.add(bad, "cross-site");
            assertFalse(DesktopSignIn.browserStart(headers, start));
            headers.remove(bad);
        }
    }
}
