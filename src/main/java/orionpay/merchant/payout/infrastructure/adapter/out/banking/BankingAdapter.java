package orionpay.merchant.payout.infrastructure.adapter.out.banking;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import orionpay.merchant.payout.application.port.out.PaymentGatewayPort;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class BankingAdapter implements PaymentGatewayPort {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public PaymentResult executePayout(UUID merchantId, BigDecimal amount, UUID payoutCorrelationId) {
        log.info("Executando pagamento bancário para o lojista: {} valor: {} correlationId: {}", merchantId, amount, payoutCorrelationId);

        // Busca chave PIX ou dados bancários em ops.merchant_bank_account
        String pixKey;
        try {
            pixKey = jdbcTemplate.queryForObject(
                "SELECT COALESCE(account_number, account) FROM ops.merchant_bank_account WHERE merchant_id = ?",
                String.class, merchantId);
        } catch (Exception e) {
            log.error("Conta bancária não encontrada para o lojista: {}", merchantId);
            return new PaymentResult(false, null, "CONTA_BANCARIA_NAO_ENCONTRADA");
        }

        // Em um cenário real, verificaríamos aqui se este correlationId ou lojista+data já existem para garantir idempotência bancária
        
        try {
            // Persistência inicial do registro de payout
            jdbcTemplate.update(
                "INSERT INTO accounting.payout (id, amount, created_at, merchant_id, pix_key, status) VALUES (?, ?, ?, ?, ?, ?)",
                payoutCorrelationId, amount, LocalDateTime.now(), merchantId, pixKey, "PENDING"
            );

            // Simulação de chamada à API Bancária
            boolean apiSuccess = simulateBankingApiCall(merchantId, amount, payoutCorrelationId);

            if (apiSuccess) {
                jdbcTemplate.update(
                    "UPDATE accounting.payout SET status = 'COMPLETED', completed_at = ? WHERE id = ?",
                    LocalDateTime.now(), payoutCorrelationId
                );
                return new PaymentResult(true, "BANK-" + UUID.randomUUID(), null);
            } else {
                jdbcTemplate.update(
                    "UPDATE accounting.payout SET status = 'FAILED' WHERE id = ?",
                    payoutCorrelationId
                );
                return new PaymentResult(false, null, "API_BANCARIA_REJEITOU_PAGAMENTO");
            }

        } catch (Exception e) {
            log.error("Erro ao processar pagamento bancário", e);
            return new PaymentResult(false, null, "ERRO_INTERNO_BANCARIO");
        }
    }

    private boolean simulateBankingApiCall(UUID merchantId, BigDecimal amount, UUID correlationId) {
        // Simulação: falha se o valor for exatamente 666 para fins de teste
        return amount.compareTo(new BigDecimal("666")) != 0;
    }
}
