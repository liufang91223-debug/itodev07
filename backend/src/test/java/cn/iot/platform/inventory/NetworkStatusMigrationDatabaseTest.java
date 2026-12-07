package cn.iot.platform.inventory;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.common.Db;
import java.sql.DriverManager;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

@EnabledIfEnvironmentVariable(named = "IOT_INBOUND_DB_TESTS", matches = "true")
class NetworkStatusMigrationDatabaseTest {
  @Test
  void migrationNormalizesKnownValuesPreservesUnknownAndLifecycleAndCanBeRepeated() throws Exception {
    String url = System.getenv("DB_URL"), user = System.getenv("DB_USERNAME"), password = System.getenv("DB_PASSWORD");
    assertTrue(url != null && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    Flyway.configure().dataSource(url, user, password).load().migrate();
    try (var connection = DriverManager.getConnection(url, user, password)) {
      connection.setAutoCommit(false);
      try {
        var db = new Db(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
        String marker = "network_migration_" + UUID.randomUUID().toString().substring(0, 8);
        long agent = db.insert("agents", Map.of("name", marker, "agent_level", 1, "path", marker));
        long supplier = db.insert("suppliers", Map.of("name", marker));
        long account = db.insert("carrier_accounts", Map.of("name", marker, "supplier_id", supplier, "carrier_type", "移动"));
        long operator = db.insert("operator_configs", Map.of("name", marker, "code", marker, "adapter_class", "cmcc", "config", "{}"));
        String prefix = "8986" + String.format("%015d", Math.floorMod(System.nanoTime(), 1_000_000_000_000_000L));
        String[] raw = {"可测试", "已激活", "手动断网", "到期断网", "停机保号", "active", "供应商未知值", "正常", null};
        String[] expected = {"正常", "停机", "停机", "停机", "停机", "停机", "供应商未知值", "正常", null};
        var ids = new ArrayList<Long>();
        for (int i = 0; i < raw.length; i++) {
          String iccid = prefix + i;
          long card = db.insert("cards", Map.of("iccid", iccid, "operator_id", operator, "communication_status", i == 1 || i == 5 || i == 7 ? "关闭" : "正常", "disconnect_reason", "manual_stop"));
          long stock = db.insert("sim_card_inventories", Map.of("card_id", card, "supplier_id", supplier, "carrier_account_id", account, "billing_mode", "预付"));
          var row = new HashMap<String,Object>(Map.of("sim_inventory_id", stock, "agent_id", agent, "iccid", iccid, "lifecycle", "可测试"));
          row.put("network_status", raw[i]);
          ids.add(db.insert("agent_sim_cards", row));
        }
        for (int pass = 0; pass < 2; pass++) {
          ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V32__normalize_customer_network_status.sql"));
          for (int i = 0; i < ids.size(); i++) {
            var row = db.one("SELECT network_status,lifecycle FROM agent_sim_cards WHERE id=:id", Map.of("id", ids.get(i)));
            assertEquals(expected[i], row.get("network_status"));
            assertEquals("可测试", row.get("lifecycle"));
          }
          assertEquals(raw.length, db.count("SELECT COUNT(*) FROM cards WHERE iccid LIKE :prefix AND disconnect_reason='manual_stop'", Map.of("prefix", prefix + "%")));
        }
      } finally {
        connection.rollback();
      }
    }
  }
}
