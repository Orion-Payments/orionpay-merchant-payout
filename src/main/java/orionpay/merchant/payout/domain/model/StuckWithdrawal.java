package orionpay.merchant.payout.domain.model;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Saque do merchant-service preso por timeout do banco (accounting.payout = WAITING_BANK_CONFIRMATION).
 * O saldo já foi reservado pelo merchant-service (DEBIT:&lt;id&gt;) antes de chamar o PIX.
 *
 * @param endToEndId id fim a fim do PIX (accounting.payout.external_reference, FIN-09); nulo em saques anteriores
 */
public record StuckWithdrawal(UUID id, UUID merchantId, BigDecimal amount, String endToEndId) {
}
