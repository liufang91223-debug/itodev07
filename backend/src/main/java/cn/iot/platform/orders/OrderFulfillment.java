package cn.iot.platform.orders;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Order, inventory ownership and money are committed in one transaction. No carrier mutations. */
@Service
public class OrderFulfillment {
  private final Db db;
  private final Audit audit;
  private final Purchasing purchasing;
  private final ObjectMapper json;
  private static final Set<String> OPEN = Set.of("待审核", "处理中", "待划拨");
  private static final Set<String> LOGISTICS =
      Set.of(
          "delivery_method",
          "express_company",
          "tracking_no",
          "receiver_name",
          "receiver_phone",
          "delivery_address",
          "remarks");

  public OrderFulfillment(Db db, Audit audit, Purchasing purchasing, ObjectMapper json) {
    this.db = db;
    this.audit = audit;
    this.purchasing = purchasing;
    this.json = json;
  }

  private static BigDecimal money(Map<String, Object> row, String key) {
    return row.get(key) == null ? BigDecimal.ZERO : new BigDecimal(row.get(key).toString());
  }

  private static long n(Map<String, Object> row, String key) {
    return row.get(key) == null ? 0 : ((Number) row.get(key)).longValue();
  }

  private String write(Object value) {
    try {
      return json.writeValueAsString(value);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private List<Map<String, Object>> groups(Map<String, Object> order) {
    if (order.get("projects") == null || order.get("projects").toString().isBlank())
      return new ArrayList<>();
    try {
      return json.readValue(order.get("projects").toString(), new TypeReference<>() {});
    } catch (Exception e) {
      throw Api.conflict("项目数据无法解析，请先核对历史订单");
    }
  }

  @SuppressWarnings("unchecked")
  private List<Map<String, Object>> subs(Map<String, Object> group) {
    return (List<Map<String, Object>>) group.getOrDefault("sub_projects", new ArrayList<>());
  }

  private Map<String, Object> lock(Actor actor, long id) {
    actor.require("orders", "view");
    actor.require("orders", "operate");
    return db.one("SELECT * FROM purchase_orders WHERE id=:id FOR UPDATE", Map.of("id", id));
  }

  private void open(Map<String, Object> order) {
    if (!OPEN.contains(Objects.toString(order.get("status"), "")))
      throw Api.conflict("订单当前状态不允许修改或交付");
  }

  private void editable(Map<String, Object> order) {
    open(order);
    if (db.count(
            "SELECT COUNT(*) FROM allocation_records WHERE order_id=:id",
            Map.of("id", order.get("id")))
        > 0) throw Api.conflict("订单已经交付过卡片，不能修改商品明细");
    if (order.get("reserved_amount") == null) throw Api.conflict("历史订单锁定金额尚未核对，请先完成资金迁移对账");
  }

  private List<Map<String, Object>> items(long id) {
    return db.rows("SELECT * FROM order_items WHERE order_id=:id ORDER BY id", Map.of("id", id));
  }

  public Object options(Actor actor, long id) {
    actor.require("orders", "view");
    var order = db.one("SELECT agent_id FROM purchase_orders WHERE id=:id", Map.of("id", id));
    long agent = n(order, "agent_id");
    var result = purchasing.adminProductOptions(actor, agent);
    result.put(
        "suppliers",
        db.rows("SELECT id,name FROM suppliers WHERE status=1 ORDER BY name,id", Map.of()));
    result.put(
        "accounts",
        db.rows(
            "SELECT id,name,supplier_id,carrier_type FROM carrier_accounts WHERE status=1 ORDER BY"
                + " name,id",
            Map.of()));
    result.put(
        "carrier_products",
        db.rows(
            "SELECT DISTINCT"
                + " p.id,p.name,p.billing_mode,COALESCE(p.carrier_account_id,b.carrier_account_id)"
                + " carrier_account_id FROM carrier_products p LEFT JOIN"
                + " carrier_account_product_bindings b ON b.carrier_product_id=p.id AND b.status=1"
                + " WHERE p.status=1 AND (p.carrier_account_id IS NOT NULL OR b.id IS NOT NULL)"
                + " ORDER BY p.name,p.id",
            Map.of()));
    result.put(
        "addresses",
        db.rows(
            "SELECT id,receiver_name,phone,region,detail_address FROM agent_addresses WHERE"
                + " agent_id=:agent ORDER BY is_default DESC,id",
            Map.of("agent", agent)));
    return Api.ok(result);
  }

  @Transactional
  public Object createPool(Actor actor, long id, Map<String, Object> body) {
    var order = lock(actor, id);
    editable(order);
    Values.only(body, Set.of("agent_product_id", "pool_name"));
    String name = Values.text(body, "pool_name", 50, true);
    long agent = n(order, "agent_id");
    // Serialize pool naming across different orders belonging to the same customer.
    var customer =
        db.one(
            "SELECT overage_exempt FROM agents WHERE id=:id AND status=1 AND deleted_at IS NULL FOR"
                + " UPDATE",
            Map.of("id", agent));
    var product =
        db.one(
            "SELECT b.id,b.name,b.package_capacity,b.capacity_unit FROM agent_products ap JOIN"
                + " base_products b ON b.id=ap.base_product_id WHERE ap.id=:id AND"
                + " ap.agent_id=:agent AND ap.status='有效' AND b.status='有效' FOR SHARE",
            Map.of(
                "id",
                Values.integer(body.get("agent_product_id"), "客户套餐", 1, Long.MAX_VALUE),
                "agent",
                agent));
    if (!db.rows(
            "SELECT id FROM agent_traffic_pools WHERE agent_id=:agent AND pool_name=:name FOR"
                + " UPDATE",
            Map.of("agent", agent, "name", name))
        .isEmpty()) throw Api.conflict("该客户已存在同名流量池，请更换名称或选择已有流量池");
    String code = product.get("name").toString();
    long pool =
        db.insert(
            "agent_traffic_pools",
            Map.of(
                "agent_id",
                agent,
                "base_product_id",
                product.get("id"),
                "pool_name",
                name,
                "package_code",
                code.substring(0, Math.min(32, code.length())),
                "package_capacity",
                money(product, "package_capacity"),
                "capacity_unit",
                Objects.toString(product.get("capacity_unit"), "MB"),
                "overage_exempt",
                n(customer, "overage_exempt") == 1 ? 1 : 0,
                "status",
                "正常"));
    audit.record(actor, "order_customer_pool_create", "purchase_orders", id);
    return Api.ok(Map.of("id", pool, "name", name, "base_product_id", product.get("id")));
  }

  @Transactional
  public Object saveItem(Actor actor, long id, Long itemId, Map<String, Object> body) {
    var order = lock(actor, id);
    editable(order);
    if (itemId != null)
      db.one(
          "SELECT id FROM order_items WHERE id=:item AND order_id=:id",
          Map.of("id", id, "item", itemId));
    var line = purchasing.adminLine(actor, n(order, "agent_id"), body);
    line.put("order_id", id);
    if (itemId == null) itemId = db.insert("order_items", line);
    else {
      var args = new HashMap<String, Object>(line);
      args.put("item", itemId);
      db.update(
          "UPDATE order_items SET "
              + String.join(",", line.keySet().stream().map(k -> "`" + k + "`=:" + k).toList())
              + ",updated_at=NOW(6) WHERE id=:item",
          args);
    }
    recalculate(actor, order);
    audit.record(actor, "order_item_save", "purchase_orders", id);
    return Api.ok(Map.of("id", itemId));
  }

  @Transactional
  public Object deleteItem(Actor actor, long id, long item) {
    var order = lock(actor, id);
    editable(order);
    if (db.update(
            "DELETE FROM order_items WHERE id=:item AND order_id=:id",
            Map.of("id", id, "item", item))
        != 1) throw Api.missing();
    recalculate(actor, order);
    audit.record(actor, "order_item_delete", "purchase_orders", id);
    return Api.ok(null);
  }

  private boolean postpaid(List<Map<String, Object>> lines) {
    var modes = new HashSet<String>();
    for (var line : lines) modes.add(Objects.toString(line.get("billing_mode"), ""));
    if (modes.size() > 1) throw Api.bad("预付费与后付费套餐不能在同一订单中购买");
    return modes.contains("after_pay");
  }

  private void verifyTotals(Map<String, Object> order, List<Map<String, Object>> lines) {
    BigDecimal total = BigDecimal.ZERO;
    long quantity = 0;
    for (var line : lines) {
      total = total.add(money(line, "subtotal"));
      quantity = Math.addExact(quantity, n(line, "quantity"));
    }
    if (lines.isEmpty()
        || total.compareTo(money(order, "total_amount")) != 0
        || quantity != n(order, "total_quantity"))
      throw Api.conflict("订单总额或总张数与商品明细不一致，请先维护明细并核对资金");
  }

  private void recalculate(Actor actor, Map<String, Object> order) {
    var lines = items(n(order, "id"));
    boolean postpaid = postpaid(lines);
    BigDecimal total = BigDecimal.ZERO;
    long quantity = 0;
    for (var line : lines) {
      total = total.add(money(line, "subtotal"));
      quantity = Math.addExact(quantity, n(line, "quantity"));
    }
    total = Values.money(total, "订单金额", true);
    if (quantity > 999999) throw Api.bad("每单采购卡数合计最多999999张");
    boolean confirmed = !"unconfirmed".equals(order.get("settlement_status"));
    BigDecimal target = confirmed && !postpaid ? total : BigDecimal.ZERO;
    adjustReservation(order, target, "商品明细调整");
    String state = confirmed ? (postpaid ? "postpaid_pending" : "reserved") : "unconfirmed";
    var args = new HashMap<String, Object>();
    args.put("id", order.get("id"));
    args.put("amount", total);
    args.put("qty", quantity);
    args.put("reserved", target);
    args.put("state", state);
    db.update(
        "UPDATE purchase_orders SET"
            + " total_amount=:amount,total_quantity=:qty,reserved_amount=:reserved,settlement_status=:state,projects=NULL,project_status=NULL,project_config=NULL,status='待审核',version=version+1,updated_at=NOW(6)"
            + " WHERE id=:id",
        args);
  }

  private void log(
      Map<String, Object> wallet,
      BigDecimal amount,
      BigDecimal after,
      String type,
      long order,
      String remark) {
    var entry = new HashMap<String, Object>();
    entry.put("wallet_id", wallet.get("id"));
    entry.put("amount", amount);
    entry.put("balance_before", money(wallet, "balance"));
    entry.put("balance_after", after);
    entry.put("log_type", type);
    entry.put("ref_id", order);
    entry.put("remark", remark);
    entry.put("credit_used_before", money(wallet, "credit_used"));
    entry.put(
        "credit_used_after",
        money(wallet, "credit_used")
            .add(
                "order_deduct".equals(type)
                    ? amount.negate().subtract(money(wallet, "balance").subtract(after))
                    : BigDecimal.ZERO));
    db.insert("wallet_logs", entry);
  }

  private void adjustReservation(Map<String, Object> order, BigDecimal target, String reason) {
    BigDecimal old = money(order, "reserved_amount"), delta = target.subtract(old);
    if (delta.signum() == 0) return;
    var wallet =
        db.one(
            "SELECT * FROM wallets WHERE agent_id=:agent FOR UPDATE",
            Map.of("agent", order.get("agent_id")));
    if (money(wallet, "frozen_amount").compareTo(old) < 0) throw Api.conflict("订单冻结金额与钱包不符，请先对账");
    if (delta.signum() > 0 && (n(wallet, "status") != 1 || available(wallet).compareTo(delta) < 0))
      throw Api.conflict("钱包冻结或可用余额不足，无法锁定订单金额");
    db.update(
        "UPDATE wallets SET frozen_amount=frozen_amount+:delta,updated_at=NOW(6) WHERE id=:id",
        Map.of("delta", delta, "id", wallet.get("id")));
    log(
        wallet,
        delta.abs(),
        money(wallet, "balance"),
        delta.signum() > 0 ? "order_lock" : "order_unlock",
        n(order, "id"),
        reason + "：" + order.get("order_no"));
  }

  private BigDecimal available(Map<String, Object> wallet) {
    return money(wallet, "balance")
        .add(money(wallet, "credit_limit"))
        .subtract(money(wallet, "credit_used"))
        .subtract(money(wallet, "frozen_amount"));
  }

  @Transactional
  public Object confirmFunds(Actor actor, long id) {
    var order = lock(actor, id);
    editable(order);
    var lines = items(id);
    if (lines.isEmpty()) throw Api.bad("请先添加商品明细");
    verifyTotals(order, lines);
    if (!"unconfirmed".equals(order.get("settlement_status")))
      return Api.ok(Map.of("idempotent", true));
    boolean postpaid = postpaid(lines);
    BigDecimal target = postpaid ? BigDecimal.ZERO : money(order, "total_amount");
    adjustReservation(order, target, "订单确认结算");
    db.update(
        "UPDATE purchase_orders SET"
            + " reserved_amount=:amount,settlement_status=:state,version=version+1,updated_at=NOW(6)"
            + " WHERE id=:id",
        Map.of("id", id, "amount", target, "state", postpaid ? "postpaid_pending" : "reserved"));
    audit.record(actor, "order_confirm_funds", "purchase_orders", id);
    return Api.ok(Map.of("reserved_amount", target, "idempotent", false));
  }

  @Transactional
  public Object initialize(Actor actor, long id) {
    var order = lock(actor, id);
    editable(order);
    var previous = groups(order);
    if (!previous.isEmpty()) return Api.ok(Map.of("projects", previous, "idempotent", true));
    var lines = items(id);
    if (lines.isEmpty()) throw Api.bad("订单无明细，请先添加商品");
    var result = new ArrayList<Map<String, Object>>();
    int seq = 0;
    for (var line : lines) {
      var group = new HashMap<String, Object>();
      for (String k :
          List.of(
              "product_name",
              "base_product_id",
              "carrier_type",
              "billing_mode",
              "capacity",
              "card_type_desc",
              "period_count",
              "unit_price",
              "quantity",
              "sharing_type",
              "agent_pool_id")) group.put(k, line.get(k));
      String number = "PROJ-" + id + "-" + String.format("%03d", ++seq);
      group.put("project_no", number);
      group.put("order_item_id", line.get("id"));
      var sub = new HashMap<String, Object>();
      sub.put("sub_no", number + "-1");
      sub.put("quantity", line.get("quantity"));
      sub.put("allocated_count", 0);
      sub.put("project_status", "待审核");
      sub.put("project_config", null);
      sub.put("source", "original");
      group.put("sub_projects", new ArrayList<>(List.of(sub)));
      result.add(group);
    }
    db.update(
        "UPDATE purchase_orders SET"
            + " projects=:projects,project_status='待审核',version=version+1,updated_at=NOW(6) WHERE"
            + " id=:id",
        Map.of("projects", write(result), "id", id));
    audit.record(actor, "order_init_projects", "purchase_orders", id);
    return Api.ok(Map.of("projects", result));
  }

  private Map<String, Object> group(List<Map<String, Object>> groups, String number) {
    return groups.stream()
        .filter(g -> number.equals(g.get("project_no")))
        .findFirst()
        .orElseThrow(Api::missing);
  }

  private Map<String, Object> sub(Map<String, Object> group, String number) {
    return subs(group).stream()
        .filter(s -> number.equals(s.get("sub_no")))
        .findFirst()
        .orElseThrow(Api::missing);
  }

  private Map<String, Object> line(long order, Map<String, Object> group) {
    var lines = items(order);
    if (group.get("order_item_id") != null)
      return lines.stream()
          .filter(l -> n(l, "id") == n(group, "order_item_id"))
          .findFirst()
          .orElseThrow(Api::missing);
    long index = n(group, "order_item_index");
    if (index < 0 || index >= lines.size()) throw Api.conflict("历史项目无法匹配商品明细，请核对订单");
    return lines.get((int) index);
  }

  private static String carrier(Object value) {
    return Objects.toString(value, "").replace("中国", "");
  }

  private Map<String, Object> configuration(Map<String, Object> input, Map<String, Object> item) {
    Values.only(
        input,
        Set.of(
            "supplier_id",
            "carrier_account_id",
            "carrier_product_id",
            "real_name_auth",
            "silence_months",
            "test_period",
            "customer_open_card_date",
            "can_renew",
            "is_limit",
            "limit_value",
            "limit_unit",
            "exclude_revenue"));
    long supplier = Values.integer(input.get("supplier_id"), "供应商", 1, Long.MAX_VALUE),
        account = Values.integer(input.get("carrier_account_id"), "运营商账户", 1, Long.MAX_VALUE),
        product = Values.integer(input.get("carrier_product_id"), "运营商套餐", 1, Long.MAX_VALUE);
    db.one("SELECT id FROM suppliers WHERE id=:id AND status=1 FOR SHARE", Map.of("id", supplier));
    var a =
        db.one(
            "SELECT id,carrier_type FROM carrier_accounts WHERE id=:id AND supplier_id=:supplier"
                + " AND status=1 FOR SHARE",
            Map.of("id", account, "supplier", supplier));
    if (!carrier(a.get("carrier_type")).equals(carrier(item.get("carrier_type"))))
      throw Api.bad("运营商账户与客户套餐的运营商不匹配");
    var p =
        db.one(
            "SELECT p.id,p.billing_mode FROM carrier_products p LEFT JOIN"
                + " carrier_account_product_bindings b ON b.carrier_product_id=p.id AND"
                + " b.carrier_account_id=:account AND b.status=1 WHERE p.id=:product AND"
                + " (p.carrier_account_id=:account OR (p.carrier_account_id IS NULL AND b.id IS NOT"
                + " NULL)) AND p.status=1 FOR SHARE",
            Map.of("product", product, "account", account));
    if ("after_pay".equals(item.get("billing_mode"))
        != Set.of("后付", "后付费", "after_pay").contains(Objects.toString(p.get("billing_mode"), "")))
      throw Api.bad("客户套餐与运营商套餐的计费模式不一致");
    var config = new HashMap<String, Object>();
    config.put("supplier_id", supplier);
    config.put("carrier_account_id", account);
    config.put("carrier_product_id", product);
    config.put(
        "silence_months", Values.integer(input.getOrDefault("silence_months", 0), "沉默期", 0, 12));
    config.put("test_period", Values.integer(input.getOrDefault("test_period", 0), "测试期", 0, 3));
    for (String k : List.of("real_name_auth", "can_renew", "is_limit", "exclude_revenue")) {
      String v = Values.text(input, k, 10, false);
      if (v != null && !Set.of("是", "否").contains(v)) throw Api.bad(k + "请选择是或否");
      config.put(k, v);
    }
    String unit = Values.text(input, "limit_unit", 2, false);
    if (unit == null) unit = "MB";
    if (!Set.of("MB", "GB").contains(unit)) throw Api.bad("限额单位不正确");
    config.put("limit_unit", unit);
    config.put(
        "limit_value",
        input.get("limit_value") == null
            ? null
            : Values.money(input.get("limit_value"), "限额", true));
    if ("是".equals(config.get("is_limit"))
        && (config.get("limit_value") == null || money(config, "limit_value").signum() <= 0))
      throw Api.bad("限额必须大于0");
    String date = Values.text(input, "customer_open_card_date", 10, false);
    if (date != null)
      try {
        LocalDate.parse(date);
      } catch (Exception e) {
        throw Api.bad("客户开卡日期格式不正确");
      }
    config.put("customer_open_card_date", date);
    return config;
  }

  @Transactional
  public Object approve(
      Actor actor,
      long id,
      String project,
      String number,
      Map<String, Object> input,
      boolean approve) {
    var order = lock(actor, id);
    open(order);
    if (approve && "unconfirmed".equals(order.get("settlement_status")))
      throw Api.conflict("请先确认订单结算并锁定资金");
    if (order.get("reserved_amount") == null) throw Api.conflict("历史订单资金尚未核对");
    var groups = groups(order);
    var group = group(groups, project);
    var sub = sub(group, number);
    if (!Set.of("待审核", "待划拨").contains(Objects.toString(sub.get("project_status"), ""))
        || n(sub, "allocated_count") > 0) throw Api.conflict("该项目状态不允许配置或审批");
    if (approve && !"待审核".equals(sub.get("project_status"))) throw Api.conflict("项目已经审核，请刷新查看");
    sub.put("project_config", configuration(input, line(id, group)));
    if (approve) {
      sub.put("project_status", "待划拨");
      sub.put("approved_by", actor.name());
      sub.put("approved_at", LocalDateTime.now().toString());
    }
    db.update(
        "UPDATE purchase_orders SET"
            + " projects=:projects,status=:status,project_status=:project,version=version+1,updated_at=NOW(6)"
            + " WHERE id=:id",
        Map.of(
            "id",
            id,
            "projects",
            write(groups),
            "status",
            approve ? "处理中" : order.get("status"),
            "project",
            approve ? "待划拨" : "待审核"));
    audit.record(
        actor, approve ? "order_project_approve" : "order_project_config", "purchase_orders", id);
    return Api.ok(Map.of("sub_no", number, "project_status", sub.get("project_status")));
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> approvedConfig(Map<String, Object> sub) {
    if (!"待划拨".equals(sub.get("project_status")) || !(sub.get("project_config") instanceof Map))
      throw Api.conflict("项目尚未审批通过");
    return (Map<String, Object>) sub.get("project_config");
  }

  private String stockFrom(
      Map<String, Object> item, Map<String, Object> config, Map<String, Object> args) {
    // Both representations must still be unassigned; deleted and non-inventory cards cannot ship.
    args.put("supplier", config.get("supplier_id"));
    args.put("account", config.get("carrier_account_id"));
    args.put("product", config.get("carrier_product_id"));
    args.put("spec", item.get("card_type_desc"));
    return " FROM sim_card_inventories i JOIN cards c ON c.id=i.card_id WHERE i.status='在库' AND"
        + " c.agent_id IS NULL AND c.current_holder_agent_id IS NULL AND c.deleted_at IS"
        + " NULL AND c.status='inventory' AND c.iccid IS NOT NULL AND c.iccid<>'' AND NOT"
        + " EXISTS(SELECT 1 FROM agent_sim_cards a WHERE a.sim_inventory_id=i.id OR"
        + " a.iccid=c.iccid) AND i.supplier_id=:supplier AND i.carrier_account_id=:account"
        + " AND i.carrier_product_id=:product AND CONCAT(i.card_material,'"
        + " ',i.card_size)=:spec";
  }

  public Object stock(
      Actor actor, long id, String project, String number, int page, int size, String keyword) {
    actor.require("orders", "view");
    actor.require("orders", "operate");
    var order = db.one("SELECT * FROM purchase_orders WHERE id=:id", Map.of("id", id));
    open(order);
    var group = group(groups(order), project);
    var sub = sub(group, number);
    var item = line(id, group);
    var args = new HashMap<String, Object>();
    String from = stockFrom(item, approvedConfig(sub), args);
    if (keyword != null && !keyword.isBlank()) {
      if (keyword.length() > 100) throw Api.bad("搜索内容过长");
      from += " AND (c.iccid LIKE :keyword OR c.msisdn LIKE :keyword OR c.imsi LIKE :keyword)";
      args.put("keyword", "%" + keyword.trim() + "%");
    }
    return db.paginate(
        from,
        "i.id,c.iccid,c.msisdn,c.imsi,i.card_material,i.card_size,i.carrier_status",
        "i.id",
        args,
        page,
        size);
  }

  private Map<String, Object> logistics(Map<String, Object> body, boolean shipping) {
    Values.only(body, LOGISTICS);
    String method = Values.text(body, "delivery_method", 20, true);
    if (!Set.of("商家邮寄", "自提").contains(method)) throw Api.bad("请选择配送方式");
    var result = new HashMap<String, Object>();
    result.put("delivery_method", method);
    for (String k :
        List.of(
            "express_company",
            "tracking_no",
            "receiver_name",
            "receiver_phone",
            "delivery_address",
            "remarks"))
      result.put(
          k,
          Values.text(
              body,
              k,
              k.equals("delivery_address")
                  ? 700
                  : k.equals("remarks") ? 500 : k.equals("receiver_phone") ? 20 : 100,
              false));
    if (shipping && method.equals("商家邮寄"))
      for (String k :
          List.of(
              "express_company",
              "tracking_no",
              "receiver_name",
              "receiver_phone",
              "delivery_address"))
        if (result.get(k) == null || result.get(k).toString().isBlank())
          throw Api.bad("邮寄交付请填写完整物流和收货信息");
    if (method.equals("自提")) {
      result.put("express_company", null);
      result.put("tracking_no", null);
    }
    return result;
  }

  @Transactional
  public Object updateLogistics(Actor actor, long id, Long allocation, Map<String, Object> body) {
    var order = lock(actor, id);
    if (Set.of("已取消", "已退回").contains(Objects.toString(order.get("status"), "")))
      throw Api.conflict("订单已关闭，不能维护物流");
    var data = logistics(body, allocation != null);
    if (allocation != null) {
      db.one(
          "SELECT id FROM allocation_records WHERE id=:batch AND order_id=:id FOR UPDATE",
          Map.of("id", id, "batch", allocation));
      var args = new HashMap<String, Object>(data);
      args.put("id", allocation);
      db.update(
          "UPDATE allocation_records SET "
              + String.join(",", data.keySet().stream().map(k -> k + "=:" + k).toList())
              + ",updated_at=NOW(6) WHERE id=:id",
          args);
    } else {
      var args = new HashMap<String, Object>(data);
      args.put("id", id);
      db.update(
          "UPDATE purchase_orders SET"
              + " delivery_method=:delivery_method,express_company=:express_company,tracking_no=:tracking_no,receiver_name=:receiver_name,receiver_phone=:receiver_phone,delivery_address=:delivery_address,logistics_remarks=:remarks,version=version+1,updated_at=NOW(6)"
              + " WHERE id=:id",
          args);
    }
    audit.record(actor, "order_logistics", "purchase_orders", id);
    return Api.ok(data);
  }

  private String hash(Object value) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(write(value).getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @Transactional
  public Object allocate(
      Actor actor, long id, String project, String number, Map<String, Object> body) {
    return allocate(actor, id, project, number, body, null);
  }

  @Transactional
  public Object allocateExcel(
      Actor actor,
      long id,
      String project,
      String number,
      org.springframework.web.multipart.MultipartFile file,
      Map<String, Object> body) {
    actor.require("orders", "operate");
    return allocate(actor, id, project, number, body, OrderIccidImport.parse(file));
  }

  public Object previewExcel(
      Actor actor,
      long id,
      String project,
      String number,
      org.springframework.web.multipart.MultipartFile file) {
    actor.require("orders", "view");
    actor.require("orders", "operate");
    var order = db.one("SELECT * FROM purchase_orders WHERE id=:id", Map.of("id", id));
    open(order);
    var group = group(groups(order), project);
    var sub = sub(group, number);
    var item = line(id, group);
    var config = configuration(approvedConfig(sub), item);
    var input = OrderIccidImport.parse(file);
    return Api.ok(
        OrderIccidImport.check(
                input,
                importStock(input, false),
                config,
                item.get("card_type_desc").toString(),
                n(sub, "quantity") - n(sub, "allocated_count"))
            .report());
  }

  private List<Map<String, Object>> importStock(OrderIccidImport.Input input, boolean locking) {
    var names =
        input.rows().stream()
            .filter(e -> e.error().isEmpty())
            .map(OrderIccidImport.Entry::iccid)
            .distinct()
            .toList();
    if (names.isEmpty()) return List.of();
    String query =
        "SELECT c.id card_id,c.iccid,c.msisdn,c.imsi,c.status"
            + " card_status,c.deleted_at,c.agent_id,c.current_holder_agent_id,i.id,i.status"
            + " inventory_status,i.supplier_id,i.carrier_account_id,i.carrier_product_id,i.card_material,i.card_size,EXISTS(SELECT"
            + " 1 FROM agent_sim_cards a WHERE a.sim_inventory_id=i.id OR a.iccid=c.iccid) assigned"
            + " FROM cards c LEFT JOIN sim_card_inventories i ON i.card_id=c.id WHERE c.iccid IN"
            + " (:names) ORDER BY i.id,c.id";
    var args = Map.<String, Object>of("names", names);
    var found = db.rows(query, args);
    if (locking && !found.isEmpty()) {
      var ids = found.stream().map(r -> r.get("id")).filter(Objects::nonNull).distinct().toList();
      if (!ids.isEmpty())
        db.rows(
            "SELECT id FROM sim_card_inventories WHERE id IN (:ids) ORDER BY id FOR UPDATE",
            Map.of("ids", ids));
      db.rows(
          "SELECT id FROM cards WHERE id IN (:ids) ORDER BY id FOR UPDATE",
          Map.of("ids", found.stream().map(r -> r.get("card_id")).distinct().toList()));
      found = db.rows(query + " FOR UPDATE", args);
    }
    return found;
  }

  private Map<String, Object> importReport(Object raw) {
    try {
      return json.readValue(raw.toString(), new TypeReference<>() {});
    } catch (Exception e) {
      throw new IllegalStateException("导入报告无法读取", e);
    }
  }

  public byte[] importErrors(Actor actor, long id, long allocation) {
    actor.require("orders", "view");
    var row =
        db.one(
            "SELECT import_result_json FROM allocation_records WHERE id=:batch AND order_id=:id",
            Map.of("batch", allocation, "id", id));
    if (row.get("import_result_json") == null) throw Api.bad("该批次没有导入失败文件");
    Object file = importReport(row.get("import_result_json")).get("error_file");
    if (!(file instanceof Map<?, ?> map)) throw Api.bad("该批次没有失败行");
    return Base64.getDecoder().decode(map.get("base64").toString());
  }

  private Object allocate(
      Actor actor,
      long id,
      String project,
      String number,
      Map<String, Object> body,
      OrderIccidImport.Input imported) {
    var order = lock(actor, id);
    Values.only(body, Set.of("card_ids", "identifiers", "idempotency_key", "logistics"));
    String key = Values.text(body, "idempotency_key", 64, true);
    if (!key.matches("[a-zA-Z0-9_-]{16,64}")) throw Api.bad("交付请求编号需为16至64位字母、数字、下划线或短横线");
    String fingerprint =
        imported == null
            ? hash(Map.of("project", project, "sub", number, "body", new TreeMap<>(body)))
            : hash(
                Map.of(
                    "project",
                    project,
                    "sub",
                    number,
                    "body",
                    new TreeMap<>(body),
                    "excel_digest",
                    imported.digest()));
    var prior =
        db.rows(
            "SELECT id,batch_no,total_count,success_count,request_hash,import_result_json FROM"
                + " allocation_records WHERE order_id=:id AND idempotency_key=:key",
            Map.of("id", id, "key", key));
    if (!prior.isEmpty()) {
      var old = prior.getFirst();
      if (!fingerprint.equals(old.get("request_hash"))) throw Api.conflict("该请求编号已用于另一批交付内容");
      var result =
          new LinkedHashMap<String, Object>(
              Map.of(
                  "id",
                  old.get("id"),
                  "batch_no",
                  old.get("batch_no"),
                  "success",
                  old.get("success_count"),
                  "idempotent",
                  true));
      if (old.get("import_result_json") != null)
        result.put("import", importReport(old.get("import_result_json")));
      return Api.ok(result);
    }
    open(order);
    if (!Set.of("reserved", "postpaid_pending")
        .contains(Objects.toString(order.get("settlement_status"), "")))
      throw Api.conflict("订单尚未确认结算，不能交付");
    verifyTotals(order, items(id));
    var groups = groups(order);
    if (groups.stream()
        .anyMatch(
            g ->
                subs(g).stream()
                    .anyMatch(
                        s ->
                            !Set.of("待审核", "待划拨", "已划拨")
                                .contains(Objects.toString(s.get("project_status"), "")))))
      throw Api.conflict("订单含无效或已关闭项目，请先核对订单");
    var group = group(groups, project);
    var sub = sub(group, number);
    var item = line(id, group);
    // Revalidate account/product availability even if configuration was approved some time ago.
    var config = configuration(approvedConfig(sub), item);
    long remaining = n(sub, "quantity") - n(sub, "allocated_count");
    OrderIccidImport.Checked checked =
        imported == null
            ? null
            : OrderIccidImport.check(
                imported,
                importStock(imported, true),
                config,
                item.get("card_type_desc").toString(),
                remaining);
    var ids = new TreeSet<Long>();
    var identifiers = new TreeSet<String>();
    Object raw = body.get("card_ids"), names = body.get("identifiers");
    if (raw instanceof List<?> list) {
      if (list.size() > 1000) throw Api.bad("单批最多交付1000张，请分批操作");
      for (Object value : list) ids.add(Values.integer(value, "库存卡", 1, Long.MAX_VALUE));
    } else if (raw != null) throw Api.bad("card_ids 必须为列表");
    if (names instanceof List<?> list) {
      if (list.size() > 1000) throw Api.bad("单批最多交付1000张，请分批操作");
      for (Object value : list) {
        if (!(value instanceof String v) || !v.trim().matches("[0-9A-Za-z_-]{1,50}"))
          throw Api.bad("卡号格式不正确");
        identifiers.add(v.trim());
      }
    } else if (names != null) throw Api.bad("identifiers 必须为列表");
    if (checked != null) {
      if (raw != null || names != null) throw Api.bad("Excel导入不能同时提交其他选卡方式");
      ids.addAll(checked.ids());
      if (ids.isEmpty())
        return Api.ok(Map.of("success", 0, "remaining", remaining, "import", checked.report()));
    } else if (ids.isEmpty() == identifiers.isEmpty()) throw Api.bad("请选择库存卡，或粘贴卡号，两种方式只能选择一种");
    if (!identifiers.isEmpty()) {
      var resolved = new HashMap<String, Long>();
      for (String field : List.of("iccid", "msisdn", "imsi")) {
        var matches =
            db.rows(
                "SELECT i.id,c."
                    + field
                    + " identifier FROM cards c JOIN sim_card_inventories i ON i.card_id=c.id WHERE"
                    + " c."
                    + field
                    + " IN (:names) ORDER BY i.id",
                Map.of("names", identifiers));
        for (var match : matches) {
          String value = match.get("identifier").toString();
          Long old = resolved.putIfAbsent(value, n(match, "id"));
          if (old != null && old != n(match, "id")) throw Api.conflict("号码对应多张卡，请改用ICCID");
        }
      }
      for (String value : identifiers) {
        if (!resolved.containsKey(value)) throw Api.bad("卡号不存在或未入库：" + value);
        ids.add(resolved.get(value));
      }
    }
    if (ids.size() > remaining) throw Api.conflict("本项目剩余可交付" + remaining + "张");
    // Deterministic locks across orders prevent the same inventory card from being delivered twice.
    var locked =
        db.rows(
            "SELECT id,card_id FROM sim_card_inventories WHERE id IN (:ids) ORDER BY id FOR UPDATE",
            Map.of("ids", ids));
    if (locked.size() != ids.size()) throw Api.conflict("部分库存卡不存在，请刷新");
    db.rows(
        "SELECT id FROM cards WHERE id IN (:ids) ORDER BY id FOR UPDATE",
        Map.of("ids", locked.stream().map(r -> r.get("card_id")).toList()));
    var args = new HashMap<String, Object>();
    String from = stockFrom(item, config, args);
    args.put("ids", ids);
    var stock =
        db.rows(
            "SELECT"
                + " i.id,i.card_id,i.carrier_account_id,i.carrier_product_id,c.iccid,c.msisdn,c.imsi,c.carrier_card_status"
                + from
                + " AND i.id IN (:ids) ORDER BY i.id FOR UPDATE",
            args);
    if (stock.size() != ids.size())
      throw Api.conflict("部分卡片已被交付、缺少ICCID或与审批的供应商、账户、套餐、材质尺寸不匹配，请刷新选卡");
    long agent = n(order, "agent_id");
    db.one(
        "SELECT id FROM agents WHERE id=:id AND status=1 AND deleted_at IS NULL FOR SHARE",
        Map.of("id", agent));
    if ("shared".equals(item.get("sharing_type"))) {
      if (item.get("agent_pool_id") == null) throw Api.bad("共享卡必须关联客户流量池");
      db.one(
          "SELECT id FROM agent_traffic_pools WHERE id=:id AND agent_id=:agent AND"
              + " base_product_id=:product AND status='正常' FOR SHARE",
          Map.of(
              "id",
              item.get("agent_pool_id"),
              "agent",
              agent,
              "product",
              item.get("base_product_id")));
    }
    if (!(body.get("logistics") instanceof Map<?, ?> map)) throw Api.bad("请填写本批物流信息");
    @SuppressWarnings("unchecked")
    var shipment = logistics((Map<String, Object>) map, true);
    String batch = "ALLOC-" + id + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    var record = new HashMap<String, Object>(shipment);
    record.put("batch_no", batch);
    record.put("order_id", id);
    record.put("order_item_id", item.get("id"));
    record.put("project_no", number);
    record.put("total_count", checked == null ? stock.size() : checked.report().get("total"));
    record.put("success_count", stock.size());
    record.put("fail_count", checked == null ? 0 : checked.report().get("failed_count"));
    if (checked != null) record.put("import_result_json", write(checked.report()));
    record.put("allocator", actor.name());
    record.put("idempotency_key", key);
    record.put("request_hash", fingerprint);
    long allocation = db.insert("allocation_records", record);
    var product =
        db.one(
            "SELECT package_capacity,capacity_unit FROM base_products WHERE id=:id",
            Map.of("id", item.get("base_product_id")));
    var now = LocalDateTime.now();
    for (var card : stock) {
      var owned = new HashMap<String, Object>();
      for (String k :
          List.of("iccid", "imsi", "msisdn", "carrier_account_id", "carrier_product_id"))
        owned.put(k, card.get(k));
      owned.put("sim_inventory_id", card.get("id"));
      owned.put("agent_id", agent);
      owned.put("current_holder_agent_id", agent);
      owned.put("base_product_id", item.get("base_product_id"));
      owned.put("carrier_type", carrier(item.get("carrier_type")));
      owned.put("user_business_type", item.get("user_business_type"));
      owned.put("sharing_type", item.get("sharing_type"));
      owned.put("agent_pool_id", item.get("agent_pool_id"));
      owned.put("status", "正常");
      owned.put("allocated_at", now);
      // Physical delivery initializes customer ownership; network status remains an actual carrier
      // reading.
      owned.put("network_status", card.get("carrier_card_status"));
      owned.put("lifecycle", "待激活");
      owned.put("real_name_required", "是".equals(config.get("real_name_auth")) ? 1 : 0);
      db.insert("agent_sim_cards", owned);
      db.insert(
          "allocation_details",
          Map.of(
              "allocation_id",
              allocation,
              "sim_inventory_id",
              card.get("id"),
              "iccid",
              card.get("iccid"),
              "agent_id",
              agent,
              "status",
              "成功"));
    }
    if (db.update(
            "UPDATE sim_card_inventories SET status='已分配',updated_at=NOW(6) WHERE id IN (:ids) AND"
                + " status='在库'",
            Map.of("ids", ids))
        != ids.size()) throw Api.conflict("库存已被其他交付占用，请刷新");
    var updates = new HashMap<String, Object>();
    updates.put("agent", agent);
    updates.put("product", item.get("base_product_id"));
    updates.put("sharing", item.get("sharing_type"));
    updates.put("pool", item.get("agent_pool_id"));
    updates.put("capacity", product.get("package_capacity"));
    updates.put("unit", product.get("capacity_unit"));
    updates.put("ids", stock.stream().map(r -> r.get("card_id")).toList());
    updates.put("opened", config.get("customer_open_card_date"));
    db.update(
        "UPDATE cards SET"
            + " agent_id=:agent,current_holder_agent_id=:agent,base_product_id=:product,sharing_type=:sharing,agent_pool_id=:pool,package_capacity=:capacity,capacity_unit=:unit,customer_open_card_date=:opened,customer_open_card_date_manual=IF(:opened"
            + " IS NULL,0,1),updated_at=NOW(6) WHERE id IN (:ids)",
        updates);
    sub.put("allocated_count", n(sub, "allocated_count") + stock.size());
    sub.put("project_status", "已划拨");
    sub.put("allocation_id", allocation);
    if ("shared".equals(item.get("sharing_type")))
      db.update(
          "UPDATE agent_traffic_pools SET total_cards=total_cards+:qty,updated_at=NOW(6) WHERE"
              + " id=:id",
          Map.of("qty", stock.size(), "id", item.get("agent_pool_id")));
    long left = remaining - stock.size();
    if (left > 0) {
      var next = new HashMap<String, Object>();
      next.put("sub_no", project + "-" + (subs(group).size() + 1));
      next.put("source", "remaining");
      next.put("quantity", left);
      next.put("allocated_count", 0);
      next.put("project_status", "待划拨");
      next.put("project_config", config);
      subs(group).add(next);
    }
    boolean complete =
        groups.stream()
            .allMatch(g -> subs(g).stream().allMatch(s -> "已划拨".equals(s.get("project_status"))));
    if (complete) {
      var lines = items(id);
      for (var l : lines) {
        long actual =
            db.count(
                "SELECT COUNT(*) FROM allocation_details d JOIN allocation_records r ON"
                    + " r.id=d.allocation_id WHERE r.order_id=:id AND r.order_item_id=:item AND"
                    + " d.status='成功'",
                Map.of("id", id, "item", l.get("id")));
        if (actual != n(l, "quantity")) throw Api.conflict("项目交付数量与商品明细不符，请核对历史项目");
      }
      settle(order, lines);
    }
    db.update(
        "UPDATE purchase_orders SET"
            + " projects=:projects,status=:status,project_status=:project,version=version+1,updated_at=NOW(6)"
            + " WHERE id=:id",
        Map.of(
            "id",
            id,
            "projects",
            write(groups),
            "status",
            complete ? "已完成" : "处理中",
            "project",
            complete ? "已划拨" : "待划拨"));
    audit.record(actor, "order_deliver", "purchase_orders", id);
    var result =
        new LinkedHashMap<String, Object>(
            Map.of(
                "id",
                allocation,
                "batch_no",
                batch,
                "success",
                stock.size(),
                "remaining",
                left,
                "status",
                complete ? "已完成" : "处理中",
                "idempotent",
                false));
    if (checked != null) result.put("import", checked.report());
    return Api.ok(result);
  }

  private void settle(Map<String, Object> order, List<Map<String, Object>> lines) {
    long id = n(order, "id");
    if (lines.isEmpty() || order.get("reserved_amount") == null)
      throw Api.conflict("订单明细或锁定资金尚未核对");
    boolean postpaid = postpaid(lines);
    var wallet =
        db.one(
            "SELECT * FROM wallets WHERE agent_id=:agent FOR UPDATE",
            Map.of("agent", order.get("agent_id")));
    if (n(wallet, "status") != 1) throw Api.conflict("客户钱包已冻结，交付已回滚");
    BigDecimal total = money(order, "total_amount"),
        reserved = money(order, "reserved_amount"),
        balance = money(wallet, "balance");
    if (postpaid) {
      BigDecimal cardFee =
          lines.stream().map(l -> money(l, "card_fee")).reduce(BigDecimal.ZERO, BigDecimal::add);
      if (reserved.signum() != 0
          || n(order, "card_fee_deducted") != 0
          || order.get("card_fee_bill_id") != null) throw Api.conflict("历史后付费卡板费用需先对账");
      if (available(wallet).compareTo(cardFee) < 0) throw Api.conflict("可用余额不足，无法冻结后付费卡板费，交付已回滚");
      db.update(
          "UPDATE wallets SET frozen_amount=frozen_amount+:fee,updated_at=NOW(6) WHERE id=:id",
          Map.of("fee", cardFee, "id", wallet.get("id")));
      if (cardFee.signum() > 0)
        log(wallet, cardFee, balance, "order_freeze", id, "后付费订单卡板费冻结：" + order.get("order_no"));
      db.update(
          "UPDATE purchase_orders SET"
              + " settlement_status='postpaid_pending',postpaid_card_reserved=:fee,settled_at=NOW(6)"
              + " WHERE id=:id",
          Map.of("fee", cardFee, "id", id));
    } else {
      if (reserved.compareTo(total) != 0 || money(wallet, "frozen_amount").compareTo(reserved) < 0)
        throw Api.conflict("本订单冻结金额不足或不一致，交付已回滚，请先对账");
      if (available(wallet).add(reserved).compareTo(total) < 0)
        throw Api.conflict("钱包可用资金不足，交付已回滚");
      BigDecimal
          cash =
              balance
                  .subtract(money(wallet, "frozen_amount").subtract(reserved))
                  .max(BigDecimal.ZERO)
                  .min(total),
          credit = total.subtract(cash),
          after = balance.subtract(cash);
      if (money(wallet, "credit_used").add(credit).compareTo(money(wallet, "credit_limit")) > 0)
        throw Api.conflict("信用额度不足，交付已回滚");
      db.update(
          "UPDATE wallets SET"
              + " balance=balance-:cash,credit_used=credit_used+:credit,frozen_amount=frozen_amount-:reserved,updated_at=NOW(6)"
              + " WHERE id=:id",
          Map.of("cash", cash, "credit", credit, "reserved", reserved, "id", wallet.get("id")));
      log(
          wallet,
          total.negate(),
          after,
          "order_deduct",
          id,
          "订单交付结算：" + order.get("order_no") + "；余额扣款" + cash + "，信用使用" + credit);
      db.update(
          "UPDATE purchase_orders SET"
              + " reserved_amount=0,settlement_status='settled',settled_amount=:amount,settled_at=NOW(6)"
              + " WHERE id=:id",
          Map.of("amount", total, "id", id));
      // A paid bill is a receipt of this settlement, never a second payment request.
      db.insert(
          "monthly_bills",
          Map.of(
              "agent_id",
              order.get("agent_id"),
              "bill_month",
              LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM")),
              "bill_type",
              "prepaid",
              "purchase_order_id",
              id,
              "bill_status",
              "已出",
              "payment_status",
              "已支付",
              "purchase_amount",
              total,
              "total_amount",
              total,
              "pay_time",
              System.currentTimeMillis() / 1000));
    }
  }

  public Object deliveries(Actor actor, long id) {
    if (actor.admin()) actor.require("orders", "view");
    else actor.requireClient();
    db.one(
        "SELECT id FROM purchase_orders WHERE id=:id"
            + (actor.admin() ? "" : " AND agent_id=:agent"),
        Map.of("id", id, "agent", actor.id()));
    return Api.ok(
        db.rows(
            "SELECT"
                + " id,batch_no,project_no,order_item_id,total_count,success_count,fail_count,allocator,delivery_method,express_company,tracking_no,receiver_name,receiver_phone,delivery_address,remarks,created_at"
                + " FROM allocation_records WHERE order_id=:id ORDER BY id DESC",
            Map.of("id", id)));
  }

  public Object deliveryCards(Actor actor, long id, long allocation, int page, int size) {
    if (actor.admin()) actor.require("orders", "view");
    else actor.requireClient();
    db.one(
        "SELECT r.id FROM allocation_records r JOIN purchase_orders o ON o.id=r.order_id WHERE"
            + " r.id=:batch AND o.id=:id"
            + (actor.admin() ? "" : " AND o.agent_id=:agent"),
        Map.of("id", id, "batch", allocation, "agent", actor.id()));
    return db.paginate(
        "FROM allocation_details d WHERE d.allocation_id=:id",
        "d.id,d.iccid,d.status,d.fail_reason,d.created_at",
        "d.id",
        new HashMap<>(Map.of("id", allocation)),
        page,
        size);
  }
}
