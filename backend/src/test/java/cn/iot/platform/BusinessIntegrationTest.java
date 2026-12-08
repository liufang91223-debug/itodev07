package cn.iot.platform;

import static org.assertj.core.api.Assertions.*;

import cn.iot.platform.common.Db;
import cn.iot.platform.common.Values;
import cn.iot.platform.identity.Passwords;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.*;
import org.springframework.test.context.ContextConfiguration;

/** Real MySQL only. The initializer refuses any database without _verify_ in its name. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "debug=false",
      "logging.level.root=WARN",
      "logging.level.org.springframework=WARN"
    })
@ContextConfiguration(initializers = BusinessIntegrationTest.TestDatabaseOnly.class)
@EnabledIfEnvironmentVariable(named = "IOT_MYSQL_TESTS", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BusinessIntegrationTest {
  static class TestDatabaseOnly
      implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    public void initialize(ConfigurableApplicationContext context) {
      String url = context.getEnvironment().getProperty("spring.datasource.url", "");
      if (!url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"))
        throw new IllegalStateException(
            "Integration tests require an isolated *_verify_* MySQL database");
    }
  }

  @Autowired TestRestTemplate http;
  @Autowired Db db;
  @Autowired Passwords passwords;
  String admin;
  long operator;
  long customerManager;
  long transferSupplier, transferCarrier;
  final String prefix = "verify_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
  final String password = "Testing!Password2468";
  final List<Long> agents = new ArrayList<>(),
      roles = new ArrayList<>(),
      users = new ArrayList<>(),
      cards = new ArrayList<>();
  int sequence = 0;
  final List<Long> purchaseProducts = new ArrayList<>();
  final List<Long> catalogTypes = new ArrayList<>();
  final List<Long> pollingAccounts = new ArrayList<>(), pollingSuppliers = new ArrayList<>();

  long pollingAccount(String auth, int enabled) {
    long supplier =
        db.insert("suppliers", Map.of("name", prefix + "_poll_supplier" + (++sequence)));
    pollingSuppliers.add(supplier);
    long account =
        db.insert(
            "carrier_accounts",
            Map.of(
                "supplier_id",
                supplier,
                "name",
                prefix + "_poll" + sequence,
                "api_enabled",
                enabled,
                "auth_method",
                auth));
    pollingAccounts.add(account);
    return account;
  }

  @Autowired cn.iot.platform.carrier.JdbcCarrierCallLogs carrierCallLogs;
  @Autowired org.springframework.transaction.PlatformTransactionManager transactions;

  @Test
  void carrierLogsCommitIndependentlyOfBusinessRollback() {
    long account = pollingAccount("appid_password", 1);
    try {
      new org.springframework.transaction.support.TransactionTemplate(transactions)
          .execute(
              status -> {
                carrierCallLogs.record(
                    new cn.iot.platform.carrier.CarrierCallObserver.Call(
                        account,
                        "移动",
                        "cmcc.status",
                        1,
                        "89860000000000000001",
                        java.time.Instant.now(),
                        123,
                        cn.iot.platform.carrier.CarrierResponse.Error.NOT_OWNED,
                        "12009",
                        0));
                status.setRollbackOnly();
                return null;
              });
      var log =
          db.one("SELECT * FROM api_call_logs WHERE carrier_account_id=:id", Map.of("id", account));
      assertThat(log).containsEntry("status", "失败").containsEntry("iccid", "89860000000000000001");
      assertThat(log.get("event_content").toString())
          .contains("\"card_count\":1", "\"duration_ms\":123", "NOT_OWNED");
      assertThat(log.get("actual_start_time")).isNotNull();
      assertThat(log.get("actual_end_time")).isNotNull();
    } finally {
      db.update("DELETE FROM api_call_logs WHERE carrier_account_id=:id", Map.of("id", account));
    }
  }

  @Test
  void carrierCapabilitiesRequirePermissionAndDescribeOnlyImplementedOperations() {
    String path = "/api/v1/admin/carrier-accounts/integration-capabilities?carrier=";
    assertThat(get(null, path + "移动").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    var mobile = data(get(admin, path + "中国移动"));
    assertThat(mobile.get("implemented")).isEqualTo(true);
    assertThat((Map<String, Boolean>) mobile.get("capabilities"))
        .containsEntry("status", true)
        .containsEntry("pcc", true)
        .containsEntry("status_change", false);
    var telecom = data(get(admin, path + "电信"));
    assertThat(telecom.get("implemented")).isEqualTo(true);
    assertThat((Map<String, Boolean>) telecom.get("capabilities"))
        .containsEntry("status", true)
        .containsEntry("usage", true)
        .containsEntry("pcc", false);
  }

  Map<String, Object> pollingRule(String key, String value, String unit, String time, int status) {
    return Map.of(
        "rule_key", key, "rule_value", value, "unit", unit, "start_time", time, "status", status);
  }

  @SuppressWarnings("unchecked")
  List<Map<String, Object>> pollingRows(long account) {
    return (List<Map<String, Object>>)
        data(get(admin, "/api/v1/admin/carrier-accounts/" + account + "/api-call-rules"))
            .get("rules");
  }

  @Test
  void pollingDefaultsAreReadOnlyAndAccountRulesRemainIsolated() {
    long a = pollingAccount("appid_password", 1), b = pollingAccount("ak_sk", 1);
    String path = "/api/v1/admin/carrier-accounts/" + a + "/api-call-rules";
    assertThat(pollingRows(a)).hasSize(17);
    assertThat(count("SELECT COUNT(*) FROM api_call_rules WHERE carrier_account_id=:id", a))
        .isZero();
    assertThat(data(get(admin, path)).get("execution_ready")).isEqualTo(true);
    assertThat(
            put(admin, path, Map.of("rules", List.of(pollingRule("reserved_2", "0", "分钟", "", 1))))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(
            db.one(
                "SELECT rule_value,unit,status FROM api_call_rules WHERE carrier_account_id=:id AND"
                    + " rule_key='reserved_2'",
                Map.of("id", a)))
        .containsEntry("rule_value", "0")
        .containsEntry("unit", "分钟");
    assertThat(count("SELECT COUNT(*) FROM api_call_rules WHERE carrier_account_id=:id", b))
        .isZero();
    assertThat(
            pollingRows(b).stream()
                .filter(r -> "token_refresh_interval".equals(r.get("rule_key")))
                .findFirst()
                .orElseThrow()
                .get("status"))
        .isEqualTo(0);
    assertThat(
            put(
                    admin,
                    path,
                    Map.of("rules", List.of(pollingRule("reserved_2", "1", "天", "08:15", 0))))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(
            db.one(
                "SELECT start_time,status FROM api_call_rules WHERE carrier_account_id=:id AND"
                    + " rule_key='reserved_2'",
                Map.of("id", a)))
        .containsEntry("start_time", "08:15");
  }

  @Test
  void pollingValidatesTheWholeBatchAndEnforcesPermissions() {
    long a = pollingAccount("ak_sk", 0);
    String path = "/api/v1/admin/carrier-accounts/" + a + "/api-call-rules";
    var valid = pollingRule("reserved_2", "15", "分钟", "", 1);
    for (var invalid :
        List.of(
            pollingRule("reserved_3", "-1", "分钟", "", 1),
            pollingRule("reserved_3", "1", "月", "32-25:61", 1),
            pollingRule("carrier_frozen_check", "1", "周", "8-12:00", 1),
            pollingRule("reserved_3", "1", "秒", "", 1),
            pollingRule("polling_interval", "1", "分钟", "", 1),
            pollingRule("invented", "1", "分钟", "", 1))) {
      assertThat(put(admin, path, Map.of("rules", List.of(valid, invalid))).getStatusCode())
          .isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(count("SELECT COUNT(*) FROM api_call_rules WHERE carrier_account_id=:id", a))
          .isZero();
    }
    assertThat(put(admin, path, Map.of("rules", List.of(valid, valid))).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            put(
                    admin,
                    path,
                    Map.of(
                        "rules", List.of(pollingRule("token_refresh_interval", "30", "分钟", "", 1))))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(
            ((Number)
                    db.one(
                            "SELECT status FROM api_call_rules WHERE carrier_account_id=:id",
                            Map.of("id", a))
                        .get("status"))
                .intValue())
        .isZero();
    var client = customer("0", "0");
    assertThat(get(client.token(), path).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(put(client.token(), path, Map.of("rules", List.of(valid))).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(get(client.token(), "/api/v1/admin/api-call-rules/accounts").getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
  }

  @Test
  void globalPollingSchedulesStayConsistentAcrossAccountsAndConcurrentSaves() throws Exception {
    long a = pollingAccount("appid_password", 1), b = pollingAccount("ak_sk", 0);
    String pathA = "/api/v1/admin/carrier-accounts/" + a + "/api-call-rules";
    String pathB = "/api/v1/admin/carrier-accounts/" + b + "/api-call-rules";
    try (var executor = Executors.newFixedThreadPool(2)) {
      var one =
          executor.submit(
              () ->
                  put(
                      admin,
                      pathA,
                      Map.of(
                          "rules",
                          List.of(pollingRule("monthly_usage_collect", "1", "月", "3-00:05", 1)))));
      var two =
          executor.submit(
              () ->
                  put(
                      admin,
                      pathB,
                      Map.of(
                          "rules",
                          List.of(pollingRule("monthly_usage_collect", "1", "月", "4-01:15", 0)))));
      assertThat(one.get(15, TimeUnit.SECONDS).getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(two.get(15, TimeUnit.SECONDS).getStatusCode()).isEqualTo(HttpStatus.OK);
    }
    assertThat(
            db.count(
                "SELECT COUNT(DISTINCT CONCAT(start_time,':',status)) FROM api_call_rules WHERE"
                    + " rule_key='monthly_usage_collect'",
                Map.of()))
        .isEqualTo(1);
    var rows =
        db.rows(
            "SELECT carrier_account_id FROM api_call_rules WHERE rule_key='monthly_usage_collect'",
            Map.of());
    assertThat(rows.stream().map(r -> Values.id(r, "carrier_account_id"))).contains(a, b);
    long inherited = pollingAccount("appid_password", 1);
    var global =
        pollingRows(inherited).stream()
            .filter(r -> "monthly_usage_collect".equals(r.get("rule_key")))
            .findFirst()
            .orElseThrow();
    assertThat(global.get("start_time"))
        .isEqualTo(
            db.rows(
                    "SELECT start_time FROM api_call_rules WHERE rule_key='monthly_usage_collect'",
                    Map.of())
                .getFirst()
                .get("start_time"));
    assertThat(count("SELECT COUNT(*) FROM api_call_rules WHERE carrier_account_id=:id", inherited))
        .isZero();
  }

  Map<String, Object> baseProductBody() {
    return Map.of(
        "name",
        prefix + "_catalog" + (++sequence),
        "carrier_type",
        "中国移动",
        "traffic_property",
        "通用",
        "user_business_type",
        "自然月",
        "service_cycle",
        1,
        "billing_mode",
        "prepay",
        "package_capacity",
        "100",
        "sharing_type",
        "non_shared");
  }

  @Test
  @SuppressWarnings("unchecked")
  void catalogPricesFeedRealCheckoutAndKeepCartSnapshotsWithoutLeakingCosts() {
    var c = customer("100", "0");
    long type = db.insert("card_types", Map.of("name", "普通插拔卡"));
    catalogTypes.add(type);
    var body = new HashMap<>(baseProductBody());
    body.put("is_has_voice_function", true);
    body.put(
        "excess_pricing",
        Map.of("excess_rate_quantity", 1024, "excess_distributor_price", "0.30"));
    body.put(
        "favorable_prices",
        List.of(Map.of("cycles", 2, "distributor_price", "1.23", "floor_price", "0.80")));
    body.put(
        "function_fee",
        Map.of("function_distributor_price", "0.07", "function_floor_price", "0.02"));
    body.put(
        "card_prices",
        List.of(
            Map.of(
                "card_type_id",
                type,
                "is_enabled",
                true,
                "distributor_price",
                "0.11",
                "floor_price",
                "0.01")));
    long bp = id(post(admin, "/api/v1/admin/base-products", body));
    purchaseProducts.add(bp);
    long ap =
        id(
            post(
                admin,
                "/api/v1/admin/agent-products",
                Map.of("agent_id", c.id(), "base_product_id", bp)));
    assertThat(
            post(
                    admin,
                    "/api/v1/admin/agent-products",
                    Map.of("agent_id", c.id(), "base_product_id", bp))
                .getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    var product = get(c.token(), "/api/v1/client/products/" + ap);
    decimal(data(product), "unit_price", "2.46");
    decimal(data(product), "function_fee", "0.07");
    assertThat(data(product)).doesNotContainKeys("floor_price", "standard_price");
    assertThat(((List<Map<String, Object>>) data(product).get("card_prices")).getFirst())
        .doesNotContainKey("floor_price");
    var catalogPage = get(c.token(), "/api/v1/client/products");
    assertThat(catalogPage.getStatusCode()).isEqualTo(HttpStatus.OK);
    var catalogRow = ((List<Map<String, Object>>) catalogPage.getBody().get("items")).getFirst();
    decimal(catalogRow, "unit_price", "2.46");
    decimal(catalogRow, "function_fee", "0.07");
    decimal(catalogRow, "overspeed_fee", "0.30");
    var tier = ((List<Map<String, Object>>) catalogRow.get("price_tiers")).getFirst();
    decimal(tier, "price", "2.46");
    assertThat(tier).containsEntry("period_count", 2).doesNotContainKey("floor_price");
    decimal(data(product), "overspeed_fee", "0.30");
    assertThat(data(product)).containsEntry("overspeed_unit", "1024MB");
    var pool = Map.<String, Object>of(
        "agent_id", c.id(), "base_product_id", bp, "pool_name", prefix,
        "package_code", "purchase-test", "package_capacity", 100, "status", "正常");
    long activePool = db.insert("agent_traffic_pools", pool);
    var inactive = new HashMap<>(pool);
    inactive.put("pool_name", prefix + "_inactive");
    inactive.put("status", "停用");
    long inactivePool = db.insert("agent_traffic_pools", inactive);
    try {
      var options = (List<Map<String, Object>>)
          data(get(c.token(), "/api/v1/client/products/" + ap)).get("pools");
      assertThat(options).extracting(row -> ((Number) row.get("id")).longValue()).containsExactly(activePool);
    } finally {
      db.update("DELETE FROM agent_traffic_pools WHERE id IN (:ids)",
          Map.of("ids", List.of(activePool, inactivePool)));
    }
    cart(c, ap, 3, 2);
    decimal(data(get(c.token(), "/api/v1/client/shopping-cart/quote")), "total_amount", "15.23");
    // Changing catalogue package prices does not silently change an existing cart snapshot.
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/base-products/" + bp,
                    Map.of(
                        "favorable_prices",
                        List.of(Map.of("cycles", 1, "distributor_price", "9", "floor_price", "1"))))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    long order = id(post(c.token(), "/api/v1/client/orders/checkout", checkoutBody()));
    decimal(data(get(c.token(), "/api/v1/client/orders/" + order)), "total_amount", "15.23");
    assertThat(
            put(c.token(), "/api/v1/client/orders/" + order, Map.of("status", "已取消"))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/agent-products/" + ap,
                    Map.of(
                        "favorable_prices",
                        List.of(
                            Map.of(
                                "cycles", 1, "distributor_price", "0.50", "floor_price", "0.10")),
                        "function_fee",
                        Map.of("function_distributor_price", "0.02"),
                        "card_prices",
                        List.of(
                            Map.of(
                                "card_type_id",
                                type,
                                "is_enabled",
                                true,
                                "distributor_price",
                                "0.20"))))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    cart(c, ap, 3, 2);
    decimal(data(get(c.token(), "/api/v1/client/shopping-cart/quote")), "total_amount", "3.64");
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/agent-products/" + ap,
                    Map.of(
                        "card_prices",
                        List.of(
                            Map.of(
                                "card_type_id",
                                type,
                                "is_enabled",
                                false,
                                "distributor_price",
                                "0.20"))))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(get(c.token(), "/api/v1/client/shopping-cart/quote").getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    assertThat(post(c.token(), "/api/v1/client/orders/checkout", checkoutBody()).getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    decimal(wallet(c), "frozen_amount", "0");
  }

  @Test
  void productConfigurationRollsBackInvalidChildrenAndProtectsReferencedProducts() {
    var c = customer("10", "0");
    var body = baseProductBody();
    long bp = id(post(admin, "/api/v1/admin/base-products", body));
    purchaseProducts.add(bp);
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/base-products/" + bp,
                    Map.of(
                        "name",
                        "should_rollback",
                        "favorable_prices",
                        List.of(
                            Map.of("cycles", 1, "distributor_price", "0.001", "floor_price", "0"))))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(data(get(admin, "/api/v1/admin/base-products/" + bp)).get("name"))
        .isEqualTo(body.get("name"));
    var duplicate =
        List.of(
            Map.of("cycles", 1, "distributor_price", "1", "floor_price", "0"),
            Map.of("cycles", 1, "distributor_price", "2", "floor_price", "0"));
    assertThat(
            put(admin, "/api/v1/admin/base-products/" + bp, Map.of("favorable_prices", duplicate))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/base-products/" + bp,
                    Map.of("billing_mode", "after_pay", "user_business_type", "自定义"))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            put(admin, "/api/v1/admin/base-products/" + bp, Map.of("package_capacity", "100000000"))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    long ap =
        id(
            post(
                admin,
                "/api/v1/admin/agent-products",
                Map.of("agent_id", c.id(), "base_product_id", bp)));
    assertThat(
            post(c.token(), "/api/v1/client/shopping-cart", Map.of("agent_product_id", ap))
                .getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    assertThat(
            call(admin, HttpMethod.DELETE, "/api/v1/admin/base-products/" + bp, null)
                .getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    assertThat(
            put(admin, "/api/v1/admin/agent-products/" + ap, Map.of("agent_id", c.id() + 100000))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(post(c.token(), "/api/v1/admin/base-products", body).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/base-products/" + bp,
                    Map.of(
                        "favorable_prices",
                        List.of(Map.of("cycles", 1, "distributor_price", "1", "floor_price", "0"))))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    cart(c, ap, 1, 1);
    assertThat(
            call(admin, HttpMethod.DELETE, "/api/v1/admin/agent-products/" + ap, null)
                .getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    assertThat(
            put(admin, "/api/v1/admin/agent-products/" + ap, Map.of("status", "失效"))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(post(c.token(), "/api/v1/client/orders/checkout", checkoutBody()).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(count("SELECT COUNT(*) FROM shopping_cart_items WHERE agent_id=:id", c.id()))
        .isEqualTo(1);
    decimal(wallet(c), "frozen_amount", "0");
  }

  @Test
  @SuppressWarnings("unchecked")
  void productBatchImportIsAtomicAndSkipsExistingAssociations() {
    var c = customer("10", "0");
    long first = id(post(admin, "/api/v1/admin/base-products", baseProductBody()));
    purchaseProducts.add(first);
    long second = id(post(admin, "/api/v1/admin/base-products", baseProductBody()));
    purchaseProducts.add(second);
    var result =
        post(
            admin,
            "/api/v1/admin/agent-products/batch-import",
            Map.of("agent_id", c.id(), "base_product_ids", List.of(first, second, first)));
    assertThat(result.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat((List<?>) data(result).get("added")).hasSize(2);
    var repeat =
        post(
            admin,
            "/api/v1/admin/agent-products/batch-import",
            Map.of("agent_id", c.id(), "base_product_ids", List.of(first, second)));
    assertThat((List<?>) data(repeat).get("added")).isEmpty();
    assertThat((List<?>) data(repeat).get("skipped")).hasSize(2);
    long third = id(post(admin, "/api/v1/admin/base-products", baseProductBody()));
    purchaseProducts.add(third);
    assertThat(
            post(
                    admin,
                    "/api/v1/admin/agent-products/batch-import",
                    Map.of("agent_id", c.id(), "base_product_ids", List.of(third, Long.MAX_VALUE)))
                .getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(count("SELECT COUNT(*) FROM agent_products WHERE agent_id=:id", c.id()))
        .isEqualTo(2);
    assertThat(get(admin, "/api/v1/admin/agent-products?agent_id=" + c.id()).getBody().get("total"))
        .isEqualTo(2);
  }

  long purchaseProduct(Customer customer, boolean postpaid, String price) {
    var product = new HashMap<String, Object>();
    product.put("name", prefix + "_product" + (++sequence));
    product.put("carrier_type", "移动");
    product.put("traffic_property", "定向");
    product.put("user_business_type", "自然月");
    product.put("service_cycle", 1);
    product.put("billing_mode", postpaid ? "after_pay" : "prepay");
    product.put("package_capacity", new BigDecimal("100"));
    product.put("sharing_type", "non_shared");
    long bp = db.insert("base_products", product);
    purchaseProducts.add(bp);
    db.insert(
        "base_product_tiers",
        Map.of(
            "base_product_id",
            bp,
            "period_count",
            1,
            "price",
            new BigDecimal(price),
            "function_fee",
            new BigDecimal("0.03")));
    return db.insert("agent_products", Map.of("agent_id", customer.id(), "base_product_id", bp));
  }

  long cart(Customer customer, long product, int quantity, int periods) {
    return id(
        post(
            customer.token(),
            "/api/v1/client/shopping-cart",
            Map.of(
                "agent_product_id",
                product,
                "quantity",
                quantity,
                "period_count",
                periods,
                "card_material",
                "普通插拔卡",
                "card_size",
                "三切卡")));
  }

  Map<String, Object> checkoutBody() {
    return Map.of(
        "idempotency_key",
        UUID.randomUUID().toString(),
        "delivery_method",
        "自提",
        "payment_status",
        "unpaid");
  }

  @Test
  void ordersKeepTheSalesPersonAssignedAtCreation() {
    var customer = customer("5", "0");
    long product = purchaseProduct(customer, false, "0.09");
    cart(customer, product, 3, 2);
    long checkedOut = id(post(customer.token(), "/api/v1/client/orders/checkout", checkoutBody()));
    long registered = id(post(admin, "/api/v1/admin/orders", Map.of(
        "agent_id", customer.id(), "total_quantity", 1, "total_amount", 10,
        "delivery_method", "自提", "payment_status", "unpaid")));
    db.update("UPDATE agents SET manager_id=NULL WHERE id=:id", Map.of("id", customer.id()));
    for (long order : List.of(checkedOut, registered)) {
      var stored = db.one("SELECT order_no,sales_person_id FROM purchase_orders WHERE id=:id",
          Map.of("id", order));
      assertThat(((Number) stored.get("sales_person_id")).longValue()).isEqualTo(customerManager);
      var listed = get(admin, "/api/v1/admin/orders?order_no=" + stored.get("order_no")
          + "&sales_person=" + prefix + "_manager");
      assertThat(listed.getBody().get("items")).asList().singleElement().satisfies(
          row -> assertThat(((Map<?, ?>) row).get("sales_person_name")).isEqualTo(prefix + "_manager"));
    }
  }

  @Test
  void purchaseCheckoutNeverReservesAndCancellationKeepsHistoricalFrozenFunds() throws Exception {
    var c = customer("5", "0");
    var other = customer("5", "0");
    long product = purchaseProduct(c, false, "0.09");
    cart(c, product, 3, 2);
    db.update("UPDATE wallets SET frozen_amount=1 WHERE agent_id=:id", Map.of("id", c.id()));
    var body = checkoutBody();
    var response = post(c.token(), "/api/v1/client/orders/checkout", body);
    long order = id(response);
    decimal(data(response), "total_amount", "0.60");
    decimal(wallet(c), "balance", "5");
    decimal(wallet(c), "frozen_amount", "1");
    assertThat(count("SELECT COUNT(*) FROM shopping_cart_items WHERE agent_id=:id", c.id()))
        .isZero();
    var replay = post(c.token(), "/api/v1/client/orders/checkout", body);
    assertThat(id(replay)).isEqualTo(order);
    assertThat(data(replay).get("idempotent")).isEqualTo(true);
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/orders/checkout",
                    Map.of(
                        "idempotency_key",
                        body.get("idempotency_key"),
                        "delivery_method",
                        "自提",
                        "remark",
                        "changed",
                        "payment_status",
                        "unpaid"))
                .getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    assertThat(get(other.token(), "/api/v1/client/orders/" + order).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(
            put(other.token(), "/api/v1/client/orders/" + order, Map.of("status", "已取消"))
                .getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    try (var executor = Executors.newFixedThreadPool(2)) {
      var latch = new CountDownLatch(1);
      Callable<ResponseEntity<Map>> task =
          () -> {
            latch.await();
            return put(c.token(), "/api/v1/client/orders/" + order, Map.of("status", "已取消"));
          };
      var a = executor.submit(task);
      var b = executor.submit(task);
      latch.countDown();
      var one = a.get(20, TimeUnit.SECONDS);
      var two = b.get(20, TimeUnit.SECONDS);
      assertThat(one.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(two.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(List.of(data(one).get("idempotent"), data(two).get("idempotent")))
          .containsExactlyInAnyOrder(true, false);
    }
    decimal(wallet(c), "frozen_amount", "1");
    decimal(wallet(c), "balance", "5");
    assertThat(
            count(
                "SELECT COUNT(*) FROM wallet_logs WHERE ref_id=:id AND log_type='order_unlock'",
                order))
        .isZero();
    assertThat(
            db.one("SELECT status FROM purchase_orders WHERE id=:id", Map.of("id", order))
                .get("status"))
        .isEqualTo("已取消");
  }

  @Test
  void purchaseCheckoutAllowsZeroFundsAndEnforcesMaterialPoolAndAddressScope() {
    var c = customer("0", "0");
    var other = customer("0", "0");
    long product = purchaseProduct(c, false, "2");
    long item = cart(c, product, 2, 1);
    var checkout = post(c.token(), "/api/v1/client/orders/checkout", checkoutBody());
    assertThat(checkout.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(data(checkout).get("payment_status")).isEqualTo("unpaid");
    assertThat(count("SELECT COUNT(*) FROM purchase_orders WHERE agent_id=:id", c.id()))
        .isEqualTo(1);
    assertThat(count("SELECT COUNT(*) FROM shopping_cart_items WHERE agent_id=:id", c.id()))
        .isZero();
    cart(c, product, 2, 1);
    decimal(wallet(c), "frozen_amount", "0");
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/shopping-cart",
                    Map.of(
                        "agent_product_id", product, "card_material", "普通贴片卡", "card_size", "标准卡"))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/shopping-cart",
                    Map.of("agent_product_id", product, "sharing_type", "shared"))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            post(other.token(), "/api/v1/client/shopping-cart", Map.of("agent_product_id", product))
                .getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(
            put(other.token(), "/api/v1/client/shopping-cart/" + item, Map.of("quantity", 1))
                .getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    var address =
        Map.of(
            "receiver_name",
            "收货人",
            "phone",
            "13800000000",
            "province_code",
            "310000000000",
            "city_code",
            "310000000000-city",
            "district_code",
            "310101000000",
            "detail_address",
            "验收路1号",
            "is_default",
            1);
    long foreignAddress = id(post(other.token(), "/api/v1/client/addresses", address));
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/orders/checkout",
                    Map.of(
                        "idempotency_key",
                        UUID.randomUUID().toString(),
                        "delivery_address_id",
                        foreignAddress,
                        "payment_status",
                        "unpaid"))
                .getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/orders/checkout",
                    Map.of(
                        "idempotency_key",
                        UUID.randomUUID().toString(),
                        "payment_status",
                        "unpaid"))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/shopping-cart",
                    Map.of("agent_product_id", product, "quantity", 1000000))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
  }

  @Test
  void concurrentCheckoutAndReturnNeverTouchFundsAndReturnedCardsKeepCorrectMaterial()
      throws Exception {
    var c = customer("100", "0");
    long product = purchaseProduct(c, false, "1");
    long item =
        id(
            post(
                c.token(),
                "/api/v1/client/shopping-cart",
                Map.of(
                    "agent_product_id",
                    product,
                    "card_material",
                    "普通贴片卡",
                    "card_size",
                    "2mm*2mm",
                    "quantity",
                    2,
                    "period_count",
                    3)));
    var body = checkoutBody();
    long order;
    try (var executor = Executors.newFixedThreadPool(2)) {
      var latch = new CountDownLatch(1);
      Callable<ResponseEntity<Map>> task =
          () -> {
            latch.await();
            return post(c.token(), "/api/v1/client/orders/checkout", body);
          };
      var a = executor.submit(task);
      var b = executor.submit(task);
      latch.countDown();
      var first = a.get(20, TimeUnit.SECONDS);
      var second = b.get(20, TimeUnit.SECONDS);
      order = id(first);
      assertThat(id(second)).isEqualTo(order);
      assertThat(List.of(data(first).get("idempotent"), data(second).get("idempotent")))
          .containsExactlyInAnyOrder(true, false);
    }
    decimal(wallet(c), "frozen_amount", "0");
    db.update("UPDATE wallets SET frozen_amount=1 WHERE agent_id=:id", Map.of("id", c.id()));
    var returned =
        put(admin, "/api/v1/admin/orders/" + order + "/return", Map.of("reason", "修改卡品"));
    assertThat(returned.getStatusCode()).isEqualTo(HttpStatus.OK);
    decimal(data(returned), "released_amount", "0");
    decimal(wallet(c), "frozen_amount", "1");
    var retry = put(admin, "/api/v1/admin/orders/" + order + "/return", Map.of("reason", "修改卡品"));
    assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(data(retry).get("idempotent")).isEqualTo(true);
    var back = post(c.token(), "/api/v1/client/orders/" + order + "/to-cart", Map.of());
    assertThat(back.getStatusCode()).isEqualTo(HttpStatus.OK);
    var cart =
        db.one(
            "SELECT card_material,card_size,quantity,period_count FROM shopping_cart_items WHERE"
                + " agent_id=:id",
            Map.of("id", c.id()));
    assertThat(cart.get("card_material")).isEqualTo("普通贴片卡");
    assertThat(cart.get("card_size")).isEqualTo("2mm*2mm");
    assertThat(Values.id(cart, "quantity")).isEqualTo(2);
    assertThat(Values.id(cart, "period_count")).isEqualTo(3);
  }

  @Test
  void postpaidCheckoutRequiresPermissionRejectsMixedModesAndDoesNotReservePackageFees() {
    var c = customer("0", "0");
    long postpaid = purchaseProduct(c, true, "10");
    cart(c, postpaid, 10, 1);
    assertThat(post(c.token(), "/api/v1/client/orders/checkout", checkoutBody()).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    db.update("UPDATE agents SET postpaid_permission=1 WHERE id=:id", Map.of("id", c.id()));
    long prepaid = purchaseProduct(c, false, "1");
    long mixed = cart(c, prepaid, 1, 1);
    assertThat(post(c.token(), "/api/v1/client/orders/checkout", checkoutBody()).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            call(c.token(), HttpMethod.DELETE, "/api/v1/client/shopping-cart/" + mixed, null)
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    var result = post(c.token(), "/api/v1/client/orders/checkout", checkoutBody());
    long order = id(result);
    decimal(data(result), "total_amount", "0");
    decimal(wallet(c), "frozen_amount", "0");
    var line =
        db.one(
            "SELECT period_count,unit_price,package_fee,function_fee_total FROM order_items WHERE"
                + " order_id=:id",
            Map.of("id", order));
    assertThat(Values.id(line, "period_count")).isZero();
    decimal(line, "unit_price", "10");
    decimal(line, "package_fee", "0");
    decimal(line, "function_fee_total", "0");
    assertThat(
            put(c.token(), "/api/v1/client/orders/" + order, Map.of("status", "已取消"))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
  }

  record Customer(long id, String account, String token) {}

  @SuppressWarnings("unchecked")
  Map<String, Object> data(ResponseEntity<Map> response) {
    return (Map<String, Object>) response.getBody().get("data");
  }

  long id(ResponseEntity<Map> response) {
    assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
    return ((Number) data(response).get("id")).longValue();
  }

  ResponseEntity<Map> call(String token, HttpMethod method, String path, Object body) {
    var headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    if (token != null) headers.setBearerAuth(token);
    return http.exchange(path, method, new HttpEntity<>(body, headers), Map.class);
  }

  ResponseEntity<Map> get(String token, String path) {
    return call(token, HttpMethod.GET, path, null);
  }

  ResponseEntity<Map> post(String token, String path, Object body) {
    return call(token, HttpMethod.POST, path, body);
  }

  ResponseEntity<Map> put(String token, String path, Object body) {
    return call(token, HttpMethod.PUT, path, body);
  }

  String login(boolean isAdmin, String account, String value) {
    var result =
        post(
            null,
            "/api/v1/" + (isAdmin ? "admin" : "client") + "/auth/login",
            Map.of(isAdmin ? "login_account" : "account", account, "password", value));
    assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
    return (String) data(result).get("token");
  }

  @SuppressWarnings("unchecked")
  List<Map<String, Object>> contacts(long customer) {
    return (List<Map<String, Object>>)
        data(get(admin, "/api/v1/admin/agents/" + customer)).get("contacts");
  }

  Map<String, Object> contactBody(Map<String, Object> source) {
    var result = new HashMap<String, Object>(source);
    result.keySet().removeAll(Set.of("province_name", "city_name", "district_name"));
    result.put("is_default", Values.id(source, "is_default") == 1);
    return result;
  }

  @Test
  void customerProfileRequiresAnEmployedManagerAndPreservesCorporateInformation() {
    assertThat(post(admin, "/api/v1/admin/agents", Map.of("name", prefix)).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    long person =
        id(
            post(
                admin,
                "/api/v1/admin/business-persons",
                Map.of("name", prefix + "_leaving", "status", 1)));
    try {
      assertThat(
              put(admin, "/api/v1/admin/business-persons/" + person, Map.of("status", 2))
                  .getStatusCode())
          .isEqualTo(HttpStatus.OK);
      assertThat(
              post(admin, "/api/v1/admin/agents", Map.of("name", prefix, "manager_id", person))
                  .getStatusCode())
          .isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(data(get(admin, "/api/v1/admin/agents/form-options")).toString())
          .doesNotContain(prefix + "_leaving");
      long customer =
          id(
              post(
                  admin,
                  "/api/v1/admin/agents",
                  Map.of(
                      "name",
                      prefix + "_corporate",
                      "manager_id",
                      customerManager,
                      "phone",
                      "13900000000",
                      "legal_representative",
                      "张法人",
                      "business_license_no",
                      "91310000123456789X",
                      "registered_address",
                      "上海市测试路1号",
                      "registered_capital",
                      "123456.78",
                      "contacts",
                      List.of())));
      agents.add(customer);
      var detail = data(get(admin, "/api/v1/admin/agents/" + customer));
      assertThat(detail)
          .containsEntry("legal_representative", "张法人")
          .containsEntry("business_license_no", "91310000123456789X");
      decimal(detail, "registered_capital", "123456.78");
      assertThat(contacts(customer)).isEmpty();
      assertThat(
              call(
                      admin,
                      HttpMethod.DELETE,
                      "/api/v1/admin/business-persons/" + customerManager,
                      null)
                  .getStatusCode())
          .isEqualTo(HttpStatus.CONFLICT);
      assertThat(
              put(admin, "/api/v1/admin/agents/" + customer, Map.of("registered_capital", "-1"))
                  .getStatusCode())
          .isEqualTo(HttpStatus.BAD_REQUEST);
    } finally {
      db.update("DELETE FROM business_persons WHERE id=:id", Map.of("id", person));
    }
  }

  @Test
  void customerContactsRetainIdsMoveDefaultsAndRejectInvalidBatchesAtomically() {
    var customer = customer("0", "0");
    String path = "/api/v1/admin/agents/" + customer.id();
    assertThat(
            put(
                    admin,
                    path,
                    Map.of(
                        "contacts",
                        List.of(
                            Map.of(
                                "name",
                                "张三",
                                "phone",
                                "13800000001",
                                "landline",
                                "021-12345678",
                                "department",
                                "采购部",
                                "email",
                                "one@example.com",
                                "is_default",
                                true),
                            Map.of("name", "李四", "is_default", false))))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    var original = contacts(customer.id());
    var one = contactBody(original.get(0));
    var two = contactBody(original.get(1));
    assertThat(
            put(
                    admin,
                    path,
                    Map.of(
                        "name",
                        "should-rollback",
                        "contacts",
                        List.of(one, Map.of("name", "", "is_default", false))))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(data(get(admin, path)).get("name")).isNotEqualTo("should-rollback");
    assertThat(contacts(customer.id())).isEqualTo(original);
    var secondDefault = new HashMap<>(two);
    secondDefault.put("is_default", true);
    assertThat(put(admin, path, Map.of("contacts", List.of(one, secondDefault))).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(contacts(customer.id())).isEqualTo(original);
    assertThatThrownBy(
            () ->
                db.update(
                    "UPDATE customer_contacts SET is_default=1 WHERE id=:id",
                    Map.of("id", two.get("id"))))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    one.put("is_default", false);
    two.put("is_default", true);
    two.put("name", "李四新");
    assertThat(put(admin, path, Map.of("contacts", List.of(two, one))).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(contacts(customer.id()).stream().map(r -> r.get("id")))
        .containsExactly(two.get("id"), one.get("id"));
    assertThat(data(get(admin, path)).get("contact_person")).isEqualTo("李四新");
    assertThat(
            put(
                    customer.token(),
                    "/api/v1/client/profile",
                    Map.of("contact_person", "客户端更新", "email", "client@example.com"))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(contacts(customer.id()).getFirst())
        .containsEntry("name", "客户端更新")
        .containsEntry("email", "client@example.com");
    var other = customer("0", "0");
    assertThat(
            put(admin, "/api/v1/admin/agents/" + other.id(), Map.of("contacts", List.of(one)))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(put(admin, path, Map.of("contacts", List.of())).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(contacts(customer.id())).isEmpty();
  }

  @Test
  void customerRegionSelectionValidatesAncestryAndAllowsGenuineLeafRegions() {
    var customer = customer("0", "0");
    String path = "/api/v1/admin/agents/" + customer.id();
    var chain =
        db.rows(
                "SELECT p.code province_code,c.code city_code,d.code district_code FROM"
                    + " administrative_regions p JOIN administrative_regions c ON"
                    + " c.parent_code=p.code JOIN administrative_regions d ON d.parent_code=c.code"
                    + " WHERE p.name='广东省' ORDER BY d.code LIMIT 1",
                Map.of())
            .getFirst();
    var row = new HashMap<String, Object>(chain);
    row.put("name", "地址联系人");
    row.put("address", "测试街道1号");
    row.put("is_default", true);
    assertThat(put(admin, path, Map.of("contacts", List.of(row))).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    var original = contacts(customer.id());
    row.put("province_code", "110000000000");
    assertThat(put(admin, path, Map.of("contacts", List.of(row))).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    row.putAll(chain);
    row.remove("district_code");
    assertThat(put(admin, path, Map.of("contacts", List.of(row))).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    row.put("name", "first\nsecond");
    assertThat(put(admin, path, Map.of("contacts", List.of(row))).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(contacts(customer.id())).isEqualTo(original);
    String leaf =
        db.rows(
                "SELECT p.code FROM administrative_regions p WHERE p.level=1 AND NOT EXISTS(SELECT"
                    + " 1 FROM administrative_regions c WHERE c.parent_code=p.code) LIMIT 1",
                Map.of())
            .getFirst()
            .get("code")
            .toString();
    assertThat(
            put(
                    admin,
                    path,
                    Map.of("contacts", List.of(Map.of("name", "特殊地区", "province_code", leaf))))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(data(get(admin, "/api/v1/admin/regions")).get("items")).asList().hasSize(34);
    assertThat(get(customer.token(), "/api/v1/admin/regions").getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
  }

  @BeforeAll
  void authenticate() {
    admin = login(true, System.getenv("BOOTSTRAP_ACCOUNT"), System.getenv("BOOTSTRAP_PASSWORD"));
    customerManager =
        db.insert("business_persons", Map.of("name", prefix + "_manager", "status", 1));
    operator =
        db.insert(
            "operator_configs",
            Map.of(
                "code",
                prefix,
                "name",
                prefix,
                "adapter_class",
                "verification-only",
                "config",
                "{}"));
  }

  Customer customer(String balance, String credit) {
    return customer(balance, credit, 1, null);
  }

  @Test
  void customerAccountsDefaultClosedAndRequireCredentialsOnlyWhenEnabled() {
    String account = prefix + "_switch" + (++sequence);
    long id =
        id(
            post(
                admin,
                "/api/v1/admin/agents",
                Map.of("name", account, "manager_id", customerManager)));
    agents.add(id);
    String path = "/api/v1/admin/agents/" + id;
    assertThat(data(get(admin, path)).get("account_enabled")).isEqualTo(0);
    assertThat(data(get(admin, path)).get("has_credentials")).isEqualTo(0);
    assertThat(
            post(
                    null,
                    "/api/v1/client/auth/login",
                    Map.of("account", account, "password", password))
                .getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(put(admin, path, Map.of("login_account", account)).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(put(admin, path, Map.of("account_enabled", true)).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            put(admin, path, Map.of("account_enabled", true, "login_account", account))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(put(admin, path, Map.of("account_enabled", "true")).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            post(
                    admin,
                    "/api/v1/admin/agents",
                    Map.of(
                        "name",
                        account + "bad",
                        "login_account",
                        account,
                        "login_password",
                        password))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            put(
                    admin,
                    path,
                    Map.of(
                        "account_enabled",
                        true,
                        "login_account",
                        account,
                        "login_password",
                        password))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    String token = login(false, account, password);
    assertThat(get(token, "/api/v1/client/auth/me").getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(data(get(admin, path)).get("has_credentials")).isEqualTo(1);
  }

  @Test
  void disablingCustomerRequiresConfirmationAndPermanentlyRevokesOldSessions() {
    var c = customer("12", "3");
    String path = "/api/v1/admin/agents/" + c.id();
    assertThat(put(admin, path, Map.of("account_enabled", false)).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            put(admin, path, Map.of("account_enabled", false, "confirm_account_disable", false))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(get(c.token(), "/api/v1/client/auth/me").getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(
            put(admin, path, Map.of("account_enabled", false, "confirm_account_disable", true))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(get(c.token(), "/api/v1/client/auth/me").getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(
            post(
                    null,
                    "/api/v1/client/auth/login",
                    Map.of("account", c.account(), "password", password))
                .getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(
            put(admin, path, Map.of("login_password", "Replacement!Password2468")).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(put(admin, path, Map.of("name", c.account() + " updated")).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    var detail = data(get(admin, path));
    assertThat(new BigDecimal(detail.get("balance").toString())).isEqualByComparingTo("12.00");
    assertThat(detail.get("login_account")).isEqualTo(c.account());
    assertThat(detail.get("status")).isEqualTo(1);
    assertThat(put(admin, path, Map.of("account_enabled", true)).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(get(c.token(), "/api/v1/client/auth/me").getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
    String fresh = login(false, c.account(), password);
    assertThat(get(fresh, "/api/v1/client/auth/me").getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(put(admin, path, Map.of("status", 2)).getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(get(fresh, "/api/v1/client/auth/me").getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void disablingParentLoginPreservesChildBusinessAndLogin() {
    var parent = customer("0", "0");
    var child = customer("0", "0", 2, parent.id());
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/agents/" + parent.id(),
                    Map.of("account_enabled", false, "confirm_account_disable", true))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(get(child.token(), "/api/v1/client/auth/me").getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(get(child.token(), "/api/v1/client/profile").getStatusCode())
        .isEqualTo(HttpStatus.OK);
    var another = customer("0", "0", 2, parent.id());
    assertThat(get(another.token(), "/api/v1/client/auth/me").getStatusCode())
        .isEqualTo(HttpStatus.OK);
  }

  Customer customer(String balance, String credit, int level, Long parent) {
    String account = prefix + "_c" + (++sequence);
    var body = new HashMap<String, Object>();
    body.put("name", account);
    body.put("manager_id", customerManager);
    body.put("account_enabled", true);
    body.put("login_account", account);
    body.put("login_password", password);
    body.put("agent_level", level);
    body.put("balance", balance);
    body.put("credit_limit", credit);
    if (parent != null) body.put("parent_id", parent);
    long id = id(post(admin, "/api/v1/admin/agents", body));
    agents.add(id);
    return new Customer(id, account, login(false, account, password));
  }

  long bill(
      Customer c,
      String month,
      String type,
      String value,
      String status,
      String payStatus,
      String cardFee) {
    return db.insert(
        "monthly_bills",
        Map.of(
            "agent_id",
            c.id(),
            "bill_month",
            month,
            "bill_type",
            type,
            "total_amount",
            new BigDecimal(value),
            "bill_status",
            status,
            "payment_status",
            payStatus,
            "postpaid_card_fee",
            new BigDecimal(cardFee)));
  }

  Map<String, Object> wallet(Customer c) {
    return db.one("SELECT * FROM wallets WHERE agent_id=:id", Map.of("id", c.id()));
  }

  void decimal(Map<String, Object> row, String field, String value) {
    assertThat(new BigDecimal(row.get(field).toString())).isEqualByComparingTo(value);
  }

  long count(String sql, long id) {
    return db.count(sql, Map.of("id", id));
  }

  @Test
  void clientCannotEnterAdministrationOrForgeTenantScope() {
    var a = customer("10", "0");
    var b = customer("0", "0");
    assertThat(get(a.token(), "/api/v1/admin/agents").getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(get(admin, "/api/v1/client/wallet").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(get(null, "/api/v1/admin/agents").getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
    long bBill = bill(b, "202601", "postpaid", "10", "已出", "待支付", "0");
    assertThat(get(a.token(), "/api/v1/client/monthly-bills/" + bBill).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    var foreign =
        post(
            a.token(),
            "/api/v1/client/monthly-bills/" + bBill + "/pay",
            Map.of("payment_status", "paid"));
    assertThat(foreign.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  void rechargeApprovalRecordsPaymentWithoutCreditingWalletUnderConcurrency() throws Exception {
    var c = customer("10", "0");
    long order =
        id(
            post(
                c.token(),
                "/api/v1/client/recharge-orders",
                Map.of(
                    "amount",
                    "23.45",
                    "amount_type",
                    "bank_transfer",
                    "payment_status",
                    "unpaid")));
    try (var pool = Executors.newFixedThreadPool(2)) {
      var latch = new CountDownLatch(1);
      Callable<Integer> task =
          () -> {
            latch.await();
            return put(
                    admin,
                    "/api/v1/admin/recharge-orders/" + order + "/approve",
                    Map.of("payment_status", "paid"))
                .getStatusCode()
                .value();
          };
      var first = pool.submit(task);
      var second = pool.submit(task);
      latch.countDown();
      assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(200, 200);
    }
    decimal(wallet(c), "balance", "10");
    decimal(wallet(c), "total_recharged", "0");
    assertThat(
            count(
                "SELECT COUNT(*) FROM wallet_logs WHERE ref_id=:id AND log_type='recharge'", order))
        .isZero();
  }

  @Test
  void frozenWalletDoesNotBlockManualReceiptApproval() {
    var c = customer("10", "0");
    long order =
        id(
            post(
                c.token(),
                "/api/v1/client/recharge-orders",
                Map.of("amount", "5", "amount_type", "wechat", "payment_status", "unpaid")));
    db.update("UPDATE wallets SET status=2 WHERE agent_id=:id", Map.of("id", c.id()));
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/recharge-orders/" + order + "/approve",
                    Map.of("payment_status", "paid"))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(
            db.one("SELECT status FROM recharge_orders WHERE id=:id", Map.of("id", order))
                .get("status"))
        .isEqualTo("approved");
    decimal(wallet(c), "balance", "10");
    assertThat(
            count(
                "SELECT COUNT(*) FROM wallet_logs WHERE ref_id=:id AND log_type='recharge'", order))
        .isZero();
  }

  @Test
  void rejectsInvalidAmountsAndProcessedRecharge() {
    var c = customer("0", "0");
    for (String amount : List.of("0", "-1", "1.001", "NaN", "10000000000"))
      assertThat(
              post(
                      c.token(),
                      "/api/v1/client/recharge-orders",
                      Map.of("amount", amount, "amount_type", "alipay"))
                  .getStatusCode())
          .isEqualTo(HttpStatus.BAD_REQUEST);
    long order =
        id(
            post(
                c.token(),
                "/api/v1/client/recharge-orders",
                Map.of("amount", "5", "amount_type", "alipay", "payment_status", "unpaid")));
    assertThat(
            put(admin, "/api/v1/admin/recharge-orders/" + order + "/reject", Map.of("remark", " "))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/recharge-orders/" + order + "/reject",
                    Map.of("remark", "凭证不符"))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/recharge-orders/" + order + "/approve",
                    Map.of("payment_status", "paid"))
                .getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    decimal(wallet(c), "balance", "0");
  }

  @Test
  void paymentVoucherIsStoredWithRegistrationAndRestrictedToAuthorizedReaders() {
    var customer = customer("0", "0");
    var other = customer("0", "0");
    byte[] pdf = "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.UTF_8);
    var upload = new org.springframework.util.LinkedMultiValueMap<String, Object>();
    upload.add("amount", "5.00");
    upload.add("amount_type", "bank_transfer");
    upload.add("registration_note", "线下付款说明");
    upload.add("voucher", new org.springframework.core.io.ByteArrayResource(pdf) {
      @Override public String getFilename() { return "receipt.pdf"; }
    });
    var headers = new HttpHeaders();
    headers.setBearerAuth(customer.token());
    headers.setContentType(MediaType.MULTIPART_FORM_DATA);
    long receipt = id(http.postForEntity(
        "/api/v1/client/recharge-orders", new HttpEntity<>(upload, headers), Map.class));
    var registration = db.one("SELECT * FROM recharge_orders WHERE id=:id", Map.of("id", receipt));
    assertThat(registration).containsEntry("registration_note", "线下付款说明");
    String tradeNo = (String) registration.get("trade_no");
    var list = get(admin, "/api/v1/admin/recharge-orders?trade_no=" + tradeNo);
    assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(list.getBody().get("items").toString()).contains("receipt.pdf", "线下付款说明");
    for (var reader : Map.of("client", customer.token(), "admin", admin).entrySet()) {
      var auth = new HttpHeaders();
      auth.setBearerAuth(reader.getValue());
      var file = http.exchange("/api/v1/" + reader.getKey() + "/recharge-orders/" + receipt + "/voucher",
          HttpMethod.GET, new HttpEntity<>(auth), byte[].class);
      assertThat(file.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(file.getHeaders().getContentDisposition().getFilename()).isEqualTo("receipt.pdf");
      assertThat(file.getBody()).containsExactly(pdf);
    }
    assertThat(get(other.token(), "/api/v1/client/recharge-orders/" + receipt + "/voucher").getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    var approved = put(admin, "/api/v1/admin/recharge-orders/" + receipt + "/approve",
        Map.of("payment_status", "paid", "payment_note", "已核对"));
    assertThat(data(approved)).containsEntry("registration_note", "线下付款说明")
        .containsEntry("payment_note", "已核对");
    decimal(wallet(customer), "balance", "0");
  }

  @Test
  void paymentDeclarationsRequireExplicitStateAndKeepTenantScopedHistory() {
    var c = customer("0", "0");
    var other = customer("0", "0");
    for (Object invalid : List.of("", "pending", true, 1))
      assertThat(
              post(
                      c.token(),
                      "/api/v1/client/recharge-orders",
                      Map.of("amount", "5", "amount_type", "wechat", "payment_status", invalid))
                  .getStatusCode())
          .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/recharge-orders",
                    Map.of("amount", "5", "amount_type", "wechat"))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    long recharge =
        id(
            post(
                c.token(),
                "/api/v1/client/recharge-orders",
                Map.of("amount", "5", "amount_type", "wechat", "payment_status", "unpaid")));
    String payment = "/api/v1/client/recharge-orders/" + recharge + "/payment";
    String history = "/api/v1/client/recharge-orders/" + recharge + "/payment-history";
    assertThat(
            post(c.token(), payment, Map.of("payment_status", "paid", "payment_note", "凭证A123"))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(post(other.token(), payment, Map.of("payment_status", "unpaid")).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(get(other.token(), history).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    var records = get(c.token(), history);
    assertThat(records.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat((List<?>) records.getBody().get("data")).hasSize(2);
    var confirmed =
        put(
            admin,
            "/api/v1/admin/recharge-orders/" + recharge + "/approve",
            Map.of("payment_status", "unpaid"));
    assertThat(confirmed.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(data(confirmed))
        .containsEntry("status", "approved")
        .containsEntry("payment_status", "unpaid");
    decimal(wallet(c), "balance", "0");
    decimal(wallet(c), "credit_used", "0");
    decimal(wallet(c), "frozen_amount", "0");
  }

  @Test
  void manualBillConfirmationAndCorrectionsNeverMoveHistoricalWalletFunds() {
    var c = customer("100", "100");
    db.update("UPDATE wallets SET frozen_amount=30 WHERE agent_id=:id", Map.of("id", c.id()));
    long bill = bill(c, "202602", "postpaid", "120", "已出", "待支付", "10");
    for (String status : List.of("paid", "paid", "unpaid")) {
      assertThat(
              post(
                      c.token(),
                      "/api/v1/client/monthly-bills/" + bill + "/pay",
                      Map.of("payment_status", status, "payment_note", "线下核对"))
                  .getStatusCode())
          .isEqualTo(HttpStatus.OK);
      decimal(wallet(c), "balance", "100");
      decimal(wallet(c), "credit_used", "0");
      decimal(wallet(c), "frozen_amount", "30");
    }
    assertThat(
            count(
                "SELECT COUNT(*) FROM wallet_logs WHERE ref_id=:id AND log_type='bill_payment'",
                bill))
        .isZero();
    assertThat(
            count(
                "SELECT COUNT(*) FROM payment_confirmations WHERE target_type='monthly_bills' AND"
                    + " target_id=:id",
                bill))
        .isEqualTo(3);
    assertThat(
            db.one(
                "SELECT payment_status,pay_time FROM monthly_bills WHERE id=:id",
                Map.of("id", bill)))
        .containsEntry("payment_status", "待支付")
        .containsEntry("pay_time", null);
  }

  @Test
  void zeroFundsAllowManualBillPaymentButUnissuedBillsStillRequireAmountVerification() {
    var c = customer("0", "0");
    long bill = bill(c, "202603", "suspend_keep", "20", "欠费", "待支付", "0");
    for (String status : List.of("unpaid", "paid"))
      assertThat(
              post(
                      c.token(),
                      "/api/v1/client/monthly-bills/" + bill + "/pay",
                      Map.of("payment_status", status))
                  .getStatusCode())
          .isEqualTo(HttpStatus.OK);
    decimal(wallet(c), "balance", "0");
    assertThat(
            count(
                "SELECT COUNT(*) FROM wallet_logs WHERE ref_id=:id AND log_type='bill_payment'",
                bill))
        .isZero();
    db.update(
        "UPDATE monthly_bills SET total_amount=1,bill_status='未出' WHERE id=:id",
        Map.of("id", bill));
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/monthly-bills/" + bill + "/pay",
                    Map.of("payment_status", "paid"))
                .getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
  }

  @Test
  void legacyPasswordIsUpgradedAndPasswordChangesRevokeTokens() throws Exception {
    var c = customer("0", "0");
    String salt = "1234567890abcdef", legacy = "old-password";
    String hash =
        salt
            + "$"
            + HexFormat.of()
                .formatHex(
                    MessageDigest.getInstance("SHA-256")
                        .digest((salt + legacy).getBytes(StandardCharsets.UTF_8)));
    db.update(
        "UPDATE agents SET login_password=:hash WHERE id=:id", Map.of("id", c.id(), "hash", hash));
    String token = login(false, c.account(), legacy);
    assertThat(
            db.one("SELECT login_password FROM agents WHERE id=:id", Map.of("id", c.id()))
                .get("login_password")
                .toString())
        .startsWith("$2");
    assertThat(get(c.token(), "/api/v1/client/wallet").getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(
            put(
                    token,
                    "/api/v1/client/auth/password",
                    Map.of("old_password", legacy, "new_password", "Replacement!Password2468"))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(get(token, "/api/v1/client/wallet").getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
    login(false, c.account(), "Replacement!Password2468");
  }

  @Test
  void hierarchyCardVisibilityAndSoftDeletionAreEnforced() {
    var a = customer("0", "0");
    var child = customer("0", "0", 2, a.id());
    var foreign = customer("0", "0");
    long visible =
        db.insert(
            "cards",
            Map.of(
                "iccid",
                prefix + "_v",
                "operator_id",
                operator,
                "agent_id",
                foreign.id(),
                "current_holder_agent_id",
                child.id()));
    cards.add(visible);
    long hidden =
        db.insert(
            "cards",
            Map.of("iccid", prefix + "_h", "operator_id", operator, "agent_id", foreign.id()));
    cards.add(hidden);
    assertThat(get(a.token(), "/api/v1/client/cards/" + visible).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(get(a.token(), "/api/v1/client/cards/" + hidden).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    var invalid =
        post(
            admin,
            "/api/v1/admin/agents",
            Map.of("name", prefix + "bad", "agent_level", 3, "parent_id", a.id()));
    assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            call(admin, HttpMethod.DELETE, "/api/v1/admin/agents/" + a.id(), null).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(get(child.token(), "/api/v1/client/wallet").getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(get(admin, "/api/v1/admin/agents/" + child.id()).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  void rolesTakeEffectOnExistingTokensAndCannotEscalate() {
    long carrier = pollingAccount("appid_password", 1);
    String pollingPath = "/api/v1/admin/carrier-accounts/" + carrier + "/api-call-rules";
    var pollingBody = Map.of("rules", List.of(pollingRule("reserved_2", "20", "分钟", "", 1)));
    long role =
        id(post(admin, "/api/v1/admin/roles", Map.of("name", prefix + "role" + (++sequence))));
    roles.add(role);
    String account = prefix + "_u" + (++sequence);
    long user =
        id(
            post(
                admin,
                "/api/v1/admin/admin-users",
                Map.of(
                    "name",
                    account,
                    "login_account",
                    account,
                    "password",
                    password,
                    "role_id",
                    role)));
    users.add(user);
    String token = login(true, account, password);
    assertThat(get(token, "/api/v1/admin/api-call-rules/accounts").getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(get(token, "/api/v1/admin/agents").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/auth/roles/" + role + "/permissions",
                    Map.of(
                        "permissions",
                        Map.of(
                            "/agents",
                            Map.of("view", true),
                            "/api_call_rules",
                            Map.of("view", true))))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(get(token, "/api/v1/admin/agents").getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(get(token, pollingPath).getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(put(token, pollingPath, pollingBody).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(post(token, "/api/v1/admin/agents", Map.of("name", "forbidden")).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(
            put(
                    token,
                    "/api/v1/admin/auth/roles/" + role + "/permissions",
                    Map.of("permissions", Map.of()))
                .getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/auth/roles/" + role + "/permissions",
                    Map.of(
                        "permissions",
                        Map.of("/api_call_rules", Map.of("view", true, "edit", true))))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(put(token, pollingPath, pollingBody).getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(
            put(
                    admin,
                    "/api/v1/admin/auth/roles/" + role + "/permissions",
                    Map.of("permissions", Map.of()))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(get(token, pollingPath).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(put(admin, "/api/v1/admin/roles/" + role, Map.of("status", 2)).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(get(token, "/api/v1/admin/agents").getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void partialUniqueBillKeysMatchSeparateBillingTypes() {
    var c = customer("0", "0");
    bill(c, "202604", "postpaid", "1", "已出", "待支付", "0");
    bill(c, "202604", "suspend_keep", "1", "已出", "待支付", "0");
    assertThatThrownBy(() -> bill(c, "202604", "postpaid", "2", "已出", "待支付", "0"))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    assertThatThrownBy(() -> bill(c, "202604", "suspend_keep", "2", "已出", "待支付", "0"))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    bill(c, "202604", "prepaid", "1", "已出", "待支付", "0");
    bill(c, "202604", "prepaid", "2", "已出", "待支付", "0");
  }

  @Test
  void allRegisteredReadPagesExecuteValidSqlAndHideCredentials() {
    for (String resource :
        List.of(
            "agents",
            "cards",
            "sim-card-inventories",
            "base-products",
            "suppliers",
            "carrier-accounts",
            "orders",
            "monthly-bills",
            "wallets",
            "wallet-logs",
            "async-tasks",
            "announcements",
            "card-types",
            "business-persons",
            "audit-events",
            "roles",
            "admin-users")) {
      var result = get(admin, "/api/v1/admin/" + resource);
      assertThat(result.getStatusCode()).as(resource).isEqualTo(HttpStatus.OK);
      assertThat(result.getBody().get("items").toString())
          .doesNotContain("login_password=", "password=", "api_secret=");
    }
    assertThat(get(admin, "/api/v1/admin/dashboard").getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(get(admin, "/api/v1/admin/agents?size=101").getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
  }

  @Test
  void clientsCreateOnlyDirectSubUnitsAndCannotBypassFinancialLevel() {
    var root = customer("0", "0");
    var foreign = customer("0", "0");
    String account = prefix + "_sub" + (++sequence);
    var created =
        post(
            root.token(),
            "/api/v1/client/sub-units",
            Map.of("name", account, "login_account", account, "login_password", password));
    long child = id(created);
    agents.add(child);
    assertThat(((Number) data(created).get("agent_level")).intValue()).isEqualTo(2);
    String childToken = login(false, account, password);
    assertThat(count("SELECT COUNT(*) FROM wallets WHERE agent_id=:id", child)).isZero();
    assertThat(get(root.token(), "/api/v1/client/sub-units").getBody().get("items").toString())
        .contains(account);
    assertThat(get(foreign.token(), "/api/v1/client/sub-units").getBody().get("items").toString())
        .doesNotContain(account);
    assertThat(
            post(
                    root.token(),
                    "/api/v1/client/sub-units",
                    Map.of(
                        "name",
                        "forged",
                        "login_account",
                        "forged",
                        "login_password",
                        password,
                        "agent_level",
                        1))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    for (String path : List.of("wallet", "monthly-bills", "wallet-logs", "recharge-orders"))
      assertThat(get(childToken, "/api/v1/client/" + path).getStatusCode())
          .as(path)
          .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(
            post(
                    childToken,
                    "/api/v1/client/recharge-orders",
                    Map.of("amount", "10", "amount_type", "alipay"))
                .getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    String grandAccount = account + "3";
    long grand =
        id(
            post(
                childToken,
                "/api/v1/client/sub-units",
                Map.of(
                    "name",
                    grandAccount,
                    "login_account",
                    grandAccount,
                    "login_password",
                    password)));
    agents.add(grand);
    String grandToken = login(false, grandAccount, password);
    assertThat(
            post(
                    grandToken,
                    "/api/v1/client/sub-units",
                    Map.of(
                        "name",
                        "too-deep",
                        "login_account",
                        "too-deep",
                        "login_password",
                        password))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            ((Map<?, ?>) data(get(grandToken, "/api/v1/client/auth/me")).get("user"))
                .get("agent_level"))
        .isEqualTo(3);
  }

  @Test
  void clientProfileAndNotificationsRemainTenantScoped() {
    var a = customer("0", "0");
    var b = customer("0", "0");
    assertThat(
            put(
                    a.token(),
                    "/api/v1/client/profile",
                    Map.of("phone", "13800001234", "contact_person", "Verification"))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(data(get(a.token(), "/api/v1/client/profile")).get("contact_person"))
        .isEqualTo("Verification");
    assertThat(
            put(a.token(), "/api/v1/client/profile", Map.of("status", 2, "credit_limit", 999))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    long notification =
        db.insert(
            "notifications",
            Map.of(
                "target_type",
                "agent",
                "target_id",
                a.id(),
                "notify_type",
                "bill",
                "content",
                prefix + "_private"));
    try {
      var own = get(a.token(), "/api/v1/client/notifications?is_read=0");
      assertThat(own.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(own.getBody().get("items").toString()).contains(prefix + "_private", "title=");
      assertThat(get(b.token(), "/api/v1/client/notifications").getBody().get("items").toString())
          .doesNotContain(prefix + "_private");
      assertThat(get(a.token(), "/api/v1/client/notifications?is_read=3").getStatusCode())
          .isEqualTo(HttpStatus.BAD_REQUEST);
    } finally {
      db.update("DELETE FROM notifications WHERE id=:id", Map.of("id", notification));
    }
  }

  @Test
  void supplierReferencesPreventDeletionAndInputCannotModifyUnknownFields() {
    long party =
        id(post(admin, "/api/v1/admin/contracting-parties", Map.of("name", prefix + "_party")));
    long supplier = 0;
    try {
      assertThat(
              post(
                      admin,
                      "/api/v1/admin/suppliers",
                      Map.of("name", "Invalid", "contact_phone", "123"))
                  .getStatusCode())
          .isEqualTo(HttpStatus.BAD_REQUEST);
      supplier =
          id(
              post(
                  admin,
                  "/api/v1/admin/suppliers",
                  Map.of(
                      "name",
                      prefix + "_supplier",
                      "contracting_party_id",
                      party,
                      "contact_phone",
                      "13800001234")));
      var savedSupplier = data(get(admin, "/api/v1/admin/suppliers/" + supplier));
      assertThat(savedSupplier.get("contracting_party_name")).isEqualTo(prefix + "_party");
      assertThat((String) savedSupplier.get("code")).matches("SU[0-9]{9}");
      assertThat(put(admin, "/api/v1/admin/suppliers/" + supplier, Map.of("code", "")).getStatusCode())
          .isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(
              call(admin, HttpMethod.DELETE, "/api/v1/admin/contracting-parties/" + party, null)
                  .getStatusCode())
          .isEqualTo(HttpStatus.CONFLICT);
      assertThat(
              put(admin, "/api/v1/admin/suppliers/" + supplier, Map.of("api_secret", "forged"))
                  .getStatusCode())
          .isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(
              put(admin, "/api/v1/admin/suppliers/" + supplier, Map.of("status", 2))
                  .getStatusCode())
          .isEqualTo(HttpStatus.OK);
    } finally {
      if (supplier > 0) db.update("DELETE FROM suppliers WHERE id=:id", Map.of("id", supplier));
      db.update("DELETE FROM contracting_parties WHERE id=:id", Map.of("id", party));
    }
  }

  long transferableCard(Customer owner, String phone) {
    if (transferSupplier == 0) {
      transferSupplier = db.insert("suppliers", Map.of("name", prefix + "_supplier"));
      transferCarrier =
          db.insert(
              "carrier_accounts",
              Map.of("supplier_id", transferSupplier, "name", prefix + "_carrier"));
    }
    String iccid = prefix + (++sequence);
    long card =
        db.insert("cards", Map.of("iccid", iccid, "operator_id", operator, "agent_id", owner.id()));
    cards.add(card);
    long inventory =
        db.insert(
            "sim_card_inventories",
            Map.of(
                "card_id",
                card,
                "supplier_id",
                transferSupplier,
                "carrier_account_id",
                transferCarrier,
                "billing_mode",
                "预付"));
    db.insert(
        "agent_sim_cards",
        Map.of(
            "sim_inventory_id",
            inventory,
            "agent_id",
            owner.id(),
            "iccid",
            iccid,
            "msisdn",
            phone));
    return card;
  }

  Map<String, Object> transferBody(long card, String type, Long target, boolean confirmed) {
    var body = new HashMap<String, Object>();
    body.put(
        "iccids",
        List.of(db.one("SELECT iccid FROM cards WHERE id=:id", Map.of("id", card)).get("iccid")));
    body.put("transfer_type", type);
    body.put("deep_confirm", confirmed);
    if (target != null) body.put("target_agent_id", target);
    return body;
  }

  @Test
  void cardTransferHierarchyConfirmationAndFinancialOwnership() {
    Customer root = customer("100", "0"),
        child = customer("0", "0", 2, root.id()),
        sibling = customer("0", "0", 2, root.id()),
        grand = customer("0", "0", 3, child.id()),
        foreign = customer("0", "0");
    long card = transferableCard(root, "13800000001");
    @SuppressWarnings("unchecked")
    var targetOptions =
        (List<Map<String, Object>>)
            data(get(root.token(), "/api/v1/client/card-transfers/form-options")).get("targets");
    assertThat(targetOptions.stream().map(row -> ((Number) row.get("id")).longValue()).toList())
        .containsExactlyInAnyOrder(child.id(), sibling.id());
    String iccid =
        db.one("SELECT iccid FROM cards WHERE id=:id", Map.of("id", card)).get("iccid").toString();
    var body = transferBody(card, "transfer", child.id(), false);
    body.put("iccids", List.of(iccid, "13800000001", iccid));
    var transferred = post(root.token(), "/api/v1/client/card-transfers", body);
    assertThat(transferred.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(data(transferred).get("success_count")).isEqualTo(1);
    assertThat(get(child.token(), "/api/v1/client/cards/" + card).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(
            post(
                    child.token(),
                    "/api/v1/client/card-transfers",
                    transferBody(card, "transfer", grand.id(), false))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    var confirmation =
        post(
            root.token(),
            "/api/v1/client/card-transfers",
            transferBody(card, "transfer_again", sibling.id(), false));
    assertThat(data(confirmation).get("need_confirm")).isEqualTo(true);
    assertThat(count("SELECT COUNT(*) FROM card_transfer_records WHERE card_id=:id", card))
        .isEqualTo(2);
    assertThat(
            post(
                    root.token(),
                    "/api/v1/client/card-transfers",
                    transferBody(card, "transfer_again", sibling.id(), true))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    var row =
        db.one(
            "SELECT agent_id,current_holder_agent_id FROM cards WHERE id=:id", Map.of("id", card));
    assertThat(Values.id(row, "agent_id")).isEqualTo(root.id());
    assertThat(Values.id(row, "current_holder_agent_id")).isEqualTo(sibling.id());
    assertThat(get(grand.token(), "/api/v1/client/cards/" + card).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(
            get(foreign.token(), "/api/v1/client/card-transfers").getBody().get("items").toString())
        .doesNotContain(iccid);
    assertThat(
            post(
                    root.token(),
                    "/api/v1/client/card-transfers",
                    transferBody(card, "revert", null, false))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(
            db.one("SELECT current_holder_agent_id FROM cards WHERE id=:id", Map.of("id", card))
                .get("current_holder_agent_id"))
        .isNull();
    decimal(wallet(root), "balance", "100");
    assertThat(count("SELECT COUNT(*) FROM card_transfer_records WHERE card_id=:id", card))
        .isEqualTo(4);
    assertThat(
            post(
                    root.token(),
                    "/api/v1/client/card-transfers",
                    transferBody(card, "transfer", grand.id(), false))
                .getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    post(
        root.token(),
        "/api/v1/client/card-transfers",
        transferBody(card, "transfer", child.id(), false));
    post(
        child.token(),
        "/api/v1/client/card-transfers",
        transferBody(card, "transfer", grand.id(), false));
    assertThat(
            post(
                    child.token(),
                    "/api/v1/client/card-transfers",
                    transferBody(card, "revert", null, false))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(
            Values.id(
                db.one(
                    "SELECT current_holder_agent_id FROM cards WHERE id=:id", Map.of("id", card)),
                "current_holder_agent_id"))
        .isEqualTo(child.id());
    assertThat(get(child.token(), "/api/v1/client/cards/" + card).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(
            get(admin, "/api/v1/admin/card-transfers?iccid=" + iccid)
                .getBody()
                .get("items")
                .toString())
        .contains("transfer_again");
  }

  @Test
  void cardTransferRejectsAmbiguousForeignAndMixedInvalidBatches() throws Exception {
    Customer root = customer("0", "0"),
        child = customer("0", "0", 2, root.id()),
        foreign = customer("0", "0");
    long first = transferableCard(root, "13800000002"),
        second = transferableCard(root, "13800000002"),
        hidden = transferableCard(foreign, "13800000003");
    var body = transferBody(first, "transfer", child.id(), false);
    String iccid = (String) ((List<?>) body.get("iccids")).getFirst();
    byte[] workbook;
    try (var book = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
        var out = new java.io.ByteArrayOutputStream()) {
      var sheet = book.createSheet();
      var header = sheet.createRow(0);
      header.createCell(0).setCellValue("备注");
      header.createCell(1).setCellValue("ICCID");
      sheet.createRow(1).createCell(1).setCellValue(iccid);
      sheet.createRow(2).createCell(0).setCellValue("忽略其他列");
      sheet.createRow(3).createCell(1).setCellValue(iccid);
      book.write(out);
      workbook = out.toByteArray();
    }
    var headers = new HttpHeaders();
    headers.setBearerAuth(root.token());
    headers.setContentType(MediaType.MULTIPART_FORM_DATA);
    var form = new org.springframework.util.LinkedMultiValueMap<String, Object>();
    form.add("file", new org.springframework.core.io.ByteArrayResource(workbook) {
      @Override public String getFilename() { return "cards.xlsx"; }
    });
    var parsed = http.postForEntity("/api/v1/client/card-transfers/import-iccids",
        new HttpEntity<>(form, headers), Map.class);
    assertThat(parsed.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(data(parsed).get("iccids")).isEqualTo(List.of(iccid));

    body.put("iccids", List.of("13800000002"));
    assertThat(post(root.token(), "/api/v1/client/card-transfers", body).getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    body.put("iccid_only", true);
    assertThat(post(root.token(), "/api/v1/client/card-transfers", body).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    body.remove("iccid_only");
    body.put("iccids", List.of("13800000003"));
    var denied = post(root.token(), "/api/v1/client/card-transfers", body);
    body.put("iccids", List.of("missing_card"));
    var missing = post(root.token(), "/api/v1/client/card-transfers", body);
    assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(denied.getBody()).isEqualTo(missing.getBody());
    body = transferBody(first, "transfer", child.id(), false);
    body.put("iccids", List.of(((List<?>) body.get("iccids")).getFirst(), "missing_card"));
    assertThat(post(root.token(), "/api/v1/client/card-transfers", body).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(count("SELECT COUNT(*) FROM card_transfer_records WHERE card_id=:id", first))
        .isZero();
    assertThat(
            db.one("SELECT current_holder_agent_id FROM cards WHERE id=:id", Map.of("id", first))
                .get("current_holder_agent_id"))
        .isNull();
    db.update("UPDATE cards SET deleted_at=NOW(6) WHERE id=:id", Map.of("id", second));
    assertThat(
            post(
                    root.token(),
                    "/api/v1/client/card-transfers",
                    transferBody(second, "transfer", child.id(), false))
                .getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(
            post(
                    root.token(),
                    "/api/v1/client/card-transfers",
                    transferBody(hidden, "transfer", child.id(), false))
                .getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    var mismatch = new HashMap<>(transferBody(first, "transfer", child.id(), false));
    db.update(
        "UPDATE cards SET current_holder_agent_id=:holder WHERE id=:id",
        Map.of("holder", child.id(), "id", first));
    assertThat(post(root.token(), "/api/v1/client/card-transfers", mismatch).getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
  }

  @Test
  void concurrentTransfersWriteOneRecordAndKeepCardCopiesConsistent() throws Exception {
    Customer root = customer("0", "0"),
        child = customer("0", "0", 2, root.id()),
        sibling = customer("0", "0", 2, root.id());
    long card = transferableCard(root, "13800000004");
    try (var executor = Executors.newFixedThreadPool(2)) {
      var a =
          executor.submit(
              () ->
                  post(
                          root.token(),
                          "/api/v1/client/card-transfers",
                          transferBody(card, "transfer", child.id(), false))
                      .getStatusCode()
                      .value());
      var b =
          executor.submit(
              () ->
                  post(
                          root.token(),
                          "/api/v1/client/card-transfers",
                          transferBody(card, "transfer", sibling.id(), false))
                      .getStatusCode()
                      .value());
      assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(200, 409);
    }
    assertThat(count("SELECT COUNT(*) FROM card_transfer_records WHERE card_id=:id", card))
        .isEqualTo(1);
    assertThat(
            count(
                "SELECT COUNT(*) FROM cards c JOIN agent_sim_cards a ON a.iccid=c.iccid WHERE"
                    + " c.id=:id AND a.current_holder_agent_id=c.current_holder_agent_id AND"
                    + " a.agent_id=c.agent_id",
                card))
        .isEqualTo(1);
  }

  @Test
  void creditRepaymentPreservesFrozenFundsAndProvidesScopedLedger() {
    var c = customer("100", "200");
    var other = customer("999", "999");
    var child = customer("0", "0", 2, c.id());
    var initialOwnLogs =
        ((Number) get(c.token(), "/api/v1/client/credit-logs").getBody().get("total")).intValue();
    var initialOtherLogs = get(other.token(), "/api/v1/client/credit-logs").getBody().get("total");
    db.update(
        "UPDATE wallets SET credit_used=80,frozen_amount=60 WHERE agent_id=:id",
        Map.of("id", c.id()));
    var summary = data(get(c.token(), "/api/v1/client/wallet"));
    decimal(summary, "available_balance", "40");
    decimal(summary, "locked_amount", "60");
    decimal(summary, "available", "160");
    decimal(data(get(c.token(), "/api/v1/client/credit")), "used_credit", "80");
    long record =
        db.insert(
            "credit_records",
            Map.of("agent_id", c.id(), "credit_limit", new BigDecimal("200"), "allocator", prefix));
    var records = get(c.token(), "/api/v1/client/credit-records");
    assertThat(records.getBody().get("total")).isEqualTo(1);
    assertThat(records.getBody().toString()).contains("id=" + record);
    assertThat(get(other.token(), "/api/v1/client/credit-records").getBody().get("total"))
        .isEqualTo(0);
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/credit/repay",
                    Map.of(
                        "amount",
                        "40.01",
                        "request_id",
                        UUID.randomUUID().toString(),
                        "payment_status",
                        "unpaid"))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    decimal(wallet(c), "balance", "100");
    decimal(wallet(c), "credit_used", "80");
    var body =
        Map.of(
            "amount",
            "23.45",
            "request_id",
            UUID.randomUUID().toString(),
            "payment_status",
            "paid");
    var paid = post(c.token(), "/api/v1/client/credit/repay", body);
    assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(data(paid).get("replayed")).isEqualTo(false);
    decimal(wallet(c), "balance", "100");
    decimal(wallet(c), "credit_used", "56.55");
    decimal(wallet(c), "frozen_amount", "60");
    var replay = post(c.token(), "/api/v1/client/credit/repay", body);
    assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(data(replay).get("id")).isEqualTo(data(paid).get("id"));
    assertThat(data(replay).get("replayed")).isEqualTo(true);
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/credit/repay",
                    Map.of(
                        "amount",
                        "10",
                        "request_id",
                        body.get("request_id"),
                        "payment_status",
                        "paid"))
                .getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    var log =
        db.one(
            "SELECT * FROM wallet_logs WHERE wallet_id=:id AND log_type='credit_repay'",
            Map.of("id", wallet(c).get("id")));
    decimal(log, "amount", "0");
    decimal(log, "balance_before", "100");
    decimal(log, "balance_after", "100");
    decimal(log, "credit_used_before", "80");
    decimal(log, "credit_used_after", "56.55");
    assertThat(get(c.token(), "/api/v1/client/credit-logs").getBody().get("total"))
        .isEqualTo(initialOwnLogs + 1);
    assertThat(get(other.token(), "/api/v1/client/credit-logs").getBody().get("total"))
        .isEqualTo(initialOtherLogs);
    for (String path : List.of("wallet", "credit", "credit-logs", "credit-records")) {
      assertThat(get(child.token(), "/api/v1/client/" + path).getStatusCode())
          .isEqualTo(HttpStatus.FORBIDDEN);
      assertThat(get(admin, "/api/v1/client/" + path).getStatusCode())
          .isEqualTo(HttpStatus.FORBIDDEN);
    }
    assertThat(post(child.token(), "/api/v1/client/credit/repay", body).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
  }

  @Test
  void creditRepaymentRejectsInvalidAmountsButFrozenWalletDoesNotBlockOfflinePayment() {
    var c = customer("50", "100");
    var initialLogs =
        count("SELECT COUNT(*) FROM wallet_logs WHERE wallet_id=:id", Values.id(wallet(c), "id"));
    db.update("UPDATE wallets SET credit_used=20 WHERE agent_id=:id", Map.of("id", c.id()));
    for (Object value :
        List.of("0", "-1", "0.001", "10000000000", "NaN", true, Map.of("amount", 1)))
      assertThat(
              post(c.token(), "/api/v1/client/credit/repay", Map.of("amount", value))
                  .getStatusCode())
          .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(post(c.token(), "/api/v1/client/credit/repay", Map.of()).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/credit/repay",
                    Map.of("amount", "1", "agent_id", c.id()))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/credit/repay",
                    Map.of("amount", "1", "request_id", "bad"))
                .getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/credit/repay",
                    Map.of(
                        "amount",
                        "20.01",
                        "request_id",
                        UUID.randomUUID().toString(),
                        "payment_status",
                        "paid"))
                .getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    db.update("UPDATE wallets SET status=2 WHERE agent_id=:id", Map.of("id", c.id()));
    assertThat(
            post(
                    c.token(),
                    "/api/v1/client/credit/repay",
                    Map.of(
                        "amount",
                        "10",
                        "request_id",
                        UUID.randomUUID().toString(),
                        "payment_status",
                        "paid"))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    decimal(wallet(c), "balance", "50");
    decimal(wallet(c), "credit_used", "10");
    assertThat(
            count(
                "SELECT COUNT(*) FROM wallet_logs WHERE wallet_id=:id", Values.id(wallet(c), "id")))
        .isEqualTo(initialLogs + 1);
  }

  @Test
  void creditRepaymentConcurrentRetriesAreIdempotentAndDistinctRequestsCannotOverspend()
      throws Exception {
    var c = customer("50", "100");
    db.update("UPDATE wallets SET credit_used=40 WHERE agent_id=:id", Map.of("id", c.id()));
    var body =
        Map.of(
            "amount", "30", "request_id", UUID.randomUUID().toString(), "payment_status", "paid");
    try (var pool = Executors.newFixedThreadPool(2)) {
      var latch = new CountDownLatch(1);
      Callable<ResponseEntity<Map>> task =
          () -> {
            latch.await();
            return post(c.token(), "/api/v1/client/credit/repay", body);
          };
      var a = pool.submit(task);
      var b = pool.submit(task);
      latch.countDown();
      var first = a.get(20, TimeUnit.SECONDS);
      var second = b.get(20, TimeUnit.SECONDS);
      assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(List.of(data(first).get("replayed"), data(second).get("replayed")))
          .containsExactlyInAnyOrder(true, false);
      assertThat(data(first).get("id")).isEqualTo(data(second).get("id"));
    }
    decimal(wallet(c), "balance", "50");
    decimal(wallet(c), "credit_used", "10");
    try (var pool = Executors.newFixedThreadPool(2)) {
      var latch = new CountDownLatch(1);
      Callable<Integer> task =
          () -> {
            latch.await();
            return post(
                    c.token(),
                    "/api/v1/client/credit/repay",
                    Map.of(
                        "amount",
                        "7",
                        "request_id",
                        UUID.randomUUID().toString(),
                        "payment_status",
                        "paid"))
                .getStatusCode()
                .value();
          };
      var a = pool.submit(task);
      var b = pool.submit(task);
      latch.countDown();
      assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(200, 409);
    }
    decimal(wallet(c), "balance", "50");
    decimal(wallet(c), "credit_used", "3");
    assertThat(
            count(
                "SELECT COUNT(*) FROM wallet_logs WHERE wallet_id=:id AND log_type='credit_repay'",
                Values.id(wallet(c), "id")))
        .isEqualTo(2);
  }

  @AfterAll
  void cleanupOwnedFixtures() {
    for (long account : pollingAccounts) {
      db.update("DELETE FROM api_call_rules WHERE carrier_account_id=:id", Map.of("id", account));
      db.update("DELETE FROM carrier_accounts WHERE id=:id", Map.of("id", account));
    }
    for (long supplier : pollingSuppliers)
      db.update("DELETE FROM suppliers WHERE id=:id", Map.of("id", supplier));
    for (long card : cards) {
      db.update("DELETE FROM card_transfer_records WHERE card_id=:id", Map.of("id", card));
      db.update(
          "DELETE a FROM agent_sim_cards a JOIN sim_card_inventories i ON i.id=a.sim_inventory_id"
              + " WHERE i.card_id=:id",
          Map.of("id", card));
      db.update("DELETE FROM sim_card_inventories WHERE card_id=:id", Map.of("id", card));
      db.update("DELETE FROM cards WHERE id=:id", Map.of("id", card));
    }
    if (transferCarrier > 0) {
      db.update(
          "DELETE FROM api_call_rules WHERE carrier_account_id=:id", Map.of("id", transferCarrier));
      db.update("DELETE FROM carrier_accounts WHERE id=:id", Map.of("id", transferCarrier));
    }
    if (transferSupplier > 0)
      db.update("DELETE FROM suppliers WHERE id=:id", Map.of("id", transferSupplier));
    if (operator > 0)
      db.update("DELETE FROM operator_configs WHERE id=:id", Map.of("id", operator));
    Collections.reverse(agents);
    for (long agent : agents) {
      for (String table :
          List.of("purchase_orders", "recharge_orders", "monthly_bills", "credit_repayments"))
        db.update(
            "DELETE h FROM payment_confirmations h JOIN "
                + table
                + " t ON t.id=h.target_id WHERE h.target_type=:type AND t.agent_id=:id",
            Map.of("type", table, "id", agent));
      db.update("DELETE FROM credit_repayments WHERE agent_id=:id", Map.of("id", agent));
      db.update(
          "DELETE i FROM order_items i JOIN purchase_orders o ON o.id=i.order_id WHERE"
              + " o.agent_id=:id",
          Map.of("id", agent));
      for (String table : List.of("purchase_orders", "shopping_cart_items"))
        db.update("DELETE FROM " + table + " WHERE agent_id=:id", Map.of("id", agent));
      for (String suffix :
          List.of("favorable_prices", "function_fees", "excess_pricings", "card_prices"))
        db.update(
            "DELETE c FROM agent_product_"
                + suffix
                + " c JOIN agent_products p ON p.id=c.agent_product_id WHERE p.agent_id=:id",
            Map.of("id", agent));
      for (String table : List.of("agent_products", "agent_addresses"))
        db.update("DELETE FROM " + table + " WHERE agent_id=:id", Map.of("id", agent));
      db.update(
          "DELETE l FROM wallet_logs l JOIN wallets w ON w.id=l.wallet_id WHERE w.agent_id=:id",
          Map.of("id", agent));
      for (String table : List.of("recharge_orders", "monthly_bills", "credit_records", "wallets"))
        db.update("DELETE FROM " + table + " WHERE agent_id=:id", Map.of("id", agent));
      db.update("DELETE FROM customer_contacts WHERE customer_id=:id", Map.of("id", agent));
      db.update("DELETE FROM agents WHERE id=:id", Map.of("id", agent));
    }
    db.update("DELETE FROM business_persons WHERE id=:id", Map.of("id", customerManager));
    for (long product : purchaseProducts) {
      for (String suffix :
          List.of("favorable_prices", "function_fees", "excess_pricings", "card_prices"))
        db.update(
            "DELETE FROM base_product_" + suffix + " WHERE base_product_id=:id",
            Map.of("id", product));
      db.update("DELETE FROM base_product_tiers WHERE base_product_id=:id", Map.of("id", product));
      db.update("DELETE FROM base_products WHERE id=:id", Map.of("id", product));
    }
    for (long type : catalogTypes)
      db.update("DELETE FROM card_types WHERE id=:id", Map.of("id", type));
    for (long user : users) db.update("DELETE FROM admin_users WHERE id=:id", Map.of("id", user));
    for (long role : roles) {
      db.update("DELETE FROM role_menu_permissions WHERE role_id=:id", Map.of("id", role));
      db.update("DELETE FROM roles WHERE id=:id", Map.of("id", role));
    }
  }
}
