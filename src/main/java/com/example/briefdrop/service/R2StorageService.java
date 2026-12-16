package com.example.briefdrop.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.UUID;

/**
 * Stores uploads in a Cloudflare R2 bucket through the S3-compatible API.
 */
@Service
@ConditionalOnProperty(name = "briefdrop.storage.type", havingValue = "r2")
public class R2StorageService implements StorageService {

    private final S3Client s3Client;
    private final String bucket;

    public R2StorageService(
            @Value("${briefdrop.storage.r2.endpoint:}") String endpoint,
            @Value("${briefdrop.storage.r2.bucket:}") String bucket,
            @Value("${briefdrop.storage.r2.access-key:}") String accessKey,
            @Value("${briefdrop.storage.r2.secret-key:}") String secretKey) {
        this.bucket = bucket;

        var credentials = StaticCredentialsProvider.create(
            AwsBasicCredentials.create(accessKey, secretKey));

        this.s3Client = S3Client.builder()
            .endpointOverride(URI.create(endpoint))
            .region(Region.of("auto"))
            .credentialsProvider(credentials)
            .serviceConfiguration(S3Configuration.builder()
                .pathStyleAccessEnabled(true)
                .build())
            .build();
    }

    @Override
    public String store(MultipartFile file, String safeFilename) throws IOException {
        String key = UUID.randomUUID() + "_" + safeFilename;
        try (InputStream in = file.getInputStream()) {
            s3Client.putObject(
                PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    // Never trust the browser-provided content type: store every
                    // upload as an opaque attachment so R2 cannot serve scripts.
                    .contentType("application/octet-stream")
                    .contentDisposition("attachment")
                    .build(),
                RequestBody.fromInputStream(in, file.getSize()));
        }
        return key;
    }

    @Override
    public String storeBytes(byte[] bytes, String safeFilename) throws IOException {
        String key = UUID.randomUUID() + "_" + safeFilename;
        byte[] body = bytes == null ? new byte[0] : bytes;
        try {
            s3Client.putObject(
                PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    .contentType("application/octet-stream")
                    .contentDisposition("attachment")
                    .build(),
                RequestBody.fromBytes(body));
        } catch (S3Exception e) {
            throw new IOException("Failed to store object in R2: " + key, e);
        }
        return key;
    }

    @Override
    public Resource loadAsResource(String storageKey) throws IOException {
        return new ByteArrayResource(loadBytes(storageKey));
    }

    @Override
    public byte[] loadBytes(String storageKey) throws IOException {
        try (InputStream in = openStream(storageKey)) {
            return in.readAllBytes();
        }
    }

    @Override
    public InputStream openStream(String storageKey) throws IOException {
        try {
            return s3Client.getObject(
                GetObjectRequest.builder().bucket(bucket).key(storageKey).build());
        } catch (S3Exception e) {
            throw new IOException("Failed to load object from R2: " + storageKey, e);
        }
    }

    @Override
    public boolean exists(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return false;
        }
        try {
            s3Client.headObject(
                HeadObjectRequest.builder().bucket(bucket).key(storageKey).build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (S3Exception e) {
            return false;
        }
    }

    @Override
    public void delete(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }
        try {
            s3Client.deleteObject(
                DeleteObjectRequest.builder().bucket(bucket).key(storageKey).build());
        } catch (S3Exception e) {
            // Deletion is best-effort; a missing object must not fail the flow.
        }
    }
}
