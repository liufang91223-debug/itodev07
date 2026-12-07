package cn.iot.platform.carrier;

import cn.iot.platform.common.Db;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Local transport fixtures prove SCERP wire formats without consuming supplier credentials. */
class LegacySupplierProtocolsTest {
  static final String ICCID="89860000000000000001";
  record Seen(String path,String method,String type,String body,String query,String action){}
  @Test void everyImplementedSupplierSendsItsLegacyProtocol()throws Exception{
    var json=new ObjectMapper();var seen=new AtomicReference<Seen>();var response=new AtomicReference<String>();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/",ex->{seen.set(new Seen(ex.getRequestURI().getPath(),ex.getRequestMethod(),ex.getRequestHeaders().getFirst("Content-Type"),new String(ex.getRequestBody().readAllBytes(),StandardCharsets.UTF_8),ex.getRequestURI().getRawQuery(),ex.getRequestHeaders().getFirst("SOAPAction")));byte[] b=response.get().getBytes(StandardCharsets.UTF_8);ex.sendResponseHeaders(200,b.length);ex.getResponseBody().write(b);ex.close();});server.start();
    var db=mock(Db.class);when(db.rows(contains("supplier_api_tokens"),anyMap())).thenReturn(List.of(Map.of("token_value","fixture-token")));
    var client=new LegacySupplierClient(json,db,mock(JdbcCarrierCallLogs.class));String base="http://127.0.0.1:"+server.getAddress().getPort();
    client.endpointPolicy(new SupplierEndpointPolicy(base));
    var account=new CmccClient.Account(42,"ak_sk","","","fixture-key","fixture-secret",0,1);
    try{
      for(String adapter:new TreeSet<>(LegacySupplierClient.ADAPTERS)){
        if(adapter.equals(YixiClient.CODE))continue; // Dedicated YixiClientTest verifies its independent wire protocol.
        var row=Map.<String,Object>of("api_adapter",adapter,"api_server_domain",base+(adapter.startsWith("SHUORUAN")?"/gateway":adapter.equals("JASPER")?"/soap":""),"api_access_key","fixture-key","api_secret_key","fixture-secret","api_password","123456789");
        for(String op:List.of("info","status","usage")){
          if(adapter.equals("SUNMAO")&&op.equals("usage"))continue;
          response.set(adapter.startsWith("SHUORUAN")?"{\"errorCode\":\"SUCCESS\",\"data\":{\"iccid\":\""+ICCID+"\"}}":adapter.equals("JASPER")?"<root><terminal><iccid>"+ICCID+"</iccid><status>ACTIVATED_NAME</status></terminal></root>":adapter.equals("HUAWEI_CT")?(op.equals("usage")?"<root><TOTAL_BYTES_CNT>1.25MB</TOTAL_BYTES_CNT></root>":"{\"resultCode\":\"0\",\"info\":{},\"productInfo\":[]}"):"{\""+(adapter.equals("CTBOSS")?"status":"code")+"\":\"0\",\"result\":[{\"iccid\":\""+ICCID+"\"}]}");
          var result=client.query(account,row,op,ICCID,"1440000000000",CarrierContracts.Context.manual());
          assertEquals(CarrierResponse.Error.NONE,result.error(),adapter+" "+op);var request=seen.get();
          if(adapter.equals("CTBOSS")){assertEquals("GET",request.method);assertTrue(request.path.startsWith("/v5/ec/query/"));var p=form(request.query);assertEquals("fixture-token",p.get("token"));assertEquals(ICCID,p.get("iccid"));}
          else if(adapter.startsWith("SHUORUAN")){
            assertEquals("/gateway",request.path);assertEquals("POST",request.method);assertTrue(request.type.startsWith("application/json"));var p=json.readValue(request.body,Map.class);assertEquals("sohan.m2m.iccidinfo.queryone",p.get("method"));assertEquals(adapter.equals("SHUORUAN_CU")?2:1,p.get("operator"));assertEquals(ICCID,p.get("iccid"));assertTrue(p.get("sign").toString().matches("[0-9A-F]{32}"));
          }else if(adapter.equals("JASPER")){assertEquals("/soap",request.path);assertTrue(request.type.startsWith("text/xml"));assertTrue(request.action.endsWith("/GetTerminalDetails"));assertTrue(request.body.contains("<j:iccid>"+ICCID));assertTrue(request.body.contains("<wsse:Username>fixture-key"));LegacyXml.parse(request.body);}
          else{
            assertEquals("POST",request.method);assertTrue(request.type.startsWith("application/x-www-form-urlencoded"));var p=form(request.body);assertFalse(p.get("sign").isBlank());
            if(adapter.equals("HUAWEI_CT")){assertEquals("/m2m_ec/query.do",request.path);assertEquals("fixture-key",p.get("user_id"));assertEquals(op.equals("info")?"getTelephonePlus":op.equals("status")?"queryCardMainStatus":"queryTrafficByDate",p.get("method"));if(op.equals("usage")){assertEquals("0",p.get("needDtl"));assertEquals(java.time.LocalDate.now(CmccClient.ZONE).withDayOfMonth(1).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE),p.get("startDate"));}}
            else{assertEquals(adapter.equals("SUNMAO")?"/sim-card/base-info":op.equals("usage")?"/sim_cards/get_flow_month":"/sim_cards/get_sim_card_detail",request.path);assertEquals("fixture-key",p.get(adapter.equals("SUNMAO")?"appid":"api_id"));assertTrue(p.get("sign").matches("[0-9a-f]{64}"));}
          }
        }
      }
    }finally{server.stop(0);}
  }
  private static Map<String,String> form(String body){var out=new HashMap<String,String>();for(String pair:body.split("&")){var parts=pair.split("=",2);out.put(URLDecoder.decode(parts[0],StandardCharsets.UTF_8),URLDecoder.decode(parts[1],StandardCharsets.UTF_8));}return out;}
}
