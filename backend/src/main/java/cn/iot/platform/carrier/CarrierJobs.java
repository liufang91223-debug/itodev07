package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Durable at-least-once read queue; no network call is held inside a DB transaction. */
@Service
public class CarrierJobs implements AutoCloseable {
  private final Db db;private final CarrierGateway gateway;private final ObjectMapper json;private final TransactionTemplate tx;
  private final ExecutorService workers=Executors.newFixedThreadPool(4);
  private final Set<Long> active=ConcurrentHashMap.newKeySet();
  private final boolean enabled;
  public CarrierJobs(Db db,CarrierGateway gateway,ObjectMapper json,PlatformTransactionManager manager,@Value("${carrier.worker-enabled:true}")boolean enabled){this.db=db;this.gateway=gateway;this.json=json;this.enabled=enabled;tx=new TransactionTemplate(manager);}
  public long create(Actor actor,long account,Map<String,Object> body){
    actor.require("carrier-accounts","edit");Values.only(body,Set.of("query","parameters","iccids","all_cards","sync","request_key"));
    if("status_incremental".equals(body.get("query")))throw Api.bad("增量状态查询由定时规则执行");
    if("pool_sync".equals(body.get("query")))throw Api.bad("请从运营商流量池页面提交同步任务");
    boolean sync=Boolean.TRUE.equals(body.get("sync"));if(sync){actor.require("cards","edit");actor.require("sim-card-inventories","edit");}
    return enqueue(actor.id(),account,body,Objects.toString(body.get("query"),"").startsWith("endpoint:")?3:2);
  }
  long enqueue(long actor,long account,Map<String,Object> body,int priority){
    var accountRow=gateway.account(account);String mode=Values.text(body,"query",80,true);gateway.operations(mode);
    if(mode.equals("token")&&!CarrierGateway.tokenSupported(accountRow))throw Api.bad("只有移动直连 AppID/Password 账户支持此 Token 维护任务");
    if(mode.equals("pool_sync"))gateway.requirePoolSync(account);
    if(!mode.startsWith("endpoint:")&&!Set.of("token","fill_info","pool_sync","status_incremental").contains(mode)&&!gateway.modes(account).contains(mode))throw Api.bad("该账户协议不支持此查询");
    if(body.containsKey("sync")&&!(body.get("sync") instanceof Boolean))throw Api.bad("sync 必须为布尔值");
    if(body.containsKey("all_cards")&&!(body.get("all_cards") instanceof Boolean))throw Api.bad("all_cards 必须为布尔值");
    var params=new LinkedHashMap<>(parameters(body.get("parameters")));
    if(Set.of("monthly","daily").contains(mode)&&!params.containsKey("date"))params.put("date",mode.equals("monthly")?java.time.YearMonth.now(CmccClient.ZONE).minusMonths(1).format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM")):java.time.LocalDate.now(CmccClient.ZONE).minusDays(1).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE));
    if(mode.startsWith("endpoint:")){
      var spec=CarrierEndpointCatalog.require(mode.substring(9));var row=gateway.account(account);
      if(CarrierGateway.third(row)||!spec.carrier().equals(CarrierGateway.carrier(row)))throw Api.bad("接口与账户协议不匹配");
      // Validation occurs before enqueue as well as before dispatch.
      var p=new LinkedHashMap<>(params);if(spec.parameters().contains("custNbr")&&!p.containsKey("custNbr")&&!CarrierGateway.text(row,"cust_nbr").isBlank())p.put("custNbr",CarrierGateway.text(row,"cust_nbr"));
      CarrierEndpointCatalog.validate(spec,p,CarrierGateway.text(row,"auth_method"));
      if(Boolean.TRUE.equals(body.get("all_cards")))throw Api.bad("单接口调试请明确提供接口号码参数");
    }
    String key=Values.text(body,"request_key",100,true);if(!key.matches("[a-zA-Z0-9:_-]{8,100}"))throw Api.bad("任务幂等标识格式错误");
    boolean accountGroup=mode.equals("group")&&!CarrierGateway.third(accountRow)&&CarrierGateway.carrier(accountRow).equals("电信");
    if(accountGroup&&(!Boolean.TRUE.equals(body.get("all_cards"))||!Boolean.TRUE.equals(body.get("sync"))))throw Api.bad("电信群组同步须选择账户全部卡并同步本地");
    boolean incremental=mode.equals("status_incremental");
    List<String> cards=new ArrayList<>();
    if(!mode.startsWith("endpoint:")&&!Set.of("token","pool_sync").contains(mode)&&!Boolean.TRUE.equals(body.get("all_cards"))){
      if(!(body.get("iccids") instanceof List<?> ids)||ids.isEmpty()||ids.size()>10000)throw Api.bad("每次请选择1至10000张卡，或使用账户全部卡任务");
      for(Object i:ids){if(!(i instanceof String)||!validIccid(accountRow,i.toString()))throw Api.bad("ICCID格式错误");cards.add(i.toString());}
      cards=cards.stream().distinct().toList();
    }
    var selected=cards;
    return Objects.requireNonNull(tx.execute(s->{
      // Stable account row serializes idempotent enqueue, not external HTTP.
      var lockedAccount=db.one("SELECT * FROM carrier_accounts WHERE id=:id FOR UPDATE",Map.of("id",account));
      String lockedCategory=CarrierGateway.text(lockedAccount,"external_api_category");
      if(lockedCategory.isBlank())lockedCategory=ExternalApiCategories.legacyCode(lockedAccount);
      if (!Objects.equals(lockedCategory, accountRow.get("external_api_category")))
        throw Api.conflict("账户外部分类已变更，请刷新后重新提交任务");
      var existing=db.rows("SELECT id FROM carrier_query_jobs WHERE account_id=:account AND request_key=:key",Map.of("account",account,"key",key));
      if(!existing.isEmpty())return Values.id(existing.getFirst(),"id");
      if(mode.equals("pool_sync")){
        var pending=db.rows("SELECT id FROM carrier_query_jobs WHERE account_id=:account AND mode='pool_sync' AND state IN ('queued','running') ORDER BY id LIMIT 1",Map.of("account",account));
        if(!pending.isEmpty())return Values.id(pending.getFirst(),"id");
      }
      long job=db.insert("carrier_query_jobs",Map.of("account_id",account,"request_key",key,"mode",mode,"parameters_json",write(params),"sync_local",Boolean.TRUE.equals(body.get("sync"))?1:0,"priority",priority,"requested_by",actor));
      var p=Map.<String,Object>of("job",job,"account",account,"cards",selected.isEmpty()?List.of(""):selected);
      if(incremental)db.insert("carrier_query_items",Map.of("job_id",job,"iccid",""));
      if(accountGroup||mode.startsWith("endpoint:")||Set.of("token","pool_sync").contains(mode))db.insert("carrier_query_items",Map.of("job_id",job,"iccid",""));
      else{
        String filter=Boolean.TRUE.equals(body.get("all_cards"))?"":" AND c.iccid IN (:cards)";
        if(priority==0)filter+=pollingScope(accountRow,mode);
        boolean activationGap=priority==0 && mode.equals("fill_info") && Boolean.TRUE.equals(params.get("activation_gap"));
        if(activationGap)filter+=activationGapScope();
        else if(mode.equals("fill_info"))filter+=" AND (NULLIF(c.msisdn,'') IS NULL OR NULLIF(c.imsi,'') IS NULL OR c.open_date IS NULL OR c.activate_time IS NULL)";
        int inserted=db.update("INSERT INTO carrier_query_items(job_id,iccid) SELECT :job,c.iccid FROM cards c WHERE c.deleted_at IS NULL AND EXISTS(SELECT 1 FROM sim_card_inventories i WHERE i.card_id=c.id AND i.carrier_account_id=:account)"+filter+(activationGap?" ORDER BY c.id LIMIT 2000":""),p);
        if(priority!=0&&!mode.equals("fill_info")&&(inserted==0||!selected.isEmpty()&&inserted!=selected.size()))throw Api.bad("部分卡号不属于该账户或已删除，请刷新后重试");
      }
      db.update("UPDATE carrier_query_jobs SET total_count=(SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:job) WHERE id=:job",p);
      finish(job);
      return job;
    }));
  }
  static boolean validIccid(Map<String,Object> row,String iccid){
    if (KqlExClient.CODE.equals(row.get("api_adapter"))) return KqlExClient.validIccid(iccid);
    if (YiranCmClient.CODE.equals(row.get("api_adapter"))) return YiranCmClient.validIccid(iccid);
    return iccid.matches(YixiClient.CODE.equals(row.get("api_adapter"))?"[0-9A-Za-z]{18,20}":"[0-9]{18,22}");}
  // Terminal cards never enter automatic polling. Pre-cancelled and unknown states remain eligible.
  // Only the CMCC group endpoint requires an assigned MSISDN; identity filling must still see cards without it.
  private static String pollingScope(Map<String,Object> account,String mode){
    return " AND COALESCE(c.status,'') NOT IN ('cancelled','已销户','已销卡')"
      +(mode.equals("status_incremental")?" AND NULLIF(TRIM(c.msisdn),'') IS NOT NULL AND NULLIF(TRIM(c.carrier_card_status),'') IS NULL":"")
      +(mode.equals("group")&&!CarrierGateway.third(account)&&CarrierGateway.carrier(account).equals("移动")?" AND NULLIF(TRIM(c.msisdn),'') IS NOT NULL":"");
  }
  private static String activationGapScope(){
    return " AND NULLIF(TRIM(c.msisdn),'') IS NOT NULL AND (c.open_date IS NULL OR (TRIM(COALESCE(c.carrier_card_status,''))='已激活' AND c.activate_time IS NULL))";
  }
  public List<Map<String,Object>> list(Actor actor,long account){actor.require("carrier-accounts","view");return db.rows("SELECT j.*, (SELECT COUNT(*) FROM carrier_query_items i WHERE i.job_id=j.id AND i.state IN ('succeeded','partial','failed','cancelled')) processed_count FROM carrier_query_jobs j WHERE j.account_id=:id ORDER BY id DESC LIMIT 50",Map.of("id",account));}
  public Map<String,Object> detail(Actor actor,long account,long job,int page){actor.require("carrier-accounts","view");if(page<1)throw Api.bad("页码错误");var r=db.one("SELECT * FROM carrier_query_jobs WHERE id=:job AND account_id=:account",Map.of("job",job,"account",account));var p=Map.of("job",job,"offset",(long)(page-1)*100);var out=new LinkedHashMap<String,Object>(r);out.put("counts",db.rows("SELECT state,COUNT(*) count FROM carrier_query_items WHERE job_id=:job GROUP BY state",p));out.put("items",db.rows("SELECT * FROM carrier_query_items WHERE job_id=:job ORDER BY id LIMIT 100 OFFSET :offset",p));out.put("page",page);return out;}
  public void cancel(Actor actor,long account,long job){actor.require("carrier-accounts","edit");tx.executeWithoutResult(s->{var p=Map.of("job",job,"account",account);if(db.update("UPDATE carrier_query_jobs SET cancel_requested=1,updated_at=NOW(6) WHERE id=:job AND account_id=:account AND state IN ('queued','running')",p)>0){db.update("UPDATE carrier_query_items SET state='cancelled',updated_at=NOW(6) WHERE job_id=:job AND state IN ('queued','retry')",p);finish(job);}});}
  @Scheduled(fixedDelayString="${carrier.worker-delay-ms:1000}")
  public void dispatch(){if(!enabled)return;try{
    for(var row:db.rows("SELECT j.account_id FROM carrier_query_jobs j WHERE j.state IN ('queued','running') AND j.next_run_at<=NOW(6) AND EXISTS(SELECT 1 FROM carrier_query_items i WHERE i.job_id=j.id AND i.state IN ('queued','retry','running') AND i.next_run_at<=NOW(6)) GROUP BY j.account_id ORDER BY MAX(j.priority) DESC,MIN(j.id) LIMIT 20",Map.of())){
      long account=Values.id(row,"account_id");if(active.size()>=4)break;if(!active.add(account))continue;
      workers.submit(()->{try{work(account);}catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).error("Carrier worker failed: account={}, type={}",account,e.getClass().getSimpleName());}finally{active.remove(account);}});
    }
  }catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).error("Carrier dispatch unavailable: {}",e.getClass().getSimpleName());}}
  void work(long account){
    String owner=UUID.randomUUID().toString();var lease=Map.<String,Object>of("account",account,"owner",owner);
    boolean claimed=Boolean.TRUE.equals(tx.execute(s->{db.update("INSERT IGNORE INTO carrier_account_leases VALUES(:account,:owner,NOW(6))",lease);db.one("SELECT account_id FROM carrier_account_leases WHERE account_id=:account FOR UPDATE",lease);return db.update("UPDATE carrier_account_leases SET owner=:owner,expires_at=DATE_ADD(NOW(6),INTERVAL 600 SECOND) WHERE account_id=:account AND expires_at<=NOW(6)",lease)==1;}));
    if(!claimed)return;
    try{
      // Recovery happens only after obtaining the expired account lease, preventing double workers.
      db.update("UPDATE carrier_query_items i JOIN carrier_query_jobs j ON j.id=i.job_id SET i.state='retry' WHERE j.account_id=:account AND i.state='running'",lease);
      long stop=System.nanoTime()+java.time.Duration.ofSeconds(20).toNanos();
      do{
        var jobs=db.rows("SELECT * FROM carrier_query_jobs WHERE account_id=:account AND state IN ('queued','running') AND next_run_at<=NOW(6) ORDER BY priority DESC,id LIMIT 1",lease);if(jobs.isEmpty())break;
        var job=jobs.getFirst();long id=Values.id(job,"id");var p=new HashMap<String,Object>(lease);p.put("job",id);
        if(Values.id(job,"cancel_requested")==1){db.update("UPDATE carrier_query_items SET state='cancelled',updated_at=NOW(6) WHERE job_id=:job AND state IN ('queued','retry')",p);finish(id);continue;}
        var items=db.rows("SELECT * FROM carrier_query_items WHERE job_id=:job AND state IN ('queued','retry') AND next_run_at<=NOW(6) ORDER BY id LIMIT 1",p);
        if(items.isEmpty()){finish(id);break;}
        var item=items.getFirst();long itemId=Values.id(item,"id");p.put("item",itemId);
        boolean started=Boolean.TRUE.equals(tx.execute(s->{guard(account,owner);var current=db.one("SELECT cancel_requested FROM carrier_query_jobs WHERE id=:job FOR UPDATE",p);if(Values.id(current,"cancel_requested")==1)return false;db.update("UPDATE carrier_account_leases SET expires_at=DATE_ADD(NOW(6),INTERVAL 600 SECOND) WHERE account_id=:account AND owner=:owner",p);if(db.update("UPDATE carrier_query_items SET state='running',attempts=attempts+1,updated_at=NOW(6) WHERE id=:item AND state IN ('queued','retry')",p)!=1)return false;db.update("UPDATE carrier_query_jobs SET state='running',updated_at=NOW(6) WHERE id=:job",p);return true;}));
        if(!started)continue;
        // A card may have been cancelled, deleted, or moved after the schedule snapshot was queued.
        if(Values.id(job,"priority")==0&&!CarrierGateway.text(item,"iccid").isEmpty()){
          var scope=new HashMap<String,Object>(p);scope.put("iccid",item.get("iccid"));
          if(db.count("SELECT COUNT(*) FROM cards c WHERE c.iccid=:iccid AND c.deleted_at IS NULL AND EXISTS(SELECT 1 FROM sim_card_inventories i WHERE i.card_id=c.id AND i.carrier_account_id=:account)"+pollingScope(gateway.account(account),CarrierGateway.text(job,"mode"))
              +("fill_info".equals(job.get("mode"))&&Boolean.TRUE.equals(readMap(job.get("parameters_json")).get("activation_gap"))?activationGapScope():""),scope)==0){
            tx.executeWithoutResult(s->{guard(account,owner);db.update("UPDATE carrier_query_items SET state='cancelled',reading_json=:reason,updated_at=NOW(6) WHERE id=:item",Map.of("item",itemId,"reason",write(Map.of("skipped_reason","卡片已不在自动轮询范围"))));finish(id);});
            continue;
          }
        }
        var previous=readMap(item.get("reading_json"));var oldErrors=readMap(item.get("errors_json"));var done=readSet(item.get("completed_json"));
        boolean incrementalStatus="status_incremental".equals(job.get("mode"));
        String iccid=CarrierGateway.text(item,"iccid");
        boolean incrementalLookup=incrementalStatus&&iccid.isEmpty();
        var actor=new Actor(Values.id(job,"requested_by"),"admin","worker","Carrier worker","SUPER_ADMIN",Map.of());
        CarrierGateway.Reading result;
        try{result=gateway.queryOne(actor,account,iccid,incrementalStatus&&!incrementalLookup?"status":CarrierGateway.text(job,"mode"),readMap(job.get("parameters_json")),Values.id(job,"sync_local")==1,new CarrierContracts.Context(Values.id(job,"priority")==0?CarrierContracts.Priority.POLLING:Values.id(job,"priority")==3?CarrierContracts.Priority.DIAGNOSIS:CarrierContracts.Priority.MANUAL,false),done,()->guard(account,owner));}
        catch(Api.Failure e){result=new CarrierGateway.Reading(Map.of(),Map.of("request",e instanceof BaseCarrierClient.CarrierFailure f?f.error.name():e.getMessage()),done,e instanceof BaseCarrierClient.CarrierFailure, false);}
        if("pool_sync".equals(job.get("mode")) && result.synced())oldErrors.clear();
        previous.putAll(result.reading());
        for(String success:result.completed())if(!done.contains(success))oldErrors.remove(success);
        if(!result.errors().containsKey("request"))oldErrors.remove("request");
        oldErrors.putAll(result.errors());boolean synced=Values.id(item,"synced")==1||result.synced();
        int attempt=(int)Values.id(item,"attempts")+1;boolean retry=result.retryable()&&attempt<3&&!incrementalLookup;
        String state=retry?"retry":oldErrors.isEmpty()?"succeeded":previous.isEmpty()&&!synced?"failed":"partial";
        p.putAll(Map.of("reading",write(previous),"errors",write(oldErrors),"done",write(result.completed()),"synced",synced?1:0,"state",state,"delay",Math.min(900,60*(1<<(attempt-1)))));
        tx.executeWithoutResult(s->{guard(account,owner);
          if(!retry&&incrementalStatus&&!incrementalLookup){
            String error=Objects.toString(oldErrors.get("status"),"");
            if(error.equals("EMPTY_RESULT（14008）")||error.equals("EMPTY_RESULT（14000）")||error.equals("EMPTY_RESULT（no_status）"))
              recordMissing(account,iccid);
          }
          db.update("UPDATE carrier_query_items SET state=:state,reading_json=:reading,errors_json=:errors,completed_json=:done,synced=:synced,next_run_at=DATE_ADD(NOW(6),INTERVAL :delay SECOND),updated_at=NOW(6) WHERE id=:item",p);finish(id);});
      }while(System.nanoTime()<stop);
    }finally{db.update("UPDATE carrier_account_leases SET expires_at=NOW(6) WHERE account_id=:account AND owner=:owner",lease);}
  }
  private void recordMissing(long account,String iccid){
    var args=Map.of("iccid",iccid,"account",account);
    boolean incremented=db.update("""
        UPDATE cards c SET carrier_status_missing_hits=carrier_status_missing_hits+1
        WHERE c.iccid=:iccid AND c.deleted_at IS NULL AND NULLIF(TRIM(c.carrier_card_status),'') IS NULL
          AND NULLIF(TRIM(c.msisdn),'') IS NOT NULL AND COALESCE(c.status,'') NOT IN ('cancelled','已销户','已销卡')
          AND EXISTS(SELECT 1 FROM sim_card_inventories i WHERE i.card_id=c.id AND i.carrier_account_id=:account)
        """,args)>0;
    if(incremented&&db.count("SELECT COUNT(*) FROM cards WHERE iccid=:iccid AND carrier_status_missing_hits=5 AND deleted_at IS NULL",args)>0)
      db.insert("notifications",Map.of("target_type","admin","target_id",0,"notify_type","carrier_status_missing",
          "content","运营商账户 "+account+" 的卡 "+iccid+" 连续 5 轮查不到运营商状态，请核对后决定是否转预销户或销户。"));
  }
  void guard(long account,String owner){if(db.rows("SELECT account_id FROM carrier_account_leases WHERE account_id=:account AND owner=:owner AND expires_at>NOW(6) FOR UPDATE",Map.of("account",account,"owner",owner)).size()!=1)throw Api.conflict("后台任务租约已失效，等待恢复");db.update("UPDATE carrier_account_leases SET expires_at=DATE_ADD(NOW(6),INTERVAL 600 SECOND) WHERE account_id=:account AND owner=:owner",Map.of("account",account,"owner",owner));}
  private void finish(long job){
    var p=Map.of("job",job);
    if(db.count("SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:job AND state IN ('queued','running','retry')",p)>0){db.update("UPDATE carrier_query_jobs SET next_run_at=COALESCE((SELECT MIN(next_run_at) FROM carrier_query_items WHERE job_id=:job AND state IN ('queued','retry')),DATE_ADD(NOW(6),INTERVAL 10 SECOND)),updated_at=NOW(6) WHERE id=:job",p);return;}
    db.update("UPDATE carrier_query_jobs SET state=CASE WHEN cancel_requested=1 THEN 'cancelled' WHEN EXISTS(SELECT 1 FROM carrier_query_items WHERE job_id=:job AND state IN ('partial','failed')) THEN 'partial' ELSE 'succeeded' END,updated_at=NOW(6) WHERE id=:job",p);
  }
  private Map<String,Object> parameters(Object o){if(o==null)return Map.of();if(!(o instanceof Map<?,?>m)||m.keySet().stream().anyMatch(k->!(k instanceof String)))throw Api.bad("parameters 必须为对象");var out=new LinkedHashMap<String,Object>();m.forEach((k,v)->out.put(k.toString(),v));if(write(out).length()>25000)throw Api.bad("参数过长");return out;}
  Map<String,Object> readMap(Object raw){if(raw==null)return new LinkedHashMap<>();try{return json.readValue(raw.toString(),new TypeReference<LinkedHashMap<String,Object>>(){});}catch(Exception e){throw new IllegalStateException("Invalid stored job JSON");}}
  Set<String> readSet(Object raw){if(raw==null)return new HashSet<>();try{return json.readValue(raw.toString(),new TypeReference<HashSet<String>>(){});}catch(Exception e){throw new IllegalStateException("Invalid stored operation state");}}
  String write(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw Api.bad("任务参数格式错误");}}
  @jakarta.annotation.PreDestroy public void close(){workers.shutdownNow();}
}
