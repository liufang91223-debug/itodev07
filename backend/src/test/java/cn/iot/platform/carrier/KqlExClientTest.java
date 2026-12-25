package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

class KqlExClientTest {
  private static final String ICCID = "898608591125D1760000";

  @Test
  void signsBodyAndAllowsAlphanumericCards() {
    assertEquals("8384f6a36e85830b00fd2dc4c59b3542d8f3484b91da3f64b6b98a736a89c65e",
        KqlExClient.signature("test-id", "1700000000", "nonce", "{}".getBytes(StandardCharsets.UTF_8), "test-secret"));
    assertTrue(KqlExClient.validIccid(ICCID));
    assertFalse(KqlExClient.validIccid(ICCID.replace('D', '-')));
    assertEquals(10, KqlExClient.catalog().size());
    assertThrows(cn.iot.platform.common.Api.Failure.class,
        () -> KqlExClient.validateParameters("simcard/renew", Map.of()));
  }

  @Test
  void usesCarrierStatusAndKeepsCustomerDatesSeparate() {
    var result = Map.of("iccid", ICCID.toLowerCase(), "carrier_card_status", "00",
        "activate_time", "2026-12-01 12:00:00", "expire_time", "2026-12-31 23:59:59");
    var reading = KqlExReadings.parse("basic_status", result, ICCID);
    assertEquals("已激活", reading.get("carrier_card_status"));
    assertEquals("00", reading.get("carrier_status_code"));
    assertFalse(reading.containsKey("carrier_expire_time"));
    assertThrows(BaseCarrierClient.CarrierFailure.class,
        () -> KqlExReadings.parse("status", result, "898608591125D1760001"));
  }

  @Test
  void guardsTheUpstreamMonthReset() {
    var now = ZonedDateTime.parse("2026-12-02T12:00:00+08:00[Asia/Shanghai]");
    var result = Map.of("iccid", ICCID, "cycle_used", "1.25", "data_update_time", "2026-12-02 08:00:00");
    assertEquals(new BigDecimal("1.25"), KqlExReadings.parse("usage", result, ICCID, now).get("flow_used"));
    assertThrows(BaseCarrierClient.CarrierFailure.class,
        () -> KqlExReadings.parse("usage", result, ICCID, now.withDayOfMonth(1).withHour(5)));
    assertThrows(BaseCarrierClient.CarrierFailure.class,
        () -> KqlExReadings.parse("usage", result, ICCID, now.plusMonths(1)));
  }
}
