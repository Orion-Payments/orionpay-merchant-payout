package orionpay.merchant.payout.application.port.out;

import orionpay.merchant.payout.domain.model.PayoutInstruction;
import java.util.UUID;

public interface BankGatewayClient {
    BankPaymentResult sendPayment(PayoutInstruction instruction);
    
    // Novo método para verificar status de pagamento pendente
    BankPaymentResult verifyStatus(String externalReference);

    record BankPaymentResult(boolean success, String bankPayoutId, String errorMessage, boolean isTimeout) {}
}
