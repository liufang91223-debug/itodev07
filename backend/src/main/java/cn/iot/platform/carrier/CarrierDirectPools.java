package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import java.math.*;
import java.util.*;
import java.util.function.BiFunction;

/** Direct carrier contracts verified against the deployed Python pool synchronizer. */
final class CarrierDirectPools {
  record Result(List<Map<String,Object>> rows, Map<String,String> errors, boolean retryable) {}
  private final BiFunction<String,Map<String,Object>,CarrierResponse> request;
  private final Runnable pulse;
  private final Map<String,String> errors = new LinkedHashMap<>();
  private boolean retryable;
  CarrierDirectPools(BiFunction<String,Map<String,Object>,CarrierResponse> request, Runnable pulse) {
    this.request=request; this.pulse=pulse;
  }
  Result fetch(String protocol) {
    List<Map<String,Object>> groups;
    boolean mobile=protocol.equals("CMCC");
    if(mobile) groups=mobileGroups();
    else if(protocol.equals("CMTE")) groups=telecomGroups();
    else throw Api.bad("不支持的直连流量池协议");
    var rows=new ArrayList<Map<String,Object>>();
    for(var group:groups){
      String id=text(group,"groupId",100,true);
      var row=new LinkedHashMap<String,Object>();
      row.put("pool_code",id);
      String name=text(group,"groupName",200,false);
      row.put("name",name.isEmpty()?id:name);
      row.put("remote_protocol",protocol);
      row.put("remote_unlimited",0);
      var notes=new ArrayList<String>();
      if(mobile){
        String offering=text(group,"offeringName",200,false);
        if(!offering.isEmpty())row.put("remote_tariff_name",offering);
        component(id,"2C0015",notes,()->{
          var response=call("cmcc.CMIOT_API_2C0015",Map.of("groupId",id));
          var head=head(response,true);
          var tiers=list(head.get("flowPoolSharingInfo"));
          if(tiers.isEmpty()) tiers=list(head.get("flowPoolInfo"));
          var values=new LinkedHashMap<String,Object>();
          for(var pair:Map.of("totalAmount","capacity","useAmount","remote_usage_mb","remainAmount","remote_remaining_mb").entrySet()){
            BigDecimal total=BigDecimal.ZERO; boolean present=!tiers.isEmpty();
            for(var tier:tiers){var n=number(tier.get(pair.getKey()));if(n==null)present=false;else total=total.add(n);}
            values.put(pair.getValue(),present?mb(total,true):null);
          }
          var names=new LinkedHashSet<String>();
          for(var tier:tiers){String n=text(tier,"offeringName",200,false);if(!n.isEmpty())names.add(n);}
          if(!names.isEmpty())values.put("remote_tariff_name",String.join(" / ",names).substring(0,Math.min(200,String.join(" / ",names).length())));
          row.putAll(values);
          if(values.get("remote_usage_mb")==null || values.get("capacity")==null || values.get("remote_remaining_mb")==null)
            notes.add("2C0015：运营商未提供完整套餐读数（可能未挂资费档）");
        });
        component(id,"2C0016",notes,()->{
          var h=head(call("cmcc.CMIOT_API_2C0016",Map.of("groupId",id)),true);
          var n=number(h.get("useAmount"));
          row.put("remote_monthly_usage_mb",n==null?null:mb(n,true));
          if(n==null)notes.add("2C0016：运营商未提供本月累计用量");
        });
        component(id,"2C0048",notes,()->{
          var h=head(call("cmcc.CMIOT_API_2C0048",Map.of("groupId",id,"pageSize","1","startNum","1")),true);
          Object raw=h.get("totalCount"); if(raw==null)raw=h.get("totalNum");
          Integer count=raw==null?null:count(raw);
          row.put("remote_card_count",count);
          if(count==null)notes.add("2C0048：运营商未提供成员卡数");
        });
      } else {
        component(id,"UQ003",notes,()->{
          var h=head(call("ct.UQ003",Map.of("groupId",id)),true);
          var n=number(h.get("dataAmount"));
          row.put("remote_usage_mb",n==null?null:mb(n,false));
          row.put("remote_monthly_usage_mb",n==null?null:mb(n,false));
          if(n==null)notes.add("UQ003：运营商未提供群组用量");
        });
        // CQ013/UQ003 do not provide quota, remaining, tariff or member count.
        // Do not overwrite a locally maintained capacity with a fabricated value.
      }
      boolean failed=errors.keySet().stream().anyMatch(k->k.startsWith(id+":"));
      row.put("remote_sync_state",failed?"partial":notes.isEmpty()?"complete":"missing");
      row.put("remote_sync_error",notes.isEmpty()?null:String.join("；",notes));
      rows.add(row);
    }
    return new Result(rows,errors,retryable);
  }
  private void component(String id,String code,List<String> notes,Runnable action){
    // Lease loss is fatal, never mistaken for a missing component or an upstream failure.
    pulse.run();
    try{action.run();}
    catch(BaseCarrierClient.CarrierFailure e){
      String message=code+"：查询失败 "+e.error.name()+"（"+e.vendorCode+"），保留原有读数";
      errors.put(id+":"+code,message);notes.add(message);
      retryable|=Set.of(CarrierResponse.Error.TRANSPORT,CarrierResponse.Error.RATE_LIMITED,CarrierResponse.Error.CIRCUIT_OPEN,CarrierResponse.Error.UPSTREAM).contains(e.error);
    }
    catch(Api.Failure e){String message=code+"：响应字段异常，保留原有读数";errors.put(id+":"+code,message);notes.add(message);}
  }
  private List<Map<String,Object>> mobileGroups(){
    var result=new ArrayList<Map<String,Object>>();var ids=new HashSet<String>();Integer total=null;
    for(int page=1;page<=201;page++){
      pulse.run();
      var h=head(call("cmcc.CMIOT_API_2C0044",Map.of("pageSize","50","startNum",String.valueOf(page))),false);
      int expected=count(h.get("totalCount"));
      if(expected>10000 || total!=null && total!=expected)throw invalid();
      total=expected;
      var groups=list(h.get("groupList"));
      if(groups.size()>50 || groups.isEmpty() && result.size()!=total)throw invalid();
      for(var g:groups){String id=text(g,"groupId",100,true);if(!ids.add(id))throw invalid();result.add(g);}
      if(result.size()>total)throw invalid();
      if(result.size()==total)return result;
    }
    throw invalid();
  }
  private List<Map<String,Object>> telecomGroups(){
    pulse.run();var h=head(call("ct.CQ013",Map.of()),false);
    if(!h.containsKey("custInfoList"))throw invalid();
    var out=new ArrayList<Map<String,Object>>();var ids=new HashSet<String>();
    for(var customer:list(h.get("custInfoList"))){
      if(!customer.containsKey("groupInfoList"))throw invalid();
      for(var group:list(customer.get("groupInfoList"))){
        String id=text(group,"groupId",100,true);
        if(!ids.add(id))throw invalid();
        String parent=text(group,"pGroupId",100,false);
        if(!parent.isEmpty()&&!parent.equals("0"))out.add(group);
      }
    }
    if(out.size()>10000)throw invalid();
    return out;
  }
  private Object call(String key,Map<String,Object> params){
    var r=request.apply(key,params);
    // An explicit EMPTY_RESULT is valid absence for a per-pool read, never for the catalog.
    if(r.error()==CarrierResponse.Error.EMPTY_RESULT&&!key.endsWith("2C0044")&&!key.endsWith("CQ013"))return Map.of();
    CarrierGateway.check(r);return r.result();
  }
  @SuppressWarnings("unchecked")
  private static Map<String,Object> head(Object raw,boolean empty){
    if(raw instanceof Map<?,?>m)return (Map<String,Object>)m;
    if(raw instanceof List<?>l){if(l.isEmpty()&&empty)return Map.of();if(l.size()==1 && l.getFirst() instanceof Map<?,?>m)return (Map<String,Object>)m;}
    throw invalid();
  }
  @SuppressWarnings("unchecked")
  private static List<Map<String,Object>> list(Object raw){
    if(raw==null)return List.of();
    if(raw instanceof Map<?,?>m)return List.of((Map<String,Object>)m);
    if(raw instanceof List<?>l && l.stream().allMatch(x->x instanceof Map<?,?>))return (List<Map<String,Object>>)(List<?>)l;
    throw invalid();
  }
  private static String text(Map<String,Object> r,String k,int max,boolean required){
    String s=Objects.toString(r.get(k),"").trim();if(required&&s.isEmpty() || s.length()>max)throw invalid();return s;
  }
  private static BigDecimal number(Object raw){
    if(raw==null||raw.toString().isBlank())return null;
    try{var n=new BigDecimal(raw.toString());if(n.signum()<0||n.precision()>24||Math.abs(n.scale())>10)throw invalid();return n;}catch(NumberFormatException e){throw invalid();}
  }
  private static int count(Object raw){
    try{var n=number(raw);if(n==null)throw invalid();return n.intValueExact();}catch(ArithmeticException e){throw invalid();}
  }
  private static BigDecimal mb(BigDecimal raw,boolean kb){
    var n=raw.divide(kb?BigDecimal.valueOf(1024):BigDecimal.ONE,2,RoundingMode.HALF_UP);
    if(n.compareTo(new BigDecimal("9999999999.99"))>0)throw invalid();return n;
  }
  private static Api.Failure invalid(){return Api.conflict("上游流量池响应字段异常或分页不完整，本次未更新");}
}
