package dev.safekin.lab.delivery;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/lab/v1")
class LabController {
    private final GrantService service;

    LabController(GrantService service) {
        this.service = service;
    }

    record SessionInfo(String csrf) {}

    @GetMapping("/session")
    SessionInfo start(HttpSession session, CsrfToken csrf) {
        synchronized (session) {
            if (session.getAttribute("sandbox") == null) {
                session.setAttribute("sandbox", UUID.randomUUID());
            }
        }
        return new SessionInfo(csrf.getToken());
    }

    @PostMapping(value = "/grants", consumes = "application/json")
    GrantService.Receipt publish(
            @SessionAttribute("sandbox") UUID owner, @Valid @RequestBody Delivery delivery) {
        return service.publish(owner, delivery);
    }

    @GetMapping("/grants/{grantId}")
    Delivery read(@SessionAttribute("sandbox") UUID owner, @PathVariable UUID grantId) {
        return service.read(owner, grantId);
    }

    @DeleteMapping("/grants/{grantId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdraw(@SessionAttribute("sandbox") UUID owner, @PathVariable UUID grantId) {
        service.withdraw(owner, grantId);
    }
}

@RestControllerAdvice
class LabErrors {
    @ExceptionHandler(Exception.class)
    ProblemDetail failure(Exception error) {
        var status =
                error instanceof ErrorResponse response
                        ? response.getStatusCode()
                        : error instanceof org.springframework.http.converter.HttpMessageNotReadableException
                                ? HttpStatus.BAD_REQUEST
                                : HttpStatus.INTERNAL_SERVER_ERROR;
        var problem = ProblemDetail.forStatus(status);
        problem.setProperty(
                "code",
                switch (status.value()) {
                    case 404 -> "UNAVAILABLE";
                    case 409 -> "DELIVERY_CONFLICT";
                    case 500 -> "LAB_FAILURE";
                    default -> "INVALID_REQUEST";
                });
        problem.setProperty("requestId", UUID.randomUUID());
        return problem;
    }
}
