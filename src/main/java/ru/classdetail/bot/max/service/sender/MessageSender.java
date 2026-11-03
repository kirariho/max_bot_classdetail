package ru.classdetail.bot.max.service.sender;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.client.ApiException;
import ru.classdetail.bot.client.api.MessagesApi;
import ru.classdetail.bot.client.model.NewMessageBody;
import ru.classdetail.bot.client.model.SendMessageResult;

@Slf4j
@Service
public class MessageSender {

    private final MessagesApi messageApi;

    public MessageSender(MessagesApi messageApi){
        this.messageApi = messageApi;
    }

    public SendMessageResult sendMessage(String text, Long chatId) throws ApiException {
        NewMessageBody body = new NewMessageBody().text(text);
        SendMessageResult result = messageApi.sendMessage(body, null, chatId, null);

        log.info("Сообщение отправлено успешно. ChatId = {}", chatId);
        return result;
    }
}
