package ru.classdetail.bot.max.order.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean
    public RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    public RestClient oneCRestClient(
            RestClient.Builder builder,
            @Value("${integration.one-c.authorization}") String authorization) {
        return builder.clone()
                .defaultHeader(HttpHeaders.AUTHORIZATION, authorization.strip())
                .build();
    }
}
