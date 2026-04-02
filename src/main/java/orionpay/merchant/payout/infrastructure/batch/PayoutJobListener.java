package orionpay.merchant.payout.infrastructure.batch;

import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobExecutionListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class PayoutJobListener implements JobExecutionListener {

    @Override
    public void beforeJob(JobExecution jobExecution) {
        log.info(">>> Iniciando a execução do Job de Payout: {}", jobExecution.getJobInstance().getJobName());
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        if (jobExecution.getStatus() == BatchStatus.COMPLETED) {
            log.info("<<< Job de Payout FINALIZADO com SUCESSO. ID da Execução: {}", jobExecution.getId());
        } else if (jobExecution.getStatus() == BatchStatus.FAILED) {
            log.error("<<< Job de Payout FINALIZADO com ERRO. Verifique os logs para detalhes.");
        }
    }
}
