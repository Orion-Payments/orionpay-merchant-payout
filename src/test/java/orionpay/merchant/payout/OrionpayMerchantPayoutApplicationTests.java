package orionpay.merchant.payout;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * O contexto sobe sozinho (Postgres do Testcontainers, sem depender do banco da máquina) e o único job
 * do payout é o de saques presos: o pagamento pela agenda não pode voltar (ADR 0002 do merchant-service).
 */
@SpringBootTest
@Testcontainers
class OrionpayMerchantPayoutApplicationTests {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.batch.jdbc.initialize-schema", () -> "always"); // tabelas do Spring Batch
        registry.add("spring.sql.init.mode", () -> "always");                // schema.sql: tabela do ShedLock
    }

    @Autowired
    private ApplicationContext context;

    @Test
    void contextLoads_withOnlyTheStuckWithdrawalJob() {
        assertThat(context.getBeanNamesForType(Job.class)).containsExactly("stuckWithdrawalJob");
    }
}
