package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Port of services/carrier/cmcc.py: platform authentication and read-only single SIM queries. */
@Component
public class CmccClient {
  static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
  static final Map<String, String> STATUSES = Map.of(
      "1", "待激活", "2", "已激活", "4", "停机", "6", "可测试", "7", "库存", "8", "预销户");
  record Account(long id, String method, String appid, String password, String ak, String sk,
                 int rate, int concurrency) {
    // Credentials must never appear in generated record diagnostics.
    @Override public String toString() { return "CMCC account " + id + " (" + method + ")"; }
  }
  record Token(String value, Instant expiresAt) {
    boolean valid(Instant now) { return value != null && !value.isBlank() && expiresAt.isAfter(now); }
    @Override public String toString() { return "CMCC token [redacted]"; }
  }
  private record Fetched(Token token, long ttl) {}
  interface TokenStore {
    Token read(long id);
    void write(long id, Token token);
    void failed(long id);
  }
  private static final class State {
    volatile Token token;
    long adoptedAt, issuedAt, attemptedAt;
    final ArrayDeque<Long> issues = new ArrayDeque<>();
    final Semaphore gate;
    double permits;
    long refilledAt = System.nanoTime();
    State(Account a) {
      permits = a.rate();
      gate = new Semaphore(Math.max(a.concurrency(), Math.max(1, a.rate()) * 2), true);
    }
  }
  private record Key(long id, String fingerprint) {}
  private final ConcurrentMap<Key, State> states = new ConcurrentHashMap<>();
  private final ObjectMapper json;
  private final TokenStore tokens;
  private final HttpClient http;
  private final String onelink, aiot;
  private final Clock clock;

