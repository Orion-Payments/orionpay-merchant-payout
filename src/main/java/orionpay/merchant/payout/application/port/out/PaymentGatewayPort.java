package orionpay.merchant.payout.application.port.out;

import java.math.BigDecimal;
import java.util.UUID;

public interface PaymentGatewayPort {
    PaymentResult executePayout(UUID merchantId, BigDecimal amount, UUID payoutCorrelationId);

    record PaymentResult(boolean success, String transactionReference, String errorMessage) {}
}
