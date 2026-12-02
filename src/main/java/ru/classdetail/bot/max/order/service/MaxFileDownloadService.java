package ru.classdetail.bot.max.order.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import ru.classdetail.bot.client.model.FileAttachment;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

@Service
public class MaxFileDownloadService {
    private final RestClient restClient;
    private final long maxFileSizeBytes;
    public MaxFileDownloadService(
            RestClient.Builder builder,
            @Value("${bot.order.max-file-size-bytes}")
            long maxFileSizeBytes
    ) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        JdkClientHttpRequestFactory requestFactory =
                new JdkClientHttpRequestFactory(httpClient);

        this.restClient = builder.clone()
                .requestFactory(requestFactory)
                .build();

        this.maxFileSizeBytes = maxFileSizeBytes;
    }

    public byte[] download(FileAttachment attachment) {
        if (attachment == null || attachment.getPayload() == null) {
            throw new IllegalArgumentException(
                    "Отсутствуют данные файлового вложения MAX."
            );
        }

        String url = attachment.getPayload().getUrl();

        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException(
                    "MAX не передал URL файла."
            );
        }

        Long expectedSize = attachment.getSize();

        if (expectedSize == null || expectedSize <= 0) {
            throw new IllegalArgumentException(
                    "MAX вернул некорректный размер файла."
            );
        }

        if (expectedSize > maxFileSizeBytes) {
            throw new IllegalArgumentException(
                    "Размер файла превышает допустимый лимит."
            );
        }

        URI uri = URI.create(url);

        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null
                || uri.getUserInfo() != null) {
            throw new IllegalArgumentException(
                    "Недопустимый URL файлового вложения."
            );
        }

        return restClient.get()
                .uri(uri)
                .exchange((request, response) -> {
                    if (!response.getStatusCode().is2xxSuccessful()) {
                        throw new IllegalStateException(
                                "Не удалось скачать файл MAX. HTTP "
                                        + response.getStatusCode()
                        );
                    }

                    try (
                            InputStream inputStream = response.getBody();
                            ByteArrayOutputStream outputStream =
                                    new ByteArrayOutputStream()
                    ) {
                        byte[] buffer = new byte[8192];
                        int bytesRead;
                        long totalBytes = 0;

                        while ((bytesRead = inputStream.read(buffer)) != -1) {
                            totalBytes += bytesRead;

                            if (totalBytes > maxFileSizeBytes) {
                                throw new IllegalStateException(
                                        "Файл превышает допустимый размер."
                                );
                            }

                            outputStream.write(buffer, 0, bytesRead);
                        }

                        if (totalBytes != expectedSize) {
                            throw new IllegalStateException(
                                    "Размер скачанного файла не совпадает "
                                            + "с размером, указанным в MAX."
                            );
                        }

                        return outputStream.toByteArray();

                    } catch (IOException e) {
                        throw new IllegalStateException(
                                "Ошибка чтения файла из MAX.",
                                e
                        );
                    }
                });

    }
}
