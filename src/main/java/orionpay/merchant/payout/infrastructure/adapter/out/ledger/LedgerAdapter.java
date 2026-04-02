package orionpay.merchant.payout.infrastructure.adapter.out.ledger;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import orionpay.merchant.payout.application.port.out.LedgerPort;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class LedgerAdapter implements LedgerPort {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public BigDecimal getAvailableBalance(UUID merchantId) {
        String sql = "SELECT balance FROM accounting.ledger_account WHERE merchant_id = ?";
        try {
            return jdbcTemplate.queryForObject(sql, BigDecimal.class, merchantId);
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    @Override
    public void recordDebit(UUID merchantId, BigDecimal amount, UUID payoutCorrelationId, String description) {
        // Create Journal Entry
        UUID journalId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO accounting.journal (id, created_at, description, reference_id, reference_type) VALUES (?, ?, ?, ?, ?)",
                journalId, LocalDateTime.now(), description, payoutCorrelationId, "PAYOUT");

        // Find Account ID
        UUID accountId = jdbcTemplate.queryForObject("SELECT account_id FROM accounting.ledger_account WHERE merchant_id = ?", UUID.class, merchantId);

        // Record Ledger Entry (Debit)
        jdbcTemplate.update("INSERT INTO accounting.ledger_entry (id, amount, correlation_id, created_at, description, type, journal_id, account_id, available_at, version) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), amount, payoutCorrelationId, LocalDateTime.now(), description, "DEBIT", journalId, accountId, LocalDateTime.now(), 0);

        // Update Account Balance
        jdbcTemplate.update("UPDATE accounting.ledger_account SET balance = balance - ?, last_update = ?, version = version + 1 WHERE merchant_id = ?",
                amount, LocalDateTime.now(), merchantId);
    }
}
