package cn.iot.platform.inventory;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.common.Db;
import cn.iot.platform.identity.Actor;
import java.sql.DriverManager;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@EnabledIfEnvironmentVariable(named = "IOT_INBOUND_DB_TESTS", matches = "true")
class InventoryColumnsDatabaseTest {
  @SuppressWarnings("unchecked")
  @Test void inventoryUsesSyncedCardFieldsAndFallsBackToInboundValues() throws Exception {
    String url = System.getenv("DB_URL");
    assertTrue(url != null && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    var admin = new Actor(1, "admin", "test", "test", "SUPER_ADMIN", Map.of());
    var context = SecurityContextHolder.getContext();
    SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(admin, null, List.of()));
    try (var connection = DriverManager.getConnection(url, System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"))) {
      connection.setAutoCommit(false);
      try {
        var db = new Db(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
        String marker = "inventory_columns_" + UUID.randomUUID().toString().substring(0, 8);
        long supplier = db.insert("suppliers", Map.of("name", marker));
        long account = db.insert("carrier_accounts", Map.of("name", marker, "supplier_id", supplier, "carrier_type", "移动"));
        long operator = db.insert("operator_configs", Map.of("name", marker, "code", marker, "adapter_class", "cmcc", "config", "{}"));
        long product = db.insert("carrier_products", Map.of("name", marker, "carrier_account_id", account, "billing_mode", "预付"));
        String iccid = "8986" + String.format("%016d", Math.floorMod(System.nanoTime(), 10_000_000_000_000_000L));
        String imsi = String.format("%015d", Math.floorMod(System.nanoTime(), 1_000_000_000_000_000L));
        long card = db.insert("cards", Map.of("iccid", iccid, "operator_id", operator, "msisdn", "106" + iccid.substring(7, 17), "imsi", imsi));
        var stock = new HashMap<String, Object>();
        stock.putAll(Map.of("card_id", card, "supplier_id", supplier, "carrier_account_id", account, "carrier_product_id", product,
            "billing_mode", "预付", "vpdn_group_id", "inbound-group", "apn_params", "INBOUND-APN", "carrier_status", "库存"));
        stock.putAll(Map.of("card_material", "普通插拔卡", "card_size", "三切卡", "overspeed_stop", 0,
            "test_months", 0, "silence_period", 6, "activation_time", "2026-11-01 10:00:00",
            "inbound_time", "2026-11-02 10:00:00", "data_update_time", "2026-11-03 10:00:00"));
        db.insert("sim_card_inventories", stock);
        var controller = new CardController(db);
        var response = (Map<String, Object>) controller.inventory(1, 20, iccid, null, null, "stock");
        var row = ((List<Map<String, Object>>) response.get("items")).getFirst();
        assertEquals("inbound-group", row.get("vpdn_group_id"));
        assertEquals("INBOUND-APN", row.get("apn_params"));
        assertEquals("库存", row.get("carrier_status"));
        assertEquals("平台库存", row.get("current_holder_name"));
        assertEquals(java.time.LocalDateTime.of(2026, 11, 1, 10, 0), row.get("activation_time"));
        assertEquals("106" + iccid.substring(7, 17), row.get("msisdn"));
        assertEquals(imsi, row.get("imsi"));
        assertEquals(marker, row.get("supplier_name"));
        assertEquals(marker, row.get("carrier_account_name"));
        assertEquals(marker, row.get("product_name"));
        assertEquals("移动", row.get("carrier_type"));
        assertEquals("普通插拔卡", row.get("card_material"));
        assertEquals("三切卡", row.get("card_size"));
        assertEquals(0, ((Number) row.get("overspeed_stop")).intValue());
        assertEquals(0L, ((Number) row.get("test_months")).longValue());
        assertEquals(6L, ((Number) row.get("silence_period")).longValue());
        assertNotNull(row.get("inbound_time"));
        assertNotNull(row.get("data_update_time"));
        db.update("UPDATE cards SET group_name='remote-group',apn_info='REMOTE-APN',carrier_card_status='已激活',activate_time='2026-12-01 11:22:33' WHERE id=:id", Map.of("id", card));
        response = (Map<String, Object>) controller.inventory(1, 20, imsi, null, null, "stock");
        row = ((List<Map<String, Object>>) response.get("items")).getFirst();
        assertEquals("remote-group", row.get("vpdn_group_id"));
        assertEquals("REMOTE-APN", row.get("apn_params"));
        assertEquals("已激活", row.get("carrier_status"));
        assertEquals(java.time.LocalDateTime.of(2026, 12, 1, 11, 22, 33), row.get("activation_time"));
        // Empty carrier fields must not hide maintained inbound values.
        db.update("UPDATE cards SET group_name='   ',apn_info='',carrier_card_status='' WHERE id=:id", Map.of("id", card));
        response = (Map<String, Object>) controller.inventory(1, 20, iccid, null, null, "stock");
        row = ((List<Map<String, Object>>) response.get("items")).getFirst();
        assertEquals("inbound-group", row.get("vpdn_group_id"));
        assertEquals("INBOUND-APN", row.get("apn_params"));
        assertEquals("库存", row.get("carrier_status"));
        db.update("UPDATE sim_card_inventories SET status='已分配' WHERE card_id=:id", Map.of("id", card));
        response = (Map<String, Object>) controller.inventory(1, 20, iccid, null, null, "stock");
        assertEquals(0L, ((Number) response.get("total")).longValue());
        response = (Map<String, Object>) controller.inventory(1, 20, iccid, null, null, "history");
        assertEquals(1L, ((Number) response.get("total")).longValue());
        // Even inconsistent legacy status must not turn a customer-owned card back into stock.
        long agent = db.insert("agents", Map.of("name", marker, "agent_level", 1, "path", "/" + marker));
        db.update("UPDATE sim_card_inventories SET status='在库' WHERE card_id=:id", Map.of("id", card));
        db.update("UPDATE cards SET agent_id=:agent WHERE id=:id", Map.of("agent", agent, "id", card));
        response = (Map<String, Object>) controller.inventory(1, 20, iccid, null, null, "stock");
        assertEquals(0L, ((Number) response.get("total")).longValue());
        response = (Map<String, Object>) controller.inventory(1, 20, iccid, null, null, "history");
        row = ((List<Map<String, Object>>) response.get("items")).getFirst();
        assertEquals(marker, row.get("current_holder_name"));
        long holder = db.insert("agents", Map.of("name", "下级持有单位", "agent_level", 2, "path", "/" + marker + "/child", "parent_id", agent));
        db.update("UPDATE cards SET current_holder_agent_id=:holder WHERE id=:id", Map.of("holder", holder, "id", card));
        response = (Map<String, Object>) controller.inventory(1, 20, iccid, null, null, "history");
        row = ((List<Map<String, Object>>) response.get("items")).getFirst();
        assertEquals("下级持有单位", row.get("current_holder_name"));
        db.insert("card_transfer_records", Map.of("batch_no", marker, "iccid", iccid, "card_id", card,
            "to_agent_id", agent, "to_agent_name", "历史接收单位", "operator_agent_id", agent, "transfer_type", "transfer"));
        var transfers = new CardTransfers(db, new cn.iot.platform.common.Audit(db));
        response = transfers.list(admin, 1, 20, null, iccid, null, null, null, null);
        row = ((List<Map<String, Object>>) response.get("items")).getFirst();
        assertEquals("下级持有单位", row.get("current_holder_name"));
        assertEquals("历史接收单位", row.get("to_agent_name"));
        assertEquals("106" + iccid.substring(7, 17), row.get("msisdn"));
        assertEquals(imsi, row.get("imsi"));
        var client = new Actor(agent, "client", marker, marker, "", Map.of());
        response = transfers.list(client, 1, 20, null, iccid, null, null, null, null);
        row = ((List<Map<String, Object>>) response.get("items")).getFirst();
        assertEquals("106" + iccid.substring(7, 17), row.get("msisdn"));
        assertEquals(imsi, row.get("imsi"));
      } finally {
        connection.rollback();
      }
    } finally {
      SecurityContextHolder.setContext(context);
    }
  }
}
