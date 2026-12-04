package orionpay.merchant.payout.application.usecase;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import orionpay.merchant.payout.application.port.out.*;
import orionpay.merchant.payout.domain.model.PayoutInstruction;

import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReconcileStuckPayoutUseCase {

    private final BankGatewayClient bankGatewayClient;
    private final PayoutInstructionRepositoryPort payoutInstructionRepository;
    private final SettlementRepositoryPort settlementRepository;
    private final LedgerPort ledgerPort;

    public enum ReconciliationAction { CONFIRM, ROLLBACK, WAIT }

    public ReconciliationAction checkStatus(PayoutInstruction instruction) {
        log.info("[Zelador] Verificando status bancário para payout: {} (Ref: {})", instruction.id(), instruction.externalReference());
        
        BankGatewayClient.BankPaymentResult bankResult = bankGatewayClient.verifyStatus(instruction.externalReference());

        if (bankResult.success()) {
            return ReconciliationAction.CONFIRM;
        } else if (!bankResult.isTimeout()) {
            return ReconciliationAction.ROLLBACK;
        }

        return ReconciliationAction.WAIT;
    }

    @Transactional
    public void processReconciliation(UUID payoutId, ReconciliationAction action) {
        PayoutInstruction instruction = payoutInstructionRepository.findById(payoutId)
                .orElseThrow(() -> new RuntimeException("Instrução de payout não encontrada: " + payoutId));

        if (action == ReconciliationAction.CONFIRM) {
            confirmPayout(instruction);
        } else if (action == ReconciliationAction.ROLLBACK) {
            rollbackPayout(instruction);
        }
    }

    private void confirmPayout(PayoutInstruction instruction) {
        log.info("[Zelador] Finalizando Payout SUCCESS: {} do lojista {}", instruction.id(), instruction.merchantId());
        
        // Payout já está marcado como PAID no settlement_entry e debitado no Ledger (Hold)
        // Apenas mudamos o status final da instrução
        payoutInstructionRepository.updateStatus(instruction.id(), "COMPLETED", "RECONCILED-BANK-ID", null);
    }

    private void rollbackPayout(PayoutInstruction instruction) {
        log.warn("[Zelador] Executando ROLLBACK do Payout: {} do lojista {}", instruction.id(), instruction.merchantId());
        
        payoutInstructionRepository.updateStatus(instruction.id(), "FAILED", null, "REJEITADO_NA_CONCILIACAO_ZELADORIA");
        
        // Devolve parcelas para o estado de erro para correção manual
        settlementRepository.updateStatusToError(instruction.settlementEntryIds(), "CONCILIACAO_ZELADORIA_FALHOU_ESTORNO");
        
        // Estorno contábil (Devolve saldo ao lojista)
        ledgerPort.recordCredit(instruction.merchantId(), instruction.totalAmount(), instruction.id(), "Estorno Zeladoria - Ref: " + instruction.externalReference());
        
        log.info("[Zelador] Saldo de R$ {} estornado com sucesso para o lojista {}", instruction.totalAmount(), instruction.merchantId());
    }
}
