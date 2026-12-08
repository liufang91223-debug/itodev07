package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class YixiClientTest {
  static final String ICCID = "898608A0000000000001";
  static final ObjectMapper JSON = new ObjectMapper();
  static final CmccClient.Account ACCOUNT =
      new CmccClient.Account(
          91, "ak_sk", "", "fixture-密码+&=", "fixture-id@2026", "fixture-xor密钥", 0, 1);

  static Map<String, String> decode(String body) throws Exception {
    var form = new HashMap<String, String>();
    for (String pair : body.split("&")) {
      var a = pair.split("=", 2);
      form.put(
          URLDecoder.decode(a[0], StandardCharsets.UTF_8),
          URLDecoder.decode(a[1], StandardCharsets.UTF_8));
    }
    assertEquals(ACCOUNT.ak(), form.get("id"));
    assertEquals(Set.of("id", "info"), form.keySet());
    byte[] data = Base64.getDecoder().decode(form.get("info")),
        key = ACCOUNT.sk().getBytes(StandardCharsets.UTF_8);
    for (int i = 0; i < data.length; i++) data[i] ^= key[i % key.length];
    return JSON.readValue(data, Map.class);
  }

  @Test
  void authenticatesEveryDocumentedReadAndDoesNotExposeCredentials() throws Exception {
    var received = new AtomicReference<Map<String, String>>();
    var reply =
        new AtomicReference<>(
            "{\"resultCode\":\"0\",\"description\":{\"iccid\":\"" + ICCID + "\"}}");
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        YixiClient.PATH,
        ex -> {
          try {
            assertEquals("POST", ex.getRequestMethod());
            assertTrue(
                ex.getRequestHeaders()
                    .getFirst("Content-Type")
                    .startsWith("application/x-www-form-urlencoded"));
            received.set(
                decode(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            byte[] data = reply.get().getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, data.length);
            ex.getResponseBody().write(data);
          } catch (Exception e) {
            throw new RuntimeException(e);
          } finally {
            ex.close();
          }
        });
    server.start();
    var logs = mock(JdbcCarrierCallLogs.class);
    var client = new YixiClient(JSON, logs);
    var row =
        Map.<String, Object>of(
            "api_server_domain", "http://127.0.0.1:" + server.getAddress().getPort());
    client.endpointPolicy(new SupplierEndpointPolicy(row.get("api_server_domain").toString()));
    try {
      for (var entry : YixiClient.METHODS.entrySet()) {
        var response =
            client.query(
                ACCOUNT,
                row,
                entry.getKey(),
                ICCID,
                Map.of("date", entry.getKey().equals("monthly") ? "202611" : "20261130"),
                CarrierContracts.Context.manual());
        assertEquals(CarrierResponse.Error.NONE, response.error());
        var p = received.get();
        assertEquals(entry.getValue(), p.get("method"));
        assertEquals(ACCOUNT.password(), p.get("pwd"));
        if (Set.of("daily", "monthly").contains(entry.getKey())) {
          assertEquals("20261130", p.get("endDate"));
          assertEquals(
              entry.getKey().equals("monthly") ? "20261101" : "20261130", p.get("startDate"));
        }
      }
      reply.set("{\"resultCode\":\"301\",\"resultMsg\":\"untrusted secret\"}");
      var missing =
          client.query(ACCOUNT, row, "info", ICCID, Map.of(), CarrierContracts.Context.manual());
      assertEquals(CarrierResponse.Error.NOT_FOUND, missing.error());
      assertFalse(missing.message().contains("secret"));
      reply.set("{\"resultCode\":\"0\",\"description\":null}");
      assertEquals(
          CarrierResponse.Error.INVALID_RESPONSE,
          client
              .query(ACCOUNT, row, "usage", ICCID, Map.of(), CarrierContracts.Context.manual())
              .error());
      reply.set("not json");
      assertThrows(
          BaseCarrierClient.CarrierFailure.class,
          () ->
              client.query(
                  ACCOUNT, row, "info", ICCID, Map.of(), CarrierContracts.Context.manual()));
      verify(logs, atLeast(1)).record(any());
    } finally {
      server.stop(0);
    }
  }

  @Test
  void mapsIdentityUnitsDatesAndProviderPackageToTheirOwnColumns() {
    var raw =
        Map.<String, Object>of(
            "iccid",
            ICCID,
            "imsi",
            "460130000000001",
            "msisdn",
            "861442000000001",
            "imei",
            "0863816040642345",
            "paddle_date",
            "2026-11-02T10:44:56",
            "activate_date",
            "2026-11-22T17:10:23",
            "serviceEndTime",
            "2036-11-01T00:00:00",
            "pid",
            13276,
            "p_name",
            "移动30M");
    var reading = CarrierReadings.parse(YixiClient.CODE, "info", raw, ICCID);
    assertEquals(raw.get("imsi"), reading.get("imsi"));
    assertEquals(raw.get("msisdn"), reading.get("msisdn"));
    assertEquals(raw.get("imei"), reading.get("device_imei"));
    assertFalse(CarrierReadings.parse(YixiClient.CODE, "info",
        Map.of("iccid", ICCID, "imei", ""), ICCID).containsKey("device_imei"));
    assertEquals("13276", reading.get("carrier_package_code"));
    assertEquals("移动30M", reading.get("carrier_package_name"));
    assertTrue(reading.containsKey("carrier_expire_time"));
    assertTrue(reading.containsKey("open_date"));
    assertTrue(reading.containsKey("activate_time"));
    assertFalse(reading.containsKey("package_name"));
    assertFalse(reading.containsKey("expire_time"));
    assertFalse(reading.containsKey("status"));
    assertEquals(
        new BigDecimal("1.24"),
        CarrierReadings.parse(
                YixiClient.CODE, "usage", Map.of("iccid", ICCID, "totalVolumnGPRS", 1302528), ICCID)
            .get("flow_used"));
    assertEquals(
        new BigDecimal("0.00"),
        CarrierReadings.parse(
                YixiClient.CODE, "usage", Map.of("iccid", ICCID, "totalVolumnGPRS", 0), ICCID)
            .get("flow_used"));
    assertEquals(
        new BigDecimal("1.00"),
        CarrierReadings.parse(
                YixiClient.CODE, "daily", Map.of("iccid", ICCID, "totalVolumnGPRS", 1048576), ICCID)
            .get("history_mb"));
  }

  @Test
  void rejectsWrongCardUnknownStatusMissingOrNegativeUsageAndMalformedIdentity() {
    for (var bad :
        List.of(
            Map.of("iccid", ICCID),
            Map.of("iccid", ICCID, "totalVolumnGPRS", -1),
            Map.of("iccid", "different", "totalVolumnGPRS", 100)))
      assertThrows(
          BaseCarrierClient.CarrierFailure.class, () -> YixiReadings.parse("usage", bad, ICCID));
    for (var bad :
        List.of(
            Map.of("iccid", ICCID, "simStatus", "UNKNOWN"),
            Map.of("iccid", ICCID, "simStatus", "已激活", "simStatusType", 2)))
      assertThrows(
          BaseCarrierClient.CarrierFailure.class, () -> YixiReadings.parse("status", bad, ICCID));
    assertThrows(
        BaseCarrierClient.CarrierFailure.class,
        () -> YixiReadings.parse("info", Map.of("iccid", ICCID, "imsi", "1442631770000"), ICCID));
    assertThrows(
        BaseCarrierClient.CarrierFailure.class,
        () -> YixiReadings.parse("info", Map.of("iccid", ICCID, "paddle_date", "invalid"), ICCID));
    assertThrows(
        BaseCarrierClient.CarrierFailure.class,
        () -> YixiReadings.parse("info", Map.of("imsi", "460130000000001"), ICCID));
  }

  @Test
  void mapsAllFourDocumentedStatusesAndScopesAlphanumericValidationToYixi() {
    String[] states = {"已激活", "去激活", "停机", "拆机"}, labels = {"已激活", "停机", "停机", "已销户"};
    for (int i = 0; i < 4; i++) {
      var reading =
          YixiReadings.parse(
              "status", Map.of("iccid", ICCID, "simStatus", states[i], "simStatusType", i), ICCID);
      assertEquals(labels[i], reading.get("carrier_card_status"));
      assertEquals(Integer.toString(i), reading.get("carrier_status_code"));
      assertFalse(reading.containsKey("communication_status"));
    }
    assertTrue(CarrierJobs.validIccid(Map.of("api_adapter", YixiClient.CODE), ICCID));
    assertFalse(CarrierJobs.validIccid(Map.of("api_adapter", "CMCC"), ICCID));
    assertTrue(
        CarrierScheduler.supports(
            Map.of("account_type", "第三方API", "api_adapter", YixiClient.CODE),
            "package_sync_interval"));
    assertFalse(
        CarrierScheduler.supports(
            Map.of("account_type", "第三方API", "api_adapter", YixiClient.CODE),
            "token_refresh_interval"));
  }
}
