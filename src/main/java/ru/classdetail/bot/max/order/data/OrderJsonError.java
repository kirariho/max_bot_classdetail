package ru.classdetail.bot.max.order.data;

import java.util.UUID;

public record OrderJsonError(UUID requestId, String errorCode, String message, boolean retryable) {}
