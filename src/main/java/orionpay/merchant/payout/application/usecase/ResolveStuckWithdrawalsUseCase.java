package orionpay.merchant.payout.application.usecase;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import orionpay.merchant.payout.application.port.out.BankGatewayClient;
import orionpay.merchant.payout.application.port.out.BankGatewayClient.BankStatus;
import orionpay.merchant.payout.application.port.out.LedgerPort;
import orionpay.merchant.payout.application.port.out.WithdrawalRepositoryPort;
import orionpay.merchant.payout.domain.model.StuckWithdrawal;

import java.time.Duration;

/**
 * Resolve os saques do merchant-service presos por timeout do banco (WAITING_BANK_CONFIRMATION).
 * O payout é o dono único dessa resolução (decisão de 04/12/2026; ver ADR 0002 do merchant-service).
 *
 * O merchant-service já reservou o saldo (DEBIT) antes de chamar o PIX. Então:
 * - banco pagou      -> COMPLETED, sem novo lançamento (debitar de novo tiraria o valor duas vezes);
 * - banco não pagou  -> FAILED e devolve o valor (CREDIT:&lt;id&gt;), uma única vez;
 * - banco não sabe   -> continua esperando; tenta de novo no próximo ciclo;
 * - sem id do PIX    -> saque anterior ao FIN-09: não há como perguntar ao banco; fica esperando e é alertado
 *                       no log para resolução manual.
 *
 * A consulta ao banco fica fora da transação; status e lançamentos de cada saque andam juntos numa transação própria.
 */
@Slf4j
@Service
public class ResolveStuckWithdrawalsUseCase {

    /** Janela em que o próprio merchant-service ainda pode concluir o saque. */
    public static final Duration STUCK_AFTER = Duration.ofMinutes(5);
    static final int BATCH_SIZE = 100;

    private final BankGatewayClient bank;
    private final WithdrawalRepositoryPort withdrawals;
    private final LedgerPort ledger;
    private final TransactionTemplate tx;

    public ResolveStuckWithdrawalsUseCase(BankGatewayClient bank, WithdrawalRepositoryPort withdrawals,
                                          LedgerPort ledger, TransactionTemplate tx) {
        this.bank = bank;
        this.withdrawals = withdrawals;
        this.ledger = ledger;
        this.tx = tx;
    }

    public Summary run() {
        int completed = 0, reversed = 0, waiting = 0, errors = 0, withoutEndToEndId = 0;
        for (StuckWithdrawal w : withdrawals.findStuck(STUCK_AFTER, BATCH_SIZE)) {
            if (w.endToEndId() == null || w.endToEndId().isBlank()) {
                withoutEndToEndId++;
                log.warn("Saque {} preso sem id fim a fim do PIX (anterior ao FIN-09): resolver manualmente com o banco.", w.id());
                continue;
            }
            try {
                BankStatus status = bank.verifyWithdrawal(w.endToEndId());
                switch (status) {
                    case PAID -> {
                        if (Boolean.TRUE.equals(tx.execute(s -> withdrawals.markCompleted(w.id())))) completed++;
                    }
                    case NOT_PAID -> {
                        if (Boolean.TRUE.equals(tx.execute(s -> fail(w)))) reversed++;
                    }
                    case UNKNOWN -> waiting++;
                }
            } catch (RuntimeException e) {
                errors++;
                log.error("Saque {} não resolvido neste ciclo: {}", w.id(), e.getMessage());
            }
        }
        Summary summary = new Summary(completed, reversed, waiting, errors, withoutEndToEndId);
        if (summary.total() > 0) {
            log.info("Saques presos: {}", summary);
        }
        return summary;
    }

    private boolean fail(StuckWithdrawal w) {
        if (!withdrawals.markFailed(w.id())) {
            return false; // já resolvido por outro caminho
        }
        boolean credited = ledger.reverseWithdrawal(w);
        if (!credited) {
            log.warn("Saque {} já tinha estorno (CREDIT:{}): marcado FAILED sem devolver de novo.", w.id(), w.id());
        }
        return true;
    }

    public record Summary(int completed, int reversed, int stillWaiting, int errors, int withoutEndToEndId) {
        public int total() {
            return completed + reversed + stillWaiting + errors + withoutEndToEndId;
        }
    }
}
