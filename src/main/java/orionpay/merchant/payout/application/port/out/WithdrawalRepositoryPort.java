package orionpay.merchant.payout.application.port.out;

import orionpay.merchant.payout.domain.model.StuckWithdrawal;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/** Saques do merchant-service (accounting.payout). */
public interface WithdrawalRepositoryPort {

    /** Saques em WAITING_BANK_CONFIRMATION parados há mais de {@code olderThan}. */
    List<StuckWithdrawal> findStuck(Duration olderThan, int limit);

    /** WAITING_BANK_CONFIRMATION -> COMPLETED. Devolve false se o saque já não estava mais esperando. */
    boolean markCompleted(UUID payoutId);

    /** WAITING_BANK_CONFIRMATION -> FAILED. Devolve false se o saque já não estava mais esperando. */
    boolean markFailed(UUID payoutId);
}
