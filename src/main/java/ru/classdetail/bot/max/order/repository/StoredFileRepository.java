package ru.classdetail.bot.max.order.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.classdetail.bot.max.order.model.StoredFile;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface StoredFileRepository extends JpaRepository<StoredFile, Long> {
    Optional<StoredFile> findFirstByOrderIdAndKind(Long orderId, String kind);

    @Query("""
    select f from StoredFile f
    where f.expiresAt is not null
      and f.expiresAt <= :now
    order by f.expiresAt asc
    """)
    List<StoredFile> findExpired(@Param("now") Instant now, Pageable pageable);
}
