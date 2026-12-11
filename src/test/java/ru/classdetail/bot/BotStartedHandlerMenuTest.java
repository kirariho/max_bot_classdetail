package ru.classdetail.bot;

import org.junit.jupiter.api.Test;
import ru.classdetail.bot.client.model.BotStartedUpdate;
import ru.classdetail.bot.client.model.User;
import ru.classdetail.bot.max.service.handler.BotStartedHandler;
import ru.classdetail.bot.max.service.sender.MessageSender;
import ru.classdetail.bot.model.BotUser;
import ru.classdetail.bot.model.data.DialogStep;
import ru.classdetail.bot.service.BotUserService;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class BotStartedHandlerMenuTest {
    private final BotUserService users = mock(BotUserService.class);
    private final MessageSender sender = mock(MessageSender.class);
    private final BotStartedHandler handler = new BotStartedHandler(users, sender);

    private BotStartedUpdate update() {
        BotStartedUpdate update = new BotStartedUpdate();
        update.setChatId(456L);
        update.setUser(new User().userId(123L).firstName("Покупатель"));
        return update;
    }

    private BotUser returningUser(DialogStep step) {
        BotUser user = new BotUser();
        user.setMaxUserId(123L);
        user.setChatId(456L);
        user.setDialogStep(step);
        when(users.startDialog(eq(123L), eq(456L), anyString())).thenReturn(user);
        return user;
    }

    @Test
    void returningRegisteredUserReceivesFullMenuAfterWelcome() throws Exception {
        returningUser(DialogStep.IDLE);
        handler.handle(update());

        var sequence = inOrder(sender);
        sequence.verify(sender).sendMessage("С возвращением! Вы можете воспользоваться главным меню.", 456L);
        sequence.verify(sender).sendMainMenu(456L);
    }

    @Test
    void waitingForRegistrationCodeDoesNotReceiveMenu() throws Exception {
        returningUser(DialogStep.WAITING_REGISTRATION_CODE);
        handler.handle(update());

        verify(sender).sendMessage(contains("введите код регистрации"), eq(456L));
        verify(sender, never()).sendMainMenu(any());
    }

    @Test
    void waitingForContactDoesNotReceiveMenu() throws Exception {
        returningUser(DialogStep.WAITING_CONTACT);
        handler.handle(update());

        verify(sender).sendContactRequest(456L);
        verify(sender, never()).sendMainMenu(any());
    }
}
