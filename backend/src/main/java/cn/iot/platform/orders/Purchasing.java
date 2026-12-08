package cn.iot.platform.orders;

import cn.iot.platform.billing.PaymentConfirmation;
import cn.iot.platform.common.*;
import cn.iot.platform.identity.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Purchasing {
  private final Db db;
  private final ClientPolicy policy;
  private final Audit audit;
  private final ObjectMapper json;
  private static final Set<String> CART_FIELDS =
      Set.of(
          "agent_product_id",
          "quantity",
          "period_count",
          "card_material",
          "card_size",
          "remark",
          "sharing_type",
          "agent_pool_id");
  private static final Map<String, List<String>> MATERIALS =
      Map.of(
          "普通插拔卡", List.of("标准卡", "二切卡", "三切卡"),
          "工业级插拔卡", List.of("标准卡", "二切卡", "三切卡"),
          "普通贴片卡", List.of("5mm*6mm", "2mm*2mm"),
          "工业级贴片卡", List.of("5mm*6mm", "2mm*2mm"),
          "车规级贴片卡", List.of("5mm*6mm", "2mm*2mm"));
  private static final String ORDER_COLUMNS =
      "id,order_no,agent_id,status,return_reason,returned_at,delivery_method,express_company,tracking_no,auto_deduct,total_quantity,total_amount,payment_status,payment_note,payment_request_note,payment_requested_at,payment_confirmed_by,payment_confirmed_at,reserved_amount,settlement_status,settled_amount,settled_at,postpaid_card_reserved,projects,project_no,project_status,delivery_address_id,receiver_name,receiver_phone,delivery_address,logistics_remarks,remarks,created_at,updated_at";

  public Purchasing(Db db, ClientPolicy policy, Audit audit, ObjectMapper json) {
    this.db = db;
    this.policy = policy;
    this.audit = audit;
    this.json = json;
  }

  private static BigDecimal amount(Map<String, Object> row, String key) {
    return row.get(key) == null ? BigDecimal.ZERO : new BigDecimal(row.get(key).toString());
  }

  private static boolean enabled(Object value) {
    return Boolean.TRUE.equals(value) || value instanceof Number n && n.intValue() == 1;
  }

  private Map<String, Object> lockClient(Actor actor) {
    actor.requireClient();
    return db.one(
        "SELECT id,agent_level,postpaid_permission,manager_id,overage_exempt FROM agents WHERE id=:id AND status=1 AND"
            + " deleted_at IS NULL FOR UPDATE",
        Map.of("id", actor.id()));
  }

  private Map<String, Object> product(Actor actor, long id) {
    actor.requireClient();
    return db.one(
        "SELECT"
            + " ap.id,ap.base_product_id,ap.price,ap.status,b.name,b.carrier_type,b.traffic_property,b.billing_mode,b.billing_rule,b.user_business_type,b.service_cycle,b.package_capacity,b.capacity_unit,b.sharing_type,b.is_has_voice_function"
            + " FROM agent_products ap JOIN base_products b ON b.id=ap.base_product_id WHERE"
            + " ap.id=:id AND ap.agent_id=:agent AND ap.status='有效' AND b.status='有效' FOR SHARE",
        Map.of("id", id, "agent", actor.id()));
  }

  @SuppressWarnings("unchecked")
  public Map<String, Object> products(Actor actor, int page, int size, String keyword) {
    policy.account(actor);
    var args = new HashMap<String, Object>();
    args.put("agent", actor.id());
    String filter = "";
    if (keyword != null && !keyword.isBlank()) {
      if (keyword.length() > 100) throw Api.bad("搜索内容过长");
      filter = " AND b.name LIKE :keyword";
      args.put("keyword", "%" + keyword.trim() + "%");
    }
    var result = db.paginate(
        "FROM agent_products ap JOIN base_products b ON b.id=ap.base_product_id WHERE"
            + " ap.agent_id=:agent AND ap.status='有效' AND b.status='有效'"
            + filter,
        "ap.id,ap.base_product_id,ap.price,ap.status,b.name,b.carrier_type,b.billing_mode,b.billing_rule,b.user_business_type,b.service_cycle,b.package_capacity,b.capacity_unit,b.sharing_type",
        "ap.id DESC",
        args,
        page,
        size);
    var items = (List<Map<String, Object>>) result.get("items");
    for (var item : items) item.putAll(pricing(item, PricingView.LIST));
    return result;
  }

  private static final String ELIGIBLE_POOLS =
      " FROM agent_traffic_pools WHERE agent_id=:agent AND base_product_id=:product AND status='正常'";

  public Map<String, Object> productDetail(Actor actor, long id) {
    policy.account(actor);
    var result = new HashMap<>(product(actor, id));
    result.putAll(pricing(result, PricingView.DETAIL));
    result.put(
        "pools",
        db.rows(
            "SELECT id,pool_name AS name" + ELIGIBLE_POOLS + " ORDER BY pool_name,id",
            Map.of("agent", actor.id(), "product", result.get("base_product_id"))));
    result.put("materials", MATERIALS);
    return result;
  }

  @Transactional
  public Map<String,Object> createProductPool(Actor actor,long id,Map<String,Object> body) {
    var account=lockClient(actor);
    Values.only(body,Set.of("name"));
    var product=product(actor,id);
    var pool=createPool(actor.id(),Values.id(product,"base_product_id"),account,product,
        Values.text(body,"name",50,true));
    audit.record(actor,"purchase_customer_pool_create","agent_traffic_pools",Values.id(pool,"id"));
    return pool;
  }

  // The caller holds the customer row lock for both customer and admin creation.
  Map<String,Object> createPool(long agent,long baseProduct,Map<String,Object> customer,
      Map<String,Object> product,String name) {
    if (!db.rows("SELECT id FROM agent_traffic_pools WHERE agent_id=:agent AND pool_name=:name FOR UPDATE",
        Map.of("agent",agent,"name",name)).isEmpty())
      throw Api.conflict("该客户已存在同名流量池，请更换名称或选择已有流量池");
    String code=product.get("name").toString();
    String packageCode=code.substring(0,code.offsetByCodePoints(0,Math.min(32,code.codePointCount(0,code.length()))));
    long pool=db.insert("agent_traffic_pools",Map.of(
        "agent_id",agent,"base_product_id",baseProduct,"pool_name",name,"package_code",packageCode,
        "package_capacity",amount(product,"package_capacity"),
        "capacity_unit",Objects.toString(product.get("capacity_unit"),"MB"),
        "overage_exempt",enabled(customer.get("overage_exempt"))?1:0,"status","正常"));
    return Map.of("id",pool,"name",name,"base_product_id",baseProduct);
  }

  private enum PricingView { CHECKOUT, DETAIL, LIST }

  // Preserve the original Agent -> Base favorable price -> Base tier fallback order.
  // A tier price is the complete tier price; cart unit_price snapshots that value.
  private Map<String, Object> pricing(Map<String, Object> product) {
    return pricing(product, PricingView.CHECKOUT);
  }

  private Map<String, Object> pricing(Map<String, Object> product, PricingView view) {
    long ap = Values.id(product, "id"), bp = Values.id(product, "base_product_id");
    var args = Map.of("ap", ap, "bp", bp);
    var own =
        db.rows(
            "SELECT cycles,distributor_price FROM agent_product_favorable_prices WHERE"
                + " agent_product_id=:ap ORDER BY cycles,id",
            args);
    var base =
        db.rows(
            "SELECT cycles,distributor_price FROM base_product_favorable_prices WHERE"
                + " base_product_id=:bp ORDER BY id",
            args);
    var tiers =
        db.rows(
            "SELECT period_count,price,function_fee,card_price,overspeed_fee,overspeed_unit FROM"
                + " base_product_tiers WHERE base_product_id=:bp ORDER BY period_count,id",
            args);
    if (own.isEmpty() && base.isEmpty() && tiers.isEmpty()) {
      if (view == PricingView.LIST) return Map.of();
      throw Api.conflict("套餐尚未配置价格，请联系管理员");
    }
    var cards =
        view == PricingView.LIST ? List.of() : db.rows(
            own.isEmpty()
                ? "SELECT card_type_name,is_enabled,distributor_price FROM base_product_card_prices"
                    + " WHERE base_product_id=:bp ORDER BY card_type_id,id"
                : "SELECT card_type_name,is_enabled,distributor_price FROM"
                    + " agent_product_card_prices WHERE agent_product_id=:ap ORDER BY"
                    + " card_type_id,id",
            args);
    BigDecimal price, function = BigDecimal.ZERO;
    long cycles;
    if (!own.isEmpty()) {
      var first = own.getFirst();
      cycles = Values.id(first, "cycles");
      price = amount(first, "distributor_price").multiply(BigDecimal.valueOf(cycles));
      var fee =
          db.rows(
              "SELECT function_distributor_price FROM agent_product_function_fees WHERE"
                  + " agent_product_id=:ap",
              args);
      if (!fee.isEmpty()) function = amount(fee.getFirst(), "function_distributor_price");
    } else {
      if (!base.isEmpty()) {
        var first = base.getFirst();
        cycles = Values.id(first, "cycles");
        price = amount(first, "distributor_price").multiply(BigDecimal.valueOf(cycles));
      } else {
        var first = tiers.getFirst();
        cycles = Values.id(first, "period_count");
        price = amount(first, "price").multiply(BigDecimal.valueOf(cycles));
      }
      if (!tiers.isEmpty()) function = amount(tiers.getFirst(), "function_fee");
      var fee =
          db.rows(
              "SELECT function_distributor_price FROM base_product_function_fees WHERE"
                  + " base_product_id=:bp",
              args);
      if (!fee.isEmpty() && fee.getFirst().get("function_distributor_price") != null)
        function = amount(fee.getFirst(), "function_distributor_price");
    }
    var result = new HashMap<String, Object>();
    result.put("unit_price", Values.money(price, "套餐价格", true));
    result.put("function_fee", Values.money(function, "功能费", true));
    result.put("tier_period_count", cycles);
    if (view != PricingView.LIST) result.put("card_prices", cards);
    if (view == PricingView.LIST) {
      boolean favorable = !own.isEmpty() || !base.isEmpty();
      var priceRows = !own.isEmpty() ? own : !base.isEmpty() ? base : tiers;
      String periodColumn = favorable ? "cycles" : "period_count";
      String priceColumn = favorable ? "distributor_price" : "price";
      result.put("price_tiers", priceRows.stream().map(row -> {
        long periods = Values.id(row, periodColumn);
        return Map.of("period_count", periods, "price",
            Values.money(amount(row, priceColumn).multiply(BigDecimal.valueOf(periods)), "套餐价格", true));
      }).toList());
    }
    if (view != PricingView.CHECKOUT) {
      var overage =
          db.rows(
              "SELECT excess_distributor_price AS overspeed_fee,"
                  + " CONCAT(NULLIF(excess_rate_quantity,0),"
                  + " COALESCE(NULLIF(excess_rate_unit,''),'MB')) AS overspeed_unit FROM "
                  + (own.isEmpty()
                      ? "base_product_excess_pricings WHERE base_product_id=:bp"
                      : "agent_product_excess_pricings WHERE agent_product_id=:ap"),
              args);
      if (!overage.isEmpty() && overage.getFirst().get("overspeed_fee") != null) {
        result.putAll(overage.getFirst());
      } else if (own.isEmpty() && !tiers.isEmpty()) {
        result.put("overspeed_fee", tiers.getFirst().get("overspeed_fee"));
        result.put("overspeed_unit", tiers.getFirst().get("overspeed_unit"));
      }
    }
    return result;
  }

  private void material(String material, String size) {
    if (!MATERIALS.getOrDefault(material, List.of()).contains(size))
      throw Api.bad("卡片材质与尺寸不匹配，请重新选择");
  }

  private void pool(Actor actor, Map<String, Object> product, Object pool, String sharing) {
    if (sharing != null && !Set.of("shared", "non_shared").contains(sharing))
      throw Api.bad("共享类型不正确");
    if ("shared".equals(sharing) && pool == null) throw Api.bad("共享卡必须选择客户流量池");
    if (pool != null
        && db.count(
                "SELECT COUNT(*)" + ELIGIBLE_POOLS + " AND id=:id",
                Map.of(
                    "id",
                    Values.integer(pool, "agent_pool_id", 1, Long.MAX_VALUE),
                    "agent",
                    actor.id(),
                    "product",
                    product.get("base_product_id")))
            != 1) throw Api.bad("流量池不可用或不属于当前客户与套餐");
    if ("shared".equals(product.get("sharing_type")) && !"shared".equals(sharing))
      throw Api.bad("共享套餐必须选择共享类型与客户流量池");
  }

  Map<String, Object> adminLine(Actor admin, long agent, Map<String, Object> body) {
    admin.require("orders", "operate");
    Values.only(body, CART_FIELDS);
    var client = new Actor(agent, "client", "", "", "", Map.of());
    var account = lockClient(client);
    var product =
        product(client, Values.integer(body.get("agent_product_id"), "客户套餐", 1, Long.MAX_VALUE));
    var cart = new HashMap<String, Object>(body);
    cart.put("id", 0L);
    cart.put("quantity", Values.integer(body.get("quantity"), "数量", 1, 999999));
    cart.put("period_count", Values.integer(body.getOrDefault("period_count", 1), "周期数", 1, 999));
    cart.put("unit_price", pricing(product).get("unit_price"));
    var line = priceCart(client, account, List.of(cart)).lines().getFirst();
    line.remove("cart_id");
    line.put("remarks", Values.text(body, "remark", 500, false));
    return line;
  }

  Map<String, Object> adminProductOptions(Actor admin, long agent) {
    admin.require("orders", "view");
    var result = new HashMap<String, Object>();
    result.put(
        "products",
        db.rows(
            "SELECT ap.id,ap.base_product_id,b.name,b.billing_mode,b.sharing_type FROM"
                + " agent_products ap JOIN base_products b ON b.id=ap.base_product_id WHERE"
                + " ap.agent_id=:agent AND ap.status='有效' AND b.status='有效' ORDER BY b.name,ap.id",
            Map.of("agent", agent)));
    result.put("materials", MATERIALS);
    result.put(
        "pools",
        db.rows(
            "SELECT id,pool_name AS name,base_product_id FROM agent_traffic_pools WHERE"
                + " agent_id=:agent AND status='正常' ORDER BY pool_name,id",
            Map.of("agent", agent)));
    return result;
  }

  @Transactional
  public Map<String, Object> addCart(Actor actor, Map<String, Object> body) {
    lockClient(actor);
    Values.only(body, CART_FIELDS);
    long ap = Values.integer(body.get("agent_product_id"), "agent_product_id", 1, Long.MAX_VALUE);
    var product = product(actor, ap);
    var pricing = pricing(product);
    String material = Values.text(body, "card_material", 50, false),
        size = Values.text(body, "card_size", 50, false);
    if (material == null) material = "普通插拔卡";
    if (size == null) size = "标准卡";
    material(material, size);
    String sharing = Values.text(body, "sharing_type", 20, false);
    if (sharing == null) sharing = Objects.toString(product.get("sharing_type"), "non_shared");
    pool(actor, product, body.get("agent_pool_id"), sharing);
    var item = new HashMap<String, Object>();
    item.put("agent_id", actor.id());
    item.put("agent_product_id", ap);
    item.put("base_product_id", product.get("base_product_id"));
    item.put("quantity", Values.integer(body.getOrDefault("quantity", 1), "quantity", 1, 999999));
    item.put(
        "period_count",
        Values.integer(body.getOrDefault("period_count", 1), "period_count", 1, 999));
    item.put("card_material", material);
    item.put("card_size", size);
    item.put("remark", Values.text(body, "remark", 200, false));
    item.put("unit_price", pricing.get("unit_price"));
    item.put("sharing_type", sharing);
    item.put("agent_pool_id", body.get("agent_pool_id"));
    long id = db.insert("shopping_cart_items", item);
    audit.record(actor, "cart_add", "shopping_cart_items", id);
    return cartItem(actor, id);
  }

  private Map<String, Object> cartItem(Actor actor, long id) {
    var item =
        new HashMap<>(
            db.one(
                "SELECT"
                    + " id,agent_product_id,base_product_id,quantity,period_count,card_material,card_size,remark,unit_price,sharing_type,agent_pool_id,created_at"
                    + " FROM shopping_cart_items WHERE id=:id AND agent_id=:agent",
                Map.of("id", id, "agent", actor.id())));
    var product = product(actor, Values.id(item, "agent_product_id"));
    var prices = pricing(product);
    item.put("current_pricing", prices);
    item.put("product_name", product.get("name"));
    item.put("billing_mode", product.get("billing_mode"));
    return item;
  }

  public List<Map<String, Object>> cart(Actor actor) {
    policy.account(actor);
    return db.rows(
        "SELECT"
            + " c.id,c.agent_product_id,c.base_product_id,c.quantity,c.period_count,c.card_material,c.card_size,c.remark,c.unit_price,c.sharing_type,c.agent_pool_id,c.created_at,b.name"
            + " product_name,b.billing_mode,ap.status product_status,p.pool_name FROM shopping_cart_items c"
            + " JOIN agent_products ap ON ap.id=c.agent_product_id JOIN base_products b ON"
            + " b.id=c.base_product_id LEFT JOIN agent_traffic_pools p ON p.id=c.agent_pool_id"
            + " AND p.agent_id=c.agent_id AND p.base_product_id=c.base_product_id"
            + " WHERE c.agent_id=:agent ORDER BY c.id DESC",
        Map.of("agent", actor.id()));
  }

  @Transactional
  public Map<String, Object> updateCart(Actor actor, long id, Map<String, Object> body) {
    lockClient(actor);
    Values.only(body, Set.of("quantity", "period_count"));
    if (body.isEmpty()) throw Api.bad("请填写采购卡数或周期数");
    var row =
        db.one(
            "SELECT quantity,period_count FROM shopping_cart_items WHERE id=:id AND agent_id=:agent"
                + " FOR UPDATE",
            Map.of("id", id, "agent", actor.id()));
    db.update(
        "UPDATE shopping_cart_items SET quantity=:quantity,period_count=:period,updated_at=NOW(6)"
            + " WHERE id=:id",
        Map.of(
            "id",
            id,
            "quantity",
            Values.integer(
                body.getOrDefault("quantity", row.get("quantity")), "quantity", 1, 999999),
            "period",
            Values.integer(
                body.getOrDefault("period_count", row.get("period_count")),
                "period_count",
                1,
                999)));
    return cartItem(actor, id);
  }

  @Transactional
  public void removeCart(Actor actor, long id) {
    lockClient(actor);
    if (db.update(
            "DELETE FROM shopping_cart_items WHERE id=:id AND agent_id=:agent",
            Map.of("id", id, "agent", actor.id()))
        != 1) throw Api.missing();
  }

  public List<Map<String, Object>> addresses(Actor actor) {
    policy.account(actor);
    return db.rows(
        "SELECT"
            + " id,receiver_name,phone,region,province_code,city_code,district_code,zipcode,detail_address,is_default,created_at,updated_at"
            + " FROM agent_addresses WHERE agent_id=:agent ORDER BY is_default DESC,id DESC",
        Map.of("agent", actor.id()));
  }

  @Transactional
  public Map<String, Object> saveAddress(Actor actor, Long id, Map<String, Object> body) {
    lockClient(actor);
    Values.only(
        body,
        Set.of("receiver_name", "phone", "region", "province_code", "city_code", "district_code", "zipcode", "detail_address", "is_default"));
    Map<String,Object> previous = id == null ? null : db.one(
          "SELECT id,customer_contact_id FROM agent_addresses WHERE id=:id AND agent_id=:agent FOR UPDATE",
          Map.of("id", id, "agent", actor.id()));
    var values = new HashMap<String, Object>();
    values.put("receiver_name", Values.text(body, "receiver_name", 100, true));
    values.put("phone", Values.text(body, "phone", 20, true));
    String parent=null;
    var names=new ArrayList<String>();
    for (String codeKey : List.of("province_code","city_code","district_code")) {
      String code=Values.text(body,codeKey,20,false);
      if(code==null || code.isBlank()) throw Api.bad("请选择完整的省市区");
      var node=db.one("SELECT code,parent_code,name,level FROM administrative_regions WHERE code=:code",Map.of("code",code));
      if(!Objects.equals(node.get("parent_code"),parent) || Values.id(node,"level")!=names.size()+1)
        throw Api.bad("省市区关联不正确，请重新选择");
      values.put(codeKey,code); names.add(node.get("name").toString()); parent=code;
    }
    values.put("region", String.join(" ",names));
    values.put("zipcode", Values.text(body, "zipcode", 20, false));
    values.put("detail_address", Values.text(body, "detail_address", 500, true));
    long def = Values.integer(body.getOrDefault("is_default", 0), "is_default", 0, 1);
    values.put("is_default", def);
    values.put("agent_id", actor.id());
    if (def == 1)
      db.update(
          "UPDATE agent_addresses SET is_default=0,updated_at=NOW(6) WHERE agent_id=:agent",
          Map.of("agent", actor.id()));
    if (Objects.toString(values.get("receiver_name"),"").matches("(?s).*[\\r\\n].*")) throw Api.bad("联系人姓名必须为单行文本");
    Object contact = previous == null ? null : previous.get("customer_contact_id");
    var contactValues=new HashMap<String,Object>();
    contactValues.put("customer_id",actor.id()); contactValues.put("name",values.get("receiver_name"));
    contactValues.put("phone",values.get("phone")); contactValues.put("address",values.get("detail_address"));
    for(String field:List.of("province_code","city_code","district_code"))contactValues.put(field,values.get(field));
    if(contact==null) {
      if(db.count("SELECT COUNT(*) FROM customer_contacts WHERE customer_id=:id",Map.of("id",actor.id()))>=100)
        throw Api.bad("客户联系人已达100人上限");
      contactValues.put("is_default",0);
      contact=db.insert("customer_contacts",contactValues);
    } else {
      contactValues.put("id",contact);
      if(db.update("UPDATE customer_contacts SET name=:name,phone=:phone,address=:address,province_code=:province_code,city_code=:city_code,district_code=:district_code,updated_at=NOW(6) WHERE id=:id AND customer_id=:customer_id",contactValues)!=1)
        throw Api.conflict("收货地址关联的联系人已变化，请刷新后重试");
    }
    values.put("customer_contact_id",contact);
    if (id == null) id = db.insert("agent_addresses", values);
    else {
      values.put("id", id);
      db.update(
          "UPDATE agent_addresses SET"
              + " receiver_name=:receiver_name,phone=:phone,region=:region,province_code=:province_code,city_code=:city_code,district_code=:district_code,customer_contact_id=:customer_contact_id,zipcode=:zipcode,detail_address=:detail_address,is_default=:is_default,updated_at=NOW(6)"
              + " WHERE id=:id",
          values);
    }
    return Map.of("id", id);
  }

  @Transactional
  public void deleteAddress(Actor actor, long id) {
    lockClient(actor);
    if (db.count(
            "SELECT COUNT(*) FROM purchase_orders WHERE agent_id=:agent AND"
                + " delivery_address_id=:id",
            Map.of("agent", actor.id(), "id", id))
        > 0) throw Api.conflict("该收货地址已被订单引用，无法删除");
    if (db.update(
            "DELETE FROM agent_addresses WHERE id=:id AND agent_id=:agent",
            Map.of("id", id, "agent", actor.id()))
        != 1) throw Api.missing();
  }

  private String write(Object value) {
    try {
      return json.writeValueAsString(value);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private List<Map<String, Object>> projects(Map<String, Object> order) {
    if (order.get("projects") == null) return new ArrayList<>();
    try {
      return json.readValue(
          order.get("projects").toString(), new TypeReference<List<Map<String, Object>>>() {});
    } catch (Exception e) {
      throw Api.conflict("订单项目数据异常，请先核对后再操作");
    }
  }

  private String fingerprint(Map<String, Object> request) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(write(new TreeMap<>(request)).getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @Transactional
  public Map<String, Object> checkout(Actor actor, Map<String, Object> body) {
    var client = lockClient(actor);
    policy.requireFinance(actor);
    Values.only(
        body,
        Set.of(
            "delivery_address_id",
            "remark",
            "delivery_method",
            "auto_deduct",
            "idempotency_key",
            "payment_status",
            "payment_note"));
    String key = Values.text(body, "idempotency_key", 64, true);
    if (!key.matches("[a-zA-Z0-9_-]{16,64}")) throw Api.bad("结算请求编号需为16至64位字母、数字、下划线或短横线");
    String delivery = Values.text(body, "delivery_method", 100, false);
    if (delivery == null) delivery = "商家邮寄";
    if (!Set.of("商家邮寄", "自提").contains(delivery)) throw Api.bad("配送方式不正确");
    String remark = Values.text(body, "remark", 500, false);
    Long address =
        body.get("delivery_address_id") == null
            ? null
            : Values.integer(
                body.get("delivery_address_id"), "delivery_address_id", 1, Long.MAX_VALUE);
    var payment = PaymentConfirmation.parse(body);
    if (!"unpaid".equals(payment.status())) throw Api.denied();
    long auto = 0;
    var request = new TreeMap<String, Object>();
    request.put("delivery_method", delivery);
    request.put("delivery_address_id", address);
    request.put("remark", remark);
    request.put("auto_deduct", auto);
    request.put("payment_status", payment.status());
    request.put("payment_note", payment.note());
    String hash = fingerprint(request);
    var existing =
        db.rows(
            "SELECT "
                + ORDER_COLUMNS
                + ",checkout_request_hash FROM purchase_orders WHERE agent_id=:agent AND"
                + " idempotency_key=:key",
            Map.of("agent", actor.id(), "key", key));
    if (!existing.isEmpty()) {
      var previous = new HashMap<>(existing.getFirst());
      if (previous.get("checkout_request_hash") != null
          && !hash.equals(previous.get("checkout_request_hash")))
        throw Api.conflict("该请求编号已用于另一份结算内容");
      previous.remove("checkout_request_hash");
      previous.put("idempotent", true);
      return previous;
    }
    if (address != null)
      db.one(
          "SELECT id FROM agent_addresses WHERE id=:id AND agent_id=:agent",
          Map.of("id", address, "agent", actor.id()));
    if ("商家邮寄".equals(delivery) && address == null) throw Api.bad("商家邮寄需要选择本客户收货地址");
    var cart =
        db.rows(
            "SELECT * FROM shopping_cart_items WHERE agent_id=:agent ORDER BY id FOR UPDATE",
            Map.of("agent", actor.id()));
    if (cart.isEmpty()) throw Api.bad("购物车为空");
    var quote = priceCart(actor, client, cart);
    var lines = quote.lines();
    var total = quote.total();
    long quantity = quote.quantity();
    boolean postpaid = quote.postpaid();
    var groups = new ArrayList<Map<String, Object>>();
    var order = new HashMap<String, Object>();
    String orderNo = db.nextBusinessNumber("XS");
    order.put("order_no", orderNo);
    order.put("agent_id", actor.id());
    order.put("sales_person_id", client.get("manager_id"));
    order.put("status", "待审核");
    order.put("delivery_method", delivery);
    order.put("auto_deduct", auto);
    order.put("total_quantity", quantity);
    order.put("total_amount", total);
    order.put("delivery_address_id", address);
    order.put("remarks", remark);
    order.put("idempotency_key", key);
    order.put("checkout_request_hash", hash);
    order.put("reserved_amount", BigDecimal.ZERO);
    order.put("settlement_status", "manual");
    long orderId = db.insert("purchase_orders", order);
    for (int i = 0; i < lines.size(); i++) {
      var line = lines.get(i);
      line.remove("cart_id");
      line.put("order_id", orderId);
      db.insert("order_items", line);
      String number = db.nextBusinessNumber("XM");
      var sub = new HashMap<String, Object>();
      sub.put("sub_no", db.nextBusinessNumber("ZX"));
      sub.put("source", "original");
      sub.put("project_status", "待审核");
      sub.put("project_config", null);
      sub.put("quantity", line.get("quantity"));
      sub.put("allocated_count", 0);
      sub.put("product_name", line.get("product_name"));
      sub.put("unit_price", line.get("unit_price"));
      sub.put("sharing_type", line.get("sharing_type"));
      sub.put("agent_pool_id", line.get("agent_pool_id"));
      sub.put("created_at", LocalDateTime.now().toString());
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
      group.put("project_no", number);
      group.put("order_item_index", i);
      group.put("sub_projects", List.of(sub));
      groups.add(group);
    }
    db.update(
        "UPDATE purchase_orders SET projects=:projects WHERE id=:id",
        Map.of("projects", write(groups), "id", orderId));
    db.update("DELETE FROM shopping_cart_items WHERE agent_id=:agent", Map.of("agent", actor.id()));
    audit.record(actor, "checkout", "purchase_orders", orderId);
    var result = new HashMap<>(detail(actor, orderId));
    result.put("idempotent", false);
    return result;
  }

  @Transactional
  public Map<String, Object> confirmPayment(Actor actor, long id, Map<String, Object> body) {
    throw Api.conflict("请通过订单付款记录提交并确认分笔付款");
  }

  public Object paymentHistory(Actor actor, long id) {
    if (!actor.admin()) policy.requireFinance(actor);
    detail(actor, id); // Ownership and view permission are mandatory for history, too.
    return db.rows(
        "SELECT id,amount,CASE status WHEN 'confirmed' THEN 'paid' WHEN 'pending' THEN 'pending_confirm' ELSE 'rejected' END payment_status, note payment_note, submitted_by_name actor_name, submitted_by_type actor_type, created_at FROM purchase_payment_installments WHERE order_id=:id ORDER BY id DESC",
        Map.of("id", id));
  }

  private record Quote(
      List<Map<String, Object>> lines, BigDecimal total, long quantity, boolean postpaid) {}

  private Quote priceCart(Actor actor, Map<String, Object> client, List<Map<String, Object>> cart) {
    var lines = new ArrayList<Map<String, Object>>();
    var modes = new HashSet<String>();
    BigDecimal total = BigDecimal.ZERO;
    long quantity = 0;
    for (var c : cart) {
      var product = product(actor, Values.id(c, "agent_product_id"));
      var prices = pricing(product);
      material(
          Objects.toString(c.get("card_material"), ""), Objects.toString(c.get("card_size"), ""));
      pool(actor, product, c.get("agent_pool_id"), Objects.toString(c.get("sharing_type"), null));
      boolean postpaid = "after_pay".equals(product.get("billing_mode"));
      modes.add(Objects.toString(product.get("billing_mode"), ""));
      if (postpaid && !enabled(client.get("postpaid_permission"))) throw Api.denied();
      if (postpaid
          && (Values.id(c, "period_count") != 1
              || !"自然月".equals(product.get("user_business_type"))))
        throw Api.bad("后付费套餐必须为自然月且采购周期数为1");
      long period = postpaid ? 0 : Values.integer(c.get("period_count"), "period_count", 1, 999),
          qty = Values.integer(c.get("quantity"), "quantity", 1, 999999);
      quantity = Math.addExact(quantity, qty);
      if (quantity > 999999) throw Api.bad("每单采购卡数合计最多999999张");
      BigDecimal unit = Values.money(c.get("unit_price"), "套餐价格", true), card = BigDecimal.ZERO;
      @SuppressWarnings("unchecked")
      var cardPrices = (List<Map<String, Object>>) prices.get("card_prices");
      for (var cp : cardPrices)
        if (Objects.equals(cp.get("card_type_name"), c.get("card_material"))) {
          if (!enabled(cp.get("is_enabled"))) throw Api.conflict("所选卡片材质已停用");
          card = amount(cp, "distributor_price");
          break;
        }
      BigDecimal function = amount(prices, "function_fee"),
          packageFee = unit.multiply(BigDecimal.valueOf(period)).multiply(BigDecimal.valueOf(qty));
      BigDecimal cardFee = card.multiply(BigDecimal.valueOf(qty)),
          functionTotal = function.multiply(BigDecimal.valueOf(period));
      BigDecimal subtotal = Values.money(packageFee.add(cardFee).add(functionTotal), "明细金额", true);
      total = Values.money(total.add(subtotal), "订单金额", true);
      var line = new HashMap<String, Object>();
      for (String field :
          List.of(
              "base_product_id",
              "carrier_type",
              "user_business_type",
              "billing_mode",
              "billing_rule")) line.put(field, product.get(field));
      line.put("agent_product_id", c.get("agent_product_id"));
      line.put("product_name", product.get("name"));
      line.put("service_cycle", Objects.toString(product.get("service_cycle"), ""));
      line.put("capacity", product.get("package_capacity"));
      line.put("card_type_desc", c.get("card_material") + " " + c.get("card_size"));
      line.put("period_count", period);
      line.put("quantity", qty);
      line.put("unit_price", unit);
      line.put("card_price", card);
      line.put("function_fee", function);
      line.put("package_fee", packageFee);
      line.put("card_fee", cardFee);
      line.put("function_fee_total", functionTotal);
      line.put("subtotal", subtotal);
      line.put("sharing_type", c.get("sharing_type"));
      line.put("agent_pool_id", c.get("agent_pool_id"));
      line.put("cart_id", c.get("id"));
      lines.add(line);
    }
    if (modes.size() != 1) throw Api.bad("预付费与后付费套餐不能在同一订单中购买");
    boolean postpaid = modes.contains("after_pay");
    return new Quote(lines, total, quantity, postpaid);
  }

  @Transactional
  public Map<String, Object> quote(Actor actor) {
    var client = lockClient(actor);
    policy.requireFinance(actor);
    var cart =
        db.rows(
            "SELECT * FROM shopping_cart_items WHERE agent_id=:agent ORDER BY id FOR UPDATE",
            Map.of("agent", actor.id()));
    if (cart.isEmpty())
      return Map.of(
          "items",
          List.of(),
          "total_amount",
          BigDecimal.ZERO,
          "total_quantity",
          0,
          "postpaid",
          false);
    var quote = priceCart(actor, client, cart);
    return Map.of(
        "items",
        quote.lines(),
        "total_amount",
        quote.total(),
        "total_quantity",
        quote.quantity(),
        "postpaid",
        quote.postpaid());
  }

  public Map<String, Object> detail(Actor actor, long id) {
    if (actor.admin()) actor.require("orders", "view");
    else policy.account(actor);
    var args = new HashMap<String, Object>();
    args.put("id", id);
    args.put("agent", actor.id());
    var result =
        new HashMap<>(
            db.one(
                "SELECT "
                    + ORDER_COLUMNS
                    + " FROM purchase_orders WHERE id=:id"
                    + (actor.admin() ? "" : " AND agent_id=:agent"),
                args));
    var payments = new PurchasePayments(db, audit, policy);
    result.put("confirmed_amount", payments.confirmed(id));
    result.put("pending_payment", payments.pending(id));
    result.put(
        "items",
        db.rows(
            "SELECT"
                + " id,agent_product_id,base_product_id,product_name,carrier_type,user_business_type,billing_mode,billing_rule,service_cycle,capacity,card_type_desc,period_count,quantity,unit_price,card_price,function_fee,package_fee,card_fee,function_fee_total,subtotal,sharing_type,agent_pool_id,remarks"
                + " FROM order_items WHERE order_id=:id ORDER BY id",
            args));
    return result;
  }

  @Transactional
  @SuppressWarnings("unchecked")
  public Map<String, Object> close(Actor actor, long id, String action, String reason) {
    return close(actor, id, action, reason, false);
  }

  @Transactional
  public Map<String, Object> close(Actor actor, long id, String action, String reason, boolean refundConfirmed) {
    boolean admin = actor.admin();
    if (admin) actor.require("orders", "operate");
    else lockClient(actor);
    if (!Set.of("cancel", "return").contains(action) || !admin && !"cancel".equals(action))
      throw Api.denied();
    if ("return".equals(action) && (reason == null || reason.isBlank() || reason.length() > 500))
      throw Api.bad("退回原因需要1至500字");
    var order =
        db.one(
            "SELECT * FROM purchase_orders WHERE id=:id"
                + (admin ? "" : " AND agent_id=:agent")
                + " FOR UPDATE",
            Map.of("id", id, "agent", actor.id()));
    String target = "cancel".equals(action) ? "已取消" : "已退回";
    if (target.equals(order.get("status")))
      return Map.of(
          "id", id, "status", target, "released_amount", BigDecimal.ZERO, "idempotent", true);
    if (!Set.of("待审核", "处理中", "待划拨", "审核无效").contains(Objects.toString(order.get("status"), ""))
        || !admin && !"待审核".equals(order.get("status"))) throw Api.conflict("订单当前状态不允许此操作");
    var payments = new PurchasePayments(db, audit, policy);
    if (payments.pending(id)) throw Api.conflict("请先确认或驳回待确认付款");
    BigDecimal refund = payments.confirmed(id);
    if (refund.signum() > 0) {
      if (!refundConfirmed) throw Api.conflict("需线下退款 " + refund + " 元并确认后继续");
      db.insert("purchase_payment_refunds", Map.of("order_id", id, "amount", refund,
          "reason", "return".equals(action) ? "订单退回" : "订单取消", "actor_id", actor.id(), "actor_name", actor.name()));
      db.update("UPDATE purchase_orders SET payment_status='unpaid',settled_amount=0,settled_at=NULL WHERE id=:id", Map.of("id", id));
      db.update("UPDATE recharge_orders SET payment_status='unpaid',updated_at=NOW(6) WHERE purchase_order_id=:id", Map.of("id", id));
      db.update("UPDATE monthly_bills SET payment_status='待支付',pay_time=NULL,updated_at=NOW(6) WHERE purchase_order_id=:id AND bill_type='prepaid'", Map.of("id", id));
    }
    var groups = projects(order);
    for (var g : groups)
      for (var s : (List<Map<String, Object>>) g.getOrDefault("sub_projects", List.of())) {
        if (Set.of("已划拨", "已完成").contains(Objects.toString(s.get("project_status"), ""))
            || Values.integer(
                    s.getOrDefault("allocated_count", 0), "allocated_count", 0, Long.MAX_VALUE)
                > 0) throw Api.conflict("订单已有卡片交付，不能整单取消或退回");
        s.put("project_status", target);
      }
    if (db.count("SELECT COUNT(*) FROM allocation_records WHERE order_id=:id", Map.of("id", id))
        > 0) throw Api.conflict("订单存在划拨记录，不能整单关闭");
    BigDecimal reserved = BigDecimal.ZERO;
    var args = new HashMap<String, Object>();
    args.put("id", id);
    args.put("status", target);
    args.put("projects", write(groups));
    args.put("reason", reason);
    db.update(
        "UPDATE purchase_orders SET"
            + " status=:status,project_status=:status,projects=:projects,reserved_amount=0,settlement_status='released',version=version+1,updated_at=NOW(6)"
            + ("return".equals(action) ? ",return_reason=:reason,returned_at=NOW(6)" : "")
            + " WHERE id=:id",
        args);
    audit.record(actor, "order_" + action, "purchase_orders", id);
    return Map.of("id", id, "status", target, "released_amount", reserved, "idempotent", false);
  }

  @Transactional
  @SuppressWarnings("unchecked")
  public Map<String, Object> toCart(Actor actor, long id) {
    lockClient(actor);
    var order =
        db.one(
            "SELECT * FROM purchase_orders WHERE id=:id AND agent_id=:agent FOR UPDATE",
            Map.of("id", id, "agent", actor.id()));
    if (!"已退回".equals(order.get("status"))) throw Api.conflict("只有已退回订单可放回购物车");
    var added = new ArrayList<Long>();
    var skipped = new ArrayList<String>();
    for (var group : projects(order)) {
      var candidates =
          db.rows(
              "SELECT id FROM agent_products WHERE agent_id=:agent AND base_product_id=:bp AND"
                  + " status='有效'",
              Map.of("agent", actor.id(), "bp", group.get("base_product_id")));
      if (candidates.isEmpty()) {
        skipped.add(Objects.toString(group.get("product_name"), "未命名套餐"));
        continue;
      }
      String desc = Objects.toString(group.get("card_type_desc"), "普通插拔卡 标准卡");
      var parts = desc.trim().split("\\s+", 2);
      var body = new HashMap<String, Object>();
      body.put("agent_product_id", candidates.getFirst().get("id"));
      body.put("quantity", group.get("quantity"));
      body.put(
          "period_count",
          Math.max(
              1, Values.integer(group.getOrDefault("period_count", 1), "period_count", 0, 999)));
      body.put("card_material", parts[0]);
      body.put(
          "card_size",
          parts.length == 2 ? parts[1] : (parts[0].contains("贴片") ? "5mm*6mm" : "标准卡"));
      body.put("sharing_type", group.get("sharing_type"));
      body.put("agent_pool_id", group.get("agent_pool_id"));
      body.put("remark", "由退回订单 " + order.get("order_no") + " 放回");
      added.add(Values.id(addCart(actor, body), "id"));
    }
    audit.record(actor, "order_to_cart", "purchase_orders", id);
    return Map.of("order_no", order.get("order_no"), "added", added, "skipped", skipped);
  }
}
