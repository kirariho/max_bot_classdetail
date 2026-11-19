package ru.classdetail.bot.max.service.handler;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.client.ApiException;
import ru.classdetail.bot.client.model.ContactAttachment;
import ru.classdetail.bot.client.model.ContactAttachmentPayload;
import ru.classdetail.bot.max.service.sender.MessageSender;
import ru.classdetail.bot.max.service.validation.ContactHashValidator;
import ru.classdetail.bot.max.service.validation.ContactVfcParser;
import ru.classdetail.bot.service.BotUserService;

@Slf4j
@Service
public class ContactHandler {

    private final ContactHashValidator hashValidator;
    private final ContactVfcParser vcfParser;
    private final BotUserService botUserService;
    private final MessageSender messageSender;

    public ContactHandler(
            ContactHashValidator hashValidator,
            ContactVfcParser vcfParser,
            BotUserService botUserService,
            MessageSender messageSender){
        this.hashValidator = hashValidator;
        this.vcfParser = vcfParser;
        this.botUserService = botUserService;
        this.messageSender = messageSender;
    }

    public void handle(ContactAttachment attachment, Long maxUserId, Long chatId){
        if(attachment == null || attachment.getPayload() == null){
            sendReply(chatId, "Не удалось получить контакт. Повторите отправку еще раз.");
            return;
        }

        ContactAttachmentPayload payload = attachment.getPayload();

        String vcfInfo = payload.getVcfInfo();
        String hash = payload.getHash();

        if(!hashValidator.isValid(vcfInfo, hash)){
            log.warn("Не пройдена проверка подлинности контакта. maxUserId={}", maxUserId);
            sendReply(chatId, "Не удалось проверить контакт. Попробуйте отправить его еще раз.");
            return;
        }

        String phone = vcfParser.extractPhone(vcfInfo).orElse(null);

        if(phone == null || phone.isBlank()){
            log.warn("В подтвержденном контакте не найден телефон. maxUserId={}", maxUserId);
            sendReply(chatId, "В отправленном контакте не найден номер телефона.");
            return;
        }

        boolean accepted = botUserService.acceptVerifiedContact(maxUserId, phone);

        if(!accepted){
            log.info("Контакт не принят для текущего диалога. maxUserId={}", maxUserId);
            return;
        }
        log.info("Контакт успешно подтвержден. maxUserId={}", maxUserId);
        sendReply(chatId, "Контакт успешно подтвержден. Введите код регистрации, полученный у менеджера.");
    }
    private void sendReply(Long chatId, String text){
        try{
            messageSender.sendMessage(text, chatId);
        }catch(ApiException e){
            log.error("Не удалось отправить сообщение пользователю. chatId={}", chatId, e);
        }
    }
}
