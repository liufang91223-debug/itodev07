package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.sql.DriverManager;
import java.time.LocalDateTime;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

@EnabledIfEnvironmentVariable(named = "IOT_POOL_DB_TESTS", matches = "true")
class CarrierTrafficPoolsDatabaseTest {
  private MockMultipartFile workbook(String... iccids) throws Exception {
    try (var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
      var sheet = book.createSheet();
      var header = sheet.createRow(0);
      header.createCell(0).setCellValue("无关字段");
      header.createCell(1).setCellValue("ICCID");
      for (int i = 0; i < iccids.length; i++) {
        var row = sheet.createRow(i + 1);
        row.createCell(0).setCellFormula("1/0");
        row.createCell(1).setCellValue(iccids[i]);
      }
      book.write(out);
      return new MockMultipartFile("file", "cards.xlsx", "", out.toByteArray());
    }
  }

  @SuppressWarnings("unchecked")
  private List<Map<String, Object>> items(Map<String, Object> result) {
    return (List<Map<String, Object>>) result.get("items");
  }

  @Test
  void filtersPoolsAndMembersAndAggregatesOnlyLiveCardsWithMysql() throws Exception {
    String url = System.getenv("DB_URL");
    assertTrue(
        url != null
            && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"),
        "Requires an isolated *_verify_* database");
    try (var connection =
        DriverManager.getConnection(
            url, System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"))) {
      connection.setAutoCommit(false);
      try {
        var db =
            new Db(
                new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
        var service = new CarrierTrafficPools(db, new Audit(db));
        var viewer =
            new Actor(
                1,
                "admin",
                "pool-viewer",
                "Viewer",
                "OPERATOR",
                Map.of("/carrier_traffic_pools", Map.of("view", true, "export", true)));
        String marker = "pool_test_" + UUID.randomUUID().toString().substring(0, 8);
        long supplier = db.insert("suppliers", Map.of("name", marker, "code", marker));
        long account =
            db.insert(
                "carrier_accounts",
                Map.of("name", marker + "账户", "supplier_id", supplier, "carrier_type", "移动"));
        long operator =
            db.insert(
                "operator_configs",
                Map.of("name", marker, "code", marker, "adapter_class", "cmcc", "config", "{}"));
        long pool =
            db.insert(
                "carrier_traffic_pools",
                Map.of(
                    "name",
                    marker,
                    "pool_code",
                    marker + "-A",
                    "supplier_id",
                    supplier,
                    "carrier_account_id",
                    account,
                    "capacity",
                    1024));
        long otherPool =
            db.insert(
                "carrier_traffic_pools",
                Map.of(
                    "name",
                    marker + "other",
                    "pool_code",
                    marker + "-B",
                    "supplier_id",
                    supplier,
                    "carrier_account_id",
                    account,
                    "capacity",
                    2048,
                    "status",
                    "已停用"));
        String number =
            "8986"
                + String.format("%016d", Math.floorMod(System.nanoTime(), 10_000_000_000_000_000L));
        db.insert(
            "cards",
            Map.of(
                "operator_id",
                operator,
                "pool_id",
                pool,
                "iccid",
                number,
                "msisdn",
                "1064000000001",
                "flow_used",
                new BigDecimal("12.34"),
                "customer_flow_used",
                new BigDecimal("10.00")));
        db.insert(
            "cards",
            Map.of(
                "operator_id",
                operator,
                "pool_id",
                pool,
                "msisdn",
                "1064000000002",
                "flow_used",
                new BigDecimal("2.66")));
        db.insert(
            "cards",
            Map.of(
                "operator_id",
                operator,
                "pool_id",
                pool,
                "flow_used",
                99999,
                "deleted_at",
                LocalDateTime.now()));
        db.insert("cards", Map.of("operator_id", operator, "pool_id", otherPool, "flow_used", 888));
        db.update(
            "UPDATE carrier_traffic_pools SET remote_usage_mb=256,remote_card_count=3 WHERE id=:id",
            Map.of("id", pool));
        db.insert(
            "carrier_products",
            Map.of("name", marker + "资费", "carrier_account_id", account, "traffic_pool_id", pool));
        db.insert(
            "card_monthly_usage",
            Map.of(
                "iccid",
                number,
                "agent_id",
                0,
                "usage_month",
                java.time.LocalDate.now(CmccClient.ZONE)
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM")),
                "flow_used_mb",
                new BigDecimal("7.25")));

        var first = service.list(viewer, 1, 1, marker, null, supplier, account);
        assertEquals(2L, first.get("total"));
        assertEquals(otherPool, ((Number) items(first).getFirst().get("id")).longValue());
        var result = service.list(viewer, 2, 1, marker, null, supplier, account);
        var row = items(result).getFirst();
        assertEquals(marker, row.get("supplier_name"));
        assertEquals(marker + "账户", row.get("carrier_account_name"));
        assertEquals(2L, row.get("card_count"));
        assertEquals(0, new BigDecimal("15").compareTo((BigDecimal) row.get("operator_usage")));
        assertEquals(0, new BigDecimal("12.66").compareTo((BigDecimal) row.get("customer_usage")));
        assertEquals(3, ((Number) row.get("member_count")).intValue());
        assertEquals("carrier", row.get("member_count_source"));
        assertEquals(0, new BigDecimal("768").compareTo((BigDecimal) row.get("remaining_mb")));
        assertEquals(0, new BigDecimal("25").compareTo((BigDecimal) row.get("usage_rate")));
        assertEquals(marker + "资费", row.get("tariff_display"));
        assertEquals(0, new BigDecimal("7.25").compareTo((BigDecimal) row.get("monthly_usage")));
        assertEquals(1, ((Number) row.get("monthly_record_count")).intValue());
        var editor =
            new Actor(
                1,
                "admin",
                "editor",
                "Editor",
                "OPERATOR",
                Map.of("/carrier_traffic_pools", Map.of("view", true, "edit", true)));
        assertEquals(
            403,
            assertThrows(
                    Api.Failure.class, () -> service.update(viewer, pool, Map.of("status", "正常")))
                .status);
        service.update(
            editor,
            pool,
            Map.of(
                "tariff_name",
                "手工资费",
                "capacity",
                "2048.25",
                "oversell_ratio_book",
                "1.25",
                "oversell_ratio_pool",
                "1.15",
                "status",
                "正常"));
        var saved = (Map<String, Object>) service.detail(viewer, pool).get("data");
        assertEquals("手工资费", saved.get("tariff_display"));
        assertEquals(
            0, new BigDecimal("1792.25").compareTo((BigDecimal) saved.get("remaining_mb")));
        for (var bad :
            List.of(
                Map.<String, Object>of("capacity", "-1"),
                Map.<String, Object>of("capacity", "1.001"),
                Map.<String, Object>of("oversell_ratio_book", 1000),
                Map.<String, Object>of("status", "无效"),
                Map.<String, Object>of("remote_usage_mb", 0)))
          assertEquals(
              400, assertThrows(Api.Failure.class, () -> service.update(editor, pool, bad)).status);
        db.update(
            "UPDATE carrier_traffic_pools SET remote_unlimited=1 WHERE id=:id", Map.of("id", pool));
        var unlimited = (Map<String, Object>) service.detail(viewer, pool).get("data");
        assertNull(unlimited.get("remaining_mb"));
        assertNull(unlimited.get("usage_rate"));
        var noData = (Map<String, Object>) service.detail(viewer, otherPool).get("data");
        assertNull(noData.get("monthly_usage"));
        assertNull(noData.get("remaining_mb"));
        assertEquals("local", noData.get("member_count_source"));
        assertEquals(1L, service.list(viewer, 1, 20, marker, "正常", null, null).get("total"));
        assertEquals(1L, service.list(viewer, 1, 20, marker + "-B", null, null, null).get("total"));
        assertEquals(
            0L, service.list(viewer, 1, 20, marker, null, supplier + 999999, null).get("total"));
        assertEquals(0L, service.list(viewer, 1, 20, "' OR 1=1 --", null, null, null).get("total"));
        assertEquals(1, service.export(viewer, marker, "正常", supplier, account).size());
        assertEquals(2L, service.cards(viewer, pool, 1, 20, null).get("total"));
        assertEquals(1L, service.cards(viewer, pool, 1, 20, number).get("total"));
        assertEquals(1L, service.cards(viewer, pool, 1, 20, "1064000000002").get("total"));
        assertEquals(
            400,
            assertThrows(
                    Api.Failure.class, () -> service.list(viewer, 0, 20, null, null, null, null))
                .status);
        assertEquals(
            400,
            assertThrows(Api.Failure.class, () -> service.cards(viewer, pool, 1, 101, null))
                .status);
        assertEquals(
            404,
            assertThrows(Api.Failure.class, () -> service.detail(viewer, Long.MAX_VALUE)).status);
        assertEquals(
            404,
            assertThrows(
                    Api.Failure.class, () -> service.cards(viewer, Long.MAX_VALUE, 1, 20, null))
                .status);
        long stockCard = db.insert("cards", Map.of("operator_id", operator, "iccid", "A" + number.substring(1), "status", "inventory"));
        db.insert("sim_card_inventories", Map.of("card_id", stockCard, "supplier_id", supplier,
            "carrier_account_id", account, "billing_mode", "预付"));
        long foreignAccount = db.insert("carrier_accounts",
            Map.of("name", marker + "其他账户", "supplier_id", supplier, "carrier_type", "移动"));
        long foreignCard = db.insert("cards", Map.of("operator_id", operator, "iccid", "B" + number.substring(1), "status", "inventory"));
        db.insert("sim_card_inventories", Map.of("card_id", foreignCard, "supplier_id", supplier,
            "carrier_account_id", foreignAccount, "billing_mode", "预付"));
        var ids = Map.<String, Object>of("card_ids", List.of(stockCard));
        assertEquals(403, assertThrows(Api.Failure.class,
            () -> service.changeMembership(viewer, pool, ids, true)).status);
        assertEquals(1L, service.availableCards(editor, pool, 1, 20, number.substring(1)).get("total"));
        assertEquals(409, assertThrows(Api.Failure.class,
            () -> service.changeMembership(editor, pool, Map.of("card_ids", List.of(stockCard, foreignCard)), true)).status);
        assertEquals(2L, service.cards(viewer, pool, 1, 20, null).get("total"));
        String importedIccid = "A" + number.substring(1);
        var file = workbook(importedIccid, importedIccid);
        assertEquals(Api.ok(ids), service.previewMembership(editor, pool, true, file));
        var foreignFile = workbook(importedIccid, "B" + number.substring(1));
        assertTrue(assertThrows(Api.Failure.class,
            () -> service.previewMembership(editor, pool, true, foreignFile)).getMessage().contains("第3行"));
        assertThrows(Api.Failure.class, () -> service.previewMembership(editor, pool, false, file));
        assertEquals(2L, service.cards(viewer, pool, 1, 20, null).get("total"));
        service.changeMembership(editor, pool, ids, true);
        service.changeMembership(editor, pool, ids, true);
        assertEquals(3L, service.cards(viewer, pool, 1, 20, null).get("total"));
        assertEquals(0L, service.availableCards(editor, pool, 1, 20, number.substring(1)).get("total"));
        assertEquals(409, assertThrows(Api.Failure.class,
            () -> service.changeMembership(editor, otherPool, ids, true)).status);
        assertEquals(409, assertThrows(Api.Failure.class,
            () -> service.changeMembership(editor, otherPool, ids, false)).status);
        assertEquals(Api.ok(ids), service.previewMembership(editor, pool, false, file));
        service.changeMembership(editor, pool, ids, false);
        assertEquals(2L, service.cards(viewer, pool, 1, 20, null).get("total"));
        assertEquals(1L, service.availableCards(editor, pool, 1, 20, number.substring(1)).get("total"));
      } finally {
        connection.rollback();
      }
    }
  }
}
