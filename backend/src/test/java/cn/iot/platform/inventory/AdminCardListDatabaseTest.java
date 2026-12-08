package cn.iot.platform.inventory;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@EnabledIfEnvironmentVariable(named = "IOT_INBOUND_DB_TESTS", matches = "true")
class AdminCardListDatabaseTest {
  @SuppressWarnings("unchecked")
  @Test
  void joinedFieldsFiltersImportsAndExportRespectCustomerCarrierBoundaries() throws Exception {
    String url = System.getenv("DB_URL");
    assertTrue(url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    var actor = new Actor(1, "admin", "test", "test", "SUPER_ADMIN", Map.of());
    var previous = SecurityContextHolder.getContext();
    SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken(actor, null, List.of()));
    try (var connection =
        DriverManager.getConnection(
            url, System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"))) {
      connection.setAutoCommit(false);
      try {
        var db =
            new Db(
                new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
        var mapper = new ObjectMapper();
        var service = new AdminCardList(db, mapper);
        var originalManualSummary = service.manualSummary(actor);
        var imports = new CardListImports(db, new Audit(db), new CardCustomerDates(db, service));
        var controller = new AdminCardController(service, imports, db);
        String marker = "card_list_" + UUID.randomUUID().toString().substring(0, 8),
            iccid =
                "8986"
                    + String.format(
                        "%016d", Math.floorMod(System.nanoTime(), 10_000_000_000_000_000L)),
            phone = "106" + iccid.substring(7, 17),
            imsi = "460" + iccid.substring(8, 20);
        long
            agent =
                db.insert("agents", Map.of("name", marker, "agent_level", 1, "path", "/" + marker)),
            supplier = db.insert("suppliers", Map.of("name", marker, "code", marker));
        long account =
            db.insert(
                "carrier_accounts",
                Map.of("name", marker, "supplier_id", supplier, "carrier_type", "移动"));
        long upstream =
            db.insert(
                "carrier_products",
                Map.of(
                    "name", "运营商产品" + marker, "carrier_account_id", account, "billing_mode", "预付"));
        var product =
            new HashMap<String, Object>(
                Map.of(
                    "name",
                    "客户套餐" + marker,
                    "carrier_type",
                    "移动",
                    "traffic_property",
                    "国内",
                    "user_business_type",
                    "物联网",
                    "service_cycle",
                    12,
                    "billing_mode",
                    "prepay",
                    "sharing_type",
                    "shared",
                    "package_capacity",
                    2.5,
                    "capacity_unit",
                    "GB"));
        long bp = db.insert("base_products", product);
        long operator =
            db.insert(
                "operator_configs",
                Map.of("name", "移动", "code", marker, "adapter_class", "cmcc", "config", "{}"));
        long card =
            db.insert(
                "cards",
                Map.of(
                    "iccid",
                    iccid,
                    "msisdn",
                    phone,
                    "imsi",
                    imsi,
                    "operator_id",
                    operator,
                    "agent_id",
                    agent,
                    "status",
                    "pending",
                    "flow_used",
                    123.45,
                    "customer_flow_used",
                    0,
                    "renewed_months",
                    2));
        db.update(
            "UPDATE cards SET"
                + " carrier_card_status='停机',open_date='2026-01-02',activate_time='2026-02-03',carrier_status_changed_at='2026-11-01"
                + " 12:34:56',group_name=:marker,pretty_number='888_%',disconnect_manual_state='pending',reconnect_manual_state='rejected'"
                + " WHERE id=:id",
            Map.of("marker", marker, "id", card));
        db.update("UPDATE cards SET status='pre_cancelled',status_changed_at=NULL,expire_time=DATE_SUB(NOW(), INTERVAL 4 MONTH) WHERE id=:id", Map.of("id",card));
        assertEquals(((Number)originalManualSummary.get("pre_cancelled_matured")).longValue()+1,
            ((Number)service.manualSummary(actor).get("pre_cancelled_matured")).longValue());
        var maturedRows = (Map<String,Object>)service.list(actor, 1, 20, Map.of("pre_cancelled_matured","1","keyword",iccid));
        assertEquals(1, ((Number)maturedRows.get("total")).intValue());
        db.update("UPDATE cards SET status_changed_at=NOW() WHERE id=:id", Map.of("id",card));
        assertEquals(originalManualSummary.get("pre_cancelled_matured"),service.manualSummary(actor).get("pre_cancelled_matured"));
        db.update("UPDATE cards SET status='pending',status_changed_at=NULL,expire_time=NULL WHERE id=:id", Map.of("id",card));
        var manualSummary = service.manualSummary(actor);
        assertEquals(((Number)originalManualSummary.get("pending")).longValue()+1,
            ((Number)manualSummary.get("pending")).longValue());
        assertEquals(((Number)originalManualSummary.get("reconnect_rejected")).longValue()+1,
            ((Number)manualSummary.get("reconnect_rejected")).longValue());
        var reminders = (List<Map<String,Object>>)manualSummary.get("reminders");
        assertTrue(reminders.stream().anyMatch(r -> "/admin/cards?disconnect_state=pending".equals(r.get("target_route"))));
        var summaryDenied = new Actor(2,"admin","limited","Limited","STAFF",Map.of());
        assertThrows(Api.Failure.class, () -> service.manualSummary(summaryDenied));
        db.update("UPDATE cards SET deleted_at=NOW(6) WHERE id=:id", Map.of("id",card));
        assertEquals(originalManualSummary.get("pending"),service.manualSummary(actor).get("pending"));
        db.update("UPDATE cards SET deleted_at=NULL WHERE id=:id", Map.of("id",card));
        db.insert(
            "group_unit_mappings", Map.of("group_name", marker, "unit_name", "管理单位" + marker));
        long stock =
            db.insert(
                "sim_card_inventories",
                Map.of(
                    "billing_mode",
                    "预付",
                    "card_id",
                    card,
                    "supplier_id",
                    supplier,
                    "carrier_account_id",
                    account,
                    "carrier_product_id",
                    upstream,
                    "test_months",
                    0,
                    "silence_period",
                    6,
                    "inbound_time",
                    "2026-12-03 23:59:59"));
        var missingFilter = Map.of("carrier_status_missing", "1", "keyword", iccid);
        assertEquals(0L, ((Map<?, ?>) service.list(actor, 1, 20, missingFilter)).get("total"));
        db.update("UPDATE cards SET carrier_card_status=NULL WHERE id=:id", Map.of("id", card));
        assertEquals(1L, ((Map<?, ?>) service.list(actor, 1, 20, missingFilter)).get("total"));
        assertEquals(
            ((Number) originalManualSummary.get("carrier_status_missing")).longValue() + 1,
            service.manualSummary(actor).get("carrier_status_missing"));
        db.update("UPDATE cards SET status='cancelled' WHERE id=:id", Map.of("id", card));
        assertEquals(0L, ((Map<?, ?>) service.list(actor, 1, 20, missingFilter)).get("total"));
        db.update("UPDATE cards SET status='pending',carrier_card_status='停机',"
            + "disconnect_fail_last_at=NOW(6),disconnect_manual_by=:marker WHERE id=:id",
            Map.of("id", card, "marker", marker));
        var ledger = service.detail(actor, card);
        assertNotNull(ledger.get("disconnect_fail_last_at"));
        assertEquals(marker, ledger.get("disconnect_manual_by"));
        long filterBatch =
            db.insert(
                "inventory_batches",
                Map.of(
                    "batch_no",
                    marker + "%_批次",
                    "supplier_id",
                    supplier,
                    "carrier_account_id",
                    account,
                    "carrier_product_id",
                    upstream,
                    "billing_mode",
                    "预付",
                    "service_cycle",
                    "自然月",
                    "open_card_date",
                    "2026-12-01",
                    "total_count",
                    1));
        db.update(
            "UPDATE sim_card_inventories SET batch_id=:batch WHERE id=:id",
            Map.of("batch", filterBatch, "id", stock));
        var inventoryController = new CardController(db);
        for (var entry :
            Map.of("supplier_name", marker, "carrier_account_name", marker, "batch_no", "%_批次")
                .entrySet()) {
          var matched =
              (Map<String, Object>)
                  inventoryController.inventory(
                      1, 20, null, null, null, "history", Map.of(entry.getKey(), entry.getValue()));
          assertEquals(1, ((Number) matched.get("total")).intValue(), entry.getKey());
          var missing =
              (Map<String, Object>)
                  inventoryController.inventory(
                      1, 20, null, null, null, "history", Map.of(entry.getKey(), marker + "错误"));
          assertEquals(0, ((Number) missing.get("total")).intValue(), entry.getKey());
        }
        db.insert(
            "agent_sim_cards",
            Map.of(
                "sim_inventory_id",
                stock,
                "agent_id",
                agent,
                "iccid",
                iccid,
                "base_product_id",
                bp,
                "network_status",
                "客户断网",
                "allocated_at",
                "2026-12-01 12:00:00"));
        long order =
            db.insert(
                "purchase_orders",
                Map.of(
                    "order_no", marker, "agent_id", agent, "total_quantity", 1, "total_amount", 0));
        long alloc =
            db.insert(
                "allocation_records",
                Map.of(
                    "batch_no",
                    marker,
                    "order_id",
                    order,
                    "project_no",
                    "sub-one",
                    "total_count",
                    1,
                    "success_count",
                    1));
        db.update(
            "UPDATE purchase_orders SET projects=:projects WHERE id=:id",
            Map.of(
                "id",
                order,
                "projects",
                mapper.writeValueAsString(
                    List.of(
                        Map.of(
                            "period_count",
                            2,
                            "sub_projects",
                            List.of(
                                Map.of(
                                    "sub_no",
                                    "sub-one",
                                    "allocation_id",
                                    alloc,
                                    "project_config",
                                    Map.of(
                                        "test_period",
                                        3,
                                        "silence_months",
                                        3,
                                        "customer_open_card_date",
                                        "2026-10-29"))))))));
        db.insert(
            "allocation_details",
            Map.of(
                "allocation_id",
                alloc,
                "sim_inventory_id",
                stock,
                "iccid",
                iccid,
                "agent_id",
                agent,
                "status",
                "成功"));
        var row = service.detail(actor, card);
        assertEquals(39, AdminCardList.COLUMNS.size());
        assertEquals("运营商产品" + marker, row.get("g2_package"));
        assertEquals("客户套餐" + marker, row.get("g3_package"));
        assertEquals("停机", row.get("g2_status"));
        assertEquals("停机", row.get("g3_status"));
        assertEquals("未核查", row.get("g2_frozen"));
        assertEquals("停机", row.get("g3_online"));
        assertNull(row.get("g2_comm_status"));
        assertEquals(2560, ((Number) row.get("monthly_capacity_mb")).intValue());
        assertEquals("本月已用流量", AdminCardList.COLUMNS.stream().filter(c -> c.key().equals("g3_flow")).findFirst().orElseThrow().title());
        for (var entry : Map.of("可测试", "正常", "已激活", "正常", "手动断网", "停机", "到期断网", "停机", "停机保号", "停机").entrySet()) {
          db.update("UPDATE agent_sim_cards SET network_status=:status WHERE iccid=:iccid", Map.of("status", entry.getKey(), "iccid", iccid));
          assertEquals(entry.getValue(), service.detail(actor, card).get("g3_online"));
          var pageResult = (Map<String,Object>) service.list(actor, 1, 20, Map.of("keyword", iccid));
          assertEquals(entry.getValue(), ((List<Map<String,Object>>) pageResult.get("items")).getFirst().get("g3_online"));
        }
        db.update("UPDATE cards SET communication_status='关闭' WHERE id=:id", Map.of("id", card));
        db.update("UPDATE agent_sim_cards SET network_status='可测试' WHERE iccid=:iccid", Map.of("iccid", iccid));
        assertEquals("停机", service.detail(actor, card).get("g3_online"));
        assertEquals("停机", service.detail(actor, card).get("g2_comm_status"));
        db.update("UPDATE cards SET communication_status='' WHERE id=:id", Map.of("id", card));
        db.update("UPDATE agent_sim_cards SET network_status='手动断网' WHERE iccid=:iccid", Map.of("iccid", iccid));
        assertEquals("管理单位" + marker, row.get("group_unit_name"));
        assertEquals("2026-10-29", row.get("g3_open"));
        assertEquals(3, ((Number) row.get("g3_test")).intValue());
        assertEquals(0, ((Number) row.get("g3_flow")).intValue());
        assertNull(row.get("card_separate"));
        assertEquals("待人工确认", row.get("g2_disconnect_state"));
        assertEquals("不处理", row.get("g2_reconnect_state"));
        var f =
            new HashMap<String, String>(
                Map.of(
                    "keyword",
                    imsi,
                    "supplier_id",
                    Long.toString(supplier),
                    "status",
                    "paused",
                    "carrier_status",
                    "停机",
                    "pretty_number",
                    "_%",
                    "frozen_status",
                    "none",
                    "disconnect_state",
                    "pending",
                    "inbound_time_from",
                    "2026-12-03",
                    "inbound_time_to",
                    "2026-12-03"));
        assertEquals(1, service.matching(actor, f, 10).size());
        f.put("inbound_time_from", "2026-12-04");
        assertThrows(Api.Failure.class, () -> service.matching(actor, f, 10));
        f.remove("inbound_time_to");
        assertTrue(service.matching(actor, f, 10).isEmpty());
        var items =
            List.<Map<String, Object>>of(
                Map.of("identifier", phone, "value", "2026-11-01"),
                Map.of("identifier", iccid, "value", "2026-11-02"),
                Map.of("identifier", imsi, "value", "2999-01-01"),
                Map.of("identifier", "12345678901234567890", "value", "2026-01-01"));
        var preview =
            (Map<String, Object>)
                ((Map<String, Object>) imports.apply(actor, "activate_time", items, false))
                    .get("data");
        assertEquals(1, preview.get("matched"));
        assertEquals(2, ((List<?>) preview.get("invalid")).size());
        assertEquals(1, ((List<?>) preview.get("duplicates")).size());
        assertNull(service.detail(actor, card).get("g3_activate"));
        imports.apply(actor, "activate_time", items, true);
        row = service.detail(actor, card);
        assertEquals(LocalDateTime.of(2026, 11, 2, 0, 0), row.get("g3_activate"));
        assertEquals(LocalDateTime.of(2028, 12, 31, 23, 59, 59), row.get("g3_expire"));
        assertEquals(LocalDateTime.of(2026, 2, 3, 0, 0), row.get("g2_activate"));
        assertEquals("停机", row.get("g3_status"));
        imports.apply(
            actor, "open_date", List.of(Map.of("identifier", iccid, "value", "2026-01-01")), true);
        assertEquals(
            LocalDateTime.of(2026, 11, 2, 0, 0), service.detail(actor, card).get("g3_activate"));
        var bytes =
            controller
                .export(
                    Map.of(
                        "filters",
                        Map.of("keyword", iccid),
                        "columns",
                        List.of("iccid", "g3_activate")))
                .getBody();
        try (var book = new XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))) {
          assertEquals(iccid, book.getSheetAt(0).getRow(1).getCell(0).getStringCellValue());
          var sheet = book.getSheetAt(0);
          assertEquals(AdminCardList.COLUMNS.size(), sheet.getRow(0).getLastCellNum());
          int activation = java.util.stream.IntStream.range(0, AdminCardList.COLUMNS.size()).filter(i -> AdminCardList.COLUMNS.get(i).key().equals("g3_activate")).findFirst().orElseThrow();
          assertEquals("客户卡激活时间", sheet.getRow(0).getCell(activation).getStringCellValue());
          assertEquals("2026-11-02 00:00:00", sheet.getRow(1).getCell(activation).getStringCellValue());
        }
        var dates = new CardCustomerDates(db, service);
        var periods = new CardPeriods(db, new Audit(db), dates);
        var manualEnd = LocalDateTime.of(2028, 10, 31, 23, 59, 59);
        assertEquals(1, periods.update(actor, Map.of("iccids", List.of(iccid),
            "opening", "2026-02-01T08:15:00", "ending", manualEnd.toString())).get("updated"));
        dates.recalculate(List.of(card), false);
        assertEquals(LocalDateTime.of(2026, 2, 1, 8, 15), service.detail(actor, card).get("g3_open"));
        assertEquals(manualEnd, service.detail(actor, card).get("g3_expire"));
        var outsider = new Actor(agent + 100000, "client", "test", "test", "CLIENT", Map.of());
        assertThrows(Api.Failure.class, () -> periods.update(outsider,
            Map.of("iccids", List.of(iccid), "opening", "2026-02-01T08:00:00")));
        var auth = SecurityContextHolder.getContext();
        var adminAuthentication = auth.getAuthentication();
        var client = new Actor(agent, "client", "test", "test", "CLIENT", Map.of());
        auth.setAuthentication(new UsernamePasswordAuthenticationToken(client, null, List.of()));
        try {
          var clientCards = new CardController(db);
          var clientActivation = new ClientActivationController(db, new Audit(db), new CardCustomerDates(db, service));
          var detail = (Map<String, Object>) ((Map<?, ?>) clientCards.detail(card)).get("data");
          assertEquals("停机", detail.get("status"));
          assertEquals(1, ((Number) ((Map<?, ?>) clientCards.list(1, 20, iccid, "paused", null)).get("total")).intValue());
          assertThrows(Api.Failure.class, () -> clientActivation.create(card));
          db.update("UPDATE cards SET carrier_card_status=' testable ',customer_activate_time_manual=0 WHERE id=:id", Map.of("id", card));
          assertEquals("可测试", ((Map<?, ?>) ((Map<?, ?>) clientCards.detail(card)).get("data")).get("status"));
          assertEquals("可测试", service.detail(actor, card).get("g3_status"));
          clientActivation.create(card);
          assertThrows(Api.Failure.class, () -> clientActivation.create(card));
        } finally {
          auth.setAuthentication(adminAuthentication);
        }
        db.update("UPDATE base_products SET billing_mode='after_pay' WHERE id=:id", Map.of("id", bp));
        dates.rollPostpaidCycles();
        var currentCycleEnd = CardCustomerDates.monthEnd(
            LocalDateTime.now(ZoneId.of("Asia/Shanghai")), 1);
        assertEquals(currentCycleEnd, service.detail(actor, card).get("g3_expire"));
        assertThrows(Api.Failure.class, () -> periods.update(actor,
            Map.of("iccids", List.of(iccid), "ending", currentCycleEnd.plusMonths(1).toString())));
        var denied = new Actor(2, "admin", "test", "test", "ADMIN", Map.of());
        assertThrows(Api.Failure.class, () -> service.list(denied, 1, 20, Map.of()));
        assertThrows(
            Api.Failure.class,
            () ->
                imports.apply(
                    denied,
                    "pretty_number",
                    List.of(Map.of("identifier", iccid, "value", "888")),
                    true));
      } finally {
        connection.rollback();
      }
    } finally {
      SecurityContextHolder.setContext(previous);
    }
  }

  @Test
  void remainingUsesNaturalMonthBoundary() {
    assertEquals(
        "本月到期",
        AdminCardList.remaining(LocalDateTime.of(2027, 1, 1, 0, 0), LocalDate.of(2026, 12, 4)));
    assertEquals(
        "1个月",
        AdminCardList.remaining(LocalDateTime.of(2027, 1, 15, 12, 0), LocalDate.of(2026, 12, 4)));
  }
}
