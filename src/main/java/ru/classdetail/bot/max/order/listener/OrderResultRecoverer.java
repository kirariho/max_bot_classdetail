package ru.classdetail.bot.max.order.listener;

import org.jspecify.annotations.NonNull;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.stereotype.Component;
import ru.classdetail.bot.max.order.model.OrderStatus;
import ru.classdetail.bot.max.order.service.OrderRequestService;

import java.util.UUID;

@Component
public class OrderResultRecoverer implements MessageRecoverer {
    private final OrderRequestService orderRequestService;

    public OrderResultRecoverer(OrderRequestService orderRequestService){this.orderRequestService = orderRequestService;}

    @Override
    public void recover(Message message, @NonNull Throwable cause){
        String correlationId = message.getMessageProperties().getCorrelationId();
        if(correlationId != null){
            try{
                orderRequestService.updateStatus(UUID.fromString(correlationId), OrderStatus.FAILED, "RESULT_RETRY_EXHAUSTED");
            }catch(RuntimeException ignored){
                //Сообщение все равно будет направлено в DLQ, отсутствие записи фиксируется логированием контейнера.
            }
        }
        throw new AmqpRejectAndDontRequeueException("Обработка результата 1С исчерпала количество попыток.", cause);
    }

}
