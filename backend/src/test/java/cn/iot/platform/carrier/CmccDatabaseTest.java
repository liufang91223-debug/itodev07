package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.junit.jupiter.api.Assertions.*;

/** One connection, all fixture writes rolled back; no global polling configuration is changed. */
@EnabledIfEnvironmentVariable(named = "IOT_CMCC_DB_TESTS", matches = "true")
class CmccDatabaseTest {
  @Test void savesAccountsPersistsTokensAndSyncsOnlyOwnedCardsWithRealMysql() throws Exception {
    String url = System.getenv("DB_URL");
    assertTrue(url != null && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"),
        "Requires an isolated *_verify_* database");
    var detailIccid = new java.util.concurrent.atomic.AtomicReference<String>("");
    var gateway = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    gateway.createContext("/", exchange -> {
      String path = exchange.getRequestURI().getPath();
      String row = path.endsWith("/sim-card-info/batch") ? "{\"status\":\"0\",\"iccid\":\"" + detailIccid.get() + "\",\"imsi\":\"001234567890124\"}"
          : path.endsWith("/sim-basic-info") ? "{\"openDate\":\"20261130\",\"activeDate\":\"20261201102030\"}"
          : path.endsWith("/get/token") ? "{\"token\":\"local-test-token\",\"ttl\":3500}"
          : path.endsWith("/sim-status") ? "{\"cardStatus\":\"4\",\"lastChangeDate\":\"20261130153045\"}"
          : "{\"apnList\":[{\"apnUseAmount\":\"12939428\"}]}";
      byte[] response = ("{\"status\":\"0\",\"result\":[" + row + "]}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(200, response.length);
      exchange.getResponseBody().write(response); exchange.close();
    });
    gateway.start();
    try (var connection = DriverManager.getConnection(url, System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"))) {
      connection.setAutoCommit(false);
      try {
        var db = new Db(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
        var tokenStore = new JdbcCmccTokens(db);
        String base = "http://127.0.0.1:" + gateway.getAddress().getPort();
        var client = new CmccClient(new ObjectMapper(), tokenStore, base + "/v5/ec", base, Clock.system(CmccClient.ZONE), new JdbcCarrierCallLogs(db, new ObjectMapper()));
        var service = new CmccService(db, new Audit(db), client, new CarrierAccountService(db, new Audit(db), client));
        var admin = new Actor(1, "admin", "local-test", "Local test", "SUPER_ADMIN", Map.of());
        String marker = "cmcc_test_" + UUID.randomUUID().toString().substring(0, 8);
        long supplier = db.insert("suppliers", Map.of("name", marker));
        long operator = db.insert("operator_configs", Map.of("name", marker, "code", marker, "adapter_class", "cmcc", "config", "{}"));
        Object saved = service.save(admin, null, Map.of("name", marker, "supplier_id", supplier,
            "api_enabled", 1, "auth_method", "appid_password", "api_app_code", "local-test-app", "api_password", "local-secret"));
        long account = ((Number) data(saved).get("id")).longValue();
        String iccid = "8986" + String.format("%016d", Math.floorMod(System.nanoTime(), 10_000_000_000_000_000L));
        detailIccid.set(iccid);
        long card = db.insert("cards", Map.of("operator_id", operator, "iccid", iccid));
        db.insert("sim_card_inventories", Map.of("card_id", card, "supplier_id", supplier,
            "carrier_account_id", account, "billing_mode", "prepay"));
        var result = data(service.query(admin, account, Map.of("iccid", iccid, "query", "both", "sync", true)));
        assertEquals(3L, db.count("SELECT COUNT(*) FROM api_call_logs WHERE carrier_account_id=:id", Map.of("id", account)));
        var logRows = db.rows("SELECT * FROM api_call_logs WHERE carrier_account_id=:id ORDER BY id", Map.of("id", account));
        assertEquals("cmcc.token", logRows.getFirst().get("event_name"));
        assertTrue(logRows.stream().allMatch(log -> log.get("status").equals("成功")));
        assertTrue(logRows.getFirst().get("event_content").toString().contains("\"card_count\":0"));
        assertFalse(logRows.toString().contains("local-secret")); assertFalse(logRows.toString().contains("local-test-token"));
        assertEquals(true, result.get("complete"));
        assertEquals(true, result.get("synced"));
        var row = db.one("SELECT * FROM cards WHERE id=:id", Map.of("id", card));
        assertEquals("停机", row.get("carrier_card_status"));
        assertEquals(0, new BigDecimal("12.34").compareTo((BigDecimal) row.get("flow_used")));
        assertEquals(row.get("flow_used"), row.get("customer_flow_used"));
        assertNotNull(row.get("carrier_status_changed_at"));
        var initialInventory = db.one("SELECT carrier_status,data_update_time FROM sim_card_inventories WHERE card_id=:id",Map.of("id",card));
        assertEquals("停机",initialInventory.get("carrier_status"));
        assertNotNull(initialInventory.get("data_update_time"));
        assertEquals("local-test-token", tokenStore.read(account).value());
        assertTrue(tokenStore.read(account).valid(Instant.now()));
        assertFalse(data(service.read(admin, account)).containsKey("api_password"));
        result = data(service.query(admin, account, Map.of("iccid", iccid, "query", "details", "sync", false)));
        assertEquals(true, result.get("complete")); assertEquals(false, result.get("synced"));
        assertNull(db.one("SELECT imsi FROM cards WHERE id=:id", Map.of("id",card)).get("imsi"));
        assertEquals(initialInventory.get("data_update_time"),db.one("SELECT data_update_time FROM sim_card_inventories WHERE card_id=:id",Map.of("id",card)).get("data_update_time"));
        result = data(service.query(admin, account, Map.of("iccid", iccid, "query", "details", "sync", true)));
        assertEquals(true, result.get("complete")); assertEquals(true, result.get("synced"));
        row = db.one("SELECT * FROM cards WHERE id=:id", Map.of("id",card));
        assertEquals("001234567890124",row.get("imsi"));
        assertNotNull(row.get("open_date")); assertNotNull(row.get("activate_time"));
        var inventory = db.one("SELECT * FROM sim_card_inventories WHERE card_id=:id",Map.of("id",card));
        assertEquals("停机",inventory.get("carrier_status"));
        assertNotNull(inventory.get("activation_time")); assertNotNull(inventory.get("data_update_time"));
        assertEquals(account,((Number)inventory.get("carrier_account_id")).longValue());

        db.update("UPDATE cards SET imsi=NULL,activate_time=NULL WHERE id=:id", Map.of("id",card));
        db.update("UPDATE sim_card_inventories SET activation_time=NULL WHERE card_id=:id", Map.of("id",card));
        long callsBeforeInfo = db.count("SELECT COUNT(*) FROM api_call_logs WHERE carrier_account_id=:id", Map.of("id",account));
        result = data(service.query(admin, account, Map.of("iccid",iccid,"query","info","sync",true)));
        assertEquals(true,result.get("complete")); assertEquals(true,result.get("synced"));
        assertEquals(callsBeforeInfo + 2,db.count("SELECT COUNT(*) FROM api_call_logs WHERE carrier_account_id=:id",Map.of("id",account)));
        row = db.one("SELECT * FROM cards WHERE id=:id",Map.of("id",card));
        assertEquals("001234567890124",row.get("imsi")); assertNotNull(row.get("activate_time"));
        assertEquals(0,new BigDecimal("12.34").compareTo((BigDecimal)row.get("flow_used")));
        inventory = db.one("SELECT * FROM sim_card_inventories WHERE card_id=:id",Map.of("id",card));
        assertNotNull(inventory.get("activation_time")); assertEquals("停机",inventory.get("carrier_status"));

        service.save(admin, account, Map.of("api_password", ""));
        assertEquals("local-test-token", tokenStore.read(account).value());
        service.save(admin, account, Map.of("api_password", "changed-secret"));
        assertNull(tokenStore.read(account));
        result = data(service.query(admin, account, Map.of("iccid", "89860000000000000000", "query", "both", "sync", true)));
        assertEquals(false, result.get("synced"));
        tokenStore.failed(account);
        assertEquals(1L, db.count("SELECT refresh_fail_count FROM one_link_tokens WHERE carrier_account_id=:id", Map.of("id", account)));

        var accounts = new CarrierAccountService(db, new Audit(db), client);
        assertTrue(data(accounts.formOptions(admin)).get("suppliers").toString().contains(marker));
        for (String carrier : List.of("移动", "联通", "电信", "广电", "第三方")) {
          long created = ((Number) data(accounts.save(admin, null, Map.of(
              "name", marker + carrier, "supplier_id", supplier, "carrier_type", carrier,
              "platform_account", "mock-platform-user", "platform_password", "mock-platform-pass"))).get("id")).longValue();
          var safe = data(accounts.read(admin, created));
          assertEquals(carrier, safe.get("carrier_type"));
          assertEquals("mock-platform-user", safe.get("platform_account"));
          assertEquals(true, safe.get("platform_password_configured"));
          assertFalse(safe.containsKey("platform_password"));
          accounts.save(admin, created, Map.of("name", marker + carrier + "updated", "platform_password", ""));
          assertEquals("mock-platform-pass", db.one("SELECT platform_password FROM carrier_accounts WHERE id=:id",
              Map.of("id", created)).get("platform_password"));
        }
      } finally { connection.rollback(); }
    } finally { gateway.stop(0); }
  }
  @SuppressWarnings("unchecked")
  private Map<String, Object> data(Object response) { return (Map<String, Object>) ((Map<?, ?>) response).get("data"); }
}
