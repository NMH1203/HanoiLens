package vn.edu.usth.hanoilens.modules.media.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.net.URL;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import vn.edu.usth.hanoilens.modules.media.config.S3Properties;
import vn.edu.usth.hanoilens.modules.media.service.ImageValidationException;

@ExtendWith(MockitoExtension.class)
class S3StorageAdapterTest {

    @Mock
    private S3Client s3Client;

    @Mock
    private S3Presigner s3Presigner;

    private S3StorageAdapter adapter;

    @BeforeEach
    void setUp() {
        S3Properties props = new S3Properties();
        props.setBucket("hanoilens-media");
        adapter = new S3StorageAdapter(s3Client, s3Presigner, props);
    }

    @Test
    @DisplayName("getObjectBytes returns object bytes when within maxBytes limit")
    void getObjectBytes_withinLimit() {
        byte[] payload = "hello-media".getBytes();
        GetObjectResponse meta = GetObjectResponse.builder().contentLength((long) payload.length).build();
        ResponseInputStream<GetObjectResponse> stream = new ResponseInputStream<>(
                meta, AbortableInputStream.create(new ByteArrayInputStream(payload)));
        when(s3Client.getObject(any(GetObjectRequest.class))).thenReturn(stream);

        Optional<byte[]> result = adapter.getObjectBytes("photos/u/2026/12/sample.jpg", 1024);

        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo(payload);
    }

    @Test
    @DisplayName("getObjectBytes rejects immediately with TOO_LARGE when Content-Length exceeds maxBytes")
    void getObjectBytes_rejectsWhenContentLengthExceedsMax() {
        byte[] payload = new byte[10];
        GetObjectResponse meta = GetObjectResponse.builder().contentLength(5000L).build();
        ResponseInputStream<GetObjectResponse> stream = new ResponseInputStream<>(
                meta, AbortableInputStream.create(new ByteArrayInputStream(payload)));
        when(s3Client.getObject(any(GetObjectRequest.class))).thenReturn(stream);

        assertThatThrownBy(() -> adapter.getObjectBytes("photos/u/2026/12/big.jpg", 1024))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_TOO_LARGE));
    }

    @Test
    @DisplayName("getObjectBytes stops reading and throws TOO_LARGE when stream exceeds maxBytes despite missing/spoofed metadata")
    void getObjectBytes_rejectsWhenStreamExceedsMax() {
        byte[] payload = new byte[2048];
        GetObjectResponse meta = GetObjectResponse.builder().contentLength(512L).build();
        ResponseInputStream<GetObjectResponse> stream = new ResponseInputStream<>(
                meta, AbortableInputStream.create(new ByteArrayInputStream(payload)));
        when(s3Client.getObject(any(GetObjectRequest.class))).thenReturn(stream);

        assertThatThrownBy(() -> adapter.getObjectBytes("photos/u/2026/12/spoofed.jpg", 1024))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_TOO_LARGE));
    }

    @Test
    @DisplayName("getObjectBytes returns Optional.empty() when object does not exist (NoSuchKey or 404)")
    void getObjectBytes_returnsEmptyOnNotFound() {
        when(s3Client.getObject(any(GetObjectRequest.class)))
                .thenThrow(NoSuchKeyException.builder().message("not found").build());
        assertThat(adapter.getObjectBytes("photos/u/missing.jpg", 1024)).isEmpty();

        when(s3Client.getObject(any(GetObjectRequest.class)))
                .thenThrow(S3Exception.builder().statusCode(404).message("Not Found").build());
        assertThat(adapter.getObjectBytes("photos/u/missing404.jpg", 1024)).isEmpty();
    }

    @Test
    @DisplayName("getObjectBytes rejects non-positive maxBytes")
    void getObjectBytes_rejectsNonPositiveLimit() {
        assertThatThrownBy(() -> adapter.getObjectBytes("photos/u/a.jpg", 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("deleteObject issues DeleteObjectRequest for the configured bucket and key")
    void deleteObject_deletesKey() {
        adapter.deleteObject("photos/u/rejected.jpg");

        ArgumentCaptor<DeleteObjectRequest> captor = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3Client).deleteObject(captor.capture());
        assertThat(captor.getValue().bucket()).isEqualTo("hanoilens-media");
        assertThat(captor.getValue().key()).isEqualTo("photos/u/rejected.jpg");
    }

    @Test
    @DisplayName("deleteObject ignores NoSuchKey and 404 responses idempotently")
    void deleteObject_ignoresNotFound() {
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenThrow(NoSuchKeyException.builder().message("missing").build());
        adapter.deleteObject("photos/u/missing.jpg");

        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenThrow(S3Exception.builder().statusCode(404).message("Not Found").build());
        adapter.deleteObject("photos/u/missing404.jpg");
    }

    @Test
    @DisplayName("deleteObject propagates non-404 S3 errors")
    void deleteObject_propagatesServerErrors() {
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenThrow(S3Exception.builder().statusCode(500).message("Internal Error").build());

        assertThatThrownBy(() -> adapter.deleteObject("photos/u/err.jpg"))
                .isInstanceOf(S3Exception.class);
    }

    @Test
    @DisplayName("putObjectBytes uploads derived bytes to the configured bucket with content type")
    void putObjectBytes_uploadsBytes() {
        byte[] derived = new byte[] {1, 2, 3, 4};

        adapter.putObjectBytes("photos/u/derived/p/thumb.jpg", derived, "image/jpeg");

        ArgumentCaptor<PutObjectRequest> reqCaptor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(reqCaptor.capture(), any(RequestBody.class));
        assertThat(reqCaptor.getValue().bucket()).isEqualTo("hanoilens-media");
        assertThat(reqCaptor.getValue().key()).isEqualTo("photos/u/derived/p/thumb.jpg");
        assertThat(reqCaptor.getValue().contentType()).isEqualTo("image/jpeg");
    }

    @Test
    @DisplayName("toPresignedGetUrl signs internal s3:// URI into short-lived HTTP URL and never returns raw s3://")
    void toPresignedGetUrl_signsInternalUriAndRejectsInvalidUri() throws Exception {
        PresignedGetObjectRequest signed = org.mockito.Mockito.mock(PresignedGetObjectRequest.class);
        when(signed.url()).thenReturn(new URL("http://localhost:9000/hanoilens-media/photos/u/derived/p/thumb.jpg?X-Amz-Signature=abc"));
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(signed);

        String url = adapter.toPresignedGetUrl(
                "s3://hanoilens-media/photos/u/derived/p/thumb.jpg", Duration.ofMinutes(10));

        assertThat(url).startsWith("http://localhost:9000/");
        assertThat(url).doesNotStartWith("s3://");

        assertThat(adapter.toPresignedGetUrl("s3://other-bucket/key.jpg", Duration.ofMinutes(10))).isNull();
        assertThat(adapter.toPresignedGetUrl(null, Duration.ofMinutes(10))).isNull();
    }
}
