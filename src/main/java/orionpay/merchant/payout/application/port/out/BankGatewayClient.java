package orionpay.merchant.payout.application.port.out;

/**
 * Consulta ao banco sobre um saque PIX que o merchant-service enviou e não teve resposta (timeout).
 * O payout não envia pagamentos: quem envia é o merchant-service, no momento do saque.
 */
public interface BankGatewayClient {

    /** @param endToEndId id fim a fim do PIX que o merchant-service enviou ao banco (FIN-09) */
    BankStatus verifyWithdrawal(String endToEndId);

    enum BankStatus {
        /** O banco confirma que o PIX foi pago. */
        PAID,
        /** O banco confirma que o PIX não existe ou foi rejeitado: o dinheiro não saiu. */
        NOT_PAID,
        /** O banco ainda não sabe dizer (ou não respondeu): tentar de novo no próximo ciclo. */
        UNKNOWN
    }
}
