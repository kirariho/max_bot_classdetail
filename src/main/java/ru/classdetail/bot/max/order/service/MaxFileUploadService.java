package ru.classdetail.bot.max.order.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import ru.classdetail.bot.client.ApiException;
import ru.classdetail.bot.client.api.UploadApi;
import ru.classdetail.bot.client.model.FileAttachment;
import ru.classdetail.bot.client.model.UploadEndpoint;
import ru.classdetail.bot.client.model.UploadType;
import ru.classdetail.bot.client.model.UploadedInfo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

@Service

public class MaxFileUploadService {
    private final UploadApi uploadApi;
    private final RestClient restClient;


    public MaxFileUploadService(UploadApi uploadApi){
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);

        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
        this.uploadApi = uploadApi;
    }

    public String upload(byte[] bytes, String filename, String contentType){
       if(bytes == null || bytes.length == 0) throw new IllegalArgumentException("Нельзя загрузить пустой файл в MAX.");

       try{
           UploadEndpoint endpoint = uploadApi.getUploadUrl(UploadType.FILE);
           if(endpoint == null || endpoint.getUrl() == null || endpoint.getUrl().isBlank())
               throw new IllegalStateException("MAX не вернул URL загрузки файла.");

           URI uri = URI.create(endpoint.getUrl());
           if(!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)
               throw new IllegalStateException("MAX вернул недопустимый URL для загрузки.");

           ByteArrayResource resource = new ByteArrayResource(bytes){
               @Override public String getFilename(){return filename;}
           };
           MultipartBodyBuilder multipart = new MultipartBodyBuilder();
           multipart.part("data", resource)
                   .filename(filename)
                   .contentType(MediaType.parseMediaType(contentType));

           UploadedInfo uploaded = restClient.post()
                   .uri(uri)
                   .contentType(MediaType.MULTIPART_FORM_DATA)
                   .body(multipart.build())
                   .retrieve()
                   .body(UploadedInfo.class);

           String token = uploaded == null ? null : uploaded.getToken();
           if(token == null || token.isBlank()) throw new IllegalStateException("MAX не вернул токен загруженного файла.");
           return token;
       }catch(ApiException e){
           throw new IllegalStateException("Не удалось получить URL загрузки файоа MAX.", e);
       }
    }


}
