package ru.classdetail.bot.max.order.data;

import java.util.UUID;

public record OrderMessageRequest(
        UUID requestId,
        Long maxUserId,
        Long chatId,
        String filename,
        String contentType,
        long fileSize
) {
}
