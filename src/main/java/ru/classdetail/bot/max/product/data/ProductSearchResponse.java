package ru.classdetail.bot.max.product.data;

public record ProductSearchResponse(
        String requestId,
        ProductSearchResult result,
        Long maxUserId
) {
}
