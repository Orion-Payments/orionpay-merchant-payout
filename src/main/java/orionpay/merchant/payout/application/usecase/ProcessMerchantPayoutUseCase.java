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

        // 1. Garantia de Idempotência: Verifica se já existe um payout hoje para este lojista
        if (payoutInstructionRepository.existsForMerchantToday(merchantId)) {
            log.warn("Payout já processado ou em andamento para o lojista: {} hoje.", merchantId);
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, null, false, null, "PAYOUT_JA_EXISTE_HOJE");
        }

        // 2. Validação Contábil (Ledger)
        BigDecimal balance = ledgerPort.getAvailableBalance(merchantId);
        if (balance.compareTo(totalAmount) < 0) {
            log.warn("Saldo insuficiente para o lojista: {}. Necessário: {}, Disponível: {}", merchantId, totalAmount, balance);
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, null, false, null, "SALDO_INSUFICIENTE_CONTABIL");
        }

        // 3. Criação da Instrução de Payout (Trava de Idempotência)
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
                LocalDateTime.now()
        );

        try {
            payoutInstructionRepository.create(instruction);
        } catch (Exception e) {
            log.error("Falha ao criar instrução de payout (Provável violação de unicidade) para o lojista: {}", merchantId);
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, null, false, null, "CONFLITO_IDEMPOTENCIA_PAYOUT");
        }

        // 4. Integração com Gateway Externo (Remessa Bancária)
        payoutInstructionRepository.updateStatus(payoutInstructionId, "PROCESSING", null, null);
        BankGatewayClient.BankPaymentResult bankResult = bankGatewayClient.sendPayment(instruction);

        if (bankResult.success()) {
            // Sucesso confirmado pelo banco
            log.info("Pagamento confirmado pelo banco para o lojista: {}. Ref: {}", merchantId, bankResult.bankPayoutId());
            payoutInstructionRepository.updateStatus(payoutInstructionId, "COMPLETED", bankResult.bankPayoutId(), null);
            
            // Fechamento Contábil e Atualização das Parcelas (Audit Trail)
            settlementRepository.updateStatusToPaid(settlementIds, LocalDateTime.now(), payoutInstructionId);
            ledgerPort.recordDebit(merchantId, totalAmount, payoutInstructionId, "Fechamento Payout Consolidado - Ref: " + externalReference);

            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, payoutInstructionId, true, bankResult.bankPayoutId(), null);

        } else if (bankResult.isTimeout()) {
            // Caso de Timeout: Nunca assumir sucesso ou erro sem confirmação. Manter em PROCESSING para conciliação posterior.
            log.warn("Timeout ao enviar pagamento para o lojista: {}. Instrução mantida em PROCESSING para auditoria.", merchantId);
            payoutInstructionRepository.updateStatus(payoutInstructionId, "PROCESSING", null, "TIMEOUT_BANCARIO");
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, payoutInstructionId, false, null, "TIMEOUT_AGUARDANDO_CONCILIACAO");
        } else {
            // Falha rejeitada pelo banco (ex: dados bancários inválidos)
            log.error("Banco rejeitou o pagamento para o lojista: {}. Motivo: {}", merchantId, bankResult.errorMessage());
            payoutInstructionRepository.updateStatus(payoutInstructionId, "FAILED", null, bankResult.errorMessage());
            settlementRepository.updateStatusToError(settlementIds, "BANCO_REJEITOU: " + bankResult.errorMessage());
            
            return new PayoutExecutionResult(merchantId, settlementIds, totalAmount, payoutInstructionId, false, null, bankResult.errorMessage());
        }
    }
}
