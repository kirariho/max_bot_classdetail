package ru.classdetail.bot.max.order.handler;

import org.springframework.stereotype.Service;
import ru.classdetail.bot.client.model.FileAttachment;
import ru.classdetail.bot.max.order.service.MaxFileDownloadService;
import ru.classdetail.bot.max.product.OrderMessageProducer;

import java.util.Locale;

@Service
public class OrderFileHandler {
    private final MaxFileDownloadService fileDownloadService;
    private final OrderMessageProducer orderMessageProducer;

    public OrderFileHandler(
            MaxFileDownloadService fileDownloadService,
            OrderMessageProducer orderMessageProducer){
        this.fileDownloadService = fileDownloadService;
        this.orderMessageProducer = orderMessageProducer;
    }

    public void handle(
            FileAttachment attachment,
            Long maxUserId,
            Long chatId,
            String requestId
    ){

        validateAttachment(attachment);
    }

    private void validateAttachment(FileAttachment attachment) {

        if(attachment == null){
            throw new IllegalArgumentException("Файл не найден во вложениях сообщения.");
        }

        if(attachment.getFilename() == null || attachment.getFilename().isBlank()){
            throw new IllegalArgumentException("У файла отсутствует имя.");
        }

        if(attachment.getSize() == null || attachment.getSize() <= 0){
            throw new IllegalArgumentException("Некорректный размер файла.");
        }

        resolveContentType(attachment.getFilename());

    }

    private String resolveContentType(String filename) {

        String normalizedFilename =  filename.toLowerCase(Locale.ROOT);

        if(normalizedFilename.endsWith(".xlsx")){
            return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        }

        if(normalizedFilename.endsWith(".xls")){
            return "application/vnd.ms-excel";
        }

        throw new IllegalArgumentException("Поддерживаются только файлы Excel: .xlsx и .xls");
    }

}
