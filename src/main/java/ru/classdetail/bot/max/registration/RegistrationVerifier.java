package ru.classdetail.bot.max.registration;

import ru.classdetail.bot.max.registration.data.RegistrationVerificationResult;


public interface RegistrationVerifier {
    RegistrationVerificationResult verify(Long maxUserId, String phone, String registrationCode);
}
