package orionpay.merchant.payout.infrastructure.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Único agendamento do payout: resolver os saques do merchant-service presos por timeout do banco.
 * O pagamento a partir da agenda (payoutOrchestratorJob / payoutReprocessingJob) foi removido: quem tira
 * dinheiro do saldo é o saque do merchant-service (ADR 0002 do merchant-service).
 */
@Slf4j
@Configuration
@EnableScheduling
@RequiredArgsConstructor
public class PayoutJobScheduler {

    private final JobLauncher jobLauncher;
    private final Job stuckWithdrawalJob;

    @Scheduled(cron = "${app.payout.cron}")
    @SchedulerLock(name = "stuckWithdrawalJob_lock", lockAtLeastFor = "PT30S", lockAtMostFor = "PT10M")
    public void runStuckWithdrawalJob() throws Exception {
        JobParameters params = new JobParametersBuilder()
                .addLong("time", System.currentTimeMillis())
                .toJobParameters();
        jobLauncher.run(stuckWithdrawalJob, params);
    }
}
