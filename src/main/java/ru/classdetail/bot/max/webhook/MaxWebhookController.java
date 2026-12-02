package ru.classdetail.bot.max.webhook;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.classdetail.bot.client.model.Update;
import ru.classdetail.bot.max.service.handler.UpdateHandler;

/**
 * Принимает события MAX через Webhook.
 *
 * Контракт с платформой: за 30 секунд нужно вернуть 200 OK.
 * Тяжёлая логика (обращение к 1С, выгрузка файлов) выполняется после
 * ответа в отдельном пуле, иначе MAX посчитает доставку неудачной
 * и начнёт повторять запросы с растущими интервалами.
 *
 * Десериализация сделана через ObjectMapper Jackson 2 — тот же,
 * что объявлен в JacksonConfig, поэтому полиморфный Update
 * (по полю update_type) разбирается корректно.
 */
@Slf4j
@RestController
@RequestMapping("/max/webhook")
@ConditionalOnProperty(
        prefix = "max.webhook",
        name = "enabled",
        havingValue = "true"
)
public class MaxWebhookController {

    private final ObjectMapper objectMapper;
    private final UpdateHandler updateHandler;
    private final WebhookUpdateDispatcher dispatcher;

    public MaxWebhookController(
            ObjectMapper objectMapper,
            UpdateHandler updateHandler,
            WebhookUpdateDispatcher dispatcher) {
        this.objectMapper = objectMapper;
        this.updateHandler = updateHandler;
        this.dispatcher = dispatcher;
    }

    @PostMapping
    public ResponseEntity<Void> receive(
            @RequestBody(required = false) byte[] body
    ) {
        if (body == null || body.length == 0) {
            log.warn("Получен пустой webhook-запрос от MAX.");
            return ResponseEntity.ok().build();
        }

        Update update;

        try {
            update = objectMapper.readValue(body, Update.class);
        } catch (Exception e) {
            /*
             * Некорректный JSON не даст успеха при повторе, поэтому
             * подтверждаем доставку и просто фиксируем факт в логах.
             */
            log.error(
                    "Не удалось разобрать webhook-payload от MAX. Размер: {}",
                    body.length,
                    e
            );
            return ResponseEntity.ok().build();
        }

        if (update == null) {
            log.warn("Webhook-payload от MAX не содержит объекта Update.");
            return ResponseEntity.ok().build();
        }

        log.info(
                "Получено webhook-обновление MAX. updateType={}",
                update.getUpdateType()
        );

        if (!dispatcher.dispatch(() -> updateHandler.handle(update))) {
            /*
             * Пул переполнен. Возвращаем 5xx, чтобы MAX повторил доставку:
             * потерять событие хуже, чем обработать его с задержкой.
             */
            log.warn(
                    "Очередь webhook-обновлений переполнена, MAX повторит доставку."
            );
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }

        return ResponseEntity.ok().build();
    }
}
