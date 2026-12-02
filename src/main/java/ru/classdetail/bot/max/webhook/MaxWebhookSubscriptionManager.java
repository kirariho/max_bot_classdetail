package ru.classdetail.bot.max.webhook;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import ru.classdetail.bot.client.ApiException;
import ru.classdetail.bot.client.api.SubscriptionsApi;
import ru.classdetail.bot.client.model.Subscription;
import ru.classdetail.bot.client.model.SubscriptionRequestBody;
import ru.classdetail.bot.max.config.MaxProperties;

import java.util.Set;

/**
 * Регистрирует подписку MAX на Webhook при старте приложения.
 *
 * MAX допускает только один активный режим: либо Webhook, либо Long Polling.
 * Перед подпиской старые подписки снимаются, иначе платформа может
 * продолжать слать события на устаревший адрес.
 *
 * Ошибка подписки не роняет приложение: контейнер поднимется,
 * и это позволит увидеть причину в логах, а не в цикле перезапусков
 * Docker Swarm.
 */
@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "max.webhook",
        name = "enabled",
        havingValue = "true"
)
public class MaxWebhookSubscriptionManager implements SmartLifecycle {

    private static final Set<String> UPDATE_TYPES =
            Set.of("message_created", "bot_started");

    private final SubscriptionsApi subscriptionsApi;
    private final MaxProperties maxProperties;

    private volatile boolean running;

    public MaxWebhookSubscriptionManager(
            SubscriptionsApi subscriptionsApi,
            MaxProperties maxProperties) {
        this.subscriptionsApi = subscriptionsApi;
        this.maxProperties = maxProperties;
    }

    @Override
    public void start() {
        MaxProperties.Webhook webhook = maxProperties.getWebhook();

        if (webhook == null || !webhook.isSubscribeOnStartup()) {
            running = true;
            return;
        }

        String url = webhook.getUrl();

        if (url == null || url.isBlank()) {
            log.error(
                    "Webhook включён, но max.webhook.url не задан. "
                            + "Подписка не будет зарегистрирована."
            );
            running = true;
            return;
        }

        try {
            unsubscribeAll();

            SubscriptionRequestBody request = new SubscriptionRequestBody()
                    .url(url)
                    .updateTypes(UPDATE_TYPES);

            if (webhook.getSecret() != null && !webhook.getSecret().isBlank()) {
                request.secret(webhook.getSecret());
            }

            subscriptionsApi.subscribe(request);

            log.info(
                    "Подписка MAX на Webhook зарегистрирована. url={}, updateTypes={}",
                    url,
                    UPDATE_TYPES
            );
        } catch (ApiException e) {
            log.error(
                    "Не удалось зарегистрировать подписку MAX на Webhook. url={}",
                    url,
                    e
            );
        }

        running = true;
    }

    @Override
    public void stop() {
        MaxProperties.Webhook webhook = maxProperties.getWebhook();

        running = false;

        if (webhook == null || !webhook.isUnsubscribeOnShutdown()) {
            return;
        }

        try {
            unsubscribeAll();
            log.info("Подписки MAX на Webhook сняты при остановке приложения.");
        } catch (ApiException e) {
            log.error("Не удалось снять подписки MAX на Webhook.", e);
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void unsubscribeAll() throws ApiException {
        for (Subscription subscription
                : subscriptionsApi.getSubscriptions().getSubscriptions()) {
            subscriptionsApi.unsubscribe(subscription.getUrl());
            log.info(
                    "Снята прежняя подписка MAX. url={}",
                    subscription.getUrl()
            );
        }
    }
}
