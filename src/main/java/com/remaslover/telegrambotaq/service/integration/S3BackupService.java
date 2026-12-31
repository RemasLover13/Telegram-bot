package com.remaslover.telegrambotaq.service.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.remaslover.telegrambotaq.entity.User;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.net.URI;
import java.util.Collections;
import java.util.List;

@Service
@Slf4j
public class S3BackupService {

    private final S3Client s3Client;
    private final String bucket;
    private final ObjectMapper objectMapper;


    public S3BackupService(@Value("${yandex.s3.endpoint}") String endpoint,
                           @Value("${yandex.s3.region}") String region,
                           @Value("${yandex.s3.bucket}") String bucket,
                           @Value("${yandex.s3.key-id}") String keyId,
                           @Value("${yandex.s3.secret}") String secret,
                           ObjectMapper objectMapper) {
        this.bucket = bucket;
        this.objectMapper = objectMapper;

        AwsCredentials credentials = AwsBasicCredentials.create(keyId, secret);
        this.s3Client = S3Client.builder()
                .httpClient(ApacheHttpClient.create())
                .region(Region.of(region))
                .endpointOverride(URI.create(endpoint))
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                .build();
    }

    public void saveAll(List<User> users) {
        try {
            byte[] json = objectMapper.writeValueAsBytes(users);
            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(bucket)
                    .key("users.json")
                    .contentType("application/json")
                    .build();
            s3Client.putObject(request, RequestBody.fromBytes(json));
            log.info("S3: сохранено {} пользователей", users.size());
        } catch (Exception ex) {
            log.warn("S3: ошибка сохранения: {}", ex.getMessage());
        }
    }

    public List<User> loadAll() {
        try {
            GetObjectRequest request = GetObjectRequest.builder()
                    .bucket(bucket)
                    .key("users.json")
                    .build();
            byte[] json = s3Client.getObject(request).readAllBytes();
            return objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, User.class));
        } catch (Exception ex) {
            log.warn("S3: ошибка чтения (возможно, файла ещё нет): {}", ex.getMessage());
            return Collections.emptyList();
        }
    }
}
