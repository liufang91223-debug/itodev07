package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;
import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.*;

@EnabledIfEnvironmentVariable(named="IOT_CARRIER_JOB_DB_TESTS",matches="true")
class CarrierDirectPoolsDatabaseTest {
  @Test void directJobsPersistIndependentReadingsPreserveBusinessAndFailedComponentsAndRetryCleanly()throws Exception{
    String url=System.getenv("DB_URL");assertTrue(url!=null&&url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    var source=new DriverManagerDataSource(url,System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));
    var db=new Db(new NamedParameterJdbcTemplate(source));var manager=new DataSourceTransactionManager(source);
    var json=new ObjectMapper().findAndRegisterModules();var fail=new AtomicBoolean(false);
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/",ex->{
      String path=ex.getRequestURI().getPath();String key=path.substring(path.lastIndexOf('/')+1);
      Object result=key.equals("token")?Map.of("token","pool-fixture-token","ttl",3500):CarrierDirectPoolsTest.mobileReply(switch(key){
        case "group-info"->"cmcc.CMIOT_API_2C0044";case "group-data-margin"->"cmcc.CMIOT_API_2C0015";case "group-data-usage"->"cmcc.CMIOT_API_2C0016";case "group-member"->"cmcc.CMIOT_API_2C0048";default->throw new AssertionError(path);
      },Map.of());
      var payload=Map.of("status",fail.get()&&key.equals("group-data-margin")?"S00004":"0","result",List.of(result));
      byte[] bytes=json.writeValueAsBytes(payload);ex.sendResponseHeaders(200,bytes.length);ex.getResponseBody().write(bytes);ex.close();
    });server.start();
    String base="http://127.0.0.1:"+server.getAddress().getPort();var logs=new JdbcCarrierCallLogs(db,json);
    var cmcc=new CmccClient(json,new JdbcCmccTokens(db),base+"/v5/ec",base,Clock.system(CmccClient.ZONE),logs);
    var gateway=new CarrierGateway(db,cmcc,new CtClient(json,logs,base),new LegacySupplierClient(json,db,logs),new CmccQueryPersistence(db,new Audit(db)),json,manager);
    var actor=new Actor(1,"admin","fixture","Fixture","SUPER_ADMIN",Map.of());long supplier=0,account=0,other=0;
    try(var jobs=new CarrierJobs(db,gateway,json,manager,true)){
      String marker="direct_pool_test_"+UUID.randomUUID().toString().substring(0,8);
      supplier=db.insert("suppliers",Map.of("name",marker,"code",marker));
      account=db.insert("carrier_accounts",Map.of("name",marker,"supplier_id",supplier,"account_type","运营商API","carrier_type","移动","api_enabled",1,"api_app_code","app","api_password","secret","auth_method","appid_password","external_api_category","CMCC"));
      other=db.insert("carrier_accounts",Map.of("name",marker+"other","supplier_id",supplier,"carrier_type","移动"));
      long pool=db.insert("carrier_traffic_pools",Map.of("supplier_id",supplier,"carrier_account_id",account,"pool_code","1","name","old","capacity",999,"status","已停用","oversell_ratio_book",new BigDecimal("1.75"),"tariff_name","人工资费"));
      long otherPool=db.insert("carrier_traffic_pools",Map.of("supplier_id",supplier,"carrier_account_id",other,"pool_code","1","name","other","capacity",88));
      var service=new CarrierPoolSync(db,gateway,jobs);long id=Values.id((Map<String,Object>)((Map<?,?>)service.create(actor,account,Map.of("request_key",UUID.randomUUID().toString()))).get("data"),"id");
      jobs.work(account);var p=Map.of("id",pool,"account",account);
      var row=db.one("SELECT * FROM carrier_traffic_pools WHERE id=:id",p);
      assertEquals(new BigDecimal("6.00"),row.get("capacity"));assertEquals("已停用",row.get("status"));assertEquals(new BigDecimal("1.75"),row.get("oversell_ratio_book"));
      assertEquals("人工资费",row.get("tariff_name"));assertEquals(new BigDecimal("4.50"),row.get("remote_remaining_mb"));assertNotNull(row.get("remote_attempted_at"));
      assertEquals("succeeded",db.one("SELECT state FROM carrier_query_jobs WHERE id=:id",Map.of("id",id)).get("state"));
      var display=(Map<?,?>)new CarrierTrafficPools(db, new cn.iot.platform.common.Audit(db)).detail(actor,pool).get("data");
      assertEquals("carrier",display.get("monthly_usage_source"));assertEquals(new BigDecimal("3.00"),display.get("monthly_usage"));assertEquals("人工资费",display.get("tariff_display"));
      assertEquals(new BigDecimal("88.00"),db.one("SELECT capacity FROM carrier_traffic_pools WHERE id=:id",Map.of("id",otherPool)).get("capacity"));
      fail.set(true);long retry=jobs.enqueue(actor.id(),account,Map.of("query","pool_sync","sync",true,"request_key",UUID.randomUUID().toString()),2);jobs.work(account);
      row=db.one("SELECT * FROM carrier_traffic_pools WHERE id=:id",p);assertEquals(new BigDecimal("6.00"),row.get("capacity"));assertEquals(new BigDecimal("1.50"),row.get("remote_usage_mb"));assertEquals("partial",row.get("remote_sync_state"));assertTrue(row.get("remote_sync_error").toString().contains("保留原有读数"));
      assertEquals("retry",db.one("SELECT state FROM carrier_query_items WHERE job_id=:id",Map.of("id",retry)).get("state"));
      fail.set(false);db.update("UPDATE carrier_query_items SET next_run_at=NOW(6) WHERE job_id=:id",Map.of("id",retry));db.update("UPDATE carrier_query_jobs SET next_run_at=NOW(6) WHERE id=:id",Map.of("id",retry));jobs.work(account);
      assertEquals("succeeded",db.one("SELECT state FROM carrier_query_jobs WHERE id=:id",Map.of("id",retry)).get("state"));assertNull(db.one("SELECT remote_sync_error FROM carrier_traffic_pools WHERE id=:id",p).get("remote_sync_error"));
      // Scheduler uses the same pool mode and accepts an account without local SIM cards.
      // Isolate the global schedule test from unrelated fixtures in this verification database.
      var enabled=db.rows("SELECT id FROM carrier_accounts WHERE api_enabled=1 AND id<>:account",p);
      var existingRules=db.rows("SELECT id FROM api_call_rules WHERE rule_key='carrier_pool_sync'",Map.of()).stream().map(r->Values.id(r,"id")).toList();
      var existingStates=db.rows("SELECT account_id FROM carrier_schedule_runs WHERE rule_key='carrier_pool_sync'",Map.of()).stream().map(r->Values.id(r,"account_id")).toList();
      try {
        db.update("UPDATE carrier_accounts SET api_enabled=0 WHERE id<>:account",p);
        db.insert("api_call_rules",Map.of("carrier_account_id",account,"rule_key","carrier_pool_sync","rule_name","运营商流量池同步","rule_value","1","unit","小时","start_time","05","status",1));
        db.update("INSERT INTO carrier_schedule_runs(account_id,rule_key,next_run_at) VALUES(:account,'carrier_pool_sync',DATE_SUB(NOW(6),INTERVAL 1 MINUTE))",p);
        new CarrierScheduler(db,jobs,manager,true).tick();
        var scheduled=db.one("SELECT last_job_id FROM carrier_schedule_runs WHERE account_id=:account AND rule_key='carrier_pool_sync'",p);assertNotNull(scheduled.get("last_job_id"));
        jobs.work(account);assertEquals("succeeded",db.one("SELECT state FROM carrier_query_jobs WHERE id=:id",Map.of("id",scheduled.get("last_job_id"))).get("state"));
        assertEquals(0,db.count("SELECT COUNT(*) FROM carrier_query_jobs WHERE account_id=:id",Map.of("id",other)));
      } finally {
        if(!enabled.isEmpty())db.update("UPDATE carrier_accounts SET api_enabled=1 WHERE id IN (:ids)",Map.of("ids",enabled.stream().map(r->Values.id(r,"id")).toList()));
        db.update("DELETE FROM api_call_rules WHERE rule_key='carrier_pool_sync' AND id NOT IN (:ids)",Map.of("ids",existingRules.isEmpty()?List.of(-1L):existingRules));
        db.update("DELETE FROM carrier_schedule_runs WHERE rule_key='carrier_pool_sync' AND account_id NOT IN (:ids)",Map.of("ids",existingStates.isEmpty()?List.of(-1L):existingStates));
      }
      // A changed protocol must not mix new readings with incompatible old remote fields.
      var changedAccount = new LinkedHashMap<String,Object>(db.one("SELECT * FROM carrier_accounts WHERE id=:account",p));
      changedAccount.put("external_api_handler", "CMTE");
      changedAccount.put("external_api_category", "CMTE");
      new org.springframework.transaction.support.TransactionTemplate(manager).execute(status ->
          CarrierPoolReadings.save(db, changedAccount, List.of(Map.of("pool_code","1","name","电信池","remote_usage_mb",new BigDecimal("7.00"),"remote_monthly_usage_mb",new BigDecimal("7.00")))));
      row=db.one("SELECT * FROM carrier_traffic_pools WHERE id=:id",p);
      assertEquals("CMTE",row.get("remote_protocol"));assertNull(row.get("remote_remaining_mb"));assertNull(row.get("remote_card_count"));assertNull(row.get("remote_tariff_name"));
      assertEquals(new BigDecimal("7.00"),row.get("remote_usage_mb"));assertEquals(new BigDecimal("6.00"),row.get("capacity"));assertEquals("人工资费",row.get("tariff_name"));
    } finally{
      server.stop(0);var ids=List.of(account,other);var p=Map.of("ids",ids,"supplier",supplier);
      db.update("DELETE i FROM carrier_query_items i JOIN carrier_query_jobs j ON j.id=i.job_id WHERE j.account_id IN (:ids)",p);
      for(String table:List.of("carrier_query_jobs","carrier_schedule_runs","carrier_account_leases","carrier_api_permits","carrier_api_buckets","carrier_remote_snapshots","supplier_api_tokens"))db.update("DELETE FROM "+table+" WHERE account_id IN (:ids)",p);
      for(String table:List.of("api_call_rules","api_call_logs","one_link_tokens","carrier_traffic_pools"))db.update("DELETE FROM "+table+" WHERE carrier_account_id IN (:ids)",p);
      db.update("DELETE FROM carrier_accounts WHERE id IN (:ids)",p);db.update("DELETE FROM suppliers WHERE id=:supplier",p);
    }
  }
}
