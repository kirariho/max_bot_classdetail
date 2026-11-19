package ru.classdetail.bot.max.product.service;

import org.springframework.stereotype.Service;
import ru.classdetail.bot.max.product.client.OneCProductClient;
import ru.classdetail.bot.max.product.data.ProductSearchRequest;
import ru.classdetail.bot.max.product.data.ProductSearchResponse;
import ru.classdetail.bot.max.product.data.ProductSearchStatus;
import ru.classdetail.bot.model.BotUser;
import ru.classdetail.bot.service.BotUserService;

import java.util.Objects;

@Service
public class ProductSearchService {

    private static final String REGISTERED_STATUS = "REGISTERED";

    private final BotUserService botUserService;
    private final OneCProductClient oneCProductClient;

    public ProductSearchService(BotUserService botUserService, OneCProductClient oneCProductClient){
        this.botUserService = botUserService;
        this.oneCProductClient = oneCProductClient;
    }

    public ProductSearchResponse search(Long maxUserId, String requestId, String article){
        if(maxUserId == null){
            throw new IllegalArgumentException("MAX user ID не может быть null.");
        }

        if(requestId == null || requestId.isBlank()){
            throw new IllegalArgumentException("ID сообщения MAX не может быть пустым.");
        }

        if(article == null || article.isBlank()){
            throw new IllegalArgumentException("Артикул товара не может быть пустым");
        }

        BotUser botUser = botUserService.findByMaxUserId(maxUserId)
                .orElseThrow(() -> new IllegalStateException("Пользователь не найден. maxUserId=" + maxUserId));

        if(!REGISTERED_STATUS.equals(botUser.getStatus())){
            throw new IllegalStateException("Пользователь не зарегистрирован. maxUserId=" + maxUserId);
        }

        ProductSearchRequest request = new ProductSearchRequest(
                requestId,
                maxUserId,
                article.trim()
        );

        ProductSearchResponse response = oneCProductClient.findByArticle(request);
        validateResponse(response, maxUserId, requestId);
        return response;
    }

    private void validateResponse(ProductSearchResponse response, Long maxUserId, String requestId){

        if(response == null){
            throw new IllegalStateException("1с вернула пустой ответ.");
        }

        if(!Objects.equals(maxUserId, response.maxUserId())){
            throw new IllegalStateException("MAX user ID в ответе 1С не совпадает с отправленным.");
        }

        if(!Objects.equals(requestId, response.requestId())){
            throw new IllegalStateException("RequestID в ответе 1С не совпадает с отправленным.");
        }

        if(response.result() == null){
            throw new IllegalStateException("1С вернула ответ без результатов поиска.");
        }

        if(response.result().status() == null){
            throw new IllegalStateException("1С вернула пустой статус поиска.");
        }

        if(response.result().managerEmail() == null || response.result().managerPhone() == null){
            throw new IllegalStateException("1С не вернула информацию о менеджере.");
        }
        if(response.result().status() == ProductSearchStatus.FOUND
                && (response.result().items() == null
                || response.result().items().isEmpty())){
            throw new IllegalStateException("Статус FOUND не может быть установлен, если товары не были найдены.");
        }

        if(response.result().status() == ProductSearchStatus.FOUND
                && response.result().items() == null
                && !response.result().items().isEmpty()){
            throw new IllegalStateException("Статус FOUND не может быть установлен, если товары не были найдены.");
        }
    }
}
