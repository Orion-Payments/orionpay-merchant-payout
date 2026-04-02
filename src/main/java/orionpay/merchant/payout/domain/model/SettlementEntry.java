package orionpay.merchant.payout.domain.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record SettlementEntry(
    UUID id,
    UUID transactionId,
    UUID merchantId,
    BigDecimal amount,
    BigDecimal netAmount,
    BigDecimal mdrAmount,
    LocalDateTime expectedSettlementDate,
    LocalDateTime paidAt,
    String status,
    LocalDateTime createdAt
) {}
