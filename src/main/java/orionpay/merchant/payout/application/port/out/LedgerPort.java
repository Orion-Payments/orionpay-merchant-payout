package orionpay.merchant.payout.application.port.out;

import java.math.BigDecimal;
import java.util.UUID;

public interface LedgerPort {
    BigDecimal getAvailableBalance(UUID merchantId);
    void recordDebit(UUID merchantId, BigDecimal amount, UUID payoutCorrelationId, String description);
    void recordCredit(UUID merchantId, BigDecimal amount, UUID payoutCorrelationId, String description);
}
