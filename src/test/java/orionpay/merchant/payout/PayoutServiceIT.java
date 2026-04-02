package orionpay.merchant.payout;

import orionpay.merchant.payout.application.port.out.BankGatewayClient;
import orionpay.merchant.payout.application.usecase.ProcessMerchantPayoutUseCase;
import orionpay.merchant.payout.domain.model.SettlementEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest
@Testcontainers
@ActiveProfiles("test")
public class PayoutServiceIT {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine")
            .withDatabaseName("orion_payments")
            .withUsername("postgres")
            .withPassword("admin");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private ProcessMerchantPayoutUseCase payoutUseCase;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private BankGatewayClient bankGatewayClient;

    @BeforeEach
    void setup() {
        jdbcTemplate.execute("DELETE FROM ops.settlement_entry");
        jdbcTemplate.execute("DELETE FROM ops.payout_instruction");
        jdbcTemplate.execute("DELETE FROM accounting.ledger_account");
    }

    @Test
    @DisplayName("Deve consolidar saldos corretamente para múltiplos lojistas")
    void deveConsolidarSaldosCorretamente() {
        // GIVEN
        UUID merchantA = UUID.randomUUID();
        UUID merchantB = UUID.randomUUID();
        
        setupLedger(merchantA, new BigDecimal("1000.00"));
        setupLedger(merchantB, new BigDecimal("1000.00"));

        List<SettlementEntry> entriesA = createSettlementEntries(merchantA, 5, new BigDecimal("100.00"));
        List<SettlementEntry> entriesB = createSettlementEntries(merchantB, 3, new BigDecimal("100.00"));

        when(bankGatewayClient.sendPayment(any())).thenReturn(new BankGatewayClient.BankPaymentResult(true, "BANK-ID", null, false));

        // WHEN
        payoutUseCase.execute(merchantA, entriesA);
        payoutUseCase.execute(merchantB, entriesB);

        // THEN
        assertThat(getCount("ops.payout_instruction")).isEqualTo(2);
        
        BigDecimal totalA = jdbcTemplate.queryForObject("SELECT total_amount FROM ops.payout_instruction WHERE merchant_id = ?", BigDecimal.class, merchantA);
        assertThat(totalA).isEqualByComparingTo("500.00");

        BigDecimal totalB = jdbcTemplate.queryForObject("SELECT total_amount FROM ops.payout_instruction WHERE merchant_id = ?", BigDecimal.class, merchantB);
        assertThat(totalB).isEqualByComparingTo("300.00");

        assertThat(getCount("ops.settlement_entry WHERE status = 'PAID'")).isEqualTo(8);
    }

    @Test
    @DisplayName("Deve impedir o reprocessamento do mesmo payout (Idempotência)")
    void deveImpedirReprocessamentoDuplicado() {
        // GIVEN
        UUID merchantId = UUID.randomUUID();
        setupLedger(merchantId, new BigDecimal("1000.00"));
        List<SettlementEntry> entries = createSettlementEntries(merchantId, 1, new BigDecimal("500.00"));

        // Simula timeout no gateway (mas o dinheiro foi enviado no cenário hipotético do prompt)
        when(bankGatewayClient.sendPayment(any())).thenReturn(new BankGatewayClient.BankPaymentResult(false, null, "TIMEOUT", true));

        // WHEN: Primeira tentativa
        payoutUseCase.execute(merchantId, entries);
        
        // WHEN: Segunda tentativa manual ou via Job no mesmo dia
        var result = payoutUseCase.execute(merchantId, entries);

        // THEN
        assertThat(result.errorMessage()).isEqualTo("PAYOUT_JA_EXISTE_HOJE");
        assertThat(getCount("ops.payout_instruction")).isEqualTo(1); // Apenas uma instrução criada
    }

    @Test
    @DisplayName("Deve realizar rollback de status para falha quando o banco rejeita o pagamento")
    void deveTratarFalhaBancariaERetornarStatus() {
        // GIVEN
        UUID merchantId = UUID.randomUUID();
        setupLedger(merchantId, new BigDecimal("1000.00"));
        List<SettlementEntry> entries = createSettlementEntries(merchantId, 1, new BigDecimal("1000.00"));

        // Simula rejeição do banco (Erro 422 - Conta Inválida)
        when(bankGatewayClient.sendPayment(any())).thenReturn(new BankGatewayClient.BankPaymentResult(false, null, "CONTA_DESTINO_INVALIDA", false));

        // WHEN
        payoutUseCase.execute(merchantId, entries);

        // THEN
        String payoutStatus = jdbcTemplate.queryForObject("SELECT status FROM ops.payout_instruction WHERE merchant_id = ?", String.class, merchantId);
        assertThat(payoutStatus).isEqualTo("FAILED");

        String settlementStatus = jdbcTemplate.queryForObject("SELECT status FROM ops.settlement_entry WHERE merchant_id = ?", String.class, merchantId);
        assertThat(settlementStatus).isEqualTo("PAYMENT_ERROR");
    }

    @Test
    @DisplayName("Deve evitar condição de corrida em execuções paralelas para o mesmo lojista")
    void deveEvitarCondicaoDeCorrida() throws Exception {
        // GIVEN
        UUID merchantId = UUID.randomUUID();
        setupLedger(merchantId, new BigDecimal("1000.00"));
        List<SettlementEntry> entries = createSettlementEntries(merchantId, 1, new BigDecimal("100.00"));

        when(bankGatewayClient.sendPayment(any())).thenAnswer(invocation -> {
            Thread.sleep(200); // Força um delay para aumentar chance de colisão
            return new BankGatewayClient.BankPaymentResult(true, "BANK-OK", null, false);
        });

        // WHEN: Dispara duas threads simultâneas
        CompletableFuture<Void> task1 = CompletableFuture.runAsync(() -> payoutUseCase.execute(merchantId, entries));
        CompletableFuture<Void> task2 = CompletableFuture.runAsync(() -> payoutUseCase.execute(merchantId, entries));

        CompletableFuture.allOf(task1, task2).get();

        // THEN: Apenas uma instrução deve ter sido criada no banco de dados devido à constraint de unicidade
        assertThat(getCount("ops.payout_instruction")).isEqualTo(1);
    }

    // Auxiliares
    private void setupLedger(UUID merchantId, BigDecimal balance) {
        jdbcTemplate.update("INSERT INTO accounting.ledger_account (id, merchant_id, account_id, account_code, balance, last_update, version) VALUES (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), merchantId, UUID.randomUUID(), "ACC-" + merchantId.toString().substring(0, 5), balance, LocalDateTime.now(), 0);
    }

    private List<SettlementEntry> createSettlementEntries(UUID merchantId, int count, BigDecimal amountPerEntry) {
        List<SettlementEntry> entries = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            UUID id = UUID.randomUUID();
            jdbcTemplate.update("INSERT INTO ops.settlement_entry (id, transaction_id, merchant_id, amount, net_amount, mdr_amount, expected_settlement_date, status) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    id, UUID.randomUUID(), merchantId, amountPerEntry, amountPerEntry, BigDecimal.ZERO, LocalDate.now(), "SCHEDULED");
            
            entries.add(new SettlementEntry(id, null, merchantId, amountPerEntry, amountPerEntry, BigDecimal.ZERO, LocalDateTime.now(), null, "SCHEDULED", LocalDateTime.now()));
        }
        return entries;
    }

    private int getCount(String tableCondition) {
        return jdbcTemplate.queryForObject("SELECT COUNT(1) FROM " + tableCondition, Integer.class);
    }
}
