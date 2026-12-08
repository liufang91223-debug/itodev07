package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Port of services/carrier/cmcc.py: platform authentication and read-only single SIM queries. */
@Component
public class CmccClient extends BaseCarrierClient {
  static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
  static final Map<String, String> STATUSES = Map.of(
      "1", "待激活", "2", "已激活", "4", "停机", "6", "可测试", "7", "库存", "8", "预销户");
  record Account(long id, String method, String appid, String password, String ak, String sk,
                 int rate, int concurrency) implements CarrierContracts.Account {
    // Credentials must never appear in generated record diagnostics.
    @Override public String toString() { return "CMCC account " + id + " (" + method + ")"; }
  }
  record Token(String value, Instant expiresAt) {
    boolean valid(Instant now) { return value != null && !value.isBlank() && expiresAt.isAfter(now); }
    @Override public String toString() { return "CMCC token [redacted]"; }
  }
  interface TokenStore {
    Token read(long id);
    void write(long id, Token token);
    void failed(long id);
  }
  private static final List<CarrierContracts.Endpoint> LEGACY_ENDPOINTS = List.of(
      new CarrierContracts.Endpoint("cmcc.token", "/get/token", 0, 0),
      new CarrierContracts.Endpoint("cmcc.status", "/query/sim-status", 1, 1),
      new CarrierContracts.Endpoint("cmcc.usage_inpool", "/query/sim-data-usage-inpool", 1, 1),
      new CarrierContracts.Endpoint("cmcc.identity", "/query/sim-card-info/batch", 100, 100),
      new CarrierContracts.Endpoint("cmcc.basic", "/query/sim-basic-info", 1, 1));
  private static final List<CarrierContracts.Endpoint> ENDPOINTS = java.util.stream.Stream.concat(
      LEGACY_ENDPOINTS.stream(), CarrierEndpointCatalog.all("移动").stream()
      .map(CarrierEndpointCatalog.Spec::endpoint))
      .collect(java.util.stream.Collectors.toMap(CarrierContracts.Endpoint::path, e->e, (a,b)->a, LinkedHashMap::new)).values().stream().toList();
  public CarrierResponse raw(Account a, CarrierEndpointCatalog.Spec spec, Map<String,Object> input, CarrierContracts.Context context) {
    var validated=CarrierEndpointCatalog.validate(spec,input,a.method());
    var params=new LinkedHashMap<String,String>(); validated.forEach((k,v)->params.put(switch(k){case "change_date"->"changeDate";case "card_status"->"cardStatus";default->k;},v.toString()));
    var strategy=auth(a); strategy.ensure(a,context); String[] sent=new String[1];
    var response=request(a,spec.path(),params,true,sent,context,0,data->data);
    if(strategy==tokenAuth && response.error()==CarrierResponse.Error.AUTH_EXPIRED) {
      strategy.refreshExpired(a,sent[0],context);
      response=request(a,spec.path(),params,true,new String[1],context,1,data->data);
    }
    // request's identity adapter returns the envelope; retain exactly one outer envelope.
    if(response.error()==CarrierResponse.Error.NONE && response.result() instanceof Map<?,?> m && m.containsKey("result"))
      return new CarrierResponse(response.status(),response.message(),m.get("result"),response.error());
    return response;
  }
  // Dedicated command path; raw query/debug validation remains strictly read-only.
  CarrierResponse command(Account a,String action,String iccid,String apn,String carrierStatus) {
    if(!iccid.matches("[0-9]{18,22}"))throw Api.bad("ICCID格式错误");
    String path;var params=new LinkedHashMap<String,String>();params.put("iccid",iccid);
    if(action.startsWith("network_")){
      if(apn==null||apn.isBlank())throw Api.bad("网络操作需要明确APN名称");
      path="/manage/sim-communication-service";params.put("functionType","01");params.put("businessType",action.equals("network_stop")?"1":"0");params.put("apn",apn);
    }else{
      path="/change/sim-status";
      String op=switch(action){case "suspend"->"0";case "resume"->"1";case "activate"->switch(Objects.toString(carrierStatus,"")){case "可测试"->"2";case "库存"->"5";case "待激活"->"6";default->throw Api.bad("运营商状态须为可测试、库存或待激活才能激活");};default->throw Api.bad("该运营商不支持此操作");};params.put("operType",op);
    }
    auth(a).ensure(a,CarrierContracts.Context.manual());
    // Never automatically repeat a write after a transport failure or auth rejection.
    return request(a,path,params,true,new String[1],CarrierContracts.Context.manual(),0,data->Map.of());
  }
  private final ObjectMapper json;
  private final HttpClient http;
  private final CarrierAuthStrategy<Account> tokenAuth, akAuth;

