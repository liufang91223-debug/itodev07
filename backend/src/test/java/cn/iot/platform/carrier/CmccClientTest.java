package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real HTTP against a loopback gateway; never contacts a carrier or the application database. */
class CmccClientTest {
  final ObjectMapper json = new ObjectMapper();
  final MemoryTokens store = new MemoryTokens();
  final MutableClock clock = new MutableClock();
  final List<Call> calls = new CopyOnWriteArrayList<>();
  HttpServer server;
  ExecutorService workers;
  CmccClient client;
  java.util.function.Function<Call, Object> responder;
  final CmccClient.Account app = new CmccClient.Account(1, "appid_password", "test-app", "pass +/&中文", "", "", 0, 50);
  final String iccid = "89860000000000000001";
  record Call(String method, String path, Map<String, String> query, String body, String authorization) {}
  static class MemoryTokens implements CmccClient.TokenStore {
    volatile CmccClient.Token value;
    int failures;
    public CmccClient.Token read(long id) { return value; }
    public void write(long id, CmccClient.Token token) { value = token; }
    public void failed(long id) { failures++; }
  }
  static class MutableClock extends Clock {
    Instant now = Instant.parse("2026-12-02T04:00:00Z");
    public ZoneId getZone() { return CmccClient.ZONE; }
    public Clock withZone(ZoneId zone) { return this; }
    public Instant instant() { return now; }
    void advance(long seconds) { now = now.plusSeconds(seconds); }
  }
  @BeforeEach void setup() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    workers = Executors.newVirtualThreadPerTaskExecutor();
    server.setExecutor(workers);
    responder = call -> call.path.endsWith("/get/token") ? token("adopted", 3500) : status();
    server.createContext("/", exchange -> {
      var query = new LinkedHashMap<String, String>();
      if (exchange.getRequestURI().getRawQuery() != null) {
        for (String field : exchange.getRequestURI().getRawQuery().split("&")) {
          String[] kv = field.split("=", 2);
          query.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
      }
      var call = new Call(exchange.getRequestMethod(), exchange.getRequestURI().getPath(), query,
          new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), exchange.getRequestHeaders().getFirst("Authorization"));
      calls.add(call);
      byte[] bytes;
      try {
        Object response = responder.apply(call);
        bytes = response instanceof String raw ? raw.getBytes(StandardCharsets.UTF_8) : json.writeValueAsBytes(response);
      } catch (Throwable failure) {
        bytes = "{\"status\":\"test_handler_failed\"}".getBytes(StandardCharsets.UTF_8);
      }
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, bytes.length);
      exchange.getResponseBody().write(bytes);
      exchange.close();
    });
    server.start();
    String base = "http://127.0.0.1:" + server.getAddress().getPort();
    client = new CmccClient(json, store, base + "/v5/ec", base, clock);
  }
  final List<CarrierCallObserver.Call> logged = new CopyOnWriteArrayList<>();
  void observe() {
    String base = "http://127.0.0.1:" + server.getAddress().getPort();
    client = new CmccClient(json, store, base + "/v5/ec", base, clock, logged::add);
  }
  @Test void dedicatedCommandsUseLegacyOperationsAndNeverRetryWrites() {
    stored("ready");responder=c->Map.of("status","0");
    assertTrue(client.command(app,"network_stop",iccid,"cmiot","").error()==CarrierResponse.Error.NONE);
    var stopped=calls.getLast();assertEquals("1",stopped.query.get("businessType"));assertEquals("01",stopped.query.get("functionType"));
    client.command(app,"network_resume",iccid,"cmiot","");assertEquals("0",calls.getLast().query.get("businessType"));
    client.command(app,"activate",iccid,"","待激活");assertEquals("6",calls.getLast().query.get("operType"));
    int before=calls.size();responder=c->Map.of("status","12021");client.command(app,"suspend",iccid,"","");assertEquals(before+1,calls.size());
    assertThrows(Api.Failure.class,()->client.command(app,"activate",iccid,"","已激活"));
  }
  @Test void logsEveryAuthAndRetryAttemptWithoutCredentialsAndMarksInvalidPayloadFailed() {
    observe(); stored("old-secret-token");
    responder = c -> c.path.endsWith("get/token") ? token("new-secret-token", 3500)
        : "old-secret-token".equals(c.query.get("token")) ? Map.of("status", "12021", "message", "private-data") : status();
    client.status(app, iccid);
    assertEquals(3, logged.size()); assertEquals(3, calls.size());
    assertEquals(List.of("cmcc.status", "cmcc.token", "cmcc.status"), logged.stream().map(CarrierCallObserver.Call::event).toList());
    assertEquals(List.of(1, 0, 1), logged.stream().map(CarrierCallObserver.Call::cards).toList());
    assertEquals(List.of(0, 0, 1), logged.stream().map(CarrierCallObserver.Call::attempt).toList());
    assertEquals(CarrierResponse.Error.AUTH_EXPIRED, logged.getFirst().error());
    assertEquals(CarrierResponse.Error.NONE, logged.getLast().error());
    assertFalse(logged.toString().contains("secret")); assertFalse(logged.toString().contains("private-data"));
    responder = c -> ok(Map.of("apnList", List.of(Map.of("apnUseAmount", "bad"))));
    assertThrows(Api.Failure.class, () -> client.usage(app, iccid));
    assertEquals(CarrierResponse.Error.INVALID_RESPONSE, logged.getLast().error());
    assertTrue(logged.stream().allMatch(c -> c.durationMs() >= 0));
  }
  @Test void invalidTokenPayloadIsLoggedAsFailureForAdoptionAndIssuance() {
    observe(); responder = c -> token("", 3500);
    assertThrows(Api.Failure.class, () -> client.status(app, iccid));
    assertEquals(2, calls.size()); assertEquals(2, logged.size());
    assertTrue(logged.stream().allMatch(c -> c.event().equals("cmcc.token")
        && c.cards() == 0 && c.error() == CarrierResponse.Error.INVALID_RESPONSE));
  }
  @Test void fallbackFailuresAreBoundedWithoutAffectingExplicitManualQueries() {
    observe(); stored("ready"); responder = c -> Map.of("status", "system_error");
    var fallback = new CarrierContracts.Context(CarrierContracts.Priority.POLLING, true);
    for (int i = 0; i < 3; i++) assertThrows(Api.Failure.class, () -> client.status(app, iccid, fallback));
    assertEquals(3, calls.size());
    assertThrows(Api.Failure.class, () -> client.status(app, iccid, fallback));
    assertEquals(3, calls.size()); assertEquals(3, logged.size());
    responder = c -> status(); client.status(app, iccid);
    assertEquals(4, calls.size());
  }
  @Test void fallbackRateLimitStopsAfterFirstWireAttemptAndNeverFansOut() {
    observe(); stored("ready"); responder = c -> Map.of("status", "S00004");
    var fallback = new CarrierContracts.Context(CarrierContracts.Priority.INBOUND, true);
    assertThrows(Api.Failure.class, () -> client.status(app, iccid, fallback));
    assertThrows(Api.Failure.class, () -> client.status(app, iccid, fallback));
    assertEquals(1, calls.size()); assertEquals(CarrierResponse.Error.RATE_LIMITED, logged.getFirst().error());
  }
  @Test void concurrencyOneStillAllowsTokenAdoptionWithoutNestedGateDeadlock() {
    var one = new CmccClient.Account(1, "appid_password", app.appid(), app.password(), "", "", 0, 1);
    assertTimeoutPreemptively(Duration.ofSeconds(3), () -> client.status(one, iccid));
    assertEquals(2, calls.size());
  }
  @AfterEach void teardown() { server.stop(0); workers.shutdownNow(); }
  static Map<String, Object> ok(Object row) { return Map.of("status", "0", "result", List.of(row)); }
  static Object token(String value, int ttl) { return ok(Map.of("token", value, "ttl", ttl)); }
  static Object status() { return ok(Map.of("cardStatus", "4", "lastChangeDate", "20261130153045")); }
  void stored(String token) { store.value = new CmccClient.Token(token, clock.instant().plusSeconds(3500)); }

  @Test void adoptsCachesAndSendsLegacyGetParameters() {
    var reading = client.status(app, iccid);
    client.status(app, iccid);
    assertEquals("停机", reading.get("carrier_card_status"));
    assertEquals(LocalDateTime.of(2026, 11, 30, 15, 30, 45), reading.get("carrier_status_changed_at"));
    assertEquals(3, calls.size());
    Call auth = calls.getFirst();
    assertEquals("GET", auth.method);
    assertEquals("/v5/ec/get/token", auth.path);
    assertEquals("0", auth.query.get("refresh"));
    assertEquals(app.password(), auth.query.get("password"));
    assertEquals(app.appid(), auth.query.get("appid"));
    assertTrue(auth.query.get("transid").matches("test-app20261202120000[0-9A-F]{8}"));
    assertEquals(Map.of("iccid", iccid, "token", "adopted"), new TreeMap<>(calls.get(1).query.entrySet().stream()
        .filter(e -> !e.getKey().equals("transid")).collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))));
    assertEquals(clock.instant().plusSeconds(3500), store.value.expiresAt());
  }

  @Test void reusesDatabaseTokenWithoutAuthenticationRequest() {
    stored("from-db");
    client.status(app, iccid);
    assertEquals(1, calls.size());
    assertEquals("from-db", calls.getFirst().query.get("token"));
  }

  @Test void lowTtlOrMissingTtlIssuesWithRefreshOmittedAndLifetime3600() {
    for (int ttl : List.of(100, 0)) {
      client.invalidate(1); store.value = null; calls.clear();
      responder = c -> c.path.endsWith("/get/token")
          ? token(c.query.containsKey("refresh") ? "short" : "issued", ttl) : status();
      client.status(app, iccid);
      assertEquals(3, calls.size());
      assertEquals("0", calls.getFirst().query.get("refresh"));
      assertFalse(calls.get(1).query.containsKey("refresh"));
      assertEquals("issued", calls.get(2).query.get("token"));
      assertEquals(clock.instant().plusSeconds(3600), store.value.expiresAt());
    }
  }

  @Test void failedAdoptionFallsBackToIssuance() {
    responder = c -> c.path.endsWith("/get/token")
        ? c.query.containsKey("refresh") ? Map.of("status", "12021") : token("issued", 2) : status();
    client.status(app, iccid);
    assertEquals(3, calls.size());
    assertFalse(calls.get(1).query.containsKey("refresh"));
    assertEquals("issued", store.value.value());
  }

  @Test void expiredTokenAdoptsCurrentTokenAndRetriesOnlyOnce() {
    stored("old");
    responder = c -> c.path.endsWith("/get/token") ? token("new", 100)
        : "old".equals(c.query.get("token")) ? Map.of("status", "12021") : status();
    client.status(app, iccid);
    assertEquals(3, calls.size());
    assertEquals("old", calls.getFirst().query.get("token"));
    assertEquals("0", calls.get(1).query.get("refresh"));
    assertEquals("new", calls.get(2).query.get("token"));
    assertNotEquals(calls.getFirst().query.get("transid"), calls.get(2).query.get("transid"));
  }

  @Test void persistent12021DoesNotLoopOrIssueTokens() {
    stored("old");
    responder = c -> c.path.endsWith("/get/token") ? token("old", 3000) : Map.of("status", "12021");
    var failure = assertThrows(Api.Failure.class, () -> client.status(app, iccid));
    assertTrue(failure.getMessage().contains("12021"));
    assertEquals(3, calls.size());
    assertThrows(Api.Failure.class, () -> client.status(app, iccid));
    assertEquals(5, calls.size()); // Within the 5-second adoption guard, retry without another get/token.
  }

  @Test void concurrentStaleResponsesReuseTheSingleAdoptedToken() throws Exception {
    stored("old");
    var barrier = new CountDownLatch(6);
    responder = c -> {
      if (c.path.endsWith("/get/token")) return token("new", 3500);
      if ("old".equals(c.query.get("token"))) {
        barrier.countDown();
        try { if (!barrier.await(5, TimeUnit.SECONDS)) return Map.of("status", "test_timeout"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return Map.of("status", "12021");
      }
      return status();
    };
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var results = new ArrayList<Future<Map<String, Object>>>();
      for (int i = 0; i < 6; i++) results.add(pool.submit(() -> client.status(app, iccid)));
      for (var future : results) assertEquals("停机", future.get(10, TimeUnit.SECONDS).get("carrier_card_status"));
    }
    assertEquals(1, calls.stream().filter(c -> c.path.endsWith("/get/token")).count());
    assertEquals(13, calls.size());
  }

  @Test void forcedIssuanceFloorStopsRetryExactlyAsLegacyFalseResult() {
    responder = c -> c.path.endsWith("/get/token") ? token("issued", 100) : status();
    client.status(app, iccid);
    clock.advance(6); // Past adoption gap, still within ten-second issuance floor.
    responder = c -> c.path.endsWith("/get/token") ? token("issued", 100) : Map.of("status", "12021");
    var failure = assertThrows(Api.Failure.class, () -> client.status(app, iccid));
    assertTrue(failure.getMessage().contains("token_cooldown"));
    assertEquals(5, calls.size()); // Initial adopt/issue/query, then failed query/adopt; no retry.
    assertEquals(1, calls.stream().filter(c -> c.path.endsWith("/get/token") && !c.query.containsKey("refresh")).count());
  }

  @Test void unsuccessfulIssuanceIsThrottledAndErrorsHideCredentials() {
    responder = c -> Map.of("status", "bad", "message", "echo secret " + app.password());
    var failure = assertThrows(Api.Failure.class, () -> client.status(app, iccid));
    assertFalse(failure.getMessage().contains(app.password()));
    assertEquals(1, store.failures);
    assertEquals(2, calls.size());
    failure = assertThrows(Api.Failure.class, () -> client.status(app, iccid));
    assertTrue(failure.getMessage().contains("token_cooldown"));
    assertEquals(3, calls.size()); // Adoption is permitted; another true issuance is not.
    clock.advance(181);
    assertThrows(Api.Failure.class, () -> client.status(app, iccid));
    assertEquals(5, calls.size());
  }

  @Test void usageSumsExactApnBytesAndRejectsMalformedPartialTotals() {
    stored("ready");
    responder = c -> ok(Map.of("apnList", List.of(Map.of("apnUseAmount", "1048576"),
        Map.of("apnUseAmount", "1293942"), Map.of())));
    assertEquals("2.23", client.usage(app, iccid).get("flow_used").toString());
    assertEquals("/v5/ec/query/sim-data-usage-inpool", calls.getFirst().path);
    responder = c -> ok(Map.of());
    assertEquals("0.00", client.usage(app, iccid).get("flow_used").toString());
    responder = c -> ok(Collections.singletonMap("apnList", null));
    assertEquals("0.00", client.usage(app, iccid).get("flow_used").toString());
    for (String invalid : List.of("bad", "NaN", "Infinity", "-1", "104857600000000000000")) {
      responder = c -> ok(Map.of("apnList", List.of(Map.of("apnUseAmount", "1048576"), Map.of("apnUseAmount", invalid))));
      assertThrows(Api.Failure.class, () -> client.usage(app, iccid));
    }
    // Exact half-even boundary: binary floating point must not turn 1.005 into 1.01.
    responder = c -> ok(Map.of("apnList", List.of(Map.of("apnUseAmount", "1053818.88"))));
    assertEquals("1.00", client.usage(app, iccid).get("flow_used").toString());
    responder = c -> "{\"status\":\"0\",\"result\":[{\"apnList\":[{\"apnUseAmount\":1053818.88000000001}]}]}";
    assertEquals("1.01", client.usage(app, iccid).get("flow_used").toString());
    // Aggregate before rounding: two 0.005 MB APNs total 0.01 MB.
    responder = c -> ok(Map.of("apnList", List.of(Map.of("apnUseAmount", "5242.88"), Map.of("apnUseAmount", "5242.88"))));
    assertEquals("0.01", client.usage(app, iccid).get("flow_used").toString());
  }

  @Test void akSkUsesSignedSortedPostWithNoTokenOrTransid() throws Exception {
    var ak = new CmccClient.Account(2, "ak_sk", "", "", "test-ak", "test-sk", 0, 10);
    responder = c -> Map.of("code", "0", "data", Map.of("cardStatus", "2", "lastChangeDate", "2026-11-30 15:30:45"));
    assertEquals("已激活", client.status(ak, iccid).get("carrier_card_status"));
    Call call = calls.getFirst();
    assertEquals(1, calls.size());
    assertEquals("POST", call.method);
    assertEquals("/cmp/v5/ec/query/sim-status", call.path);
    assertTrue(call.query.isEmpty());
    var body = json.readValue(call.body, TreeMap.class);
    assertEquals(Set.of("ak", "iccid", "nonce", "timestamp"), body.keySet());
    assertEquals("test-ak", body.get("ak"));
    assertEquals(String.valueOf(clock.instant().getEpochSecond()), body.get("timestamp"));
    assertDoesNotThrow(() -> UUID.fromString(body.get("nonce").toString()));
    assertEquals(json.writeValueAsString(body), call.body);
    assertEquals("Bearer method=HmacSHA256&sign=" + CmccClient.signature("test-sk", call.path, call.body), call.authorization);
    assertNull(store.value);
  }

  @Test void signatureMatchesPythonHmacOracle() {
    assertEquals("W/Eo7Y+IhbKYB6kXWf3ajYYmaz9GzygCnKa2orVaP9Q=", CmccClient.signature("test-sk", "/cmp/v5/ec/query/sim-status",
        "{\"ak\":\"test-ak\",\"iccid\":\"89860000000000000001\",\"nonce\":\"fixed-nonce\",\"timestamp\":\"1796184000\"}"));
  }

  @Test void invalidResponsesAreExplicitAndNeverEchoRawBody() {
    stored("secret-token");
    for (Object response : List.of("<html>secret-token</html>", Map.of("status", "0", "result", List.of()),
        ok(Map.of("cardStatus", "unknown")), Map.of("status", "malicious secret-token"))) {
      responder = c -> response;
      var failure = assertThrows(Api.Failure.class, () -> client.status(app, iccid));
      assertEquals(502, failure.status);
      assertFalse(failure.getMessage().contains("secret-token"));
    }
  }

  @Test void parsesCarrierDatesAndNeverSubstitutesCurrentTime() {
    var date = LocalDateTime.of(2026, 11, 30, 15, 30, 45);
    for (String value : List.of("20261130153045", "20261130153045000", "2026-11-30 15:30:45", "2026-11-30T15:30:45"))
      assertEquals(date, CmccClient.parseTime(value));
    assertEquals(date.withSecond(0), CmccClient.parseTime("2026-11-30 15:30"));
    assertEquals(date.toLocalDate().atStartOfDay(), CmccClient.parseTime("2026-11-30"));
    assertEquals(date.toLocalDate().atStartOfDay(), CmccClient.parseTime("20261130"));
    for (Object value : Arrays.asList(null, "", "unknown", "20260230120000")) assertNull(CmccClient.parseTime(value));
  }

  @Test void detailsUseLegacyIdentityAndBasicPathsAndPreserveLeadingZeros() {
    stored("ready");
    responder = c -> c.path.endsWith("/sim-card-info/batch")
        ? ok(Map.of("status", "0", "iccid", iccid, "msisdn", "1064000000001", "imsi", "001234567890123"))
        : ok(Map.of("openDate", "20261130", "activeDate", "20261201102030"));
    assertEquals("001234567890123", client.identity(app, iccid).get("imsi"));
    var basic = client.basic(app, iccid);
    assertEquals(LocalDateTime.of(2026,11,30,0,0), basic.get("open_date"));
    assertEquals(LocalDateTime.of(2026,12,1,10,20,30), basic.get("activate_time"));
    assertEquals("/v5/ec/query/sim-card-info/batch", calls.getFirst().path);
    assertEquals(iccid, calls.getFirst().query.get("iccids"));
    assertFalse(calls.getFirst().query.containsKey("iccid"));
    assertEquals("/v5/ec/query/sim-basic-info", calls.get(1).path);
    assertEquals(iccid, calls.get(1).query.get("iccid"));
  }

  @Test void identityMismatchAndInvalidBasicDatesCannotBecomeLocalData() {
    stored("ready");
    responder = c -> ok(Map.of("status", "0", "iccid", "89860000000000000002", "msisdn", "1064000000001"));
    assertEquals(502, assertThrows(Api.Failure.class, () -> client.identity(app, iccid)).status);
    responder = c -> ok(Map.of("openDate", "20260230"));
    assertEquals(502, assertThrows(Api.Failure.class, () -> client.basic(app, iccid)).status);
    responder = c -> ok(Map.of("openDate", "", "activeDate", ""));
    assertTrue(client.basic(app, iccid).isEmpty());
  }
}
