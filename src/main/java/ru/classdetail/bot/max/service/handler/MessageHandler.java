package ru.classdetail.bot.max.service.handler;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.client.ApiException;
import ru.classdetail.bot.client.model.*;
import ru.classdetail.bot.max.order.handler.OrderFileHandler;
import ru.classdetail.bot.max.product.data.ProductItem;
import ru.classdetail.bot.max.product.data.ProductSearchResponse;
import ru.classdetail.bot.max.product.data.WarehouseStock;
import ru.classdetail.bot.max.product.service.ProductSearchService;
import ru.classdetail.bot.max.registration.RegistrationCodeHandler;
import ru.classdetail.bot.max.service.sender.MessageSender;
import ru.classdetail.bot.model.BotUser;
import ru.classdetail.bot.model.data.DialogStep;
import ru.classdetail.bot.service.BotUserService;

import java.io.IOException;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Slf4j
@Service
public class MessageHandler{
    private static final String REGISTERED_STATUS = "REGISTERED";
    private static final String SEARCH_ONE_ARTICLE = "ЗАПРОС ОДНОГО АРТИКУЛА";
    private static final String OPEN_MAIN_MENU = "ОСНОВНОЕ МЕНЮ";
    private static final DateTimeFormatter PRICE_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final String ORDER_MULTIPLE_ARTICLES = "ЗАПРОС БОЛЕЕ ОДНОГО АРТИКУЛА";

    private final MessageSender sender;
    private final ContactHandler contactHandler;
    private final RegistrationCodeHandler registrationCodeHandler;
    private final ProductSearchService productSearchService;
    private final BotUserService botUserService;
    private final OrderFileHandler orderFileHandler;

    public MessageHandler(
            MessageSender sender,
            ContactHandler contactHandler,
            RegistrationCodeHandler registrationCodeHandler,
            ProductSearchService productSearchService,
            BotUserService botUserService,
            OrderFileHandler orderFileHandler)
    {
        this.sender = sender;
        this.contactHandler = contactHandler;
        this.registrationCodeHandler = registrationCodeHandler;
        this.productSearchService = productSearchService;
        this.botUserService = botUserService;
        this.orderFileHandler = orderFileHandler;
    }

    public void handle(MessageCreatedUpdate update) {

        Message message = update.getMessage();
        if (message == null) {
            log.warn("Получено обновление без объекта Message");
            return;
        }

        if (message.getRecipient() == null || message.getRecipient().getChatId() == null ) {
            log.warn("У сообщения отсутствует информация о чате");
            return;
        }

        if(message.getSender() == null || message.getSender().getUserId() == null){
            log.warn("У сообщения отсутствует информация об отправителе");
            return;
        }

        Long chatId = message.getRecipient().getChatId();
        MessageBody body = message.getBody();

        Long maxUserId = message.getSender().getUserId();

        if (body == null) {
            log.warn("Сообщение в чате ID={} не содержит тела", chatId);
            return;
        }

        List<Attachment> attachments = body.getAttachments() == null
                ? List.of()
                : body.getAttachments();

        Optional<ContactAttachment> contactAttachment =
                attachments.stream()
                        .filter(ContactAttachment.class::isInstance)
                        .map(ContactAttachment.class::cast)
                        .findFirst();

        if(contactAttachment.isPresent()){
            contactHandler.handle(contactAttachment.get(), maxUserId, chatId);

            return;
        }

        Optional<FileAttachment> fileAttachment =
                attachments.stream()
                        .filter(FileAttachment.class::isInstance)
                        .map(FileAttachment.class::cast)
                        .findFirst();


        String text = body.getText();

        if (text != null && !text.isBlank() && registrationCodeHandler.handle(maxUserId, chatId, text)) {
            return;
        }


        BotUser botUser = botUserService.findByMaxUserId(maxUserId)
                .orElse(null);

        if(botUser == null || !REGISTERED_STATUS.equals(botUser.getStatus())){
            sendReply(chatId,"Для использования поиска товаров необходимо завершить регистрацию.");
            return;
        }

        //Обработка текстовых кнопок
        if(SEARCH_ONE_ARTICLE.equals(text)){
            boolean changed = botUserService.changeDialogStep(
                    maxUserId,
                    DialogStep.WAITING_PRODUCT_ARTICLE
            );

            if(changed){
                sendReplyWithMenuButton(chatId, "Введите артикул: ");
            }
            return;
        }

        if(OPEN_MAIN_MENU.equals(text)){
            boolean changed = botUserService.changeDialogStep(
                    maxUserId,
                    DialogStep.IDLE
            );
            if(changed){
                sendMainMenu(chatId);
            }
            return;
        }

        if(ORDER_MULTIPLE_ARTICLES.equals(text)){
            boolean changed = botUserService.changeDialogStep(
                    maxUserId,
                    DialogStep.WAITING_ORDER_FILE
            );
            if(changed){
                sendReplyWithMenuButton(
                        chatId,
                        "Отправьте мне файл Excel: "
                );
            }
            return;
        }

        DialogStep dialogStep = botUser.getDialogStep();
        if(dialogStep == null){
            log.warn("У пользователя отсутствует состояние диалога. maxUserId={}", maxUserId);
            sendReplyWithMenuButton(chatId,"Не удалось определить действие. Воспользуйтесь основным меню.");
            return;
        }

        switch(dialogStep){

            case WAITING_PRODUCT_ARTICLE ->
                handleProductSearch(body, maxUserId, chatId, text);

            case WAITING_ORDER_FILE -> {
                if (fileAttachment.isEmpty()) {
                    sendReplyWithMenuButton(chatId, "Отправьте мне Excel файл: ");
                    return;
                }

                try {
                    orderFileHandler.handle(
                            fileAttachment.get(),
                            maxUserId,
                            chatId,
                            body.getMid()
                    );

                    botUserService.changeDialogStep(maxUserId, DialogStep.IDLE);

                    sendReplyWithMenuButton(
                            chatId,
                            "Файл получен и передан на обработку. Когда заказ будет сформирован, я отправлю ответ."
                    );

                }catch(RuntimeException e){
                    log.error(
                            "Не удалось передать файл заказа. maxUserId={}, chatId={}",
                            maxUserId,
                            chatId,
                            e
                    );

                    sendReplyWithMenuButton(chatId, "Не удалось принять файл. Проверьте формат Excel и попробуйте отправить его снова.");
                }
            }

            case IDLE ->
                sendReplyWithMenuButton(chatId, "Чтобы выполнить поиск товара, воспользуйтесь основным меню.");

            case WAITING_CONTACT, WAITING_REGISTRATION_CODE, REGISTRATION_IN_PROGRESS ->
            sendReplyWithMenuButton(chatId, "Не удалось определить действие. Воспользуйтесь основным меню.");
        }

    }

