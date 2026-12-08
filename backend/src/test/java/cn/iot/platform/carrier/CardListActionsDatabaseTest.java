package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.inventory.CardCustomerDates;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.*;

@EnabledIfEnvironmentVariable(named = "IOT_CARRIER_JOB_DB_TESTS", matches = "true")
class CardListActionsDatabaseTest {
  @SuppressWarnings("unchecked")
  @Test
  void durableCommandsDeduplicateRejectChangedScopeAndNeverResendUnknownWrites() throws Exception {
    String url = System.getenv("DB_URL");
    assertTrue(url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    var source =
        new DriverManagerDataSource(
            url, System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"));
    var db = new Db(new NamedParameterJdbcTemplate(source));
    var gateway = mock(CarrierGateway.class);
    var client = mock(CmccClient.class);
    var credentials =
        new CmccClient.Account(1, "appid_password", "fixture", "fixture", "", "", 0, 1);
    when(gateway.account(anyLong()))
        .thenReturn(Map.of("carrier_type", "移动", "account_type", "运营商API"));
    when(gateway.credentials(anyMap())).thenReturn(credentials);
    var sent = new AtomicInteger();
    when(client.command(any(), anyString(), anyString(), anyString(), anyString()))
        .thenAnswer(
            i -> {
              sent.incrementAndGet();
              return new CarrierResponse(
                  "transport_error", "TRANSPORT", List.of(), CarrierResponse.Error.TRANSPORT);
            });
    var actor = new Actor(1, "admin", "fixture", "Fixture", "SUPER_ADMIN", Map.of());
    String marker = "card_action_" + UUID.randomUUID().toString().substring(0, 8),
        iccid =
            "8986"
                + String.format("%016d", Math.floorMod(System.nanoTime(), 10_000_000_000_000_000L));
    long card = 0, account = 0, supplier = 0, operator = 0, agent = 0;
    var jobs = new ArrayList<Long>();
    try (var actions =
        new CardListActions(
            mock(CardCustomerDates.class),
            db,
            new Audit(db),
            new ObjectMapper(),
            gateway,
            client,
            mock(CtClient.class),
            new DataSourceTransactionManager(source),
            true)) {
      supplier = db.insert("suppliers", Map.of("name", marker, "code", marker));
      account =
          db.insert(
              "carrier_accounts",
              Map.of("name", marker, "carrier_type", "移动", "supplier_id", supplier));
      operator =
          db.insert(
              "operator_configs",
              Map.of("name", marker, "code", marker, "adapter_class", "cmcc", "config", "{}"));
      card =
          db.insert("cards", Map.of("iccid", iccid, "status", "pending", "operator_id", operator));
      long stock = db.insert(
          "sim_card_inventories",
          Map.of(
              "card_id",
              card,
              "carrier_account_id",
              account,
              "supplier_id",
              supplier,
              "billing_mode",
              "预付"));
      var body =
          new HashMap<String, Object>(
              Map.of(
                  "action",
                  "network_stop",
                  "identifiers",
                  List.of(iccid, iccid),
                  "apn",
                  "cmiot",
                  "request_key",
                  marker,
                  "confirmed",
                  true));
      long remote = id(actions.create(actor, body));
      jobs.add(remote);
      assertEquals(remote, id(actions.create(actor, body)));
      body.put("identifiers", List.of(iccid));
      assertEquals(remote, id(actions.create(actor, body)));
      body.put("apn", "other");
      assertThrows(Api.Failure.class, () -> actions.create(actor, body));
      body.put("apn", "cmiot");
      body.put("request_key", marker + "_missing");
      body.put("identifiers", List.of(iccid, "00000000000000000000"));
      assertThrows(Api.Failure.class, () -> actions.create(actor, body));
      assertEquals(
          1,
          db.count(
              "SELECT COUNT(*) FROM card_action_items WHERE job_id=:id", Map.of("id", remote)));
      for (String action : List.of("customer_activate", "disconnect_confirm", "cancel")) {
        long local =
            id(
                actions.create(
                    actor,
                    Map.of(
                        "action",
                        action,
                        "identifiers",
                        List.of(iccid),
                        "request_key",
                        marker + "_" + action,
                        "confirmed",
                        true)));
        jobs.add(local);
      }
      actions.dispatch();
      for (int i = 0;
          i < 100
              && db.count(
                      "SELECT COUNT(*) FROM card_action_items WHERE job_id IN (:jobs) AND state IN"
                          + " ('queued','running')",
                      Map.of("jobs", jobs))
                  > 0;
          i++) Thread.sleep(30);
      assertEquals(
          0,
          db.count(
              "SELECT COUNT(*) FROM card_action_items WHERE job_id IN (:jobs) AND state IN"
                  + " ('queued','running')",
              Map.of("jobs", jobs)));
      assertEquals(
          "unknown",
          db.one("SELECT state FROM card_action_items WHERE job_id=:id", Map.of("id", remote))
              .get("state"));
      assertEquals(
          3,
          db.count(
              "SELECT COUNT(*) FROM card_action_items WHERE job_id IN (:jobs) AND"
                  + " state='succeeded'",
              Map.of("jobs", jobs)));
      var current =
          db.one(
              "SELECT status,status_before_change,customer_activate_time,disconnect_manual_state"
                  + " FROM cards WHERE id=:id",
              Map.of("id", card));
      assertEquals("cancelled", current.get("status"));
      assertEquals("active", current.get("status_before_change"));
      assertNotNull(current.get("customer_activate_time"));
      assertEquals("confirmed", current.get("disconnect_manual_state"));
      assertEquals(
          "已销卡",
          db.one("SELECT status FROM sim_card_inventories WHERE card_id=:id", Map.of("id", card))
              .get("status"));
      actions.dispatch();
      Thread.sleep(100);
      assertEquals(1, sent.get());
      var detail =
          (Map<String, Object>) ((Map<String, Object>) actions.detail(actor, remote)).get("data");
      assertEquals(1, ((List<?>) detail.get("items")).size());
      assertNotNull(actions.history(actor));
      var denied = new Actor(2, "admin", "test", "test", "ADMIN", Map.of());
      assertThrows(Api.Failure.class, () -> actions.create(denied, body));
      // Successful upstream writes store the two-value dictionary; reasons stay separate.
      agent = db.insert("agents", Map.of("name", marker, "agent_level", 1, "path", marker));
      db.insert("agent_sim_cards", Map.of("sim_inventory_id", stock, "agent_id", agent, "iccid", iccid, "network_status", "正常"));
      db.update("UPDATE cards SET status='active' WHERE id=:id", Map.of("id", card));
      when(client.command(any(), anyString(), anyString(), anyString(), anyString()))
          .thenReturn(new CarrierResponse("0", "success", List.of(), CarrierResponse.Error.NONE));
      for (String action : List.of("network_stop", "network_resume", "keep", "unkeep")) {
        long job = id(actions.create(actor, Map.of("action", action, "identifiers", List.of(iccid),
            "apn", "cmiot", "method", "cut_network", "request_key", marker + "_successful_" + action, "confirmed", true)));
        jobs.add(job);
        actions.dispatch();
        for (int i = 0; i < 100 && db.count("SELECT COUNT(*) FROM card_action_items WHERE job_id=:id AND state IN ('queued','running')", Map.of("id", job)) > 0; i++)
          Thread.sleep(30);
        assertEquals("succeeded", db.one("SELECT state FROM card_action_items WHERE job_id=:id", Map.of("id", job)).get("state"));
        boolean stopped = action.equals("network_stop") || action.equals("keep");
        assertEquals(stopped ? "停机" : "正常", db.one("SELECT network_status FROM agent_sim_cards WHERE iccid=:iccid", Map.of("iccid", iccid)).get("network_status"));
        assertEquals(action.equals("network_stop") ? "manual_stop" : action.equals("keep") ? "keep_number" : "",
            db.one("SELECT disconnect_reason FROM cards WHERE id=:id", Map.of("id", card)).get("disconnect_reason"));
      }
    } finally {
      var p =
          Map.of("card", card, "account", account, "jobs", jobs.isEmpty() ? List.of(-1L) : jobs);
      db.update("DELETE FROM card_action_items WHERE job_id IN (:jobs)", p);
      db.update("DELETE FROM card_action_jobs WHERE id IN (:jobs)", p);
      db.update(
          "DELETE FROM audit_events WHERE (target_type='card_action_jobs' AND target_id IN (:jobs))"
              + " OR (target_type='cards' AND target_id=:card)",
          p);
      db.update("DELETE FROM agent_sim_cards WHERE iccid=:iccid", Map.of("iccid", iccid));
      db.update("DELETE FROM agents WHERE id=:id", Map.of("id", agent));
      db.update("DELETE FROM sim_card_inventories WHERE card_id=:card", p);
      db.update("DELETE FROM cards WHERE id=:card", p);
      db.update("DELETE FROM carrier_accounts WHERE id=:account", p);
      db.update("DELETE FROM suppliers WHERE id=:id", Map.of("id", supplier));
      db.update("DELETE FROM operator_configs WHERE id=:id", Map.of("id", operator));
    }
  }

  private static long id(Object response) {
    return ((Number) ((Map<?, ?>) ((Map<?, ?>) response).get("data")).get("id")).longValue();
  }
}
