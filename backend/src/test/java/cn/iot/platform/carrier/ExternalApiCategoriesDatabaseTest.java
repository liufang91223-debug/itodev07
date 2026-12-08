package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.DriverManager;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.*;

@EnabledIfEnvironmentVariable(named = "IOT_POOL_DB_TESTS", matches = "true")
class ExternalApiCategoriesDatabaseTest {
  private static long saved(Object response) {
    return ((Number) ((Map<?, ?>) ((Map<?, ?>) response).get("data")).get("id")).longValue();
  }

  @Test
  void dictionaryCrudAccountBindingAndDispatchUseRealMysqlWithNoExternalCalls() throws Exception {
    String url = System.getenv("DB_URL");
    assertTrue(
        url != null
            && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    try (var connection =
        DriverManager.getConnection(
            url, System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"))) {
      var source = new SingleConnectionDataSource(connection, true);
      var manager = new DataSourceTransactionManager(source);
      var transaction = manager.getTransaction(new org.springframework.transaction.support.DefaultTransactionDefinition());
      try {
        var db = new Db(new NamedParameterJdbcTemplate(source));
        var audit = mock(Audit.class);
        var categories = new ExternalApiCategories(db, audit);
        var cmcc = mock(CmccClient.class);
        var ct = mock(CtClient.class);
        var suppliers = mock(LegacySupplierClient.class);
        var service = new CarrierAccountService(db, audit, cmcc, categories);
        service.endpointPolicy(new SupplierEndpointPolicy("https://supplier.invalid"));
        var gateway =
            new CarrierGateway(
                db,
                cmcc,
                ct,
                suppliers,
                new CmccQueryPersistence(db, audit),
                new ObjectMapper(),
                manager,
                categories);
        var admin = new Actor(1, "admin", "test", "Test", "SUPER_ADMIN", Map.of());
        String code = "TEST_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        long supplier = db.insert("suppliers", Map.of("name", code));
        long yiranAccount = saved(service.save(admin, null, Map.of(
            "name", code + "意然CM",
            "supplier_id", supplier,
            "account_type", "第三方API",
            "external_api_category", YiranCmClient.CODE,
            "api_enabled", 1)));
        assertEquals(YiranCmClient.MODES, gateway.modes(yiranAccount));
        assertEquals(YiranCmClient.CODE,
            db.one("SELECT api_adapter FROM carrier_accounts WHERE id=:id", Map.of("id", yiranAccount))
                .get("api_adapter"));

        long category =
            saved(
                categories.save(
                    admin,
                    null,
                    Map.of("code", code, "name", "第三方测试", "handler", "CTBOSS", "status", 1)));
        assertEquals(
            409,
            assertThrows(
                    Api.Failure.class,
                    () ->
                        categories.save(
                            admin, null, Map.of("code", code, "name", "重复编码", "handler", "CTBOSS")))
                .status);
        long partner =
            saved(
                service.save(
                    admin,
                    null,
                    Map.ofEntries(
                        Map.entry("name", code),
                        Map.entry("supplier_id", supplier),
                        Map.entry("account_type", "第三方API"),
                        Map.entry("external_api_category", code),
                        Map.entry("api_adapter", "SUNMAO"),
                        Map.entry("api_enabled", 1),
                        Map.entry("auth_method", "ak_sk"),
                        Map.entry("api_access_key", "fixture-user"),
                        Map.entry("api_secret_key", "fixture-secret"),
                        Map.entry("api_server_domain", "https://supplier.invalid"))));
        assertEquals(
            "CTBOSS",
            db.one("SELECT api_adapter FROM carrier_accounts WHERE id=:id", Map.of("id", partner))
                .get("api_adapter"));
        when(suppliers.query(any(), anyMap(), eq("status"), anyString(), anyString(), any()))
            .thenReturn(
                new CarrierResponse(
                    "0", "success", Map.of("status", "2"), CarrierResponse.Error.NONE));
        gateway.queryOne(
            admin,
            partner,
            "89860000000000000000",
            "status",
            Map.of(),
            false,
            CarrierContracts.Context.manual(),
            Set.of(),
            () -> {});
        verify(suppliers)
            .query(
                any(),
                argThat(
                    r ->
                        code.equals(r.get("external_api_category"))
                            && "CTBOSS".equals(r.get("api_adapter"))),
                eq("status"),
                anyString(),
                anyString(),
                any());
        verifyNoInteractions(cmcc, ct);
        assertEquals(
            409, assertThrows(Api.Failure.class, () -> categories.delete(admin, category)).status);
        assertEquals(
            409,
            assertThrows(
                    Api.Failure.class,
                    () -> categories.save(admin, category, Map.of("handler", "SUNMAO")))
                .status);
        categories.save(admin, category, Map.of("status", 0));
        assertEquals(409, assertThrows(Api.Failure.class, () -> gateway.account(partner)).status);
        categories.save(admin, category, Map.of("status", 1));
        long mobile =
            saved(
                service.save(
                    admin,
                    null,
                    Map.of(
                        "name",
                        code + "移动",
                        "supplier_id",
                        supplier,
                        "external_api_category",
                        "CMCC",
                        "api_enabled",
                        1,
                        "api_app_code",
                        "fixture-app",
                        "api_password",
                        "fixture-secret")));
        when(cmcc.status(any(), anyString(), any()))
            .thenReturn(Map.of("carrier_card_status", "已激活"));
        assertEquals(
            "已激活",
            gateway
                .queryOne(
                    admin,
                    mobile,
                    "89860000000000000000",
                    "status",
                    Map.of(),
                    false,
                    CarrierContracts.Context.manual(),
                    Set.of(),
                    () -> {})
                .reading()
                .get("carrier_card_status"));
        verify(cmcc).status(any(), anyString(), any());
        long telecom =
            saved(
                service.save(
                    admin,
                    null,
                    Map.of(
                        "name",
                        code + "电信",
                        "supplier_id",
                        supplier,
                        "carrier_type",
                        "电信",
                        "external_api_category",
                        "CMTE",
                        "api_enabled",
                        1,
                        "api_access_key",
                        "fixture-ak",
                        "api_secret_key",
                        "fixture-sk")));
        when(ct.raw(any(), any(), anyMap(), any()))
            .thenReturn(new CarrierResponse("0", "success", Map.of(), CarrierResponse.Error.NONE));
        gateway.raw(
            telecom,
            "ct.CQ001",
            Map.of("iccid", "89860000000000000000"),
            CarrierContracts.Context.manual());
        verify(ct).raw(any(), argThat(s -> s.carrier().equals("电信")), anyMap(), any());
        assertEquals(
            400,
            assertThrows(
                    Api.Failure.class,
                    () ->
                        gateway.raw(
                            mobile, "ct.CQ001", Map.of(), CarrierContracts.Context.manual()))
                .status);
        assertEquals(
            400,
            assertThrows(
                    Api.Failure.class,
                    () -> service.save(admin, mobile, Map.of("external_api_category", "CMTE")))
                .status);
        long queued =
            db.insert(
                "carrier_query_jobs",
                Map.of(
                    "account_id",
                    partner,
                    "request_key",
                    code,
                    "mode",
                    "status",
                    "parameters_json",
                    "{}",
                    "sync_local",
                    0,
                    "priority",
                    2,
                    "requested_by",
                    1));
        long item =
            db.insert(
                "carrier_query_items", Map.of("job_id", queued, "iccid", "89860000000000000000"));
        for (String state : List.of("queued", "running")) {
          db.update(
              "UPDATE carrier_query_jobs SET state=:state WHERE id=:id",
              Map.of("state", state, "id", queued));
          for (String itemState : List.of("queued", "running", "retry")) {
            db.update(
                "UPDATE carrier_query_items SET state=:state WHERE id=:id",
                Map.of("state", itemState, "id", item));
            Map<?, ?> detail = (Map<?, ?>) ((Map<?, ?>) service.read(admin, partner)).get("data");
            assertEquals(1L, detail.get("active_query_job_count"));
            var failure =
                assertThrows(
                    Api.Failure.class,
                    () -> service.save(admin, partner, Map.of("external_api_category", "SUNMAO")));
            assertEquals(409, failure.status);
            assertTrue(failure.getMessage().contains("任务全部结束"));
            assertEquals(
                code,
                db.one(
                        "SELECT external_api_category FROM carrier_accounts WHERE id=:id",
                        Map.of("id", partner))
                    .get("external_api_category"));
          }
        }
        // A cancellation request alone cannot unlock a still-running job.
        db.update(
            "UPDATE carrier_query_jobs SET cancel_requested=1 WHERE id=:id", Map.of("id", queued));
        assertEquals(
            409,
            assertThrows(
                    Api.Failure.class,
                    () -> service.save(admin, partner, Map.of("external_api_category", "SUNMAO")))
                .status);
        service.save(admin, partner, Map.of("name", code + "改名", "external_api_category", code));
        for (String finished : List.of("cancelled", "succeeded", "partial", "failed")) {
          db.update(
              "UPDATE carrier_query_items SET state='cancelled' WHERE id=:id", Map.of("id", item));
          db.update(
              "UPDATE carrier_query_jobs SET state=:state WHERE id=:id",
              Map.of("state", finished, "id", queued));
          Map<?, ?> detail = (Map<?, ?>) ((Map<?, ?>) service.read(admin, partner)).get("data");
          assertEquals(0L, detail.get("active_query_job_count"));
          service.save(admin, partner, Map.of("external_api_category", "SUNMAO"));
          service.save(admin, partner, Map.of("external_api_category", code));
        }
        service.save(admin, partner, Map.of("external_api_category", "SUNMAO"));
        categories.delete(admin, category);
        assertEquals(
            0,
            db.count(
                "SELECT COUNT(*) FROM external_api_categories WHERE code=:code",
                Map.of("code", code)));
        long builtin =
            Values.id(
                db.one("SELECT id FROM external_api_categories WHERE code='CMCC'", Map.of()), "id");
        assertEquals(
            409, assertThrows(Api.Failure.class, () -> categories.delete(admin, builtin)).status);
        assertEquals(
            409,
            assertThrows(
                    Api.Failure.class,
                    () -> categories.save(admin, builtin, Map.of("handler", "CMTE")))
                .status);
      } finally {
        manager.rollback(transaction);
      }
    }
  }
}
