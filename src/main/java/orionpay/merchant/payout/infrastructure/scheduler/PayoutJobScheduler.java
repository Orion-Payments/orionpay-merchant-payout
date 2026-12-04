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

@Slf4j
@Configuration
@EnableScheduling
@RequiredArgsConstructor
public class PayoutJobScheduler {

    private final JobLauncher jobLauncher;
    private final Job payoutJob;
    private final Job payoutReprocessingJob;

    @Scheduled(cron = "${app.payout.cron}")
    @SchedulerLock(name = "payoutOrchestratorJob_lock", lockAtLeastFor = "PT1M", lockAtMostFor = "PT10M")
    public void runPayoutJob() throws Exception {
        log.info("### Agendador disparado: Tentando iniciar o processo de Payout...");
        runJob(payoutJob);
    }

    @Scheduled(cron = "0 0/10 * * * ?") // Roda a cada 10 minutos
    @SchedulerLock(name = "payoutReprocessingJob_lock", lockAtLeastFor = "PT1M", lockAtMostFor = "PT10M")
    public void runReprocessingJob() throws Exception {
        log.info("### Agendador disparado: Iniciando 'Zelador' de Payouts presos...");
        runJob(payoutReprocessingJob);
    }

    private void runJob(Job job) throws Exception {
        JobParameters params = new JobParametersBuilder()
                .addLong("time", System.currentTimeMillis())
                .toJobParameters();
        jobLauncher.run(job, params);
    }
}
