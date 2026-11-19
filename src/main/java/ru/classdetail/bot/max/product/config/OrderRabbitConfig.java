package ru.classdetail.bot.max.product.config;

import org.springframework.amqp.core.*;

import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;

@Component
public class OrderRabbitConfig {
    public static final String ORDER_EXCHANGE = "bot.order.exchange";
    public static final String ORDER_REQUEST_QUEUE = "bot.order.request.queue";
    public static final String ORDER_REQUEST_ROUTING_KEY = "bot.order.request";

    @Bean
    public DirectExchange orderExchange(){
        return new DirectExchange(ORDER_EXCHANGE, true, false);
    }

    @Bean
    public Queue orderRequestQueue() {
        return QueueBuilder.durable(ORDER_REQUEST_QUEUE).build();
    }

    @Bean
    public Binding orderRequestBinding(
            Queue orderRequestQueue,
            DirectExchange orderExchange
    ){
        return BindingBuilder
                .bind(orderRequestQueue)
                .to(orderExchange)
                .with(ORDER_REQUEST_ROUTING_KEY);
    }

}