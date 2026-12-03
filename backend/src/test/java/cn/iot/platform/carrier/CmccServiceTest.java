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
  @Test void informationQueryDoesNotRequestStatusOrUsageAndWritesInventoryDates() {
    when(client.identity(any(),eq(iccid))).thenReturn(Map.of("msisdn","1442578058669", "imsi","460130478058669"));
    when(client.basic(any(),eq(iccid))).thenReturn(Map.of("activate_time",java.time.LocalDateTime.of(2026,11,18,9,21)));
    when(db.update(startsWith("UPDATE cards"),anyMap())).thenReturn(1);
    var result = data(service.query(admin,1,Map.of("iccid",iccid,"query","info","sync",true)));
    assertEquals(true,result.get("complete")); assertEquals(true,result.get("synced"));
    verify(client,never()).status(any(),anyString()); verify(client,never()).usage(any(),anyString());
    verify(db).update(contains("i.activation_time=c.activate_time"),eq(Map.of("account",1L,"iccid",iccid)));
  }

  @Test void informationSyncRequiresInventoryPermissionAndThirdPartyAccountsNeverContactCmcc() {
    var limited = new Actor(2,"admin","limited","Limited","OPERATOR",Map.of(
        "/carrier_accounts",Map.of("edit",true),"/sim_cards",Map.of("edit",true)));
    assertEquals(403, assertThrows(Api.Failure.class, () -> service.query(limited,1,Map.of("iccid",iccid,"query","info","sync",true))).status);
    verifyNoInteractions(db,client);
    account.put("account_type","第三方API");
    assertEquals(409, assertThrows(Api.Failure.class, () -> service.query(admin,1,Map.of("iccid",iccid,"query","info"))).status);
    verifyNoInteractions(client);
  }

  @Test void detailSyncRequiresInventoryPermissionBeforeAnyExternalCall() {
    var limited = new Actor(2,"admin","limited","Limited","OPERATOR",Map.of(
        "/carrier_accounts",Map.of("edit",true),"/sim_cards",Map.of("edit",true)));
    assertEquals(403, assertThrows(Api.Failure.class, () -> service.query(limited,1,Map.of("iccid",iccid,"query","details","sync",true))).status);
    verifyNoInteractions(db,client);
  }

  @Test void detailsPersistSuccessfulFieldsAndReportIndependentFailures() {
    when(client.identity(any(),eq(iccid))).thenReturn(Map.of("imsi","001234567890123"));
    when(client.basic(any(),eq(iccid))).thenThrow(CmccClient.upstream("基本信息失败","upstream"));
    when(client.status(any(),eq(iccid))).thenReturn(Map.of("carrier_card_status","停机"));
    when(client.usage(any(),eq(iccid))).thenReturn(Map.of("flow_used",new BigDecimal("2.00"),"unit","MB"));
    when(db.update(startsWith("UPDATE cards"),anyMap())).thenReturn(1);
    var result=data(service.query(admin,1,Map.of("iccid",iccid,"query","details","sync",true)));
    assertEquals(false,result.get("complete")); assertEquals(true,result.get("synced"));
    assertTrue(((Map<?,?>)result.get("errors")).containsKey("basic"));
    verify(db).update(argThat(sql -> sql.startsWith("UPDATE cards") && sql.contains("c.imsi=:imsi") && !sql.contains("open_date=")),argThat(args -> args.get("imsi").equals("001234567890123")));
    verify(db).update(argThat(sql -> sql.startsWith("UPDATE sim_card_inventories") && sql.contains("carrier_status=") && !sql.contains("activation_time=")),eq(Map.of("account",1L,"iccid",iccid)));
  }
  Db db;
  Audit audit;
  CmccClient client;
  CmccService service;
  final Actor admin = new Actor(1, "admin", "test", "Test", "SUPER_ADMIN", Map.of());
  Map<String, Object> account;
  final String iccid = "89860000000000000001";
  @BeforeEach void setup() {
    db = mock(Db.class); audit = mock(Audit.class); client = mock(CmccClient.class);
    service = new CmccService(db, audit, client, new CarrierAccountService(db, audit, client));
    account = new HashMap<>(Map.of("id", 1L, "name", "test", "supplier_id", 1L, "api_enabled", 1,
        "status", 1, "auth_method", "appid_password", "api_app_code", "test-app", "api_password", "secret"));
    account.put("carrier_type", "中国移动");
    when(db.one(contains("FROM carrier_accounts"), anyMap())).thenReturn(account);
    when(db.one(contains("FROM external_api_categories"),anyMap())).thenReturn(Map.of("code","CMCC","name","中国移动","handler","CMCC","account_type","运营商API","status",1));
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
