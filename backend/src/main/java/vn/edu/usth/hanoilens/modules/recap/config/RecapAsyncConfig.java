package vn.edu.usth.hanoilens.modules.recap.config;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Dedicated bounded thread pools for asynchronous journey recap / album composition and
 * isolated heavy ZIP/PDF album export rendering, plus scheduled stuck-job recovery (Tasks T39 &amp; T49).
 */
@Configuration
@EnableScheduling
public class RecapAsyncConfig {

    public static final String RECAP_TASK_EXECUTOR = "recapTaskExecutor";
    public static final String ALBUM_EXPORT_TASK_EXECUTOR = "albumExportTaskExecutor";

    @Bean(name = RECAP_TASK_EXECUTOR)
    public Executor recapTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("recap-gen-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(15);
        executor.initialize();
        return executor;
    }

    @Bean(name = ALBUM_EXPORT_TASK_EXECUTOR)
    public Executor albumExportTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("album-exp-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(15);
        executor.initialize();
        return executor;
    }
}
