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
                    newUser.setDialogStep(DialogStep.WAITING_REGISTRATION_CODE);
                    newUser.setCreatedAt(now);
                    return newUser;
                });
        user.setChatId(chatId);
        user.setMaxName(maxName);
        user.setLastSeen(now);
        user.setUpdatedAt(now);

        if(user.getDialogStep() == null){
            user.setDialogStep(DialogStep.WAITING_REGISTRATION_CODE);
        }

        return botUserRepo.save(user);
    }

}
