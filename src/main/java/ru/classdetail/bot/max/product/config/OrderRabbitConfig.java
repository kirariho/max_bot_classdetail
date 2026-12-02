package ru.classdetail.bot.max.product.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import ru.classdetail.bot.max.order.listener.OrderResultRecoverer;


@Configuration
@EnableScheduling
public class OrderRabbitConfig {
    public static final String ORDER_EXCHANGE = "bot.order.exchange";
    public static final String ORDER_REQUEST_QUEUE = "bot.order.request.queue";
    public static final String ORDER_RESULT_QUEUE = "bot.order.result.queue";
    public static final String ORDER_REQUEST_ROUTING_KEY = "order.request.v1";
    public static final String ORDER_RESULT_ROUTING_KEY = "order.result.v1";
    public static final String ORDER_RESULT_DLX = "bot.order.result.dlx";
    public static final String ORDER_RESULT_DLQ = "bot.order.result.dlq";
    public static final String ORDER_RESULT_DLQ_ROUTING_KEY = "order.result.dead";
    public static final String ORDER_REQUEST_DLX = "bot.order.request.dlx";
    public static final String ORDER_REQUEST_DLQ = "bot.order.request.dlq";
    public static final String ORDER_REQUEST_DLQ_ROUTING_KEY = "order.request.dead";

    @Bean
    DirectExchange orderExchange() {
        return new DirectExchange(ORDER_EXCHANGE, true, false);
    }

    @Bean
    DirectExchange orderResultDeadLetterExchange() {
        return new DirectExchange(ORDER_RESULT_DLX, true, false);
    }

    @Bean
    DirectExchange orderRequestDeadLetterExchange() {
        return new DirectExchange(ORDER_REQUEST_DLX, true, false);
    }

    @Bean
    Queue orderRequestQueue() {
        return QueueBuilder.durable(ORDER_REQUEST_QUEUE)
                .deadLetterExchange(ORDER_REQUEST_DLX)
                .deadLetterRoutingKey(ORDER_REQUEST_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    Queue orderResultDeadLetterQueue() {
        return QueueBuilder.durable(ORDER_RESULT_DLQ).build();
    }

    @Bean
    Binding orderRequestBinding(
            @Qualifier("orderRequestQueue") Queue orderRequestQueue,
            @Qualifier("orderExchange") DirectExchange orderExchange
    ) {
        return BindingBuilder
                .bind(orderRequestQueue)
                .to(orderExchange)
                .with(ORDER_REQUEST_ROUTING_KEY);
    }

    @Bean
    Queue orderRequestDeadLetterQueue(){
        return QueueBuilder.durable(ORDER_REQUEST_DLQ).build();
    }

    @Bean
    Queue orderResultQueue(){
        return QueueBuilder.durable(ORDER_RESULT_QUEUE)
                .deadLetterExchange(ORDER_RESULT_DLX)
                .deadLetterRoutingKey(ORDER_RESULT_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    Binding orderRequestDeadLetterBinding(@Qualifier("orderRequestDeadLetterQueue") Queue orderRequestDeadLetterQueue,
                                          @Qualifier("orderRequestDeadLetterExchange") DirectExchange orderRequestDeadLetterExchange) {
        return BindingBuilder.bind(orderRequestDeadLetterQueue).to(orderRequestDeadLetterExchange).with(ORDER_REQUEST_DLQ_ROUTING_KEY);
    }

    @Bean
    Binding orderResultBinding(@Qualifier("orderResultQueue") Queue orderRequsltQueue,
                               @Qualifier("orderExchange") DirectExchange orderExchange) {
        return BindingBuilder.bind(orderRequsltQueue).to(orderExchange).with(ORDER_RESULT_ROUTING_KEY);
    }

    @Bean
    Binding orderResultDeadLetterBinding(@Qualifier("orderResultDeadLetterQueue") Queue orderResultDeadLetterQueue,
                                        @Qualifier("orderResultDeadLetterExchange") DirectExchange orderResultDeadLetterExchange) {
        return BindingBuilder.bind(orderResultDeadLetterQueue).to(orderResultDeadLetterExchange).with(ORDER_RESULT_DLQ_ROUTING_KEY);
    }

    @Bean
    SimpleRabbitListenerContainerFactory orderResultListenerContainerFactory(
            ConnectionFactory connectionFactory,
            MethodInterceptor orderResultRetryInterceptor) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        factory.setAdviceChain(orderResultRetryInterceptor);
        factory.setDefaultRequeueRejected(false);

        return factory;

    }

    @Bean
    RetryTemplate orderPublishRetryTemplate(){
        return RetryTemplate.builder().maxAttempts(3).exponentialBackoff(1_000, 2.0, 5_000).build();
    }

    @Bean
    MethodInterceptor orderResultRetryInterceptor(OrderResultRecoverer recoverer) {
        return RetryInterceptorBuilder.stateless()
                .maxRetries(3)
                .backOffOptions(1_000, 2.0, 10_000)
                .recoverer(recoverer)
                .build();
    }

}


