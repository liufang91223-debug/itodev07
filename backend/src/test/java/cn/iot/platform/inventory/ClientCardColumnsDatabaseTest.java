package cn.iot.platform.inventory;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.common.Api;
import cn.iot.platform.common.Db;
import cn.iot.platform.identity.Actor;
import java.math.BigDecimal;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@EnabledIfEnvironmentVariable(named = "IOT_INBOUND_DB_TESTS", matches = "true")
class ClientCardColumnsDatabaseTest {
  @SuppressWarnings("unchecked")
  @Test void clientColumnsUseCustomerRelationshipsAndPreserveVisibility() throws Exception {
    String url = System.getenv("DB_URL");
    assertTrue(url != null && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    var previous = SecurityContextHolder.getContext();
    SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
    try (var connection = DriverManager.getConnection(url, System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"))) {
      connection.setAutoCommit(false);
      try {
        var db = new Db(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
        String marker = "client_columns_" + UUID.randomUUID().toString().substring(0, 8);
        long owner = db.insert("agents", Map.of("name", marker, "agent_level", 1, "path", marker));
        long holder = db.insert("agents", Map.of("name", "持有单位", "agent_level", 2, "path", marker + "/child", "parent_id", owner));
        long outsider = db.insert("agents", Map.of("name", "其他客户", "agent_level", 1, "path", marker + "_other"));
        long operator = db.insert("operator_configs", Map.of("name", "中国移动", "code", marker, "adapter_class", "cmcc", "config", "{}"));
        long product = db.insert("base_products", Map.of("name", "客户通用套餐", "carrier_type", "移动", "traffic_property", "共享", "user_business_type", "物联网", "service_cycle", 1, "billing_mode", "预付", "package_capacity", new BigDecimal("2.50"), "capacity_unit", "GB"));
        long pool = db.insert("agent_traffic_pools", Map.of("agent_id", owner, "base_product_id", product, "pool_name", "客户共享池", "package_code", marker, "package_capacity", 2.5));
        String iccid = "8986" + String.format("%016d", Math.floorMod(System.nanoTime(), 10_000_000_000_000_000L));
        String msisdn = "106" + iccid.substring(7, 17);
        String imsi = String.format("%015d", Math.floorMod(System.nanoTime(), 1_000_000_000_000_000L));
        var fields = new HashMap<String, Object>();
        fields.putAll(Map.of("iccid", iccid, "operator_id", operator, "agent_id", owner, "current_holder_agent_id", holder, "base_product_id", product, "agent_pool_id", pool, "msisdn", msisdn, "imsi", imsi));
        fields.putAll(Map.of("package_name", "旧缓存套餐", "carrier_package_name", "上游套餐不能展示", "group_name", "上游池不能展示", "package_capacity", 999, "capacity_unit", "MB", "status", "active", "carrier_card_status", "停机", "month_topup_mb", 128.25, "topup_month", YearMonth.now(ZoneId.of("Asia/Shanghai")).toString()));
        fields.putAll(Map.of("open_date", "2026-01-01 00:00:00", "customer_open_card_date", "2026-11-02 10:00:00", "activate_time", "2026-01-02 00:00:00", "customer_activate_time", "2026-11-03 11:22:33"));
        long card = db.insert("cards", fields);
        long hidden = db.insert("cards", Map.of("iccid", "X" + iccid.substring(1), "operator_id", operator, "agent_id", outsider));
        var client = new Actor(owner, "client", marker, marker, "", Map.of());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(client, null, List.of()));
        var controller = new CardController(db);
        var response = (Map<String, Object>) controller.list(1, 20, iccid, null, null);
        assertEquals(1, ((Number) response.get("total")).intValue());
        var row = ((List<Map<String, Object>>) response.get("items")).getFirst();
        assertEquals(msisdn, row.get("msisdn"));
        assertEquals(imsi, row.get("imsi"));
        assertEquals("中国移动", row.get("carrier"));
        assertEquals("持有单位", row.get("current_holder_name"));
        assertEquals("客户通用套餐", row.get("customer_package_name"));
        assertEquals("客户共享池", row.get("customer_pool_name"));
        assertEquals(new BigDecimal("2.50"), row.get("customer_package_capacity"));
        assertEquals("GB", row.get("customer_capacity_unit"));
        assertEquals(new BigDecimal("128.25"), row.get("current_topup"));
        assertEquals(LocalDateTime.of(2026, 11, 2, 10, 0), row.get("customer_open_card_date"));
        assertEquals(LocalDateTime.of(2026, 11, 3, 11, 22, 33), row.get("activation_time"));
        assertEquals("active", row.get("status"));
        assertNull(row.get("online_status"));
        assertEquals("停机", row.get("carrier_network_status"));
        assertEquals(row, ((Map<String, Object>) controller.detail(card)).get("data"));
        assertThrows(Api.Failure.class, () -> controller.detail(hidden));
        assertEquals(0, ((Number) ((Map<String, Object>) controller.list(1, 20, "X" + iccid.substring(1), null, null)).get("total")).intValue());
        // A missing customer activation date stays unknown; an upstream date cannot replace it.
        db.update("UPDATE cards SET topup_month='2000-01',current_holder_agent_id=NULL,customer_activate_time=NULL WHERE id=:id", Map.of("id", card));
        row = (Map<String, Object>) ((Map<String, Object>) controller.detail(card)).get("data");
        assertEquals(0, ((Number) row.get("current_topup")).intValue());
        assertEquals(marker, row.get("current_holder_name"));
        assertNull(row.get("activation_time"));
        // Linked allocation data supplies legacy opening/network values when card values are absent.
        long supplier = db.insert("suppliers", Map.of("name", marker));
        long account = db.insert("carrier_accounts", Map.of("name", marker, "supplier_id", supplier, "carrier_type", "移动"));
        long stock = db.insert("sim_card_inventories", Map.of("card_id", card, "supplier_id", supplier, "carrier_account_id", account, "billing_mode", "预付"));
        db.insert("agent_sim_cards", Map.of("iccid", iccid, "sim_inventory_id", stock, "agent_id", owner, "allocated_at", "2026-10-01 12:00:00", "network_status", "在用"));
        db.update("UPDATE cards SET customer_open_card_date=NULL,carrier_card_status='' WHERE id=:id", Map.of("id", card));
        row = (Map<String, Object>) ((Map<String, Object>) controller.detail(card)).get("data");
        assertEquals(LocalDateTime.of(2026, 10, 1, 12, 0), row.get("customer_open_card_date"));
        assertEquals("在用", row.get("online_status"));
      } finally {
        connection.rollback();
      }
    } finally {
      SecurityContextHolder.setContext(previous);
    }
  }
}