    private void sendMainMenu(Long chatId) {
        try{
            sender.sendMainMenu(chatId);
        }catch(ApiException e){
            log.error("Не удалось отправить основное меню. chatId={}", chatId, e);
        }
    }

    private void sendReply(Long chatId, String text){
        // дальше: обработка сообщения в MessageHandler
        try {
            sender.sendMessage(text, chatId);
        }catch(ApiException e){
            log.error("Не удалось отправить сообщение в чат ChatId={}",
                    chatId,
                    e);
        }
    }


    private String formatItems(List<ProductItem> items, String managerEmail, String managerPhone){
        if(items == null || items.isEmpty()){
            return "1С не вернула информацию о найденных товарах.";
        }
        StringBuilder result = new StringBuilder();

        for(ProductItem item : items){
            if(item == null || item.article() == null || item.fullName() == null || item.price() == null || item.priceDate() == null){
                throw new IllegalStateException("1С вернула неполные данные о товаре.");
            }

            boolean hasStock = hasStock(item);

            result.append("'")
                    .append("**")
                    .append(escapedMarkdown(item.article()))
                    .append("** ")
                    .append(item.fullName())
                    .append("'");
            if(hasStock){
                result.append(" ")
                        .append(formatStock(item))
                        .append("\nЦена по прайсу на ")
                        .append(item.priceDate().format(PRICE_DATE_FORMAT))
                        .append(" равна ")
                        .append(formatValue(item.price()))
                        .append(" руб. Цена включает НДС.");
            }else{
                result.append(" нет в наличии.\n")
                        .append("Цена по прайсу на ")
                        .append(item.priceDate().format(PRICE_DATE_FORMAT))
                        .append(" была равна ")
                        .append(formatValue(item.price()))
                        .append(" руб. Цена включает НДС.\n")
                        .append("О возможности поставки надо уточнить у менеджера по почте ")
                        .append(managerEmail)
                        .append(", либо по телефону ")
                        .append(managerPhone)
                        .append(".");
            }
            result.append("\n\n");
        }
        return result.toString().trim();
    }


    private String formatStock(ProductItem item) {
        List<String> stockDescription = new ArrayList<>();

        appendStockDescriptions(stockDescription, item.mainWarehouses(), "ОСНОВНОМ");
        appendStockDescriptions(stockDescription, item.additionalWarehouses(), "ДОПОЛНИТЕЛЬНОМ");

        return String.join(", ", stockDescription);
    }

