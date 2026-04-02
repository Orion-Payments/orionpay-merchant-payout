package orionpay.merchant.payout.application.usecase;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record PayoutExecutionResult(
    UUID merchantId,
    List<UUID> settlementIds,
    BigDecimal totalAmount,
    UUID correlationId,
    boolean success,
    String bankReference,
    String errorMessage
) {}
