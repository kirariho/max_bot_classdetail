package ru.classdetail.bot.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.classdetail.bot.model.BotUser;

import java.util.Optional;

public interface BotUserRepository extends JpaRepository<BotUser, Long> {
    Optional<BotUser> findByMaxUserId(Long maxUserId);
}
