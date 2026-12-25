package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CarrierScheduler {
  static final Map<String,String> MODES=Map.ofEntries(Map.entry("carrier_pool_sync","pool_sync"),Map.entry("status_change_interval","status"),Map.entry("activate_time_fill_interval","fill_info"),Map.entry("reserved_1","group"),Map.entry("reserved_2","usage"),Map.entry("reserved_3","apn"),Map.entry("reserved_4","pcc"),Map.entry("reserved_5","communication"),Map.entry("package_sync_interval","package"),Map.entry("monthly_usage_collect","monthly"),Map.entry("daily_usage_collect","daily"),Map.entry("carrier_frozen_check","frozen"),Map.entry("token_refresh_interval","token"));
  private final Db db;private final CarrierJobs jobs;private final TransactionTemplate tx;private final boolean enabled;
  private final ExternalApiCategories categories;
  public CarrierScheduler(Db db,CarrierJobs jobs,PlatformTransactionManager manager,boolean enabled){this(db,jobs,manager,enabled,new ExternalApiCategories(db,new Audit(db)));}
  @org.springframework.beans.factory.annotation.Autowired
  public CarrierScheduler(Db db,CarrierJobs jobs,PlatformTransactionManager manager,@Value("${carrier.scheduler-enabled:true}")boolean enabled,ExternalApiCategories categories){this.db=db;this.jobs=jobs;this.enabled=enabled;this.categories=categories;tx=new TransactionTemplate(manager);}
  static boolean supports(Map<String,Object> row,String rule){
    if(!MODES.containsKey(rule))return false;
    if(rule.equals("carrier_pool_sync"))return CarrierGateway.poolSyncSupported(row);
    if(CarrierGateway.third(row)&&KqlExClient.CODE.equals(row.get("api_adapter")))return Set.of("status_change_interval","reserved_2").contains(rule);
    if(CarrierGateway.third(row)&&YixiClient.CODE.equals(row.get("api_adapter")))return Set.of("status_change_interval","activate_time_fill_interval","reserved_2","package_sync_interval","monthly_usage_collect","daily_usage_collect").contains(rule);
    if(CarrierGateway.third(row))return Set.of("status_change_interval","activate_time_fill_interval","reserved_2").contains(rule)&&!(rule.equals("reserved_2")&&"SUNMAO".equals(row.get("api_adapter")));
    if("电信".equals(CarrierGateway.carrier(row)))return !Set.of("token_refresh_interval","reserved_4","carrier_frozen_check").contains(rule);
    return "移动".equals(CarrierGateway.carrier(row));
  }
  @Scheduled(fixedDelayString="${carrier.scheduler-delay-ms:10000}")
  public void tick(){if(!enabled)return;try{
    inheritPoolSchedule();
    // Only explicitly saved, enabled schedules execute; UI defaults alone never trigger network traffic.
    for(var rule:db.rows("SELECT r.*,c.account_type,c.carrier_type,c.api_adapter,c.external_api_category,c.auth_method FROM api_call_rules r JOIN carrier_accounts c ON c.id=r.carrier_account_id WHERE r.status=1 AND c.status=1 AND c.api_enabled=1 AND r.rule_value REGEXP '^[0-9]+$' AND CAST(r.rule_value AS UNSIGNED)>0 AND NOT EXISTS(SELECT 1 FROM api_call_rules d WHERE d.carrier_account_id=r.carrier_account_id AND d.rule_key=r.rule_key AND d.id<>r.id) ORDER BY r.id",Map.of())){
      Map<String,Object> routed;try{routed=categories.resolve(rule);}catch(Api.Failure e){continue;}
      String key=rule.get("rule_key").toString();if(!supports(routed,key)||key.equals("token_refresh_interval")&&!"appid_password".equals(rule.get("auth_method")))continue;
      long account=Values.id(rule,"carrier_account_id");
      try{tx.executeWithoutResult(s->{
        var p=Map.<String,Object>of("account",account,"key",key,"next",next(rule,LocalDateTime.now(CmccClient.ZONE)));
        db.update("INSERT IGNORE INTO carrier_schedule_runs(account_id,rule_key,next_run_at) VALUES(:account,:key,:next)",p);
        var state=db.one("SELECT *,next_run_at<=NOW(6) due FROM carrier_schedule_runs WHERE account_id=:account AND rule_key=:key FOR UPDATE",p);
        if(((Number)state.get("due")).intValue()!=1)return;
        if(state.get("last_job_id")!=null&&db.count("SELECT COUNT(*) FROM carrier_query_jobs WHERE id=:job AND state IN ('queued','running')",Map.of("job",state.get("last_job_id")))>0)return;
        String request="schedule:"+key+":"+state.get("next_run_at").toString().replaceAll("[^0-9]","");
        var requestBody=new HashMap<String,Object>(Map.of("query",MODES.get(key),"all_cards",true,"sync",true,"request_key",request));
        if(key.equals("status_change_interval")&&!CarrierGateway.third(routed)&&"移动".equals(CarrierGateway.carrier(routed)))requestBody.put("query","status_incremental");
        if(key.equals("activate_time_fill_interval"))requestBody.put("parameters",Map.of("activation_gap",true));
        long job=jobs.enqueue(0,account,requestBody,0);
        var q=new HashMap<String,Object>(p);q.put("job",job);
        db.update("UPDATE carrier_schedule_runs SET last_job_id=:job,next_run_at=:next,last_error=NULL,updated_at=NOW(6) WHERE account_id=:account AND rule_key=:key",q);
      });}catch(Api.Failure e){db.update("UPDATE carrier_schedule_runs SET last_error=:error WHERE account_id=:account AND rule_key=:key",Map.of("error","任务创建失败，请检查账户配置和库存卡归属","account",account,"key",key));org.slf4j.LoggerFactory.getLogger(getClass()).warn("Carrier schedule deferred: account={}, rule={}",account,key);}
    }
  }catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).error("Carrier scheduler unavailable: {}",e.getClass().getSimpleName());}}
  private void inheritPoolSchedule(){
    if(db.count("SELECT COUNT(*) FROM api_call_rules WHERE rule_key='carrier_pool_sync'",Map.of())==0)return;
    tx.executeWithoutResult(s->{
      var accounts=db.rows("SELECT id FROM carrier_accounts ORDER BY id FOR UPDATE",Map.of());
      var saved=db.rows("SELECT rule_key,rule_name,rule_value,unit,start_time,status,description,sort_order FROM api_call_rules WHERE rule_key='carrier_pool_sync' ORDER BY updated_at DESC,id DESC LIMIT 1",Map.of());
      if(saved.isEmpty())return;
      for(var account:accounts){
        long id=Values.id(account,"id");
        if(db.count("SELECT COUNT(*) FROM api_call_rules WHERE carrier_account_id=:id AND rule_key='carrier_pool_sync'",Map.of("id",id))>0)continue;
        var rule=new LinkedHashMap<>(saved.getFirst());rule.put("carrier_account_id",id);db.insert("api_call_rules",rule);
      }
    });
  }
  static LocalDateTime next(Map<String,Object> rule,LocalDateTime now){
    if("carrier_pool_sync".equals(rule.get("rule_key"))){
      String minute=Objects.toString(rule.get("start_time"),"");
      if(!minute.matches("[0-5][0-9]")||!"小时".equals(rule.get("unit"))||!"1".equals(Objects.toString(rule.get("rule_value"))))throw Api.bad("流量池同步须每小时在00至59分执行");
      var next=now.withMinute(Integer.parseInt(minute)).withSecond(0).withNano(0);return next.isAfter(now)?next:next.plusHours(1);
    }
    long value=Long.parseLong(rule.get("rule_value").toString());String unit=Objects.toString(rule.get("unit"),"");String time=Objects.toString(rule.get("start_time"),"");if(unit.equals("每天"))unit="天";if(unit.equals("每月1号"))unit="月";if(time.isBlank())time=unit.equals("月")?"1-00:00":"00:00";
    if(unit.equals("秒"))return now.plusSeconds(Math.max(10,value));if(unit.equals("分钟"))return now.plusMinutes(Math.max(1,value));if(unit.equals("小时"))return now.plusHours(Math.max(1,value));
    try{
      String[] parts=time.split("-");LocalTime clock=LocalTime.parse(parts[parts.length-1]);
      if(unit.equals("天")){var result=now.toLocalDate().atTime(clock);return result.isAfter(now)?result:result.plusDays(Math.max(1,value));}
      int day=Integer.parseInt(parts[0]);
      if(unit.equals("周")){var result=now.toLocalDate().with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.of(day))).atTime(clock);return result.isAfter(now)?result:result.plusWeeks(Math.max(1,value));}
      if(unit.equals("月")){var month=YearMonth.from(now);var result=month.atDay(Math.min(day,month.lengthOfMonth())).atTime(clock);if(!result.isAfter(now)){month=month.plusMonths(Math.max(1,value));result=month.atDay(Math.min(day,month.lengthOfMonth())).atTime(clock);}return result;}
    }catch(Exception ignored){}
    throw Api.bad("定时规则的执行时间格式错误");
  }
}
