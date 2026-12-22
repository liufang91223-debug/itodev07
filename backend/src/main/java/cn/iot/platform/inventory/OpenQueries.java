package cn.iot.platform.inventory;

import cn.iot.platform.common.Db;
import cn.iot.platform.openapi.OpenQueryController;
import java.util.*;
import java.time.*;
import org.springframework.stereotype.Service;

@Service
public class OpenQueries {
  private final Db db;
  private final PoolUsageSnapshots snapshots;
  public OpenQueries(Db db,PoolUsageSnapshots snapshots){this.db=db;this.snapshots=snapshots;}
  private static final String STATUS="CASE COALESCE("+AdminCardList.SIM_STATUS+",sc.lifecycle) WHEN 'active' THEN '00' WHEN '正使用' THEN '00' WHEN '正常' THEN '00' WHEN '已激活' THEN '00' WHEN 'pending' THEN '01' WHEN 'inventory' THEN '01' WHEN '库存' THEN '01' WHEN '待激活' THEN '01' WHEN 'testing' THEN '10' WHEN 'testable' THEN '10' WHEN '可测试' THEN '10' WHEN '测试期' THEN '10' WHEN 'paused' THEN '02' WHEN 'expired' THEN '02' WHEN '停机' THEN '02' WHEN 'pre_cancelled' THEN '03' WHEN '预销户' THEN '03' WHEN 'cancelled' THEN '04' WHEN '销户' THEN '04' WHEN '已销户' THEN '04' WHEN '已销卡' THEN '04' WHEN '已过期' THEN '02' WHEN '销号' THEN '04' WHEN 'silent' THEN '11' WHEN '沉默期' THEN '11' WHEN 'suspend_keep' THEN '12' WHEN '停机保号' THEN '12' ELSE '99' END";
  private static final String SCOPE=" (sc.agent_id IN (:scope) OR sc.current_holder_agent_id IN (:scope)) ";
  private static final String FROM=" FROM agent_sim_cards sc LEFT JOIN cards c ON c.iccid=sc.iccid AND c.deleted_at IS NULL LEFT JOIN base_products p ON p.id=COALESCE(sc.base_product_id,c.base_product_id) LEFT JOIN operator_configs o ON o.id=c.operator_id LEFT JOIN agent_traffic_pools pool ON pool.id=sc.agent_pool_id "+CardUsageSql.PURCHASE_JOIN+" WHERE "+SCOPE;
  private static final String USED="COALESCE(c.customer_flow_used,c.flow_used,sc.cycle_used,0)";
  private static final String CAP="CASE WHEN c.id IS NULL THEN COALESCE(sc.cycle_capacity,0) ELSE "+CardUsageSql.total("p")+" END";
  private static final String COLS="sc.iccid,COALESCE(c.msisdn,sc.msisdn) msisdn,COALESCE(c.imsi,sc.imsi) imsi,sc.agent_id,sc.current_holder_agent_id,sc.carrier_type,o.name carrier_name,"+STATUS+" status,sc.lifecycle,sc.network_status,c.communication_status,c.disconnect_reason,c.carrier_card_status carrier_card_status_raw,COALESCE(c.customer_activate_time,c.activate_time,sc.activation_time) activate_time,COALESCE(c.expire_time,sc.service_end_time) expire_time,sc.service_start_time,sc.service_end_time,sc.cycle_start_time,sc.cycle_end_time,COALESCE(sc.base_product_id,c.base_product_id) base_product_id,COALESCE(p.name,c.package_name) package_name,p.package_capacity package_spec,p.service_cycle,p.service_cycle total_months,"+CAP+" cycle_capacity,"+USED+" cycle_used,GREATEST(0,("+CAP+")-"+USED+") cycle_remaining,sc.data_update_time,sc.agent_pool_id pool_id,pool.pool_name,c.apn_info,sc.card_group,sc.device_name,sc.remarks";
  private static final Map<String,String> LABELS=Map.of("00","正使用","01","待激活","02","停机","03","预销号","04","销号","10","测试期","11","沉默期","12","停机保号","99","未知");
  private static String str(Object v){return Objects.toString(v,"");}
  private static long id(Object v){try{long n=Long.parseLong(str(v));if(n>0)return n;}catch(Exception ignored){}throw OpenQueryController.fail(40001,"ID无效");}
  private static int page(Map<String,Object> b,String k,int fallback,int max){if(!b.containsKey(k))return fallback;long n=id(b.get(k));if(n>max)throw OpenQueryController.fail(40001,"分页参数无效");return (int)n;}
  private static double num(Object v){return v instanceof Number n?n.doubleValue():0;}
  private static String iccid(Object v){return str(v).trim().toUpperCase(Locale.ROOT);}
  private static Map<String,Object> pick(Map<String,Object> row,String... keys){var m=new LinkedHashMap<String,Object>();for(String k:keys)m.put(k,row.get(k));return m;}
  private static String carrier(Object v){return switch(str(v).toLowerCase(Locale.ROOT)){case "cmcc","中国移动","移动"->"cmcc";case "cucc","中国联通","联通"->"cucc";case "ctcc","中国电信","电信"->"ctcc";case "cbn","中国广电","广电"->"cbn";default->str(v);};}
  private static String carrierLabel(String v){return switch(v){case "cmcc"->"中国移动";case "cucc"->"中国联通";case "ctcc"->"中国电信";case "cbn"->"中国广电";default->v;};}
  private static String network(Object v){return switch(str(v)){case "","正常","在用","normal"->"normal";case "到期断网","expired_stop"->"expired_stop";case "单卡达量断网","single_overage_stop"->"single_overage_stop";case "流量池达量断网","池达量断网","pool_overage_stop"->"pool_overage_stop";case "关闭","手工关停","closed"->"closed";default->"unknown";};}
  private Map<String,Object> card(Map<String,Object> row){
    var r=new LinkedHashMap<>(row);
    String status=str(r.get("status"));r.put("status_text",LABELS.getOrDefault(status,"未知"));r.put("lifecycle",status);
    String kind=carrier(r.get("carrier_type"));r.put("carrier_type",kind);r.put("carrier_type_text",carrierLabel(kind));
    String raw=str(r.get("network_status")),net=network(raw);r.put("network_status",net);r.put("network_status_text",raw.isEmpty()?"正常":raw);
    String communication=str(r.get("communication_status")).trim();
    String commCode=!status.equals("00") ? "off" : switch(communication){case "","正常","on" -> "on";case "关闭","off" -> "off";default -> "unknown";};
    r.put("communication_status",commCode);
    r.put("communication_status_text",switch(commCode){case "on" -> "正常";case "off" -> "关闭";default -> communication;});
    r.put("disconnect_reason_text",r.get("disconnect_reason"));
    String carrierState=str(r.get("carrier_card_status_raw")).trim();
    r.put("carrier_card_status_raw",carrierState);
    r.put("carrier_card_status",switch(carrierState){
      case "正使用","已激活","正常" -> "00";
      case "待激活","未激活","库存" -> "01";
      case "测试期","可测试","测试去激活" -> "10";
      case "停机","运营商管理状态","管理停机" -> "02";
      case "停机保号" -> "12";
      case "沉默期" -> "11";
      case "预销户","预销号" -> "03";
      case "销户","销号" -> "04";
      default -> "99";
    });
    LocalDate first=LocalDate.now(ZoneId.of("Asia/Shanghai")).withDayOfMonth(1);
    if(r.get("cycle_start_time")==null)r.put("cycle_start_time",first+" 00:00:00");
    if(r.get("cycle_end_time")==null)r.put("cycle_end_time",first.plusMonths(1).minusDays(1)+" 23:59:59");
    r.replaceAll((k,v)->v instanceof java.sql.Timestamp t?t.toLocalDateTime().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")):v);
    return r;
  }
  private Map<String,Object> flow(Map<String,Object> row){
    var r=pick(card(row),"iccid","cycle_start_time","cycle_end_time","cycle_capacity","cycle_used","cycle_remaining","data_update_time");
    double cap=num(r.get("cycle_capacity"));r.put("usage_percent",cap==0?null:Math.round(num(r.get("cycle_used"))/cap*10000)/100.0);return r;
  }
  private Map<String,Object> pagination(String from,String cols,String order,Map<String,Object> a,Map<String,Object> body,java.util.function.Function<Map<String,Object>,Map<String,Object>> mapper){
    int page=page(body,"page",1,Integer.MAX_VALUE),size=page(body,"size",20,100);
    var result=db.paginate(from,cols,order,a,page,size);
    @SuppressWarnings("unchecked") var rows=(List<Map<String,Object>>)result.get("items");
    return Map.of("page",page,"size",size,"total",result.get("total"),"items",rows.stream().map(mapper).toList());
  }
  public Object execute(String code,Map<String,Object> config,Map<String,Object> b){
    long agent=id(config.get("agent_id"));
    var a=new HashMap<String,Object>();a.put("id",agent);a.put("path",str(config.get("path"))+"/%");
    var scope=db.rows("SELECT id FROM agents WHERE deleted_at IS NULL AND (id=:id OR path LIKE :path)",a).stream().map(r->id(r.get("id"))).toList();
    if(scope.isEmpty())throw OpenQueryController.fail(40302,"数据权限不足");
    a.put("scope",scope);a.put("topupMonth",YearMonth.now(ZoneId.of("Asia/Shanghai")).toString());
    if(code.equals("account.info")){
      var r=db.one("SELECT id agent_id,name agent_name,agent_level,agent_level_display level_name,parent_id parent_agent_id,status,status_display status_text,postpaid_permission,overage_exempt FROM agents WHERE id=:id",a);
      r.put("card_count",db.count("SELECT COUNT(*) "+FROM,a));r.put("activated_card_count",db.count("SELECT COUNT(*) "+FROM+" AND "+STATUS+"='00'",a));
      var wallet=db.rows("SELECT balance,frozen_amount,credit_limit,credit_used,balance-frozen_amount+credit_limit-credit_used available_amount FROM wallets WHERE agent_id=:id",a);
      r.put("wallet",num(r.get("agent_level"))==1?(wallet.isEmpty()?Map.of("balance",0,"frozen_amount",0,"credit_limit",0,"credit_used",0,"available_amount",0):wallet.getFirst()):null);
      var api=pick(config,"api_id","whitelist_exempt","query_rate_limit","operation_rate_limit","batch_limit");var ips=new ArrayList<String>();for(int i=1;i<=10;i++)if(!str(config.get("ip_whitelist_"+i)).isBlank())ips.add(str(config.get("ip_whitelist_"+i)));api.put("ip_whitelist",ips);api.put("renew_batch_limit",config.get("batch_limit"));r.put("api",api);return r;
    }
    if(code.startsWith("simcard.")){
      boolean isFlow=code.contains(".flow");
      if(code.endsWith(".batch")){
        if(!(b.get("iccids") instanceof List<?> list)||list.isEmpty()||list.size()>Math.min(5000,OpenQueryController.number(config.get("batch_limit"),1000)))throw OpenQueryController.fail(40001,"批量卡号数量无效");
        var ids=new LinkedHashSet<String>();for(Object v:list){if(iccid(v).isEmpty())throw OpenQueryController.fail(40001,"卡号无效");ids.add(iccid(v));}a.put("iccids",ids);
        var rows=db.rows("SELECT "+COLS+FROM+" AND sc.iccid IN (:iccids)",a);var index=new HashMap<String,Map<String,Object>>();for(var row:rows)index.put(str(row.get("iccid")),row);
        var found=new ArrayList<Map<String,Object>>();var missing=new ArrayList<String>();for(String key:ids){var row=index.get(key);if(row==null)missing.add(key);else found.add(isFlow?flow(row):card(row));}return Map.of("items",found,"not_found_iccids",missing);
      }
      if(!code.equals("simcard.list")){
        String key=iccid(b.get("iccid")),msisdn=str(b.get("msisdn")).trim();
        if(key.isEmpty()&&(isFlow||msisdn.isEmpty()))throw OpenQueryController.fail(40001,"请输入卡号");
        a.put("value",key.isEmpty()?msisdn:key);
        var rows=db.rows("SELECT "+COLS+FROM+(key.isEmpty()?" AND COALESCE(c.msisdn,sc.msisdn)=:value":" AND sc.iccid=:value"),a);
        if(rows.size()!=1)throw OpenQueryController.fail(40401,"卡片不存在");return isFlow?flow(rows.getFirst()):card(rows.getFirst());
      }
      String from=FROM;
      for(String key:List.of("status","lifecycle","pool_id","package_name","keyword","expire_start","expire_end"))if(!str(b.get(key)).isBlank()){
        String value=str(b.get(key));a.put(key,value);
        from+=switch(key){case "status","lifecycle"->" AND "+STATUS+"=:"+key;case "pool_id"->" AND sc.agent_pool_id=:pool_id";case "package_name"->" AND COALESCE(p.name,c.package_name) LIKE CONCAT('%',:package_name,'%')";case "keyword"->" AND (sc.iccid LIKE CONCAT('%',:keyword,'%') OR sc.msisdn LIKE CONCAT('%',:keyword,'%') OR sc.imsi LIKE CONCAT('%',:keyword,'%'))";case "expire_start"->" AND DATE(COALESCE(c.expire_time,sc.service_end_time))>=:expire_start";default->" AND DATE(COALESCE(c.expire_time,sc.service_end_time))<=:expire_end";};
      }
      return pagination(from,COLS,"sc.id DESC",a,b,this::card);
    }
    if(code.startsWith("pool.")){
      String from=" FROM agent_traffic_pools pool LEFT JOIN base_products p ON p.id=pool.base_product_id LEFT JOIN pool_usage_snapshots s ON s.pool_id=pool.id WHERE pool.agent_id IN (:scope)";
      String cols="pool.id pool_id,pool.pool_name,pool.package_code,p.name product_name,pool.package_capacity,pool.capacity_unit,pool.overage_exempt,pool.status status_text,COALESCE(s.total_cards,0) total_cards,COALESCE(s.activated_cards,0) activated_cards,COALESCE(s.total_capacity_mb,0) total_capacity_mb,COALESCE(s.actual_capacity_mb,0) actual_capacity_mb,COALESCE(s.topup_capacity_mb,0) topup_capacity_mb,COALESCE(s.used_capacity_mb,0) used_capacity_mb,COALESCE(s.remaining_capacity_mb,0) remaining_capacity_mb,s.computed_at,s.month";
      if(!code.equals("pool.list")){
        a.put("pool",id(b.get("pool_id")));from+=" AND pool.id=:pool";
        if(db.count("SELECT COUNT(*) "+from,a)==0)throw OpenQueryController.fail(40401,"流量池不存在");
        if(code.equals("pool.members"))return pagination(FROM+" AND sc.agent_pool_id=:pool",COLS,"sc.id DESC",a,b,r->pick(card(r),"iccid","msisdn","status","status_text","lifecycle","communication_status","communication_status_text","cycle_capacity","cycle_used","cycle_remaining"));
      }else if(!str(b.get("status")).isBlank()){a.put("poolStatus",str(b.get("status")).equals("normal")?"正常":"停用");from+=" AND pool.status=:poolStatus";}
      snapshots.refreshStale(db.rows("SELECT pool.id "+from,a).stream().map(r->id(r.get("id"))).toList());
      if(code.equals("pool.usage")){
        var result=pool(db.rows("SELECT "+cols+from,a).getFirst());
        result.put("closed_cards",db.count("SELECT COUNT(*) FROM cards WHERE agent_pool_id=:pool AND deleted_at IS NULL AND communication_status='关闭'",a));
        return result;
      }
      return pagination(from,cols,"pool.id DESC",a,b,this::pool);
    }
    if(code.equals("package.list")){
      String from=" FROM agent_products ap JOIN base_products p ON p.id=ap.base_product_id WHERE ap.agent_id IN (:scope) AND ap.status='有效'";
      if(!str(b.get("carrier_type")).isBlank()){a.put("carrier",str(b.get("carrier_type")));from+=" AND (p.carrier_type=:carrier OR p.carrier_type=CASE :carrier WHEN 'cmcc' THEN '中国移动' WHEN 'cucc' THEN '中国联通' WHEN 'ctcc' THEN '中国电信' WHEN 'cbn' THEN '中国广电' END)";}
      if(db.count("SELECT COUNT(*) "+from,a)==0){
        var parentScope=db.rows("SELECT a.id FROM agents child JOIN agents parent ON parent.id=child.parent_id JOIN agents a ON (a.id=parent.id OR a.path LIKE CONCAT(parent.path,'/%')) WHERE child.id=:id AND a.deleted_at IS NULL",a).stream().map(r->id(r.get("id"))).toList();
        if(!parentScope.isEmpty())a.put("scope",parentScope);
      }
      return pagination(from,"ap.id package_id,p.id base_product_id,p.name package_name,p.carrier_type,p.traffic_property,p.billing_mode,p.sharing_type,p.package_capacity,p.capacity_unit,p.service_cycle,ap.price min_price","ap.id DESC",a,b,r->{String kind=carrier(r.get("carrier_type"));r.put("carrier_type",kind);r.put("carrier_type_text",carrierLabel(kind));for(String k:List.of("traffic_property","billing_mode","sharing_type"))r.put(k+"_text",r.get(k));r.put("tiers",db.rows("SELECT cycles,distributor_price price,topup_price,keep_number_price FROM agent_product_favorable_prices WHERE agent_product_id=:id ORDER BY cycles",Map.of("id",r.get("package_id"))));return r;});
    }
    throw OpenQueryController.fail(40301,"接口未授权");
  }
  private Map<String,Object> pool(Map<String,Object> r){
    r.put("status","正常".equals(r.get("status_text"))?"normal":"paused");
    for(String k:List.of("total","actual","topup","used","remaining"))r.put(k+"_capacity",r.get(k+"_capacity_mb"));
    double cap=num(r.get("actual_capacity_mb"))+num(r.get("topup_capacity_mb")),used=num(r.get("used_capacity_mb"));
    r.put("capacity_mb",cap);r.put("used_percent",cap>0?used/cap*100:0);r.put("usage_percent",r.get("used_percent"));r.put("is_overage",used>cap);r.put("closed_cards",0);r.put("data_update_time",r.get("computed_at"));return r;
  }
}
