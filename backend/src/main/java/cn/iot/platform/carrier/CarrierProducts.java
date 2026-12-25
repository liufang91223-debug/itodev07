package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Legacy suppliers.py and carrier_account_detail.py: shared originals and account bindings. */
@Service
public class CarrierProducts {
  private final Db db;
  private final Audit audit;
  public CarrierProducts(Db db, Audit audit) { this.db = db; this.audit = audit; }
  private static final String PRODUCT_COLUMNS = "p.id,p.name,p.tags,p.share_type,p.billing_mode,p.billing_rule,p.capacity,p.service_cycle_type,p.service_cycle_value,p.status,p.created_at,p.updated_at,(SELECT COUNT(DISTINCT c.id) FROM sim_card_inventories i JOIN cards c ON c.id=i.card_id WHERE i.carrier_product_id=p.id AND c.deleted_at IS NULL AND c.status NOT IN ('cancelled','已销卡') AND COALESCE(c.carrier_card_status,'')<>'已销卡') card_count";
  private static final String BINDING_COLUMNS = "b.id,b.id binding_id,b.carrier_product_id product_id,b.seq,b.operator_product_id,b.traffic_attribute,b.suspend_fee,b.status,b.created_at,b.updated_at,p.carrier_account_id,p.name,p.tags,p.share_type,p.billing_mode,p.billing_rule,p.capacity,p.service_cycle_type,p.service_cycle_value,p.status product_status";
  private static final String BINDINGS = "FROM carrier_account_product_bindings b JOIN carrier_products p ON p.id=b.carrier_product_id WHERE b.carrier_account_id=:account";

  private static String cycle(Map<String,Object> row) {
    String type=Objects.toString(row.get("service_cycle_type"),"");
    long value=row.get("service_cycle_value") instanceof Number number?number.longValue():0;
    return type.isEmpty()?"":value==0?type:value+("按天".equals(type)?"天":"个"+type);
  }

  private static String exportedTime(Object value) {
    var format=java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    if(value instanceof java.sql.Timestamp timestamp) return timestamp.toLocalDateTime().format(format);
    if(value instanceof java.time.LocalDateTime time) return time.format(format);
    return Objects.toString(value,"");
  }

  private record Selection(String from, Map<String,Object> args) {}
  private Selection selection(Map<String,String> filters) {
    var args = new HashMap<String,Object>();
    String from = "FROM carrier_products p WHERE p.carrier_account_id IS NULL";
    String keyword = filters.getOrDefault("keyword", filters.get("name"));
    if (keyword != null && !keyword.isBlank()) {
      if (keyword.length()>200) throw Api.bad("搜索关键词过长");
      from += " AND p.name LIKE :keyword"; args.put("keyword","%"+keyword.trim()+"%");
    }
    for (String field : List.of("share_type","billing_mode","billing_rule","status")) {
      String value=filters.get(field);
      if (value!=null && !value.isBlank()) { from+=" AND p."+field+"=:"+field; args.put(field,value); }
    }
    return new Selection(from,args);
  }

  private void account(Actor actor, long id, String action, boolean lock) {
    actor.require("carrier-accounts", "view");
    actor.require("carrier-accounts", action);
    db.one("SELECT id FROM carrier_accounts WHERE id=:id" + (lock ? " FOR UPDATE" : ""), Map.of("id",id));
  }

  public Object list(Actor actor, int page, int size, Map<String,String> filters) {
    actor.require("base-carrier-products", "view");
    var selected=selection(filters);
    return db.paginate(selected.from(), PRODUCT_COLUMNS, "p.id DESC", selected.args(), page,size);
  }

