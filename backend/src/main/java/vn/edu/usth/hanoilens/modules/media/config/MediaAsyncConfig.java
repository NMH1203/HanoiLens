package vn.edu.usth.hanoilens.modules.media.config;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Configures a bounded asynchronous worker pool for CPU/memory-intensive media processing
 * (orientation normalization, resizing, EXIF stripping, and derived asset upload in Task T24).
 *
 * <p>Operational note: {@link ThreadPoolExecutor.CallerRunsPolicy} applies backpressure on the
 * publishing thread when the queue (50) saturates rather than dropping events; post-MVP scale-out
 * can complement this with a durable event outbox or scheduled stuck-job recovery on
 * {@code idx_photos_processing_status} for abrupt JVM restarts.
 */
@Configuration
@EnableAsync
public class MediaAsyncConfig {

    public static final String MEDIA_TASK_EXECUTOR = "mediaTaskExecutor";

    @Bean(name = MEDIA_TASK_EXECUTOR)
    public Executor mediaTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("media-proc-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(15);
        executor.initialize();
        return executor;
    }
}
