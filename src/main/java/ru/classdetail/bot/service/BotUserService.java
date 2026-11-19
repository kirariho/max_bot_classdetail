package ru.classdetail.bot.service;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.model.data.DialogStep;
import ru.classdetail.bot.model.BotUser;
import ru.classdetail.bot.repository.BotUserRepository;

import java.time.Instant;
import java.util.Optional;

@Service
public class BotUserService {

    private final BotUserRepository botUserRepo;

    public BotUserService(BotUserRepository botUserRepo){
        this.botUserRepo = botUserRepo;
    }

    public Optional<BotUser> findByMaxUserId(Long maxUserId){
        return botUserRepo.findByMaxUserId(maxUserId);
    }

    @Transactional
    public BotUser startDialog(Long maxUserId, Long chatId, String maxName){
        Instant now = Instant.now();

        BotUser user = botUserRepo.findByMaxUserId(maxUserId)
                .orElseGet(() -> {
                    BotUser newUser = new BotUser();
                    newUser.setMaxUserId(maxUserId);
                    newUser.setDialogStep(DialogStep.WAITING_CONTACT);
                    newUser.setCreatedAt(now);
                    return newUser;
                });
        user.setChatId(chatId);
        user.setMaxName(maxName);
        user.setLastSeen(now);
        user.setUpdatedAt(now);

        if(user.getDialogStep() == null){
            user.setDialogStep(DialogStep.WAITING_CONTACT);
        }

        return botUserRepo.save(user);
    }

    @Transactional
    public boolean acceptVerifiedContact(Long maxUserId, String phone){
        if(maxUserId == null || phone == null || phone.isBlank()){
            return false;
        }

        BotUser botUser = botUserRepo.findByMaxUserId(maxUserId)
                .orElse(null);

        if(botUser == null || botUser.getDialogStep() != DialogStep.WAITING_CONTACT){
            return false;
        }

        Instant now = Instant.now();

        botUser.setPhone(phone);
        botUser.setPhoneVerified(true);
        botUser.setDialogStep(DialogStep.WAITING_REGISTRATION_CODE);
        botUser.setUpdatedAt(now);

        botUserRepo.save(botUser);

        return true;
    }

    @Transactional
    public boolean completeRegistration(Long maxUserId, String registrationCode){

        if(maxUserId == null || registrationCode == null || !registrationCode.matches("\\d{6}")){ return false;}

        BotUser botUser = botUserRepo.findByMaxUserId(maxUserId)
                .orElse(null);

        if(botUser == null || botUser.getDialogStep() != DialogStep.WAITING_REGISTRATION_CODE){
            return false;
        }

        if(registrationCode.isBlank()){
            return false;
        }
        Instant now = Instant.now();

        botUser.setUpdatedAt(now);
        botUser.setRegistrationCode(registrationCode);
        botUser.setStatus("REGISTERED");
        botUser.setDialogStep(DialogStep.IDLE);
        botUser.setRegisteredAt(now);

        botUserRepo.save(botUser);

        return true;
    }

    @Transactional
    public boolean changeDialogStep(Long maxUserId, DialogStep dialogStep){
        if(maxUserId == null || dialogStep == null){
            return false;
        }

        BotUser botUser = botUserRepo.findByMaxUserId(maxUserId)
                .orElse(null);

        if(botUser == null || !"REGISTERED".equals(botUser.getStatus())){
            return false;
        }

        botUser.setDialogStep(dialogStep);
        botUser.setUpdatedAt(Instant.now());

        botUserRepo.save(botUser);
        return true;
    }

}
