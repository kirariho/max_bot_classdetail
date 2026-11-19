package ru.classdetail.bot.max.product.data;

import java.math.BigDecimal;

public record WarehouseStock(
        String warehouse,
        BigDecimal total
) {
}
