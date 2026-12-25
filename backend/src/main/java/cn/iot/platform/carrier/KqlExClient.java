package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import cn.iot.platform.common.Values;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.GeneralSecurityException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class KqlExClient extends BaseCarrierClient {
  static final String CODE = "KQL_EX";
  static final String NAME = "康琪乐EX";
  static final List<String> MODES = List.of("info", "status", "usage", "both", "details");
  private static final CarrierContracts.Endpoint BASIC = endpoint("simcard/info");
  private static final CarrierContracts.Endpoint USAGE = endpoint("simcard/flow");
  private final ObjectMapper json;
  private final String baseUrl;
  private final String appId;
  private final String appSecret;
  private final HttpClient http = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(10))
      .followRedirects(HttpClient.Redirect.NEVER)
      .build();

  KqlExClient(ObjectMapper json, JdbcCarrierCallLogs logs,
      @Value("${KQL_EX_BASE_URL:}") String baseUrl,
      @Value("${KQL_EX_API_ID:}") String appId,
      @Value("${KQL_EX_API_SECRET:}") String appSecret) {
    super(new CarrierCallGate(), new CarrierFallbackCircuit(), logs);
    this.json = json;
    this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
    this.appId = appId;
    this.appSecret = appSecret;
  }

  private static CarrierContracts.Endpoint endpoint(String name) {
    int limit = name.endsWith("/batch") ? 5000 : 1;
    return new CarrierContracts.Endpoint("supplier." + CODE + "." + name,
        "/" + name, limit, limit);
  }

  @Override public String carrierType() { return "第三方"; }

  @Override public Map<String, Boolean> capabilities() {
    var result = CarrierContracts.noCapabilities();
    for (String name : List.of("identity", "status", "usage")) result.put(name, true);
    return result;
  }

  private static final Map<String, String> READ_ENDPOINTS = Map.of(
      "account/info", "账户信息", "simcard/info", "单卡详情", "simcard/info/batch", "批量卡详情",
      "simcard/list", "卡列表", "simcard/flow", "单卡流量", "simcard/flow/batch", "批量流量",
      "pool/list", "流量池列表", "pool/usage", "流量池用量",
      "pool/members", "流量池成员", "package/list", "可售套餐");

  @Override public List<CarrierContracts.Endpoint> endpoints() {
    return READ_ENDPOINTS.keySet().stream().sorted().map(KqlExClient::endpoint).toList();
  }

  static List<Map<String, Object>> catalog() {
    return READ_ENDPOINTS.entrySet().stream().sorted(Map.Entry.comparingByKey())
        .map(e -> Map.<String,Object>of("key", e.getKey(), "name", e.getValue(),
            "method", "POST", "path", "/" + e.getKey(), "readOnly", true)).toList();
  }

  CarrierResponse preview(CmccClient.Account account, String path, Map<String,Object> payload) {
    if (!READ_ENDPOINTS.containsKey(path)) throw Api.bad("康琪乐EX 不支持此只读接口");
    validateParameters(path, payload);
    return request(account, endpoint(path), payload, "", CarrierContracts.Context.manual());
  }

  static void validateParameters(String path, Map<String,Object> payload) {
    var allowed = switch (path) {
      case "account/info" -> Set.<String>of();
      case "simcard/info" -> Set.of("iccid", "msisdn");
      case "simcard/flow" -> Set.of("iccid");
      case "simcard/info/batch", "simcard/flow/batch" -> Set.of("iccids");
      case "simcard/list" -> Set.of("page", "size", "status", "lifecycle", "pool_id", "package_name", "expire_start", "expire_end", "keyword");
      case "pool/list" -> Set.of("page", "size", "status");
      case "pool/usage" -> Set.of("pool_id");
      case "pool/members" -> Set.of("pool_id", "page", "size");
      case "package/list" -> Set.of("page", "size", "carrier_type");
      default -> throw Api.bad("康琪乐EX 不支持此只读接口");
    };
    Values.only(payload, allowed);
    if (path.equals("simcard/info") || path.equals("simcard/flow")) {
      if (path.equals("simcard/info") && !payload.containsKey("iccid")) {
        String msisdn = Values.text(payload, "msisdn", 20, true);
        if (!msisdn.matches("[0-9]{1,20}")) throw Api.bad("手机号格式错误");
      } else if (!validIccid(Values.text(payload, "iccid", 20, true))) throw Api.bad("ICCID格式错误");
    }
    if (path.endsWith("/batch")) {
      if (!(payload.get("iccids") instanceof List<?> cards) || cards.isEmpty() || cards.size() > 5000
          || cards.stream().anyMatch(card -> !(card instanceof String value) || !validIccid(value)))
        throw Api.bad("请填写 1 至 5000 个有效 ICCID，以账户实际批量上限为准");
    }
    if (payload.containsKey("page")) Values.integer(payload.get("page"), "page", 1, Integer.MAX_VALUE);
    if (payload.containsKey("size")) Values.integer(payload.get("size"), "size", 1, 100);
    if (payload.containsKey("pool_id") || path.equals("pool/usage") || path.equals("pool/members"))
      Values.integer(payload.get("pool_id"), "pool_id", 1, Long.MAX_VALUE);
  }

  void requireConfiguration() {
    if (baseUrl.isBlank()) throw Api.conflict("康琪乐EX 缺少 HTTPS BaseUrl，请配置 KQL_EX_BASE_URL");
    endpointUri(baseUrl, BASIC.path());
    if (appId.isBlank() || appId.length() > 128 || appSecret.isBlank())
      throw Api.conflict("请配置康琪乐EX 的 API ID 和 API Secret");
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
      throw Api.conflict("康琪乐EX BaseUrl 必须为有效的 HTTPS 接口基地址");
    }
  }

  static String signature(String apiId, String timestamp, String nonce, byte[] body, String secret) {
    try {
      String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(String.join("\n", apiId, timestamp, nonce, hash)
          .getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HMAC unavailable", e);
    }
  }

  CarrierResponse query(CmccClient.Account account, String operation, String iccid,
      CarrierContracts.Context context) {
    var endpoint = switch (operation) {
      case "info", "status", "basic_status" -> BASIC;
      case "usage" -> USAGE;
      default -> throw Api.bad("康琪乐EX 不支持此查询");
    };
    if (!validIccid(iccid)) throw Api.bad("ICCID格式错误");
    return request(account, endpoint, Map.of("iccid", iccid), iccid, context);
  }

  private CarrierResponse request(CmccClient.Account account, CarrierContracts.Endpoint endpoint,
      Map<String,Object> payload, String iccid, CarrierContracts.Context context) {
    requireConfiguration();
    URI uri = endpointUri(baseUrl, endpoint.path());
    int count = payload.get("iccids") instanceof List<?> cards ? cards.size() : 1;
    return execute(account, endpoint, count, iccid, context, 0, sent -> {
      try {
        byte[] body = json.writeValueAsBytes(payload);
        String nonce = UUID.randomUUID().toString();
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        var request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("X-Api-Id", appId)
            .header("X-Timestamp", timestamp)
            .header("X-Nonce", nonce)
            .header("X-Sign", signature(appId, timestamp, nonce, body, appSecret))
            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
            .build();
        sent.run();
        var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() < 200 || response.statusCode() >= 300)
          throw failure("康琪乐EX HTTP 查询失败", "http_" + response.statusCode());
        Map<String, Object> raw;
        try {
          raw = json.readerFor(Map.class).with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
              .readValue(response.body());
        } catch (IOException e) {
          throw failure("康琪乐EX 响应格式异常", "invalid_result");
        }
        return parseResponse(raw);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw failure("康琪乐EX 查询中断", "interrupted");
      } catch (IOException e) {
        throw failure("康琪乐EX 连接失败", "transport_error");
      }
    });
  }

  static boolean validIccid(String iccid) {
    return iccid != null && iccid.matches("[0-9A-Za-z]{20}");
  }

  static CarrierResponse parseResponse(Map<String, Object> raw) {
    String code = raw == null ? "" : Objects.toString(raw.get("code"), "");
    Object data = raw == null ? null : raw.get("data");
    var error = switch (code) {
      case "0" -> data instanceof Map<?, ?> || data instanceof List<?> ? CarrierResponse.Error.NONE : CarrierResponse.Error.INVALID_RESPONSE;
      case "40101", "40102", "40104" -> CarrierResponse.Error.SIGNATURE_INVALID;
      case "40103" -> CarrierResponse.Error.AUTH_EXPIRED;
      case "40105", "40301", "40302" -> CarrierResponse.Error.NOT_OWNED;
      case "40001" -> CarrierResponse.Error.INVALID_ARGUMENT;
      case "40401" -> CarrierResponse.Error.NOT_FOUND;
      case "42901" -> CarrierResponse.Error.RATE_LIMITED;
      case "50000", "50001" -> CarrierResponse.Error.UPSTREAM;
      default -> CarrierResponse.Error.INVALID_RESPONSE;
    };
    return new CarrierResponse(CarrierResponse.safeCode(code),
        error == CarrierResponse.Error.NONE ? "success" : error.name(),
        error == CarrierResponse.Error.NONE ? data : List.of(), error);
  }
}
