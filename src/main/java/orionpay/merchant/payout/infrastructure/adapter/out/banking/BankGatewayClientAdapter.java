package orionpay.merchant.payout.infrastructure.adapter.out.banking;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import orionpay.merchant.payout.application.port.out.BankGatewayClient;
import orionpay.merchant.payout.domain.model.PayoutInstruction;

import java.math.BigDecimal;
import java.util.UUID;

@Slf4j
@Component
public class BankGatewayClientAdapter implements BankGatewayClient {

    @Override
    public BankPaymentResult sendPayment(PayoutInstruction instruction) {
        log.info("Enviando requisição de pagamento para o Banco. Referência: {}, Valor: {}", 
                 instruction.externalReference(), instruction.totalAmount());

        try {
            Thread.sleep(500); 

            if (instruction.totalAmount().remainder(BigDecimal.ONE).equals(new BigDecimal("0.99"))) {
                log.warn("Detectado comportamento de simulação de timeout para a referência: {}", instruction.externalReference());
                return new BankPaymentResult(false, null, "TIMEOUT_NETWORK_SIMULATION", true);
            }

            if (instruction.totalAmount().compareTo(new BigDecimal("1000.00")) == 0) {
                log.error("Banco rejeitou o pagamento para a referência: {}. Motivo: CONTA_INVALIDA", instruction.externalReference());
                return new BankPaymentResult(false, null, "CONTA_BANCARIA_INVALIDA", false);
            }

            String bankId = "BANK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            log.info("Pagamento aceito pelo banco. ID Bancário: {}", bankId);
            
            return new BankPaymentResult(true, bankId, null, false);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new BankPaymentResult(false, null, "ERRO_INTERNO_SISTEMA", false);
        } catch (Exception e) {
            log.error("Erro inesperado ao chamar o Gateway Bancário", e);
            return new BankPaymentResult(false, null, "FALHA_CONEXAO_GATEWAY", false);
        }
    }

    @Override
    public BankPaymentResult verifyStatus(String externalReference) {
        log.info("[Zelador] Consultando status no banco para referência: {}", externalReference);
        
        // Simulação: Se a referência contiver "TIMEOUT", assume que o pagamento NUNCA existiu no banco (ROLLBACK)
        // Caso contrário, assume que foi pago com SUCESSO.
        if (externalReference.contains("TIMEOUT")) {
            return new BankPaymentResult(false, null, "NOT_FOUND_IN_BANK", false);
        }
        
        return new BankPaymentResult(true, "BANK-RECONCILED-" + UUID.randomUUID().toString().substring(0, 4), null, false);
    }
}
