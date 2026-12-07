package cn.iot.platform.orders;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.*;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
    properties = {
      "logging.level.root=WARN",
      "carrier.worker.enabled=false",
      "carrier.scheduler.enabled=false"
    })
@AutoConfigureMockMvc
@ContextConfiguration(initializers = OrderFulfillmentDatabaseTest.VerificationOnly.class)
@EnabledIfEnvironmentVariable(named = "IOT_MYSQL_TESTS", matches = "true")
class OrderFulfillmentDatabaseTest {
  static class VerificationOnly
      implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    public void initialize(ConfigurableApplicationContext c) {
      if (!c.getEnvironment()
          .getProperty("spring.datasource.url", "")
          .matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"))
        throw new IllegalStateException("Verification database required");
    }
  }

  @Autowired Db db;
  @Autowired AdminOrders orders;
  @Autowired OrderFulfillment service;
  @Autowired Purchasing purchasing;
  @Autowired cn.iot.platform.billing.FinanceService finance;
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  final Actor admin = new Actor(1, "admin", "verify", "verify", "SUPER_ADMIN", Map.of());
  long agent, supplier, account, carrierProduct, product, agentProduct, operator;
  String marker;
  List<Long> orderIds = new ArrayList<>(),
      batchIds = new ArrayList<>(),
      inventoryIds = new ArrayList<>(),
      cardIds = new ArrayList<>();

  @SuppressWarnings("unchecked")
  Map<String, Object> data(Object result) {
    return (Map<String, Object>) ((Map<?, ?>) result).get("data");
  }

  @BeforeEach
  void setup() {
    marker = "fulfill_" + UUID.randomUUID().toString().substring(0, 10);
    agent =
        db.insert(
            "agents",
            Map.of(
                "name", marker, "agent_level", 1, "path", "/" + marker, "postpaid_permission", 1));
    db.insert(
        "wallets",
        Map.of(
            "agent_id",
            agent,
            "balance",
            new BigDecimal("1000"),
            "credit_limit",
            new BigDecimal("500")));
    supplier = db.insert("suppliers", Map.of("name", marker));
    account =
        db.insert(
            "carrier_accounts",
            Map.of("name", marker, "supplier_id", supplier, "carrier_type", "中国移动"));
    carrierProduct =
        db.insert("carrier_products", Map.of("name", marker, "carrier_account_id", account));
    operator =
        db.insert(
            "operator_configs",
            Map.of("code", marker, "name", marker, "adapter_class", "cmcc", "config", "{}"));
    product =
        db.insert(
            "base_products",
            Map.of(
                "name",
                marker,
                "carrier_type",
                "移动",
                "traffic_property",
                "通用",
                "user_business_type",
                "自然月",
                "service_cycle",
                1,
                "billing_mode",
                "prepay",
                "package_capacity",
                100));
    agentProduct =
        db.insert("agent_products", Map.of("agent_id", agent, "base_product_id", product));
    db.insert(
        "base_product_favorable_prices",
        Map.of(
            "base_product_id",
            product,
            "cycles",
            1,
            "effective_at",
            java.time.LocalDateTime.now().minusDays(1),
            "floor_price",
            new BigDecimal("10"),
            "distributor_price",
            new BigDecimal("10")));
    db.insert(
        "base_product_card_prices",
        Map.of(
            "base_product_id",
            product,
            "card_type_id",
            1,
            "card_type_name",
            "普通插拔卡",
            "is_enabled",
            true,
            "floor_price",
            new BigDecimal("2"),
            "distributor_price",
            new BigDecimal("2")));
  }

  long order(int qty) {
    long id =
        Values.id(
            data(
                orders.create(
                    admin,
                    Map.of(
                        "agent_id",
                        agent,
                        "total_quantity",
                        qty,
                        "total_amount",
                        "1.00",
                        "payment_status",
                        "unpaid",
                        "delivery_method",
                        "自提"))),
            "id");
    orderIds.add(id);
    service.saveItem(admin, id, null, line(qty));
    return id;
  }

  Map<String, Object> line(int qty) {
    return new HashMap<>(
        Map.of(
            "agent_product_id",
            agentProduct,
            "quantity",
            qty,
            "period_count",
            1,
            "card_material",
            "普通插拔卡",
            "card_size",
            "标准卡",
            "sharing_type",
            "non_shared"));
  }

  long stock() {
    String iccid =
        "8986" + String.format("%016d", Math.floorMod(System.nanoTime(), 10_000_000_000_000_000L));
    long card =
        db.insert("cards", Map.of("iccid", iccid, "operator_id", operator, "status", "inventory"));
    cardIds.add(card);
    long inv =
        db.insert(
            "sim_card_inventories",
            Map.of(
                "card_id",
                card,
                "supplier_id",
                supplier,
                "carrier_account_id",
                account,
                "carrier_product_id",
                carrierProduct,
                "billing_mode",
                "预付",
                "card_material",
                "普通插拔卡",
                "card_size",
                "标准卡"));
    inventoryIds.add(inv);
    return inv;
  }

  Map<String, Object> config() {
    return Map.of(
        "supplier_id",
        supplier,
        "carrier_account_id",
        account,
        "carrier_product_id",
        carrierProduct);
  }

  void approve(long id) {
    service.confirmFunds(admin, id);
    service.initialize(admin, id);
    service.approve(admin, id, "PROJ-" + id + "-001", "PROJ-" + id + "-001-1", config(), true);
  }

  Map<String, Object> delivery(List<Long> cards, String key) {
    return new HashMap<>(
        Map.of(
            "card_ids",
            cards,
            "idempotency_key",
            key,
            "logistics",
            Map.of("delivery_method", "自提")));
  }

