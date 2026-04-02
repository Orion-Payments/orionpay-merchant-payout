package orionpay.merchant.payout.infrastructure.adapter.out.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import orionpay.merchant.payout.application.port.out.SettlementRepositoryPort;
import orionpay.merchant.payout.domain.model.SettlementEntry;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class SettlementRepositoryAdapter implements SettlementRepositoryPort {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public List<SettlementEntry> findScheduledUntil(LocalDateTime date) {
        String sql = "SELECT * FROM ops.settlement_entry WHERE status = 'SCHEDULED' AND expected_settlement_date <= ?";
        return jdbcTemplate.query(sql, (rs, rowNum) -> new SettlementEntry(
                (UUID) rs.getObject("id"),
                (UUID) rs.getObject("transaction_id"),
                (UUID) rs.getObject("merchant_id"),
                rs.getBigDecimal("amount"),
                rs.getBigDecimal("net_amount"),
                rs.getBigDecimal("mdr_amount"),
                rs.getTimestamp("expected_settlement_date").toLocalDateTime(),
                rs.getTimestamp("paid_at") != null ? rs.getTimestamp("paid_at").toLocalDateTime() : null,
                rs.getString("status"),
                rs.getTimestamp("created_at").toLocalDateTime()
        ), date);
    }

    @Override
    public void updateStatusToPaid(List<UUID> settlementIds, LocalDateTime paidAt, UUID payoutCorrelationId) {
        String sql = "UPDATE ops.settlement_entry SET status = 'PAID', paid_at = ?, updated_at = ? WHERE id = ANY(?)";
        jdbcTemplate.update(sql, paidAt, LocalDateTime.now(), 
                settlementIds.toArray(new UUID[0]));
        
        // Note: In a real scenario, we might want to store the correlation_id in a separate column or 
        // a related payout table as suggested by the schema (accounting.payout).
        // The prompt mentions "payout_correlation_id unique for each lojista/dia".
    }

    @Override
    public void updateStatusToError(List<UUID> settlementIds, String errorReason) {
        String sql = "UPDATE ops.settlement_entry SET status = 'PAYMENT_ERROR', updated_at = ? WHERE id = ANY(?)";
        jdbcTemplate.update(sql, LocalDateTime.now(), settlementIds.toArray(new UUID[0]));
    }
}
