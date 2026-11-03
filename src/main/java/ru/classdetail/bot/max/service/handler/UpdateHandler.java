package ru.classdetail.bot.max.service.handler;

import ru.classdetail.bot.client.model.Update;

public interface UpdateHandler {
    void handle(Update update);
}
