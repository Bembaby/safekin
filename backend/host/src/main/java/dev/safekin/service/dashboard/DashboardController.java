package dev.safekin.service.dashboard;

import dev.safekin.service.access.Terms.Scope;
import dev.safekin.service.history.Encrypted.*;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/dashboard/api/v1/grants/{grant}")
class DashboardController {
    private final Dashboard dashboard;
    private final Updates updates;

    DashboardController(Dashboard dashboard, Updates updates) {
        this.dashboard = dashboard;
        this.updates = updates;
    }

    private Dashboard.View view(UUID grant, String metric, String kind, LocalDate from, LocalDate to) {
        return new Dashboard.View(grant, new Scope(metric, kind, from, to));
    }

    @GetMapping("/records")
    Page page(
            @PathVariable UUID grant,
            @RequestParam String metric,
            @RequestParam String kind,
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "31") int limit) {
        return dashboard.page(view(grant, metric, kind, from, to), cursor, limit);
    }

    @GetMapping("/records/{id}")
    SharedRecord record(
            @PathVariable UUID grant,
            @PathVariable UUID id,
            @RequestParam String metric,
            @RequestParam String kind,
            @RequestParam LocalDate from,
            @RequestParam LocalDate to) {
        return dashboard.record(view(grant, metric, kind, from, to), id);
    }

    @GetMapping("/freshness")
    Freshness freshness(
            @PathVariable UUID grant,
            @RequestParam String metric,
            @RequestParam String kind,
            @RequestParam LocalDate from,
            @RequestParam LocalDate to) {
        return dashboard.freshness(view(grant, metric, kind, from, to));
    }

    @GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    ResponseEntity<SseEmitter> stream(
            @PathVariable UUID grant,
            @RequestParam String metric,
            @RequestParam String kind,
            @RequestParam LocalDate from,
            @RequestParam LocalDate to) {
        var source = dashboard.open(view(grant, metric, kind, from, to));
        return ResponseEntity.ok().header("X-Accel-Buffering", "no").body(updates.start(source));
    }
}