  Map<String, Object> ship(long id, int sub, Map<String, Object> body) {
    return data(
        service.allocate(admin, id, "PROJ-" + id + "-001", "PROJ-" + id + "-001-" + sub, body));
  }

  Map<String, Object> saved(long id) {
    return db.one("SELECT * FROM purchase_orders WHERE id=:id", Map.of("id", id));
  }

  Map<String, Object> wallet() {
    return db.one("SELECT * FROM wallets WHERE agent_id=:id", Map.of("id", agent));
  }

  void amount(Map<String, Object> row, String field, String value) {
    assertEquals(
        0, new BigDecimal(value).compareTo(new BigDecimal(row.get(field).toString())), field);
  }

  @AfterEach
  void cleanup() {
    for (long id : orderIds) {
      db.update(
          "DELETE FROM payment_confirmations WHERE target_type='purchase_orders' AND target_id=:id",
          Map.of("id", id));
      db.update(
          "DELETE h FROM payment_confirmations h JOIN monthly_bills b ON b.id=h.target_id WHERE"
              + " h.target_type='monthly_bills' AND b.purchase_order_id=:id",
          Map.of("id", id));
      db.update(
          "DELETE d FROM allocation_details d JOIN allocation_records r ON r.id=d.allocation_id"
              + " WHERE r.order_id=:id",
          Map.of("id", id));
      db.update("DELETE FROM allocation_records WHERE order_id=:id", Map.of("id", id));
      db.update("DELETE FROM monthly_bills WHERE purchase_order_id=:id", Map.of("id", id));
      db.update("DELETE FROM order_items WHERE order_id=:id", Map.of("id", id));
      db.update("DELETE FROM purchase_orders WHERE id=:id", Map.of("id", id));
      db.update(
          "DELETE FROM audit_events WHERE target_type='purchase_orders' AND target_id=:id",
          Map.of("id", id));
    }
    db.update("DELETE FROM agent_sim_cards WHERE agent_id=:id", Map.of("id", agent));
    for (long id : inventoryIds)
      db.update("DELETE FROM sim_card_inventories WHERE id=:id", Map.of("id", id));
    for (long id : batchIds)
      db.update("DELETE FROM inventory_batches WHERE id=:id", Map.of("id", id));
    for (long id : cardIds) db.update("DELETE FROM cards WHERE id=:id", Map.of("id", id));
    db.update("DELETE FROM agent_traffic_pools WHERE agent_id=:id", Map.of("id", agent));
    db.update(
        "DELETE l FROM wallet_logs l JOIN wallets w ON w.id=l.wallet_id WHERE w.agent_id=:id",
        Map.of("id", agent));
    db.update("DELETE FROM wallets WHERE agent_id=:id", Map.of("id", agent));
    db.update("DELETE FROM agent_products WHERE id=:id", Map.of("id", agentProduct));
    db.update(
        "DELETE FROM base_product_card_prices WHERE base_product_id=:id", Map.of("id", product));
    db.update(
        "DELETE FROM base_product_favorable_prices WHERE base_product_id=:id",
        Map.of("id", product));
    db.update("DELETE FROM base_products WHERE id=:id", Map.of("id", product));
    db.update("DELETE FROM carrier_products WHERE id=:id", Map.of("id", carrierProduct));
    db.update("DELETE FROM carrier_accounts WHERE id=:id", Map.of("id", account));
    db.update("DELETE FROM suppliers WHERE id=:id", Map.of("id", supplier));
    db.update("DELETE FROM operator_configs WHERE id=:id", Map.of("id", operator));
    db.update("DELETE FROM agents WHERE id=:id", Map.of("id", agent));
  }

  @Test
  @SuppressWarnings("unchecked")
  void newAllocationsStoreOnlyNormalOrStoppedNetworkingValues() {
    long id = order(3);
    var inventories = List.of(stock(), stock(), stock());
    var carrierStatuses = List.of("可测试", "已激活", "停机");
    for (int i = 0; i < inventories.size(); i++)
      db.update("UPDATE cards c JOIN sim_card_inventories i ON i.card_id=c.id SET c.carrier_card_status=:status WHERE i.id=:id",
          Map.of("status", carrierStatuses.get(i), "id", inventories.get(i)));
    service.confirmFunds(admin, id);
    var projects = (List<Map<String,Object>>) data(service.initialize(admin, id)).get("projects");
    var project = projects.getFirst();
    var sub = ((List<Map<String,Object>>) project.get("sub_projects")).getFirst();
    String projectNo = project.get("project_no").toString(), subNo = sub.get("sub_no").toString();
    service.approve(admin, id, projectNo, subNo, config(), true);
    service.allocate(admin, id, projectNo, subNo, delivery(inventories, UUID.randomUUID().toString()));
    for (int i = 0; i < inventories.size(); i++)
      assertEquals(i == 2 ? "停机" : "正常", db.one("SELECT network_status FROM agent_sim_cards WHERE sim_inventory_id=:id",
          Map.of("id", inventories.get(i))).get("network_status"));
  }

