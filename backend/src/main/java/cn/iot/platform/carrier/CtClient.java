package cn.iot.platform.carrier;

import com.fasterxml.jackson.databind.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class CtClient extends BaseCarrierClient {
  private final ObjectMapper json; private final String base;
  private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();
  public CtClient(ObjectMapper json,JdbcCarrierCallLogs logs,@Value("${ct.base-url:https://cmp-api.ctwing.cn:20164}")String base) {
    super(new CarrierCallGate(),new CarrierFallbackCircuit(),logs);this.json=json;this.base=base.replaceAll("/+$","");
  }
  CarrierResponse command(CmccClient.Account a,String action,String iccid,String apn){
    var p=new LinkedHashMap<String,Object>();p.put("iccid",iccid);String key;
    if(action.startsWith("network_")){if(apn==null||apn.isBlank())throw cn.iot.platform.common.Api.bad("电信网络操作需填写APN模板号");key="ct.CM028";p.put("apnModuleId",apn);p.put("operType",action.equals("network_stop")?"DEL":"ADD");}
    else{key="ct.LC002";p.put("operType",switch(action){case "suspend"->"19";case "resume"->"20";case "activate"->"10";default->throw cn.iot.platform.common.Api.bad("该运营商不支持此操作");});}
    var original=CarrierEndpointCatalog.require(key);var spec=new CarrierEndpointCatalog.Spec(original.key(),original.carrier(),original.name(),key.equals("ct.CM028")?"POST":"GET",original.path(),1,1,Set.of(),"",false);
    return send(a,spec,p,CarrierContracts.Context.manual(),true);
  }
  public String carrierType(){return "电信";}
  public List<CarrierContracts.Endpoint> endpoints(){return CarrierEndpointCatalog.all("电信").stream().filter(CarrierEndpointCatalog.Spec::readOnly).map(CarrierEndpointCatalog.Spec::endpoint).toList();}
  public Map<String,Boolean> capabilities(){var m=CarrierContracts.noCapabilities();for(String k:List.of("status","usage","identity","basic","batch_identity","monthly_usage","daily_usage"))m.put(k,true);return m;}
  public CarrierResponse raw(CmccClient.Account a,CarrierEndpointCatalog.Spec spec,Map<String,Object> params,CarrierContracts.Context context) {
    var p=CarrierEndpointCatalog.validate(spec,params,a.method());
    return send(a,spec,p,context,false);
  }
  private CarrierResponse send(CmccClient.Account a,CarrierEndpointCatalog.Spec spec,Map<String,Object> p,CarrierContracts.Context context,boolean command) {
    int count=p.values().stream().filter(v->v instanceof List<?>).mapToInt(v->((List<?>)v).size()).max().orElse(p.containsKey("iccid")||p.containsKey("msisdn")?1:0);
    return execute(a,spec.endpoint(),count,Objects.toString(p.get("iccid"),null),context,0,sent->{
      try {
        String body=spec.method().equals("POST")?json.writeValueAsString(spec.path().endsWith("qryRealNameStatus")?p.get("msisdnList"):p):"";
        var request=CtAuthStrategy.build(base,spec,p,body,a.ak(),a.sk(),Clock.systemUTC());
        sent.run();var response=http.send(request,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        // CT gateway errors can use HTTP 797/799; parse their respCode before classifying.
        var raw=json.readerFor(Map.class).with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).<Map<String,Object>>readValue(response.body());
        if(raw==null)throw failure("电信响应为空","invalid_result");
        String code=Objects.toString(raw.getOrDefault("code",raw.getOrDefault("respCode", raw.getOrDefault("status","-1"))));
        Object data=raw.containsKey("result")?raw.get("result"):raw.get("data");
        CarrierResponse.Error error=switch(code){
          case "0","0000"->response.statusCode()!=200?CarrierResponse.Error.UPSTREAM:data==null&&!command?CarrierResponse.Error.INVALID_RESPONSE:CarrierResponse.Error.NONE;
          case "10001","S00004","40003","90001"->CarrierResponse.Error.RATE_LIMITED;
          case "S10011","10011"->CarrierResponse.Error.SIGNATURE_INVALID;
          case "30000"->CarrierResponse.Error.NOT_OWNED;
          case "40000"->CarrierResponse.Error.NOT_FOUND;
          case "20001","40001","20000"->CarrierResponse.Error.INVALID_ARGUMENT;
          case "10020"->CarrierResponse.Error.CIRCUIT_OPEN;
          default->CarrierResponse.Error.UPSTREAM;};
        return new CarrierResponse(CarrierResponse.safeCode(code),error==CarrierResponse.Error.NONE?"success":error.name(),data==null?List.of():data,error);
      }catch(InterruptedException e){Thread.currentThread().interrupt();throw failure("电信请求中断","interrupted");}
      catch(java.io.IOException|IllegalArgumentException e){throw failure("电信连接或响应格式异常","transport_error");}
    });
  }
}
