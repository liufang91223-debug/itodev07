package cn.iot.platform.catalog;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.*;
import java.sql.DriverManager;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

@EnabledIfEnvironmentVariable(named = "IOT_EXPORT_DB_TESTS", matches = "true")
class ListExportsDatabaseTest {
  @Test
  void exportIncludesEveryFilteredRowAndEnforcesAccountAndPermissionBoundaries() throws Exception {
    String url = System.getenv("DB_URL");
    assertTrue(url != null && url.contains("/iot_rebuild_verify_manual_payment?"), "必须使用隔离验证库");
    try (var connection = DriverManager.getConnection(url, System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"))) {
      connection.setAutoCommit(false);
      try {
        var db = new Db(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
        var service = new Resources(db, new Audit(db), new ClientPolicy(db));
        String marker = "export_" + UUID.randomUUID().toString().substring(0, 8);
        long own = db.insert("agents", Map.of("name", marker, "path", "/" + marker, "agent_level", 1, "status", 1));
        long other = db.insert("agents", Map.of("name", marker + "other", "path", "/" + marker + "other", "agent_level", 2, "status", 1));
        for (int i = 0; i < 28; i++)
          db.insert("purchase_orders", Map.of("order_no", marker + i, "agent_id", i == 27 ? other : own,
              "status", i == 26 ? "已取消" : "待审核", "total_quantity", 0, "total_amount", 0));
        var client = new Actor(own, "client", "test", "test", "", Map.of());
        var admin = new Actor(1, "admin", "test", "test", "OPERATOR", Map.of(Actor.permissionKey("orders"), Map.of("view", true, "export", true)));
        var filters = Map.of("order_no", marker, "agent_id", String.valueOf(own), "page", "2", "size", "20");
        var page = service.list(client, "orders", 1, 20, null, "待审核", filters);
        assertEquals(26L, ((Number) page.get("total")).longValue());
        assertEquals(20, ((List<?>) page.get("items")).size());
        for (var actor : List.of(client, admin)) {
          var all = service.export(actor, "orders", null, "待审核", filters);
          assertEquals(26, all.size());
          assertTrue(all.stream().allMatch(r -> Values.id(r, "agent_id") == own));
          assertTrue(all.getFirst().keySet().containsAll(List.of("sales_person_name", "confirmed_amount", "pending_payment_amount", "tracking_no", "created_at")));
          assertEquals(0, ((Number) all.getFirst().get("total_quantity")).intValue());
        }
        assertTrue(service.export(client, "orders", null, null, Map.of("agent_id", String.valueOf(other))).isEmpty());
        assertTrue(service.export(client, "orders", "no-match-" + marker, null, Map.of()).isEmpty());
        for (var permission : List.of(Map.of("view", true), Map.of("export", true))) {
          var restricted = new Actor(2, "admin", "test", "test", "OPERATOR", Map.of(Actor.permissionKey("orders"), permission));
          assertEquals(403, assertThrows(Api.Failure.class, () -> service.export(restricted, "orders", null, null)).status);
        }
        assertEquals(403, assertThrows(Api.Failure.class, () -> service.export(client, "base-products", null, null)).status);
        var tier2 = new Actor(other, "client", "test", "test", "", Map.of());
        assertEquals(403, assertThrows(Api.Failure.class, () -> service.export(tier2, "wallet-logs", null, null)).status);
        assertEquals(403, assertThrows(Api.Failure.class, () -> service.export(tier2, "monthly-bills", null, null)).status);
      } finally {
        connection.rollback();
      }
    }
  }
}
