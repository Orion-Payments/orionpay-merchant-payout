package orionpay.merchant.payout.infrastructure.adapter.out.banking;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import orionpay.merchant.payout.application.port.out.BankGatewayClient;

/**
 * SIMULAÇÃO da consulta ao banco: não há integração real ainda.
 *
 * O merchant-service grava o id fim a fim do PIX em accounting.payout.external_reference antes de chamar o banco
 * (FIN-09); a integração real com o PSP deve consultar o pagamento por esse id. Enquanto o PIX do merchant-service
 * também é mock, a simulação responde PAID.
 */
@Slf4j
@Component
public class BankGatewayClientAdapter implements BankGatewayClient {

    @Override
    public BankStatus verifyWithdrawal(String endToEndId) {
        log.info("[Saques presos] Consultando o banco (simulado) pelo id fim a fim {}", endToEndId);
        return BankStatus.PAID;
    }
}
