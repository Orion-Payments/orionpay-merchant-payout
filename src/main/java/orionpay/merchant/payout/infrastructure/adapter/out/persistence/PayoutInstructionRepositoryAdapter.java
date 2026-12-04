package orionpay.merchant.payout.infrastructure.adapter.out.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import orionpay.merchant.payout.application.port.out.PayoutInstructionRepositoryPort;
import orionpay.merchant.payout.domain.model.PayoutInstruction;

import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Repository
@RequiredArgsConstructor
public class PayoutInstructionRepositoryAdapter implements PayoutInstructionRepositoryPort {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void create(PayoutInstruction instruction) {
        String sql = "INSERT INTO ops.payout_instruction (id, merchant_id, total_amount, payout_date, external_reference, status, created_at, updated_at, settlement_entry_ids) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        
        UUID[] ids = instruction.settlementEntryIds().toArray(new UUID[0]);
        
        jdbcTemplate.update(sql,
                instruction.id(),
                instruction.merchantId(),
                instruction.totalAmount(),
                Date.valueOf(instruction.payoutDate()),
                instruction.externalReference(),
                instruction.status(),
                instruction.createdAt(),
                instruction.updatedAt(),
                jdbcTemplate.getDataSource() != null ? createSqlArray(ids) : null // Helper para converter List em SQL Array
        );
    }

    @Override
    public void updateStatus(UUID id, String status, String bankPayoutId, String errorMessage) {
        String sql = "UPDATE ops.payout_instruction SET status = ?, bank_payout_id = ?, error_message = ?, updated_at = ? WHERE id = ?";
        jdbcTemplate.update(sql, status, bankPayoutId, errorMessage, LocalDateTime.now(), id);
    }

    @Override
    public boolean existsForMerchantToday(UUID merchantId) {
        String sql = "SELECT COUNT(1) FROM ops.payout_instruction WHERE merchant_id = ? AND payout_date = ?";
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, merchantId, Date.valueOf(LocalDate.now()));
        return count != null && count > 0;
    }

    @Override
    public List<PayoutInstruction> findStuckPayouts(int minutesThreshold) {
        String sql = "SELECT * FROM ops.payout_instruction WHERE status = 'WAITING_BANK_CONFIRMATION' AND updated_at < ?";
        LocalDateTime threshold = LocalDateTime.now().minusMinutes(minutesThreshold);
        return jdbcTemplate.query(sql, this::mapRow, threshold);
    }

    @Override
    public Optional<PayoutInstruction> findById(UUID id) {
        String sql = "SELECT * FROM ops.payout_instruction WHERE id = ?";
        List<PayoutInstruction> results = jdbcTemplate.query(sql, this::mapRow, id);
        return results.stream().findFirst();
    }

    private PayoutInstruction mapRow(ResultSet rs, int rowNum) throws SQLException {
        Array sqlArray = rs.getArray("settlement_entry_ids");
        List<UUID> settlementIds = new ArrayList<>();
        if (sqlArray != null) {
            UUID[] uuids = (UUID[]) sqlArray.getArray();
            settlementIds = Arrays.asList(uuids);
        }

        return new PayoutInstruction(
                (UUID) rs.getObject("id"),
                (UUID) rs.getObject("merchant_id"),
                rs.getBigDecimal("total_amount"),
                rs.getDate("payout_date").toLocalDate(),
                rs.getString("external_reference"),
                rs.getString("status"),
                rs.getString("bank_payout_id"),
                rs.getString("error_message"),
                rs.getTimestamp("created_at").toLocalDateTime(),
                rs.getTimestamp("updated_at").toLocalDateTime(),
                settlementIds
        );
    }

    private Array createSqlArray(UUID[] uuids) {
        try {
            return Objects.requireNonNull(jdbcTemplate.getDataSource()).getConnection().createArrayOf("UUID", uuids);
        } catch (SQLException e) {
            throw new RuntimeException("Erro ao criar SQL Array para UUIDs", e);
        }
    }
}
