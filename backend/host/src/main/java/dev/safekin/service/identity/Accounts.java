package dev.safekin.service.identity;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface Accounts extends Repository<Account, UUID> {
    @Modifying
    @Query(
            value =
                    """
                    insert into identity.accounts(id,principal_hash,created_at) values (:id,:digest,:now)
                    on conflict (principal_hash) do nothing
                    """,
            nativeQuery = true)
    void registerIfNew(UUID id, String digest, Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Account findByPrincipalHash(String digest);
}
