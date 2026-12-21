package dev.safekin.service.sync;

import dev.safekin.service.sync.Delivery.*;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me")
class DeliveryController {
    private final DeliveryService delivery;

    DeliveryController(DeliveryService delivery) {
        this.delivery = delivery;
    }

    @PostMapping("/summary-batches")
    Receipt publish(@Valid @RequestBody Summary request, @RequestAttribute("safekin.digest") String hash) {
        return delivery.publish(request, hash);
    }

    @PostMapping("/grants/{grant}/key-envelopes")
    Receipt keys(
            @PathVariable UUID grant,
            @Valid @RequestBody Keys request,
            @RequestAttribute("safekin.digest") String hash) {
        return delivery.deliver(grant, request, hash);
    }

    @PostMapping("/sample-batches")
    void disabled() {
        delivery.rejectDetail();
    }
}
