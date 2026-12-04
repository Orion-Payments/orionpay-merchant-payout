package orionpay.merchant.payout.domain.model;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Saque do merchant-service preso por timeout do banco (accounting.payout = WAITING_BANK_CONFIRMATION).
 * O saldo já foi reservado pelo merchant-service (DEBIT:&lt;id&gt;) antes de chamar o PIX.
 */
public record StuckWithdrawal(UUID id, UUID merchantId, BigDecimal amount) {
}
