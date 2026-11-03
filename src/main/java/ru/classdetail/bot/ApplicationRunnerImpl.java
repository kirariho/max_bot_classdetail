package ru.classdetail.bot;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import ru.classdetail.bot.max.MaxBotApiPing;
import ru.classdetail.bot.max.service.polling.PollingService;

@Slf4j
@Component
public class ApplicationRunnerImpl implements ApplicationRunner {

    private final MaxBotApiPing ping;
    private final PollingService pollingService;
    private final TaskExecutor pollingExecutor;

    public ApplicationRunnerImpl(
            MaxBotApiPing ping,
            PollingService pollingService,
            TaskExecutor pollingExecutor
    ) {
        this.ping = ping;
        this.pollingService = pollingService;
        this.pollingExecutor = pollingExecutor;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {

        ping.ping();

        log.info("Проверка MAX API пройдена. Запуск polling-задачи");

        pollingExecutor.execute(pollingService::poll);
    }
}
