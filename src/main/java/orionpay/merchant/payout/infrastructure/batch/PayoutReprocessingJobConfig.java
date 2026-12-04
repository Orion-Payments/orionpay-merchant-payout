package orionpay.merchant.payout.infrastructure.batch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.item.support.ListItemReader;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import orionpay.merchant.payout.application.port.out.PayoutInstructionRepositoryPort;
import orionpay.merchant.payout.application.usecase.ReconcileStuckPayoutUseCase;
import orionpay.merchant.payout.domain.model.PayoutInstruction;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class PayoutReprocessingJobConfig {

    private final PlatformTransactionManager transactionManager;
    private final PayoutInstructionRepositoryPort repositoryPort;
    private final ReconcileStuckPayoutUseCase reconcileUseCase;

    @Bean
    public Job payoutReprocessingJob(JobRepository jobRepository, Step reprocessingStep) {
        return new JobBuilder("payoutReprocessingJob", jobRepository)
                .start(reprocessingStep)
                .build();
    }

    @Bean
    public Step reprocessingStep(JobRepository jobRepository) {
        return new StepBuilder("reprocessingStep", jobRepository)
                .<PayoutInstruction, PayoutReprocessingResult>chunk(10, transactionManager)
                .reader(stuckPayoutReader())
                .processor(reprocessingProcessor())
                .writer(reprocessingWriter())
                .build();
    }

    @Bean
    public ItemReader<PayoutInstruction> stuckPayoutReader() {
        return new ItemReader<>() {
            private ListItemReader<PayoutInstruction> delegate;

            @Override
            public PayoutInstruction read() {
                if (delegate == null) {
                    delegate = new ListItemReader<>(repositoryPort.findStuckPayouts(5));
                }
                return delegate.read();
            }
        };
    }

    @Bean
    public ItemProcessor<PayoutInstruction, PayoutReprocessingResult> reprocessingProcessor() {
        return instruction -> {
            ReconcileStuckPayoutUseCase.ReconciliationAction action = reconcileUseCase.checkStatus(instruction);
            return new PayoutReprocessingResult(instruction, action);
        };
    }

    @Bean
    public ItemWriter<PayoutReprocessingResult> reprocessingWriter() {
        return results -> {
            for (PayoutReprocessingResult result : results) {
                if (result.action() != ReconcileStuckPayoutUseCase.ReconciliationAction.WAIT) {
                    log.info("[Zelador] Aplicando reconciliação ({}) para payout: {}", result.action(), result.instruction().id());
                    reconcileUseCase.processReconciliation(result.instruction().id(), result.action());
                }
            }
        };
    }

    public record PayoutReprocessingResult(PayoutInstruction instruction, ReconcileStuckPayoutUseCase.ReconciliationAction action) {}
}
