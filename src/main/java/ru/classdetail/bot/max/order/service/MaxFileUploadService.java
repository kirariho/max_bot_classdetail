package ru.classdetail.bot.max.order.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import ru.classdetail.bot.client.ApiException;
import ru.classdetail.bot.client.api.UploadApi;
import ru.classdetail.bot.client.model.UploadEndpoint;
import ru.classdetail.bot.client.model.UploadType;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

@Service
@Slf4j
public class MaxFileUploadService {
    private static final String CRLF = "\r\n";
    private static final String FORM_FIELD_NAME = "data";
    private final UploadApi uploadApi;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String maxToken;

    public MaxFileUploadService(UploadApi uploadApi, ObjectMapper objectMapper,
                                @Value("${max.token}") String maxToken) {
        this.maxToken = maxToken;
        this.uploadApi = uploadApi;
        this.objectMapper = objectMapper;
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        this.restClient = RestClient.builder()
                .requestFactory(new JdkClientHttpRequestFactory(client)).build();
    }

    public String upload(byte[] bytes, String filename, String contentType) {
        if (bytes == null || bytes.length == 0)
            throw new IllegalArgumentException("Нельзя загрузить пустой файл в MAX.");
        if (filename == null || filename.isBlank())
            throw new IllegalArgumentException("Имя файла не может быть пустым.");
        if (contentType == null || contentType.isBlank())
            throw new IllegalArgumentException("Content-Type файла не может быть пустым.");

        try {
            UploadEndpoint endpoint = uploadApi.getUploadUrl(UploadType.FILE);

            if (endpoint == null || endpoint.getUrl() == null || endpoint.getUrl().isBlank())
                throw new IllegalStateException("MAX не вернул URL загрузки файла.");


            URI uri = URI.create(endpoint.getUrl());
            validateUploadUri(uri);
            String tokenFromUrl = endpoint.getToken();
            String boundary = UUID.randomUUID().toString().replace("-", "");
            byte[] multipartBody = buildMultipartBody(bytes, filename, contentType, boundary);

            log.info(
                    "MAX upload request: host={}, path={}, hasSig={}, boundaryPresent={}",
                    uri.getHost(),
                    uri.getPath(),
                    uri.getQuery() != null && uri.getQuery().contains("sig"),
                    !boundary.isBlank()
            );

            String body = restClient.post()
                    .uri(uri)
                    .accept(MediaType.ALL)
                    .contentType(
                            MediaType.parseMediaType(
                                    "multipart/form-data; boundary=" + boundary
                            )
                    )
                    .body(multipartBody)
                    .exchange((request, response) -> {
                        String responseBody = response.getBody() == null
                                ? ""
                                : new String(
                                        response.getBody().readAllBytes(), StandardCharsets.UTF_8);
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            throw new IllegalStateException("MAX отклонил загрузку файла. HTTP "
                                    + response.getStatusCode()
                                    + " , contentType="
                                    + response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE)
                                    + ", body=" + responseBody);
                        }
                        log.info("MAX upload response: status={}, contentType={}, bodyPrefix={}",
                                response.getStatusCode(),
                                response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE),
                                responseBody.substring(0, Math.min(responseBody.length(), 500)));
                        return responseBody;
                    });

            String token = firstNonBlank(tokenFromUrl, extractToken(body));
            if (token == null) {
                throw new IllegalStateException("MAX не вернул токен ни в /uploads, ни в ответе загрузки.");
            }
            return token;
        } catch (ApiException e) {
            throw new IllegalStateException("Не удалось получить URL загрузки файла MAX.", e);
        }
    }

    private String extractToken(String body) {
        if (body == null || body.isBlank()) return null;

        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode token = root == null ? null : root.get("token");

            return token == null || token.isNull() || token.asText().isBlank()
                    ? null
                    : token.asText();
        } catch (IOException e) {
            log.warn("Ответ MAX после загрузки файла не является JSON.");
            return null;
        }
    }

    private String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first
                : second != null && !second.isBlank() ? second : null;
    }

    private void validateUploadUri(URI uri){
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null) {
            throw new IllegalStateException("MAX вернул недопустимый URL загрузки.");
        }
    }

    private byte[] buildMultipartBody(
            byte[] fileBytes,
            String filename,
            String contentType,
            String boundary
    ) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();

            out.write(("--" + boundary + CRLF).getBytes(StandardCharsets.UTF_8));
            out.write((
                    "Content-Disposition: form-data; name=\""
                            + FORM_FIELD_NAME
                            + "\"; filename=\"" + filename + "\""
                            + CRLF
            ).getBytes(StandardCharsets.UTF_8));
            out.write((
                    "Content-Type: " + contentType + CRLF
            ).getBytes(StandardCharsets.UTF_8));
            out.write(CRLF.getBytes(StandardCharsets.UTF_8));
            out.write(fileBytes);
            out.write(CRLF.getBytes(StandardCharsets.UTF_8));
            out.write(("--" + boundary + "--" + CRLF).getBytes(StandardCharsets.UTF_8));

            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(
                    "РќРµ СѓРґР°Р»РѕСЃСЊ СЃРѕР±СЂР°С‚СЊ multipart-С‚РµР»Рѕ РґР»СЏ Р·Р°РіСЂСѓР·РєРё С„Р°Р№Р»Р°.",
                    e
            );
        }
    }
}

