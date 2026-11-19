package ru.classdetail.bot.max.registration.client;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import ru.classdetail.bot.max.registration.data.OneCRegistrationVerificationRequest;
import ru.classdetail.bot.max.registration.data.OneCRegistrationVerificationResponse;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class OneCRegistrationClient {

    private final RestClient oneCRestClient;

    @Value("${integration.one-c.url}")
    private String url;

    public OneCRegistrationVerificationResponse verify(
            Long maxUserId,
            String phone,
            String registrationCode
    ){
        OneCRegistrationVerificationRequest request = new OneCRegistrationVerificationRequest(
                UUID.randomUUID(), maxUserId, phone, registrationCode
        );
        return oneCRestClient.post()
                .uri(url)
                .body(request)
                .retrieve()
                .body(OneCRegistrationVerificationResponse.class);
    }


}
