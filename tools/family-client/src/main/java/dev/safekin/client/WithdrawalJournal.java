package dev.safekin.client;

import java.io.IOException;
import java.util.Objects;
import java.util.UUID;

/** One pending restriction. No session, invitation, readings, content keys or arbitrary request path. */
public interface WithdrawalJournal {
    enum Scope {
        GRANT,
        PUBLISHING
    }

    record Pending(UUID owner, UUID device, Scope scope, UUID grant) {
        public Pending {
            Objects.requireNonNull(owner);
            Objects.requireNonNull(device);
            Objects.requireNonNull(scope);
            if ((scope == Scope.GRANT) != (grant != null)) {
                throw new IllegalArgumentException("A grant withdrawal needs exactly one grant.");
            }
        }

        String path() {
            return scope == Scope.GRANT ? "/me/grants/" + grant : "/me/upload-policy";
        }

        @Override
        public String toString() {
            return "Pending withdrawal";
        }
    }

    /** Return null only for an empty journal. Unreadable state must block new enrollment. */
    Pending read() throws IOException;

    /** Repeating the same command is allowed. A different command must never replace it. */
    void save(Pending request) throws IOException;

    /** Called only after validating the service response for this exact request. */
    void confirmed(Pending request) throws IOException;
}
