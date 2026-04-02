package orionpay.merchant.payout.infrastructure.adapter.out.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import orionpay.merchant.payout.application.port.out.PayoutInstructionRepositoryPort;
import orionpay.merchant.payout.domain.model.PayoutInstruction;

import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class PayoutInstructionRepositoryAdapter implements PayoutInstructionRepositoryPort {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void create(PayoutInstruction instruction) {
        String sql = "INSERT INTO ops.payout_instruction (id, merchant_id, total_amount, payout_date, external_reference, status, created_at, updated_at) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        
        jdbcTemplate.update(sql,
                instruction.id(),
                instruction.merchantId(),
                instruction.totalAmount(),
                Date.valueOf(instruction.payoutDate()),
                instruction.externalReference(),
                instruction.status(),
                instruction.createdAt(),
                instruction.updatedAt()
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
}
