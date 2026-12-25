package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.carrier.CarrierProducts;
import cn.iot.platform.identity.Actor;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Inbound {
  private final Db db;
  private final Audit audit;
  public Inbound(Db db, Audit audit) { this.db = db; this.audit = audit; }
  private void writer(Actor actor) {
    actor.require("sim-card-inventories", "view");
    actor.require("sim-card-inventories", "create");
  }
  public Object options(Actor actor) {
    writer(actor);
    return Api.ok(Map.of(
        "suppliers", db.rows("SELECT id,name FROM suppliers WHERE status=1 ORDER BY name,id", Map.of()),
        "accounts", db.rows("SELECT id,name,supplier_id,carrier_type FROM carrier_accounts WHERE status=1 ORDER BY name,id", Map.of()),
        "products", db.rows("SELECT p.id,p.name,p.carrier_account_id,p.billing_mode,p.service_cycle_type,p.service_cycle_value,COALESCE(b.traffic_attribute,'通用流量') flow_attribute,b.id binding_id,b.carrier_account_id binding_account_id FROM carrier_products p JOIN carrier_account_product_bindings b ON b.carrier_product_id=p.id AND b.status=1 AND (p.carrier_account_id IS NULL OR p.carrier_account_id=b.carrier_account_id) WHERE p.status=1 AND b.id IS NOT NULL ORDER BY p.name,p.id", Map.of()),
        "tiers", db.rows("SELECT t.id,t.binding_id,t.period_count,t.price,b.carrier_product_id binding_product_id,b.carrier_account_id FROM carrier_product_tiers t JOIN carrier_account_product_bindings b ON b.id=t.binding_id AND b.status=1 JOIN carrier_products p ON p.id=b.carrier_product_id AND p.status=1 WHERE p.carrier_account_id IS NULL OR p.carrier_account_id=b.carrier_account_id ORDER BY t.period_count,t.id",Map.of()),
        "materials", List.of("普通插拔卡","工业级插拔卡","普通贴片卡","工业级贴片卡","车规级贴片卡"),
        "material_sizes",MATERIALS));
  }
  private Map<String, Object> account(long supplier, long account) {
    return db.one("SELECT a.id,a.carrier_type FROM carrier_accounts a JOIN suppliers s ON s.id=a.supplier_id WHERE a.id=:account AND a.supplier_id=:supplier AND a.status=1 AND s.status=1 FOR SHARE", Map.of("account", account, "supplier", supplier));
  }
  @Transactional
  public Object product(Actor actor, Map<String, Object> body) {
    writer(actor);
    Values.only(body, Set.of("supplier_id", "carrier_account_id", "name", "billing_mode"));
    long supplier = Values.integer(body.get("supplier_id"), "供应商", 1, Long.MAX_VALUE);
    long account = Values.integer(body.get("carrier_account_id"), "运营商账户", 1, Long.MAX_VALUE);
    db.one("SELECT id FROM carrier_accounts WHERE id=:id FOR UPDATE",Map.of("id",account));
    account(supplier, account);
    String mode = Values.text(body, "billing_mode", 10, true);
    if (!Set.of("预付", "后付").contains(mode)) throw Api.bad("请选择计费模式");
    var result=CarrierProducts.createOwnedProduct(db,account,Map.of("name",Values.text(body,"name",200,true),"billing_mode",mode));
    db.insert("carrier_account_logs",Map.of("carrier_account_id",account,"operator",actor.name(),"action","create_account_product","detail","入库新增账户套餐"+result.get("id")));
    audit.record(actor,"inbound_product_create","carrier_products",Values.id(result,"id"));
    return Api.ok(result);
  }

  static List<Map<String, Object>> parse(String text) { return CardInput.parse(text); }
  private static final Map<String,List<String>> MATERIALS = Map.of(
      "普通插拔卡",List.of("标准卡","二切卡","三切卡"), "工业级插拔卡",List.of("标准卡","二切卡","三切卡"),
      "普通贴片卡",List.of("5mm*6mm","2mm*2mm"), "工业级贴片卡",List.of("5mm*6mm","2mm*2mm"), "车规级贴片卡",List.of("5mm*6mm","2mm*2mm"));
  private static boolean present(Object value) { return value != null && !value.toString().isBlank(); }
  private static int flag(Map<String,Object> body,String key) {
    Object v=body.get(key);
    if(v==null) return 0;
    if(v instanceof Boolean b) return b?1:0;
    return (int)Values.integer(v,key,0,1);
  }
  public Object excel(Actor actor, org.springframework.web.multipart.MultipartFile file) {
    writer(actor);
    if(file.isEmpty() || file.getSize()>2_000_000 || file.getOriginalFilename()==null || !file.getOriginalFilename().toLowerCase(Locale.ROOT).matches(".*\\.(xlsx|xls)")) throw Api.bad("请选择2MB以内的 .xlsx 或 .xls 文件");
    try(var input=file.getInputStream()) {
      String text=CardInput.excel(input);
      return Api.ok(Map.of("card_text",text,"total",parse(text).size()));
    } catch(java.io.IOException e) { throw Api.bad("读取文件失败，请重新上传"); }
  }
  @Transactional
  public Object create(Actor actor, Map<String, Object> body) {
    writer(actor);
    Values.only(body, Set.of("supplier_id", "carrier_account_id", "carrier_product_id", "carrier_product_tier_id", "card_material", "card_size", "cycle_quantity", "apn_params", "other_services", "overspeed_stop", "silence_period", "test_enabled", "test_days", "test_traffic", "total_card_price", "validate_only", "open_card_date", "card_price", "remarks", "card_text"));
    var rows = parse(Values.text(body, "card_text", 100000, true));
    long supplier = Values.integer(body.get("supplier_id"), "供应商", 1, Long.MAX_VALUE);
    long account = Values.integer(body.get("carrier_account_id"), "运营商账户", 1, Long.MAX_VALUE);
    long product = Values.integer(body.get("carrier_product_id"), "运营商套餐", 1, Long.MAX_VALUE);
    var ca = account(supplier, account);
    var cp = db.one("SELECT p.id,p.billing_mode,p.service_cycle_type,p.service_cycle_value,COALESCE(b.traffic_attribute,'通用流量') flow_attribute FROM carrier_products p LEFT JOIN carrier_account_product_bindings b ON b.carrier_product_id=p.id AND b.carrier_account_id=:account AND b.status=1 WHERE p.id=:id AND p.status=1 AND b.id IS NOT NULL AND (p.carrier_account_id=:account OR p.carrier_account_id IS NULL) FOR SHARE", Map.of("id", product, "account", account));
    String material=Values.text(body,"card_material",100,true), size=Values.text(body,"card_size",100,true);
    if(!MATERIALS.getOrDefault(material,List.of()).contains(size)) throw Api.bad("卡片材质与尺寸不匹配，请重新选择");
    Long tier=null;
    Map<String,Object> tariff=Map.of();
    if(present(body.get("carrier_product_tier_id"))) {
      tier=Values.integer(body.get("carrier_product_tier_id"),"运营商资费",1,Long.MAX_VALUE);
      var matching=db.rows("SELECT t.period_count,t.price,t.overspeed_fee,t.overspeed_unit,t.function_fee FROM carrier_product_tiers t JOIN carrier_account_product_bindings b ON b.id=t.binding_id WHERE t.id=:id AND b.status=1 AND b.carrier_account_id=:account AND b.carrier_product_id=:product FOR SHARE",Map.of("id",tier,"product",product,"account",account));
      if(matching.size()!=1) throw Api.bad("运营商资费不属于所选账户和套餐");
      tariff=matching.getFirst();
    }
    var common=new HashMap<String,Object>();
    common.put("carrier_product_tier_id",tier);
    for(String field:List.of("period_count","price","overspeed_fee","overspeed_unit","function_fee")) common.put("tier_"+field+"_snapshot",tariff.get(field));
    common.put("flow_attribute",cp.get("flow_attribute"));
    common.put("cycle_quantity",Values.integer(body.getOrDefault("cycle_quantity",1),"周期数量",1,10000));
    common.put("apn_params",Values.text(body,"apn_params",500,false));
    common.put("other_services",Values.text(body,"other_services",500,false));
    common.put("silence_period",present(body.get("silence_period")) ? Values.integer(body.get("silence_period"),"运营商沉默期",0,1200) : null);
    int test=flag(body,"test_enabled"), stop=flag(body,"overspeed_stop");
    Long months=test==1 ? Values.integer(body.getOrDefault("test_days",3),"测试月份",0,365) : null;
    BigDecimal traffic=test==1 ? Values.money(body.getOrDefault("test_traffic",6),"测试流量",false) : null;
    if(test==1 && traffic.compareTo(new BigDecimal("6"))!=0) throw Api.bad("测试流量固定为6MB");
    boolean validate=flag(body,"validate_only")==1;
    String mode = Objects.toString(cp.get("billing_mode"), "");
    if (!Set.of("预付", "后付").contains(mode)) throw Api.bad("运营商套餐计费模式必须为预付或后付");
    LocalDate date;
    try { String v=Values.text(body, "open_card_date", 10, false); date = present(v) ? LocalDate.parse(v) : LocalDate.now(); }
    catch (DateTimeException e) { throw Api.bad("开卡日期需为 YYYY-MM-DD"); }
    BigDecimal price = present(body.get("card_price")) ? Values.money(body.get("card_price"), "卡板单价", true) : null;
    String remark = Values.text(body, "remarks", 500, false);
    String primary = rows.getFirst().keySet().iterator().next();
    var unique = new LinkedHashMap<String, Map<String, Object>>();
    for (var row : rows) {
      String iccid = row.get(primary).toString();
      var previous = unique.putIfAbsent(iccid, row);
      if (previous != null && !previous.equals(row)) throw Api.bad("同批重复卡号附带信息不一致：" + iccid);
    }
    var existing = db.rows("SELECT "+primary+" card_value FROM cards WHERE "+primary+" IN (:ids)", Map.of("ids", unique.keySet()));
    var duplicates = new ArrayList<String>();
    for (var row : existing) { String value = row.get("card_value").toString(); unique.remove(value); duplicates.add(value); }
    // Never swallow secondary-number conflicts or silently discard a whole row.
    for (String field : List.of("iccid", "msisdn", "imsi")) {
      var seen = new HashSet<String>();
      for (var row : unique.values()) {
        if (row.get(field) == null) continue;
        String value = row.get(field).toString();
        if (!seen.add(value)) throw Api.conflict("同批存在重复的 " + field + "：" + value);
      }
      if (!seen.isEmpty() && db.count("SELECT COUNT(*) FROM cards WHERE " + field + " IN (:values)", Map.of("values", seen)) > 0) throw Api.conflict(field + " 已被其他卡片使用，请核对后重试");
    }
    int repeat = rows.size() - unique.size();
    BigDecimal totalPrice=present(body.get("total_card_price")) ? Values.money(body.get("total_card_price"),"卡板总金额",true) : price==null ? null : Values.money(price.multiply(BigDecimal.valueOf(unique.size())), "卡板总金额", true);
    String carrier = Objects.toString(ca.get("carrier_type"), "");
    List<String> names = switch (carrier) {
      case "移动", "中国移动" -> List.of("移动", "中国移动", "CMCC", "cmcc");
      case "联通", "中国联通" -> List.of("联通", "中国联通", "CUCC", "cucc");
      case "电信", "中国电信" -> List.of("电信", "中国电信", "CTCC", "ctcc");
      default -> throw Api.bad("暂不支持此运营商的卡片入库");
    };
    if(validate || unique.isEmpty()) return Api.ok(Map.of("total",rows.size(),"success",unique.size(),"duplicates",repeat,"duplicate_iccids",duplicates,"validate_only",validate));
    var operators = db.rows("SELECT id FROM operator_configs WHERE status=1 AND (code IN (:names) OR name IN (:names)) ORDER BY id", Map.of("names", names));
    long operator;
    if (operators.isEmpty()) {
      String code = names.get(2);
      db.update("INSERT INTO operator_configs(code,name,adapter_class,config,status) VALUES(:code,:name,:adapter,'{}',1) ON DUPLICATE KEY UPDATE code=VALUES(code)", Map.of("code", code, "name", names.get(1), "adapter", code.toLowerCase(Locale.ROOT)));
      operator = Values.id(db.one("SELECT id FROM operator_configs WHERE code=:code AND status=1", Map.of("code", code)), "id");
    } else operator = Values.id(operators.getFirst(), "id");
    String number = db.nextBusinessNumber("RK");
    var batch = new HashMap<String, Object>(common);
    batch.put("batch_no", number); batch.put("supplier_id", supplier); batch.put("carrier_account_id", account);
    batch.put("carrier_product_id", product); batch.put("billing_mode", mode); batch.put("service_cycle", Objects.toString(cp.get("service_cycle_value"),"1")+Objects.toString(cp.get("service_cycle_type"),"自然月"));
    batch.put("test_enabled",test); batch.put("test_days",months); batch.put("test_traffic",traffic);
    batch.put("open_card_date", date); batch.put("card_price", price); batch.put("total_card_price", totalPrice);
    batch.put("total_count", unique.size()); batch.put("success_count", unique.size()); batch.put("fail_count", 0);
    batch.put("status", "成功"); batch.put("operator", actor.name()); batch.put("remarks", remark);
    long batchId = db.insert("inventory_batches", batch);
    var now = LocalDateTime.now();
    for (var input : unique.values()) {
      var card = new HashMap<String, Object>(input);
      card.put("operator_id", operator); card.put("status", "inventory");
      card.putIfAbsent("open_date", date.atStartOfDay());
      long id = db.insert("cards", card);
      var inventory = new HashMap<String, Object>(common);
      inventory.put("card_material",material); inventory.put("card_size",size); inventory.put("overspeed_stop",stop); inventory.put("test_months",months);
      inventory.put("card_id", id); inventory.put("batch_id", batchId); inventory.put("supplier_id", supplier);
      inventory.put("carrier_account_id", account); inventory.put("carrier_product_id", product); inventory.put("billing_mode", mode);
      inventory.put("status", "在库"); inventory.put("inbound_time", now); inventory.put("remarks", remark);
      db.insert("sim_card_inventories", inventory);
    }
    audit.record(actor, "inventory_inbound", "inventory_batches", batchId);
    return Api.ok(Map.of("batch_id", batchId, "batch_no", number, "success", unique.size(), "duplicates", repeat, "duplicate_iccids", duplicates));
  }

  public Object detail(Actor actor,long id) {
    actor.require("sim-card-inventories","view");
    return Api.ok(db.one("SELECT i.*,c.iccid,c.msisdn,c.imsi,c.open_date,c.customer_open_card_date,c.expire_time,c.carrier_card_status,c.carrier_package_code,c.carrier_package_name,c.carrier_expire_time,b.batch_no,b.service_cycle,b.open_card_date,b.test_enabled,b.test_days,b.test_traffic,b.card_price,b.total_card_price,s.name supplier_name,a.name carrier_account_name,p.name product_name,i.tier_period_count_snapshot tier_period_count,i.tier_price_snapshot tier_price," + InventoryLedger.DELIVERY_COLUMNS + " FROM sim_card_inventories i JOIN cards c ON c.id=i.card_id LEFT JOIN inventory_batches b ON b.id=i.batch_id LEFT JOIN suppliers s ON s.id=i.supplier_id LEFT JOIN carrier_accounts a ON a.id=i.carrier_account_id LEFT JOIN carrier_products p ON p.id=i.carrier_product_id LEFT JOIN carrier_product_tiers t ON t.id=i.carrier_product_tier_id" + InventoryLedger.DELIVERY_JOINS + " WHERE i.id=:id AND c.deleted_at IS NULL",Map.of("id",id)));
  }

  public Object batches(Actor actor, int page, int size, String keyword) { return batches(actor,page,size,keyword,null,null); }

  public Object batches(Actor actor, int page, int size, String keyword, String status, Long supplier) {
    actor.require("sim-card-inventories", "view");
    var args = new HashMap<String, Object>();
    String from = "FROM inventory_batches b LEFT JOIN suppliers s ON s.id=b.supplier_id LEFT JOIN carrier_accounts a ON a.id=b.carrier_account_id LEFT JOIN carrier_products p ON p.id=b.carrier_product_id WHERE 1=1";
    if (keyword != null && !keyword.isBlank()) {
      if (keyword.length() > 100) throw Api.bad("搜索内容过长");
      from += " AND b.batch_no LIKE :keyword"; args.put("keyword", "%" + keyword.trim() + "%");
    }
    if(status!=null && !status.isBlank()) { if(!Set.of("待处理","处理中","成功","失败").contains(status)) throw Api.bad("批次状态不正确"); from+=" AND b.status=:status"; args.put("status",status); }
    if(supplier!=null) { from+=" AND b.supplier_id=:supplier"; args.put("supplier",supplier); }
    return db.paginate(from, "b.id,b.batch_no,s.name supplier_name,a.name carrier_account_name,p.name product_name,b.billing_mode,b.open_card_date,b.total_count,b.success_count,b.card_price,b.total_card_price,b.operator,b.status,b.created_at," + InventoryLedger.BATCH_COUNTS, "b.id DESC", args, page, size);
  }

  public Object batch(Actor actor,long id) {
    actor.require("sim-card-inventories","view");
    return Api.ok(db.one("SELECT b.*,s.name supplier_name,a.name carrier_account_name,p.name product_name,b.tier_period_count_snapshot tier_period_count,b.tier_price_snapshot tier_price,(SELECT COUNT(*) FROM sim_card_inventories i WHERE i.batch_id=b.id) inventory_count," + InventoryLedger.BATCH_COUNTS + " FROM inventory_batches b LEFT JOIN suppliers s ON s.id=b.supplier_id LEFT JOIN carrier_accounts a ON a.id=b.carrier_account_id LEFT JOIN carrier_products p ON p.id=b.carrier_product_id LEFT JOIN carrier_product_tiers t ON t.id=b.carrier_product_tier_id WHERE b.id=:id",Map.of("id",id)));
  }

  @Transactional
  public Object updateBatch(Actor actor,long id,Map<String,Object> body) {
    actor.require("sim-card-inventories","view"); actor.require("sim-card-inventories","edit");
    Values.only(body,Set.of("status","success_count","fail_count","remarks"));
    if(body.isEmpty()) throw Api.bad("没有要更新的字段");
    var row=db.one("SELECT * FROM inventory_batches WHERE id=:id FOR UPDATE",Map.of("id",id));
    var changes=new LinkedHashMap<String,Object>();
    if(body.containsKey("remarks")) changes.put("remarks",Values.text(body,"remarks",5000,false));
    for(String f:List.of("success_count","fail_count")) if(body.containsKey(f)) changes.put(f,Values.integer(body.get(f),f,0,Values.id(row,"total_count")));
    if(body.keySet().stream().anyMatch(Set.of("status","success_count","fail_count")::contains)) {
    String status=body.containsKey("status")?Values.text(body,"status",20,true):Objects.toString(row.get("status"),"");
    if(!Set.of("待处理","处理中","成功","失败").contains(status)) throw Api.bad("批次状态不正确");
    if(body.containsKey("status")) changes.put("status",status);
    long success=changes.containsKey("success_count")?Values.id(changes,"success_count"):((Number)Objects.requireNonNullElse(row.get("success_count"),0)).longValue();
    long failed=changes.containsKey("fail_count")?Values.id(changes,"fail_count"):((Number)Objects.requireNonNullElse(row.get("fail_count"),0)).longValue();
    long actual=db.count("SELECT COUNT(*) FROM sim_card_inventories WHERE batch_id=:id",Map.of("id",id));
    if(success+failed>Values.id(row,"total_count") || success<actual) throw Api.bad("成功、失败数量与入库总数或实际库存不一致");
    if("成功".equals(status) && (failed!=0 || success!=Values.id(row,"total_count"))) throw Api.bad("成功批次的成功数量必须等于入库总数，失败数量必须为0");
    }
    var args=new HashMap<>(changes); args.put("id",id);
    db.update("UPDATE inventory_batches SET "+String.join(",",changes.keySet().stream().map(f->f+"=:"+f).toList())+",updated_at=NOW(6) WHERE id=:id",args);
    audit.record(actor,"update_inventory_batch","inventory_batches",id); return batch(actor,id);
  }

  @Transactional
  public void deleteBatch(Actor actor,long id) {
    actor.require("sim-card-inventories","view"); actor.require("sim-card-inventories","delete");
    db.one("SELECT id FROM inventory_batches WHERE id=:id FOR UPDATE",Map.of("id",id));
    if(db.count("SELECT COUNT(*) FROM sim_card_inventories WHERE batch_id=:id",Map.of("id",id))>0) throw Api.conflict("批次仍有关联库存，不能删除。删除批次不会撤销卡片入库。");
    db.update("DELETE FROM inventory_batches WHERE id=:id",Map.of("id",id)); audit.record(actor,"delete_inventory_batch","inventory_batches",id);
  }
}
