package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class YiranCmClientTest {
  private static final String ICCID = "89860476232090349913";

  @Test
  void signsTheDocumentedConcatenationAndAcceptsOnlyHttpsBaseUrls() {
    assertEquals("728fcbe2f50196eb1e94ef363d1300d1",
        YiranCmClient.signature("test-app", "transaction", "1653546537101", "test-secret"));
    String path = "/httpApi/v1/query/sim_basic_info";
    assertEquals("https://cmp.example.test/gateway" + path,
        YiranCmClient.endpointUri("https://cmp.example.test/gateway", path).toString());
    assertThrows(cn.iot.platform.common.Api.Failure.class,
        () -> YiranCmClient.endpointUri("http://cmp.example.test", path));
  }

  @Test
  void onlyMatchesTheRequestedCardAndKeepsTrafficInMegabytes() {
    var result = List.of(Map.of("iccid", "89860476232090349924", "usage", "999"),
        Map.of("iccid", ICCID, "usage", "127.62"));
    var response = YiranCmClient.parseResponse(Map.of("code", "000", "data", result));
    assertEquals(CarrierResponse.Error.NONE, response.error());
    assertEquals(new BigDecimal("127.62"),
        CarrierReadings.parse(YiranCmClient.CODE, "usage", response.result(), ICCID).get("flow_used"));
    assertThrows(BaseCarrierClient.CarrierFailure.class,
        () -> CarrierReadings.parse(YiranCmClient.CODE, "usage", result, "89860476232090349925"));
  }

  @Test
  void acceptsAlphanumericIccidsForSupplierQueries() {
    String iccid = "89860476232D90349913";
    assertTrue(CarrierJobs.validIccid(Map.of("api_adapter", YiranCmClient.CODE), iccid));
    assertTrue(CarrierJobs.validIccid(Map.of("api_adapter", YixiClient.CODE), iccid));
    assertFalse(CarrierJobs.validIccid(Map.of(), iccid));
    assertFalse(YiranCmClient.validIccid(iccid.replace('D', '-')));
  }

  @Test
  void readsWrappedUsageForTheRequestedAlphanumericIccid() {
    String iccid = "89860476232D90349913";
    var response = YiranCmClient.parseResponse(Map.of("code", "000", "data",
        Map.of("data", List.of(Map.of("iccid", iccid, "usage", "0.13")))));
    assertEquals(CarrierResponse.Error.NONE, response.error());
    assertEquals(new BigDecimal("0.13"),
        CarrierReadings.parse(YiranCmClient.CODE, "usage", response.result(), iccid).get("flow_used"));
    assertThrows(BaseCarrierClient.CarrierFailure.class,
        () -> CarrierReadings.parse(YiranCmClient.CODE, "usage", response.result(), ICCID));
    assertEquals(CarrierResponse.Error.INVALID_RESPONSE,
        YiranCmClient.parseResponse(Map.of("code", "000", "data", Map.of("usage", "0.13"))).error());
  }

  @Test
  void mapsCmpLifecycleAndKeepsItsExpirySeparate() {
    var reading = CarrierReadings.parse(YiranCmClient.CODE, "basic_status",
        List.of(Map.of("iccid", ICCID, "phaseStatus", "42", "expireTime", "20261231235959")), ICCID);
    assertEquals("停机", reading.get("carrier_card_status"));
    assertEquals("42", reading.get("carrier_status_code"));
    assertEquals(LocalDateTime.of(2026, 12, 31, 23, 59, 59), reading.get("carrier_expire_time"));
    assertEquals(CarrierResponse.Error.NOT_FOUND,
        YiranCmClient.parseResponse(Map.of("code", "601")).error());
    assertEquals(CarrierResponse.Error.SIGNATURE_INVALID,
        YiranCmClient.parseResponse(Map.of("code", "403")).error());
  }
}
