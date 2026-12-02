package ru.classdetail.bot;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import ru.classdetail.bot.max.MaxBotApiPing;
import ru.classdetail.bot.max.config.MaxProperties;
import ru.classdetail.bot.max.service.polling.PollingService;

/**
 * Проверяет доступ к MAX API и выбирает транспорт событий.
 *
 * Long Polling стартует только когда Webhook выключен: MAX не допускает
 * одновременное использование обоих режимов, а приёмник webhook
 * уже поднят контроллером.
 */
@Slf4j
@Component
public class ApplicationRunnerImpl implements ApplicationRunner {

    private final MaxBotApiPing ping;
    private final PollingService pollingService;
    private final TaskExecutor pollingExecutor;
    private final MaxProperties maxProperties;

    public ApplicationRunnerImpl(
            MaxBotApiPing ping,
            PollingService pollingService,
            TaskExecutor pollingExecutor,
            MaxProperties maxProperties
    ) {
        this.ping = ping;
        this.pollingService = pollingService;
        this.pollingExecutor = pollingExecutor;
        this.maxProperties = maxProperties;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {

        ping.ping();

        log.info("Проверка MAX API пройдена.");

        MaxProperties.Webhook webhook = maxProperties.getWebhook();

        if (webhook != null && webhook.isEnabled()) {
            log.info(
                    "Активен режим Webhook. Long Polling не запускается. url={}",
                    webhook.getUrl()
            );
            return;
        }

        log.info("Активен режим Long Polling. Запуск polling-задачи.");

        pollingExecutor.execute(pollingService::poll);
    }
}
