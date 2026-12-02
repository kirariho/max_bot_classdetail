package ru.classdetail.bot.max.product.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import ru.classdetail.bot.max.product.data.ProductSearchRequest;
import ru.classdetail.bot.max.product.data.ProductSearchResponse;

@Slf4j
@Component
public class OneCProductClient {

    private final RestClient restClient;
    private String url;

    public OneCProductClient(
            @Qualifier("oneCRestClient")RestClient restClient,
            @Value("${integration.one-c.get-items-by-article-url}")String url){
        this.restClient = restClient;
        this.url = url;
    }

    public ProductSearchResponse findByArticle(ProductSearchRequest request){
        if(request == null){
            throw new IllegalArgumentException("Запрос поиска товаров не может быть null");
        }

        try{
            ProductSearchResponse response = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(ProductSearchResponse.class);

            if(response == null){
                throw new IllegalStateException("1С вернула пустой ответ");
            }
            return response;

        }catch(Exception e){
            Throwable cause = e.getCause();

            while (cause != null) {
                log.error(
                        "Причина ошибки 1С: "
                                + cause.getClass().getName()
                                + " — "
                                + cause.getMessage()
                );
                cause = cause.getCause();
            }

            throw e;
        }

    }

}
