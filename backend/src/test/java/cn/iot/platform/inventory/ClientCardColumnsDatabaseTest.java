package cn.iot.platform.inventory;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.common.Api;
import cn.iot.platform.common.Db;
import cn.iot.platform.common.Audit;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.identity.ClientPolicy;
import cn.iot.platform.orders.Purchasing;
import com.fasterxml.jackson.databind.ObjectMapper;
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
  @Test void assigningPoolCardsIsScopedAtomicAndIdempotent() throws Exception {
    String url = System.getenv("DB_URL");
    assertTrue(url != null && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    try (var connection = DriverManager.getConnection(url, System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"))) {
      connection.setAutoCommit(false);
      try {
        var db = new Db(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
        var membership = new ClientPoolMembership(db, new Audit(db), new PoolUsageSnapshots(db));
        String marker = "pool_assign_" + UUID.randomUUID().toString().substring(0, 8);
        long owner = db.insert("agents", Map.of("name", marker, "path", marker, "agent_level", 1, "status", 1));
        long other = db.insert("agents", Map.of("name", marker + "_other", "path", marker + "_other", "agent_level", 1));
        long operator = db.insert("operator_configs", Map.of("name", marker, "code", marker, "adapter_class", "cmcc", "config", "{}"));
        long supplier = db.insert("suppliers", Map.of("name", marker, "code", marker));
        long account = db.insert("carrier_accounts", Map.of("name", marker, "supplier_id", supplier));
        long product = db.insert("base_products", Map.of("name", marker, "carrier_type", "移动", "traffic_property", "共享",
            "user_business_type", "物联网", "service_cycle", 1, "billing_mode", "预付", "package_capacity", 1, "capacity_unit", "GB"));
        long customerProduct = db.insert("agent_products", Map.of("agent_id", owner, "base_product_id", product));
        var client = new Actor(owner, "client", marker, marker, "", Map.of());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(client, null, List.of()));
        assertEquals(1, ((Number) ((Map<?, ?>) membership.products(1, marker)).get("total")).intValue());
        var purchasing = new Purchasing(db, new ClientPolicy(db), new Audit(db), new ObjectMapper());
        long pool = ((Number) purchasing.createProductPool(client, customerProduct, Map.of("name", marker)).get("id")).longValue();
        assertThrows(Api.Failure.class, () -> purchasing.createProductPool(client, customerProduct, Map.of("name", marker)));
        String iccid = "8986" + String.format("%016d", Math.floorMod(System.nanoTime(), 10_000_000_000_000_000L));
        long card = db.insert("cards", Map.of("iccid", iccid, "operator_id", operator, "agent_id", owner,
            "base_product_id", product, "package_capacity", 1024, "capacity_unit", "MB", "status", "active"));
        long stock = db.insert("sim_card_inventories", Map.of("card_id", card, "supplier_id", supplier,
            "carrier_account_id", account, "billing_mode", "prepay"));
        long customerCard = db.insert("agent_sim_cards", Map.of("sim_inventory_id", stock, "iccid", iccid,
            "agent_id", owner, "base_product_id", product));
        var outsider = new Actor(other, "client", marker, marker, "", Map.of());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(outsider,null,List.of()));
        assertEquals(0, ((Number) ((Map<?, ?>) membership.products(1, marker)).get("total")).intValue());
        assertThrows(Api.Failure.class, () -> membership.available(pool, 1, null));
        assertThrows(Api.Failure.class, () -> membership.assign(pool, Map.of("card_ids", List.of(card))));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(client, null, List.of()));
        assertEquals(1, ((Number) ((Map<?, ?>) membership.available(pool, 1, iccid)).get("total")).intValue());
        assertThrows(Api.Failure.class, () -> membership.assign(pool, Map.of("card_ids", List.of(card, Long.MAX_VALUE))));
        assertNull(db.one("SELECT agent_pool_id FROM cards WHERE id=:id", Map.of("id", card)).get("agent_pool_id"));
        db.update("UPDATE cards SET package_capacity=1023 WHERE id=:id", Map.of("id", card));
        assertThrows(Api.Failure.class, () -> membership.assign(pool, Map.of("card_ids", List.of(card))));
        db.update("UPDATE cards SET package_capacity=1024 WHERE id=:id", Map.of("id", card));
        membership.assign(pool, Map.of("card_ids", List.of(card)));
        membership.assign(pool, Map.of("card_ids", List.of(card)));
        assertEquals(pool, db.one("SELECT agent_pool_id FROM cards WHERE id=:id", Map.of("id", card)).get("agent_pool_id"));
        assertEquals(pool, db.one("SELECT agent_pool_id FROM agent_sim_cards WHERE id=:id", Map.of("id", customerCard)).get("agent_pool_id"));
        assertEquals(1L, db.one("SELECT total_cards FROM agent_traffic_pools WHERE id=:id", Map.of("id", pool)).get("total_cards"));
        assertEquals(1L, db.one("SELECT total_cards FROM pool_usage_snapshots WHERE pool_id=:id", Map.of("id", pool)).get("total_cards"));
      } finally {
        connection.rollback();
        SecurityContextHolder.clearContext();
      }
    }
  }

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
        var pools = new ClientPoolsController(db, new PoolUsageSnapshots(db));
        var expiry = new ClientExpiryController(db);
        var month = YearMonth.now(ZoneId.of("Asia/Shanghai")).atDay(1).atStartOfDay();
        db.update("UPDATE cards SET expire_time=:expire WHERE id=:id", Map.of("expire", month.plusMonths(1), "id", card));
        var expirySummary = (Map<String,Object>) ((Map<String,Object>) expiry.summary()).get("data");
        assertEquals(List.of(1L, 0L, 0L), expirySummary.get("levels"));
        assertEquals(1, ((Number)((Map<String,Object>)expiry.list(1,20,1)).get("total")).intValue());
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(expiry.export(1).getBody()))) {
          assertEquals(1, workbook.getSheetAt(0).getLastRowNum());
          assertEquals(iccid, workbook.getSheetAt(0).getRow(1).getCell(0).getStringCellValue());
        }
        assertEquals(0, ((Number)((Map<String,Object>)expiry.list(1,20,2)).get("total")).intValue());
        db.update("UPDATE cards SET expire_time=:expire WHERE id=:id", Map.of("expire", month, "id", card));
        assertEquals(0, ((Number)((Map<String,Object>)expiry.list(1,20,null)).get("total")).intValue());
        db.update("UPDATE cards SET expire_time=:expire WHERE id=:id", Map.of("expire", month.plusMonths(1).plusSeconds(1), "id", card));
        assertEquals(1, ((Number)((Map<String,Object>)expiry.list(1,20,2)).get("total")).intValue());
        db.update("UPDATE base_products SET billing_mode='after_pay' WHERE id=:id", Map.of("id", product));
        assertEquals(0, ((Number)((Map<String,Object>)expiry.list(1,20,null)).get("total")).intValue());
        db.update("UPDATE base_products SET billing_mode='预付' WHERE id=:id", Map.of("id", product));
        var poolList = (Map<String, Object>) pools.list(1, 20, "客户共享");
        assertEquals(1, ((Number) poolList.get("total")).intValue());
        var poolRow = ((List<Map<String, Object>>) poolList.get("items")).getFirst();
        assertEquals("客户共享池", poolRow.get("pool_name"));
        assertEquals(1, ((Number) poolRow.get("total_cards")).intValue());
        assertEquals(new BigDecimal("999.00"), poolRow.get("actual_capacity_mb"));
        assertEquals(new BigDecimal("128.25"), poolRow.get("topup_capacity_mb"));
        // A card kept suspended for the whole month does not contribute usage or capacity.
        long kept = db.insert("cards", Map.of("iccid", "K" + iccid.substring(1), "operator_id", operator,
            "agent_id", owner, "agent_pool_id", pool, "status", "suspend_keep", "keep_number_start_at", "2000-01-01 00:00:00",
            "package_capacity", 10, "capacity_unit", "GB", "flow_used", 500));
        db.update("UPDATE pool_usage_snapshots SET computed_at=DATE_SUB(NOW(), INTERVAL 301 SECOND) WHERE pool_id=:id", Map.of("id",pool));
        poolRow = ((List<Map<String, Object>>) ((Map<String,Object>) pools.list(1,20,"客户共享")).get("items")).getFirst();
        assertEquals(1, ((Number) poolRow.get("total_cards")).intValue());
        assertEquals(new BigDecimal("999.00"), poolRow.get("actual_capacity_mb"));
        db.update("UPDATE cards SET keep_number_start_at=NOW(), status='active',package_capacity=1,capacity_unit=' GB ',flow_used=200 WHERE id=:id",Map.of("id",kept));
        db.update("UPDATE pool_usage_snapshots SET month='2000-01' WHERE pool_id=:id",Map.of("id",pool));
        poolRow = ((List<Map<String, Object>>) ((Map<String,Object>) pools.list(1,20,"客户共享")).get("items")).getFirst();
        assertEquals(2, ((Number) poolRow.get("total_cards")).intValue());
        assertEquals(new BigDecimal("2023.00"), poolRow.get("actual_capacity_mb"));
        assertEquals(new BigDecimal("200.00"), poolRow.get("used_capacity_mb"));
        assertEquals(new BigDecimal("1951.25"), poolRow.get("remaining_capacity_mb"));
        assertEquals(1, ((Number) ((Map<String, Object>) pools.cards(pool, 1, 20, iccid)).get("total")).intValue());
        var poolCard = ((List<Map<String,Object>>) ((Map<String,Object>) pools.cards(pool, 1, 20, iccid)).get("items")).getFirst();
        assertEquals(0, ((Number)poolCard.get("customer_used_mb")).intValue());
        assertEquals(new BigDecimal("2688.25"), new BigDecimal(poolCard.get("cycle_remaining").toString()).setScale(2));
        assertEquals(0, ((Number) ((Map<String, Object>) pools.cards(pool, 1, 20, "9999")).get("total")).intValue());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new Actor(outsider, "client", "other", "other", "", Map.of()), null, List.of()));
        assertEquals(0, ((Number)((Map<String,Object>)expiry.list(1,20,null)).get("total")).intValue());
        assertEquals(0, ((Number) ((Map<String, Object>) pools.list(1, 20, "客户共享")).get("total")).intValue());
        assertThrows(Api.Failure.class, () -> pools.cards(pool, 1, 20, null));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(client, null, List.of()));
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
        assertEquals("停机", row.get("status"));
        assertEquals("停机", row.get("online_status"));
        assertEquals("停机", row.get("carrier_network_status"));
        var detail = (Map<String, Object>) ((Map<String, Object>) controller.detail(card)).get("data");
        assertEquals(row.get("iccid"), detail.get("iccid"));
        assertEquals(row.get("status"), detail.get("status"));
        assertNull(detail.get("purchase_order"));
        assertEquals(false, detail.get("activation_pending"));
        assertThrows(Api.Failure.class, () -> controller.detail(hidden));
        assertEquals(0, ((Number) ((Map<String, Object>) controller.list(1, 20, "X" + iccid.substring(1), null, null)).get("total")).intValue());
        // A missing customer activation date stays unknown; an upstream date cannot replace it.
        db.update("UPDATE cards SET topup_month='2000-01',current_holder_agent_id=NULL,customer_activate_time=NULL WHERE id=:id", Map.of("id", card));
        row = (Map<String, Object>) ((Map<String, Object>) controller.detail(card)).get("data");
        assertEquals(0, ((Number) row.get("current_topup")).intValue());
        assertEquals("当前单位", row.get("current_holder_name"));
        assertNull(row.get("activation_time"));
        // Linked allocation data supplies legacy opening/network values when card values are absent.
        long supplier = db.insert("suppliers", Map.of("name", marker, "code", marker));
        long account = db.insert("carrier_accounts", Map.of("name", marker, "supplier_id", supplier, "carrier_type", "移动"));
        long stock = db.insert("sim_card_inventories", Map.of("card_id", card, "supplier_id", supplier, "carrier_account_id", account, "billing_mode", "预付"));
        db.insert("agent_sim_cards", Map.of("iccid", iccid, "sim_inventory_id", stock, "agent_id", owner, "allocated_at", "2026-10-01 12:00:00", "network_status", "在用"));
        db.update("UPDATE cards SET customer_open_card_date=NULL,carrier_card_status='' WHERE id=:id", Map.of("id", card));
        row = (Map<String, Object>) ((Map<String, Object>) controller.detail(card)).get("data");
        assertEquals(LocalDateTime.of(2026, 10, 1, 12, 0), row.get("customer_open_card_date"));
        assertEquals("正常", row.get("online_status"));
        assertEquals("已激活", row.get("status"));
        for (var entry : Map.of("可测试", "正常", "已激活", "正常", "手动断网", "停机", "到期断网", "停机", "停机保号", "停机").entrySet()) {
          db.update("UPDATE agent_sim_cards SET network_status=:network WHERE iccid=:iccid", Map.of("network", entry.getKey(), "iccid", iccid));
          var listed = (Map<String,Object>) ((List<?>) ((Map<?,?>) controller.list(1,20,iccid,null,null)).get("items")).getFirst();
          var detailed = (Map<String,Object>) ((Map<?,?>) controller.detail(card)).get("data");
          assertEquals(entry.getValue(), listed.get("online_status"));
          assertEquals(entry.getValue(), detailed.get("online_status"));
        }
        var options = (Map<String,Object>) ((Map<String,Object>) controller.options()).get("data");
        assertTrue(((List<Map<String,Object>>) options.get("carriers")).stream().anyMatch(x -> "中国移动".equals(x.get("name"))));
        assertEquals(1, ((Number)((Map<String,Object>)controller.list(1,20,iccid,null,null,Map.of("carrier","中国移动"))).get("total")).intValue());
        assertEquals(0, ((Number)((Map<String,Object>)controller.list(1,20,iccid,null,null,Map.of("carrier","不存在"))).get("total")).intValue());
        db.update("UPDATE cards SET status='testable' WHERE id=:id",Map.of("id",card));
        var requests = new ClientActivationController(db,new Audit(db),new CardCustomerDates(db,new AdminCardList(db,new com.fasterxml.jackson.databind.ObjectMapper())));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new Actor(outsider, "client", "other", "other", "", Map.of()), null, List.of()));
        assertThrows(Api.Failure.class, () -> requests.create(card));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(client, null, List.of()));
        long oldRequest = db.insert("client_activation_requests", Map.of("card_id",card,"agent_id",owner));
        requests.create(card);
        var activated = db.one("SELECT status,customer_activate_time,customer_activate_time_manual,expire_time,activate_time FROM cards WHERE id=:id",Map.of("id",card));
        assertEquals("active", activated.get("status"));
        assertEquals(true, activated.get("customer_activate_time_manual"));
        var activation = (LocalDateTime) activated.get("customer_activate_time");
        assertNotNull(activation);
        assertEquals(YearMonth.from(activation).plusMonths(1).atDay(1).atStartOfDay().minusSeconds(1), activated.get("expire_time"));
        assertEquals(LocalDateTime.of(2026, 1, 2, 0, 0), activated.get("activate_time"));
        assertEquals("handled", db.one("SELECT status FROM client_activation_requests WHERE id=:id",Map.of("id",oldRequest)).get("status"));
        assertThrows(Api.Failure.class, () -> requests.create(card));
      } finally {
        connection.rollback();
      }
    } finally {
      SecurityContextHolder.setContext(previous);
    }
  }
}
