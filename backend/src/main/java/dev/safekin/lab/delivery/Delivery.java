package dev.safekin.lab.delivery;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record Delivery(
        @NotNull UUID deliveryId,
        @NotNull @Pattern(regexp = "steps|sleep") String metric,
        @NotNull
                @Size(min = 64, max = 8192)
                @Pattern(
                        regexp = "[A-Za-z0-9_-]+\\.\\.[A-Za-z0-9_-]{16}\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]{22}")
                String ciphertext) {}
