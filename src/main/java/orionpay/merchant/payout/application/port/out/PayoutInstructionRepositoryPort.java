package orionpay.merchant.payout.application.port.out;

import orionpay.merchant.payout.domain.model.PayoutInstruction;
import java.util.UUID;

public interface PayoutInstructionRepositoryPort {
    void create(PayoutInstruction instruction);
    void updateStatus(UUID id, String status, String bankPayoutId, String errorMessage);
    boolean existsForMerchantToday(UUID merchantId);
}
