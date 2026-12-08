package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.*;
import static org.junit.jupiter.api.Assertions.*;

/** Committed fixtures are required to exercise independent worker/lease transactions. */
@EnabledIfEnvironmentVariable(named="IOT_CARRIER_JOB_DB_TESTS",matches="true")
class CarrierJobsDatabaseTest {
  @Test void partialResultsSurviveRetriesLeaseRecoveryCancellationAndScheduledDispatch()throws Exception{
    String url=System.getenv("DB_URL");assertTrue(url!=null&&url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    var source=new DriverManagerDataSource(url,System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));
    var db=new Db(new NamedParameterJdbcTemplate(source));var manager=new DataSourceTransactionManager(source);var json=new ObjectMapper().findAndRegisterModules();
    var iccid="8986"+String.format("%016d",Math.floorMod(System.nanoTime(),10_000_000_000_000_000L));
    var fixtureImsi="460"+iccid.substring(iccid.length()-12);
    var failFlow=new AtomicBoolean(true);var failGroup=new AtomicBoolean(false);var emitChange=new AtomicBoolean(false);var missingStatus=new AtomicBoolean(false);var calls=new java.util.concurrent.ConcurrentHashMap<String,AtomicInteger>();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/",exchange->{
      String path=exchange.getRequestURI().getPath();calls.computeIfAbsent(path,p->new AtomicInteger()).incrementAndGet();
      String result=path.endsWith("get/token")?"{\"token\":\"fixture-token\",\"ttl\":3500}"
        :path.endsWith("sim-card-info/batch")?"{\"status\":\"0\",\"iccid\":\""+iccid+"\",\"msisdn\":\"1440000000000\",\"imsi\":\""+fixtureImsi+"\"}"
        :path.endsWith("sim-basic-info")?"{\"openDate\":\"20261130\",\"activeDate\":\"20261201102030\"}"
        :path.endsWith("changeable-sim-date")?(emitChange.get()?"{\"cardList\":[{\"msisdn\":\"1440000000000\",\"cardStatus\":\"2\",\"statusChgTime\":\"20261206120000\"}],\"flag\":\"Y\"}":"{\"cardList\":[],\"flag\":\"Y\"}")
        :path.endsWith("sim-status")?"{\"cardStatus\":\"2\"}"
        :path.endsWith("sim-terminal-device-info")?"{\"terminalDeviceImei\":\"086012345678901\"}"
        :path.endsWith("sim-data-margin")?"{\"packageName\":\"fixture-package\"}"
        :"{\"apnList\":[{\"apnUseAmount\":\"12939428\"}]}";
      String body=path.endsWith("sim-status")&&missingStatus.get()?"{\"status\":\"14008\",\"result\":[]}":path.endsWith("sim-data-usage-inpool")&&failFlow.get()?"{\"status\":\"10001\",\"message\":\"busy\",\"result\":[]}":"{\"status\":\"0\",\"result\":["+result+"]}";
      if(path.endsWith("getCustAndGroupList"))body="""
          {"status":"0","result":{"custInfoList":[{"groupInfoList":[{"groupId":"1","pGroupId":"0","groupName":"root"},{"groupId":"2","pGroupId":"1","groupName":"Fixture group"}]}]}}
          """;
      if(path.endsWith("getGroupMember")){
        boolean second=exchange.getRequestURI().toString().contains("startQueryId");
        body=second?(failGroup.get()?"{\"status\":\"20001\"}":"{\"status\":\"0\",\"result\":{\"msisdnList\":[\"1440000000000\"]}}")
          :"{\"status\":\"0\",\"result\":{\"msisdnList\":[\"1440000000001\"],\"nextQueryId\":\"2\"}}";
      }
      byte[] bytes=body.getBytes(java.nio.charset.StandardCharsets.UTF_8);exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
    });server.start();
    String base="http://127.0.0.1:"+server.getAddress().getPort();
    var logs=new JdbcCarrierCallLogs(db,json);var client=new CmccClient(json,new JdbcCmccTokens(db),base+"/v5/ec",base,Clock.system(CmccClient.ZONE),logs);
    var ct=new CtClient(json,logs,base);var supplierClient=new LegacySupplierClient(json,db,logs);var audit=new Audit(db);
    supplierClient.endpointPolicy(new SupplierEndpointPolicy(base));
    var quota=new CarrierSharedQuota(db,manager);client.sharedQuota(quota);
    var gateway=new CarrierGateway(db,client,ct,supplierClient,new CmccQueryPersistence(db,audit),json,manager);
    var actor=new Actor(1,"admin","fixture","Fixture","SUPER_ADMIN",Map.of());
    long supplier=0,operator=0,account=0,card=0;
    try(var jobs=new CarrierJobs(db,gateway,json,manager,true)){
      String marker="carrier_job_test_"+UUID.randomUUID().toString().substring(0,8);
      supplier=db.insert("suppliers",Map.of("name",marker,"code",marker));operator=db.insert("operator_configs",Map.of("name",marker,"code",marker,"adapter_class","cmcc","config","{}"));
      var service=new CarrierAccountService(db,audit,client);
      var saved=(Map<?,?>)service.save(actor,null,Map.of("name",marker,"supplier_id",supplier,"api_enabled",1,"api_app_code","fixture-app","api_password","fixture-secret"));
      account=((Number)((Map<?,?>)saved.get("data")).get("id")).longValue();
      card=db.insert("cards",Map.of("operator_id",operator,"iccid",iccid,"flow_used",new BigDecimal("9.87")));
      db.insert("sim_card_inventories",Map.of("card_id",card,"supplier_id",supplier,"carrier_account_id",account,"billing_mode","prepay"));
      var body=Map.<String,Object>of("query","details","iccids",List.of(iccid),"sync",true,"request_key",UUID.randomUUID().toString());
      long job=jobs.create(actor,account,body);assertEquals(job,jobs.create(actor,account,body));
      long fixedAccount=account;assertThrows(Api.Failure.class,()->jobs.create(actor,fixedAccount,Map.of("query","info","iccids",List.of("89860000000000000000"),"request_key",UUID.randomUUID().toString())));
      jobs.work(account);
      var p=Map.of("job",job,"account",account,"card",card);
      var row=db.one("SELECT * FROM cards WHERE id=:card",p);
      assertEquals(fixtureImsi,row.get("imsi"), ()->db.rows("SELECT state,errors_json FROM carrier_query_items WHERE job_id=:job",p).toString());assertEquals("已激活",row.get("carrier_card_status"));
      assertEquals(new BigDecimal("9.87"),row.get("flow_used"));
      assertEquals("086012345678901",row.get("device_imei"));
      var item=db.one("SELECT * FROM carrier_query_items WHERE job_id=:job",p);assertEquals("retry",item.get("state"));assertEquals(1,((Number)item.get("synced")).intValue());
      assertTrue(item.get("errors_json").toString().contains("usage"));assertFalse(item.get("errors_json").toString().contains("identity"));
      assertEquals(1,calls.get("/v5/ec/query/sim-card-info/batch").get());
      // Simulate a process dying after claiming an item. A second worker recovers its expired lease.
      db.update("UPDATE carrier_query_items SET state='running',next_run_at=NOW(6) WHERE job_id=:job",p);
      db.update("UPDATE carrier_query_jobs SET next_run_at=NOW(6) WHERE id=:job",p);
      db.update("UPDATE carrier_account_leases SET owner='dead-worker',expires_at=DATE_SUB(NOW(6),INTERVAL 1 SECOND) WHERE account_id=:account",p);
      failFlow.set(false);jobs.work(account);
      assertEquals("succeeded",db.one("SELECT state FROM carrier_query_jobs WHERE id=:job",p).get("state"));
      assertEquals(1,calls.get("/v5/ec/query/sim-card-info/batch").get());assertEquals(1,calls.get("/v5/ec/query/sim-status").get());
      assertEquals(2,calls.get("/v5/ec/query/sim-data-usage-inpool").get());
      assertEquals(1,calls.get("/v5/ec/query/sim-terminal-device-info").get());
      assertEquals(new BigDecimal("12.34"),db.one("SELECT flow_used FROM cards WHERE id=:card",p).get("flow_used"));
      assertEquals(0,db.count("SELECT COUNT(*) FROM carrier_api_permits WHERE account_id=:account",p));
      long cancelled=jobs.create(actor,account,Map.of("query","status","iccids",List.of(iccid),"request_key",UUID.randomUUID().toString()));jobs.cancel(actor,account,cancelled);jobs.work(account);
      assertEquals("cancelled",db.one("SELECT state FROM carrier_query_jobs WHERE id=:job",Map.of("job",cancelled)).get("state"));
      assertEquals(1,calls.get("/v5/ec/query/sim-status").get());
      // No missing information: the fill-only schedule completes without another external request.
      long filled=jobs.enqueue(0,account,Map.of("query","fill_info","all_cards",true,"sync",true,"request_key",UUID.randomUUID().toString()),0);
      assertEquals("succeeded",db.one("SELECT state FROM carrier_query_jobs WHERE id=:id",Map.of("id",filled)).get("state"));
      assertEquals(0,db.count("SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:id",Map.of("id",filled)));
      // Automatic polling excludes terminal aliases, but keeps pre-cancelled/unknown cards.
      var automatic=Map.<String,Object>of("query","status","all_cards",true,"request_key",UUID.randomUUID().toString());
      for(String closed:List.of("cancelled","已销户","已销卡")){
        db.update("UPDATE cards SET status=:status WHERE id=:card",Map.of("status",closed,"card",card));
        var request=new HashMap<>(automatic);request.put("request_key",UUID.randomUUID().toString());
        long empty=jobs.enqueue(0,account,request,0);
        assertEquals(0,db.count("SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:id",Map.of("id",empty)));
        assertEquals("succeeded",db.one("SELECT state FROM carrier_query_jobs WHERE id=:id",Map.of("id",empty)).get("state"));
      }
      // Explicit manual diagnosis remains available even for a terminal card.
      long manualClosed=jobs.create(actor,account,Map.of("query","status","iccids",List.of(iccid),"request_key",UUID.randomUUID().toString()));
      assertEquals(1,db.count("SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:id",Map.of("id",manualClosed)));jobs.cancel(actor,account,manualClosed);
      db.update("UPDATE cards SET status='pre_cancelled' WHERE id=:card",p);
      long beforeClose=jobs.enqueue(0,account,automatic,0);
      assertEquals(1,db.count("SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:id",Map.of("id",beforeClose)));
      db.update("UPDATE cards SET status='cancelled' WHERE id=:card",p);jobs.work(account);
      assertEquals("cancelled",db.one("SELECT state FROM carrier_query_items WHERE job_id=:id",Map.of("id",beforeClose)).get("state"));
      assertEquals(1,calls.get("/v5/ec/query/sim-status").get());
      db.update("UPDATE cards SET status=NULL,msisdn=NULL WHERE id=:card",p);
      long noNumberGroup=jobs.enqueue(0,account,Map.of("query","group","all_cards",true,"request_key",UUID.randomUUID().toString()),0);
      assertEquals(0,db.count("SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:id",Map.of("id",noNumberGroup)));
      long identityFill=jobs.enqueue(0,account,Map.of("query","fill_info","all_cards",true,"request_key",UUID.randomUUID().toString()),0);
      assertEquals(1,db.count("SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:id",Map.of("id",identityFill)));jobs.cancel(actor,account,identityFill);
      db.update("UPDATE cards SET msisdn='1440000000000' WHERE id=:card",p);
      // The scheduled activation gap excludes pending/no-number cards, and only writes real carrier dates.
      db.update("UPDATE cards SET open_date='2026-01-01',activate_time=NULL,carrier_card_status='待激活',customer_activate_time='2026-02-02 03:04:05',customer_activate_time_manual=1 WHERE id=:card",p);
      var gapRequest=new HashMap<String,Object>(Map.of("query","fill_info","all_cards",true,"sync",true,"parameters",Map.of("activation_gap",true)));
      gapRequest.put("request_key",UUID.randomUUID().toString());
      long pendingGap=jobs.enqueue(0,account,gapRequest,0);
      assertEquals(0,db.count("SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:id",Map.of("id",pendingGap)));
      db.update("UPDATE cards SET carrier_card_status='已激活',msisdn=NULL WHERE id=:card",p);
      gapRequest.put("request_key",UUID.randomUUID().toString());
      long noNumberGap=jobs.enqueue(0,account,gapRequest,0);
      assertEquals(0,db.count("SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:id",Map.of("id",noNumberGap)));
      db.update("UPDATE cards SET msisdn='1440000000000' WHERE id=:card",p);
      gapRequest.put("request_key",UUID.randomUUID().toString());
      long realGap=jobs.enqueue(0,account,gapRequest,0);
      assertEquals(1,db.count("SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:id",Map.of("id",realGap)));
      jobs.work(account);
      var dates=db.one("SELECT activate_time,customer_activate_time,customer_activate_time_manual FROM cards WHERE id=:card",p);
      assertEquals(java.time.LocalDateTime.of(2026,12,1,10,20,30),dates.get("activate_time"));
      assertEquals(java.time.LocalDateTime.of(2026,2,2,3,4,5),dates.get("customer_activate_time"));
      assertEquals(Boolean.TRUE,dates.get("customer_activate_time_manual"));
      db.update("UPDATE cards SET activate_time=NULL WHERE id=:card",p);
      gapRequest.put("request_key",UUID.randomUUID().toString());
      long staleGap=jobs.enqueue(0,account,gapRequest,0);
      db.update("UPDATE cards SET carrier_card_status='待激活' WHERE id=:card",p);
      jobs.work(account);
      assertEquals("cancelled",db.one("SELECT state FROM carrier_query_items WHERE job_id=:id",Map.of("id",staleGap)).get("state"));
      assertTrue(CarrierScheduler.supports(Map.of("account_type","第三方API","api_adapter","CTBOSS"),"activate_time_fill_interval"));
      var polling=new PollingRules(db,audit,json);polling.save(actor,account,Map.of("rules",List.of(Map.of("rule_key","status_change_interval","rule_value","1","unit","分钟","start_time","","status",1))));
      var scheduler=new CarrierScheduler(db,jobs,manager,true);scheduler.tick();
      assertEquals(1,db.count("SELECT COUNT(*) FROM carrier_schedule_runs WHERE account_id=:account AND rule_key='status_change_interval'",p));
      db.update("UPDATE carrier_schedule_runs SET next_run_at=DATE_SUB(NOW(6),INTERVAL 1 SECOND) WHERE account_id=:account",p);scheduler.tick();
      var schedule=db.one("SELECT * FROM carrier_schedule_runs WHERE account_id=:account AND rule_key='status_change_interval'",p);assertNotNull(schedule.get("last_job_id"));
      long total=db.count("SELECT COUNT(*) FROM carrier_query_jobs WHERE account_id=:account",p);scheduler.tick();assertEquals(total,db.count("SELECT COUNT(*) FROM carrier_query_jobs WHERE account_id=:account",p));
      jobs.dispatch();
      for(int n=0;n<100 && !"succeeded".equals(db.one("SELECT state FROM carrier_query_jobs WHERE id=:id",Map.of("id",schedule.get("last_job_id"))).get("state"));n++)Thread.sleep(100);
      assertEquals("succeeded",db.one("SELECT state FROM carrier_query_jobs WHERE id=:id",Map.of("id",schedule.get("last_job_id"))).get("state"));
      assertEquals(1,calls.get("/v5/ec/query/sim-status").get());
      assertEquals(2,calls.get("/v5/ec/query/changeable-sim-date").get());
      db.update("UPDATE cards SET carrier_card_status=NULL WHERE id=:card",p);
      missingStatus.set(true);
      for(int round=1;round<=7;round++){
        if(round==7)missingStatus.set(false);
        jobs.enqueue(0,account,Map.of("query","status_incremental","all_cards",true,"sync",true,
            "request_key",UUID.randomUUID().toString()),0);
        jobs.work(account);
        assertEquals(round==7?0:round,Values.id(db.one("SELECT carrier_status_missing_hits FROM cards WHERE id=:card",p),"carrier_status_missing_hits"));
      }
      assertEquals(1,db.count("SELECT COUNT(*) FROM notifications WHERE notify_type='carrier_status_missing' AND content LIKE :match",Map.of("match","%"+iccid+"%")));
      emitChange.set(true);
      db.update("UPDATE cards SET carrier_card_status=NULL,carrier_status_changed_at=NULL WHERE id=:card",p);
      int beforeIncremental=calls.get("/v5/ec/query/sim-status").get();
      jobs.enqueue(0,account,Map.of("query","status_incremental","all_cards",true,"sync",true,
          "request_key",UUID.randomUUID().toString()),0);
      jobs.work(account);
      assertEquals(beforeIncremental,calls.get("/v5/ec/query/sim-status").get());
      assertEquals(java.time.LocalDateTime.of(2026,12,6,12,0),
          db.one("SELECT carrier_status_changed_at FROM cards WHERE id=:card",p).get("carrier_status_changed_at"));
      // A manually submitted token job must never send another protocol's credentials to CMCC.
      var tokenJob=Map.<String,Object>of("query","token","request_key",UUID.randomUUID().toString());
      db.update("UPDATE carrier_accounts SET carrier_type='电信',external_api_category=NULL WHERE id=:account",p);
      assertThrows(Api.Failure.class,()->jobs.create(actor,fixedAccount,tokenJob));
      db.update("UPDATE carrier_accounts SET auth_method='ak_sk',api_access_key='fixture-ak',api_secret_key='fixture-sk' WHERE id=:account",p);
      db.update("UPDATE cards SET group_name='Previous group' WHERE id=:card",p);
      var groupRequest=new HashMap<String,Object>(Map.of("query","group","all_cards",true,"sync",true,"request_key",UUID.randomUUID().toString()));
      failGroup.set(true);
      jobs.enqueue(0,account,groupRequest,0);jobs.work(account);
      assertEquals("Previous group",db.one("SELECT group_name FROM cards WHERE id=:card",p).get("group_name"));
      failGroup.set(false);
      groupRequest.put("request_key",UUID.randomUUID().toString());
      jobs.enqueue(0,account,groupRequest,0);jobs.work(account);
      assertEquals("Fixture group",db.one("SELECT group_name FROM cards WHERE id=:card",p).get("group_name"),
          ()->db.rows("SELECT i.errors_json FROM carrier_query_items i JOIN carrier_query_jobs j ON j.id=i.job_id WHERE j.account_id=:account AND j.mode='group'",p).toString());
      db.update("UPDATE carrier_accounts SET carrier_type='移动',auth_method='ak_sk' WHERE id=:account",p);
      assertThrows(Api.Failure.class,()->jobs.create(actor,fixedAccount,tokenJob));
      db.update("UPDATE carrier_accounts SET auth_method='appid_password',account_type='第三方API',api_adapter='CTBOSS',api_server_domain=:base WHERE id=:account",Map.of("base",base,"account",account));
      assertThrows(Api.Failure.class,()->jobs.create(actor,fixedAccount,tokenJob));
      long fixtureCard=card;
      new org.springframework.transaction.support.TransactionTemplate(manager).executeWithoutResult(transaction->{
        transaction.setRollbackOnly();
        var followup=new cn.iot.platform.inventory.CardFollowup(db,null,true);
        db.update("UPDATE cards SET status='pre_cancelled',status_changed_at=DATE_SUB(NOW(6),INTERVAL 3 MONTH)+INTERVAL 1 DAY WHERE id=:card",p);
        followup.generateRequests();
        assertEquals(0,db.count("SELECT COUNT(*) FROM card_cancel_requests WHERE card_id=:card",p));
        db.update("UPDATE cards SET status_changed_at=DATE_SUB(NOW(6),INTERVAL 3 MONTH)-INTERVAL 1 DAY WHERE id=:card",p);
        followup.generateRequests();followup.generateRequests();
        assertEquals(1,db.count("SELECT COUNT(*) FROM card_cancel_requests WHERE card_id=:card AND status='pending'",p));
        assertEquals("pre_cancelled",db.one("SELECT status FROM cards WHERE id=:card",Map.of("card",fixtureCard)).get("status"));
      });
      assertFalse(db.rows("SELECT event_content FROM api_call_logs WHERE carrier_account_id=:account",p).toString().contains("fixture-secret"));
    }finally{
      server.stop(0);db.update("DELETE FROM notifications WHERE notify_type='carrier_status_missing' AND content LIKE :match",Map.of("match","%"+iccid+"%"));var p=Map.of("account",account,"supplier",supplier,"operator",operator,"card",card);
      db.update("DELETE i FROM carrier_query_items i JOIN carrier_query_jobs j ON j.id=i.job_id WHERE j.account_id=:account",p);
      for(String table:List.of("carrier_query_jobs","carrier_schedule_runs","carrier_account_leases","carrier_api_permits","carrier_api_buckets","carrier_remote_snapshots","supplier_api_tokens"))db.update("DELETE FROM "+table+" WHERE account_id=:account",p);
      for(String table:List.of("api_call_rules","api_call_logs","one_link_tokens"))db.update("DELETE FROM "+table+" WHERE carrier_account_id=:account",p);
      db.update("DELETE FROM audit_events WHERE target_type='carrier_accounts' AND target_id=:account",p);
      db.update("DELETE FROM sim_card_inventories WHERE card_id=:card",p);db.update("DELETE FROM cards WHERE id=:card",p);
      db.update("DELETE FROM carrier_accounts WHERE id=:account",p);db.update("DELETE FROM suppliers WHERE id=:supplier",p);db.update("DELETE FROM operator_configs WHERE id=:operator",p);
    }
  }
}
