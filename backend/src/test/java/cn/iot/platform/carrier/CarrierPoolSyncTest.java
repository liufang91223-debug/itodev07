package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;

class CarrierPoolSyncTest {
  static Map<String, Object> pool(String id) {
    return new HashMap<>(
        Map.of(
            "pid",
            id,
            "name",
            "池" + id,
            "type",
            "前向月结算组池",
            "card_nbr",
            14979,
            "flow_quota",
            "471198597120.00",
            "flow_use",
            "14760708096"));
  }

  @Test
  void validatesWholeResponseAndConvertsDocumentedByteUnitsWithoutInventingMissingData() {
    var row = CarrierPoolReadings.yixi(List.of(pool("13276"))).getFirst();
    assertEquals(new BigDecimal("449370.00"), row.get("capacity"));
    assertEquals(new BigDecimal("14076.91"), row.get("remote_usage_mb"));
    assertEquals(14979, row.get("remote_card_count"));
    var unlimited = pool("2");
    unlimited.put("flow_quota", -1);
    assertEquals(
        1, CarrierPoolReadings.yixi(List.of(unlimited)).getFirst().get("remote_unlimited"));
    assertEquals(List.of(), CarrierPoolReadings.yixi(List.of()));
    for (Object bad :
        List.of(Map.of("description", List.of(pool("1"))), List.of(pool("1"), pool("1"))))
      assertThrows(Api.Failure.class, () -> CarrierPoolReadings.yixi(bad));
    assertThrows(Api.Failure.class, () -> CarrierPoolReadings.yixi(null));
    for (String key : List.of("pid", "name", "flow_quota", "flow_use", "card_nbr")) {
      var missing = pool("1");
      missing.remove(key);
      assertThrows(Api.Failure.class, () -> CarrierPoolReadings.yixi(List.of(missing)), key);
    }
    for (String key : List.of("flow_use", "card_nbr")) {
      for (Object bad : List.of(-1, "NaN", "1.5", "1e999")) {
        var invalid = pool("1");
        invalid.put(key, bad);
        assertThrows(
            Api.Failure.class, () -> CarrierPoolReadings.yixi(List.of(invalid)), key + bad);
      }
    }
  }

  @Test
  void poolPermissionsProtectSubmissionAndDoNotBorrowAccountOrCardPermissions() {
    var db = mock(Db.class);
    var gateway = mock(CarrierGateway.class);
    var jobs = mock(CarrierJobs.class);
    var service = new CarrierPoolSync(db, gateway, jobs);
    var viewer =
        new Actor(
            1,
            "admin",
            "viewer",
            "Viewer",
            "OPERATOR",
            Map.of("/carrier_traffic_pools", Map.of("view", true)));
    var client = new Actor(2, "client", "client", "Client", "SUPER_ADMIN", Map.of());
    assertEquals(
        403,
        assertThrows(
                Api.Failure.class,
                () -> service.create(viewer, 1, Map.of("request_key", "fixture-key")))
            .status);
    assertEquals(403, assertThrows(Api.Failure.class, () -> service.options(client)).status);
    assertEquals(403, assertThrows(Api.Failure.class, () -> service.list(client, 1)).status);
    assertEquals(403, assertThrows(Api.Failure.class, () -> service.detail(client, 1, 1)).status);
    verifyNoInteractions(db, gateway, jobs);
  }
}
