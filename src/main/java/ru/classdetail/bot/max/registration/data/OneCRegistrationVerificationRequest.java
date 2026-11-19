package ru.classdetail.bot.max.registration.data;

import java.util.UUID;

public record OneCRegistrationVerificationRequest(
        UUID requestId,
        Long maxUserId,
        String phone,
        String registrationCode
) {
}
