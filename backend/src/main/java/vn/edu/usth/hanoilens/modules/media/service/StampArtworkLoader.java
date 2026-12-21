package vn.edu.usth.hanoilens.modules.media.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.service.EditCatalogueService.ResolvedSticker;

/**
 * Loads sticker and landmark stamp artwork consistently with {@link EditCatalogueService}, supporting:
 * <ol>
 *   <li>S3/MinIO storage URIs ({@code s3://...}) via {@link S3StorageAdapter}.</li>
 *   <li>Bundled static classpath assets under {@code static/media/}.</li>
 *   <li>External {@code https://} artwork URLs guarded against SSRF (private/loopback blocking,
 *       strict timeouts, and a 2 MB byte cap).</li>
 *   <li>Safe fallback to the bundled template resource when custom artwork is unavailable.</li>
 * </ol>
 */
@Component
class StampArtworkLoader {

    record LoadedArtwork(BufferedImage image, boolean customArtwork) {
    }

    private static final Logger log = LoggerFactory.getLogger(StampArtworkLoader.class);
    private static final long MAX_S3_ARTWORK_BYTES = 5L * 1024L * 1024L;
    private static final int MAX_REMOTE_ARTWORK_BYTES = 2 * 1024 * 1024;
    private static final Duration REMOTE_TIMEOUT = Duration.ofSeconds(3);

    private final S3StorageAdapter storageAdapter;
    private final MediaProperties mediaProperties;
    private final HttpClient httpClient;
    private final Map<String, BufferedImage> classpathCache = new ConcurrentHashMap<>();

    StampArtworkLoader(S3StorageAdapter storageAdapter, MediaProperties mediaProperties) {
        this.storageAdapter = storageAdapter;
        this.mediaProperties = mediaProperties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(REMOTE_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    LoadedArtwork load(ResolvedSticker sticker) {
        if (sticker == null) {
            return null;
        }
        String sourceUri = sticker.artworkSourceUri();
        if (sourceUri != null && !sourceUri.isBlank()) {
            BufferedImage custom = loadCustomArtwork(sourceUri.trim());
            if (custom != null) {
                return new LoadedArtwork(custom, true);
            }
        }
        BufferedImage fallback = loadClasspathImage(sticker.fallbackClasspathResource());
        return fallback == null ? null : new LoadedArtwork(fallback, false);
    }

    private BufferedImage loadCustomArtwork(String sourceUri) {
        if (sourceUri.startsWith("s3://")) {
            return loadFromS3(sourceUri);
        }
        String bundledPath = resolveBundledClasspathPath(sourceUri);
        if (bundledPath != null) {
            return loadClasspathImage(bundledPath);
        }
        if (sourceUri.startsWith("https://")) {
            return loadFromSafeHttps(sourceUri);
        }
        return null;
    }

    private BufferedImage loadFromS3(String s3Uri) {
        try {
            Optional<String> key = storageAdapter.extractObjectKey(s3Uri);
            if (key.isEmpty()) {
                return null;
            }
            Optional<byte[]> bytes = storageAdapter.getObjectBytes(key.get(), MAX_S3_ARTWORK_BYTES);
            if (bytes.isEmpty() || bytes.get().length == 0) {
                return null;
            }
            return ImageIO.read(new ByteArrayInputStream(bytes.get()));
        } catch (IOException | RuntimeException ex) {
            log.warn("Failed to load S3 stamp artwork, falling back to default template: exception={}",
                    ex.getClass().getSimpleName());
            return null;
        }
    }

    private String resolveBundledClasspathPath(String sourceUri) {
        String relative = null;
        if (sourceUri.startsWith("/media/")) {
            relative = sourceUri.substring("/media/".length());
        } else {
            String configuredBase = mediaProperties.getPublicAssetBaseUrl();
            if (configuredBase != null && !configuredBase.isBlank()
                    && sourceUri.startsWith(configuredBase + "/")) {
                relative = sourceUri.substring((configuredBase + "/").length());
            } else {
                try {
                    URI uri = URI.create(sourceUri);
                    String path = uri.getPath();
                    if (path != null && path.startsWith("/media/")) {
                        relative = path.substring("/media/".length());
                    }
                } catch (IllegalArgumentException ignored) {
                    return null;
                }
            }
        }
        if (relative == null || relative.isBlank() || relative.contains("..") || relative.contains("\\")) {
            return null;
        }
        ClassPathResource resource = new ClassPathResource("static/media/" + relative);
        return resource.exists() ? "static/media/" + relative : null;
    }

    private BufferedImage loadFromSafeHttps(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (host == null || host.isBlank() || !isPublicHost(host)) {
                return null;
            }
            HttpRequest req = HttpRequest.newBuilder(uri)
                    .timeout(REMOTE_TIMEOUT)
                    .GET()
                    .build();
            HttpResponse<InputStream> response = httpClient.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return null;
            }
            byte[] bytes = readBounded(response.body(), MAX_REMOTE_ARTWORK_BYTES);
            if (bytes == null || bytes.length == 0) {
                return null;
            }
            return ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException | RuntimeException ex) {
            log.warn("External stamp artwork unavailable, falling back to default template: exception={}",
                    ex.getClass().getSimpleName());
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private static boolean isPublicHost(String host) {
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) {
                return false;
            }
            for (InetAddress addr : addresses) {
                if (addr.isAnyLocalAddress()
                        || addr.isLoopbackAddress()
                        || addr.isLinkLocalAddress()
                        || addr.isSiteLocalAddress()
                        || addr.isMulticastAddress()) {
                    return false;
                }
            }
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private static byte[] readBounded(InputStream in, int maxBytes) throws IOException {
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = stream.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) {
                    return null;
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private BufferedImage loadClasspathImage(String classpathResource) {
        if (classpathResource == null || classpathResource.isBlank()) {
            return null;
        }
        return classpathCache.computeIfAbsent(classpathResource, path -> {
            try (InputStream in = new ClassPathResource(path).getInputStream()) {
                return ImageIO.read(in);
            } catch (IOException ex) {
                log.warn("Failed to load bundled sticker asset: path={} exception={}",
                        path, ex.getClass().getSimpleName());
                return null;
            }
        });
    }
}
