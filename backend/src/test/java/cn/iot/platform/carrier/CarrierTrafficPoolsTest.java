package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class CarrierTrafficPoolsTest {
  private Actor actor(Map<String, Boolean> grants) {
    return new Actor(
        1, "admin", "viewer", "Viewer", "OPERATOR", Map.of("/carrier_traffic_pools", grants));
  }

  @Test
  void rejectsUnprivilegedAndClientActorsBeforeReadingAnyData() {
    var db = mock(Db.class);
    var service = new CarrierTrafficPools(db, new cn.iot.platform.common.Audit(db));
    for (var actor :
        List.of(
            actor(Map.of()),
            new Actor(
                2,
                "client",
                "client",
                "Client",
                "SUPER_ADMIN",
                Map.of("/carrier_traffic_pools", Map.of("view", true, "export", true))))) {
      assertEquals(403, assertThrows(Api.Failure.class, () -> service.options(actor)).status);
      assertEquals(
          403,
          assertThrows(Api.Failure.class, () -> service.list(actor, 1, 20, null, null, null, null))
              .status);
      assertEquals(403, assertThrows(Api.Failure.class, () -> service.detail(actor, 1)).status);
      assertEquals(
          403, assertThrows(Api.Failure.class, () -> service.cards(actor, 1, 1, 20, null)).status);
      assertEquals(
          403,
          assertThrows(Api.Failure.class, () -> service.export(actor, null, null, null, null))
              .status);
      assertEquals(
          403,
          assertThrows(Api.Failure.class, () -> service.update(actor, 1, Map.of("status", "正常")))
              .status);
    }
    assertEquals(
        403,
        assertThrows(
                Api.Failure.class,
                () -> service.export(actor(Map.of("view", true)), null, null, null, null))
            .status);
    assertEquals(
        403,
        assertThrows(
                Api.Failure.class,
                () -> service.export(actor(Map.of("export", true)), null, null, null, null))
            .status);
    verifyNoInteractions(db);
  }

  @Test
  void poolViewersCanReadMinimalFilterOptionsAndInvalidFiltersAreRejected() {
    var db = mock(Db.class);
    var service = new CarrierTrafficPools(db, new cn.iot.platform.common.Audit(db));
    when(db.rows(anyString(), anyMap())).thenReturn(List.of());
    var viewer = actor(Map.of("view", true));
    assertFalse(viewer.allowed("suppliers", "view"));
    assertFalse(viewer.allowed("carrier-accounts", "view"));
    assertEquals(0, service.options(viewer).get("code"));
    verify(db).rows("SELECT id,name FROM suppliers ORDER BY name,id", Map.of());
    verify(db).rows("SELECT id,name,supplier_id FROM carrier_accounts ORDER BY name,id", Map.of());
    clearInvocations(db);
    assertEquals(
        400,
        assertThrows(
                Api.Failure.class, () -> service.list(viewer, 1, 20, null, "invalid", null, null))
            .status);
    assertEquals(
        400,
        assertThrows(Api.Failure.class, () -> service.list(viewer, 1, 20, null, null, -1L, null))
            .status);
    assertEquals(
        400,
        assertThrows(
                Api.Failure.class,
                () -> service.list(viewer, 1, 20, "a".repeat(201), null, null, null))
            .status);
    verifyNoInteractions(db);
  }

  @Test
  void mapsLegacyAndCanonicalReadRoutesAndProtectsCsvCells() throws Exception {
    var db = mock(Db.class);
    var service = new CarrierTrafficPools(db, new cn.iot.platform.common.Audit(db));
    when(db.paginate(anyString(), anyString(), anyString(), anyMap(), anyInt(), anyInt()))
        .thenAnswer(i -> Api.page(List.of(), 0, i.getArgument(4), i.getArgument(5)));
    when(db.one(anyString(), anyMap())).thenReturn(Map.of("id", 7L, "name", "=SUM(1,2)"));
    when(db.rows(anyString(), anyMap())).thenReturn(List.of());
    when(db.rows(startsWith("SELECT p.id"), anyMap()))
        .thenReturn(List.of(Map.of("id", 7L, "name", "=SUM(1,2)")));
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new CarrierTrafficPoolController(service, mock(CarrierPoolSync.class)))
            .setControllerAdvice(new Errors())
            .build();
    SecurityContextHolder.getContext()
        .setAuthentication(
            new TestingAuthenticationToken(actor(Map.of("view", true, "export", true)), null));
    try {
      for (String path : List.of("/api/v1/admin/pools", "/api/v1/admin/carrier-traffic-pools")) {
        mvc.perform(get(path).param("supplier_id", "3").param("carrier_account_id", "4"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items").isArray());
        mvc.perform(get(path + "/filter-options")).andExpect(status().isOk());
        mvc.perform(get(path + "/7"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.card_count").value(0));
        mvc.perform(get(path + "/7/cards")).andExpect(status().isOk());
        var csv =
            mvc.perform(get(path + "/export"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csv.contains("流量池名称"));
        assertTrue(csv.contains("\"'=SUM(1,2)\""));
      }
    } finally {
      SecurityContextHolder.clearContext();
    }
  }
}