    private void appendStockDescriptions(List<String> descriptions, List<WarehouseStock> warehouses, String warehouseType) {
        if(warehouses == null){return;}

        for(WarehouseStock warehouse : warehouses){
            if(warehouse.total() == null || warehouse.total().compareTo(BigDecimal.ZERO) <=0){
                continue;
            }

            descriptions.add(
                    "**на " + warehouseType
                    + " складе есть в количестве "
                    + formatValue(warehouse.total())
                    + " шт.**"
            );
        }
    }

    private String formatValue(BigDecimal value) {
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(Locale.forLanguageTag("ru-RU"));

        symbols.setGroupingSeparator(' ');
        symbols.setDecimalSeparator(',');

        DecimalFormat format = new DecimalFormat("#,##0.##", symbols);
        format.setGroupingUsed(true);

        return format.format(value);
    }

    private boolean hasStock(ProductItem item) {
        return hasPositiveStock(item.mainWarehouses()) || hasPositiveStock(item.additionalWarehouses());
    }

    private boolean hasPositiveStock(List<WarehouseStock> warehouses) {
        if(warehouses == null){
            return false;
        }

        return warehouses.stream()
                .filter(warehouse -> warehouse != null)
                .anyMatch(warehouse ->
                        warehouse.total() != null
                                && warehouse.total().compareTo(BigDecimal.ZERO) > 0);
    }

    private void appendWarehouses(StringBuilder result, String title, List<WarehouseStock> warehouses) {
        if(warehouses == null || warehouses.isEmpty()){
            return;
        }

        result.append("\n").append(title).append(":");

        for(WarehouseStock warehouse: warehouses){
            result.append("\n- ")
                    .append(warehouse.warehouse())
                    .append(": ")
                    .append(warehouse.total());
        }
    }

    private void handleProductSearch(
            MessageBody body,
            Long maxUserId,
            Long chatId,
            String article
    ) {
        if (article == null || article.isBlank()) {
            sendReplyWithMenuButton(
                    chatId,
                    "Введите артикул текстовым сообщением."
            );
            return;
        }

        String requestId = body.getMid();

        if (requestId == null || requestId.isBlank()) {
            log.warn(
                    "У сообщения MAX отсутствует mid. maxUserId={}",
                    maxUserId
            );

            sendReplyWithMenuButton(
                    chatId,
                    "Не удалось определить ID сообщения. Попробуйте отправить артикул еще раз."
            );
            return;
        }

        String normalizedArticle = article.trim();

        try {
            ProductSearchResponse response =
                    productSearchService.search(
                            maxUserId,
                            requestId,
                            normalizedArticle
                    );

            String reply = formatResponse(response, normalizedArticle);

            sendReplyWithMenuButton(chatId, reply);

        } catch (RuntimeException e) {
            log.error(
                    "Ошибка поиска товара. maxUserId={}, requestId={}, article={}",
                    maxUserId,
                    requestId,
                    normalizedArticle,
                    e
            );

            sendReplyWithMenuButton(
                    chatId,
                    "Не удалось выполнить поиск товара из-за технической ошибки. Попробуйте позже."
            );
        }
    }

    private String formatResponse(ProductSearchResponse response, String requestedArticle) {
        if(response == null
                || response.result() == null
                || response.result().status() == null){
            throw new IllegalStateException("Ответ 1С не содержит результата поиска или статуса.");
        }

        return switch(response.result().status()){
            case NOT_FOUND ->
                formatNotFound(
                        requestedArticle,
                        response.result().managerEmail(),
                        response.result().managerPhone()
                );

            case FOUND ->
                formatItems(response.result().items(), response.result().managerEmail(), response.result().managerPhone());
            case SEVERAL_FOUND ->
                "По указанному артикулу найдено несколько товаров:\n" + formatItems(response.result().items(),
                        response.result().managerEmail(),
                        response.result().managerPhone());

        };
    }
    private String formatNotFound(String article, String managerEmail, String managerPhone){
        return "Не найден товар с артикулом: '"
                + escapedMarkdown(article)
                + "'.\n"
                + "Обратитесь к менеджеру по почте "
                + managerEmail
                + ", либо по телефону "
                + managerPhone
                +".";
    }

    private void sendReplyWithMenuButton(Long chatId, String text) {
        sendReply(chatId, text);
        sendMainMenuButton(chatId);
    }

    private void sendMainMenuButton(Long chatId) {
        try{
            sender.sendMainMenuButton(chatId);
        }catch(ApiException e){
            log.error("Не удалось отправить кнопку меню. chatId={}", chatId, e);
        }
    }

    private String escapedMarkdown(String value){
        String specialCharacter = "\\`*_{}[]()#+-.!|>~";

        StringBuilder escaped = new StringBuilder();

        for(char c : value.toCharArray()){
            if(specialCharacter.indexOf(c) >= 0){
                escaped.append("\\");
            }
            escaped.append(c);
        }

        return escaped.toString();
    }
}
