package ru.classdetail.bot.max.service.handler;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.client.ApiException;
import ru.classdetail.bot.client.model.Message;
import ru.classdetail.bot.client.model.MessageBody;
import ru.classdetail.bot.client.model.MessageCreatedUpdate;
import ru.classdetail.bot.max.service.sender.MessageSender;

@Slf4j
@Service
public class MessageHandler{

    private final MessageSender sender;

    public MessageHandler(MessageSender sender){
        this.sender = sender;
    }
    public void handle(MessageCreatedUpdate update){

        Message message = update.getMessage();
        if(message == null){
            log.warn("Получено обновление без объекта Message");
            return;
        }

        if(message.getRecipient() == null){
            log.warn("У сообщения отсутствует информация о получателе");
            return;
        }

        Long chatId = message.getRecipient().getChatId();
        MessageBody body = message.getBody();
        if(body == null){
            log.warn("Сообщение в чате ID={} не содержит тела", chatId);
            return;
        }
        String text = message.getBody().getText();

        if(text == null || text.isBlank()){
            if(body.getAttachments() != null && !body.getAttachments().isEmpty()){
                log.info(
                        "Получено сообщение с вложениями. ChatId = {}, количество вложений = {}",
                        chatId,
                        body.getAttachments().size());
            } else{log.warn("В сообщении отсутствуют текст и вложения. ChatId={}", chatId);}
            return;
        }

        log.info("Получено сообщение от chatId={}: {} ", chatId, text);

        sendReply(chatId,"Привет! Проверка отправки." );


    }

    private void sendReply(Long chatId, String text){
        // дальше: обработка сообщения в MessageHandler
        try {
            sender.sendMessage(text, chatId);
        }catch(ApiException e){
            log.error("Не удалось отправить сообщение в чат ChatId={}",
                    chatId,
                    e);
        }
    }
}
