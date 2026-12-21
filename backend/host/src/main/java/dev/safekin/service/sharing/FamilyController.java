package dev.safekin.service.sharing;

import dev.safekin.service.access.Terms;
import dev.safekin.service.access.Terms.*;
import dev.safekin.service.identity.DeviceKey;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
class FamilyController {
    record Redeem(
            @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String code,
            @NotNull UUID deviceId,
            @NotNull @Valid DeviceKey proofKey,
            @NotNull @Valid DeviceKey wrappingKey,
            @NotNull @Pattern(regexp = Terms.NOTICE) String notice) {}

    private static final String ME = "/api/v1/me";
    private static final String WEB = "/dashboard/api/v1";
    private static final String OWNER = WEB + "/owner";
    private final FamilyService family;

    FamilyController(FamilyService family) {
        this.family = family;
    }

    @GetMapping(ME + "/upload-policy")
    ResponseEntity<Policy> policy() {
        var p = family.current();
        return ResponseEntity.ok().eTag(p.etag()).body(p);
    }

    @PutMapping(ME + "/upload-policy")
    ResponseEntity<Policy> configure(
            @RequestHeader(value = "If-Match", required = false) String tag,
            @RequestBody @Valid PolicyChange change) {
        var p = family.configure(tag, change);
        return ResponseEntity.ok().eTag(p.etag()).body(p);
    }

    @PostMapping(ME + "/invitations")
    ResponseEntity<Invitation> invite(@RequestBody @Valid InviteRequest request) {
        var result = family.invite(request);
        return ResponseEntity.created(URI.create(ME + "/invitations/" + result.invitationId())).body(result);
    }

    @GetMapping(ME + "/invitations")
    List<Invitation> invitations() {
        return family.invitations();
    }

    @DeleteMapping(ME + "/invitations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(@PathVariable UUID id) {
        family.cancel(id);
    }

    @PostMapping(WEB + "/invitations/redeem")
    ResponseEntity<Grant> redeem(@Valid @RequestBody Redeem request) {
        var grant = family.redeem(request);
        return ResponseEntity.created(URI.create(WEB + "/grants/" + grant.grantId())).body(grant);
    }

    @GetMapping(WEB + "/grants")
    List<Grant> incoming() {
        return family.incoming();
    }

    @GetMapping({ME + "/grants", OWNER + "/grants"})
    List<Grant> outgoing() {
        return family.outgoing();
    }

    @GetMapping(ME + "/grants/{id}")
    ResponseEntity<Grant> details(@PathVariable UUID id) {
        return tagged(family.outgoing(id));
    }

    @PostMapping(ME + "/grants/{id}/approve")
    ResponseEntity<Grant> approve(@PathVariable UUID id, @RequestBody @Valid Confirm request) {
        return tagged(family.approve(id, request));
    }

    @PutMapping(ME + "/grants/{id}")
    ResponseEntity<Grant> narrow(
            @PathVariable UUID id,
            @RequestHeader(value = "If-Match", required = false) String tag,
            @RequestBody @Valid Narrow change) {
        return tagged(family.narrow(id, tag, change));
    }

    private ResponseEntity<Grant> tagged(Grant grant) {
        return ResponseEntity.ok().eTag(grant.etag()).body(grant);
    }

    @DeleteMapping({ME + "/grants/{id}", OWNER + "/grants/{id}"})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@PathVariable UUID id) {
        family.revoke(id);
    }

    @DeleteMapping({ME + "/devices/{id}", OWNER + "/devices/{id}"})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disable(@PathVariable UUID id) {
        family.disable(id);
    }

    @DeleteMapping({ME + "/upload-policy", OWNER + "/upload-policy"})
    @ResponseStatus(HttpStatus.ACCEPTED)
    FamilyService.Erasure stop() {
        return family.stop();
    }

    @DeleteMapping({ME, OWNER + "/account"})
    @ResponseStatus(HttpStatus.ACCEPTED)
    FamilyService.Erasure close() {
        return family.delete();
    }
}
