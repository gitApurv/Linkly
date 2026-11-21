package com.linkly.repository;

import com.linkly.domain.Link;
import com.linkly.domain.LinkStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface LinkRepository extends JpaRepository<Link, UUID> {

    Optional<Link> findByShortCode(String shortCode);

    Optional<Link> findByShortCodeAndStatus(String shortCode, LinkStatus status);

    boolean existsByShortCode(String shortCode);

    @Modifying
    @Query(value = """
            UPDATE links
            SET status = 'EXPIRED', updated_at = NOW()
            WHERE id IN (
                SELECT id FROM links
                WHERE status = 'ACTIVE'
                  AND (
                      (expires_at IS NOT NULL AND expires_at < NOW())
                      OR (max_clicks IS NOT NULL AND click_count >= max_clicks)
                  )
                LIMIT :limit
                FOR UPDATE SKIP LOCKED
            )
            """, nativeQuery = true)
    int expireLinksBatch(@Param("limit") int limit);

    @Modifying
    @Query("UPDATE Link l SET l.clickCount = l.clickCount + :delta, l.updatedAt = CURRENT_TIMESTAMP WHERE l.id = :id")
    int incrementClickCount(@Param("id") UUID id, @Param("delta") long delta);
}
