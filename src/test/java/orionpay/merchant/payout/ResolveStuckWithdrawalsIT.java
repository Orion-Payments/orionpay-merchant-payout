package orionpay.merchant.payout;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import orionpay.merchant.payout.application.port.out.BankGatewayClient;
import orionpay.merchant.payout.application.port.out.BankGatewayClient.BankStatus;
import orionpay.merchant.payout.application.usecase.ResolveStuckWithdrawalsUseCase;
import orionpay.merchant.payout.infrastructure.adapter.out.ledger.LedgerAdapter;
import orionpay.merchant.payout.infrastructure.adapter.out.persistence.WithdrawalJdbcAdapter;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * O payout é o dono único dos saques do merchant-service presos por timeout do banco
 * (accounting.payout = WAITING_BANK_CONFIRMATION). O merchant-service já reservou o saldo
 * (DEBIT:&lt;id&gt; + balance - valor) antes de chamar o PIX.
 *
 * Postgres real, com o schema copiado do banco (src/test/resources/db/accounting-real-schema.sql).
 */
@Testcontainers
class ResolveStuckWithdrawalsIT {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    static JdbcTemplate jdbc;
    static TransactionTemplate tx;

    /** Banco falso: responde pelo id fim a fim do PIX (FIN-09) e conta as consultas. */
    final Map<String, BankStatus> bankAnswers = new HashMap<>();
    final AtomicInteger bankCalls = new AtomicInteger();
    final BankGatewayClient bank = endToEndId -> {
        bankCalls.incrementAndGet();
        return bankAnswers.getOrDefault(endToEndId, BankStatus.UNKNOWN);
    };

    ResolveStuckWithdrawalsUseCase useCase;
    UUID merchantId;
    UUID accountId;

    @BeforeAll
    static void schema() throws Exception {
        DriverManagerDataSource ds = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        try (Connection c = ds.getConnection()) {
            ScriptUtils.executeSqlScript(c, new ClassPathResource("db/accounting-real-schema.sql"));
        }
        jdbc = new JdbcTemplate(ds);
        // Trigger da V7 (corpo $$...$$): executada inteira de uma vez
        jdbc.execute(new String(new ClassPathResource("db/accounting-v7-trigger.sql").getInputStream().readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8));
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
    }

    @BeforeEach
    void setUp() {
        // Cada teste parte sem saques: os que ficam WAITING num teste seriam consultados no ciclo do próximo.
        jdbc.update("DELETE FROM accounting.payout");
        useCase = new ResolveStuckWithdrawalsUseCase(bank, new WithdrawalJdbcAdapter(jdbc), new LedgerAdapter(jdbc), tx);
        merchantId = UUID.randomUUID();
        accountId = UUID.randomUUID();
        jdbc.update("INSERT INTO core.merchant (id, document) VALUES (?, ?)", merchantId, merchantId.toString().substring(0, 14));
        // Saldo depois da reserva do saque (o merchant-service já descontou)
        jdbc.update("INSERT INTO accounting.ledger_account (id, account_code, balance, account_id, merchant_id) VALUES (?, ?, 100.00, ?, ?)",
                accountId, "ACC-" + accountId, UUID.randomUUID(), merchantId);
    }

