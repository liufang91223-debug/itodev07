package cn.iot.platform.catalog;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductCatalog {
  private final Db db;
  private final Audit audit;
  private static final Set<String> SUBS =
      Set.of("favorable_prices", "excess_pricing", "function_fee", "card_prices", "tiers");
  private static final Set<String> MAIN =
      Set.of(
          "name",
          "carrier_type",
          "traffic_property",
          "user_business_type",
          "service_cycle",
          "remark",
          "product_category",
          "topup_scope",
          "additional_function",
          "is_has_voice_function",
          "billing_mode",
          "billing_rule",
          "sharing_type",
          "package_capacity",
          "capacity_unit",
          "is_allow_retail",
          "status");
  private static final List<String> CHILDREN =
      List.of("favorable_prices", "excess_pricings", "function_fees", "card_prices");

  public ProductCatalog(Db db, Audit audit) {
    this.db = db;
    this.audit = audit;
  }

  private static String table(boolean agent) {
    return agent ? "agent_products" : "base_products";
  }

  private static String module(boolean agent) {
    return agent ? "agent-products" : "base-products";
  }

  private static String owner(boolean agent) {
    return agent ? "agent_product_id" : "base_product_id";
  }

  private static String child(boolean agent, String suffix) {
    return (agent ? "agent_product_" : "base_product_") + suffix;
  }

  private static long flag(Object raw, String name) {
    if (raw instanceof Boolean b) return b ? 1 : 0;
    return Values.integer(raw, name, 0, 1);
  }

  private static BigDecimal price(Object raw, String name) {
    BigDecimal result = Values.money(raw, name, true);
    if (result.compareTo(new BigDecimal("99999999.99")) > 0) throw Api.bad(name + " 超出范围");
    return result;
  }

  private static String choice(Map<String, Object> data, String key, Set<String> options) {
    String value = Values.text(data, key, 100, true);
    if (!options.contains(value)) throw Api.bad(key + " 取值不正确");
    return value;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> object(Object raw, String name) {
    if (!(raw instanceof Map<?, ?> map)
        || map.keySet().stream().anyMatch(k -> !(k instanceof String)))
      throw Api.bad(name + " 必须为对象");
    return new HashMap<>((Map<String, Object>) map);
  }

  private static List<Map<String, Object>> array(Object raw, String name) {
    if (!(raw instanceof List<?> list) || list.size() > 1000)
      throw Api.bad(name + " 必须为不超过1000项的列表");
    return list.stream().map(item -> object(item, name)).toList();
  }

  private void update(String table, long id, Map<String, Object> values) {
    if (values.isEmpty()) return;
    var args = new HashMap<>(values);
    args.put("id", id);
    String sets = String.join(",", values.keySet().stream().map(k -> "`" + k + "`=:" + k).toList());
    db.update("UPDATE " + table + " SET " + sets + ",updated_at=NOW(6) WHERE id=:id", args);
  }

  public Map<String, Object> listAgents(
      Actor actor, int page, int size, Long agent, String keyword) {
    return listAgents(actor, page, size, agent, keyword, Map.of());
  }

  public Map<String, Object> listAgents(
      Actor actor, int page, int size, Long agent, String keyword, Map<String, String> filters) {
    actor.require("agent-products", "view");
    String from =
        "FROM agent_products r JOIN agents a ON a.id=r.agent_id AND a.deleted_at IS NULL JOIN"
            + " base_products b ON b.id=r.base_product_id WHERE 1=1";
    var args = new HashMap<String, Object>();
    if (agent != null) {
      from += " AND r.agent_id=:agent";
      args.put("agent", agent);
    }
    if (keyword != null && !keyword.isBlank()) {
      if (keyword.length() > 200) throw Api.bad("搜索内容过长");
      from += " AND CONCAT_WS(' ',a.name,b.name) LIKE :q";
      args.put("q", "%" + keyword.trim() + "%");
    }
    var f = new ListFilters(filters, args);
    f.equal("status", "r.status")
        .equal("base_product_id", "r.base_product_id")
        .like("agent_name", "a.name").like("product_name", "b.name");
    for (String field :
        List.of(
            "carrier_type",
            "traffic_property",
            "user_business_type",
            "billing_mode",
            "billing_rule",
            "is_allow_retail")) f.equal(field, "b." + field);
    return db.paginate(
        from + f,
        "r.id,r.agent_id,a.name agent_name,r.base_product_id,b.name product_name,b.name"
            + " base_product_name,b.carrier_type,b.traffic_property,b.user_business_type,b.additional_function,b.billing_mode,b.billing_rule,b.service_cycle,b.package_capacity,b.capacity_unit,b.is_has_voice_function,b.is_allow_retail,r.price,r.standard_price,r.floor_price,r.retail_price,r.status,r.imported_at,r.created_at,r.updated_at,(SELECT"
            + " COUNT(*) FROM cards c WHERE c.deleted_at IS NULL AND c.agent_id=r.agent_id AND"
            + " c.base_product_id=r.base_product_id) card_count",
        "r.id DESC",
        args,
        page,
        size);
  }

  public Map<String, Object> detail(Actor actor, boolean agent, long id) {
    actor.require(module(agent), "view");
    var result =
        new HashMap<>(db.one("SELECT * FROM " + table(agent) + " WHERE id=:id", Map.of("id", id)));
    for (String suffix : CHILDREN) {
      var rows =
          db.rows(
              "SELECT * FROM "
                  + child(agent, suffix)
                  + " WHERE "
                  + owner(agent)
                  + "=:id ORDER BY id",
              Map.of("id", id));
      String key =
          suffix.equals("excess_pricings")
              ? "excess_pricing"
              : suffix.equals("function_fees") ? "function_fee" : suffix;
      result.put(
          key,
          suffix.equals("excess_pricings") || suffix.equals("function_fees")
              ? rows.isEmpty() ? null : rows.getFirst()
              : rows);
    }
    if (!agent)
      result.put(
          "tiers",
          db.rows(
              "SELECT * FROM base_product_tiers WHERE base_product_id=:id ORDER BY period_count,id",
              Map.of("id", id)));
    else {
      var base =
          db.one(
              "SELECT name,billing_mode FROM base_products WHERE id=:id",
              Map.of("id", result.get("base_product_id")));
      result.put("product_name", base.get("name"));
      result.put("billing_mode", base.get("billing_mode"));
      result.put(
          "agent_name",
          db.one("SELECT name FROM agents WHERE id=:id", Map.of("id", result.get("agent_id")))
              .get("name"));
    }
    return result;
  }

  public Map<String, Object> pricingOptions(Actor actor, boolean agent) {
    actor.require(module(agent), "view");
    return Map.of("card_types", db.rows("SELECT id,name FROM card_types ORDER BY id", Map.of()));
  }

  public Map<String, Object> agentFormOptions(Actor actor) {
    actor.require("agent-products", "create");
    return Map.of(
        "agents",
        db.rows(
            "SELECT id,name FROM agents WHERE status=1 AND deleted_at IS NULL ORDER BY name,id",
            Map.of()),
        "base_products",
        db.rows(
            "SELECT id,name,carrier_type,status FROM base_products ORDER BY name,id", Map.of()));
  }

  private Map<String, Object> baseFields(Map<String, Object> body, Map<String, Object> previous) {
    var result = new HashMap<String, Object>();
    var merged = new HashMap<>(previous);
    merged.putAll(body);
    for (String key : MAIN)
      if (body.containsKey(key)) {
        Object value = body.get(key);
        if (Set.of("is_has_voice_function", "is_allow_retail").contains(key))
          result.put(key, flag(value, key));
        else if (key.equals("service_cycle"))
          result.put(key, Values.integer(value, key, 1, 10000000));
        else if (key.equals("package_capacity")) result.put(key, price(value, key));
        else
          result.put(
              key,
              Values.text(
                  body,
                  key,
                  key.equals("remark")
                      ? 100000
                      : key.equals("additional_function")
                          ? 500
                          : key.equals("name")
                              ? 100
                              : key.equals("billing_rule")
                                  ? 30
                                  : key.equals("status")
                                          || key.equals("product_category")
                                          || key.equals("capacity_unit")
                                      ? 10
                                      : 20,
                  !Set.of("remark", "additional_function", "billing_rule", "topup_scope")
                      .contains(key)));
      }
    for (String key :
        List.of(
            "name",
            "carrier_type",
            "traffic_property",
            "user_business_type",
            "service_cycle",
            "billing_mode",
            "package_capacity")) if (merged.get(key) == null) throw Api.bad(key + " 为必填项");
    choice(merged, "billing_mode", Set.of("prepay", "after_pay"));
    if (merged.get("billing_rule") != null)
      choice(
          merged,
          "billing_rule",
          Set.of("single_gear", "ladder_accumulation", "ladder_fixed_price"));
    if (merged.get("sharing_type") != null)
      choice(merged, "sharing_type", Set.of("shared", "non_shared"));
    if (merged.get("status") != null) choice(merged, "status", Set.of("有效", "失效"));
    if (merged.get("capacity_unit") != null)
      choice(merged, "capacity_unit", Set.of("MB", "GB", "次"));
    if (merged.get("product_category") != null)
      choice(merged, "product_category", Set.of("main", "topup"));
    if ("after_pay".equals(merged.get("billing_mode"))
        && !"自然月".equals(merged.get("user_business_type"))) throw Api.bad("后付费套餐必须使用自然月业务模式");
    return result;
  }

  @Transactional
  public Map<String, Object> save(Actor actor, boolean agent, Long id, Map<String, Object> body) {
    actor.require(module(agent), id == null ? "create" : "edit");
    var allowed = new HashSet<>(SUBS);
    allowed.addAll(
        agent
            ? Set.of(
                "agent_id",
                "base_product_id",
                "carrier_product_id",
                "price",
                "standard_price",
                "floor_price",
                "retail_price",
                "status")
            : MAIN);
    if (agent && body.containsKey("tiers")) throw Api.bad("客户套餐不支持直接设置基础梯阶");
    Values.only(body, allowed);
    var previous =
        id == null
            ? new HashMap<String, Object>()
            : db.one("SELECT * FROM " + table(agent) + " WHERE id=:id", Map.of("id", id));
    var values = new HashMap<String, Object>();
    Map<String, Object> base;
    if (agent) {
      long customer =
          id == null
              ? Values.integer(body.get("agent_id"), "agent_id", 1, Long.MAX_VALUE)
              : Values.id(previous, "agent_id");
      long product =
          id == null
              ? Values.integer(body.get("base_product_id"), "base_product_id", 1, Long.MAX_VALUE)
              : Values.id(previous, "base_product_id");
      if (id != null
          && (body.containsKey("agent_id")
                  && Values.integer(body.get("agent_id"), "agent_id", 1, Long.MAX_VALUE) != customer
              || body.containsKey("base_product_id")
                  && Values.integer(
                          body.get("base_product_id"), "base_product_id", 1, Long.MAX_VALUE)
                      != product)) throw Api.bad("客户和通用套餐关联创建后不能修改");
      db.one(
          "SELECT id FROM agents WHERE id=:id AND status=1 AND deleted_at IS NULL FOR UPDATE",
          Map.of("id", customer));
      base = db.one("SELECT * FROM base_products WHERE id=:id FOR SHARE", Map.of("id", product));
      if (id == null) {
        values.put("agent_id", customer);
        values.put("base_product_id", product);
        values.put("imported_at", LocalDateTime.now());
      }
      for (String field : List.of("price", "standard_price", "floor_price", "retail_price"))
        if (body.containsKey(field))
          values.put(field, body.get(field) == null ? null : price(body.get(field), field));
      if (body.containsKey("status"))
        values.put("status", choice(body, "status", Set.of("有效", "失效")));
      if (body.containsKey("carrier_product_id")) {
        Object carrier = body.get("carrier_product_id");
        Long cp =
            carrier == null
                ? null
                : Values.integer(carrier, "carrier_product_id", 1, Long.MAX_VALUE);
        if (cp != null) db.one("SELECT id FROM carrier_products WHERE id=:id", Map.of("id", cp));
        values.put("carrier_product_id", cp);
      }
    } else {
      if (id != null)
        previous = db.one("SELECT * FROM base_products WHERE id=:id FOR UPDATE", Map.of("id", id));
      values.putAll(baseFields(body, previous));
      base = new HashMap<>(previous);
      base.putAll(values);
    }
    if (id != null && agent)
      db.one("SELECT id FROM agent_products WHERE id=:id FOR UPDATE", Map.of("id", id));
    if (id == null) id = db.insert(table(agent), values);
    else update(table(agent), id, values);
    saveChildren(agent, id, body, "after_pay".equals(base.get("billing_mode")));
    audit.record(actor, previous.isEmpty() ? "create" : "update", table(agent), id);
    // A caller with create/edit only must be able to save without a separate view grant.
    return Map.of("id", id);
  }

  private void replace(boolean agent, long id, String suffix, List<Map<String, Object>> rows) {
    db.update(
        "DELETE FROM " + child(agent, suffix) + " WHERE " + owner(agent) + "=:id",
        Map.of("id", id));
    for (var row : rows) {
      row.put(owner(agent), id);
      db.insert(child(agent, suffix), row);
    }
  }

  private static LocalDateTime effective(Object raw) {
    if (raw == null) return LocalDateTime.now();
    if (!(raw instanceof String value) || value.length() > 40) throw Api.bad("生效时间格式不正确");
    try {
      return LocalDateTime.parse(value.replace(' ', 'T'));
    } catch (java.time.format.DateTimeParseException e) {
      throw Api.bad("生效时间格式不正确");
    }
  }

  private void saveChildren(boolean agent, long id, Map<String, Object> body, boolean postpaid) {
    if (body.containsKey("favorable_prices")) {
      var rows = new ArrayList<Map<String, Object>>();
      var cycles = new HashSet<Long>();
      for (var item : array(body.get("favorable_prices"), "favorable_prices")) {
        Values.only(
            item,
            agent
                ? Set.of(
                    "cycles",
                    "distributor_price",
                    "floor_price",
                    "topup_price",
                    "keep_number_price",
                    "effective_at")
                : Set.of("cycles", "distributor_price", "floor_price", "effective_at"));
        long cycle = Values.integer(item.get("cycles"), "cycles", 1, 1000);
        if (!cycles.add(cycle)) throw Api.bad("套餐周期不能重复");
        if (postpaid && cycle != 1) throw Api.bad("后付费套餐价格周期必须为1");
        var row = new HashMap<String, Object>();
        row.put("cycles", cycle);
        row.put("distributor_price", price(item.get("distributor_price"), "标准价"));
        row.put("floor_price", price(item.getOrDefault("floor_price", 0), "底价"));
        row.put("effective_at", effective(item.get("effective_at")));
        if (agent)
          for (String key : List.of("topup_price", "keep_number_price"))
            row.put(key, item.get(key) == null ? null : price(item.get(key), key));
        rows.add(row);
      }
      replace(agent, id, "favorable_prices", rows);
    }
    if (body.containsKey("function_fee")) {
      var rows = new ArrayList<Map<String, Object>>();
      if (body.get("function_fee") != null) {
        var item = object(body.get("function_fee"), "function_fee");
        Values.only(
            item, Set.of("function_cycle", "function_distributor_price", "function_floor_price"));
        var row = new HashMap<String, Object>();
        row.put(
            "function_cycle",
            Values.integer(item.getOrDefault("function_cycle", 1), "function_cycle", 1, 1000));
        for (String key : List.of("function_distributor_price", "function_floor_price"))
          row.put(key, item.get(key) == null ? null : price(item.get(key), key));
        if (postpaid && row.get("function_distributor_price") == null)
          throw Api.bad("后付费必须填写功能费标准价");
        rows.add(row);
      } else if (postpaid) throw Api.bad("后付费必须配置功能费");
      replace(agent, id, "function_fees", rows);
    }
    if (body.containsKey("excess_pricing")) {
      var rows = new ArrayList<Map<String, Object>>();
      if (body.get("excess_pricing") != null) {
        var item = object(body.get("excess_pricing"), "excess_pricing");
        Values.only(
            item,
            Set.of(
                "excess_rate_quantity",
                "excess_rate_unit",
                "excess_distributor_price",
                "excess_floor_price"));
        var row = new HashMap<String, Object>();
        row.put(
            "excess_rate_quantity",
            item.get("excess_rate_quantity") == null
                ? null
                : Values.integer(
                    item.get("excess_rate_quantity"), "excess_rate_quantity", 1, 100000000));
        row.put("excess_rate_unit", item.getOrDefault("excess_rate_unit", "MB"));
        choice(row, "excess_rate_unit", Set.of("MB", "GB"));
        for (String key : List.of("excess_distributor_price", "excess_floor_price"))
          row.put(key, item.get(key) == null ? null : price(item.get(key), key));
        if (postpaid
            && (row.get("excess_rate_quantity") == null
                || row.get("excess_distributor_price") == null)) throw Api.bad("后付费必须填写超额计费单位和标准价");
        rows.add(row);
      } else if (postpaid) throw Api.bad("后付费必须配置超额计费");
      replace(agent, id, "excess_pricings", rows);
    }
    if (body.containsKey("card_prices")) {
      var rows = new ArrayList<Map<String, Object>>();
      var ids = new HashSet<Long>();
      for (var item : array(body.get("card_prices"), "card_prices")) {
        Values.only(
            item,
            Set.of(
                "card_type_id",
                "card_type_name",
                "is_enabled",
                "distributor_price",
                "floor_price"));
        long card = Values.integer(item.get("card_type_id"), "card_type_id", 1, Long.MAX_VALUE);
        if (!ids.add(card)) throw Api.bad("卡片材质定价不能重复");
        var type = db.one("SELECT name FROM card_types WHERE id=:id FOR SHARE", Map.of("id", card));
        var row = new HashMap<String, Object>();
        row.put("card_type_id", card);
        row.put("card_type_name", type.get("name"));
        long enabled = flag(item.getOrDefault("is_enabled", false), "is_enabled");
        row.put("is_enabled", enabled);
        for (String key : List.of("distributor_price", "floor_price"))
          row.put(key, item.get(key) == null ? null : price(item.get(key), key));
        if (enabled == 1 && row.get("distributor_price") == null) throw Api.bad("启用的卡片材质必须填写标准价");
        rows.add(row);
      }
      replace(agent, id, "card_prices", rows);
    }
    if (!agent && body.containsKey("tiers")) {
      var rows = new ArrayList<Map<String, Object>>();
      var periods = new HashSet<Long>();
      for (var item : array(body.get("tiers"), "tiers")) {
        Values.only(
            item,
            Set.of(
                "period_count",
                "price",
                "overspeed_fee",
                "overspeed_unit",
                "function_fee",
                "card_price"));
        long period = Values.integer(item.get("period_count"), "period_count", 1, 1000);
        if (!periods.add(period) || postpaid && period != 1) throw Api.bad("梯阶周期重复或不符合后付费规则");
        var row = new HashMap<String, Object>();
        row.put("period_count", period);
        row.put("price", Values.money(item.get("price"), "套餐价格", true));
        for (String key : List.of("overspeed_fee", "function_fee", "card_price"))
          row.put(key, item.get(key) == null ? null : Values.money(item.get(key), key, true));
        row.put("overspeed_unit", Values.text(item, "overspeed_unit", 50, false));
        rows.add(row);
      }
      db.update("DELETE FROM base_product_tiers WHERE base_product_id=:id", Map.of("id", id));
      for (var row : rows) {
        row.put("base_product_id", id);
        db.insert("base_product_tiers", row);
      }
    }
  }

  @Transactional
  public void delete(Actor actor, boolean agent, long id) {
    actor.require(module(agent), "delete");
    db.one("SELECT id FROM " + table(agent) + " WHERE id=:id FOR UPDATE", Map.of("id", id));
    if (agent
        && db.count(
                "SELECT COUNT(*) FROM shopping_cart_items WHERE agent_product_id=:id",
                Map.of("id", id))
            > 0) throw Api.conflict("客户套餐已在购物车中使用，请先移除或设置为失效");
    if (!agent
        && (db.count(
                    "SELECT COUNT(*) FROM agent_products WHERE base_product_id=:id",
                    Map.of("id", id))
                > 0
            || db.count(
                    "SELECT COUNT(*) FROM order_items WHERE base_product_id=:id", Map.of("id", id))
                > 0)) throw Api.conflict("套餐已经被客户或订单使用，请设置为失效");
    for (String suffix : CHILDREN)
      db.update(
          "DELETE FROM " + child(agent, suffix) + " WHERE " + owner(agent) + "=:id",
          Map.of("id", id));
    if (!agent)
      db.update("DELETE FROM base_product_tiers WHERE base_product_id=:id", Map.of("id", id));
    db.update("DELETE FROM " + table(agent) + " WHERE id=:id", Map.of("id", id));
    audit.record(actor, "delete", table(agent), id);
  }

  @Transactional
  public Map<String, Object> importProducts(Actor actor, Map<String, Object> body) {
    actor.require("agent-products", "create");
    Values.only(body, Set.of("agent_id", "base_product_ids"));
    long agent = Values.integer(body.get("agent_id"), "agent_id", 1, Long.MAX_VALUE);
    if (!(body.get("base_product_ids") instanceof List<?> ids)
        || ids.isEmpty()
        || ids.size() > 1000) throw Api.bad("请选择1至1000个套餐");
    db.one(
        "SELECT id FROM agents WHERE id=:id AND status=1 AND deleted_at IS NULL FOR UPDATE",
        Map.of("id", agent));
    var added = new ArrayList<Long>();
    var skipped = new ArrayList<Long>();
    for (long bp :
        ids.stream()
            .map(v -> Values.integer(v, "base_product_id", 1, Long.MAX_VALUE))
            .distinct()
            .sorted()
            .toList()) {
      db.one(
          "SELECT id FROM base_products WHERE id=:id AND status='有效' FOR SHARE", Map.of("id", bp));
      if (db.count(
              "SELECT COUNT(*) FROM agent_products WHERE agent_id=:agent AND base_product_id=:bp",
              Map.of("agent", agent, "bp", bp))
          > 0) skipped.add(bp);
      else {
        long id =
            Values.id(
                save(actor, true, null, Map.of("agent_id", agent, "base_product_id", bp)), "id");
        var copies =
            Map.of(
                "favorable_prices", "cycles,distributor_price,floor_price,effective_at",
                "excess_pricings",
                    "excess_rate_quantity,excess_rate_unit,excess_distributor_price,excess_floor_price",
                "function_fees", "function_cycle,function_distributor_price,function_floor_price",
                "card_prices",
                    "card_type_id,card_type_name,is_enabled,distributor_price,floor_price");
        for (var copy : copies.entrySet())
          db.update(
              "INSERT INTO agent_product_"
                  + copy.getKey()
                  + " (agent_product_id,"
                  + copy.getValue()
                  + ") SELECT :id,"
                  + copy.getValue()
                  + " FROM base_product_"
                  + copy.getKey()
                  + " WHERE base_product_id=:bp",
              Map.of("id", id, "bp", bp));
        added.add(id);
      }
    }
    return Map.of("added", added, "skipped", skipped);
  }
}
