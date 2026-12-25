package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.stereotype.Service;

/** Routing is based on BOTH account type and explicitly configured supplier protocol. */
@Service
public class CarrierGateway {
  private final Db db;private final CmccClient cmcc;private final CtClient ct;private final LegacySupplierClient suppliers;private final CmccQueryPersistence persistence;private final ObjectMapper json;private final org.springframework.transaction.support.TransactionTemplate tx;
  private final ExternalApiCategories categories;
  private YiranCmClient yiranCm;
  private KqlExClient kqlEx;

  @org.springframework.beans.factory.annotation.Autowired
  void kqlEx(KqlExClient client) { this.kqlEx = client; }

  @org.springframework.beans.factory.annotation.Autowired
  void yiranCm(YiranCmClient client) { this.yiranCm = client; }
  public CarrierGateway(Db db,CmccClient cmcc,CtClient ct,LegacySupplierClient suppliers,CmccQueryPersistence persistence,ObjectMapper json,org.springframework.transaction.PlatformTransactionManager manager){this(db,cmcc,ct,suppliers,persistence,json,manager,new ExternalApiCategories(db,new Audit(db)));}
  @org.springframework.beans.factory.annotation.Autowired
  public CarrierGateway(Db db,CmccClient cmcc,CtClient ct,LegacySupplierClient suppliers,CmccQueryPersistence persistence,ObjectMapper json,org.springframework.transaction.PlatformTransactionManager manager,ExternalApiCategories categories){this.db=db;this.cmcc=cmcc;this.ct=ct;this.suppliers=suppliers;this.persistence=persistence;this.json=json;this.tx=new org.springframework.transaction.support.TransactionTemplate(manager);this.categories=categories;}
  Map<String,Object> account(long id){
    var row=categories.resolve(db.one("SELECT * FROM carrier_accounts WHERE id=:id",Map.of("id",id)));
    if(Values.id(row,"status")!=1||Values.id(row,"api_enabled")!=1)throw Api.conflict("账户未启用或 API 已停用");
    String type=Objects.toString(row.get("account_type"),"运营商API");
    if (KqlExClient.CODE.equals(row.get("api_adapter")) && third(row)) {
      if (kqlEx == null) throw Api.conflict("康琪乐EX 客户端未配置");
      kqlEx.requireConfiguration();
    } else if (YiranCmClient.CODE.equals(row.get("api_adapter")) && third(row)) {
      if (yiranCm == null) throw Api.conflict("意然CM 客户端未配置");
      yiranCm.requireConfiguration();
    } else if (type.equals("第三方API")) {
      if (!LegacySupplierClient.ADAPTERS.contains(Objects.toString(row.get("api_adapter"), "")))
        throw Api.conflict("请配置第三方 API 协议");
      LegacySupplierClient.base(row);
    } else if(!type.equals("运营商API")||!Set.of("移动","电信").contains(carrier(row)))throw Api.conflict("此账户未接入直连协议");
    return row;
  }
  static String carrier(Map<String,Object> r){return CarrierContracts.normalizeCarrierType(Objects.toString(r.get("carrier_type"),""));}
  static boolean third(Map<String,Object> r){return "第三方API".equals(r.get("account_type"));}
  static boolean tokenSupported(Map<String,Object> r){return !third(r)&&carrier(r).equals("移动")&&"appid_password".equals(r.get("auth_method"));}
  CmccClient.Account credentials(Map<String,Object> row){
    long id=Values.id(row,"id");int rate=20,concurrency=10;var seen=new HashSet<String>();
    for(var r:db.rows("SELECT rule_key,rule_value,status FROM api_call_rules WHERE carrier_account_id=:id AND rule_key IN ('rate_limit','batch_query_concurrency')",Map.of("id",id))){String k=r.get("rule_key").toString();if(!seen.add(k))throw Api.conflict("存在重复接口规则");if(Values.id(r,"status")!=1)continue;int n=(int)Values.integer(r.get("rule_value"),"接口规则",0,1000000);if(k.equals("rate_limit"))rate=n;else concurrency=Math.max(1,n);}
    String method=Objects.toString(row.get("auth_method"),"appid_password");String app=text(row,"api_app_code"),password=text(row,"api_password"),ak=text(row,"api_access_key"),sk=text(row,"api_secret_key");
    if (third(row) && KqlExClient.CODE.equals(row.get("api_adapter")))
      return new CmccClient.Account(id,"ak_sk","","","","",rate == 0 ? 20 : Math.min(rate,20),Math.min(concurrency,384));
    if (third(row) && YiranCmClient.CODE.equals(row.get("api_adapter")))
      return new CmccClient.Account(id,"ak_sk","","","","",Math.min(rate,10000),Math.min(concurrency,384));
    if(!Set.of("ak_sk","appid_password").contains(method))throw Api.bad("不支持的鉴权方式");
    if((method.equals("ak_sk")?ak.isBlank()||sk.isBlank():app.isBlank()||password.isBlank()))throw Api.bad("账户鉴权信息不完整");
    return new CmccClient.Account(id,method,app,password,ak,sk,Math.min(rate,10000),Math.min(concurrency,384));
  }
  public List<?> catalog(long id){var r=categories.resolve(db.one("SELECT * FROM carrier_accounts WHERE id=:id",Map.of("id",id)));if(third(r))return List.of();return CarrierEndpointCatalog.all(carrier(r));}
  public List<String> modes(long id){
    var r=categories.resolve(db.one("SELECT * FROM carrier_accounts WHERE id=:id",Map.of("id",id)));
    if (third(r) && KqlExClient.CODE.equals(r.get("api_adapter"))) return KqlExClient.MODES;
    if (third(r) && YiranCmClient.CODE.equals(r.get("api_adapter"))) return YiranCmClient.MODES;
    if(third(r)&&YixiClient.CODE.equals(r.get("api_adapter")))return List.of("info","status","usage","both","details","package","daily","monthly");
    if(third(r))return "SUNMAO".equals(r.get("api_adapter"))?List.of("info","status"):List.of("info","status","usage","both","details");
    if(carrier(r).equals("移动"))return List.of("info","status","usage","both","details","package","group","apn","pcc","communication","frozen","monthly","daily","imei");
    if(carrier(r).equals("电信"))return List.of("info","status","usage","both","details","package","group","apn","communication","monthly","daily","imei");
    return List.of();
  }
  public CarrierResponse raw(long id,String key,Map<String,Object> params,CarrierContracts.Context context){
    var row=account(id);if(third(row))throw Api.conflict("第三方账户请使用对应协议的卡资料、流量及状态查询");
    var spec=CarrierEndpointCatalog.require(key);if(!spec.carrier().equals(carrier(row)))throw Api.bad("接口与账户运营商不匹配");
    var p=new LinkedHashMap<>(params);if(spec.parameters().contains("custNbr")&&!p.containsKey("custNbr")&&!text(row,"cust_nbr").isBlank())p.put("custNbr",text(row,"cust_nbr"));
    var a=credentials(row);return carrier(row).equals("移动")?cmcc.raw(a,spec,p,context):ct.raw(a,spec,p,context);
  }
  public Object supplierCatalog(Actor actor,long id,String kind,int page){
    actor.require("carrier-accounts","edit");
    var row=account(id);
    if(!third(row)||!YixiClient.CODE.equals(row.get("api_adapter")))throw Api.bad("当前账户不支持伊息目录查询");
    if(!Set.of("packages","pools","cards").contains(kind)||page<0||page>999999)throw Api.bad("目录查询参数错误");
    var r=suppliers.query(credentials(row),row,kind,null,"",Map.of("pageIndex",page),CarrierContracts.Context.manual());
    check(r);
    Object result=r.result();
    if(kind.equals("packages")||kind.equals("pools")){
      var normalized=new ArrayList<Map<String,Object>>();
      for(var entry:CarrierReadings.rows(result)){
        var item=new LinkedHashMap<String,Object>(entry);
        if(kind.equals("packages")){
          Object flow=item.get("flow");
          if(flow!=null&&!flow.toString().isBlank())item.put("capacity_mb",CarrierReadings.mb(flow,new java.math.BigDecimal("1048576")));
        }else{
          if("-1".equals(Objects.toString(item.get("flow_quota"),"")))item.put("unlimited",true);
          else item.put("capacity_mb",CarrierReadings.mb(item.get("flow_quota"),new java.math.BigDecimal("1048576")));
          item.put("usage_mb",CarrierReadings.mb(item.get("flow_use"),new java.math.BigDecimal("1048576")));
        }
        normalized.add(item);
      }
      result=normalized;
    }
    snapshot(id,"","supplier_"+kind+(kind.equals("cards")?"_"+page:""),result);
    return Api.ok(result);
  }
  public Object kqlPreview(Actor actor, long id, Map<String,Object> body) {
    actor.require("carrier-accounts","edit");
    Values.only(body, Set.of("endpoint", "parameters"));
    var row = account(id);
    if (!third(row) || !KqlExClient.CODE.equals(row.get("api_adapter")))
      throw Api.bad("当前账户不支持康琪乐EX接口");
    String endpoint = Values.text(body, "endpoint", 80, true);
    if (!(body.get("parameters") instanceof Map<?,?> raw)) throw Api.bad("请求参数须为JSON对象");
    var parameters = new LinkedHashMap<String,Object>();
    raw.forEach((k,v) -> parameters.put(k.toString(),v));
    var response = kqlEx.preview(credentials(row), endpoint, parameters);
    check(response);
    return Api.ok(response.result());
  }
  public Object supplierPreview(Actor actor,long id,Map<String,Object> body){
    actor.require("carrier-accounts","edit");Values.only(body,Set.of("iccid"));
    var row=account(id);
    if (!third(row) || !Set.of(YixiClient.CODE, YiranCmClient.CODE, KqlExClient.CODE).contains(Objects.toString(row.get("api_adapter"), "")))
      throw Api.bad("当前外部分类不支持单卡预览");
    String iccid=Values.text(body,"iccid",20,true);
    if(!CarrierJobs.validIccid(row,iccid))throw Api.bad("ICCID格式错误");
    var result=queryOne(actor,id,iccid,"details",Map.of(),false,CarrierContracts.Context.manual(),Set.of(),()->{});
    return Api.ok(Map.of("iccid",iccid,"reading",result.reading(),"errors",result.errors(),"synced",false));
  }
  public record Reading(Map<String,Object> reading,Map<String,String> errors,Set<String> completed,boolean retryable,boolean synced) {}
  static boolean poolSyncSupported(Map<String,Object> row){return third(row)?YixiClient.CODE.equals(row.get("api_adapter")):"运营商API".equals(row.get("account_type")) && Set.of("CMCC","CMTE").contains(Objects.toString(row.get("external_api_handler"),""));}
  void requirePoolSync(long id){var row=account(id);if(!poolSyncSupported(row))throw Api.conflict("该账户外部分类尚未接入流量池同步");credentials(row);}
  private Reading syncPools(long id,CarrierContracts.Context context,Runnable guard){
    var row=account(id);requirePoolSync(id);
    List<Map<String,Object>> pools;
    Map<String,String> errors;
    boolean retry;
    Object remote;
    if(third(row)){
      var response=suppliers.query(credentials(row),row,"pools",null,"",Map.of(),context);check(response);
      pools=CarrierPoolReadings.yixi(response.result());errors=Map.of();retry=false;remote=response.result();
    } else {
      var result=new CarrierDirectPools((key,params)->raw(id,key,params,context),()->tx.executeWithoutResult(s->guard.run())).fetch(text(row,"external_api_handler"));
      pools=result.rows();errors=result.errors();retry=result.retryable();remote=pools;
    }
    var result=tx.execute(s->{
      guard.run();
      db.one("SELECT id FROM carrier_accounts WHERE id=:id FOR UPDATE",Map.of("id",id));
      var current=account(id);
      if(!Objects.equals(row.get("external_api_category"),current.get("external_api_category"))||!Objects.equals(row.get("external_api_handler"),current.get("external_api_handler")))throw Api.conflict("账户外部分类已变更，请重新同步");
      var counts=new LinkedHashMap<>(CarrierPoolReadings.save(db,current,pools));
      counts.put("missing",pools.stream().filter(p->"missing".equals(p.get("remote_sync_state"))).count());
      counts.put("partial",pools.stream().filter(p->"partial".equals(p.get("remote_sync_state"))).count());
      snapshot(id,"","supplier_pools",remote);
      return counts;
    });
    return new Reading(result,errors,Set.of("pool_sync"),retry,true);
  }
  Reading queryOne(Actor actor,long id,String iccid,String mode,Map<String,Object> params,boolean sync,CarrierContracts.Context context,Set<String> completed,Runnable guard){
    if(mode.equals("pool_sync"))return syncPools(id,context,guard);
    var accountRow=account(id);
    if(mode.equals("status_incremental"))return incrementalStatus(actor,id,context,guard);
    if(mode.equals("group")&&!third(accountRow)&&carrier(accountRow).equals("电信")){
      if(!sync||!iccid.isEmpty())throw Api.bad("电信群组同步须使用账户级任务");
      return telecomGroups(id,context,guard);
    }
    var row=accountRow;if(mode.equals("token")&&!tokenSupported(row))throw Api.bad("该账户协议不支持移动 Token 维护");var a=credentials(row);var reading=new LinkedHashMap<String,Object>();var errors=new LinkedHashMap<String,String>();var done=new HashSet<>(completed);boolean retry=false,saved=false;
    String msisdn=db.rows("SELECT c.msisdn FROM cards c WHERE c.iccid=:iccid AND c.deleted_at IS NULL AND EXISTS(SELECT 1 FROM sim_card_inventories i WHERE i.card_id=c.id AND i.carrier_account_id=:account)",Map.of("iccid",iccid,"account",id)).stream().findFirst().map(r->text(r,"msisdn")).orElse("");
    for(String op:effectiveOperations(row,mode)){
      if(done.contains(op))continue;
      try{
        Map<String,Object> fields;Object snapshot=null;
        Object yiranStatusQueryStarted = sync && third(row) && YiranCmClient.CODE.equals(row.get("api_adapter"))
            && Set.of("status", "basic_status").contains(op)
            ? db.one("SELECT NOW(6) AS started", Map.of()).get("started") : null;
        if(op.equals("token")){cmcc.maintainToken(a,context);fields=Map.of();}
        else if(mode.startsWith("endpoint:")){
          var r=raw(id,mode.substring(9),params,context);check(r);snapshot=r.result();fields=Map.of();
        } else if (third(row) && KqlExClient.CODE.equals(row.get("api_adapter"))) {
          var response = kqlEx.query(a, op, iccid, context);
          check(response);
          snapshot = response.result();
          fields = CarrierReadings.parse(KqlExClient.CODE, op, snapshot, iccid);
        } else if (third(row) && YiranCmClient.CODE.equals(row.get("api_adapter"))) {
          var response = yiranCm.query(a, op, iccid, context);
          check(response);
          snapshot = response.result();
          fields = CarrierReadings.parse(YiranCmClient.CODE, op, snapshot, iccid);
        }else if(third(row)){
          var r=YixiClient.CODE.equals(row.get("api_adapter"))?suppliers.query(a,row,op,iccid,msisdn,params,context):suppliers.query(a,row,op,iccid,msisdn,context);check(r);snapshot=r.result();fields=CarrierReadings.parse(text(row,"api_adapter"),op,r.result(),iccid);
        }else if(carrier(row).equals("移动")&&Set.of("identity","basic","status","usage").contains(op)){
          fields=switch(op){case "identity"->cmcc.identity(a,iccid,context);case "basic"->cmcc.basic(a,iccid,context);case "status"->cmcc.status(a,iccid,context);default->cmcc.usage(a,iccid,context);};
        }else{
          boolean mobile=carrier(row).equals("移动");String code=endpoint(mobile,op);
          var spec=CarrierEndpointCatalog.require(code);var p=new LinkedHashMap<String,Object>();
          if(spec.parameters().contains("iccid"))p.put("iccid",iccid);
          if(spec.parameters().contains("msisdn")){if(msisdn.isBlank())throw Api.bad("该查询需要先补全手机号");p.put("msisdn",msisdn);}
          if(op.equals("monthly")||op.equals("daily")){
            var day=java.time.LocalDate.now(CmccClient.ZONE).minusDays(1);String date=op.equals("monthly")?java.time.YearMonth.now(CmccClient.ZONE).minusMonths(1).format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM")):day.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
            date=Objects.toString(params.getOrDefault("date",date));
            if(mobile){p.put("iccids",iccid);p.put("queryDate",date);}else{if(msisdn.isBlank())throw Api.bad("历史流量查询需要手机号");p.put("msisdnList",List.of(msisdn));p.put(op.equals("monthly")?"month":"date",date);}
          }
          var r=raw(id,code,p,context);check(r);snapshot=r.result();
          if(!mobile&&Set.of("info","status","usage").contains(op))fields=CarrierReadings.parse("CT",op,r.result(),iccid);
          else if(op.equals("imei"))fields=CarrierReadings.terminalImei(mobile,r.result(),iccid);
          else if(op.equals("group"))fields=mobile?mobileGroup(r.result()):mapText(r.result(),Map.of("groupName","group_name"));
          else if(Set.of("apn","pcc","communication","frozen").contains(op))fields=CarrierReadings.diagnostic(mobile,op,r.result());
          else if(Set.of("monthly","daily").contains(op))fields=Map.of("history_mb",CarrierReadings.history(mobile,r.result(),iccid,msisdn));
          else fields=Map.of();
        }
        if(mode.equals("fill_info")) {
          var local=db.rows("SELECT msisdn,imsi,open_date,activate_time FROM cards WHERE iccid=:iccid AND deleted_at IS NULL",Map.of("iccid",iccid));
          if(!local.isEmpty()){var filtered=new LinkedHashMap<String,Object>(fields);filtered.keySet().removeIf(k->local.getFirst().get(k)!=null&&!local.getFirst().get(k).toString().isBlank());fields=filtered;}
        }
        reading.putAll(fields);
        if(snapshot!=null)reading.put("remote_"+op,snapshot);
        // Commit each successful operation immediately. A later flow failure cannot discard identity/status.
        if(fields.get("msisdn")!=null)msisdn=fields.get("msisdn").toString();
        if(sync){Object remote=snapshot;var data=fields;
          saved|=Boolean.TRUE.equals(tx.execute(s->{guard.run();boolean wrote=false;
            if(remote!=null){snapshot(id,iccid,mode.startsWith("endpoint:")?mode.substring(9):op,remote);wrote=true;}
            if(data.containsKey("history_mb"))wrote|=saveHistory(id,iccid,op,params,data.get("history_mb"));
            var currentData = data;
            if (yiranStatusQueryStarted != null && data.containsKey("carrier_card_status")
                && db.rows("""
                    SELECT CAST(COALESCE(c.yiran_cm_callback_applied_at>=:started, 0) AS SIGNED) AS changed
                    FROM cards c WHERE c.iccid=:iccid AND c.deleted_at IS NULL
                      AND EXISTS (SELECT 1 FROM sim_card_inventories i
                        WHERE i.card_id=c.id AND i.carrier_account_id=:account) FOR UPDATE
                    """, Map.of("account", id, "iccid", iccid, "started", yiranStatusQueryStarted)).stream().anyMatch(card -> Values.id(card, "changed") == 1)) {
              currentData = new LinkedHashMap<>(data);
              currentData.remove("carrier_card_status");
              currentData.remove("carrier_status_code");
            }
            if(!currentData.isEmpty()&&!currentData.containsKey("history_mb"))wrote|=persistence.apply(actor,id,iccid,mode.equals("fill_info")?"fill_info":"details",currentData,true);return wrote;}));}
        done.add(op);
      }catch(BaseCarrierClient.CarrierFailure e){errors.put(op,e.error.name()+"（"+e.vendorCode+"）");boolean temporary=Set.of(CarrierResponse.Error.RATE_LIMITED,CarrierResponse.Error.TRANSPORT,CarrierResponse.Error.UPSTREAM,CarrierResponse.Error.CIRCUIT_OPEN).contains(e.error);retry|=temporary;if(!temporary)done.add(op);}
      catch(Api.Failure e){errors.put(op,e.getMessage());done.add(op);}
    }
    return new Reading(reading,errors,done,retry,saved);
  }
  private static final String ACCOUNT_ACTIVE_CARD = """
      c.deleted_at IS NULL AND COALESCE(c.status,'') NOT IN ('cancelled','已销户','已销卡')
      AND EXISTS(SELECT 1 FROM sim_card_inventories i WHERE i.card_id=c.id AND i.carrier_account_id=:account)
      """;