  public byte[] export(Actor actor, Map<String,Object> body) {
    actor.require("base-carrier-products","view"); actor.require("base-carrier-products","export");
    Values.only(body,Set.of("ids","keyword","name","share_type","billing_mode","billing_rule","status"));
    var filters=new HashMap<String,String>();
    for(var item:body.entrySet()) if(!item.getKey().equals("ids") && item.getValue()!=null) filters.put(item.getKey(),item.getValue().toString());
    var selected=selection(filters);
    String from=selected.from();
    if(body.containsKey("ids") && !(body.get("ids") instanceof List<?> list && list.isEmpty())) { var ids=ids(body.get("ids")); from+=" AND p.id IN (:ids)"; selected.args().put("ids",ids); }
    // Never silently truncate an export to the first list page.
    var rows=db.rows("SELECT "+PRODUCT_COLUMNS+" "+from+" ORDER BY p.id DESC",selected.args());
    try(var workbook=new org.apache.poi.xssf.streaming.SXSSFWorkbook(100); var out=new java.io.ByteArrayOutputStream()) {
      String[] headers={"套餐名称","标签","共享属性","计费模式","计费规则","容量(MB)","服务周期类型","服务周期数量","状态","关联卡数(不含销卡)","创建时间"};
      var export = new ExportSheet(workbook, "通用套餐", sheet -> {
        var header = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) {
          header.createCell(i).setCellValue(headers[i]);
          sheet.setColumnWidth(i, 24 * 256);
        }
        sheet.createFreezePane(0, 1);
      });
      for(var row:rows) {
        var line=export.addRow();
        Object[] values={row.get("name"),row.get("tags"),row.get("share_type"),row.get("billing_mode"),row.get("billing_rule"),row.get("capacity"),row.get("service_cycle_type"),row.get("service_cycle_value"),Values.id(row,"status")==1?"有效":"无效",row.get("card_count"),exportedTime(row.get("created_at"))};
        for(int i=0;i<values.length;i++) { var cell=line.createCell(i); if(values[i] instanceof Number number) cell.setCellValue(number.doubleValue()); else cell.setCellValue(Objects.toString(values[i],"")); }
      }
      workbook.write(out); return out.toByteArray();
    } catch(java.io.IOException e) { throw new IllegalStateException("导出套餐失败",e); }
  }

  static Set<Long> ids(Object raw) {
    if(!(raw instanceof List<?> list) || list.isEmpty() || list.size()>500) throw Api.bad("每次选择1至500条记录");
    var ids=new TreeSet<Long>(); for(Object id:list) ids.add(Values.integer(id,"记录编号",1,Long.MAX_VALUE)); return ids;
  }

  public Map<String,Object> detail(Actor actor, long id) {
    actor.require("base-carrier-products","view");
    var result=db.one("SELECT "+PRODUCT_COLUMNS+" FROM carrier_products p WHERE p.id=:id AND p.carrier_account_id IS NULL", Map.of("id",id));
    result.put("tiers",tiers("carrier_product_id",id));
    return result;
  }

  private List<Map<String,Object>> tiers(String column,long id) {
    return db.rows("SELECT id,period_count,price,overspeed_fee,overspeed_unit,function_fee FROM carrier_product_tiers WHERE "+column+"=:id ORDER BY period_count,id",Map.of("id",id));
  }

  static List<Map<String,Object>> validateTiers(Object raw) {
    if (!(raw instanceof List<?> list) || list.size()>100) throw Api.bad("资费档位最多100条");
    var result=new ArrayList<Map<String,Object>>();
    var periods=new HashSet<Long>();
    for (Object item:list) {
      if (!(item instanceof Map<?,?> map) || map.keySet().stream().anyMatch(k->!(k instanceof String))) throw Api.bad("资费档位格式不正确");
      @SuppressWarnings("unchecked") var row=(Map<String,Object>)map;
      Values.only(row,Set.of("id","period_count","price","overspeed_fee","overspeed_unit","function_fee"));
      long period=Values.integer(row.get("period_count"),"周期数量",1,10000);
      if (!periods.add(period)) throw Api.bad("同一套餐的周期数量不能重复");
      var data=new LinkedHashMap<String,Object>();
      // Preserve existing IDs: inventory may refer to a tier by its original ID.
      if(row.get("id")!=null) data.put("id",Values.integer(row.get("id"),"资费编号",1,Long.MAX_VALUE));
      data.put("period_count",period);
      data.put("price",Values.money(row.get("price"),"套餐价格",true));
      for(String f:List.of("overspeed_fee","function_fee")) data.put(f,row.get(f)==null || row.get(f).toString().isBlank()?null:Values.money(row.get(f),f,true));
      data.put("overspeed_unit",Values.text(row,"overspeed_unit",50,false));
      result.add(data);
    }
    return result;
  }

  static Map<String,Object> validateProduct(Map<String,Object> body, boolean create) {
    Values.only(body,Set.of("name","tags","share_type","billing_mode","billing_rule","capacity","service_cycle_type","service_cycle_value","status","tiers"));
    var data=new LinkedHashMap<String,Object>();
    for(var field:Map.of("name",200,"tags",100,"share_type",20,"billing_mode",20,"billing_rule",20,"service_cycle_type",20).entrySet()) {
      if(body.containsKey(field.getKey()) || create && field.getKey().equals("name")) data.put(field.getKey(),Values.text(body,field.getKey(),field.getValue(),field.getKey().equals("name")));
    }
    Map<String,Set<String>> options=Map.of("share_type",Set.of("单卡","流量共享","流量池"),"billing_mode",Set.of("预付","后付"),"billing_rule",Set.of("单档位计费","阶梯计费","按时长计费"),"service_cycle_type",Set.of("自然月","按天"));
    // Optional legacy attributes may be null. Do not make old records impossible to edit.
    for(var f:options.entrySet()) if(data.get(f.getKey())!=null && !data.get(f.getKey()).toString().isBlank() && !f.getValue().contains(data.get(f.getKey()).toString())) throw Api.bad(f.getKey()+" 请选择有效选项");
    for(String f:List.of("capacity","service_cycle_value","status")) if(body.containsKey(f)) data.put(f,body.get(f)==null&&!f.equals("status")?null:Values.integer(body.get(f),f,0,f.equals("status")?1:Integer.MAX_VALUE));
    return data;
  }

  private void update(String table,long id,Map<String,Object> data) {
    if(data.isEmpty()) return;
    var args=new HashMap<>(data); args.put("target",id);
    db.update("UPDATE "+table+" SET "+String.join(",",data.keySet().stream().map(k->"`"+k+"`=:"+k).toList())+",updated_at=NOW(6) WHERE id=:target",args);
  }

  private void saveTiers(String column,long id,List<Map<String,Object>> changes) {
    var old=tiers(column,id);
    var oldIds=new HashSet<Long>(); old.forEach(t->oldIds.add(Values.id(t,"id")));
    var retained=new HashSet<Long>();
    for(var data:changes) if(data.containsKey("id")) {
      long tier=Values.id(data,"id");
      if(!oldIds.contains(tier) || !retained.add(tier)) throw Api.bad("资费档位不属于当前套餐或重复提交");
    }
    for(long tier:oldIds) if(!retained.contains(tier)) {
      if(db.count("SELECT COUNT(*) FROM sim_card_inventories WHERE carrier_product_tier_id=:id",Map.of("id",tier))>0 || db.count("SELECT COUNT(*) FROM inventory_batches WHERE carrier_product_tier_id=:id",Map.of("id",tier))>0) throw Api.conflict("资费档位已被入库记录引用，请保留该档位");
    }
    for(long tier:oldIds) if(!retained.contains(tier)) db.update("DELETE FROM carrier_product_tiers WHERE id=:id",Map.of("id",tier));
    for(var source:changes) {
      var row=new LinkedHashMap<>(source);
      Object tier=row.remove("id");
      if(tier!=null) update("carrier_product_tiers",((Number)tier).longValue(),row);
      else { row.put(column,id); db.insert("carrier_product_tiers",row); }
    }
  }

  @Transactional
  public long save(Actor actor,Long id,Map<String,Object> body) {
    actor.require("base-carrier-products","view"); actor.require("base-carrier-products",id==null?"create":"edit");
    var data=validateProduct(body,id==null);
    var prices=body.containsKey("tiers")?validateTiers(body.get("tiers")):null;
    long target;
    if(id==null) target=db.insert("carrier_products",data);
    else { db.one("SELECT id FROM carrier_products WHERE id=:id AND carrier_account_id IS NULL FOR UPDATE",Map.of("id",id)); target=id; update("carrier_products",id,data); }
    if(prices!=null) saveTiers("carrier_product_id",target,prices);
    audit.record(actor,id==null?"create":"update","carrier_products",target);
    return target;
  }

  @Transactional
  public void delete(Actor actor,long id) {
    actor.require("base-carrier-products","view"); actor.require("base-carrier-products","delete");
    db.one("SELECT id FROM carrier_products WHERE id=:id AND carrier_account_id IS NULL FOR UPDATE",Map.of("id",id));
    if(db.count("SELECT COUNT(*) FROM carrier_account_product_bindings WHERE carrier_product_id=:id",Map.of("id",id))>0 || db.count("SELECT COUNT(*) FROM sim_card_inventories WHERE carrier_product_id=:id",Map.of("id",id))>0 || db.count("SELECT COUNT(*) FROM inventory_batches WHERE carrier_product_id=:id",Map.of("id",id))>0) throw Api.conflict("套餐已绑定账户或被入库引用，请改为无效状态");
    for(String table:List.of("agent_products","agent_sim_cards")) if(db.count("SELECT COUNT(*) FROM "+table+" WHERE carrier_product_id=:id",Map.of("id",id))>0) throw Api.conflict("套餐已被客户套餐或卡片引用，请改为无效状态");
    db.update("DELETE FROM carrier_product_tiers WHERE carrier_product_id=:id",Map.of("id",id));
    db.update("DELETE FROM carrier_products WHERE id=:id",Map.of("id",id));
    audit.record(actor,"delete","carrier_products",id);
  }

  public Object bindings(Actor actor,long id,int page,int size,String keyword) {
    account(actor,id,"view",false);
    var args=new HashMap<String,Object>(); args.put("account",id);
    String from=BINDINGS;
    if(keyword!=null && !keyword.isBlank()) { if(keyword.length()>200) throw Api.bad("搜索关键词过长"); from+=" AND p.name LIKE :q"; args.put("q","%"+keyword.trim()+"%"); }
    return db.paginate(from,BINDING_COLUMNS,"b.seq,b.id",args,page,size);
  }

  public Object available(Actor actor,long id,int page,int size,String keyword) {
    account(actor,id,"edit",false);
    var args=new HashMap<String,Object>(); args.put("account",id);
    String from="FROM carrier_products p WHERE p.carrier_account_id IS NULL AND p.status=1";
    if(keyword!=null && !keyword.isBlank()) { if(keyword.length()>200) throw Api.bad("搜索关键词过长"); from+=" AND p.name LIKE :q"; args.put("q","%"+keyword.trim()+"%"); }
    return db.paginate(from,PRODUCT_COLUMNS+",EXISTS(SELECT 1 FROM carrier_account_product_bindings b WHERE b.carrier_account_id=:account AND b.carrier_product_id=p.id) already_bound","p.id DESC",args,page,size);
  }

  public Map<String,Object> binding(Actor actor,long account,long id) {
    account(actor,account,"view",false);
    var row=db.one("SELECT "+BINDING_COLUMNS+" "+BINDINGS+" AND b.id=:id",Map.of("account",account,"id",id));
    row.put("tiers",tiers("binding_id",id));
    return row;
  }

  /** Caller must hold the account row lock and have creation permission. */
  public static Map<String,Object> createOwnedProduct(Db db,long account,Map<String,Object> body) {
    String mode=Values.text(body,"billing_mode",20,true);
    if(!Set.of("预付","后付").contains(mode)) throw Api.bad("请选择计费模式");
    var data=validateProduct(body,true);
    data.put("carrier_account_id",account);
    long product=db.insert("carrier_products",data);
    long seq=db.count("SELECT COALESCE(MAX(seq),0) FROM carrier_account_product_bindings WHERE carrier_account_id=:account",Map.of("account",account));
    long binding=db.insert("carrier_account_product_bindings",Map.of("carrier_account_id",account,"carrier_product_id",product,"seq",seq+1,"status",1));
    return Map.of("id",product,"binding_id",binding);
  }

  @Transactional
  public Object createAccountProduct(Actor actor,long account,Map<String,Object> body) {
    account(actor,account,"edit",true);
    Values.only(body,Set.of("name","billing_mode"));
    var result=createOwnedProduct(db,account,body);
    log(actor,account,"create_account_product","新增账户套餐"+result.get("id"));
    return Api.ok(result);
  }

  @Transactional
  public Object bind(Actor actor,long account,Map<String,Object> body) {
    account(actor,account,"edit",true);
    Values.only(body,Set.of("base_product_ids"));
    if(!(body.get("base_product_ids") instanceof List<?> ids) || ids.isEmpty() || ids.size()>500) throw Api.bad("每次选择1至500个套餐");
    var selected=new LinkedHashSet<Long>(); for(Object id:ids) selected.add(Values.integer(id,"套餐",1,Long.MAX_VALUE));
    // Lock shared originals before changing bindings; validates the whole selection.
    var products=db.rows("SELECT id FROM carrier_products WHERE id IN (:ids) AND carrier_account_id IS NULL AND status=1 ORDER BY id FOR SHARE",Map.of("ids",selected));
    if(products.size()!=selected.size()) throw Api.bad("套餐不存在、已失效或不是通用套餐");
    long seq=db.count("SELECT COALESCE(MAX(seq),0) FROM carrier_account_product_bindings WHERE carrier_account_id=:account",Map.of("account",account));
    int imported=0,skipped=0;
    for(long product:selected) {
      if(db.count("SELECT COUNT(*) FROM carrier_account_product_bindings WHERE carrier_account_id=:account AND carrier_product_id=:product",Map.of("account",account,"product",product))>0) { skipped++; continue; }
      db.insert("carrier_account_product_bindings",Map.of("carrier_account_id",account,"carrier_product_id",product,"seq",++seq,"status",1)); imported++;
    }
    log(actor,account,"batch_import_products","导入"+imported+"个套餐，跳过"+skipped+"个重复");
    return Api.ok(Map.of("imported",imported,"skipped",skipped));
  }

  @Transactional
  public void saveBinding(Actor actor,long account,long id,Map<String,Object> body) {
    account(actor,account,"edit",true);
    Values.only(body,Set.of("operator_product_id","traffic_attribute","suspend_fee","status","tiers","name","billing_mode","capacity","share_type","billing_rule","service_cycle_type","service_cycle_value","tags"));
    var product=db.one("SELECT p.id,p.carrier_account_id FROM carrier_account_product_bindings b JOIN carrier_products p ON p.id=b.carrier_product_id WHERE b.id=:id AND b.carrier_account_id=:account FOR UPDATE",Map.of("account",account,"id",id));
    var attributes=new LinkedHashMap<String,Object>();
    for(String field:List.of("name","billing_mode","capacity","share_type","billing_rule","service_cycle_type","service_cycle_value","tags"))
      if(body.containsKey(field)) attributes.put(field,body.get(field));
    if(!attributes.isEmpty()) {
      if(!(product.get("carrier_account_id") instanceof Number owner) || owner.longValue()!=account) throw Api.bad("通用套餐属性请在通用套餐中维护");
      update("carrier_products",Values.id(product,"id"),validateProduct(attributes,false));
    }
    var data=new LinkedHashMap<String,Object>();
    if(body.containsKey("operator_product_id")) data.put("operator_product_id",Values.text(body,"operator_product_id",100,false));
    if(body.containsKey("traffic_attribute")) {
      String value=Values.text(body,"traffic_attribute",20,false);
      if(value!=null && !value.isBlank() && !Set.of("通用流量","定向流量").contains(value)) throw Api.bad("流量属性不正确");
      data.put("traffic_attribute",value);
    }
    if(body.containsKey("suspend_fee")) data.put("suspend_fee",body.get("suspend_fee")==null || body.get("suspend_fee").toString().isBlank()?null:Values.money(body.get("suspend_fee"),"停机保号费",true));
    if(body.containsKey("status")) data.put("status",Values.integer(body.get("status"),"状态",0,1));
    if(body.containsKey("tiers")) saveTiers("binding_id",id,validateTiers(body.get("tiers")));
    update("carrier_account_product_bindings",id,data);
    log(actor,account,"update_binding","更新账户套餐"+id);
  }

  @Transactional
  public void unbind(Actor actor,long account,long id) {
    account(actor,account,"edit",true);
    var row=db.one("SELECT carrier_product_id FROM carrier_account_product_bindings WHERE id=:id AND carrier_account_id=:account FOR UPDATE",Map.of("account",account,"id",id));
    unused(account,row.get("carrier_product_id"));
    db.update("DELETE FROM carrier_product_tiers WHERE binding_id=:id",Map.of("id",id));
    db.update("DELETE FROM carrier_account_product_bindings WHERE id=:id",Map.of("id",id));
    log(actor,account,"delete_binding","移除账户套餐"+id);
  }

  private void unused(long account,Object product) {
    if(db.count("SELECT COUNT(*) FROM carrier_products WHERE id=:id AND carrier_account_id=:account",Map.of("id",product,"account",account))>0) throw Api.conflict("账户专属套餐请改为无效状态");
    if(db.count("SELECT COUNT(*) FROM sim_card_inventories WHERE carrier_account_id=:account AND carrier_product_id=:product",Map.of("account",account,"product",product))>0 || db.count("SELECT COUNT(*) FROM inventory_batches WHERE carrier_account_id=:account AND carrier_product_id=:product",Map.of("account",account,"product",product))>0) throw Api.conflict("该账户套餐已被入库引用，请改为无效状态");
  }

  @Transactional
  public Object batchBindings(Actor actor,long account,Map<String,Object> body,boolean remove) {
    account(actor,account,"edit",true);
    Values.only(body,remove?Set.of("binding_ids"):Set.of("ids","status"));
    var selected=ids(body.get(remove?"binding_ids":"ids"));
    Long status=remove?null:Values.integer(body.get("status"),"状态",0,1);
    var args=Map.<String,Object>of("account",account,"ids",selected);
    var rows=db.rows("SELECT id,carrier_product_id FROM carrier_account_product_bindings WHERE carrier_account_id=:account AND id IN (:ids) ORDER BY id FOR UPDATE",args);
    if(rows.size()!=selected.size()) throw Api.bad("所选绑定不存在或不属于当前账户，请刷新后重试");
    // Validate the entire batch before deleting any row, including its referenced prices.
    if(remove) {
      for(var row:rows) unused(account,row.get("carrier_product_id"));
      db.update("DELETE FROM carrier_product_tiers WHERE binding_id IN (:ids)",args);
      db.update("DELETE FROM carrier_account_product_bindings WHERE carrier_account_id=:account AND id IN (:ids)",args);
    } else {
      var changes=new HashMap<String,Object>(args); changes.put("status",status);
      db.update("UPDATE carrier_account_product_bindings SET status=:status,updated_at=NOW(6) WHERE carrier_account_id=:account AND id IN (:ids)",changes);
    }
    log(actor,account,remove?"batch_delete_bindings":status==1?"enable_bindings":"disable_bindings","操作"+rows.size()+"个绑定");
    return Api.ok(Map.of(remove?"deleted":"affected",rows.size()));
  }

  public Object logs(Actor actor,long account,int page,int size) {
    account(actor,account,"view",false);
    return db.paginate("FROM carrier_account_logs WHERE carrier_account_id=:account","id,operator,action,detail,created_at","id DESC",Map.of("account",account),page,size);
  }
  private void log(Actor actor,long account,String action,String detail) {
    db.insert("carrier_account_logs",Map.of("carrier_account_id",account,"operator",actor.name(),"action",action,"detail",detail));
    audit.record(actor,action,"carrier_accounts",account);
  }
}
