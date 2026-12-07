package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Read-only SCERP protocols. Unsupported legacy stubs remain explicit capabilities=false. */
@Component
public class LegacySupplierClient extends BaseCarrierClient {
  static final Set<String> ADAPTERS=Set.of(YixiClient.CODE,"CTBOSS","SHUORUAN_CMCC","SHUORUAN_CT","SHUORUAN_CU","XUNZHONG","SUNMAO","HUAWEI_CT","JASPER");
  private final ObjectMapper json;private final Db db;private final YixiClient yixi;
  private SupplierEndpointPolicy endpointPolicy = new SupplierEndpointPolicy(SupplierEndpointPolicy.DEFAULT_ORIGINS);
  @org.springframework.beans.factory.annotation.Autowired
  public void endpointPolicy(SupplierEndpointPolicy policy) { this.endpointPolicy = policy; this.yixi.endpointPolicy(policy); }
  private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();
  public LegacySupplierClient(ObjectMapper json,Db db,JdbcCarrierCallLogs logs){this(json,db,logs,new YixiClient(json,logs));}
  @org.springframework.beans.factory.annotation.Autowired
  public LegacySupplierClient(ObjectMapper json,Db db,JdbcCarrierCallLogs logs,YixiClient yixi){super(new CarrierCallGate(),new CarrierFallbackCircuit(),logs);this.json=json;this.db=db;this.yixi=yixi;}
  public String carrierType(){return "第三方";}
  public Map<String,Boolean> capabilities(){var m=CarrierContracts.noCapabilities();m.put("identity",true);m.put("status",true);m.put("usage",true);return m;}
  public List<CarrierContracts.Endpoint> endpoints(){return List.of();}
  static String base(Map<String,Object> row){
    String s=Objects.toString(row.get("api_server_domain"),"").trim().replaceAll("/+$","");
    try{var uri=URI.create(s);if(!Set.of("https","http").contains(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null)throw new IllegalArgumentException();}
    catch(Exception e){throw Api.bad("请配置有效的供应商 API 地址");}return s;
  }
  CarrierResponse query(CmccClient.Account account,Map<String,Object> row,String operation,String iccid,String msisdn,CarrierContracts.Context context){
    return query(account,row,operation,iccid,msisdn,Map.of(),context);
  }
  CarrierResponse query(CmccClient.Account account,Map<String,Object> row,String operation,String iccid,String msisdn,Map<String,Object> parameters,CarrierContracts.Context context){
    if(YixiClient.CODE.equals(row.get("api_adapter")))return yixi.query(account,row,operation,iccid,parameters,context);
    String adapter=Objects.toString(row.get("api_adapter"),"");if(!ADAPTERS.contains(adapter))throw Api.conflict("请选择已接入的第三方 API 协议");
    String base=base(row);var p=new LinkedHashMap<String,Object>();String path="";boolean get=false;String xml=null;
    String key=Objects.toString(row.get("api_access_key"),""),secret=Objects.toString(row.get("api_secret_key"),"");
    switch(adapter){
      case "CTBOSS"->{p.put("iccid",iccid);path="/v5/ec/query/"+switch(operation){case "info"->"sim-basic-info";case "status"->"sim-status";case "usage"->"sim-data-usage";default->throw Api.conflict("旧 CTBOSS 未实现此查询");};get=true;
        p.put("token",token(account,row,context));p.put("transid",transid(key));}
      case "SHUORUAN_CMCC","SHUORUAN_CT","SHUORUAN_CU"->{p.put("method","sohan.m2m.iccidinfo.queryone");p.put("iccid",iccid);p.put("operator",adapter.equals("SHUORUAN_CU")?2:1);
        if(!Set.of("info","status","usage").contains(operation))throw Api.conflict("旧硕软未实现此查询");
        p=new LinkedHashMap<>(SupplierAuth.signed(adapter,key,secret,p,Instant.now().getEpochSecond()));}
      case "XUNZHONG","SUNMAO"->{
        if(operation.equals("usage")){if(adapter.equals("SUNMAO"))throw Api.conflict("旧孙茂流量接口是空实现，需补充协议后接入");path="/sim_cards/get_flow_month";p.put("iccid",iccid);p.put("month",LocalDate.now(CmccClient.ZONE).getMonthValue());}
        else if(Set.of("info","status").contains(operation)){path=adapter.equals("SUNMAO")?"/sim-card/base-info":"/sim_cards/get_sim_card_detail";p.put("iccids",iccid);}
        else throw Api.conflict("旧供应商未实现此查询");
        p=new LinkedHashMap<>(SupplierAuth.signed(adapter,key,secret,p,Instant.now().getEpochSecond()));}
      case "HUAWEI_CT"->{path="/m2m_ec/query.do";List<String>sign;
        if(operation.equals("info")){p.put("iccid",iccid);p.put("method","getTelephonePlus");sign=List.of("iccid","method");}
        else if(operation.equals("usage")){var now=LocalDate.now(CmccClient.ZONE);p.put("iccid",iccid);p.put("method","queryTrafficByDate");p.put("startDate",now.withDayOfMonth(1).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE));p.put("endDate",now.withDayOfMonth(now.lengthOfMonth()).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE));p.put("needDtl","0");sign=List.of("iccid","method");}
        else if(operation.equals("status")){if(msisdn.isBlank())throw Api.bad("华为此查询需要先补全手机号");p.put("access_number",msisdn);p.put("method","queryCardMainStatus");sign=List.of("access_number","method");}
        else throw Api.conflict("旧华为协议未接入此查询");
        p=new LinkedHashMap<>(SupplierAuth.huawei(key,secret,Objects.toString(row.get("api_password"),""),p,sign));}
      case "JASPER"->{if(!Set.of("info","status","usage").contains(operation))throw Api.conflict("旧 Jasper 无此查询");xml=LegacyXml.jasperRequest(key,secret,Objects.toString(row.get("api_password"),""),iccid);}
      default->throw Api.conflict("未接入的协议");
    }
    var response=send(account,adapter,operation,base+path,p,get,xml,iccid,context);
    if(adapter.equals("CTBOSS")&&response.error()==CarrierResponse.Error.AUTH_EXPIRED){db.update("DELETE FROM supplier_api_tokens WHERE account_id=:id",Map.of("id",account.id()));p.put("token",token(account,row,context));p.put("transid",transid(key));response=send(account,adapter,operation,base+path,p,true,null,iccid,context);}
    return response;
  }
  private synchronized String token(CmccClient.Account account,Map<String,Object> row,CarrierContracts.Context context){
    var rows=db.rows("SELECT token_value FROM supplier_api_tokens WHERE account_id=:id AND expires_at>DATE_ADD(NOW(6),INTERVAL 10 SECOND)",Map.of("id",account.id()));if(!rows.isEmpty())return rows.getFirst().get("token_value").toString();
    var p=Map.<String,Object>of("appid",Objects.toString(row.get("api_access_key"),""),"password",Objects.toString(row.get("api_secret_key"),""),"transid",transid(Objects.toString(row.get("api_access_key"),"")));
    var r=send(account,"CTBOSS","token",base(row)+"/v5/ec/get/token",p,true,null,null,context);if(r.error()!=CarrierResponse.Error.NONE)throw new CarrierFailure("CTBOSS 鉴权失败",r.status(),r.error());
    Object value=first(r.result()).get("token");if(value==null||value.toString().isBlank())throw failure("CTBOSS 未返回 Token","invalid_result");String token=value.toString();
    db.update("INSERT INTO supplier_api_tokens VALUES(:id,:token,DATE_ADD(NOW(6),INTERVAL 30 SECOND)) ON DUPLICATE KEY UPDATE token_value=:token,expires_at=DATE_ADD(NOW(6),INTERVAL 30 SECOND)",Map.of("id",account.id(),"token",token));return token;
  }
  private CarrierResponse send(CmccClient.Account account,String adapter,String op,String url,Map<String,Object> p,boolean get,String xml,String iccid,CarrierContracts.Context context){
    endpointPolicy.check(url);
    return execute(account,new CarrierContracts.Endpoint("supplier."+adapter+"."+op,"/"+op,1,1),iccid==null?0:1,iccid,context,0,sent->{
      try{
        boolean form=Set.of("XUNZHONG","SUNMAO","HUAWEI_CT").contains(adapter);
        String body=xml!=null?xml:form||get?form(p):json.writeValueAsString(p);
        var builder=HttpRequest.newBuilder(URI.create(url+(get?"?"+body:""))).timeout(Duration.ofSeconds(30));
        if(get)builder.GET();else builder.header("Content-Type",xml!=null?"text/xml;charset=UTF-8":form?"application/x-www-form-urlencoded;charset=UTF-8":"application/json").POST(HttpRequest.BodyPublishers.ofString(body,StandardCharsets.UTF_8));
        if(xml!=null)builder.header("SOAPAction","http://api.jasperwireless.com/ws/service/terminal/GetTerminalDetails");
        sent.run();var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if(response.statusCode()<200||response.statusCode()>=300)throw failure("供应商 HTTP 查询失败","http_"+response.statusCode());
        if(adapter.equals("JASPER"))return new CarrierResponse("0","success",LegacyXml.jasperResult(response.body(),iccid),CarrierResponse.Error.NONE);
        if(adapter.equals("HUAWEI_CT")&&op.equals("usage"))return new CarrierResponse("0","success",Map.of("flow_used",LegacyXml.huaweiUsage(response.body())),CarrierResponse.Error.NONE);
        Map<String,Object> raw=json.readerFor(Map.class).with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readValue(response.body());
        if(raw==null)throw failure("供应商未返回有效数据","invalid_result");
        String code=Objects.toString(raw.get(adapter.startsWith("SHUORUAN")?"errorCode":adapter.equals("CTBOSS")?"status":adapter.equals("HUAWEI_CT")?"resultCode":"code"),"-1");
        var error=(code.equals("0")||code.equals("SUCCESS"))?CarrierResponse.Error.NONE:CarrierResponse.classify(code,"");
        Object data=adapter.equals("HUAWEI_CT")?raw:raw.get(adapter.startsWith("SHUORUAN")?"data":"result");
        if(error==CarrierResponse.Error.NONE&&data==null)error=CarrierResponse.Error.INVALID_RESPONSE;
        return new CarrierResponse(CarrierResponse.safeCode(code),error.name(),data==null?List.of():data,error);
      }catch(InterruptedException e){Thread.currentThread().interrupt();throw failure("供应商请求中断","interrupted");}
      catch(java.io.IOException|IllegalArgumentException e){throw failure("供应商连接或响应格式异常","transport_error");}
    });
  }
  static Map<String,Object> first(Object raw){if(raw instanceof List<?> list&&!list.isEmpty())raw=list.getFirst();if(raw instanceof Map<?,?>map){var m=new LinkedHashMap<String,Object>();map.forEach((k,v)->m.put(k.toString(),v));return m;}throw failure("供应商未返回有效数据","invalid_result");}
  private static String transid(String key){return key+java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(CmccClient.ZONE).format(Instant.now())+String.format("%08d",java.util.concurrent.ThreadLocalRandom.current().nextInt(10000000,100000000));}
  private static String form(Map<String,Object> p){return p.entrySet().stream().map(e->URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(e.getValue().toString(),StandardCharsets.UTF_8)).collect(Collectors.joining("&"));}
}
