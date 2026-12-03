package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.junit.jupiter.api.*;

class CarrierAccountServiceTest {
  Db db;
  Audit audit;
  CmccClient client;
  CarrierAccountService service;
  final Actor admin = new Actor(1, "admin", "test", "Test", "SUPER_ADMIN", Map.of());
  Map<String, Object> account;

  @BeforeEach void setup() {
    db = mock(Db.class); audit = mock(Audit.class); client = mock(CmccClient.class);
    service = new CarrierAccountService(db, audit, client);
    account = new HashMap<>(Map.of("id", 1L, "name", "test", "supplier_id", 10L,
        "carrier_type", "移动", "auth_method", "appid_password", "api_enabled", 1,
        "api_app_code", "mock-app", "api_password", "mock-only-secret"));
    when(db.one(contains("FROM carrier_accounts"), anyMap())).thenReturn(account);
    when(db.one(contains("FROM external_api_categories"),anyMap())).thenAnswer(i->{String code=((Map<?,?>)i.getArgument(1)).get("code").toString();return Map.of("code",code,"name",code,"status",1,"handler",code,"account_type","运营商API");});
    when(db.insert(eq("carrier_accounts"), anyMap())).thenReturn(2L);
  }

  @Test void allCarriersCanBeCreatedAndLinkedToMaintainedSuppliers() {
    for (String carrier : List.of("移动", "联通", "电信", "广电", "第三方")) {
      service.save(admin, null, Map.of("name", "test", "supplier_id", 10L, "carrier_type", carrier,
          "platform_account", "mock-portal-user", "platform_password", "mock-portal-pass"));
      verify(db).insert(eq("carrier_accounts"), argThat(data -> carrier.equals(data.get("carrier_type"))
          && data.get("supplier_id").equals(10L) && data.get("platform_password").equals("mock-portal-pass")
          && (!carrier.equals("电信") || data.get("auth_method").equals("ak_sk"))));
    }
    verify(db, times(5)).one(contains("FROM suppliers"), eq(Map.of("id", 10L)));
    verifyNoInteractions(client);
  }

  @Test void platformAndApiSecretsAreNeverReturnedAndBlankEditsKeepBoth() {
    account.put("platform_password", "mock-portal-pass");
    account.put("api_access_key", "mock-ak");
    account.put("api_secret_key", "mock-sk");
    Map<?, ?> safe = (Map<?, ?>) ((Map<?, ?>) service.read(admin, 1)).get("data");
    for (String key : List.of("platform_password", "api_password", "api_access_key", "api_secret_key")) {
      assertFalse(safe.containsKey(key));
      assertEquals(true, safe.get(key + "_configured"));
    }
    service.save(admin, 1L, Map.of("name", "renamed", "platform_password", "", "api_password", ""));
    verify(db).update(startsWith("UPDATE carrier_accounts"), argThat(args ->
        !args.containsKey("platform_password") && !args.containsKey("api_password")));
    verify(db, never()).update(startsWith("DELETE FROM one_link_tokens"), anyMap());
  }

  @Test void platformPasswordChangesPreserveApiTokensButApiPasswordChangesInvalidateThem() {
    service.save(admin, 1L, Map.of("platform_password", "mock-new-portal-pass"));
    verify(db, never()).update(startsWith("DELETE FROM one_link_tokens"), anyMap());
    service.save(admin, 1L, Map.of("api_password", "mock-new-api-pass"));
    verify(db).update(startsWith("DELETE FROM one_link_tokens"), eq(Map.of("id", 1L)));
    verify(client, times(2)).invalidate(1L);
  }

  @Test void missingSupplierAndIncompleteCredentialsFailBeforeInsert() {
    assertThrows(Api.Failure.class, () -> service.save(admin, null, Map.of("name", "test")));
    when(db.one(contains("FROM suppliers"), anyMap())).thenThrow(Api.missing());
    assertThrows(Api.Failure.class, () -> service.save(admin, null, Map.of("name", "test", "supplier_id", 999L)));
    when(db.one(contains("FROM suppliers"), anyMap())).thenReturn(Map.of("id", 10L));
    assertThrows(Api.Failure.class, () -> service.save(admin, null,
        Map.of("name", "test", "supplier_id", 10L, "api_enabled", 1, "platform_password", "mock-portal-pass")));
    verify(db, never()).insert(anyString(), anyMap());
  }

  @Test void invalidTypesTelecomTokenAuthAndNoApiActivationAreRejected() {
    for (Map<String, Object> body : List.of(
        Map.<String, Object>of("carrier_type", "unsupported"),
        Map.<String, Object>of("carrier_type", "电信", "auth_method", "appid_password"),
        Map.<String, Object>of("account_type", "无API"),
        Map.<String, Object>of("platform_password", 123),
        Map.<String, Object>of("token_enabled", 1)))
      assertThrows(Api.Failure.class, () -> service.save(admin, 1L, body));
    verify(db, never()).update(anyString(), anyMap());
  }

  @Test void supplierOptionsUseAccountWritePermissionWithoutRequiringSupplierManagement() {
    for (String action : List.of("create", "edit")) {
      var writer = new Actor(2, "admin", "writer", "Writer", "OPERATOR",
          Map.of("/carrier_accounts", Map.of(action, true)));
      assertDoesNotThrow(() -> service.formOptions(writer));
    }
    clearInvocations(db);
    var viewer = new Actor(2, "admin", "viewer", "Viewer", "VIEWER",
        Map.of("/carrier_accounts", Map.of("view", true)));
    var customer = new Actor(3, "client", "client", "Client", "", Map.of());
    for (Actor actor : List.of(viewer, customer)) {
      assertEquals(403, assertThrows(Api.Failure.class, () -> service.formOptions(actor)).status);
      assertEquals(403, assertThrows(Api.Failure.class, () -> service.save(actor, null, Map.of())).status);
      assertEquals(403, assertThrows(Api.Failure.class, () -> service.save(actor, 1L, Map.of())).status);
    }
    verifyNoInteractions(db);
  }

  @Test void billingDatesAndRetentionDurationsValidateBeforeWriting() {
    for (var change : List.of(Map.<String,Object>of("billing_cycle_day",0), Map.<String,Object>of("billing_cycle_day",32),
        Map.<String,Object>of("cancel_card_day",1.5), Map.<String,Object>of("suspend_duration_normal",-1), Map.<String,Object>of("suspend_duration_nb",1201)))
      assertThrows(Api.Failure.class, () -> service.save(admin,1L,change));
    verify(db,never()).update(anyString(),anyMap());
    service.save(admin,1L,Map.of("billing_cycle_day",31,"cancel_card_day",1,"suspend_duration_normal",0,"suspend_duration_nb",12));
    verify(db).update(startsWith("UPDATE carrier_accounts"),argThat(args -> args.get("billing_cycle_day").equals(31L)
        && args.get("suspend_duration_normal").equals(0L) && args.get("suspend_duration_nb").equals(12L)));
  }
}
