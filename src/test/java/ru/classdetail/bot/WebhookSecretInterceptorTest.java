package ru.classdetail.bot;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import ru.classdetail.bot.max.config.MaxProperties;
import ru.classdetail.bot.max.webhook.WebhookSecretInterceptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Проверка секрета webhook: без правильного заголовка
 * X-Max-Bot-Api-Secret запрос не должен доходить до обработчика.
 */
class WebhookSecretInterceptorTest {

    private static final String SECRET = "top-secret-123";

    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final HttpServletResponse response = mock(HttpServletResponse.class);

    private static WebhookSecretInterceptor interceptorWith(String webhookSecret, String legacySecret) {
        MaxProperties properties = new MaxProperties();
        properties.setWebhookSecret(legacySecret);
        properties.getWebhook().setSecret(webhookSecret);
        return new WebhookSecretInterceptor(properties);
    }

    @Test
    void allowsRequestWithValidSecret() {
        when(request.getHeader("X-Max-Bot-Api-Secret")).thenReturn(SECRET);

        assertTrue(interceptorWith(SECRET, null).preHandle(request, response, new Object()));
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void rejectsRequestWithWrongSecret() {
        when(request.getHeader("X-Max-Bot-Api-Secret")).thenReturn("wrong");
        when(request.getRemoteAddr()).thenReturn("10.0.0.1");

        assertFalse(interceptorWith(SECRET, null).preHandle(request, response, new Object()));
        verify(response).setStatus(HttpServletResponse.SC_FORBIDDEN);
    }

    @Test
    void rejectsRequestWithoutSecretHeader() {
        when(request.getHeader("X-Max-Bot-Api-Secret")).thenReturn(null);
        when(request.getRemoteAddr()).thenReturn("10.0.0.1");

        assertFalse(interceptorWith(SECRET, null).preHandle(request, response, new Object()));
        verify(response).setStatus(HttpServletResponse.SC_FORBIDDEN);
    }

    @Test
    void rejectsEverythingWhenSecretIsNotConfigured() {
        when(request.getHeader("X-Max-Bot-Api-Secret")).thenReturn(SECRET);

        assertFalse(interceptorWith(null, null).preHandle(request, response, new Object()));
        verify(response).setStatus(HttpServletResponse.SC_FORBIDDEN);
    }

    @Test
    void fallsBackToLegacySecretProperty() {
        when(request.getHeader("X-Max-Bot-Api-Secret")).thenReturn(SECRET);

        assertTrue(interceptorWith("  ", SECRET).preHandle(request, response, new Object()));
    }

    @Test
    void prefersWebhookSecretOverLegacyValue() {
        when(request.getHeader("X-Max-Bot-Api-Secret")).thenReturn(SECRET);

        assertTrue(interceptorWith(SECRET, "legacy-value").preHandle(request, response, new Object()));
    }
}