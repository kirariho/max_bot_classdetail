package ru.classdetail.bot.max.service.handler;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.client.model.BotStartedUpdate;
import ru.classdetail.bot.client.model.Message;
import ru.classdetail.bot.client.model.MessageCreatedUpdate;
import ru.classdetail.bot.client.model.Update;

@Slf4j
@Service
public class DefaultUpdateHandler implements UpdateHandler {

    private final MessageHandler messageHandler;
    private final BotStartedHandler startedHandler;

    public DefaultUpdateHandler(MessageHandler messageHandler, BotStartedHandler startedHandler){
        this.messageHandler = messageHandler;
        this.startedHandler = startedHandler;
    }

    @Override
    public void handle(Update update) {
        if (update instanceof MessageCreatedUpdate created) {
            messageHandler.handle(created);

        } else if (update instanceof BotStartedUpdate started) {
            startedHandler.handle(started);
        }
        else{
            log.debug(
                    "Получен неподдерживаемый тип обновления: {}",
                    update.getClass().getSimpleName());
        }
    }



}

