package orionpay.merchant.payout.infrastructure.adapter.out.ledger;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import orionpay.merchant.payout.application.port.out.LedgerPort;
import orionpay.merchant.payout.domain.model.StuckWithdrawal;

import java.util.UUID;

/**
 * Lançamentos do payout no razão. Roda dentro da transação aberta pelo caso de uso.
 *
 * Convenção do merchant-service: reference_key = '&lt;TIPO&gt;:&lt;correlation_id&gt;', com índice único
 * (ux_ledger_entry_reference_key). O estorno de saque usa 'CREDIT:&lt;id do saque&gt;', a mesma chave que o
 * WithdrawMoneyUseCase.failPayout grava: se um dos dois serviços já devolveu, o outro não devolve de novo.
 * Numa corrida entre os dois, o índice único rejeita o segundo e a transação inteira volta.
 */
@Component
@RequiredArgsConstructor
public class LedgerAdapter implements LedgerPort {

    private final JdbcTemplate jdbc;

    @Override
    public boolean reverseWithdrawal(StuckWithdrawal withdrawal) {
        String referenceKey = "CREDIT:" + withdrawal.id();
        Integer existing = jdbc.queryForObject(
                "SELECT count(*) FROM accounting.ledger_entry WHERE reference_key = ?", Integer.class, referenceKey);
        if (existing != null && existing > 0) {
            return false;
        }

        // ledger_entry.account_id referencia ledger_account.id (não ledger_account.account_id).
        UUID accountId = jdbc.query("SELECT id FROM accounting.ledger_account WHERE merchant_id = ?",
                        (rs, i) -> rs.getObject("id", UUID.class), withdrawal.merchantId())
                .stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("Lojista sem conta contábil: " + withdrawal.merchantId()));

        UUID journalId = UUID.randomUUID();
        String description = "Estorno de Saque (banco não pagou) - Ref: " + withdrawal.id();
        jdbc.update("""
                INSERT INTO accounting.journal (id, created_at, description, reference_id, reference_type)
                VALUES (?, now(), ?, ?, 'PAYOUT')""",
                journalId, description, withdrawal.id());
        jdbc.update("""
                INSERT INTO accounting.ledger_entry
                    (id, amount, correlation_id, created_at, description, type, version, journal_id, account_id, available_at, reference_key, side)
                VALUES (?, ?, ?, now(), ?, 'CREDIT', 0, ?, ?, now(), ?, 'C')""",
                UUID.randomUUID(), withdrawal.amount(), withdrawal.id(), description, journalId, accountId, referenceKey);

        // DB-04 (ADR 0003 do merchant-service): partida dobrada. O saque a pagar deixa de existir: contrapartida D em
        // HOUSE_PAYOUT, no mesmo journal (sem ela a trigger trg_journal_balanced rejeita o journal no COMMIT).
        UUID housePayout = jdbc.queryForObject(
                "SELECT id FROM accounting.ledger_account WHERE account_code = 'HOUSE_PAYOUT'", UUID.class);
        jdbc.update("""
                INSERT INTO accounting.ledger_entry
                    (id, amount, correlation_id, created_at, description, type, version, journal_id, account_id, available_at, reference_key, side)
                VALUES (?, ?, ?, now(), ?, 'CREDIT', 0, ?, ?, now(), ?, 'D')""",
                UUID.randomUUID(), withdrawal.amount(), withdrawal.id(), description, journalId, housePayout, referenceKey + ":HOUSE_PAYOUT");
        jdbc.update("""
                UPDATE accounting.ledger_account
                SET balance = balance + ?, version = version + 1, last_update = now()
                WHERE id = ?""",
                withdrawal.amount(), accountId);
        return true;
    }
}
