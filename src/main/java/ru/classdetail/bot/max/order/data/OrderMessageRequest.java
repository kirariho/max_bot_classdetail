package ru.classdetail.bot.max.order.data;

public record OrderMessageRequest(
        String requestId,
        Long maxUserId,
        Long chatId,
        String filename,
        String contentType,
        long fileSize
) {
}
