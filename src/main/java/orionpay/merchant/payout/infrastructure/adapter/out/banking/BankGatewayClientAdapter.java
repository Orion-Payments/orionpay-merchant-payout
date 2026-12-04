package orionpay.merchant.payout.infrastructure.adapter.out.banking;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import orionpay.merchant.payout.application.port.out.BankGatewayClient;

import java.util.UUID;

/**
 * SIMULAÇÃO da consulta ao banco: não há integração real ainda.
 *
 * Para integrar de verdade é preciso o identificador do PIX no banco (end-to-end id / txid). Hoje o
 * merchant-service não grava esse identificador em accounting.payout.external_reference, então a consulta
 * real ainda não tem por onde localizar o pagamento. Até lá, a simulação responde PAID (como o código anterior).
 */
@Slf4j
@Component
public class BankGatewayClientAdapter implements BankGatewayClient {

    @Override
    public BankStatus verifyWithdrawal(UUID payoutId) {
        log.info("[Saques presos] Consultando o banco (simulado) sobre o saque {}", payoutId);
        return BankStatus.PAID;
    }
}
