package team.startup.gwangsan.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
@EnableScheduling
public class SchedulerConfig {

    public static final String CHAT_PUSH_OUTBOX_RELAY_SCHEDULER = "chatPushOutboxRelayTaskScheduler";

    @Primary
    @Bean(name = "taskScheduler")
    public TaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("scheduling-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(20);
        scheduler.initialize();
        return scheduler;
    }

    /**
     * 채팅 푸시 아웃박스 릴레이 전용 스케줄러.
     * 외부 Expo 호출 지연이 ChatStreamConsumerWorker 등 다른 @Scheduled 작업을 막지 않도록 스레드를 분리한다.
     */
    @Bean(name = CHAT_PUSH_OUTBOX_RELAY_SCHEDULER)
    public TaskScheduler chatPushOutboxRelayTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("chat-push-relay-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(20);
        scheduler.initialize();
        return scheduler;
    }
}
