package com.dailyforge.identity.repo;

import com.dailyforge.identity.domain.RefreshToken;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /**
     * The token, locked until the rotation commits: two refreshes of one token at once run
     * one after the other, so the second sees it already rotated instead of both minting a
     * live successor.
     */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select t from RefreshToken t where t.tokenHash = :tokenHash")
    Optional<RefreshToken> findForRotation(@org.springframework.data.repository.query.Param("tokenHash") String tokenHash);

    List<RefreshToken> findAllByUserIdAndRevokedAtIsNull(UUID userId);

    /** Housekeeping: expired tokens are dead weight, not history worth keeping. */
    void deleteByExpiresAtBefore(Instant cutoff);
}
