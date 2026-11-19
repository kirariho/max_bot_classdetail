package ru.classdetail.bot.max.product.data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record ProductItem(
        String article,
        String fullName,
        List<WarehouseStock> mainWarehouses,
        List<WarehouseStock> additionalWarehouses,
        BigDecimal price,
        LocalDate priceDate
) {}
