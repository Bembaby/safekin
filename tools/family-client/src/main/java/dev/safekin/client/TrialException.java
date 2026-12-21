package dev.safekin.client;

/** Deliberately excludes the original URI, response and credentials. */
public final class TrialException extends RuntimeException {
    private final int status;

    TrialException(String text) {
        super(text, null, false, false);
        status = 0;
    }

    TrialException(int status) {
        super(
                switch (status) {
                    case 401 -> "Sign in again, then review and repeat the action.";
                    case 403 -> "This device is not authorized. Check your test account.";
                    case 404 -> "This request is no longer available.";
                    case 409, 412, 428 -> "The trial changed. Refresh the request before trying again.";
                    case 429 -> "Please wait a minute before trying again.";
                    default -> "The server did not accept the request. Check your trial session.";
                },
                null,
                false,
                false);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
