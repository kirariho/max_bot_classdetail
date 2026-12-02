package ru.classdetail.bot.load;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Наблюдение за состоянием БД во время нагрузочного прогона.
 * Отдельный компонент, потому что тестам нужен доступ к данным
 * в обход сервисов — иначе не проверить отсутствие дублей.
 */
@Slf4j
@Component
public class LoadProbe {

    private final JdbcTemplate jdbcTemplate;

    public LoadProbe(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void report(String scenario, LoadResult result) {
        log.error("LOAD RESULT [{}] {}", scenario, result.summary());

        if (result.failures() > 0) {
            log.error("LOAD ERRORS [{}]\n{}", scenario, result.errorBreakdown());
        }
    }

    public int countUsersWithId(long maxUserId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from bot_user where max_user_id = ?",
                Integer.class,
                maxUserId
        );

        return count == null ? 0 : count;
    }

    public List<Long> registeredUserIds(long fromUserId) {
        return jdbcTemplate.queryForList(
                "select max_user_id from bot_user where max_user_id >= ? and status = 'REGISTERED'",
                Long.class,
                fromUserId
        );
    }

    public long countOrders() {
        Long count = jdbcTemplate.queryForObject(
                "select count(*) from bot_order",
                Long.class
        );

        return count == null ? 0L : count;
    }

    public long countStoredFiles() {
        Long count = jdbcTemplate.queryForObject(
                "select count(*) from stored_file",
                Long.class
        );

        return count == null ? 0L : count;
    }
}