  @org.springframework.beans.factory.annotation.Autowired
  public CmccClient(ObjectMapper json, JdbcCmccTokens tokens, JdbcCarrierCallLogs logs,
      @Value("${cmcc.onelink-base-url:https://api.iot.10086.cn/v5/ec}") String onelink,
      @Value("${cmcc.aiot-base-url:https://cmp.api.cmaiot.cn}") String aiot) {
    this(json, tokens, onelink, aiot, Clock.system(ZONE), logs);
  }
  CmccClient(ObjectMapper json, TokenStore tokens, String onelink, String aiot, Clock clock) {
    this(json, tokens, onelink, aiot, clock, call -> {});
  }
  CmccClient(ObjectMapper json, TokenStore tokens, String onelink, String aiot, Clock clock, CarrierCallObserver logs) {
    super(new CarrierCallGate(), new CarrierFallbackCircuit(), logs);
    this.json = json;
    this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    this.tokenAuth = new CmccTokenAuth(tokens, onelink.replaceAll("/+$", ""), clock,
        (a, params, context) -> request(a, "/get/token", params, false, new String[1], context, 0, CmccTokenAuth::validateResponse).envelope());
    this.akAuth = new CmccAkAuth(json, aiot.replaceAll("/+$", ""), clock);
  }
  @Override public String carrierType() { return "移动"; }
  @Override public List<CarrierContracts.Endpoint> endpoints() { return ENDPOINTS.stream().filter(e -> e.path().equals("/get/token") || e.path().startsWith("/query/")).toList(); }
  @Override public Map<String, Boolean> capabilities() {
    return Map.ofEntries(Map.entry("status", true), Map.entry("usage", true),
        Map.entry("identity", true), Map.entry("basic", true), Map.entry("batch_identity", true),
        Map.entry("pcc", true), Map.entry("group_reverse_lookup", true), Map.entry("monthly_usage", true),
        Map.entry("daily_usage", true), Map.entry("status_change", false), Map.entry("remote_pools", true));
  }
  void maintainToken(Account a,CarrierContracts.Context context) { auth(a).ensure(a,context); }
  void invalidate(long id) { tokenAuth.invalidate(id); }
  private CarrierAuthStrategy<Account> auth(Account a) {
    return switch (a.method()) {
      case "ak_sk" -> akAuth;
      case "appid_password" -> tokenAuth;
      default -> throw Api.bad("该账户的鉴权方式不受支持");
    };
  }

  public Map<String, Object> status(Account a, String iccid) {
    return status(a, iccid, CarrierContracts.Context.manual());
  }
  public Map<String, Object> status(Account a, String iccid, CarrierContracts.Context context) {
    return business(a, "/query/sim-status", Map.of("iccid", iccid), context, CmccClient::parseStatus);
  }
  private static Map<String, Object> parseStatus(Map<String, Object> data) {
    if (data.get("result") instanceof List<?> rows && rows.isEmpty())
      throw new CarrierFailure("运营商未返回卡状态", "no_status", CarrierResponse.Error.EMPTY_RESULT);
    return statusFields(first(data), "lastChangeDate");
  }
  static Map<String, Object> statusFields(Map<String, Object> result, String timeKey) {
    String raw = Objects.toString(result.get("cardStatus"), "");
    String label = STATUSES.get(raw);
    if (raw.isBlank()) throw new CarrierFailure("运营商未返回卡状态", "no_status", CarrierResponse.Error.EMPTY_RESULT);
    if (label == null) throw upstream("运营商未返回可识别的卡状态", "invalid_result");
    var answer = new LinkedHashMap<String, Object>();
    answer.put("carrier_card_status", label);
    answer.put("carrier_status_code", raw);
    answer.put("carrier_status_changed_at", parseTime(result.get(timeKey)));
    return answer;
  }

