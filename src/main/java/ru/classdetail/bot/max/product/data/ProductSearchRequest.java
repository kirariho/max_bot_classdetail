package ru.classdetail.bot.max.product.data;

public record ProductSearchRequest(
        String requestId,
        Long maxUserId,
        String article
) {
}
