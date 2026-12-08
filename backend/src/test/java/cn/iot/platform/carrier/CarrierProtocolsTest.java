package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CarrierProtocolsTest {
  static final String ICCID="89860000000000000001";
  @Test void readsDeviceImeiOnlyFromTheRequestedCard() {
    String imei = "086012345678901";
    var expected = Map.of("device_imei", imei);
    assertEquals(expected, CarrierReadings.terminalImei(true,
        List.of(Map.of("terminalDeviceImei", imei)), ICCID));
    assertEquals(expected, CarrierReadings.terminalImei(false,
        Map.of("iccid", ICCID, "imei", imei), ICCID));
    assertEquals(expected, CarrierReadings.parse("JASPER", "info",
        Map.of("iccid", ICCID, "imei", imei), ICCID));
    assertEquals(Map.of("device_imei", "1440768429924"),
        CarrierReadings.parse(YiranCmClient.CODE, "info",
            List.of(Map.of("iccid", ICCID, "imei", "1440768429924")), ICCID));
    assertTrue(CarrierReadings.terminalImei(true, List.of(), ICCID).isEmpty());
    assertTrue(CarrierReadings.terminalImei(false, Map.of("imei", "unknown"), ICCID).isEmpty());
    assertTrue(CarrierReadings.terminalImei(false, Map.of("imei", "000000000000000"), ICCID).isEmpty());
    assertThrows(BaseCarrierClient.CarrierFailure.class, () -> CarrierReadings.terminalImei(false,
        Map.of("iccid", "89860000000000000002", "imei", imei), ICCID));
  }

  @Test void mobileGroupReadsActualMemberResponseWithoutClearingOnEmpty(){
    assertEquals(Map.of("group_name","套餐群组"),CarrierGateway.mobileGroup(List.of(Map.of("groupList",List.of(Map.of("offeringName","套餐群组","groupId","123"))))));
    assertEquals(Map.of("group_name","旧群组"),CarrierGateway.mobileGroup(List.of(Map.of("groupList",List.of(Map.of("groupName","旧群组"))))));
    assertEquals(Map.of("group_name","123"),CarrierGateway.mobileGroup(List.of(Map.of("groupList",List.of(Map.of("groupId","123"))))));
    assertTrue(CarrierGateway.mobileGroup(List.of(Map.of("groupList",List.of()))).isEmpty());
  }
  @Test void catalogRequiresActualBatchParametersEnforcesPerAuthLimitsAndKeepsWritesDisabled(){
    assertEquals(63,CarrierEndpointCatalog.all("移动").size()+CarrierEndpointCatalog.all("电信").size());
    var spec=CarrierEndpointCatalog.require("cmcc.CMIOT_API25U03");
    var numbers=Collections.nCopies(21,ICCID);
    assertThrows(Api.Failure.class,()->CarrierEndpointCatalog.validate(spec,Map.of("iccids",numbers,"queryDate","202611"),"ak_sk"));
    var p=CarrierEndpointCatalog.validate(spec,Map.of("iccids",List.of(ICCID,ICCID),"queryDate","202611"),"appid_password");
    assertEquals(ICCID+"_"+ICCID,p.get("iccids"));
    assertEquals(p,CarrierEndpointCatalog.validate(spec,p,"appid_password"));
    assertThrows(Api.Failure.class,()->CarrierEndpointCatalog.validate(spec,Map.of("iccids",List.of(ICCID),"queryDate","202613"),"appid_password"));
    var ct=CarrierEndpointCatalog.require("ct.UQ017");
    assertThrows(Api.Failure.class,()->CarrierEndpointCatalog.validate(ct,Map.of("month","202611","custNbr","customer"),"ak_sk"));
    assertThrows(Api.Failure.class,()->CarrierEndpointCatalog.validate(ct,Map.of("month","202611","msisdnList",List.of("1440000000000")),"ak_sk"));
    var list=CarrierEndpointCatalog.require("ct.CQ012");
    assertEquals(Map.of("pageSize",50,"startQueryId","123"),CarrierEndpointCatalog.validate(list,Map.of("pageSize",50,"startQueryId","123"),"ak_sk"));
    assertThrows(Api.Failure.class,()->CarrierEndpointCatalog.validate(list,Map.of("pageSize",51),"ak_sk"));
    CarrierEndpointCatalog.validate(CarrierEndpointCatalog.require("ct.UQ018"),Map.of("iccidList",List.of(ICCID),"month","202611"),"ak_sk");
    for(var s:CarrierEndpointCatalog.all("移动"))if(!s.readOnly())assertThrows(Api.Failure.class,()->CarrierEndpointCatalog.validate(s,Map.of(),"ak_sk"));
    assertThrows(Api.Failure.class,()->CarrierEndpointCatalog.validate(CarrierEndpointCatalog.require("ct.LC002"),Map.of(),"ak_sk"));
  }
  @Test void signaturesMatchLegacyIndependentVectors(){
    assertEquals("3466653361633163333363313962313133343265363937633135613536396530",CtAuthStrategy.signature("iccid="+ICCID,"","test-secret","20261203010203"));
    var signed=SupplierAuth.signed("SUNMAO","12345678","simiot#888",Map.of("cycles",12,"iccids","89861234"),1577864513);
    assertEquals("e53be3f523fad3a83f367beba8714489898fde434dfee9638cd5e3d48b33e1d6",signed.get("sign"));
    var a=SupplierAuth.huawei("user","password","123456789",Map.of("iccid",ICCID,"method","getTelephonePlus"),List.of("iccid","method"));
    var b=SupplierAuth.huawei("user","password","123456789",Map.of("iccid",ICCID,"method","getTelephonePlus","unused","x"),List.of("iccid","method"));
    assertEquals(a.get("sign"),b.get("sign"));assertFalse(a.get("passWord").toString().contains("password"));
  }
  @Test void ctParsesGatewayErrorsOnNon200AndSignsArrayBodyExactly()throws Exception{
    var json=new ObjectMapper();var seen=new java.util.concurrent.atomic.AtomicReference<String>();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/",exchange->{
      String body=new String(exchange.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);seen.set(body);
      assertEquals(CtAuthStrategy.signature("",body,"test-secret",exchange.getRequestHeaders().getFirst("Timestamp")),exchange.getRequestHeaders().getFirst("Sign"));
      byte[] result="{\"respCode\":\"40003\",\"respDesc\":\"private message\",\"result\":{}}".getBytes();
      exchange.sendResponseHeaders(797,result.length);exchange.getResponseBody().write(result);exchange.close();
    });server.start();
    try{
      var client=new CtClient(json,mock(JdbcCarrierCallLogs.class),"http://127.0.0.1:"+server.getAddress().getPort());
      var response=client.raw(new CmccClient.Account(1,"ak_sk","","","key","test-secret",0,1),CarrierEndpointCatalog.require("ct.LC008"),Map.of("msisdnList",List.of("1440000000000")),CarrierContracts.Context.manual());
      assertEquals("[\"1440000000000\"]",seen.get());assertEquals(CarrierResponse.Error.RATE_LIMITED,response.error());assertFalse(response.message().contains("private"));
    }finally{server.stop(0);}
  }
  @Test void ctCommandsSignPostBodyAndAcceptEmptySuccessfulAcknowledgement()throws Exception{
    var seen=new ArrayList<String>();var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/",exchange->{String body=new String(exchange.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);seen.add(exchange.getRequestMethod()+" "+body);assertEquals(CtAuthStrategy.signature("",body,"secret",exchange.getRequestHeaders().getFirst("Timestamp")),exchange.getRequestHeaders().getFirst("Sign"));byte[] result="{\"code\":\"0\"}".getBytes();exchange.sendResponseHeaders(200,result.length);exchange.getResponseBody().write(result);exchange.close();});server.start();
    try{var ct=new CtClient(new ObjectMapper(),mock(JdbcCarrierCallLogs.class),"http://127.0.0.1:"+server.getAddress().getPort());var a=new CmccClient.Account(1,"ak_sk","","","key","secret",0,1);assertEquals(CarrierResponse.Error.NONE,ct.command(a,"network_stop",ICCID,"42").error());assertTrue(seen.getFirst().startsWith("POST "));assertTrue(seen.getFirst().contains("DEL"));assertThrows(Api.Failure.class,()->ct.command(a,"network_resume",ICCID,""));}finally{server.stop(0);}
  }
  @Test void legacyUnitsIdentityAndStatusAreNotGuessed(){
    assertEquals(new BigDecimal("1.50"),CarrierReadings.parse("XUNZHONG","usage",Map.of("used",1536),ICCID).get("flow_used"));
    assertEquals(new BigDecimal("1536.00"),CarrierReadings.parse("JASPER","usage",Map.of("monthToDateDataUsage",1536),ICCID).get("flow_used"));
    assertEquals("停机",CarrierReadings.parse("SUNMAO","status",Map.of("life_cycle",2,"network_status",4),ICCID).get("carrier_card_status"));
    assertEquals("库存",CarrierReadings.parse("SHUORUAN_CMCC","status",Map.of("cardStatus",1),ICCID).get("carrier_card_status"));
    assertThrows(Api.Failure.class,()->CarrierReadings.parse("CTBOSS","info",Map.of("iccid","89860000000000000002"),ICCID));
    assertThrows(Api.Failure.class,()->CarrierReadings.parse("CTBOSS","usage",Map.of("dataAmount","invalid"),ICCID));
    assertEquals(new BigDecimal("12.50"),LegacyXml.huaweiUsage("<root><web:NEW_DATA_TICKET_QRsp><TOTAL_BYTES_CNT>12.5MB</TOTAL_BYTES_CNT></web:NEW_DATA_TICKET_QRsp></root>"));
    assertThrows(Api.Failure.class,()->LegacyXml.parse("<!DOCTYPE a [<!ENTITY x SYSTEM 'https://example.invalid/external-entity'>]><a>&x;</a>"));
  }
  @Test void diagnosticsAndHistoryRespectActualNestedFieldsAndTargetCard(){
    var apn=Map.of("APNName","cmnet","pccList",List.of(Map.of("pccServiceCode","P01")));
    var diagnosis=List.of(Map.of("APNList",Map.of("APNInfo",List.of(apn)),"PCCList",Map.of("PCCInfo",List.of(Map.of("PCCServiceCode","P02")))));
    var fields=CarrierReadings.diagnostic(true,"apn",diagnosis);assertEquals("cmnet",fields.get("apn_info"));assertEquals("P01, P02",fields.get("pcc_code"));
    var traffic=List.of(Map.of("dataAmountList",List.of(Map.of("iccid",ICCID,"dataAmount",1536))));
    assertEquals(new BigDecimal("1.50"),CarrierReadings.history(true,traffic,ICCID,""));
    assertThrows(Api.Failure.class,()->CarrierReadings.history(true,traffic,"89860000000000000002",""));
    assertEquals("正常",CarrierReadings.diagnostic(true,"communication",List.of(Map.of("communicationFunctionList",List.of(Map.of("functionType","11","openStatus","1"))))).get("communication_status"));
  }
  @Test void calendarUsesBeijingClockAndHandlesMonthEnd(){
    var rule=Map.<String,Object>of("rule_value","1","unit","月","start_time","31-02:00");
    assertEquals(LocalDateTime.of(2027,2,28,2,0),CarrierScheduler.next(rule,LocalDateTime.of(2027,2,1,0,0)));
    assertEquals(LocalDateTime.of(2027,3,31,2,0),CarrierScheduler.next(rule,LocalDateTime.of(2027,2,28,3,0)));
  }
}
