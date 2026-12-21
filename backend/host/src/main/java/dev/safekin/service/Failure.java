package dev.safekin.service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

/** Only fixed, reviewable codes cross the HTTP boundary. Never echo a rejected value. */
public final class Failure extends RuntimeException {
    private final int status;
    private final String code;

    private Failure(int status, String code) {
        super(code, null, false, false);
        this.status = status;
        this.code = code;
    }

    public static Failure malformed() {
        return new Failure(400, "malformed");
    }

    public static Failure unauthorized() {
        return new Failure(401, "authentication_required");
    }

    public static Failure reauthenticate() {
        return new Failure(401, "fresh_sign_in_required");
    }

    public static Failure denied() {
        return new Failure(403, "forbidden");
    }

    public static Failure concealed() {
        return new Failure(404, "unavailable");
    }

    public static Failure conflict() {
        return new Failure(409, "conflict");
    }

    public static Failure precondition(boolean absent) {
        return absent ? new Failure(428, "precondition_required") : new Failure(412, "stale_version");
    }

    public static Failure large() {
        return new Failure(413, "body_too_large");
    }

    public static Failure media() {
        return new Failure(415, "unsupported_media_type");
    }

    public static Failure invalid() {
        return new Failure(422, "invalid_content");
    }

    public static Failure limited() {
        return new Failure(429, "retry_later");
    }

    public static Failure busy() {
        return new Failure(503, "temporarily_unavailable");
    }

    public static Failure internal() {
        return new Failure(500, "request_failed");
    }

    public void write(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (response.isCommitted()) return;
        response.resetBuffer();
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-store");
        if (status == 429 || status == 503) response.setHeader(HttpHeaders.RETRY_AFTER, "60");
        response.getWriter()
                .write(
                        """
                        {"type":"urn:safekin:%s","title":"%s","status":%d,"code":"%s","requestId":"%s"}
                        """
                                .formatted(
                                        code,
                                        HttpStatus.valueOf(status).getReasonPhrase(),
                                        status,
                                        code,
                                        RequestSignals.reference(request)));
    }
}
