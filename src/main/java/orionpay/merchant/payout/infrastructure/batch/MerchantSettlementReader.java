package orionpay.merchant.payout.infrastructure.batch;

import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.NonTransientResourceException;
import org.springframework.batch.item.ParseException;
import org.springframework.batch.item.UnexpectedInputException;
import org.springframework.jdbc.core.JdbcTemplate;
import orionpay.merchant.payout.domain.model.SettlementEntry;

import javax.sql.DataSource;
import java.util.*;

public class MerchantSettlementReader implements ItemReader<List<SettlementEntry>> {

    private final JdbcTemplate jdbcTemplate;
    private final List<UUID> allMerchantsToProcess = new ArrayList<>();
    private int currentIndex = 0;

    public MerchantSettlementReader(DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
        initialize();
    }

    private void initialize() {
        // Busca todos os lojistas com registros SCHEDULED para a data atual ou anterior
        String sql = "SELECT DISTINCT merchant_id FROM ops.settlement_entry WHERE status = 'SCHEDULED' AND expected_settlement_date <= CURRENT_DATE";
        allMerchantsToProcess.addAll(jdbcTemplate.queryForList(sql, UUID.class));
    }

    @Override
    public List<SettlementEntry> read() throws Exception, UnexpectedInputException, ParseException, NonTransientResourceException {
        if (currentIndex >= allMerchantsToProcess.size()) {
            return null; // Fim do Job
        }

        UUID merchantId = allMerchantsToProcess.get(currentIndex++);
        
        // Agrupa todos os registros do lojista específico
        String sql = "SELECT id, transaction_id, merchant_id, amount, net_amount, mdr_amount, expected_settlement_date, paid_at, status, created_at " +
                "FROM ops.settlement_entry WHERE merchant_id = ? AND status = 'SCHEDULED' AND expected_settlement_date <= CURRENT_DATE";

        return jdbcTemplate.query(sql, (rs, rowNum) -> new SettlementEntry(
                (UUID) rs.getObject("id"),
                (UUID) rs.getObject("transaction_id"),
                (UUID) rs.getObject("merchant_id"),
                rs.getBigDecimal("amount"),
                rs.getBigDecimal("net_amount"),
                rs.getBigDecimal("mdr_amount"),
                rs.getTimestamp("expected_settlement_date").toLocalDateTime(),
                rs.getTimestamp("paid_at") != null ? rs.getTimestamp("paid_at").toLocalDateTime() : null,
                rs.getString("status"),
                rs.getTimestamp("created_at").toLocalDateTime()
        ), merchantId);
    }
}
