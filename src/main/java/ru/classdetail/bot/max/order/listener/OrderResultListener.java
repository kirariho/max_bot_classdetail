package ru.classdetail.bot.max.order.listener;

import com.rabbitmq.client.Channel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import ru.classdetail.bot.max.order.service.OrderResultProcessor;

import static ru.classdetail.bot.max.product.config.OrderRabbitConfig.ORDER_RESULT_QUEUE;

import java.io.IOException;

@Slf4j
@Component
public class OrderResultListener {
    private final OrderResultProcessor processor;

    public OrderResultListener(OrderResultProcessor processor){this.processor = processor;}

    @RabbitListener(queues = ORDER_RESULT_QUEUE, containerFactory = "orderResultListenerContainerFactory")
    public void receive(Message message, Channel channel) throws IOException {
        log.info("Получен ответ от 1С по заказу. correlationId={}", message.getMessageProperties().getCorrelationId());
        processor.process(message);
        channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
    }

}
