package dev.safekin.service.identity;

import dev.safekin.service.ProviderLogout;
import dev.safekin.service.SessionLimits;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
class AccountController {
    record Enrollment(
            @NotNull UUID deviceId,
            @Valid @NotNull DeviceKey proofKey,
            @Valid @NotNull DeviceKey signingKey) {}

    private final Identity identity;
    private final Registration registration;
    private final Clock clock;
    private final ProviderLogout provider;

    AccountController(Identity identity, Registration registration, Clock clock, ProviderLogout provider) {
        this.identity = identity;
        this.registration = registration;
        this.clock = clock;
        this.provider = provider;
    }

    @GetMapping({"/api/v1/challenge", "/dashboard/api/v1/challenge"})
    DeviceProofs.Challenge challenge() {
        return identity.challenge();
    }

    @GetMapping("/dashboard/api/v1/me")
    Identity.Profile profile(CsrfToken token) {
        return identity.profile(token.getToken());
    }

    @GetMapping("/api/v1/me")
    Identity.Profile publisher() {
        return identity.profile(null);
    }

    @PostMapping("/api/v1/me/devices")
    ResponseEntity<Identity.Device> register(@Valid @RequestBody Enrollment request) {
        var device = registration.add(request);
        return ResponseEntity.created(URI.create("/api/v1/me/devices/" + device.deviceId())).body(device);
    }

    @GetMapping({"/api/v1/me/devices", "/dashboard/api/v1/owner/devices"})
    List<Identity.Device> devices() {
        return registration.active();
    }

    @PostMapping("/dashboard/api/v1/activity")
    ResponseEntity<Void> activity(HttpServletRequest request) {
        SessionLimits.activity(request, clock.instant());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/dashboard/api/v1/logout")
    ResponseEntity<Void> logout(
            HttpServletRequest request, HttpServletResponse response, Authentication auth) {
        // Before the local session goes, because it holds the provider's refresh token.
        provider.end(auth, request);
        new SecurityContextLogoutHandler().logout(request, response, auth);
        response.addHeader(
                "Set-Cookie", "__Host-safekin=; Max-Age=0; Path=/; HttpOnly; Secure; SameSite=Lax");
        return ResponseEntity.noContent().build();
    }
}

@Service
@Transactional
class Registration {
    private final Identity identity;

    Registration(Identity identity) {
        this.identity = identity;
    }

    Identity.Device add(AccountController.Enrollment request) {
        return identity.register(request.deviceId(), request.proofKey(), request.signingKey());
    }

    List<Identity.Device> active() {
        return identity.registered(identity.owner());
    }
}
