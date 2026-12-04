package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;
import cn.iot.platform.common.Api;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CarrierDirectPoolsTest {
  static CarrierResponse ok(Object data){return new CarrierResponse("0","success",data,CarrierResponse.Error.NONE);}
  static Map<String,Object> group(String id){return Map.of("groupId",id,"groupName","池"+id);}
  static Object mobileReply(String key,Map<String,Object> p){
    return switch(key){
      case "cmcc.CMIOT_API_2C0044" -> Map.of("totalCount",1,"groupList",List.of(group("1")));
      case "cmcc.CMIOT_API_2C0015" -> Map.of("flowPoolSharingInfo",List.of(Map.of("totalAmount","2048","useAmount","1024","remainAmount","1024","offeringName","资费A"),Map.of("totalAmount","4096","useAmount","512","remainAmount","3584","offeringName","资费B")));
      case "cmcc.CMIOT_API_2C0016" -> Map.of("useAmount","3072");
      case "cmcc.CMIOT_API_2C0048" -> Map.of("totalCount",0,"totalNum",99);
      default -> throw new AssertionError(key);
    };
  }
  @Test void combinesMobileReadsAcrossAuthEnvelopesAndPreservesZeroMembers(){
    var calls=new ArrayList<String>();var pulses=new AtomicInteger();
    var result=new CarrierDirectPools((k,p)->{calls.add(k);return ok(List.of(mobileReply(k,p)));},pulses::incrementAndGet).fetch("CMCC");
    assertEquals(4,calls.size());assertTrue(pulses.get()>=4);assertTrue(result.errors().isEmpty());
    var row=result.rows().getFirst();
    assertEquals(new BigDecimal("6.00"),row.get("capacity"));
    assertEquals(new BigDecimal("1.50"),row.get("remote_usage_mb"));
    assertEquals(new BigDecimal("4.50"),row.get("remote_remaining_mb"));
    assertEquals(new BigDecimal("3.00"),row.get("remote_monthly_usage_mb"));
    assertEquals(0,row.get("remote_card_count"));assertEquals("资费A / 资费B",row.get("remote_tariff_name"));
    assertEquals("complete",row.get("remote_sync_state"));
  }
  @Test void aFailedComponentDoesNotOverwriteItsReadingsAndTemporaryErrorsRetry(){
    var result=new CarrierDirectPools((k,p)->k.endsWith("2C0015")?new CarrierResponse("http_429","",List.of(),CarrierResponse.Error.RATE_LIMITED):ok(mobileReply(k,p)),()->{}).fetch("CMCC");
    var row=result.rows().getFirst();assertFalse(row.containsKey("capacity"));assertFalse(row.containsKey("remote_usage_mb"));
    assertEquals(new BigDecimal("3.00"),row.get("remote_monthly_usage_mb"));assertEquals("partial",row.get("remote_sync_state"));
    assertTrue(result.retryable());assertEquals(1,result.errors().size());
  }
  @Test void missingOperatorValuesAreNullNotZeroAndAreNotAnExecutionFailure(){
    var result=new CarrierDirectPools((k,p)->ok(k.endsWith("2C0015")?Map.of():mobileReply(k,p)),()->{}).fetch("CMCC");
    var row=result.rows().getFirst();assertEquals("missing",row.get("remote_sync_state"));
    assertTrue(row.containsKey("remote_usage_mb"));assertNull(row.get("remote_usage_mb"));assertNull(row.get("capacity"));assertTrue(result.errors().isEmpty());
  }
  @Test void rejectsRepeatedOrIncompleteCatalogPagesInsteadOfSilentlyTruncating(){
    assertThrows(Api.Failure.class,()->new CarrierDirectPools((k,p)->ok(Map.of("totalCount",2,"groupList",List.of(group("1")))),()->{}).fetch("CMCC"));
    assertThrows(Api.Failure.class,()->new CarrierDirectPools((k,p)->ok(Map.of("totalCount",3,"groupList",List.of())),()->{}).fetch("CMCC"));
    var ids=new AtomicInteger();
    var result=new CarrierDirectPools((k,p)->{
      if(k.endsWith("2C0044"))return ok(Map.of("totalCount",3,"groupList",p.get("startNum").equals("1")?List.of(group("1"),group("2")):List.of(group("3"))));
      ids.incrementAndGet();return ok(Map.of());
    },()->{}).fetch("CMCC");
    assertEquals(3,result.rows().size());assertEquals(9,ids.get());
  }
  @Test void telecomSkipsRootUsesMegabytesAndLeavesManualCapacityUntouched(){
    var result=new CarrierDirectPools((k,p)->{
      if(k.equals("ct.CQ013"))return ok(Map.of("custInfoList",List.of(Map.of("groupInfoList",List.of(Map.of("groupId","root","pGroupId","0"),Map.of("groupId","business","groupName","业务池","pGroupId","root"))))));
      assertEquals("ct.UQ003",k);assertEquals(Map.of("groupId","business"),p);return ok(Map.of("dataAmount","123.45"));
    },()->{}).fetch("CMTE");
    assertEquals(1,result.rows().size());var row=result.rows().getFirst();
    assertEquals(new BigDecimal("123.45"),row.get("remote_usage_mb"));assertEquals(row.get("remote_usage_mb"),row.get("remote_monthly_usage_mb"));
    for(String key:List.of("capacity","remote_remaining_mb","remote_card_count"))assertFalse(row.containsKey(key));
    assertEquals(Map.of("groupId","business"),CarrierEndpointCatalog.validate(CarrierEndpointCatalog.require("ct.UQ003"),Map.of("groupId","business"),"ak_sk"));
  }
  @Test void leaseLossStopsTheWholeFetchAndHourlySchedulesUseBeijingMinuteAnchor(){
    assertThrows(Api.Failure.class,()->new CarrierDirectPools((k,p)->ok(mobileReply(k,p)),()->{throw Api.conflict("lost lease");}).fetch("CMCC"));
    var rule=Map.<String,Object>of("rule_key","carrier_pool_sync","rule_value","1","unit","小时","start_time","05");
    assertEquals(LocalDateTime.of(2026,12,4,15,5),CarrierScheduler.next(rule,LocalDateTime.of(2026,12,4,14,5)));
    assertEquals(LocalDateTime.of(2026,12,4,14,5),CarrierScheduler.next(rule,LocalDateTime.of(2026,12,4,14,4)));
    assertTrue(CarrierScheduler.supports(Map.of("account_type","运营商API","external_api_handler","CMCC"),"carrier_pool_sync"));
    assertFalse(CarrierScheduler.supports(Map.of("account_type","第三方API","api_adapter","JASPER"),"carrier_pool_sync"));
  }
}
