package ru.classdetail.bot.max.product;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.max.order.data.OrderMessageRequest;

import static ru.classdetail.bot.max.product.config.OrderRabbitConfig.ORDER_EXCHANGE;
import static ru.classdetail.bot.max.product.config.OrderRabbitConfig.ORDER_REQUEST_ROUTING_KEY;

@Service
public class OrderMessageProducer {


    private final RabbitTemplate rabbitTemplate;

    public OrderMessageProducer(RabbitTemplate rabbitTemplate){
        this.rabbitTemplate = rabbitTemplate;
    }

    public void send(OrderMessageRequest request, byte[] fileBytes){

        if(request == null || fileBytes == null || fileBytes.length == 0){
            throw new IllegalArgumentException("Невозможно передать пустой заказ в RabbitMQ.");
        }

        MessageProperties properties = new MessageProperties();

        properties.setContentType(request.contentType());
        properties.setContentLength(fileBytes.length);
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);

        properties.setMessageId(request.requestId());
        properties.setCorrelationId(request.requestId());

        properties.setHeader("requestId", request.requestId());
        properties.setHeader("maxUserId", request.maxUserId());
        properties.setHeader("chatId", request.chatId());
        properties.setHeader("filename", request.filename());
        properties.setHeader("contentType", request.contentType());
        properties.setHeader("fileSize", request.fileSize());

        Message messageRabbit = new Message(fileBytes, properties);

        rabbitTemplate.send(ORDER_EXCHANGE, ORDER_REQUEST_ROUTING_KEY, messageRabbit);
    }
}
