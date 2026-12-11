package ru.classdetail.bot.load;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import ru.classdetail.bot.client.model.SendMessageResult;
import ru.classdetail.bot.max.order.service.MaxFileUploadService;
import ru.classdetail.bot.max.product.OrderMessageProducer;
import ru.classdetail.bot.max.service.sender.MessageSender;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Подменяет внешние системы заглушками, чтобы нагрузочный тест
 * измерял скорость самого приложения, а не сети и 1С.
 *
 * Заглушки считают вызовы: по этим счётчикам удобно проверять,
 * что под нагрузкой не появилось лишних обращений — например,
 * повторных уведомлений пользователю.
 */
@TestConfiguration
public class LoadTestDoubles {

    @Bean
    @Primary
    public LoadCounters loadCounters() {
        return new LoadCounters();
    }

    @Bean
    @Primary
    public LoadProbe loadProbe(JdbcTemplate jdbcTemplate) {
        return new LoadProbe(jdbcTemplate);
    }

    @Bean
    @Primary
    public MessageSender loadMessageSender(LoadCounters counters) {
        return new MessageSender(null) {
            @Override
            public SendMessageResult sendMessage(String text, Long chatId) {
                counters.messagesSent.incrementAndGet();
                return new SendMessageResult();
            }

            @Override
            public SendMessageResult sendFile(String text, String token, Long chatId) {
                counters.filesSent.incrementAndGet();
                return new SendMessageResult();
            }

            @Override
            public void sendContactRequest(Long chatId) {
                counters.contactRequests.incrementAndGet();
            }

            @Override
            public void sendMainMenu(Long chatId) {
                counters.menusSent.incrementAndGet();
            }

            @Override
            public void sendMainMenuButton(Long chatId) {
                counters.menuButtonsSent.incrementAndGet();
            }
        };
    }

    @Bean
    @Primary
    public OrderMessageProducer loadOrderMessageProducer(LoadCounters counters) {
        return new OrderMessageProducer(null, null) {
            @Override
            public void send(ru.classdetail.bot.max.order.data.OrderMessageRequest request,
                             byte[] fileBytes) {
                if (counters.isPublishingFailing()) {
                    throw new IllegalStateException(
                            "Имитация недоступности RabbitMQ (нагрузочный тест)."
                    );
                }

                counters.ordersPublished.incrementAndGet();
            }
        };
    }

    @Bean
    @Primary
    public MaxFileUploadService loadMaxFileUploadService(LoadCounters counters) {
//        return new MaxFileUploadService(null) {
//            @Override
//            public String upload(byte[] bytes, String filename, String contentType) {
//                counters.uploads.incrementAndGet();
//                return "load-token-" + counters.uploads.get();
//            }
//        };
        return null;
    }

    /** Счётчики обращений к внешним системам во время прогона. */
    public static class LoadCounters {
        public final AtomicLong messagesSent = new AtomicLong();
        public final AtomicLong filesSent = new AtomicLong();
        public final AtomicLong contactRequests = new AtomicLong();
        public final AtomicLong menusSent = new AtomicLong();
        public final AtomicLong menuButtonsSent = new AtomicLong();
        public final AtomicLong ordersPublished = new AtomicLong();
        public final AtomicLong uploads = new AtomicLong();

        /**
         * Имитация недоступности брокера: когда включено,
         * публикация заказа бросает исключение.
         */
        private final java.util.concurrent.atomic.AtomicBoolean publishingFails =
                new java.util.concurrent.atomic.AtomicBoolean(false);

        public void failPublishing(boolean value) {
            publishingFails.set(value);
        }

        public boolean isPublishingFailing() {
            return publishingFails.get();
        }

        public void reset() {
            messagesSent.set(0);
            filesSent.set(0);
            contactRequests.set(0);
            menusSent.set(0);
            menuButtonsSent.set(0);
            ordersPublished.set(0);
            uploads.set(0);
            publishingFails.set(false);
        }
    }
}
