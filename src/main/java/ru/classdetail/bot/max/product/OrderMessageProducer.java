package ru.classdetail.bot.max.product;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.max.order.data.OrderMessageRequest;

import java.util.Date;
import java.util.concurrent.TimeUnit;

import static ru.classdetail.bot.max.product.config.OrderRabbitConfig.ORDER_EXCHANGE;
import static ru.classdetail.bot.max.product.config.OrderRabbitConfig.ORDER_REQUEST_ROUTING_KEY;

@Service
public class OrderMessageProducer {
    private final RabbitTemplate rabbitTemplate;
    private final RetryTemplate retryTemplate;

    public OrderMessageProducer(
            RabbitTemplate rabbitTemplate,
            RetryTemplate retryTemplate){
        this.rabbitTemplate = rabbitTemplate;
        this.retryTemplate = retryTemplate;
    }

    public void send(OrderMessageRequest request, byte[] fileBytes){

        if(request == null || fileBytes == null || fileBytes.length == 0)
            throw new IllegalArgumentException("Невозможно передать пустой заказ в RabbitMQ.");
        if(fileBytes.length != request.fileSize())
            throw new IllegalArgumentException("Размер файоа не совпадает с метаданными заказа.");

        MessageProperties properties = new MessageProperties();

        properties.setContentType(request.contentType());
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);

        properties.setMessageId(request.requestId().toString());
        properties.setCorrelationId(request.requestId().toString());

        properties.setTimestamp(new Date());
        properties.setHeader("contractVersion", "1");
        properties.setHeader("messageType", "ORDER_REQUEST");

        properties.setHeader("requestId", request.requestId().toString());
        properties.setHeader("maxUserId", request.maxUserId());
        properties.setHeader("chatId", request.chatId());
        properties.setHeader("filename", request.filename());
        properties.setHeader("contentType", request.contentType());
        properties.setHeader("fileSize", (long) request.fileSize());

        retryTemplate.execute(context -> {
            CorrelationData correlationData = new CorrelationData(request.requestId() + "-" + context.getRetryCount());
            rabbitTemplate.send(ORDER_EXCHANGE, ORDER_REQUEST_ROUTING_KEY, new Message(fileBytes, properties), correlationData);

            try{
                CorrelationData.Confirm confirm = correlationData.getFuture().get(10, TimeUnit.SECONDS);

                if(!confirm.ack())
                    throw new IllegalStateException("RabbitMQ не подтвердил публикацию заказа: " +confirm.reason());
                if(correlationData.getReturned() != null)
                    throw new IllegalStateException("RabbitMQ вернул сообщение: маршрут не найден.");
                return null;
            }catch(Exception e){
                throw new IllegalStateException("Не удалось подтвердить публикацию заказа в RabbitMQ.", e);
            }

        });
    }
}