  @Test
  void completeFlowPartialDeliveryRetryLogisticsAndExactFinalSettlement() {
    long id = order(2), a = stock(), b = stock();
    amount(saved(id), "total_amount", "24");
    assertEquals(
        409,
        assertThrows(Api.Failure.class, () -> service.approve(admin, id, "x", "x", config(), true))
            .status);
    approve(id);
    amount(wallet(), "frozen_amount", "0");
    var request = delivery(List.of(a), UUID.randomUUID().toString());
    var first = ship(id, 1, request);
    assertEquals("处理中", first.get("status"));
    amount(wallet(), "balance", "1000");
    amount(wallet(), "frozen_amount", "0");
    assertEquals(true, ship(id, 1, request).get("idempotent"));
    var mismatch = delivery(List.of(b), request.get("idempotency_key").toString());
    assertEquals(409, assertThrows(Api.Failure.class, () -> ship(id, 1, mismatch)).status);
    assertEquals(
        409,
        assertThrows(Api.Failure.class, () -> purchasing.close(admin, id, "cancel", null)).status);
    assertEquals(
        409,
        assertThrows(Api.Failure.class, () -> service.saveItem(admin, id, null, line(1))).status);
    service.updateLogistics(
        admin,
        id,
        ((Number) first.get("id")).longValue(),
        Map.of(
            "delivery_method",
            "商家邮寄",
            "express_company",
            "顺丰",
            "tracking_no",
            "SF-VERIFY",
            "receiver_name",
            "客户",
            "receiver_phone",
            "13800000000",
            "delivery_address",
            "测试收货地址"));
    assertTrue(data(service.options(admin, id)).containsKey("pools"));
    var result = ship(id, 2, delivery(List.of(b), UUID.randomUUID().toString()));
    assertEquals("已完成", result.get("status"));
    amount(wallet(), "balance", "1000");
    amount(wallet(), "frozen_amount", "0");
    amount(saved(id), "settled_amount", "0");
    assertEquals("unpaid", saved(id).get("payment_status"));
    assertEquals("manual", saved(id).get("settlement_status"));
    assertEquals(
        2L,
        db.count("SELECT COUNT(*) FROM agent_sim_cards WHERE agent_id=:id", Map.of("id", agent)));
    assertEquals(
        2L,
        db.count(
            "SELECT COUNT(*) FROM cards WHERE agent_id=:id AND current_holder_agent_id=:id",
            Map.of("id", agent)));
    assertEquals(
        0L,
        db.count(
            "SELECT COUNT(*) FROM wallet_logs WHERE ref_id=:id AND log_type='order_deduct'",
            Map.of("id", id)));
    assertEquals(
        1L,
        db.count(
            "SELECT COUNT(*) FROM monthly_bills WHERE purchase_order_id=:id AND"
                + " payment_status='待支付'",
            Map.of("id", id)));
    assertEquals(true, ship(id, 1, request).get("idempotent"));
    var client = new Actor(agent, "client", "", "", "", Map.of());
    assertEquals(2, ((List<?>) dataList(service.deliveries(client, id))).size());
    assertEquals(
        404,
        assertThrows(
                Api.Failure.class,
                () ->
                    service.deliveries(
                        new Actor(agent + 100000, "client", "", "", "", Map.of()), id))
            .status);
  }

  Object dataList(Object result) {
    return ((Map<?, ?>) result).get("data");
  }

  @Test
  void editsRepriceAdjustOnlyOwnReservationResetApprovalAndDeleteReleases() {
    long id = order(2);
    approve(id);
    db.update(
        "UPDATE wallets SET frozen_amount=frozen_amount+100 WHERE agent_id=:id",
        Map.of("id", agent));
    long item =
        Values.id(db.one("SELECT id FROM order_items WHERE order_id=:id", Map.of("id", id)), "id");
    purchasing.confirmPayment(admin, id, Map.of("payment_status", "paid"));
    service.saveItem(admin, id, item, line(3));
    assertEquals("unpaid", saved(id).get("payment_status"));
    amount(wallet(), "frozen_amount", "100");
    amount(saved(id), "reserved_amount", "0");
    assertNull(saved(id).get("projects"));
    service.deleteItem(admin, id, item);
    amount(wallet(), "frozen_amount", "100");
    amount(saved(id), "total_amount", "0");
    assertEquals(400, assertThrows(Api.Failure.class, () -> service.initialize(admin, id)).status);
  }

  @Test
  void inconsistentHistoricalTotalsCannotReserveMoneyOrDeliverCards() {
    long id = order(1), card = stock();
    db.update("UPDATE purchase_orders SET total_amount=1 WHERE id=:id", Map.of("id", id));
    assertEquals(
        409, assertThrows(Api.Failure.class, () -> service.confirmFunds(admin, id)).status);
    amount(wallet(), "frozen_amount", "0");
    db.update("UPDATE purchase_orders SET total_amount=12 WHERE id=:id", Map.of("id", id));
    approve(id);
    db.update("UPDATE purchase_orders SET total_quantity=2 WHERE id=:id", Map.of("id", id));
    var batch = delivery(List.of(card), UUID.randomUUID().toString());
    assertEquals(409, assertThrows(Api.Failure.class, () -> ship(id, 1, batch)).status);
    assertEquals(
        0L,
        db.count("SELECT COUNT(*) FROM allocation_records WHERE order_id=:id", Map.of("id", id)));
    amount(wallet(), "balance", "1000");
    db.update("UPDATE purchase_orders SET total_quantity=1 WHERE id=:id", Map.of("id", id));
    assertEquals("已完成", ship(id, 1, batch).get("status"));
  }

