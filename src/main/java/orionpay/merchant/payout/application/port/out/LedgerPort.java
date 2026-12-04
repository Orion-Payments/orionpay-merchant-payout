package orionpay.merchant.payout.application.port.out;

import orionpay.merchant.payout.domain.model.StuckWithdrawal;

/** Razão contábil (accounting.ledger_entry / ledger_account). */
public interface LedgerPort {

    /**
     * Devolve ao lojista o valor reservado de um saque que o banco não pagou: lançamento CREDIT com
     * reference_key 'CREDIT:&lt;id do saque&gt;' (a mesma chave do estorno do merchant-service) e saldo + valor,
     * na mesma transação.
     *
     * @return false se o estorno já existia (a chave única do razão impede devolver duas vezes)
     */
    boolean reverseWithdrawal(StuckWithdrawal withdrawal);
}
