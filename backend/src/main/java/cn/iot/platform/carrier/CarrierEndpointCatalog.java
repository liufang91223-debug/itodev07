package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import java.util.*;

/** Reviewed allowlist: catalog data cannot add arbitrary URLs or change authentication. */
public final class CarrierEndpointCatalog {
  public record Spec(String key, String carrier, String name, String method, String path,
                     int tokenLimit, int akLimit, Set<String> parameters, String hint, boolean readOnly) {
    @com.fasterxml.jackson.annotation.JsonProperty("externalCategory")
    public String externalCategory(){return carrier.equals("移动")?"CMCC":"CMTE";}
    CarrierContracts.Endpoint endpoint() { return new CarrierContracts.Endpoint(key, path, tokenLimit, akLimit); }
  }
  private static final List<Spec> ALL = load();
  public static List<Spec> all(String carrier) { return ALL.stream().filter(s -> s.carrier.equals(carrier)).toList(); }
  public static Spec require(String key) { return ALL.stream().filter(s -> s.key.equals(key)).findFirst().orElseThrow(() -> Api.bad("未知接口")); }
  private static List<Spec> load() {
    try (var in = new ClassPathResource("carrier-endpoints.json").getInputStream()) {
      List<Map<String,String>> rows = new ObjectMapper().readValue(in, new TypeReference<>() {});
      var result = new ArrayList<Spec>();
      for (var row : rows) {
        String path = row.get("path"), carrier = row.get("carrier");
        if (path.equals("/get/token")) continue;
        boolean read = path.startsWith("/query/") || carrier.equals("电信") && !Set.of("LC002","CM028","CM029").contains(row.get("code"));
        var params = new HashSet<String>();
        int token = 1, ak = 1;
        if (carrier.equals("移动")) {
          if (path.endsWith("/batch")) { params.addAll(Set.of("iccids","msisdns","imsis","query_by")); token=100; ak=path.contains("usage-")?20:100; }
          else params.add("iccid");
          if (path.contains("usage-monthly") || path.contains("usage-daily")) params.add("queryDate");
          if (path.contains("group-")) { params.addAll(Set.of("groupId","pageSize","startNum")); if (!path.contains("by-member")) params.remove("iccid"); }
          if (path.contains("group-by-member") || path.contains("activated-features")) { params.remove("iccid"); params.add("msisdn"); }
          if (path.contains("changeable-sim-date")) { params.clear(); params.addAll(Set.of("change_date","card_status","pageSize","startNum")); }
          if (path.contains("change-history")) params.addAll(Set.of("pageSize","startNum","startDate","endDate"));
        } else {
          String code = row.get("code");
          params.add("iccid");
          if (Set.of("CQ019","LC004","LC008","UQ017","UQ016","UQ018").contains(code)) {
            params.clear(); params.addAll(Set.of("msisdnList","custNbr")); token=ak=code.equals("UQ018")?20:100;
            if (code.equals("UQ018")) params.add("iccidList");
            if (code.equals("UQ017") || code.equals("UQ018")) params.add("month");
            if (code.equals("UQ016")) params.add("date");
            if (code.equals("LC008")) params.remove("custNbr");
          }
          if (Set.of("LC003","CM055").contains(code)) { params.clear(); params.add("msisdn"); }
          if (code.equals("LC003")) params.addAll(Set.of("pageIndex","pageSize"));
          if (code.equals("CQ008")) params.addAll(Set.of("msisdn","imsi"));
          if (code.equals("CQ012")) params.addAll(Set.of("custNbr","startQueryId","pageSize","simStatus","msisdn","imsi"));
          if (code.equals("CQ013")) params.clear();
          if (code.equals("UQ003")) { params.clear(); params.add("groupId"); }
          if (code.equals("CQ004")) { params.clear(); params.addAll(Set.of("groupId","pageSize","startQueryId")); }
        }
        String method=carrier.equals("电信") && Set.of("CQ019","LC004","LC008","UQ017","UQ016","UQ018","CM029").contains(row.get("code"))?"POST":"GET";
        result.add(new Spec((carrier.equals("移动")?"cmcc.":"ct.")+row.get("code"),carrier,row.get("name"),method,path,token,ak,Set.copyOf(params),row.get("parameters")+"；"+row.get("constraints"),read));
      }
      return List.copyOf(result);
    } catch (Exception e) { throw new IllegalStateException("Invalid bundled carrier catalog",e); }
  }
  public static Map<String,Object> validate(Spec spec, Map<String,Object> input, String method) {
    if (!spec.readOnly) throw Api.bad("该接口会改变运营商侧状态，不允许通过查询调试入口调用");
    if (!spec.parameters.containsAll(input.keySet())) throw Api.bad("包含该接口不支持的参数");
    var p=new LinkedHashMap<String,Object>(input);
    for (var e:p.entrySet()) {
      Object v=e.getValue();
      if (!(v instanceof String || v instanceof Number || v instanceof List<?>)) throw Api.bad("参数必须为字符串、数字或号码数组");
      if (v.toString().length()>20000) throw Api.bad("参数过长");
      if (v instanceof List<?> list && list.stream().anyMatch(x -> !(x instanceof String) || !x.toString().matches("[0-9]{10,22}"))) throw Api.bad("号码数组格式错误");
    }
    if (spec.path.contains("/batch") || spec.parameters.contains("msisdnList")) {
      String key=List.of("iccids","msisdns","imsis","msisdnList","iccidList").stream().filter(p::containsKey).findFirst().orElseThrow(()->Api.bad("请选择一种批量号码参数"));
      if (List.of("iccids","msisdns","imsis","msisdnList","iccidList").stream().filter(p::containsKey).count()!=1) throw Api.bad("每次只能使用一种批量号码参数");
      Object value=p.get(key); List<?> list=value instanceof List<?> l?l:Arrays.asList(value.toString().split("[,_]",-1));
      if (list.isEmpty() || list.stream().anyMatch(x -> !x.toString().matches("[0-9]{10,22}"))) throw Api.bad("号码格式不正确");
      spec.endpoint().validate(method,list.size());
      if(spec.carrier.equals("移动")&&p.containsKey("query_by")&&!key.equals(p.remove("query_by").toString()))throw Api.bad("query_by 必须与 iccids / msisdns / imsis 一致");
      p.put(key,spec.carrier.equals("移动")?String.join("_",list.stream().map(Object::toString).toList()):List.copyOf(list));
    } else if (spec.parameters.contains("iccid") && !spec.path.endsWith("getSimTripleCode") && !spec.path.endsWith("getSimList")) required(p,"iccid");
    for (String k:List.of("groupId","msisdn","change_date","queryDate","month","date")) if(spec.parameters.contains(k) && !(k.equals("groupId") && spec.path.endsWith("group-info")) && !Set.of("getSimTripleCode","getSimList").contains(spec.path.substring(spec.path.lastIndexOf('/')+1))) required(p,k);
    if (spec.path.endsWith("getSimTripleCode")) {
      if (List.of("iccid","msisdn","imsi").stream().noneMatch(k->p.containsKey(k) && !p.get(k).toString().isBlank())) throw Api.bad("至少填写一个卡号标识");
    }
    if(spec.parameters.contains("custNbr") && !Set.of("ct.CQ012","ct.UQ018").contains(spec.key))required(p,"custNbr");
    for(String k:List.of("iccid","msisdn","imsi")) if(p.containsKey(k) && !p.get(k).toString().matches("[0-9]{10,22}")) throw Api.bad("卡号标识格式错误");
    if(p.containsKey("pageSize")) { int n; try { n=Integer.parseInt(p.get("pageSize").toString()); }catch(Exception e){throw Api.bad("分页数量错误");} if(n<1 || n>(spec.carrier.equals("移动")||spec.key.equals("ct.CQ012")?50:5000))throw Api.bad("分页数量超限"); }
    for(String k:List.of("pageIndex","startNum"))if(p.containsKey(k)){try{if(Long.parseLong(p.get(k).toString())<(k.equals("pageIndex")?1:0))throw new IllegalArgumentException();}catch(Exception e){throw Api.bad("分页位置错误");}}
    if (p.containsKey("queryDate")) date(p,"queryDate",spec.path.contains("monthly")?6:8);
    if (p.containsKey("month")) date(p,"month",6);
    if (p.containsKey("date")) date(p,"date",8);
    if (p.containsKey("change_date")) date(p,"change_date",8);
    for(String k:List.of("startDate","endDate"))if(p.containsKey(k))date(p,k,8);
    if(p.containsKey("startDate")&&p.containsKey("endDate")&&p.get("startDate").toString().compareTo(p.get("endDate").toString())>0)throw Api.bad("开始日期不能晚于结束日期");
    return p;
  }
  private static void required(Map<String,Object> p,String k) { if(!p.containsKey(k)||p.get(k).toString().isBlank())throw Api.bad("缺少参数："+k); }
  private static void date(Map<String,Object> p,String k,int n) {
    String s=p.get(k).toString();
    try { if(!s.matches("[0-9]{"+n+"}"))throw new IllegalArgumentException(); if(n==6)java.time.YearMonth.parse(s,java.time.format.DateTimeFormatter.ofPattern("uuuuMM").withResolverStyle(java.time.format.ResolverStyle.STRICT));else java.time.LocalDate.parse(s,java.time.format.DateTimeFormatter.BASIC_ISO_DATE); }
    catch(Exception e){throw Api.bad(k+" 日期格式不正确");}
  }
}
