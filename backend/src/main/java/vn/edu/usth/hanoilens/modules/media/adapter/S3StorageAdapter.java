package vn.edu.usth.hanoilens.modules.media.adapter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ChecksumMode;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;
import vn.edu.usth.hanoilens.modules.media.config.S3Properties;
import vn.edu.usth.hanoilens.modules.media.service.ImageValidationException;

@Component
public class S3StorageAdapter {

    private static final Logger log = LoggerFactory.getLogger(S3StorageAdapter.class);

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final S3Properties properties;

    public S3StorageAdapter(S3Client s3Client, S3Presigner s3Presigner, S3Properties properties) {
        this.s3Client = s3Client;
        this.s3Presigner = s3Presigner;
        this.properties = properties;
    }

    public String generatePresignedPutUrl(String objectKey, String contentType, String sha256Base64, Duration duration) {
        PutObjectRequest.Builder requestBuilder = PutObjectRequest.builder()
                .bucket(properties.getBucket())
                .key(objectKey)
                .contentType(contentType);

        if (sha256Base64 != null && !sha256Base64.isBlank()) {
            requestBuilder.checksumSHA256(sha256Base64);
        }

        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(duration)
                .putObjectRequest(requestBuilder.build())
                .build();

        PresignedPutObjectRequest presigned = s3Presigner.presignPutObject(presignRequest);
        return presigned.url().toString();
    }

    public String generatePresignedGetUrl(String objectKey, Duration duration) {
        GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                .bucket(properties.getBucket())
                .key(objectKey)
                .build();

        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(duration)
                .getObjectRequest(getObjectRequest)
                .build();

        PresignedGetObjectRequest presigned = s3Presigner.presignGetObject(presignRequest);
        return presigned.url().toString();
    }

    public Optional<String> extractObjectKey(String storageUri) {
        if (storageUri == null || storageUri.isBlank()) {
            return Optional.empty();
        }
        String prefix = "s3://" + properties.getBucket() + "/";
        if (!storageUri.startsWith(prefix) || storageUri.length() <= prefix.length()) {
            return Optional.empty();
        }
        return Optional.of(storageUri.substring(prefix.length()));
    }

    /**
     * Converts an internal {@code s3://<bucket>/<key>} storage URI into a short-lived presigned
     * HTTP(S) GET URL. Returns {@code null} rather than ever exposing a raw {@code s3://} URI.
     */
    public String toPresignedGetUrl(String storageUri, Duration duration) {
        return extractObjectKey(storageUri)
                .map(key -> generatePresignedGetUrl(key, duration))
                .orElse(null);
    }

    public boolean doesObjectExist(String objectKey) {
        try {
            s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(properties.getBucket())
                    .key(objectKey)
                    .build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return false;
            }
            log.warn("S3 error checking object existence: status={} exception={}",
                    e.statusCode(), e.getClass().getSimpleName());
            throw e;
        }
    }

    public Optional<HeadObjectResponse> headObject(String objectKey) {
        try {
            HeadObjectResponse response = s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(properties.getBucket())
                    .key(objectKey)
                    .checksumMode(ChecksumMode.ENABLED)
                    .build());
            return Optional.of(response);
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return Optional.empty();
            }
            throw e;
        }
    }

    public Optional<byte[]> getObjectBytes(String objectKey, long maxBytes) {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive.");
        }
        try (ResponseInputStream<GetObjectResponse> response = s3Client.getObject(GetObjectRequest.builder()
                .bucket(properties.getBucket())
                .key(objectKey)
                .build())) {
            Long contentLength = response.response() != null ? response.response().contentLength() : null;
            if (contentLength != null && contentLength > maxBytes) {
                response.abort();
                throw ImageValidationException.tooLarge("Stored object exceeds maximum allowed byte size.");
            }

            int initialCapacity = (contentLength != null && contentLength > 0 && contentLength <= 65_536)
                    ? contentLength.intValue()
                    : 8_192;
            ByteArrayOutputStream output = new ByteArrayOutputStream(initialCapacity);
            byte[] buffer = new byte[8_192];
            long totalRead = 0;
            int bytesRead;
            while ((bytesRead = response.read(buffer)) != -1) {
                totalRead += bytesRead;
                if (totalRead > maxBytes) {
                    response.abort();
                    throw ImageValidationException.tooLarge("Stored object exceeds maximum allowed byte size.");
                }
                output.write(buffer, 0, bytesRead);
            }
            return Optional.of(output.toByteArray());
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return Optional.empty();
            }
            log.warn("S3 error reading object: status={} exception={}",
                    e.statusCode(), e.getClass().getSimpleName());
            throw e;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read object bytes from S3.", e);
        }
    }

    public void putObjectBytes(String objectKey, byte[] data, String contentType) {
        if (objectKey == null || objectKey.isBlank()) {
            throw new IllegalArgumentException("objectKey must not be blank.");
        }
        if (data == null) {
            throw new IllegalArgumentException("data must not be null.");
        }
        try {
            s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(properties.getBucket())
                            .key(objectKey)
                            .contentType(contentType)
                            .build(),
                    RequestBody.fromBytes(data));
        } catch (S3Exception e) {
            log.warn("S3 error uploading derived object: status={} exception={}",
                    e.statusCode(), e.getClass().getSimpleName());
            throw e;
        }
    }

    public void deleteObject(String objectKey) {
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(properties.getBucket())
                    .key(objectKey)
                    .build());
        } catch (NoSuchKeyException e) {
            // Already absent; deletion is idempotent.
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return;
            }
            log.warn("S3 error deleting object: status={} exception={}",
                    e.statusCode(), e.getClass().getSimpleName());
            throw e;
        }
    }

    public String getStorageUri(String objectKey) {
        return "s3://" + properties.getBucket() + "/" + objectKey;
    }

    public String getBucket() {
        return properties.getBucket();
    }
}
