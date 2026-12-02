package ru.classdetail.bot.max.order.data;

public record OrderFilePayload(OrderMessageRequest request, byte[] bytes) {}