  private Reading incrementalStatus(Actor actor,long account,CarrierContracts.Context context,Runnable guard){
    var today=java.time.LocalDate.now(CmccClient.ZONE);
    // Re-read yesterday to cover midnight and short interruptions; timestamps prevent stale overwrites.
    int written=0;
    for(var day:List.of(today.minusDays(1),today)){
      boolean finished=false;
      for(int page=1;page<=10000;page++){
        tx.executeWithoutResult(s->guard.run());
        var response=raw(account,"cmcc.CMIOT_API23E00",Map.of(
            "change_date",day.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE),
            "card_status","-1","pageSize",50,"startNum",page),context);
        check(response);
        if(Set.of("14000","14008").contains(response.status())){finished=true;break;}
        if(response.result() instanceof List<?> rows&&rows.isEmpty()){finished=true;break;}
        var result=LegacySupplierClient.first(response.result());
        var changes=requiredRows(result,"cardList");
        written+=Objects.requireNonNull(tx.execute(s->{
          guard.run();
          int count=0;
          for(var change:changes){
            String number=text(change,"msisdn").trim();
            if(number.isEmpty())continue;
            Map<String,Object> fields;
            try{fields=CmccClient.statusFields(change,"statusChgTime");}
            catch(BaseCarrierClient.CarrierFailure e){continue;}
            if(fields.get("carrier_status_changed_at")==null)continue;
            var matches=db.rows("""
                SELECT c.iccid,CAST((c.carrier_status_changed_at IS NULL OR c.carrier_status_changed_at<:changed
                  OR (c.carrier_status_changed_at=:changed AND NULLIF(TRIM(c.carrier_card_status),'') IS NULL)) AS SIGNED) AS fresh
                FROM cards c WHERE
                """+ACCOUNT_ACTIVE_CARD+" AND c.msisdn=:number FOR UPDATE",
                Map.of("account",account,"number",number,"changed",fields.get("carrier_status_changed_at")));
            if(matches.size()==1&&Values.id(matches.getFirst(),"fresh")==1
                &&persistence.apply(actor,account,text(matches.getFirst(),"iccid"),"status_incremental",fields,true))count++;
          }
          return count;
        }));
        if(changes.isEmpty()||"Y".equals(text(result,"flag"))){finished=true;break;}
      }
      if(!finished)throw Api.conflict("移动状态增量超过分页上限");
    }
    return new Reading(Map.of("updated",written),Map.of(),Set.of("status_incremental"),false,true);
  }

  private Reading telecomGroups(long account,CarrierContracts.Context context,Runnable guard){
    var response=raw(account,"ct.CQ013",Map.of(),context);
    check(response);
    var groups=new TreeMap<String,String>();
    for(var customer:requiredRows(LegacySupplierClient.first(response.result()),"custInfoList"))
      for(var group:requiredRows(customer,"groupInfoList")){
        String parent=text(group,"pGroupId").trim();
        if(parent.isEmpty()||parent.equals("0"))continue;
        String id=text(group,"groupId").trim(), name=text(group,"groupName").trim();
        if(id.isEmpty()||name.isEmpty()||name.length()>128)throw Api.bad("电信业务群组字段不完整");
        groups.putIfAbsent(id,name);
      }
    if(groups.isEmpty())return new Reading(Map.of("groups",0,"updated",0),Map.of(),Set.of("group"),false,false);
    var memberships=new HashMap<String,String>();
    for(var group:groups.entrySet()){
      String cursor="";
      var seen=new HashSet<String>();
      do{
        tx.executeWithoutResult(s->guard.run());
        var args=new LinkedHashMap<String,Object>(Map.of("groupId",group.getKey(),"pageSize",5000));
        if(!cursor.isEmpty())args.put("startQueryId",cursor);
        var page=raw(account,"ct.CQ004",args,context);
        check(page);
        var result=LegacySupplierClient.first(page.result());
        if(!(result.get("msisdnList") instanceof List<?> members))throw Api.bad("电信群组成员响应格式异常");
        for(var number:members){
          String msisdn=Objects.toString(number,"").trim();
          if(!msisdn.matches("[0-9]{6,20}"))throw Api.bad("电信群组成员号码格式异常");
          memberships.putIfAbsent(msisdn,group.getValue());
        }
        cursor=text(result,"nextQueryId").trim();
        if(!cursor.isEmpty()&&(!seen.add(cursor)||seen.size()>10000||members.isEmpty()))
          throw Api.bad("电信群组成员分页未完整返回");
      }while(!cursor.isEmpty());
    }
    var count=tx.execute(s->{
      guard.run();
      var cards=db.rows("SELECT c.id,c.msisdn,c.group_name FROM cards c WHERE "+ACCOUNT_ACTIVE_CARD
          +" AND NULLIF(TRIM(c.msisdn),'') IS NOT NULL FOR UPDATE",Map.of("account",account));
      int updated=0;
      for(var card:cards){
        String group=memberships.getOrDefault(text(card,"msisdn").trim(),"");
        boolean changed=!group.equals(text(card,"group_name"));
        db.update("UPDATE cards SET carrier_group_checked_at=NOW(6)"
            +(changed?",group_name=:group,updated_at=NOW(6)":"")+" WHERE id=:id",
            Map.of("group",group,"id",Values.id(card,"id")));
        if(changed)updated++;
      }
      return updated;
    });
    return new Reading(Map.of("groups",groups.size(),"members",memberships.size(),"updated",count),Map.of(),Set.of("group"),false,true);
  }

  private static List<Map<String,Object>> requiredRows(Map<String,Object> result,String key){
    if(!(result.get(key) instanceof List<?> rows)||rows.stream().anyMatch(row->!(row instanceof Map<?,?>)))
      throw Api.bad("运营商响应缺少有效的 "+key);
    return CarrierReadings.rows(rows);
  }

  List<String> operations(String mode){
    if(Set.of("pool_sync","status_incremental").contains(mode))return List.of(mode);
    if(mode.equals("token"))return List.of("token");
    if(mode.startsWith("endpoint:")){var s=CarrierEndpointCatalog.require(mode.substring(9));if(!s.readOnly())throw Api.bad("写操作不能加入查询任务");return List.of(mode);}
    return switch(mode){case "info","fill_info"->List.of("identity","basic");case "details"->List.of("identity","basic","status","usage","package");case "both"->List.of("status","usage");case "status","usage","package","group","apn","pcc","communication","frozen","monthly","daily","imei"->List.of(mode);default->throw Api.bad("未知查询类型");};
  }
  // For supplier/CT identity and basic share the same info operation, so no duplicate network calls.
  List<String> effectiveOperations(Map<String,Object> row,String mode){
    if (third(row) && KqlExClient.CODE.equals(row.get("api_adapter")) && mode.equals("details"))
      return List.of("basic_status", "usage");
    if (third(row) && YiranCmClient.CODE.equals(row.get("api_adapter")) && mode.equals("details"))
      return List.of("basic_status", "usage");
    if(third(row)&&YixiClient.CODE.equals(row.get("api_adapter"))) {
      if(mode.equals("details"))return List.of("info","status","usage"); // getSIMInfo already includes the supplier package.
      return operations(mode).stream().filter(k->!k.equals("basic")).map(k->k.equals("identity")?"info":k).toList();
    }
    if (!third(row) && mode.equals("details")) {
      return carrier(row).equals("电信")
          ? List.of("info", "status", "usage", "package", "imei")
          : List.of("identity", "basic", "status", "usage", "package", "imei");
    }
    if(third(row)||carrier(row).equals("电信"))return operations(mode).stream().filter(k->!k.equals("basic")&&!(third(row)&&k.equals("package"))).map(k->k.equals("identity")?"info":k).toList();
    return operations(mode);
  }
  private static String endpoint(boolean mobile,String op){return (mobile?"cmcc.":"ct.")+switch(op){
    case "identity","basic","info"->mobile?"CMIOT_API25S05":"CQ001";
    case "status"->mobile?"CMIOT_API_2C0005":"LC001";
    case "usage"->mobile?"CMIOT_API23U12":"UQ001";
    case "package"->mobile?"CMIOT_API_2C0014":"PM002";
    case "imei"->mobile?"CMIOT_API_2C0092":"CQ009";
    case "group"->mobile?"CMIOT_API23E02":"CQ013";
    case "apn","pcc"->mobile?"CMIOT_API23M45":"CQ001";
    case "communication"->mobile?"CMIOT_API25M16":"CM001";
    case "frozen"->{if(!mobile)throw Api.conflict("电信没有移动沉默期接口");yield "CMIOT_API_2C0095";}
    case "monthly"->mobile?"CMIOT_API25U03":"UQ017";
    case "daily"->mobile?"CMIOT_API25U01":"UQ016";
    default->throw Api.conflict("此查询尚无协议实现");};}
  private boolean saveHistory(long account,String iccid,String op,Map<String,Object> params,Object amount){
    boolean month=op.equals("monthly");String table=month?"card_monthly_usage":"card_daily_usage",column=month?"usage_month":"usage_date";
    var p=Map.<String,Object>of("account",account,"iccid",iccid,"period",params.get("date"),"amount",amount);
    return db.update("INSERT INTO "+table+"(iccid,agent_id,"+column+",flow_used_mb,source,collected_at) SELECT c.iccid,COALESCE(c.agent_id,0),:period,:amount,'carrier',DATE_FORMAT(NOW(),'%Y-%m-%d %H:%i:%s') FROM cards c WHERE c.iccid=:iccid AND c.deleted_at IS NULL AND EXISTS(SELECT 1 FROM sim_card_inventories i WHERE i.card_id=c.id AND i.carrier_account_id=:account) ON DUPLICATE KEY UPDATE flow_used_mb=:amount,collected_at=DATE_FORMAT(NOW(),'%Y-%m-%d %H:%i:%s'),updated_at=NOW(6)",p)>0;
  }
  private void snapshot(long account,String iccid,String key,Object result){db.update("INSERT INTO carrier_remote_snapshots(account_id,iccid,endpoint_key,payload) VALUES(:account,:iccid,:key,:payload) ON DUPLICATE KEY UPDATE payload=:payload,received_at=NOW(6)",Map.of("account",account,"iccid",iccid,"key",key,"payload",encode(result,2_000_000)));}
  private String encode(Object o,int max){try{String s=json.writeValueAsString(o);if(s.length()>max)throw BaseCarrierClient.failure("响应超出字段存储范围","invalid_result");return s;}catch(com.fasterxml.jackson.core.JsonProcessingException e){throw BaseCarrierClient.failure("响应序列化失败","invalid_result");}}
  private static Map<String,Object> mapText(Object raw,Map<String,String> names){var r=LegacySupplierClient.first(raw);var out=new HashMap<String,Object>();names.forEach((k,v)->{if(r.get(k)!=null)out.put(v,r.get(k).toString());});return out;}
  static Map<String,Object> mobileGroup(Object raw){
    var row=LegacySupplierClient.first(raw);
    if(!(row.get("groupList") instanceof List<?> groups)||groups.isEmpty()||!(groups.getFirst() instanceof Map<?,?> group))return Map.of();
    for(String key:List.of("offeringName","groupName","groupId")){
      String value=Objects.toString(group.get(key),"").trim();
      if(!value.isEmpty())return Map.of("group_name",value);
    }
    return Map.of();
  }
  static void check(CarrierResponse r){if(r.error()!=CarrierResponse.Error.NONE)throw new BaseCarrierClient.CarrierFailure("运营商查询失败",r.status(),r.error());}
  static String text(Map<String,Object> r,String k){return Objects.toString(r.get(k),"");}
}
