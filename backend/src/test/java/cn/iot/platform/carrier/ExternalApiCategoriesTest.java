package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;

class ExternalApiCategoriesTest {
  Db db;
  ExternalApiCategories categories;
  final Actor admin = new Actor(1, "admin", "test", "Test", "SUPER_ADMIN", Map.of());

  @BeforeEach
  void setup() {
    db = mock(Db.class);
    categories = new ExternalApiCategories(db, mock(Audit.class));
    when(db.one(contains("FROM external_api_categories"), anyMap()))
        .thenAnswer(
            i -> {
              String code = ((Map<?, ?>) i.getArgument(1)).get("code").toString();
              return switch (code) {
                case "CMCC", "CMTE" ->
                    Map.of(
                        "code",
                        code,
                        "handler",
                        code,
                        "name",
                        code,
                        "status",
                        1,
                        "account_type",
                        "运营商API");
                case "PARTNER" ->
                    Map.of(
                        "code",
                        code,
                        "handler",
                        "CTBOSS",
                        "name",
                        "供应商",
                        "status",
                        1,
                        "account_type",
                        "第三方API");
                case "PAUSED" ->
                    Map.of(
                        "code",
                        code,
                        "handler",
                        "CMCC",
                        "name",
                        code,
                        "status",
                        0,
                        "account_type",
                        "运营商API");
                default -> throw Api.missing();
              };
            });
  }

  @Test
  void legacyAndExplicitCategoryAliasesResolveThroughDictionary() {
    assertEquals(
        "CMCC", categories.resolve(Map.of("carrier_type", "中国移动")).get("external_api_handler"));
    assertEquals(
        "CMTE", categories.resolve(Map.of("carrier_type", "中国电信")).get("external_api_category"));
    var resolved =
        categories.resolve(
            Map.of(
                "external_api_category",
                "PARTNER",
                "account_type",
                "第三方API",
                "carrier_type",
                "移动",
                "api_adapter",
                "SUNMAO"));
    assertEquals("CTBOSS", resolved.get("api_adapter"));
    assertEquals("PARTNER", resolved.get("external_api_category"));
  }

  @Test
  void pausedUnknownAndMismatchedCategoriesNeverResolve() {
    assertEquals(
        409,
        assertThrows(
                Api.Failure.class,
                () ->
                    categories.resolve(
                        Map.of("external_api_category", "PAUSED", "carrier_type", "移动")))
            .status);
    assertEquals(
        404,
        assertThrows(
                Api.Failure.class,
                () ->
                    categories.resolve(
                        Map.of("external_api_category", "MISSING", "carrier_type", "移动")))
            .status);
    assertEquals(
        400,
        assertThrows(
                Api.Failure.class,
                () ->
                    categories.resolve(
                        Map.of("external_api_category", "CMTE", "carrier_type", "移动")))
            .status);
    assertEquals(
        400,
        assertThrows(
                Api.Failure.class,
                () ->
                    categories.resolve(
                        Map.of(
                            "external_api_category",
                            "CMCC",
                            "carrier_type",
                            "移动",
                            "account_type",
                            "第三方API")))
            .status);
    assertEquals(
        409,
        assertThrows(Api.Failure.class, () -> categories.resolve(Map.of("carrier_type", "联通")))
            .status);
  }

  @Test
  void bindingDerivesSupplierProtocolAndRejectsEnabledAccountsWithoutCategory() {
    var data =
        new HashMap<String, Object>(
            Map.of("external_api_category", "PARTNER", "account_type", "第三方API", "api_enabled", 1));
    categories.bind(data, Map.of(), data);
    assertEquals("CTBOSS", data.get("api_adapter"));
    assertThrows(
        Api.Failure.class,
        () ->
            categories.bind(
                new HashMap<>(Map.of("carrier_type", "联通", "api_enabled", 1)), Map.of(), Map.of()));
    var offline = new HashMap<String, Object>(Map.of("account_type", "无API", "api_enabled", 0));
    categories.bind(offline, Map.of(), Map.of());
    assertNull(offline.get("external_api_category"));
    var paused =
        new HashMap<String, Object>(
            Map.of("external_api_category", "PAUSED", "carrier_type", "移动", "api_enabled", 0));
    assertDoesNotThrow(() -> categories.bind(paused, Map.of(), paused));
  }

  @Test
  void catalogGroupsExistingEndpointsWithoutChangingEndpointKeys() throws Exception {
    for (String code : List.of("CMCC", "CMTE")) {
      var result = (Map<?, ?>) ((Map<?, ?>) categories.catalog(admin, code)).get("data");
      var specs = (List<?>) result.get("endpoints");
      assertFalse(specs.isEmpty());
      var json = new ObjectMapper().valueToTree(specs);
      for (var spec : json) assertEquals(code, spec.get("externalCategory").asText());
      assertEquals(
          code.equals("CMCC") ? "cmcc.CMIOT_API25S05" : "ct.CQ001",
          ((CarrierEndpointCatalog.Spec) specs.getFirst()).key());
    }
    var third = (Map<?, ?>) ((Map<?, ?>) categories.catalog(admin, "PARTNER")).get("data");
    assertEquals(List.of(), third.get("endpoints"));
    assertTrue(((List<?>) third.get("operations")).contains("usage"));
  }

  @Test
  void dictionaryMutationRequiresAccountPermissionAndReviewedHandler() {
    var viewer =
        new Actor(
            2,
            "admin",
            "viewer",
            "Viewer",
            "VIEWER",
            Map.of("/carrier_accounts", Map.of("view", true)));
    assertDoesNotThrow(() -> categories.list(viewer));
    assertEquals(
        403, assertThrows(Api.Failure.class, () -> categories.save(viewer, null, Map.of())).status);
    assertEquals(403, assertThrows(Api.Failure.class, () -> categories.delete(viewer, 1)).status);
    assertEquals(
        400,
        assertThrows(
                Api.Failure.class,
                () ->
                    categories.save(
                        admin,
                        null,
                        Map.of("code", "NEW", "name", "新供应商", "handler", "Unimplemented")))
            .status);
    assertEquals(
        400,
        assertThrows(
                Api.Failure.class,
                () ->
                    categories.save(
                        admin, null, Map.of("code", "cmcc", "name", "编码错误", "handler", "CMCC")))
            .status);
    verify(db, never()).insert(anyString(), anyMap());
  }
}
