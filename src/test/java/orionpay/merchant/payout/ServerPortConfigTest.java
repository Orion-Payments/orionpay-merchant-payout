package orionpay.merchant.payout;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sem server.port explícito o Spring Boot usa 8080, que localmente é do kafka-ui (e o padrão de quase tudo).
 * A porta do payout precisa ser própria e não pode colidir com os serviços irmãos:
 * merchant 8085, reconciliation 8086, interchange 8087/8097, settlement 8088, analytics 8099.
 */
class ServerPortConfigTest {

    @Test
    void shouldDeclareOwnServerPort_NotSpringDefault8080() throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        StandardEnvironment env = new StandardEnvironment();
        sources.forEach(env.getPropertySources()::addLast);

        Integer port = env.getProperty("server.port", Integer.class);

        assertThat(port).as("server.port em application.yml").isNotNull().isNotEqualTo(8080);
        if (System.getenv("SERVER_PORT") == null) {
            assertThat(port).isEqualTo(8090);
        }
    }
}
