package orionpay.merchant.payout.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public record PayoutInstruction(
    UUID id,
    UUID merchantId,
    BigDecimal totalAmount,
    LocalDate payoutDate,
    String externalReference,
    String status, // PENDING, PROCESSING, COMPLETED, FAILED
    String bankPayoutId,
    String errorMessage,
    LocalDateTime createdAt,
    LocalDateTime updatedAt
) {}
