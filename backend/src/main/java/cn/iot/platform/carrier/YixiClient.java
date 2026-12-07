package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import com.fasterxml.jackson.databind.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Component;

/** Read-only Shanghai Yixi adapter. No card lifecycle/order commands are exposed. */
@Component
public class YixiClient extends BaseCarrierClient {
  static final String CODE = "SHANGHAI_YIXI";
  static final String DEFAULT_BASE = "http://global.anhuiyk.cn:8006";
  static final String PATH = "/m2m_api/v1/query/";
  static final Map<String, String> METHODS =
      Map.of(
          "info",
          "getSIMInfo",
          "status",
          "queryCardMainStatus",
          "usage",
          "queryTraffic",
          "package",
          "getSIMInfo",
          "daily",
          "queryTrafficByDate",
          "monthly",
          "queryTrafficByDate",
          "packages",
          "packageList",
          "pools",
          "getPoolList",
          "cards",
          "getSIMList");

  static List<Map<String, Object>> catalog() {
    return METHODS.entrySet().stream()
        .sorted(Map.Entry.comparingByKey())
        .map(
            e ->
                Map.<String, Object>of(
                    "key",
                    e.getValue() + ":" + e.getKey(),
                    "name",
                    e.getKey(),
                    "method",
                    "POST",
                    "path",
                    PATH,
                    "readOnly",
                    true))
        .toList();
  }

  private final ObjectMapper json;
  private final YixiAuthStrategy auth;
  private SupplierEndpointPolicy endpointPolicy = new SupplierEndpointPolicy(SupplierEndpointPolicy.DEFAULT_ORIGINS);
  @org.springframework.beans.factory.annotation.Autowired
  public void endpointPolicy(SupplierEndpointPolicy policy) { this.endpointPolicy = policy; }
  private final HttpClient http =
      HttpClient.newBuilder()
          .connectTimeout(Duration.ofSeconds(15))
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();

  public YixiClient(ObjectMapper json, JdbcCarrierCallLogs logs) {
    super(new CarrierCallGate(), new CarrierFallbackCircuit(), logs);
    this.json = json;
    auth = new YixiAuthStrategy(json);
  }

  public String carrierType() {
    return "第三方";
  }

  public Map<String, Boolean> capabilities() {
    var result = CarrierContracts.noCapabilities();
    for (String name :
        List.of("identity", "status", "usage", "daily_usage", "monthly_usage", "remote_pools"))
      result.put(name, true);
    return result;
  }

  public List<CarrierContracts.Endpoint> endpoints() {
    return METHODS.values().stream()
        .distinct()
        .sorted()
        .map(method -> new CarrierContracts.Endpoint("supplier." + CODE + "." + method, PATH, 1, 1))
        .toList();
  }

  CarrierResponse query(
      CmccClient.Account account,
      Map<String, Object> row,
      String operation,
      String iccid,
      Map<String, Object> parameters,
      CarrierContracts.Context context) {
    String method = METHODS.get(operation);
    if (method == null) throw Api.bad("上海伊息不支持此查询");
    var params = new LinkedHashMap<String, String>();
    params.put("method", method);
    boolean card = !Set.of("packages", "pools", "cards").contains(operation);
    if (card) {
      if (iccid == null || !iccid.matches("[0-9A-Za-z]{18,20}")) throw Api.bad("ICCID格式错误");
      params.put("iccid", iccid);
    }
    if (operation.equals("cards")) {
      String page = Objects.toString(parameters.getOrDefault("pageIndex", "0"));
      if (!page.matches("[0-9]{1,6}")) throw Api.bad("卡列表页码格式错误");
      params.put("pageIndex", page);
    }
    if (Set.of("daily", "monthly").contains(operation)) {
      try {
        String value = Objects.toString(parameters.get("date"), "");
        LocalDate start, end;
        if (operation.equals("daily")) {
          start = LocalDate.parse(value, DateTimeFormatter.BASIC_ISO_DATE);
          end = start;
        } else {
          var month = YearMonth.parse(value, DateTimeFormatter.ofPattern("uuuuMM"));
          start = month.atDay(1);
          end = month.atEndOfMonth();
        }
        params.put("startDate", start.format(DateTimeFormatter.BASIC_ISO_DATE));
        params.put("endDate", end.format(DateTimeFormatter.BASIC_ISO_DATE));
      } catch (DateTimeException e) {
        throw Api.bad("历史流量日期格式错误");
      }
    }
    String base = LegacySupplierClient.base(row);
    // Accept the platform root or the documented complete v1 endpoint.
    String url = base.endsWith("/m2m_api/v1/query") ? base + "/" : base + PATH;
    endpointPolicy.check(url);
    return execute(
        account,
        new CarrierContracts.Endpoint("supplier." + CODE + "." + method, PATH, 1, 1),
        card ? 1 : 0,
        card ? iccid : null,
        context,
        0,
        sent -> {
          try {
            var request = auth.build(account, url, params, true, null);
            sent.run();
            var response =
                http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300)
              throw failure("伊息 HTTP 查询失败", "http_" + response.statusCode());
            Map<String, Object> raw;
            try {
              raw =
                  json.readerFor(Map.class)
                      .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                      .readValue(response.body());
            } catch (java.io.IOException e) {
              throw failure("伊息响应格式异常", "invalid_result");
            }
            if (raw == null) throw failure("伊息响应为空", "invalid_result");
            String code = Objects.toString(raw.get("resultCode"), "invalid_result");
            var error =
                code.equals("0")
                    ? CarrierResponse.Error.NONE
                    : code.equals("301")
                        ? CarrierResponse.Error.NOT_FOUND
                        : CarrierResponse.Error.UPSTREAM;
            Object data = raw.get("description");
            if (error == CarrierResponse.Error.NONE
                && !(data instanceof Map || data instanceof List))
              error = CarrierResponse.Error.INVALID_RESPONSE;
            return new CarrierResponse(
                CarrierResponse.safeCode(code),
                error == CarrierResponse.Error.NONE ? "success" : error.name(),
                data == null ? List.of() : data,
                error);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failure("伊息查询中断", "interrupted");
          } catch (java.io.IOException e) {
            throw failure("伊息连接失败", "transport_error");
          }
        });
  }
}
