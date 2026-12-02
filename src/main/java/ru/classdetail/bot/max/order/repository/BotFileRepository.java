package ru.classdetail.bot.max.order.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.classdetail.bot.max.order.model.BotFile;

import java.util.Optional;

public interface BotFileRepository extends JpaRepository<BotFile, Integer> {
    Optional<BotFile> findByStoredFileId(Long storedFile);

    @Modifying
    @Query("delete from BotFile f where f.storedFile.id = :storedFileId")
    int deleteByStoredFileId(@Param("storedFileId") Long storedFileId);
}
