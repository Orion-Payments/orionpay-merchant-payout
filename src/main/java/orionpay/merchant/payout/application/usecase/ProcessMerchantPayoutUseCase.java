package orionpay.merchant.payout.application.usecase;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import orionpay.merchant.payout.application.port.out.*;
import orionpay.merchant.payout.domain.model.PayoutInstruction;
import orionpay.merchant.payout.domain.model.SettlementEntry;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProcessMerchantPayoutUseCase {

    private final LedgerPort ledgerPort;
    private final BankGatewayClient bankGatewayClient;
    private final PayoutInstructionRepositoryPort payoutInstructionRepository;
    private final SettlementRepositoryPort settlementRepository;

    @Transactional
    public PayoutExecutionResult execute(UUID merchantId, List<SettlementEntry> entries) {
        BigDecimal totalAmount = entries.stream()
                .map(SettlementEntry::netAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<UUID> settlementIds = entries.stream().map(SettlementEntry::id).collect(Collectors.toList());

        log.debug("Executando orquestração de payout para o lojista: {} com valor total: {}", merchantId, totalAmount);

        if (payoutInstructionRepository.existsForMerchantToday(merchantId)) {
            log.warn("Payout já processado ou em andamento para o lojista: {} hoje.", merchantId);
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, null, false, null, "PAYOUT_JA_EXISTE_HOJE");
        }

        BigDecimal balance = ledgerPort.getAvailableBalance(merchantId);
        if (balance.compareTo(totalAmount) < 0) {
            log.warn("Saldo insuficiente para o lojista: {}. Necessário: {}, Disponível: {}", merchantId, totalAmount, balance);
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, null, false, null, "SALDO_INSUFICIENTE_CONTABIL");
        }

        UUID payoutInstructionId = UUID.randomUUID();
        LocalDate today = LocalDate.now();
        String externalReference = String.format("payout_%s_%s", today.toString().replace("-", ""), merchantId.toString().substring(0, 8));

        PayoutInstruction instruction = new PayoutInstruction(
                payoutInstructionId,
                merchantId,
                totalAmount,
                today,
                externalReference,
                "PENDING",
                null,
                null,
                LocalDateTime.now(),
                LocalDateTime.now(),
                settlementIds
        );

        try {
            payoutInstructionRepository.create(instruction);
        } catch (Exception e) {
            log.error("Falha ao criar instrução de payout (Provável violação de unicidade) para o lojista: {}", merchantId);
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, null, false, null, "CONFLITO_IDEMPOTENCIA_PAYOUT");
        }

        // Antes de enviar ao banco, marcamos as parcelas como PROCESSING e deduzimos o valor (Hold contábil)
        settlementRepository.updateStatusToPaid(settlementIds, LocalDateTime.now(), payoutInstructionId); // Aqui status vira PAID temporariamente ou mudamos para PROCESSING
        ledgerPort.recordDebit(merchantId, totalAmount, payoutInstructionId, "Início Payout - Ref: " + externalReference);

        payoutInstructionRepository.updateStatus(payoutInstructionId, "WAITING_BANK_CONFIRMATION", null, null);
        
        BankGatewayClient.BankPaymentResult bankResult = bankGatewayClient.sendPayment(instruction);

        if (bankResult.success()) {
            log.info("Pagamento confirmado pelo banco para o lojista: {}. Ref: {}", merchantId, bankResult.bankPayoutId());
            payoutInstructionRepository.updateStatus(payoutInstructionId, "COMPLETED", bankResult.bankPayoutId(), null);
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, payoutInstructionId, true, bankResult.bankPayoutId(), null);

        } else if (bankResult.isTimeout()) {
            log.warn("Timeout ao enviar pagamento para o lojista: {}. Instrução aguardando zeladoria.", merchantId);
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, payoutInstructionId, false, null, "TIMEOUT_AGUARDANDO_ZELADORIA");
        } else {
            // Falha definitiva (Rejeição Bancária): Realizamos o ROLLBACK lógico e contábil imediato
            log.error("Banco rejeitou o pagamento para o lojista: {}. Realizando estorno.", merchantId);
            payoutInstructionRepository.updateStatus(payoutInstructionId, "FAILED", null, bankResult.errorMessage());
            settlementRepository.updateStatusToError(settlementIds, "BANCO_REJEITOU: " + bankResult.errorMessage());
            ledgerPort.recordCredit(merchantId, totalAmount, payoutInstructionId, "Estorno Payout Rejeitado - Ref: " + externalReference);
            
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, payoutInstructionId, false, null, bankResult.errorMessage());
        }
    }
}
