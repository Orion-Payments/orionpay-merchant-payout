package orionpay.merchant.payout.application.port.out;

import orionpay.merchant.payout.domain.model.SettlementEntry;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface SettlementRepositoryPort {
    List<SettlementEntry> findScheduledUntil(LocalDateTime date);
    void updateStatusToPaid(List<UUID> settlementIds, LocalDateTime paidAt, UUID payoutCorrelationId);
    void updateStatusToError(List<UUID> settlementIds, String errorReason);
}
