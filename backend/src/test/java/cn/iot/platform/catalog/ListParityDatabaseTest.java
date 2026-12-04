package cn.iot.platform.catalog;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.billing.BillDetails;
import cn.iot.platform.common.*;
import cn.iot.platform.identity.*;
import cn.iot.platform.inventory.ClientCardOperations;
import java.io.*;
import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.mock.web.MockMultipartFile;

@EnabledIfEnvironmentVariable(named = "IOT_INBOUND_DB_TESTS", matches = "true")
class ListParityDatabaseTest {
  private static final Actor ADMIN =
      new Actor(1, "admin", "test", "测试管理员", "SUPER_ADMIN", Map.of());

  interface Work {
    void run(Db db) throws Exception;
  }

  void isolated(Work work) throws Exception {
    String url = System.getenv("DB_URL");
    assertTrue(
        url != null
            && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    try (var c =
        DriverManager.getConnection(
            url, System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"))) {
      c.setAutoCommit(false);
      try {
        work.run(new Db(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(c, true))));
      } finally {
        c.rollback();
      }
    }
  }

  static long customer(Db db, String name, int level) {
    return db.insert("agents", Map.of("name", name, "agent_level", level, "path", name));
  }

  static Actor client(long id) {
    return new Actor(id, "client", "test", "客户", "CLIENT", Map.of());
  }

  static String marker() {
    return "parity_" + UUID.randomUUID().toString().substring(0, 8);
  }

  static long total(Map<String, Object> result) {
    return ((Number) result.get("total")).longValue();
  }

  @Test
  void relatedFiltersUseNamesAndKeepExactLinkedScopes() throws Exception {
    isolated(
        db -> {
          String name = marker() + "%_名称";
          long parent = customer(db, name + "上级", 1);
          long owner = customer(db, name + "客户", 2);
          db.update(
              "UPDATE agents SET parent_id=:parent WHERE id=:id",
              Map.of("parent", parent, "id", owner));
          var agents =
              new AgentService(db, new Passwords(), new Audit(db), new CustomerContacts(db));
          assertEquals(
              1,
              total(
                  agents.list(
                      ADMIN,
                      1,
                      20,
                      null,
                      null,
                      null,
                      Map.of("agent_name", name + "客户", "parent_name", name + "上级"))));
          assertEquals(
              0,
              total(
                  agents.list(
                      ADMIN,
                      1,
                      20,
                      null,
                      null,
                      null,
                      Map.of("agent_id", String.valueOf(owner), "parent_name", name + "错误"))));
          db.insert("wallets", Map.of("agent_id", owner));
          var resources = new Resources(db, new Audit(db), new ClientPolicy(db));
          assertEquals(
              1,
              total(
                  resources.list(ADMIN, "wallets", 1, 20, null, null, Map.of("agent_name", name))));
          assertEquals(
              0,
              total(
                  resources.list(
                      ADMIN, "wallets", 1, 20, null, null, Map.of("agent_name", name + "错误"))));
          long supplier = db.insert("suppliers", Map.of("name", name + "供应商"));
          db.insert(
              "carrier_accounts",
              Map.of("name", name + "账户", "supplier_id", supplier, "carrier_type", "移动"));
          assertEquals(
              1,
              total(
                  resources.list(
                      ADMIN,
                      "carrier-accounts",
                      1,
                      20,
                      null,
                      null,
                      Map.of("supplier_name", name))));
          assertEquals(
              0,
              total(
                  resources.list(
                      ADMIN,
                      "carrier-accounts",
                      1,
                      20,
                      null,
                      null,
                      Map.of(
                          "supplier_id", String.valueOf(supplier), "supplier_name", name + "错误"))));
          long role = db.insert("roles", Map.of("name", name + "角色", "code", marker()));
          db.insert(
              "admin_users",
              Map.of(
                  "name", name, "login_account", marker(), "password", "unused", "role_id", role));
          var administration =
              new Administration(
                  db,
                  new Audit(db),
                  new Passwords(),
                  new com.fasterxml.jackson.databind.ObjectMapper());
          assertEquals(
              1, total(administration.list(ADMIN, false, 1, 20, null, Map.of("role_name", name))));
          assertEquals(
              0,
              total(
                  administration.list(
                      ADMIN, false, 1, 20, null, Map.of("role_name", name + "错误"))));
          long product =
              db.insert(
                  "base_products",
                  Map.of(
                      "name",
                      name,
                      "carrier_type",
                      "移动",
                      "traffic_property",
                      "通用",
                      "user_business_type",
                      "自然月",
                      "billing_mode",
                      "prepay",
                      "service_cycle",
                      1,
                      "package_capacity",
                      30));
          db.insert("agent_products", Map.of("agent_id", owner, "base_product_id", product));
          var catalog = new ProductCatalog(db, new Audit(db));
          assertEquals(
              1, total(catalog.listAgents(ADMIN, 1, 20, null, null, Map.of("agent_name", name))));
          assertEquals(
              0,
              total(
                  catalog.listAgents(
                      ADMIN, 1, 20, owner, null, Map.of("agent_name", name + "错误"))));
        });
  }

  @Test
  void metadataAndRetailPricesPersistWithRealFilters() throws Exception {
    isolated(
        db -> {
          var resources = new Resources(db, new Audit(db), new ClientPolicy(db));
          String name = marker();
          long announcement =
              resources.create(
                  ADMIN,
                  "announcements",
                  Map.of(
                      "title",
                      name,
                      "content",
                      "内容",
                      "type",
                      "业务",
                      "priority",
                      "紧急",
                      "status",
                      "草稿"));
          assertEquals(
              "紧急", resources.detail(ADMIN, "announcements", announcement).get("priority"));
          resources.update(ADMIN, "announcements", announcement, Map.of("priority", "重要"));
          assertEquals(
              1L,
              ((Number)
                      resources
                          .list(
                              ADMIN,
                              "announcements",
                              1,
                              20,
                              name,
                              null,
                              Map.of("type", "业务", "priority", "重要"))
                          .get("total"))
                  .longValue());
          assertThrows(
              Api.Failure.class,
              () ->
                  resources.update(
                      ADMIN, "announcements", announcement, Map.of("priority", "不存在")));
          long person =
              resources.create(
                  ADMIN, "business-persons", Map.of("name", name, "department", "销售%_一部"));
          assertEquals(
              "销售%_一部", resources.detail(ADMIN, "business-persons", person).get("department"));
          assertEquals(
              1L,
              ((Number)
                      resources
                          .list(
                              ADMIN,
                              "business-persons",
                              1,
                              20,
                              name,
                              null,
                              Map.of("department", "%_"))
                          .get("total"))
                  .longValue());
          assertThrows(
              Api.Failure.class,
              () ->
                  resources.list(
                      ADMIN,
                      "business-persons",
                      1,
                      20,
                      null,
                      null,
                      Map.of("from_date", "2026-12-32")));
          var catalog = new ProductCatalog(db, new Audit(db));
          long owner = customer(db, name, 1);
          long product =
              db.insert(
                  "base_products",
                  Map.of(
                      "name",
                      name,
                      "carrier_type",
                      "移动",
                      "traffic_property",
                      "通用",
                      "user_business_type",
                      "自然月",
                      "billing_mode",
                      "prepay",
                      "service_cycle",
                      1,
                      "package_capacity",
                      30));
          var saved =
              catalog.save(
                  ADMIN,
                  true,
                  null,
                  Map.of(
                      "agent_id",
                      owner,
                      "base_product_id",
                      product,
                      "price",
                      "1.23",
                      "retail_price",
                      "8.76",
                      "floor_price",
                      "0.50"));
          long id = ((Number) saved.get("id")).longValue();
          assertEquals(new BigDecimal("8.76"), catalog.detail(ADMIN, true, id).get("retail_price"));
          assertEquals(new BigDecimal("0.50"), catalog.detail(ADMIN, true, id).get("floor_price"));
          assertThrows(
              Api.Failure.class,
              () -> catalog.save(ADMIN, true, id, Map.of("retail_price", "-0.01")));
          assertEquals(
              1L,
              ((Number)
                      catalog
                          .listAgents(
                              ADMIN,
                              1,
                              20,
                              owner,
                              null,
                              Map.of("carrier_type", "移动", "status", "有效"))
                          .get("total"))
                  .longValue());
          var clear = new HashMap<String, Object>();
          clear.put("retail_price", null);
          catalog.save(ADMIN, true, id, clear);
          assertNull(catalog.detail(ADMIN, true, id).get("retail_price"));
        });
  }

  @Test
  void billDetailsUseStoredAmountsAndEnforceOwnerAndExportPermissions() throws Exception {
    isolated(
        db -> {
          String name = marker();
          long owner = customer(db, name, 1),
              other = customer(db, name + "other", 1),
              child = customer(db, name + "child", 2);
          long bill =
              db.insert(
                  "monthly_bills",
                  Map.of(
                      "agent_id",
                      owner,
                      "bill_month",
                      "202611",
                      "bill_status",
                      "已出",
                      "total_amount",
                      new BigDecimal("123.45")));
          db.insert(
              "monthly_bill_details",
              Map.of(
                  "bill_id",
                  bill,
                  "agent_id",
                  owner,
                  "msisdn",
                  "0010648123456",
                  "order_no",
                  "=恶意公式",
                  "package_fee",
                  new BigDecimal("8.76"),
                  "flow_used_mb",
                  0,
                  "package_capacity_mb",
                  30));
          var service = new BillDetails(db, new ClientPolicy(db));
          var result = service.details(client(owner), bill, 1, 20, "001064");
          assertEquals(1L, ((Number) result.get("total")).longValue());
          assertEquals(
              new BigDecimal("123.45"), service.bill(client(owner), bill).get("total_amount"));
          assertThrows(Api.Failure.class, () -> service.details(client(other), bill, 1, 20, null));
          assertThrows(Api.Failure.class, () -> service.details(client(child), bill, 1, 20, null));
          var viewOnly =
              new Actor(
                  1,
                  "admin",
                  "viewer",
                  "查看",
                  "VIEWER",
                  Map.of(Actor.permissionKey("monthly-bills"), Map.of("view", true)));
          assertThrows(Api.Failure.class, () -> service.excel(viewOnly, bill, null));
          try (var book =
              new XSSFWorkbook(
                  new ByteArrayInputStream(service.excel(client(owner), bill, null)))) {
            var row = book.getSheet("卡片详单").getRow(1);
            assertEquals("0010648123456", row.getCell(1).getStringCellValue());
            assertEquals("=恶意公式", row.getCell(2).getStringCellValue());
            assertEquals(8.76, row.getCell(8).getNumericCellValue(), 0.00001);
          }
          assertEquals(new BigDecimal("123.45"), service.bill(ADMIN, bill).get("total_amount"));
        });
  }

  @Test
  void remarkImportRejectsBadRowsBeforeWritingAndClearsBothSources() throws Exception {
    isolated(
        db -> {
          String name = marker(),
              iccid =
                  "8986"
                      + String.format(
                          "%016d", Math.floorMod(System.nanoTime(), 10000000000000000L));
          long owner = customer(db, name, 1), other = customer(db, name + "other", 1);
          long operator =
              db.insert(
                  "operator_configs",
                  Map.of("name", name, "code", name, "adapter_class", "cmcc", "config", "{}"));
          long card =
              db.insert(
                  "cards",
                  Map.of(
                      "iccid", iccid, "agent_id", owner, "operator_id", operator, "remark", "原备注"));
          var service = new ClientCardOperations(db, new Audit(db));
          assertThrows(
              Api.Failure.class, () -> service.remark(client(other), card, Map.of("remark", "越权")));
          var good =
              Map.<String, Object>of("row", 2, "identifier", iccid, "value", "新备注", "error", "");
          var bad =
              Map.<String, Object>of("row", 3, "identifier", "missing", "value", "错", "error", "");
          assertThrows(
              Api.Failure.class,
              () -> service.apply(client(owner), List.of(good, bad), true, true));
          assertEquals(
              "原备注",
              db.one("SELECT remark FROM cards WHERE id=:id", Map.of("id", card)).get("remark"));
          assertFalse(
              ((List<?>)
                      service.apply(client(owner), List.of(good, good), true, false).get("errors"))
                  .isEmpty());
          service.apply(client(owner), List.of(good), true, true);
          assertEquals(
              "新备注",
              db.one("SELECT remark FROM cards WHERE id=:id", Map.of("id", card)).get("remark"));
          service.remark(client(owner), card, Map.of("remark", ""));
          assertEquals(
              "",
              db.one("SELECT remark FROM cards WHERE id=:id", Map.of("id", card)).get("remark"));
          try (var book = new XSSFWorkbook();
              var out = new ByteArrayOutputStream()) {
            var sheet = book.createSheet();
            sheet.createRow(0).createCell(0).setCellValue("ICCID");
            sheet.getRow(0).createCell(1).setCellValue("备注");
            sheet.createRow(1).createCell(0).setCellValue(8986000000000000000d);
            book.write(out);
            var input =
                service.read(
                    new MockMultipartFile(
                        "file", "cards.xlsx", "application/octet-stream", out.toByteArray()),
                    true);
            assertTrue(input.getFirst().get("error").toString().contains("号码必须为文本"));
          }
        });
  }

  @Test
  void importsAllPriceTermsAndKeepsExistingCustomerPrices() throws Exception {
    isolated(
        db -> {
          long owner = customer(db, marker(), 1);
          long bp =
              db.insert(
                  "base_products",
                  Map.of(
                      "name",
                      marker(),
                      "carrier_type",
                      "移动",
                      "traffic_property",
                      "通用",
                      "user_business_type",
                      "自然月",
                      "billing_mode",
                      "prepay",
                      "service_cycle",
                      1,
                      "package_capacity",
                      30,
                      "status",
                      "有效"));
          db.insert(
              "base_product_favorable_prices",
              Map.of(
                  "base_product_id",
                  bp,
                  "cycles",
                  3,
                  "distributor_price",
                  12.34,
                  "floor_price",
                  8.76,
                  "effective_at",
                  "2026-01-01 00:00:00"));
          db.insert(
              "base_product_excess_pricings",
              Map.of(
                  "base_product_id",
                  bp,
                  "excess_rate_quantity",
                  10,
                  "excess_rate_unit",
                  "MB",
                  "excess_distributor_price",
                  1.23,
                  "excess_floor_price",
                  0.50));
          db.insert(
              "base_product_function_fees",
              Map.of(
                  "base_product_id",
                  bp,
                  "function_cycle",
                  1,
                  "function_distributor_price",
                  2.34,
                  "function_floor_price",
                  1.23));
          db.insert(
              "base_product_card_prices",
              Map.of(
                  "base_product_id",
                  bp,
                  "card_type_id",
                  1,
                  "card_type_name",
                  "测试卡品",
                  "is_enabled",
                  1,
                  "distributor_price",
                  3.45,
                  "floor_price",
                  2.34));
          var catalog = new ProductCatalog(db, new Audit(db));
          var body = Map.<String, Object>of("agent_id", owner, "base_product_ids", List.of(bp));
          var result = catalog.importProducts(ADMIN, body);
          assertEquals(1, ((List<?>) result.get("added")).size());
          long id = ((Number) ((List<?>) result.get("added")).getFirst()).longValue();
          for (String suffix :
              List.of("favorable_prices", "excess_pricings", "function_fees", "card_prices"))
            assertEquals(
                1,
                db.count(
                    "SELECT COUNT(*) FROM agent_product_" + suffix + " WHERE agent_product_id=:id",
                    Map.of("id", id)));
          assertEquals(
              new BigDecimal("12.34"),
              db.one(
                      "SELECT distributor_price FROM agent_product_favorable_prices WHERE"
                          + " agent_product_id=:id",
                      Map.of("id", id))
                  .get("distributor_price"));
          db.update(
              "UPDATE agent_product_favorable_prices SET distributor_price=99.99 WHERE"
                  + " agent_product_id=:id",
              Map.of("id", id));
          assertEquals(1, ((List<?>) catalog.importProducts(ADMIN, body).get("skipped")).size());
          assertEquals(
              new BigDecimal("99.99"),
              db.one(
                      "SELECT distributor_price FROM agent_product_favorable_prices WHERE"
                          + " agent_product_id=:id",
                      Map.of("id", id))
                  .get("distributor_price"));
        });
  }

  @Test
  void taskHistoryHasScopedRealDetailsAndAuditUnionSupportsFilters() throws Exception {
    isolated(
        db -> {
          String name = marker();
          long batch =
              db.insert(
                  "batch_operations",
                  Map.of(
                      "batch_no",
                      name,
                      "operation_type",
                      "激活",
                      "total_count",
                      2,
                      "success_count",
                      1,
                      "fail_count",
                      1));
          db.insert(
              "batch_operation_details",
              Map.of(
                  "batch_operation_id",
                  batch,
                  "iccid",
                  "00123456789012345678",
                  "status",
                  "失败",
                  "fail_reason",
                  "供应商拒绝",
                  "retry_count",
                  2));
          db.insert(
              "batch_operation_details",
              Map.of("batch_operation_id", batch, "iccid", "00123456789012345679", "status", "成功"));
          var service = new TaskRecords(db);
          assertEquals(
              1,
              ((Number) service.detail(ADMIN, "batch", batch, 1, 20, true).get("total"))
                  .intValue());
          assertTrue(service.export(ADMIN, "batch", batch, true).contains("供应商拒绝"));
          assertThrows(
              Api.Failure.class, () -> service.detail(client(1), "batch", batch, 1, 20, false));
          var resources = new Resources(db, new Audit(db), new ClientPolicy(db));
          assertNotNull(resources.list(ADMIN, "async-tasks", 1, 20, null, null));
          db.insert(
              "admin_operation_logs",
              Map.of(
                  "admin_user_id",
                  1,
                  "admin_name",
                  name,
                  "role_name",
                  "超级管理员",
                  "module",
                  "agents",
                  "action_name",
                  "PUT",
                  "success",
                  0,
                  "result_summary",
                  "HTTP 409",
                  "duration_ms",
                  7));
          assertEquals(
              1,
              ((Number)
                      resources
                          .list(
                              ADMIN,
                              "audit-events",
                              1,
                              20,
                              null,
                              null,
                              Map.of("actor_name", name, "success", "0"))
                          .get("total"))
                  .intValue());
        });
  }
}
