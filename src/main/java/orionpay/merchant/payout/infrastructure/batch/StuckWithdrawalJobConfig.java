package orionpay.merchant.payout.infrastructure.batch;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import orionpay.merchant.payout.application.usecase.ResolveStuckWithdrawalsUseCase;

/**
 * Job em Spring Batch só para deixar cada execução registrada em batch_job_execution (o dashboard e a
 * operação acompanham por ali). O trabalho é do ResolveStuckWithdrawalsUseCase, que abre uma transação por saque.
 */
@Configuration
public class StuckWithdrawalJobConfig {

    /**
     * REQUIRES_NEW: o tasklet já roda dentro de uma transação do Spring Batch. Sem isso a transação "por saque"
     * entraria na do tasklet e a falha de um saque desfaria os outros do mesmo ciclo.
     */
    @Bean
    public TransactionTemplate transactionTemplate(PlatformTransactionManager transactionManager) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    @Bean
    public Job stuckWithdrawalJob(JobRepository jobRepository, Step resolveStuckWithdrawalsStep, PayoutJobListener listener) {
        return new JobBuilder("stuckWithdrawalJob", jobRepository)
                .listener(listener)
                .start(resolveStuckWithdrawalsStep)
                .build();
    }

    @Bean
    public Step resolveStuckWithdrawalsStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                                            ResolveStuckWithdrawalsUseCase useCase) {
        return new StepBuilder("resolveStuckWithdrawalsStep", jobRepository)
                .tasklet((contribution, chunkContext) -> {
                    ResolveStuckWithdrawalsUseCase.Summary s = useCase.run();
                    contribution.incrementWriteCount(s.completed() + s.reversed());
                    return RepeatStatus.FINISHED;
                }, transactionManager)
                .build();
    }
}
