package ru.classdetail.bot.max.order.data;

import java.util.List;

public record OrderJsonResult(List<String> notFoundItems,List<NotAvailableItem> notAvailableItems ) {
    public record NotAvailableItem(String article, int count){}
}
