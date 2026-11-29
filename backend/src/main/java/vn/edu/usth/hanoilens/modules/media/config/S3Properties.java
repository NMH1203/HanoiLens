package vn.edu.usth.hanoilens.modules.media.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "hanoilens.s3")
public class S3Properties {

    private String endpoint = "http://localhost:9000";
    private String publicPresignEndpoint = "";
    private String region = "ap-southeast-1";
    private String bucket = "hanoilens-media";
    private String accessKey = "minioadmin";
    private String secretKey = "minioadmin";
    private int presignedExpiryMinutes = 10;

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getPublicPresignEndpoint() {
        return publicPresignEndpoint;
    }

    public void setPublicPresignEndpoint(String publicPresignEndpoint) {
        this.publicPresignEndpoint = publicPresignEndpoint;
    }

    public String getEffectivePresignEndpoint() {
        return (publicPresignEndpoint != null && !publicPresignEndpoint.isBlank())
                ? publicPresignEndpoint
                : endpoint;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getBucket() {
        return bucket;
    }

    public void setBucket(String bucket) {
        this.bucket = bucket;
    }

    public String getAccessKey() {
        return accessKey;
    }

    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public int getPresignedExpiryMinutes() {
        return presignedExpiryMinutes;
    }

    public void setPresignedExpiryMinutes(int presignedExpiryMinutes) {
        if (presignedExpiryMinutes < 5) {
            this.presignedExpiryMinutes = 5;
        } else if (presignedExpiryMinutes > 10) {
            this.presignedExpiryMinutes = 10;
        } else {
            this.presignedExpiryMinutes = presignedExpiryMinutes;
        }
    }

    public Duration getPresignedExpiryDuration() {
        int bounded = Math.max(5, Math.min(10, presignedExpiryMinutes));
        return Duration.ofMinutes(bounded);
    }
}
