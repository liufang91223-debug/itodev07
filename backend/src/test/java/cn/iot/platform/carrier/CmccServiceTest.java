package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CmccServiceTest {
  Db db;
  Audit audit;
  CmccClient client;
  CmccService service;
  final Actor admin = new Actor(1, "admin", "test", "Test", "SUPER_ADMIN", Map.of());
  Map<String, Object> account;
  final String iccid = "89860000000000000001";
  @BeforeEach void setup() {
    db = mock(Db.class); audit = mock(Audit.class); client = mock(CmccClient.class);
    service = new CmccService(db, audit, client);
    account = new HashMap<>(Map.of("id", 1L, "name", "test", "supplier_id", 1L, "api_enabled", 1,
        "status", 1, "auth_method", "appid_password", "api_app_code", "test-app", "api_password", "secret"));
    when(db.one(contains("FROM carrier_accounts"), anyMap())).thenReturn(account);
    when(db.rows(contains("FROM api_call_rules"), anyMap())).thenReturn(List.of());
  }
  @SuppressWarnings("unchecked")
  Map<String, Object> data(Object response) { return (Map<String, Object>) ((Map<?, ?>) response).get("data"); }

  @Test void readOnlyUsersAndClientsCannotInvokeTheCarrier() {
    var viewer = new Actor(2, "admin", "viewer", "Viewer", "VIEWER", Map.of("/carrier_accounts", Map.of("view", true)));
    var customer = new Actor(3, "client", "customer", "Customer", "", Map.of());
    for (Actor actor : List.of(viewer, customer)) {
      assertEquals(403, assertThrows(Api.Failure.class,
          () -> service.query(actor, 1, Map.of("iccid", iccid, "query", "both"))).status);
    }
    verifyNoInteractions(client, db);
  }

  @Test void readsNeverReturnSavedPasswordsOrKeys() {
    account.put("api_access_key", "access-secret"); account.put("api_secret_key", "signing-secret");
    Map<String, Object> safe = data(service.read(admin, 1));
    assertEquals(true, safe.get("api_password_configured"));
    assertEquals(true, safe.get("api_access_key_configured"));
    assertEquals(true, safe.get("api_secret_key_configured"));
    assertFalse(safe.containsKey("api_password"));
    assertFalse(safe.toString().contains("access-secret"));
    assertFalse(safe.toString().contains("signing-secret"));
  }

  @Test void blankPasswordsPreserveSavedSecretAndChangesInvalidateTokens() {
    service.save(admin, 1L, Map.of("name", "renamed", "api_password", ""));
    verify(db, never()).update(startsWith("DELETE FROM one_link_tokens"), anyMap());
    verify(db).update(contains("name=:name"), argThat(args -> !args.containsKey("api_password")));
    clearInvocations(db);
    service.save(admin, 1L, Map.of("api_password", "new-secret"));
    verify(db).update(startsWith("DELETE FROM one_link_tokens"), eq(Map.of("id", 1L)));
    verify(client, times(2)).invalidate(1L);
  }

  @Test void enablingAnIncompleteAccountFailsBeforeWriting() {
    account.put("api_password", "");
    assertThrows(Api.Failure.class, () -> service.save(admin, 1L, Map.of("api_enabled", 1)));
    verify(db, never()).update(anyString(), anyMap());
    verifyNoInteractions(client);
  }

  @Test void disabledApiAndInvalidInputNeverContactTheCarrier() {
    assertThrows(Api.Failure.class, () -> service.query(admin, 1, Map.of("iccid", "bad", "query", "both")));
    assertThrows(Api.Failure.class, () -> service.query(admin, 1, Map.of("iccid", iccid, "query", "both", "sync", "true")));
    account.put("api_enabled", 0);
    assertEquals(409, assertThrows(Api.Failure.class,
        () -> service.query(admin, 1, Map.of("iccid", iccid, "query", "both"))).status);
    verifyNoInteractions(client);
  }

  @Test void partialQueriesOnlySyncSuccessfulFieldsToTheOwningAccount() {
    var status = new LinkedHashMap<String, Object>();
    status.put("carrier_card_status", "停机"); status.put("carrier_status_changed_at", null);
    when(client.status(any(), eq(iccid))).thenReturn(status);
    when(client.usage(any(), eq(iccid))).thenThrow(CmccClient.upstream("流量失败", "upstream"));
    when(db.update(startsWith("UPDATE cards"), anyMap())).thenReturn(1);
    var result = data(service.query(admin, 1, Map.of("iccid", iccid, "query", "both", "sync", true)));
    assertEquals(false, result.get("complete"));
    assertEquals(true, result.get("synced"));
    assertTrue(((Map<?, ?>) result.get("errors")).containsKey("usage"));
    verify(db).update(argThat(sql -> sql.contains("EXISTS") && sql.contains("i.carrier_account_id=:account")
        && !sql.contains("flow_used=") && !sql.contains("carrier_status_changed_at=")),
        argThat(args -> args.get("account").equals(1L) && args.get("iccid").equals(iccid)));
  }

  @Test void usageSyncUpdatesBothFlowColumnsAndRespectsAnUnownedCard() {
    when(client.usage(any(), eq(iccid))).thenReturn(Map.of("flow_used", new BigDecimal("12.34"), "unit", "MB"));
    when(db.update(startsWith("UPDATE cards"), anyMap())).thenReturn(0);
    var result = data(service.query(admin, 1, Map.of("iccid", iccid, "query", "usage", "sync", true)));
    assertEquals(true, result.get("complete"));
    assertEquals(false, result.get("synced"));
    verify(client, never()).status(any(), anyString());
    verify(db).update(contains("c.customer_flow_used=:customer_flow_used"), argThat(args ->
        args.get("flow_used").equals(args.get("customer_flow_used"))));
  }

  @Test void previewNeverWritesLocalCardsAndRulesReachTheClient() {
    when(db.rows(contains("FROM api_call_rules"), anyMap())).thenReturn(List.of(
        Map.of("rule_key", "rate_limit", "rule_value", "0", "status", 1),
        Map.of("rule_key", "batch_query_concurrency", "rule_value", "80", "status", 1)));
    when(client.usage(any(), eq(iccid))).thenReturn(Map.of("flow_used", BigDecimal.ONE));
    service.query(admin, 1, Map.of("iccid", iccid, "query", "usage"));
    var captor = ArgumentCaptor.forClass(CmccClient.Account.class);
    verify(client).usage(captor.capture(), eq(iccid));
    assertEquals(0, captor.getValue().rate());
    assertEquals(80, captor.getValue().concurrency());
    verify(db, never()).update(anyString(), anyMap());
  }

  @Test void syncingRequiresCardEditPermissionEvenWithCarrierEdit() {
    var operator = new Actor(2, "admin", "operator", "Operator", "OPERATOR",
        Map.of("/carrier_accounts", Map.of("view", true, "edit", true)));
    assertEquals(403, assertThrows(Api.Failure.class,
        () -> service.query(operator, 1, Map.of("iccid", iccid, "query", "both", "sync", true))).status);
    verifyNoInteractions(client, db);
  }
}
