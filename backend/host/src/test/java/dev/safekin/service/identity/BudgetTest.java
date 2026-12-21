package dev.safekin.service.identity;

import static org.assertj.core.api.Assertions.*;

import dev.safekin.service.Failure;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BudgetTest {
    @Test
    void aNoisyClientCannotConsumeTheBudgetForWithdrawalOrAnotherAccount() {
        var limits = new Budget(Clock.fixed(Instant.parse("2026-04-01T00:01:00Z"), ZoneOffset.UTC));
        var id = UUID.randomUUID();
        String invitations = "/api/v1/me/invitations";
        for (int i = 0; i < 8; i++) limits.count(id, "POST", invitations);
        assertThatThrownBy(() -> limits.count(id, "POST", invitations)).isInstanceOf(Failure.class);
        limits.count(UUID.randomUUID(), "POST", invitations);
        for (int i = 0; i < 360; i++) limits.count(id, "GET", invitations);
        assertThatThrownBy(() -> limits.count(id, "GET", invitations)).isInstanceOf(Failure.class);
        limits.count(id, "DELETE", invitations + "/" + UUID.randomUUID());
    }
}