    @Test
    void bankConfirmsPayment_completesWithoutNewLedgerEntry() {
        UUID payout = stuckWithdrawal("40.00", 10);
        bankAnswers.put(e2e(payout), BankStatus.PAID);

        useCase.run();

        assertThat(status(payout)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT completed_at IS NOT NULL FROM accounting.payout WHERE id = ?", Boolean.class, payout)).isTrue();
        assertThat(entries()).as("o DEBIT da reserva já baixou o saldo; concluir não lança de novo").isEqualTo(1);
        assertThat(balance()).isEqualByComparingTo("100.00");
    }

    @Test
    void bankSaysNotPaid_failsAndGivesMoneyBackOnce() {
        UUID payout = stuckWithdrawal("40.00", 10);
        bankAnswers.put(e2e(payout), BankStatus.NOT_PAID);

        useCase.run();
        useCase.run(); // segunda passada não pode estornar de novo

        assertThat(status(payout)).isEqualTo("FAILED");
        assertThat(balance()).isEqualByComparingTo("140.00");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM accounting.ledger_entry WHERE reference_key = ? AND type = 'CREDIT' AND amount = 40.00",
                Integer.class, "CREDIT:" + payout)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT j.reference_id FROM accounting.ledger_entry e JOIN accounting.journal j ON j.id = e.journal_id WHERE e.reference_key = ?",
                UUID.class, "CREDIT:" + payout)).isEqualTo(payout);
        // DB-04: contrapartida D em HOUSE_PAYOUT, mesmo valor e mesmo journal do estorno
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM accounting.ledger_entry h JOIN accounting.ledger_entry m ON m.journal_id = h.journal_id
                WHERE h.reference_key = ? AND h.side = 'D' AND h.account_id = ?
                  AND m.reference_key = ? AND m.side = 'C' AND m.amount = h.amount""", Integer.class,
                "CREDIT:" + payout + ":HOUSE_PAYOUT", housePayout(), "CREDIT:" + payout)).isEqualTo(1);
    }

    @Test
    void merchantServiceAlreadyReversed_doesNotReverseAgain() {
        UUID payout = stuckWithdrawal("40.00", 10);
        // O merchant-service estornou (CREDIT:<id>) mas o status ficou preso
        // (partida dobrada, DB-04: CREDIT no lojista + contrapartida D em HOUSE_PAYOUT, na mesma transação)
        balancedPair(payout, "40.00", "CREDIT", "C", "D");
        jdbc.update("UPDATE accounting.ledger_account SET balance = 140.00 WHERE id = ?", accountId);
        bankAnswers.put(e2e(payout), BankStatus.NOT_PAID);

        useCase.run();

        assertThat(status(payout)).isEqualTo("FAILED");
        assertThat(balance()).as("não devolve duas vezes").isEqualByComparingTo("140.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.ledger_entry WHERE type = 'CREDIT' AND account_id = ?", Integer.class, accountId)).isEqualTo(1);
    }

    @Test
    void bankStillUnknown_keepsWaiting() {
        UUID payout = stuckWithdrawal("40.00", 10);
        bankAnswers.put(e2e(payout), BankStatus.UNKNOWN);

        useCase.run();

        assertThat(status(payout)).isEqualTo("WAITING_BANK_CONFIRMATION");
        assertThat(balance()).isEqualByComparingTo("100.00");
    }

    @Test
    void withdrawalWithoutEndToEndId_isNotSentToBank_andStaysWaiting() {
        // Saque anterior ao FIN-09: sem o id do PIX não há como perguntar ao banco; fica para resolução manual.
        UUID payout = stuckWithdrawal("40.00", 10);
        jdbc.update("UPDATE accounting.payout SET external_reference = NULL WHERE id = ?", payout);

        ResolveStuckWithdrawalsUseCase.Summary summary = useCase.run();

        assertThat(status(payout)).isEqualTo("WAITING_BANK_CONFIRMATION");
        assertThat(bankCalls.get()).isZero();
        assertThat(summary.withoutEndToEndId()).isEqualTo(1);
    }

    @Test
    void recentWithdrawal_isNotTouched() {
        UUID payout = stuckWithdrawal("40.00", 1); // dentro da janela de 5 min: o merchant-service ainda pode concluir
        bankAnswers.put(e2e(payout), BankStatus.NOT_PAID);

        useCase.run();

        assertThat(status(payout)).isEqualTo("WAITING_BANK_CONFIRMATION");
        assertThat(bankCalls.get()).isZero();
    }

    /** Saque como o merchant-service deixa no timeout: WAITING, DEBIT:<id> lançado, updated_at nulo. */
    private UUID stuckWithdrawal(String amount, int minutesAgo) {
        UUID payout = UUID.randomUUID();
        Timestamp created = Timestamp.valueOf(LocalDateTime.now().minusMinutes(minutesAgo));
        jdbc.update("INSERT INTO accounting.payout (id, amount, created_at, merchant_id, pix_key, status, external_reference) VALUES (?, ?, ?, ?, 'chave@pix', 'WAITING_BANK_CONFIRMATION', ?)",
                payout, new BigDecimal(amount), created, merchantId, e2e(payout));
        // Reserva como o merchant-service grava desde a V7 (DB-04): DEBIT no lojista + contrapartida C em HOUSE_PAYOUT
        balancedPair(payout, amount, "DEBIT", "D", "C");
        return payout;
    }

    /** Lançamento do lojista + contrapartida em HOUSE_PAYOUT no mesmo journal e na mesma transação (a trigger confere no COMMIT). */
    private void balancedPair(UUID payout, String amount, String type, String merchantSide, String houseSide) {
        tx.executeWithoutResult(status -> {
            UUID journal = UUID.randomUUID();
            jdbc.update("INSERT INTO accounting.journal (id, created_at, description, reference_id, reference_type) VALUES (?, now(), 'Saque', ?, 'TRANSACTION')", journal, payout);
            jdbc.update("INSERT INTO accounting.ledger_entry (id, amount, correlation_id, type, journal_id, account_id, available_at, reference_key, side) VALUES (?, ?, ?, ?, ?, ?, now(), ?, ?)",
                    UUID.randomUUID(), new BigDecimal(amount), payout, type, journal, accountId, type + ":" + payout, merchantSide);
            jdbc.update("INSERT INTO accounting.ledger_entry (id, amount, correlation_id, type, journal_id, account_id, available_at, reference_key, side) VALUES (?, ?, ?, ?, ?, ?, now(), ?, ?)",
                    UUID.randomUUID(), new BigDecimal(amount), payout, type, journal, housePayout(), type + ":" + payout + ":HOUSE_PAYOUT", houseSide);
        });
    }

    private UUID housePayout() {
        return jdbc.queryForObject("SELECT id FROM accounting.ledger_account WHERE account_code = 'HOUSE_PAYOUT'", UUID.class);
    }

    /** Id fim a fim do PIX gravado pelo merchant-service (FIN-09): 32 caracteres. */
    private static String e2e(UUID payout) {
        return ("E00000000202612042107" + payout.toString().replace("-", "")).substring(0, 32);
    }

    private String status(UUID payout) {
        return jdbc.queryForObject("SELECT status FROM accounting.payout WHERE id = ?", String.class, payout);
    }

    private BigDecimal balance() {
        return jdbc.queryForObject("SELECT balance FROM accounting.ledger_account WHERE id = ?", BigDecimal.class, accountId);
    }

    private int entries() {
        return jdbc.queryForObject("SELECT count(*) FROM accounting.ledger_entry WHERE account_id = ?", Integer.class, accountId);
    }
}
