package ru.classdetail.bot.max.registration;

import org.springframework.stereotype.Service;
import ru.classdetail.bot.max.registration.data.OneCRegistrationVerificationResponse;
import ru.classdetail.bot.max.registration.data.RegistrationVerificationResult;
import ru.classdetail.bot.max.registration.client.OneCRegistrationClient;

@Service
public class OneCRegistrationVerifierImpl implements RegistrationVerifier {

    private final OneCRegistrationClient oneCRegistrationClient;

    public OneCRegistrationVerifierImpl(OneCRegistrationClient oneCRegistrationClient) {
        this.oneCRegistrationClient = oneCRegistrationClient;
    }

    @Override
    public RegistrationVerificationResult verify(Long maxUserId, String phone, String registrationCode){
        OneCRegistrationVerificationResponse response = oneCRegistrationClient.verify(maxUserId, phone, registrationCode);

        if(response == null || response.result() == null){
            throw new IllegalStateException("1С вернул пустой ответ или не указала результат проверки");
        }
        return switch(response.result()){
            case "VERIFIED" -> RegistrationVerificationResult.VERIFIED;
            case "INVALID_CODE" -> RegistrationVerificationResult.INVALID_CODE;
            default -> throw new IllegalStateException("Неизвестный результат проверки регистрационного кода" + response.result());
        };
    }



}
