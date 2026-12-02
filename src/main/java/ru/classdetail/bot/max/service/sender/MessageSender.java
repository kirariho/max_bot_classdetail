package ru.classdetail.bot.max.service.sender;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.client.ApiException;
import ru.classdetail.bot.client.api.MessagesApi;
import ru.classdetail.bot.client.model.*;

import java.util.List;

@Slf4j
@Service
public class MessageSender {

    private final MessagesApi messageApi;

    public MessageSender(MessagesApi messageApi){
        this.messageApi = messageApi;
    }

    public SendMessageResult sendMessage(String text, Long chatId) throws ApiException {
        NewMessageBody body = new NewMessageBody().text(text).format(TextFormat.MARKDOWN);
        SendMessageResult result = messageApi.sendMessage(body, null, chatId, null);

        log.info("Сообщение отправлено успешно. ChatId = {}", chatId);
        return result;
    }

    public SendMessageResult sendFile(String text, String token, Long chatId) throws ApiException {
        if (token == null || token.isBlank())
            throw new IllegalArgumentException("Отсутствует токен файла MAX.");

        FileAttachmentRequest attachment = new FileAttachmentRequest()
                .type("file")
                .payload(new UploadedInfo().token(token));
        NewMessageBody body = new NewMessageBody()
                .text(text)
                .attachments(List.of(attachment));
        return messageApi.sendMessage(body, null, chatId, null);
    }

    public void sendContactRequest(Long chatId) throws ApiException{
        RequestContactButton contactButton = new RequestContactButton()
                .text("Поделиться контактом");

        InlineKeyboardAttachmentRequestPayload payload = new InlineKeyboardAttachmentRequestPayload()
                .buttons(List.of(List.of(contactButton)));

        InlineKeyboardAttachmentRequest keyboard = new InlineKeyboardAttachmentRequest()
                .payload(payload);

        NewMessageBody body = new NewMessageBody()
                .text("Для регистрации поделитесь, пожалуйста, своим контактом. ")
                .attachments(List.of(keyboard));

        messageApi.sendMessage(body, null, chatId, null);

        log.info("Запрос контакта отправлен. ChatId={}", chatId);

    }

    public void sendMainMenu(Long chatId) throws ApiException{

        MessageButton searchButton = new MessageButton()
                .type("message")
                .text("ЗАПРОС ОДНОГО АРТИКУЛА");

        MessageButton orderButton = new MessageButton()
                .type("message")
                .text("ЗАПРОС БОЛЕЕ ОДНОГО АРТИКУЛА");

        InlineKeyboardAttachmentRequestPayload payload = new InlineKeyboardAttachmentRequestPayload()
                .buttons(List.of(
                        List.of(searchButton),
                        List.of(orderButton)
                ));

        InlineKeyboardAttachmentRequest keyboard = new InlineKeyboardAttachmentRequest().payload(payload);

        NewMessageBody body = new NewMessageBody()
                .text("МЕНЮ")
                .attachments(List.of(keyboard));

        messageApi.sendMessage(body, null, chatId, null);

        log.info("Основное меню отправлено.chatId={}", chatId);

    }

    public void sendMainMenuButton(Long chatId) throws ApiException{

        MessageButton mainMenuButton = new MessageButton()
                .type("message")
                .text("ОСНОВНОЕ МЕНЮ");

        InlineKeyboardAttachmentRequestPayload payload = new InlineKeyboardAttachmentRequestPayload()
                .buttons(List.of(List.of(mainMenuButton)));

        InlineKeyboardAttachmentRequest keyboard = new InlineKeyboardAttachmentRequest().payload(payload);

        NewMessageBody body = new NewMessageBody()
                .text("МЕНЮ")
                .attachments(List.of(keyboard));
        messageApi.sendMessage(body, null, chatId, null);

        log.info("Кнопка основного меню отправлена. chatId={}", chatId);
    }
}
