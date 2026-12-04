package orionpay.merchant.payout.application.port.out;

import java.util.UUID;

/**
 * Consulta ao banco sobre um saque PIX que o merchant-service enviou e não teve resposta (timeout).
 * O payout não envia pagamentos: quem envia é o merchant-service, no momento do saque.
 */
public interface BankGatewayClient {

    BankStatus verifyWithdrawal(UUID payoutId);

    enum BankStatus {
        /** O banco confirma que o PIX foi pago. */
        PAID,
        /** O banco confirma que o PIX não existe ou foi rejeitado: o dinheiro não saiu. */
        NOT_PAID,
        /** O banco ainda não sabe dizer (ou não respondeu): tentar de novo no próximo ciclo. */
        UNKNOWN
    }
}
