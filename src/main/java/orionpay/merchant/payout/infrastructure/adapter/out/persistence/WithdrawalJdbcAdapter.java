package orionpay.merchant.payout.infrastructure.adapter.out.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import orionpay.merchant.payout.application.port.out.WithdrawalRepositoryPort;
import orionpay.merchant.payout.domain.model.StuckWithdrawal;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/** accounting.payout, a tabela de saques do merchant-service. */
@Component
@RequiredArgsConstructor
public class WithdrawalJdbcAdapter implements WithdrawalRepositoryPort {

    private static final String WAITING = "WAITING_BANK_CONFIRMATION";

    private final JdbcTemplate jdbc;

    /**
     * O merchant-service não preenche updated_at (PayoutEntity não tem o campo mapeado): por isso
     * COALESCE com created_at. Sem isso nenhum saque criado por ele seria encontrado.
     */
    @Override
    public List<StuckWithdrawal> findStuck(Duration olderThan, int limit) {
        return jdbc.query("""
                SELECT id, merchant_id, amount, external_reference
                FROM accounting.payout
                WHERE status = ?
                  AND COALESCE(updated_at, created_at) < now() - make_interval(secs => ?)
                ORDER BY created_at
                LIMIT ?""",
                (rs, i) -> new StuckWithdrawal(
                        rs.getObject("id", UUID.class), rs.getObject("merchant_id", UUID.class), rs.getBigDecimal("amount"),
                        rs.getString("external_reference")),
                WAITING, olderThan.toSeconds(), limit);
    }

    @Override
    public boolean markCompleted(UUID payoutId) {
        return jdbc.update("""
                UPDATE accounting.payout SET status = 'COMPLETED', completed_at = now(), updated_at = now()
                WHERE id = ? AND status = ?""", payoutId, WAITING) == 1;
    }

    @Override
    public boolean markFailed(UUID payoutId) {
        return jdbc.update("""
                UPDATE accounting.payout SET status = 'FAILED', updated_at = now()
                WHERE id = ? AND status = ?""", payoutId, WAITING) == 1;
    }
}