  public Map<String, Object> usage(Account a, String iccid) {
    return usage(a, iccid, CarrierContracts.Context.manual());
  }
  public Map<String, Object> usage(Account a, String iccid, CarrierContracts.Context context) {
    return business(a, "/query/sim-data-usage-inpool", Map.of("iccid", iccid), context, CmccClient::parseUsage);
  }
  private static Map<String, Object> parseUsage(Map<String, Object> data) {
    var result = first(data);
    Object apnList = result.get("apnList");
    if (!(Objects.requireNonNullElse(apnList, List.of()) instanceof List<?> apns))
      throw upstream("运营商未返回流量数据", "invalid_result");
    BigDecimal bytes = BigDecimal.ZERO;
    for (Object item : apns) {
      if (!(item instanceof Map<?, ?> apn)) throw upstream("运营商流量格式异常", "invalid_result");
      Object raw = apn.get("apnUseAmount");
      try {
        BigDecimal amount = raw == null || raw.toString().isEmpty() ? BigDecimal.ZERO : new BigDecimal(raw.toString());
        if (amount.signum() < 0 || amount.scale() > 12 || amount.scale() < -24 || amount.precision() > 36) throw upstream("运营商流量数值异常", "invalid_result");
        bytes = bytes.add(amount);
      } catch (NumberFormatException failure) {
        // Invalid APN data cannot become a partial/zero reading and overwrite a valid local total.
        throw upstream("运营商流量数值异常", "invalid_result");
      }
    }
    BigDecimal mb = bytes.divide(new BigDecimal("1048576"), 2, RoundingMode.HALF_EVEN);
    if (mb.compareTo(new BigDecimal("1000000000000")) >= 0)
      throw upstream("运营商流量超出本地存储范围", "invalid_result");
    return Map.of("flow_used", mb, "unit", "MB");
  }

  public Map<String, Object> identity(Account a, String iccid) {
    return identity(a, iccid, CarrierContracts.Context.manual());
  }
  public Map<String, Object> identity(Account a, String iccid, CarrierContracts.Context context) {
    return business(a, "/query/sim-card-info/batch", Map.of("iccids", iccid), context, data -> parseIdentity(data, iccid));
  }
  private static Map<String, Object> parseIdentity(Map<String, Object> data, String iccid) {
    var row = first(data);
    if (!"0".equals(Objects.toString(row.get("status"), "")) || !iccid.equals(Objects.toString(row.get("iccid"), "")))
      throw upstream("运营商返回的卡号不匹配或无权查询", "identity_mismatch");
    var answer = new LinkedHashMap<String, Object>();
    for (String field : List.of("msisdn", "imsi")) {
      String value = Objects.toString(row.get(field), "").trim();
      if (value.isEmpty()) continue;
      if (!value.matches(field.equals("imsi") ? "[0-9]{15}" : "[0-9]{11,15}")) throw upstream("运营商返回的码号格式异常", "invalid_result");
      answer.put(field, value);
    }
    return answer;
  }

