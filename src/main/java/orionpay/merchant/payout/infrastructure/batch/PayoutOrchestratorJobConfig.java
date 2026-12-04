package orionpay.merchant.payout.infrastructure.batch;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemWriter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import orionpay.merchant.payout.application.port.out.LedgerPort;
import orionpay.merchant.payout.application.port.out.SettlementRepositoryPort;
import orionpay.merchant.payout.application.usecase.PayoutExecutionResult;
import orionpay.merchant.payout.application.usecase.ProcessMerchantPayoutUseCase;
import orionpay.merchant.payout.domain.model.SettlementEntry;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class PayoutOrchestratorJobConfig {

    private final PlatformTransactionManager transactionManager;
    private final DataSource dataSource;
    private final ProcessMerchantPayoutUseCase processMerchantPayoutUseCase;
    private final SettlementRepositoryPort settlementRepositoryPort;
    private final LedgerPort ledgerPort;
    private final PayoutJobListener payoutJobListener;

    @Bean
    public Job payoutJob(JobRepository jobRepository, Step payoutStep) {
        return new JobBuilder("payoutOrchestratorJob", jobRepository)
                .listener(payoutJobListener)
                .start(payoutStep)
                .build();
    }

    @Bean
    public Step payoutStep(JobRepository jobRepository) {
        return new StepBuilder("payoutStep", jobRepository)
                .<List<SettlementEntry>, PayoutExecutionResult>chunk(1, transactionManager)
                .reader(merchantSettlementReader())
                .processor(payoutProcessor())
                .writer(payoutWriter())
                .build();
    }

    @Bean
    public MerchantSettlementReader merchantSettlementReader() {
        return new MerchantSettlementReader(dataSource);
    }

    @Bean
    public ItemProcessor<List<SettlementEntry>, PayoutExecutionResult> payoutProcessor() {
        return entries -> {
            if (entries == null || entries.isEmpty()) return null;
            UUID merchantId = entries.get(0).merchantId();
            return processMerchantPayoutUseCase.execute(merchantId, entries);
        };
    }

    @Bean
    public ItemWriter<PayoutExecutionResult> payoutWriter() {
        return results -> {
            for (PayoutExecutionResult result : results) {
                if (result.success()) {
                    log.info("Persistindo payout bem-sucedido para o lojista: {}. CorrelationId: {}", result.merchantId(), result.correlationId());
                    LocalDateTime now = LocalDateTime.now();
                    settlementRepositoryPort.updateStatusToPaid(result.settlementIds(), now, result.correlationId());
                    ledgerPort.recordDebit(result.merchantId(), result.totalAmount(), result.correlationId(), "Payout Lojista - " + now);
                } else if (!List.of("PAYOUT_JA_EXISTE_HOJE", "CONFLITO_IDEMPOTENCIA_PAYOUT").contains(result.errorMessage())) {
                    log.warn("Persistindo falha no payout para o lojista: {}. Motivo: {}", result.merchantId(), result.errorMessage());
                    settlementRepositoryPort.updateStatusToError(result.settlementIds(), result.errorMessage());
                }
            }
        };
    }
}
