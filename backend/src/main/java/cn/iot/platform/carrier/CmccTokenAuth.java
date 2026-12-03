package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import java.math.BigDecimal;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import cn.iot.platform.carrier.CmccClient.*;
import static cn.iot.platform.carrier.CmccClient.*;

/** Shared-token adoption and guarded issuance, ported from the legacy client without policy changes. */
final class CmccTokenAuth implements CarrierAuthStrategy<CmccClient.Account> {
  @FunctionalInterface interface TokenRequester {
    Map<String, Object> fetch(Account account, Map<String, String> params, CarrierContracts.Context context);
  }
  private record Fetched(Token token, long ttl) {}
  private record Key(long id, String fingerprint) {}
  private static final class State {
    volatile Token token;
    long adoptedAt, issuedAt, attemptedAt;
    final ArrayDeque<Long> issues = new ArrayDeque<>();
  }
  private final ConcurrentMap<Key, State> states = new ConcurrentHashMap<>();
  private final TokenStore tokens;
  private final String onelink;
  private final Clock clock;
  private final TokenRequester requester;
  CmccTokenAuth(TokenStore tokens, String onelink, Clock clock, TokenRequester requester) {
    this.tokens = tokens; this.onelink = onelink; this.clock = clock; this.requester = requester;
  }
  private State state(Account a) {
    try {
      String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
          (a.appid() + "\0" + a.password()).getBytes(StandardCharsets.UTF_8)));
      return states.computeIfAbsent(new Key(a.id(), fingerprint), ignored -> new State());
    } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
  }
  @Override public void invalidate(long id) { states.keySet().removeIf(k -> k.id() == id); }
  @Override public void ensure(Account a, CarrierContracts.Context context) { ensureToken(a, state(a), context); }
  @Override public void refreshExpired(Account a, String sent, CarrierContracts.Context context) {
    refresh(a, state(a), sent, true, context);
  }
  @Override public HttpRequest build(Account a, String path, Map<String, String> params,
                                     boolean business, String[] sent) {
    var query = new LinkedHashMap<String, String>(params);
    query.put("transid", transid(a.appid()));
    if (business) {
      // Send-time lookup, after gate/rate wait; never send a stale queued snapshot.
      Token current = state(a).token;
      if (current == null || !current.valid(clock.instant()))
        throw upstream("移动 Token 已到期，请重新查询", "token_unavailable");
      sent[0] = current.value(); query.put("token", sent[0]);
    }
    String encoded = String.join("&", query.entrySet().stream()
        .map(e -> encode(e.getKey()) + "=" + encode(e.getValue())).toList());
    return HttpRequest.newBuilder(URI.create(onelink + path + "?" + encoded))
        .timeout(Duration.ofSeconds(15)).header("Accept", "application/json").GET().build();
  }
  private Token ensureToken(Account a, State s, CarrierContracts.Context context) {
    synchronized (s) {
      if (s.token != null && s.token.valid(clock.instant())) return s.token;
      Token stored = tokens.read(a.id());
      if (stored != null && stored.valid(clock.instant())
          && Duration.between(clock.instant(), stored.expiresAt()).toSeconds() > 600) {
        s.token = stored;
        return stored;
      }
      refresh(a, s, null, false, context);
      if (s.token == null || !s.token.valid(clock.instant())) throw upstream("移动 Token 不可用", "token_unavailable");
      return s.token;
    }
  }

  private void refresh(Account a, State s, String sent, boolean force, CarrierContracts.Context context) {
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
        Fetched fetched = fetchToken(a, s, false, context);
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
        Token issued = fetchToken(a, s, true, context).token();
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

  private Fetched fetchToken(Account a, State s, boolean issue, CarrierContracts.Context context) {
    var params = new LinkedHashMap<String, String>();
    params.put("appid", a.appid());
    params.put("password", a.password());
    if (!issue) params.put("refresh", "0"); // Legacy issuance omits refresh; it does not send refresh=1.
    var data = requester.fetch(a, params, context);
    if (!"0".equals(code(data))) throw upstream("移动 Token 获取失败", code(data));
    var row = first(validateResponse(data));
    String token = row.get("token").toString();
    long ttl;
    try { ttl = new BigDecimal(Objects.toString(row.get("ttl"), "0")).longValue(); }
    catch (NumberFormatException ignored) { ttl = 0; }
    return new Fetched(new Token(token, clock.instant().plusSeconds(issue || ttl <= 0 ? 3600 : ttl)), ttl);
  }

  static Map<String, Object> validateResponse(Map<String, Object> data) {
    String token = Objects.toString(first(data).get("token"), "");
    if (token.isBlank() || token.length() > 500) throw upstream("移动未返回有效 Token", "invalid_result");
    return data;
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
}