  @Test
  void zeroBalanceCreditAndFrozenWalletNeverBlockUnpaidDeliveryOrLaterPayment() {
    long id = order(2), a = stock(), b = stock();
    db.update(
        "UPDATE wallets SET balance=0,credit_limit=0,status=2 WHERE agent_id=:id",
        Map.of("id", agent));
    approve(id);
    var first = delivery(List.of(a), UUID.randomUUID().toString());
    ship(id, 1, first);
    var last = delivery(List.of(b), UUID.randomUUID().toString());
    assertEquals("已完成", ship(id, 2, last).get("status"));
    assertEquals(true, ship(id, 2, last).get("idempotent"));
    assertEquals("unpaid", saved(id).get("payment_status"));
    var client = new Actor(agent, "client", "client", "客户", "", Map.of());
    purchasing.confirmPayment(
        client, id, Map.of("payment_status", "paid", "payment_note", "银行转账到账"));
    assertEquals("paid", saved(id).get("payment_status"));
    amount(saved(id), "settled_amount", "24");
    assertEquals(
        "已支付",
        db.one(
                "SELECT payment_status FROM monthly_bills WHERE purchase_order_id=:id",
                Map.of("id", id))
            .get("payment_status"));
    amount(wallet(), "balance", "0");
    amount(wallet(), "credit_used", "0");
    amount(wallet(), "frozen_amount", "0");
    assertEquals(3, ((List<?>) purchasing.paymentHistory(client, id)).size());
  }

