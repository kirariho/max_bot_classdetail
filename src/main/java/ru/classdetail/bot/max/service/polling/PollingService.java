package ru.classdetail.bot.max.service.polling;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import ru.classdetail.bot.client.ApiException;
import ru.classdetail.bot.client.api.SubscriptionsApi;
import ru.classdetail.bot.client.model.GetSubscriptionsResult;
import ru.classdetail.bot.client.model.Subscription;
import ru.classdetail.bot.client.model.Update;
import ru.classdetail.bot.client.model.UpdateList;
import ru.classdetail.bot.max.service.handler.UpdateHandler;

import java.util.Set;


@Slf4j
@Service
public class PollingService {

    private static final int LIMIT = 100;
    private static final int TIMEOUT = 30;
    private static final long INITIAL_BACKOFF = 1_000;
    private static final long MAX_BACKOFF = 30_000;

    private final SubscriptionsApi subscriptionsApi;
    private final UpdateHandler updateHandler;

    public PollingService(SubscriptionsApi subscriptionApi, UpdateHandler updateHandler){

        this.subscriptionsApi = subscriptionApi;
        this.updateHandler = updateHandler;
    }

    public void poll() {
        Long marker = null;
        Set<String> types = Set.of("message_created", "bot_started");

        long backoff = INITIAL_BACKOFF;

        log.info("Запуск MAX Long polling");

        while(!Thread.currentThread().isInterrupted()) {
            try {
                UpdateList page = subscriptionsApi.getUpdates(LIMIT, TIMEOUT, marker, types);
                log.debug("Получена страница обновлений от MAX. Количество: {}", page.getUpdates().size());

                for (Update update : page.getUpdates()) {
                    updateHandler.handle(update);

                }

                if (page.getMarker() != null) {
                    marker = page.getMarker();
                }

                backoff = INITIAL_BACKOFF;
            } catch(ApiException e){
                log.error("Ошибка API: ошибка при получении обновлений из MAX API - ", e);

                if(!sleep(backoff)){
                    break;
                }

                backoff = increaseBackoff(backoff);
            } catch(Exception e){
                log.error("Ошибка при обработке обновлений: ", e);

                if(!sleep(backoff)){
                    break;
                }
                backoff =  increaseBackoff(backoff);
            }
        }

        log.info("MAX polling остановлен");

    }

    //Отписка от всех найденных webhook-подписок
    private void preparePolling() throws ApiException{

        GetSubscriptionsResult result = subscriptionsApi.getSubscriptions();

        for(Subscription subscription : result.getSubscriptions()){
            subscriptionsApi.unsubscribe(subscription.getUrl());
        }
    }

    private boolean sleep(long millis){
        try{
            Thread.sleep(millis);
            return true;
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            log.info("Polling поток с ID " + Thread.currentThread().threadId() + " получил сигнал остановки: " , e);

            return false;
        }
    }

    private long increaseBackoff(long backoff){
        return Math.min(backoff * 2, MAX_BACKOFF);
    }

}
