package com.social.base.control;

import com.social.base.boundry.repo.ChatConnectionRepository;
import com.social.base.entity.ChatConnection.Status;
import java.time.Instant;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
public class ChatScopeBatch {
    @Bean
    Job closeExpiredChatConnections(JobRepository jobs, PlatformTransactionManager transactionManager,
                                    ChatConnectionRepository connections) {
        var closeExpired = new StepBuilder("closeExpiredChatConnectionsStep", jobs)
                .tasklet((contribution, context) -> {
                    int closed = connections.closeExpiredWarnings(Status.ACCEPTED, Status.BLOCKED, Instant.now());
                    contribution.incrementWriteCount(closed);
                    return RepeatStatus.FINISHED;
                }, transactionManager)
                .build();
        return new JobBuilder("closeExpiredChatConnections", jobs).start(closeExpired).build();
    }

    @Bean
    ChatScopeSchedule chatScopeSchedule(JobOperator operator, Job closeExpiredChatConnections) {
        return new ChatScopeSchedule(operator, closeExpiredChatConnections);
    }

    record ChatScopeSchedule(JobOperator operator, Job job) {
        @Scheduled(fixedDelay = 60_000, initialDelay = 10_000)
        public void closeExpiredConnections() throws Exception {
            operator.start(job, new JobParametersBuilder()
                    .addString("runAt", Instant.now().toString())
                    .toJobParameters());
        }
    }
}
