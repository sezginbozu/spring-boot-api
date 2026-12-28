package com.social.base.control;

import java.time.Instant;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class MessageRetentionBatch {
    @Bean
    Job chatMessageRetentionJob(JobRepository repository, PlatformTransactionManager transactions, MessageRetention retention) {
        var step = new StepBuilder("deleteExpiredChatMessages", repository)
                .tasklet((contribution, context) -> {
                    var cutoff = Instant.parse((String) context.getStepContext().getJobParameters().get("cutoff"));
                    int removed = retention.purgeExpiredMessages(cutoff);
                    return removed < MessageRetention.PAGE_SIZE ? RepeatStatus.FINISHED : RepeatStatus.CONTINUABLE;
                }, transactions)
                .build();
        return new JobBuilder("chatMessageRetention", repository).start(step).build();
    }

    @Bean
    MidnightRetention midnightRetention(JobOperator operator, MessageRetention retention,
                                         @Qualifier("chatMessageRetentionJob") Job job) {
        return new MidnightRetention(operator, retention, job);
    }

    record MidnightRetention(JobOperator operator, MessageRetention retention, Job job) {
        @Scheduled(cron = "${app.chat.retention.cron:0 0 0 * * *}", zone = "${app.chat.retention.zone:Europe/Istanbul}")
        public void run() throws Exception {
            operator.start(job, new JobParametersBuilder().addString("cutoff", retention.cutoff().toString()).toJobParameters());
        }
    }
}
