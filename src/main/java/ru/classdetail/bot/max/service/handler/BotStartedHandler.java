package ru.classdetail.bot.max.service.handler;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.client.ApiException;
import ru.classdetail.bot.client.model.BotStartedUpdate;
import ru.classdetail.bot.client.model.User;
import ru.classdetail.bot.max.service.sender.MessageSender;
import ru.classdetail.bot.model.BotUser;
import ru.classdetail.bot.model.data.DialogStep;
import ru.classdetail.bot.service.BotUserService;

@Slf4j
@Service
public class BotStartedHandler{

    private final BotUserService botUserService;
    private final MessageSender messageSender;

    public BotStartedHandler(
            BotUserService botUserService,
            MessageSender messageSender){
        this.botUserService = botUserService;
        this.messageSender = messageSender;
    }

    public void handle(BotStartedUpdate update){

        if(update == null || update.getUser() == null){
            log.warn("Получено событие bot_started без данных пользователя");
            return;
        }

        Long chatId = update.getChatId();
        if(chatId == null){
            log.warn("Получено событие bot_started без chatId");
            return;
        }
        String payload = update.getPayload();

        User maxUser = update.getUser();

        if(maxUser.getUserId() == null){
            log.warn("Получено событие bot_started без userId");
            return;
        }

        if(Boolean.TRUE.equals(maxUser.getIsBot())){
            log.warn("Получено событие bot_started от другого бота. maxUserId={}", maxUser.getUserId());
            return;
        }

        log.info("Пользователь запустил бота. ChatId = {}", chatId);

        if(payload != null && !payload.isBlank()){
            log.info("Получен payload при запуске бота ChatId = {}", chatId);
        }
        BotUser botUser = botUserService.startDialog(
                maxUser.getUserId(),
                update.getChatId(),
                maxUser.getFirstName()
        );

        log.info(
                "Обработано событие bot_started. maxUserId={}, chatId={}, dialogStep={}",
                botUser.getMaxUserId(),
                chatId,
                botUser.getDialogStep()

        );
        sendWelcomeMessage(botUser);

    }

    private void sendWelcomeMessage(BotUser botUser){
        try{
            if(botUser.getDialogStep() == DialogStep.WAITING_CONTACT){
                messageSender.sendContactRequest(botUser.getChatId());
                return;
            }
            String  message = switch(botUser.getDialogStep()){
                case WAITING_REGISTRATION_CODE ->
                        "Здравствуйте! Для начала работы введите код регистрации, полученный у менеджера.";
                case REGISTRATION_IN_PROGRESS ->
                        "Ваша регистрация обрабатывается. Пожалуйста, подождите.";
                case WAITING_PRODUCT_ARTICLE ->
                        "Введите артикул: ";
                case WAITING_ORDER_FILE ->
                        "Отправьте мне файл Excel: ";
                case IDLE ->
                        "С возвращением! Вы можете воспользоваться главным меню.";
                case WAITING_CONTACT ->
                        throw new IllegalStateException("Этот этап должен обрабатываться отдельно.");
            };

            messageSender.sendMessage(message, botUser.getChatId());
            if (botUser.getDialogStep() == DialogStep.IDLE) {
                messageSender.sendMainMenu(botUser.getChatId());
            }

        }catch(ApiException e){
            log.error("Не удалось отправить сообщение. ChatId={}",
                    botUser.getChatId(),
                    e);
        }
    }

}
