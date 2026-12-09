package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class YiranCmClient extends BaseCarrierClient {
  static final String CODE = "YIRAN_CM";
  static final String NAME = "意然CM";
  static final List<String> MODES = List.of("info", "status", "usage", "both", "details");
  private static final CarrierContracts.Endpoint BASIC = endpoint("sim_basic_info");
  private static final CarrierContracts.Endpoint USAGE = endpoint("sim_usage");
  private final ObjectMapper json;
  private final String baseUrl;
  private final String appId;
  private final String appSecret;
  private final HttpClient http = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(10))
      .followRedirects(HttpClient.Redirect.NEVER)
      .build();

  YiranCmClient(ObjectMapper json, JdbcCarrierCallLogs logs,
      @Value("${YIRAN_CM_BASE_URL:}") String baseUrl,
      @Value("${YIRAN_CM_APP_ID:}") String appId,
      @Value("${YIRAN_CM_APP_SECRET:}") String appSecret) {
    super(new CarrierCallGate(), new CarrierFallbackCircuit(), logs);
    this.json = json;
    this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
    this.appId = appId;
    this.appSecret = appSecret;
  }

  private static CarrierContracts.Endpoint endpoint(String name) {
    return new CarrierContracts.Endpoint("supplier." + CODE + "." + name,
        "/httpApi/v1/query/" + name, 1, 1);
  }

  @Override public String carrierType() { return "第三方"; }

  @Override public Map<String, Boolean> capabilities() {
    var result = CarrierContracts.noCapabilities();
    for (String name : List.of("identity", "status", "usage")) result.put(name, true);
    return result;
  }

  @Override public List<CarrierContracts.Endpoint> endpoints() { return List.of(BASIC, USAGE); }

  static List<Map<String, Object>> catalog() {
    return List.of(
        Map.of("key", BASIC.event(), "name", "卡基本信息及状态", "method", "POST", "path", BASIC.path(), "readOnly", true),
        Map.of("key", USAGE.event(), "name", "当月数据用量", "method", "POST", "path", USAGE.path(), "readOnly", true));
  }

  void requireConfiguration() {
    if (baseUrl.isBlank()) throw Api.conflict("意然CM 缺少 HTTPS BaseUrl，请配置 YIRAN_CM_BASE_URL");
    endpointUri(baseUrl, BASIC.path());
    if (appId.isBlank() || appId.length() > 32 || appSecret.isBlank())
      throw Api.conflict("请配置意然CM 的 AppId 和 AppSecret");
  }

  static URI endpointUri(String base, String path) {
    try {
      URI uri = URI.create(base);
      if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
          || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
          || uri.getPort() == 0 || uri.getPort() > 65535)
        throw new IllegalArgumentException();
      return URI.create(base + path);
    } catch (IllegalArgumentException e) {
      throw Api.conflict("意然CM BaseUrl 必须为有效的 HTTPS 接口基地址");
    }
  }

  static String signature(String appId, String transId, String timestamp, String secret) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("MD5")
          .digest((appId + transId + timestamp + secret).getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("MD5 unavailable", e);
    }
  }

  CarrierResponse query(CmccClient.Account account, String operation, String iccid,
      CarrierContracts.Context context) {
    var endpoint = switch (operation) {
      case "info", "status", "basic_status" -> BASIC;
      case "usage" -> USAGE;
      default -> throw Api.bad("意然CM 不支持此查询");
    };
    if (!validIccid(iccid)) throw Api.bad("ICCID格式错误");
    requireConfiguration();
    URI uri = endpointUri(baseUrl, endpoint.path());
    return execute(account, endpoint, 1, iccid, context, 0, sent -> {
      try {
        var payload = endpoint == USAGE ? Map.of("iccids", iccid, "usageType", "gs") : Map.of("iccids", iccid);
        String transId = UUID.randomUUID().toString();
        String timestamp = Long.toString(Instant.now().toEpochMilli());
        var request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("AppId", appId)
            .header("TransId", transId)
            .header("Timestamp", timestamp)
            .header("Ciphertext", signature(appId, transId, timestamp, appSecret))
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)))
            .build();
        sent.run();
        var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() < 200 || response.statusCode() >= 300)
          throw failure("意然CM HTTP 查询失败", "http_" + response.statusCode());
        Map<String, Object> raw;
        try {
          raw = json.readerFor(Map.class).with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
              .readValue(response.body());
        } catch (IOException e) {
          throw failure("意然CM 响应格式异常", "invalid_result");
        }
        return parseResponse(raw);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw failure("意然CM 查询中断", "interrupted");
      } catch (IOException e) {
        throw failure("意然CM 连接失败", "transport_error");
      }
    });
  }

  static boolean validIccid(String iccid) {
    return iccid != null && iccid.matches("[0-9A-Za-z]{18,20}");
  }

  static CarrierResponse parseResponse(Map<String, Object> raw) {
    String code = raw == null ? "" : Objects.toString(raw.get("code"), "");
    Object data = raw == null ? null : raw.get("data");
    if (data instanceof Map<?, ?> wrapped) data = wrapped.get("data");
    var error = switch (code) {
      case "000" -> data instanceof List<?> ? CarrierResponse.Error.NONE : CarrierResponse.Error.INVALID_RESPONSE;
      case "403" -> CarrierResponse.Error.SIGNATURE_INVALID;
      case "406", "407" -> CarrierResponse.Error.NOT_OWNED;
      case "500", "501", "502", "600" -> CarrierResponse.Error.INVALID_ARGUMENT;
      case "601" -> CarrierResponse.Error.NOT_FOUND;
      case "999" -> CarrierResponse.Error.UPSTREAM;
      default -> CarrierResponse.Error.INVALID_RESPONSE;
    };
    return new CarrierResponse(CarrierResponse.safeCode(code),
        error == CarrierResponse.Error.NONE ? "success" : error.name(),
        error == CarrierResponse.Error.NONE ? data : List.of(), error);
  }
}
