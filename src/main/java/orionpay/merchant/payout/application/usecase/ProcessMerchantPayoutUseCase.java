package orionpay.merchant.payout.application.usecase;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import orionpay.merchant.payout.application.port.out.LedgerPort;
import orionpay.merchant.payout.application.port.out.PaymentGatewayPort;
import orionpay.merchant.payout.domain.model.SettlementEntry;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProcessMerchantPayoutUseCase {

    private final LedgerPort ledgerPort;
    private final PaymentGatewayPort paymentGatewayPort;

    public PayoutExecutionResult execute(UUID merchantId, List<SettlementEntry> entries) {
        BigDecimal totalAmount = entries.stream()
                .map(SettlementEntry::netAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<UUID> settlementIds = entries.stream().map(SettlementEntry::id).collect(Collectors.toList());

        log.debug("Executando lógica de payout para o lojista: {} com valor total: {}", merchantId, totalAmount);

        // Validação de saldo disponível no Ledger
        BigDecimal balance = ledgerPort.getAvailableBalance(merchantId);
        if (balance.compareTo(totalAmount) < 0) {
            log.warn("Saldo insuficiente para o lojista: {}. Necessário: {}, Disponível: {}", merchantId, totalAmount, balance);
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, null, false, null, "SALDO_INSUFICIENTE_LEDGER");
        }

        UUID payoutCorrelationId = UUID.randomUUID();
        
        // Chamada ao Gateway de Pagamento (PIX/TED)
        PaymentGatewayPort.PaymentResult result = paymentGatewayPort.executePayout(merchantId, totalAmount, payoutCorrelationId);

        return new PayoutExecutionResult(
                merchantId,
                settlementIds,
                totalAmount,
                payoutCorrelationId,
                result.success(),
                result.transactionReference(),
                result.errorMessage()
        );
    }
}