  @Test
  void sameInventoryCannotBeDeliveredToTwoOrdersConcurrently() throws Exception {
    long first = order(1), second = order(1), card = stock();
    approve(first);
    approve(second);
    var gate = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      var futures = new ArrayList<Future<Boolean>>();
      for (long id : List.of(first, second))
        futures.add(
            executor.submit(
                () -> {
                  gate.await();
                  try {
                    ship(id, 1, delivery(List.of(card), UUID.randomUUID().toString()));
                    return true;
                  } catch (Api.Failure e) {
                    assertEquals(409, e.status);
                    return false;
                  }
                }));
      gate.countDown();
      int success = 0;
      for (var future : futures) if (future.get(15, TimeUnit.SECONDS)) success++;
      assertEquals(1, success);
    }
    amount(wallet(), "balance", "1000");
    amount(wallet(), "frozen_amount", "0");
    assertEquals(
        1L,
        db.count("SELECT COUNT(*) FROM agent_sim_cards WHERE agent_id=:id", Map.of("id", agent)));
  }

  @Test
  void serverRejectsBadSpecificationOverDeliveryCrossChannelAndForgedPrice() {
    long id = order(1), a = stock(), b = stock();
    approve(id);
    var bad = line(1);
    bad.put("unit_price", 0);
    assertEquals(
        400, assertThrows(Api.Failure.class, () -> service.saveItem(admin, id, null, bad)).status);
    assertEquals(
        409,
        assertThrows(
                Api.Failure.class,
                () -> ship(id, 1, delivery(List.of(a, b), UUID.randomUUID().toString())))
            .status);
    db.update("UPDATE sim_card_inventories SET card_size='三切卡' WHERE id=:id", Map.of("id", a));
    assertEquals(
        409,
        assertThrows(
                Api.Failure.class,
                () -> ship(id, 1, delivery(List.of(a), UUID.randomUUID().toString())))
            .status);
    assertEquals(
        400,
        assertThrows(
                Api.Failure.class,
                () ->
                    service.approve(
                        admin,
                        id,
                        "PROJ-" + id + "-001",
                        "PROJ-" + id + "-001-1",
                        Map.of(
                            "supplier_id",
                            supplier,
                            "carrier_account_id",
                            account,
                            "carrier_product_id",
                            carrierProduct,
                            "limit_unit",
                            "KB"),
                        false))
            .status);
    amount(wallet(), "balance", "1000");
    assertEquals(
        403,
        assertThrows(
                Api.Failure.class,
                () ->
                    service.confirmFunds(
                        new Actor(
                            1,
                            "admin",
                            "",
                            "",
                            "VIEWER",
                            Map.of("/agent_purchase_orders", Map.of("view", true))),
                        id))
            .status);
    assertEquals(
        403,
        assertThrows(
                Api.Failure.class,
                () -> service.confirmFunds(new Actor(agent, "client", "", "", "", Map.of()), id))
            .status);
  }

  @Test
  void postpaidDeliveryDoesNotFreezeCardFeesOrDeductPackageFunds() {
    db.update(
        "UPDATE base_products SET billing_mode='after_pay' WHERE id=:id", Map.of("id", product));
    db.update(
        "UPDATE carrier_products SET billing_mode='后付' WHERE id=:id", Map.of("id", carrierProduct));
    long id = order(2), a = stock(), b = stock();
    approve(id);
    amount(wallet(), "frozen_amount", "0");
    amount(saved(id), "total_amount", "4");
    ship(id, 1, delivery(List.of(a, b), UUID.randomUUID().toString()));
    amount(wallet(), "balance", "1000");
    amount(wallet(), "frozen_amount", "0");
    amount(saved(id), "postpaid_card_reserved", "0");
    assertEquals("manual", saved(id).get("settlement_status"));
    assertEquals(
        0L,
        db.count(
            "SELECT COUNT(*) FROM wallet_logs WHERE ref_id=:id AND log_type='order_deduct'",
            Map.of("id", id)));
  }

  @Test
  void manualPaidConfirmationDoesNotSpendOtherFrozenCashOrCredit() {
    long id = order(2), a = stock(), b = stock();
    db.update(
        "UPDATE wallets SET balance=15,frozen_amount=10 WHERE agent_id=:id", Map.of("id", agent));
    approve(id);
    purchasing.confirmPayment(admin, id, Map.of("payment_status", "paid", "payment_note", "预付款"));
    ship(id, 1, delivery(List.of(a, b), UUID.randomUUID().toString()));
    amount(wallet(), "balance", "15");
    amount(wallet(), "credit_used", "0");
    amount(wallet(), "frozen_amount", "10");
    assertEquals("paid", saved(id).get("payment_status"));
    assertEquals(
        "已支付",
        db.one(
                "SELECT payment_status FROM monthly_bills WHERE purchase_order_id=:id",
                Map.of("id", id))
            .get("payment_status"));
    assertEquals(
        0L,
        db.count(
            "SELECT COUNT(*) FROM wallet_logs WHERE ref_id=:id AND log_type='order_deduct'",
            Map.of("id", id)));
  }

  @Test
  void controllerRoutesEnforcePermissionsAndDeliverThroughRealTransactions() throws Exception {
    long id = order(1), card = stock();
    var batchData =
        new HashMap<String, Object>(
            Map.of(
                "batch_no",
                marker,
                "supplier_id",
                supplier,
                "carrier_account_id",
                account,
                "carrier_product_id",
                carrierProduct,
                "billing_mode",
                "预付",
                "service_cycle",
                "1自然月",
                "open_card_date",
                "2026-12-01",
                "total_count",
                1,
                "success_count",
                1));
    long batch = db.insert("inventory_batches", batchData);
    batchIds.add(batch);
    db.update(
        "UPDATE sim_card_inventories SET batch_id=:batch WHERE id=:id",
        Map.of("batch", batch, "id", card));
    var auth = authentication(new UsernamePasswordAuthenticationToken(admin, null, List.of()));
    String base = "/api/v1/admin/orders/" + id;
    mvc.perform(get(base + "/fulfillment-options").with(auth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.products[0].id").value(agentProduct));
    mvc.perform(
            post(base + "/confirm-funds")
                .with(auth)
                .contentType("application/json")
                .content("{\"payment_status\":\"unpaid\"}"))
        .andExpect(status().isOk());
    mvc.perform(post(base + "/init-project").with(auth)).andExpect(status().isOk());
    String sub = base + "/projects/PROJ-" + id + "-001/sub/PROJ-" + id + "-001-1";
    mvc.perform(
            post(sub + "/approve")
                .with(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(config())))
        .andExpect(status().isOk());
    mvc.perform(get(sub + "/stock").with(auth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1));
    String deliveryKey = UUID.randomUUID().toString();
    mvc.perform(
            post(sub + "/allocate")
                .with(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(delivery(List.of(card), deliveryKey))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("已完成"));
    mvc.perform(get(base + "/deliveries").with(auth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[0].success_count").value(1));
    // Retrying a delivery must not create another stock movement or history entry.
    mvc.perform(
            post(sub + "/allocate")
                .with(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(delivery(List.of(card), deliveryKey))))
        .andExpect(status().isOk());
    String inventory = "/api/v1/admin/sim-card-inventories";
    mvc.perform(get(inventory).param("batch_id", String.valueOf(batch)).with(auth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(0));
    String orderNo = saved(id).get("order_no").toString();
    mvc.perform(
            get(inventory)
                .param("batch_id", String.valueOf(batch))
                .param("scope", "history")
                .with(auth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].status").value("已分配"))
        .andExpect(jsonPath("$.items[0].order_no").value(orderNo))
        .andExpect(jsonPath("$.items[0].customer_name").value(marker))
        .andExpect(jsonPath("$.items[0].delivery_method").value("自提"));
    mvc.perform(get(inventory).param("scope", "invalid").with(auth))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/admin/inventory-batches/" + batch).with(auth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.in_stock_count").value(0))
        .andExpect(jsonPath("$.data.outbound_count").value(1))
        .andExpect(jsonPath("$.data.inventory_count").value(1));
    mvc.perform(get(inventory + "/" + card).with(auth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.order_no").value(orderNo));
    mvc.perform(
            get("/api/v1/admin/card-transfers")
                .param("keyword", orderNo)
                .param("transfer_type", "delivery")
                .with(auth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].transfer_type_display").value("订单交付"))
        .andExpect(jsonPath("$.items[0].inbound_batch_no").value(marker))
        .andExpect(jsonPath("$.items[0].to_agent_id").value(agent));
    var client = new Actor(agent, "client", "client", "客户", "", Map.of());
    var clientAuth =
        authentication(new UsernamePasswordAuthenticationToken(client, null, List.of()));
    mvc.perform(get("/api/v1/client/card-transfers").param("keyword", orderNo).with(clientAuth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1));
    var foreign = new Actor(agent + 1000000000, "client", "foreign", "其他客户", "", Map.of());
    var foreignAuth =
        authentication(new UsernamePasswordAuthenticationToken(foreign, null, List.of()));
    mvc.perform(get("/api/v1/client/card-transfers").param("keyword", orderNo).with(foreignAuth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(0));
    mvc.perform(
            post("/api/v1/client/card-transfers")
                .with(clientAuth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"transfer_type\":\"delivery\",\"iccids\":[\"89860000000000000001\"]}"))
        .andExpect(status().isBadRequest());
    mvc.perform(post(base + "/confirm-funds")).andExpect(status().isUnauthorized());
  }

  @Test
  void customerPoolCreationUsesMaintainedProductAndSharedDeliveryJoinsPool() throws Exception {
    long id = order(1);
    db.update("UPDATE agents SET overage_exempt=1 WHERE id=:id", Map.of("id", agent));
    var auth = authentication(new UsernamePasswordAuthenticationToken(admin, null, List.of()));
    mvc.perform(
            post("/api/v1/admin/orders/" + id + "/customer-pools")
                .with(auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsBytes(
                        Map.of("agent_product_id", agentProduct, "pool_name", " 项目共享池 "))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("项目共享池"))
        .andExpect(jsonPath("$.data.base_product_id").value(product));
    var pool =
        db.one("SELECT * FROM agent_traffic_pools WHERE agent_id=:agent", Map.of("agent", agent));
    long poolId = Values.id(pool, "id");
    assertEquals(agent, Values.id(pool, "agent_id"));
    assertEquals(marker, pool.get("package_code"));
    amount(pool, "package_capacity", "100");
    assertEquals("MB", pool.get("capacity_unit"));
    assertEquals(1L, Values.id(pool, "overage_exempt"));
    assertEquals("正常", pool.get("status"));
    var line = line(1);
    line.put("sharing_type", "shared");
    line.put("agent_pool_id", poolId);
    long item =
        Values.id(db.one("SELECT id FROM order_items WHERE order_id=:id", Map.of("id", id)), "id");
    service.saveItem(admin, id, item, line);
    approve(id);
    ship(id, 1, delivery(List.of(stock()), UUID.randomUUID().toString()));
    assertEquals(
        1L,
        db.count(
            "SELECT COUNT(*) FROM agent_sim_cards WHERE agent_id=:agent AND agent_pool_id=:pool",
            Map.of("agent", agent, "pool", poolId)));
    assertEquals(
        1L,
        db.count(
            "SELECT COUNT(*) FROM cards WHERE agent_id=:agent AND agent_pool_id=:pool",
            Map.of("agent", agent, "pool", poolId)));
    var savedPool =
        db.one("SELECT total_cards FROM agent_traffic_pools WHERE id=:id", Map.of("id", poolId));
    assertEquals(1L, Values.id(savedPool, "total_cards"));
    assertEquals(
        409,
        assertThrows(
                Api.Failure.class,
                () ->
                    service.createPool(
                        admin,
                        id,
                        Map.of("agent_product_id", agentProduct, "pool_name", "已交付不能新建")))
            .status);
  }

  @Test
  void customerPoolRejectsDuplicateForeignProductsAndUnauthorizedWrites() {
    long id = order(1);
    var body = Map.<String, Object>of("agent_product_id", agentProduct, "pool_name", "共享池");
    service.createPool(admin, id, body);
    assertEquals(
        409, assertThrows(Api.Failure.class, () -> service.createPool(admin, id, body)).status);
    assertEquals(
        400,
        assertThrows(
                Api.Failure.class,
                () ->
                    service.createPool(
                        admin, id, Map.of("agent_product_id", agentProduct, "pool_name", " ")))
            .status);
    assertEquals(
        400,
        assertThrows(
                Api.Failure.class,
                () ->
                    service.createPool(
                        admin,
                        id,
                        Map.of(
                            "agent_product_id",
                            agentProduct,
                            "pool_name",
                            "伪造客户",
                            "agent_id",
                            agent + 1)))
            .status);
    var viewer =
        new Actor(
            1, "admin", "", "", "VIEWER", Map.of("/agent_purchase_orders", Map.of("view", true)));
    assertEquals(
        403, assertThrows(Api.Failure.class, () -> service.createPool(viewer, id, body)).status);
    db.update("UPDATE agent_products SET status='无效' WHERE id=:id", Map.of("id", agentProduct));
    assertEquals(
        404,
        assertThrows(
                Api.Failure.class,
                () ->
                    service.createPool(
                        admin, id, Map.of("agent_product_id", agentProduct, "pool_name", "无效套餐")))
            .status);
    long other =
        db.insert(
            "agents",
            Map.of("name", marker + "_other", "agent_level", 1, "path", "/" + marker + "_other"));
    try {
      db.update(
          "UPDATE agent_products SET status='有效',agent_id=:agent WHERE id=:id",
          Map.of("id", agentProduct, "agent", other));
      assertEquals(
          404,
          assertThrows(
                  Api.Failure.class,
                  () ->
                      service.createPool(
                          admin,
                          id,
                          Map.of("agent_product_id", agentProduct, "pool_name", "其他客户套餐")))
              .status);
    } finally {
      db.update(
          "UPDATE agent_products SET agent_id=:agent WHERE id=:id",
          Map.of("id", agentProduct, "agent", agent));
      db.update("DELETE FROM agents WHERE id=:id", Map.of("id", other));
    }
    assertEquals(
        1L,
        db.count(
            "SELECT COUNT(*) FROM agent_traffic_pools WHERE agent_id=:id", Map.of("id", agent)));
  }

  @Test
  void concurrentOrdersCannotCreateSameNamedPoolForOneCustomer() throws Exception {
    long first = order(1), second = order(1);
    var gate = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      var futures = new ArrayList<Future<Boolean>>();
      for (long id : List.of(first, second))
        futures.add(
            executor.submit(
                () -> {
                  gate.await();
                  try {
                    service.createPool(
                        admin, id, Map.of("agent_product_id", agentProduct, "pool_name", "并发共享池"));
                    return true;
                  } catch (Api.Failure e) {
                    assertEquals(409, e.status);
                    return false;
                  }
                }));
      gate.countDown();
      int success = 0;
      for (var future : futures) if (future.get(15, TimeUnit.SECONDS)) success++;
      assertEquals(1, success);
    }
    assertEquals(
        1L,
        db.count(
            "SELECT COUNT(*) FROM agent_traffic_pools WHERE agent_id=:id", Map.of("id", agent)));
  }

  @Test
  void monthlyPaymentDoesNotReleaseUnrelatedHistoricalLocks() {
    long id = order(1);
    approve(id);
    db.update(
        "UPDATE wallets SET balance=0,credit_limit=0,frozen_amount=100,status=2 WHERE agent_id=:id",
        Map.of("id", agent));
    long bill =
        db.insert(
            "monthly_bills",
            Map.of(
                "agent_id",
                agent,
                "bill_month",
                "202601",
                "bill_type",
                "postpaid",
                "bill_status",
                "欠费",
                "payment_status",
                "待支付",
                "total_amount",
                20,
                "postpaid_card_fee",
                2));
    try {
      var client = new Actor(agent, "client", "", "客户", "", Map.of());
      finance.payBill(client, bill, Map.of("payment_status", "unpaid", "payment_note", "约定月末付款"));
      assertEquals(
          "待支付",
          db.one("SELECT payment_status FROM monthly_bills WHERE id=:id", Map.of("id", bill))
              .get("payment_status"));
      finance.payBill(client, bill, Map.of("payment_status", "paid", "payment_note", "已转账"));
      assertEquals(
          "已支付",
          db.one("SELECT payment_status FROM monthly_bills WHERE id=:id", Map.of("id", bill))
              .get("payment_status"));
      amount(wallet(), "balance", "0");
      amount(wallet(), "credit_used", "0");
      amount(wallet(), "frozen_amount", "100");
    } finally {
      db.update("DELETE FROM monthly_bills WHERE id=:id", Map.of("id", bill));
    }
  }

  org.springframework.mock.web.MockMultipartFile excel(String... values) throws Exception {
    var book = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
    var sheet = book.createSheet();
    sheet.createRow(0).createCell(0).setCellValue("不使用的手机号列");
    sheet.getRow(0).createCell(1).setCellValue("ICCID");
    for (int i = 0; i < values.length; i++)
      sheet.createRow(i + 1).createCell(1).setCellValue(values[i]);
    return OrderIccidImportTest.file(book, "order-cards.xlsx");
  }

  String iccid(long inventory) {
    return db.one(
            "SELECT c.iccid FROM cards c JOIN sim_card_inventories i ON i.card_id=c.id WHERE"
                + " i.id=:id",
            Map.of("id", inventory))
        .get("iccid")
        .toString();
  }

  Map<String, Object> excelBody(String key) {
    return Map.of("idempotency_key", key, "logistics", Map.of("delivery_method", "自提"));
  }

  Map<String, Object> importShip(
      long id, int sub, org.springframework.mock.web.MockMultipartFile file, String key) {
    return data(
        service.allocateExcel(
            admin, id, "PROJ-" + id + "-001", "PROJ-" + id + "-001-" + sub, file, excelBody(key)));
  }

  @Test
  void excelImportSkipsEachFailedRowRechecksInventoryAndSettlesOnlyAfterFinalDelivery()
      throws Exception {
    long id = order(2), a = stock(), b = stock(), c = stock();
    approve(id);
    db.update("UPDATE sim_card_inventories SET card_size='三切卡' WHERE id=:id", Map.of("id", c));
    var file = excel(iccid(a), iccid(b), iccid(b), "89860000000000000000", iccid(c));
    var preview =
        data(service.previewExcel(admin, id, "PROJ-" + id + "-001", "PROJ-" + id + "-001-1", file));
    assertEquals(2, preview.get("matched_count"));
    assertEquals(3, preview.get("failed_count"));
    db.update("UPDATE sim_card_inventories SET status='已分配' WHERE id=:id", Map.of("id", b));
    String key = UUID.randomUUID().toString();
    var first = importShip(id, 1, file, key);
    assertEquals(1, first.get("success"));
    var report = (Map<?, ?>) first.get("import");
    assertEquals(4, report.get("failed_count"));
    long batch = ((Number) first.get("id")).longValue();
    var record =
        db.one(
            "SELECT total_count,success_count,fail_count FROM allocation_records WHERE id=:id",
            Map.of("id", batch));
    assertEquals(5, ((Number) record.get("total_count")).intValue());
    assertEquals(1, ((Number) record.get("success_count")).intValue());
    assertEquals(4, ((Number) record.get("fail_count")).intValue());
    byte[] errors = service.importErrors(admin, id, batch);
    try (var book =
        org.apache.poi.ss.usermodel.WorkbookFactory.create(
            new java.io.ByteArrayInputStream(errors))) {
      var sheet = book.getSheetAt(0);
      assertEquals(4, sheet.getLastRowNum());
      assertEquals(3, sheet.getRow(1).getCell(0).getNumericCellValue());
      assertTrue(sheet.getRow(1).getCell(2).getStringCellValue().contains("不在库"));
      assertEquals(iccid(b), sheet.getRow(1).getCell(1).getStringCellValue());
    }
    var replay = importShip(id, 1, file, key);
    assertEquals(true, replay.get("idempotent"));
    assertEquals(1, ((Number) replay.get("success")).intValue());
    assertEquals(
        json.readTree(json.writeValueAsString(report)),
        json.readTree(json.writeValueAsString(replay.get("import"))));
    assertEquals(
        409, assertThrows(Api.Failure.class, () -> importShip(id, 1, excel(iccid(a)), key)).status);
    amount(wallet(), "balance", "1000");
    amount(wallet(), "frozen_amount", "0");
    assertEquals("处理中", saved(id).get("status"));
    long d = stock();
    var last = importShip(id, 2, excel(iccid(a), iccid(d)), UUID.randomUUID().toString());
    assertEquals(1, last.get("success"));
    assertEquals(1, ((Map<?, ?>) last.get("import")).get("failed_count"));
    assertEquals("已完成", saved(id).get("status"));
    amount(wallet(), "balance", "1000");
    amount(wallet(), "frozen_amount", "0");
    assertEquals(
        2L,
        db.count("SELECT COUNT(*) FROM agent_sim_cards WHERE agent_id=:id", Map.of("id", agent)));
  }

  @Test
  void excelImportAllowsUnpaidZeroBalanceAndRetriesWithoutDuplicateCards() throws Exception {
    long id = order(1), a = stock();
    db.update(
        "UPDATE wallets SET balance=0,credit_limit=0,status=2 WHERE agent_id=:id",
        Map.of("id", agent));
    approve(id);
    var file = excel(iccid(a));
    String key = UUID.randomUUID().toString();
    assertEquals(1, importShip(id, 1, file, key).get("success"));
    assertEquals(true, importShip(id, 1, file, key).get("idempotent"));
    assertEquals(
        1L,
        db.count("SELECT COUNT(*) FROM allocation_records WHERE order_id=:id", Map.of("id", id)));
    amount(wallet(), "balance", "0");
    amount(wallet(), "credit_used", "0");
    amount(wallet(), "frozen_amount", "0");
    assertEquals("unpaid", saved(id).get("payment_status"));
  }

  @Test
  void excelMultipartPreviewCommitAndHistoricalErrorDownloadUseAuthenticatedRoutes()
      throws Exception {
    long id = order(1), a = stock();
    approve(id);
    var file = excel(iccid(a), "89860000000000000000");
    var auth = authentication(new UsernamePasswordAuthenticationToken(admin, null, List.of()));
    String base = "/api/v1/admin/orders/" + id,
        sub = base + "/projects/PROJ-" + id + "-001/sub/PROJ-" + id + "-001-1";
    mvc.perform(multipart(sub + "/stock/import-excel").file(file).with(auth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.matched_count").value(1))
        .andExpect(jsonPath("$.data.failed_count").value(1));
    var logistics =
        new org.springframework.mock.web.MockMultipartFile(
            "logistics",
            "",
            "application/json",
            json.writeValueAsBytes(Map.of("delivery_method", "自提")));
    var response =
        mvc.perform(
                multipart(sub + "/allocate-excel")
                    .file(file)
                    .file(logistics)
                    .param("idempotency_key", UUID.randomUUID().toString())
                    .with(auth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.success").value(1))
            .andExpect(jsonPath("$.data.import.failed_count").value(1))
            .andReturn();
    long batch =
        json.readTree(response.getResponse().getContentAsByteArray())
            .path("data")
            .path("id")
            .asLong();
    mvc.perform(get(base + "/deliveries/" + batch + "/import-errors").with(auth))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
        .andExpect(content().bytes(service.importErrors(admin, id, batch)));
    long other = order(1);
    mvc.perform(
            get("/api/v1/admin/orders/" + other + "/deliveries/" + batch + "/import-errors")
                .with(auth))
        .andExpect(status().isNotFound());
    mvc.perform(multipart(sub + "/stock/import-excel").file(file))
        .andExpect(status().isUnauthorized());
    var viewer =
        new Actor(
            2, "admin", "viewer", "viewer", "OPERATOR", Map.of("orders", Map.of("view", true)));
    mvc.perform(
            multipart(sub + "/stock/import-excel")
                .file(file)
                .with(
                    authentication(
                        new UsernamePasswordAuthenticationToken(viewer, null, List.of()))))
        .andExpect(status().isForbidden());
  }

  @Test
  void allInvalidExcelRowsProduceReportWithoutAllocatingOrConsumingFunds() throws Exception {
    long id = order(1);
    approve(id);
    var result =
        importShip(
            id,
            1,
            excel("89860000000000000000", "89860000000000000000"),
            UUID.randomUUID().toString());
    assertEquals(0, result.get("success"));
    assertEquals(2, ((Map<?, ?>) result.get("import")).get("failed_count"));
    assertEquals(
        0L,
        db.count("SELECT COUNT(*) FROM allocation_records WHERE order_id=:id", Map.of("id", id)));
    amount(wallet(), "balance", "1000");
    amount(wallet(), "frozen_amount", "0");
  }

  @Test
  void simultaneousExcelImportsCannotAssignTheSameCardTwice() throws Exception {
    long first = order(1), second = order(1), a = stock();
    approve(first);
    approve(second);
    var file = excel(iccid(a));
    var start = new CountDownLatch(1);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var one =
          pool.submit(
              () -> {
                start.await();
                return importShip(first, 1, file, UUID.randomUUID().toString());
              });
      var two =
          pool.submit(
              () -> {
                start.await();
                return importShip(second, 1, file, UUID.randomUUID().toString());
              });
      start.countDown();
      var r1 = one.get(10, TimeUnit.SECONDS);
      var r2 = two.get(10, TimeUnit.SECONDS);
      assertEquals(
          1, ((Number) r1.get("success")).intValue() + ((Number) r2.get("success")).intValue());
      assertEquals(
          1L,
          db.count("SELECT COUNT(*) FROM agent_sim_cards WHERE agent_id=:id", Map.of("id", agent)));
      assertEquals(
          1L,
          db.count(
              "SELECT COUNT(*) FROM allocation_records WHERE order_id IN (:ids)",
              Map.of("ids", List.of(first, second))));
      var failed = ((Number) r1.get("success")).intValue() == 0 ? r1 : r2;
      assertEquals(1, ((Map<?, ?>) failed.get("import")).get("failed_count"));
      amount(wallet(), "frozen_amount", "0");
      amount(wallet(), "balance", "1000");
    }
  }
}
