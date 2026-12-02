package ru.classdetail.bot.max.order.model;

public enum OrderStatus {
    PENDING,
    SENT,
    PROCESSING,
    COMPLETED,
    FAILED,
    /**
     * Заказ отправлен в 1С, но ответ (ORDER_RESULT/ORDER_ERROR) не получен
     * за отведённое время. Требует повторной публикации с тем же requestId —
     * 1С обязана вернуть ранее сформированный результат, не создавая новый документ.
     */
    AWAITING_TIMEOUT
}