  public Map<String, Object> basic(Account a, String iccid) {
    return basic(a, iccid, CarrierContracts.Context.manual());
  }
  public Map<String, Object> basic(Account a, String iccid, CarrierContracts.Context context) {
    return business(a, "/query/sim-basic-info", Map.of("iccid", iccid), context, CmccClient::parseBasic);
  }
  private static Map<String, Object> parseBasic(Map<String, Object> data) {
    var row = first(data);
    var answer = new LinkedHashMap<String, Object>();
    for (var entry : Map.of("openDate", "open_date", "activeDate", "activate_time").entrySet()) {
      if (row.get(entry.getKey()) == null || row.get(entry.getKey()).toString().isBlank()) continue;
      var time = parseTime(row.get(entry.getKey()));
      if (time == null) throw upstream("运营商返回的日期格式异常", "invalid_result");
      answer.put(entry.getValue(), time);
    }
    return answer;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> business(Account a, String path, Map<String, String> params,
                                       CarrierContracts.Context context,
                                       java.util.function.Function<Map<String, Object>, Map<String, Object>> adapt) {
    String card = params.getOrDefault("iccid", params.getOrDefault("iccids", ""));
    if (!card.matches("[0-9]{18,22}")) throw Api.bad("请输入18至22位数字 ICCID");
    CarrierAuthStrategy<Account> strategy = auth(a);
    strategy.ensure(a, context);
    String[] sent = new String[1];
    var response = request(a, path, params, true, sent, context, 0, adapt);
    if (strategy == tokenAuth && response.error() == CarrierResponse.Error.AUTH_EXPIRED) {
      strategy.refreshExpired(a, sent[0], context);
      response = request(a, path, params, true, new String[1], context, 1, adapt);
    }
    if (response.error() != CarrierResponse.Error.NONE) throw new CarrierFailure("运营商查询失败", response.status().equals("0") ? "invalid_result" : response.status(), response.error());
    return (Map<String, Object>) response.result();
  }

  private CarrierResponse request(Account a, String path, Map<String, String> params, boolean business,
                                  String[] sent, CarrierContracts.Context context, int attempt,
                                  java.util.function.Function<Map<String, Object>, Map<String, Object>> adapt) {
    var endpoint = ENDPOINTS.stream().filter(e -> e.path().equals(path)).findFirst()
        .orElseThrow(() -> Api.bad("运营商接口未实现"));
    int cards = business ? List.of("iccids","msisdns","imsis","iccid","msisdn").stream().filter(params::containsKey).findFirst().map(k -> params.get(k).split("[,_]",-1).length).orElse(0) : 0;
    // Auth requests use the same bucket/priority, but must not consume a fallback circuit probe.
    var callContext = business ? context : new CarrierContracts.Context(context.priority(), false);
    return execute(a, endpoint, cards, business ? params.getOrDefault("iccid", params.get("iccids")) : null, callContext, attempt, markSent -> {
      try {
        HttpRequest request = auth(a).build(a, path, params, business, sent);
        markSent.run();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300)
          throw upstream("运营商 HTTP 请求失败", "http_" + response.statusCode());
        Map<String, Object> raw = json.readerFor(new TypeReference<Map<String, Object>>() {})
            .with(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .readValue(response.body());
        if (raw == null) throw upstream("运营商返回空响应", "invalid_result");
        var normalized = CarrierResponse.cmcc(raw, a.method().equals("ak_sk"), path);
        if (normalized.error() != CarrierResponse.Error.NONE) return normalized;
        if (!business) { adapt.apply(normalized.envelope()); return normalized; }
        return new CarrierResponse(normalized.status(), normalized.message(), adapt.apply(normalized.envelope()), normalized.error());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw upstream("运营商请求已中断", "interrupted");
      } catch (java.io.IOException | IllegalArgumentException e) {
        // Exception messages/GET URLs can include credentials; never expose them.
        throw upstream("运营商连接失败、超时或响应格式异常", "transport_error");
      }
    });
  }

  static String signature(String secret, String path, String sortedBody) {
    return CmccAkAuth.signature(secret, path, sortedBody);
  }
  static String code(Map<String, Object> data) { return Objects.toString(data.get("status"), "-1"); }
  @SuppressWarnings("unchecked")
  static Map<String, Object> first(Map<String, Object> data) {
    if (data.get("result") instanceof List<?> list && !list.isEmpty() && list.getFirst() instanceof Map<?, ?> row)
      return (Map<String, Object>) row;
    throw upstream("运营商未返回查询结果", "empty_result");
  }
  static Api.Failure upstream(String message, String code) {
    return new CarrierFailure(message, code);
  }

  static LocalDateTime parseTime(Object value) {
    String s = Objects.toString(value, "").trim();
    if (s.matches("[0-9]{8}")) {
      try { return LocalDate.parse(s, DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(); }
      catch (DateTimeException ignored) { return null; }
    }
    if (s.matches("[0-9]{14,}")) {
      try { return LocalDateTime.parse(s.substring(0, 14), DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withResolverStyle(ResolverStyle.STRICT)); }
      catch (DateTimeException ignored) { return null; }
    }
    for (String pattern : List.of("uuuu-MM-dd HH:mm:ss", "uuuu-MM-dd'T'HH:mm:ss", "uuuu-MM-dd HH:mm")) {
      int length = pattern.contains("ss") ? 19 : 16;
      try { return LocalDateTime.parse(s.substring(0, Math.min(length, s.length())), DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT)); }
      catch (DateTimeException ignored) { }
    }
    try { return LocalDate.parse(s.substring(0, Math.min(10, s.length()))).atStartOfDay(); }
    catch (DateTimeException ignored) { return null; }
  }
}