  @org.springframework.beans.factory.annotation.Autowired
  public CmccClient(ObjectMapper json, JdbcCmccTokens tokens,
      @Value("${cmcc.onelink-base-url:https://api.iot.10086.cn/v5/ec}") String onelink,
      @Value("${cmcc.aiot-base-url:https://cmp.api.cmaiot.cn}") String aiot) {
    this(json, tokens, onelink, aiot, Clock.system(ZONE));
  }
  CmccClient(ObjectMapper json, TokenStore tokens, String onelink, String aiot, Clock clock) {
    this.json = json;
    this.tokens = tokens;
    this.onelink = onelink.replaceAll("/+$", "");
    this.aiot = aiot.replaceAll("/+$", "");
    this.clock = clock;
    this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NEVER).build();
  }

  private State state(Account a) {
    String fingerprint;
    try {
      fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
          (a.method() + "\0" + a.appid() + "\0" + a.password() + "\0" + a.ak() + "\0" + a.sk()
              + "\0" + a.rate() + "\0" + a.concurrency()).getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    return states.computeIfAbsent(new Key(a.id(), fingerprint), key -> new State(a));
  }

  void invalidate(long id) { states.keySet().removeIf(k -> k.id() == id); }

  public Map<String, Object> status(Account a, String iccid) {
    var data = business(a, "/query/sim-status", iccid);
    var result = first(data);
    String raw = Objects.toString(result.get("cardStatus"), "");
    String label = STATUSES.get(raw);
    if (label == null) throw upstream("运营商未返回可识别的卡状态", "invalid_result");
    var answer = new LinkedHashMap<String, Object>();
    answer.put("carrier_card_status", label);
    answer.put("carrier_status_code", raw);
    answer.put("carrier_status_changed_at", parseTime(result.get("lastChangeDate")));
    return answer;
  }

  public Map<String, Object> usage(Account a, String iccid) {
    var result = first(business(a, "/query/sim-data-usage-inpool", iccid));
    Object apnList = result.get("apnList");
    if (!(Objects.requireNonNullElse(apnList, List.of()) instanceof List<?> apns))
      throw upstream("运营商未返回流量数据", "invalid_result");
    double bytes = 0;
    for (Object item : apns) {
      if (!(item instanceof Map<?, ?> apn)) throw upstream("运营商流量格式异常", "invalid_result");
      Object raw = apn.get("apnUseAmount");
      try {
        // The legacy poller sums APN bytes and divides by 1024*1024, rounding to two decimals.
        bytes += raw == null || raw.toString().isEmpty() ? 0 : Double.parseDouble(raw.toString());
      } catch (NumberFormatException ignored) { /* Legacy: skip nonnumeric APN amounts. */ }
    }
    if (!Double.isFinite(bytes)) throw upstream("运营商流量数值异常", "invalid_result");
    // Construct from the binary double to preserve Python round(float_bytes / 1048576, 2).
    BigDecimal mb = new BigDecimal(bytes / (1024 * 1024)).setScale(2, RoundingMode.HALF_EVEN);
    if (mb.abs().compareTo(new BigDecimal("1000000000000")) >= 0)
      throw upstream("运营商流量超出本地存储范围", "invalid_result");
    return Map.of("flow_used", mb, "unit", "MB");
  }

  private Map<String, Object> business(Account a, String path, String iccid) {
    State s = state(a);
    if (!a.method().equals("ak_sk")) ensureToken(a, s);
    String[] sent = new String[1];
    var data = request(a, s, path, Map.of("iccid", iccid), true, sent);
    if (!a.method().equals("ak_sk") && "12021".equals(code(data))) {
      refresh(a, s, sent[0], true);
      data = request(a, s, path, Map.of("iccid", iccid), true, new String[1]);
    }
    if (!"0".equals(code(data))) throw upstream("运营商查询失败", code(data));
    return data;
  }

  private Token ensureToken(Account a, State s) {
    synchronized (s) {
      if (s.token != null && s.token.valid(clock.instant())) return s.token;
      Token stored = tokens.read(a.id());
      if (stored != null && stored.valid(clock.instant())
          && Duration.between(clock.instant(), stored.expiresAt()).toSeconds() > 600) {
        s.token = stored;
        return stored;
      }
      refresh(a, s, null, false);
      if (s.token == null || !s.token.valid(clock.instant())) throw upstream("移动 Token 不可用", "token_unavailable");
      return s.token;
    }
  }

  private void refresh(Account a, State s, String sent, boolean force) {
    synchronized (s) {
      Instant now = clock.instant();
      long millis = now.toEpochMilli();
      if (force && s.token != null && s.token.valid(now) && sent != null && !sent.equals(s.token.value())) return;
      Token stored = tokens.read(a.id());
      if (stored != null && stored.valid(now) && Duration.between(now, stored.expiresAt()).toSeconds() > 600
          && (s.token == null || !stored.value().equals(s.token.value()))) {
        s.token = stored;
        return;
      }
      // Legacy: adopt before issue; a burst of 12021 responses must never issue N new tokens.
      if (s.adoptedAt != 0 && millis - s.adoptedAt < 5000 && s.token != null && s.token.valid(now)) return;
      Token before = s.token;
      try {
        Fetched fetched = fetchToken(a, s, false);
        Token adopted = fetched.token();
        s.token = adopted;
        s.adoptedAt = millis;
        tokens.write(a.id(), adopted);
        boolean changed = before == null || !before.value().equals(adopted.value());
        long ttl = fetched.ttl();
        if (force && changed || ttl >= 600) return;
      } catch (Api.Failure failure) {
        // No current token: fall back to issuance, subject to the legacy storm/cooldown guards.
      }
      while (!s.issues.isEmpty() && millis - s.issues.peekFirst() >= 60_000) s.issues.removeFirst();
      // Legacy refresh_account_token returns False at the forced issuance floor: no retry.
      if (force && s.issuedAt != 0 && millis - s.issuedAt < 10_000
          || s.issues.size() >= 20
          || !force && s.attemptedAt != 0 && millis - s.attemptedAt < 180_000)
        throw upstream("Token 续期冷却中，请稍后重试", "token_cooldown");
      s.attemptedAt = millis;
      try {
        Token issued = fetchToken(a, s, true).token();
        s.token = issued;
        tokens.write(a.id(), issued);
        s.issuedAt = millis;
        s.issues.addLast(millis);
      } catch (Api.Failure failure) {
        tokens.failed(a.id());
        throw failure;
      }
    }
  }

  private Fetched fetchToken(Account a, State s, boolean issue) {
    var params = new LinkedHashMap<String, String>();
    params.put("appid", a.appid());
    params.put("password", a.password());
    if (!issue) params.put("refresh", "0"); // Legacy issuance omits refresh; it does not send refresh=1.
    var data = request(a, s, "/get/token", params, false, new String[1]);
    if (!"0".equals(code(data))) throw upstream("移动 Token 获取失败", code(data));
    var row = first(data);
    String token = Objects.toString(row.get("token"), "");
    if (token.isBlank() || token.length() > 500) throw upstream("移动未返回有效 Token", "invalid_result");
    long ttl;
    try { ttl = new BigDecimal(Objects.toString(row.get("ttl"), "0")).longValue(); }
    catch (NumberFormatException ignored) { ttl = 0; }
    return new Fetched(new Token(token, clock.instant().plusSeconds(issue || ttl <= 0 ? 3600 : ttl)), ttl);
  }

  private void acquire(Account a, State s) {
    if (a.rate() <= 0) return;
    synchronized (s.gate) {
      while (true) {
        long now = System.nanoTime();
        s.permits = Math.min(a.rate(), s.permits + (now - s.refilledAt) / 1e9 * a.rate());
        s.refilledAt = now;
        if (s.permits >= 1) { s.permits--; return; }
        try { TimeUnit.NANOSECONDS.timedWait(s.gate, Math.max(1, (long) ((1 - s.permits) / a.rate() * 1e9))); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw upstream("运营商请求已中断", "interrupted"); }
      }
    }
  }

  private Map<String, Object> request(Account a, State s, String path, Map<String, String> params,
                                     boolean business, String[] sent) {
    acquire(a, s);
    if (business && !a.method().equals("ak_sk")) ensureToken(a, s);
    boolean acquired = false;
    try {
      s.gate.acquire();
      acquired = true;
      HttpRequest request;
      if (a.method().equals("ak_sk")) {
        String akPath = "/cmp/v5/ec" + path;
        var body = new TreeMap<String, String>(params);
        body.keySet().removeAll(Set.of("token", "transid", "refresh"));
        body.put("ak", a.ak());
        body.put("timestamp", String.valueOf(clock.instant().getEpochSecond()));
        body.put("nonce", UUID.randomUUID().toString());
        String payload = json.writeValueAsString(body);
        request = HttpRequest.newBuilder(URI.create(aiot + akPath)).timeout(Duration.ofSeconds(15))
            .header("Content-Type", "application/json; charset=utf-8").header("Accept", "application/json")
            .header("Authorization", "Bearer method=HmacSHA256&sign=" + signature(a.sk(), akPath, payload))
            .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8)).build();
      } else {
        var query = new LinkedHashMap<String, String>(params);
        query.put("transid", transid(a.appid()));
        if (business) {
          // Read at send time, after rate/gate wait. Avoid stale queued token snapshots.
          Token current = s.token;
          if (current == null || !current.valid(clock.instant()))
            throw upstream("移动 Token 已到期，请重新查询", "token_unavailable");
          sent[0] = current.value();
          query.put("token", sent[0]);
        }
        String encoded = String.join("&", query.entrySet().stream()
            .map(e -> encode(e.getKey()) + "=" + encode(e.getValue())).toList());
        request = HttpRequest.newBuilder(URI.create(onelink + path + "?" + encoded))
            .timeout(Duration.ofSeconds(15)).header("Accept", "application/json").GET().build();
      }
      var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (response.statusCode() < 200 || response.statusCode() >= 300)
        throw upstream("运营商 HTTP 请求失败", "http_" + response.statusCode());
      Map<String, Object> data = json.readValue(response.body(), new TypeReference<>() {});
      if (data == null) throw upstream("运营商返回空响应", "invalid_result");
      if (a.method().equals("ak_sk")) {
        Object value = data.get("data");
        data = Map.of("status", Objects.toString(data.get("code"), "-1"), "result",
            value instanceof List<?> ? value : value instanceof Map<?, ?> ? List.of(value) : List.of());
      }
      return data;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw upstream("运营商请求已中断", "interrupted");
    } catch (java.io.IOException | IllegalArgumentException e) {
      // Never return/log exception text: GET URLs contain passwords and tokens.
      throw upstream("运营商连接失败、超时或响应格式异常", "transport_error");
    } finally { if (acquired) s.gate.release(); }
  }

  static String signature(String secret, String path, String sortedBody) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return Base64.getEncoder().encodeToString(mac.doFinal((path + "\n\n" + sortedBody).getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) { throw new IllegalStateException("Cannot sign CMCC request"); }
  }
  private String transid(String appid) {
    byte[] bytes = new byte[4];
    new SecureRandom().nextBytes(bytes);
    return appid + DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZONE).format(clock.instant())
        + HexFormat.of().withUpperCase().formatHex(bytes);
  }
  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
  }
  private static String code(Map<String, Object> data) { return Objects.toString(data.get("status"), "-1"); }
  @SuppressWarnings("unchecked")
  private static Map<String, Object> first(Map<String, Object> data) {
    if (data.get("result") instanceof List<?> list && !list.isEmpty() && list.getFirst() instanceof Map<?, ?> row)
      return (Map<String, Object>) row;
    throw upstream("运营商未返回查询结果", "empty_result");
  }
  static Api.Failure upstream(String message, String code) {
    String safe = code.matches("[a-zA-Z0-9_-]{1,32}") ? code : "unknown";
    return new Api.Failure(502, 5002, message + "（" + safe + "）");
  }
  static LocalDateTime parseTime(Object value) {
    String s = Objects.toString(value, "").trim();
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
