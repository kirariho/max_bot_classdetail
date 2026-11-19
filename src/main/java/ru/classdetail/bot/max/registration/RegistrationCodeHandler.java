package ru.classdetail.bot.max.registration;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.client.ApiException;
import ru.classdetail.bot.max.registration.data.RegistrationVerificationResult;
import ru.classdetail.bot.max.service.sender.MessageSender;
import ru.classdetail.bot.model.BotUser;
import ru.classdetail.bot.model.data.DialogStep;
import ru.classdetail.bot.service.BotUserService;

import java.util.Optional;

@Slf4j
@Service
public class RegistrationCodeHandler {
    private final BotUserService botUserService;
    private final MessageSender messageSender;
    private final RegistrationVerifier registrationVerifier;

    public RegistrationCodeHandler(
            BotUserService botUserService,
            MessageSender messageSender,
            RegistrationVerifier registrationVerifier){
        this.botUserService = botUserService;
        this.messageSender = messageSender;
        this.registrationVerifier = registrationVerifier;
    }

    public boolean handle(Long maxUserId, Long chatId, String registrationCode){

        if(maxUserId == null || registrationCode == null || registrationCode.isBlank()){return false;}

        Optional<BotUser> optionalUser = botUserService.findByMaxUserId(maxUserId);

        if(optionalUser.isEmpty()){
            sendReply(chatId, "Пользователь не найден. Запустите бота командой /start." );
            return true;
        }

        BotUser botUser = optionalUser.get();

        if(botUser.getDialogStep() != DialogStep.WAITING_REGISTRATION_CODE){
            return false;
        }

        if(!registrationCode.matches("\\d{6}")){
            sendReply(chatId, "Код должен состоять из 6 символов.");
            return true;
        }

        if(botUser.getPhone() == null || botUser.getPhone().isBlank() || !botUser.isPhoneVerified()){
            log.warn("У пользователя отсутствует подтвержденный номер телефона.");
            sendReply(chatId, "Сначала необходимо подтвердить номер телефона");
            return true;
        }

        try{
            RegistrationVerificationResult result = registrationVerifier.verify(maxUserId, botUser.getPhone(), registrationCode);
            if(result == null){
                throw new IllegalStateException("1С вернула пустой результат проверки.");
            }
            switch(result){
                case VERIFIED -> {
                    boolean completed = botUserService.completeRegistration(maxUserId, registrationCode);

                    if(!completed){
                        log.warn("Не удалось завершить регистрацию. maxUserId={}", maxUserId);
                        sendReply(chatId, "Не удалось завершить регистрацию. Попробуйте еще раз.");
                        return true;
                    }

                    sendReply(chatId, "Регистрация успешно завершена! Теперь вы можете пользоваться ботом.");

                    try{
                        messageSender.sendMainMenu(chatId);
                    }catch(ApiException e){
                        log.error("Регистрация завершена, но не удалось отправить меню. ChatId={}", chatId, e);
                    }

                    log.info("Пользователь успешно зарегистрирован. maxUserId={}", maxUserId);
                }

                case INVALID_CODE ->
                    sendReply(chatId, "Регистрационный код не найден. Проверьте его правильность и введите снова.");

                default -> throw new IllegalStateException("Unexpected value: " + result);
            }
        }catch(Exception e){
            log.error("Ошибка при проверке регистрационного кода. maxUserId={}", maxUserId, e);
            sendReply(chatId, "Не удалось проверить код из-за технической ошибки. Попробуйте позже.");
        };

        return true;
    }
    private void sendReply(Long chatId, String text){
        try{
            messageSender.sendMessage(text, chatId);
        }catch(ApiException e){
            log.error("Не удалось отправить сообщение пользователю. ChatId={}", chatId);
        }
    }


}
