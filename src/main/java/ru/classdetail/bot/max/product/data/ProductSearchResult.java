package ru.classdetail.bot.max.product.data;

import java.util.List;

public record ProductSearchResult(
        ProductSearchStatus status,
        String managerEmail,
        String managerPhone,
        List<ProductItem> items
) {
}
