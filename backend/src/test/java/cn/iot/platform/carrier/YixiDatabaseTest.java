package cn.iot.platform.carrier;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.*;

@EnabledIfEnvironmentVariable(named = "IOT_CARRIER_JOB_DB_TESTS", matches = "true")
class YixiDatabaseTest {
  @Test
  void dispatchesDictionaryProtocolAndPersistsOnlySuccessfulOwnedProviderFields() throws Exception {
    String url = System.getenv("DB_URL");
    assertTrue(
        url != null
            && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    var source =
        new DriverManagerDataSource(
            url, System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"));
    var db = new Db(new NamedParameterJdbcTemplate(source));
    var manager = new DataSourceTransactionManager(source);
    var json = new ObjectMapper().findAndRegisterModules();
    var audit = new Audit(db);
    var failUsage = new AtomicBoolean(true);
    String iccid =
        "8986A" + String.format("%015d", Math.floorMod(System.nanoTime(), 1_000_000_000_000_000L));
    String imsi = "460" + iccid.substring(iccid.length() - 12);
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        ex -> {
          try {
            var p =
                YixiClientTest.decode(
                    new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String method = p.get("method");
            boolean fail = method.equals("queryTraffic") && failUsage.get();
            Object data =
                switch (method) {
                  case "getSIMInfo" ->
                      Map.of(
                          "iccid",
                          iccid,
                          "imsi",
                          imsi,
                          "msisdn",
                          "861442000000001",
                          "imei",
                          "0863816040642345",
                          "paddle_date",
                          "2026-11-02T10:44:56",
                          "activate_date",
                          "2026-11-22T17:10:23",
                          "p_name",
                          "供应商30M",
                          "pid",
                          "provider-13276",
                          "serviceEndTime",
                          "2036-11-01T00:00:00");
                  case "queryCardMainStatus" ->
                      Map.of("iccid", iccid, "simStatus", "已激活", "simStatusType", 0);
                  default -> Map.of("iccid", iccid, "totalVolumnGPRS", 1302528);
                };
            byte[] bytes =
                json.writeValueAsBytes(
                    Map.of("resultCode", fail ? "301" : "0", "description", data));
            ex.sendResponseHeaders(200, bytes.length);
            ex.getResponseBody().write(bytes);
          } catch (Exception e) {
            throw new RuntimeException(e);
          } finally {
            ex.close();
          }
        });
    server.start();
    String base = "http://127.0.0.1:" + server.getAddress().getPort();
    var logs = new JdbcCarrierCallLogs(db, json);
    var cmcc =
        new CmccClient(
            json, new JdbcCmccTokens(db), base, base, Clock.system(CmccClient.ZONE), logs);
    var client = new YixiClient(json, logs);
    client.endpointPolicy(new SupplierEndpointPolicy(base));
    client.sharedQuota(new CarrierSharedQuota(db, manager));
    var gateway =
        new CarrierGateway(
            db,
            cmcc,
            new CtClient(json, logs, base),
            new LegacySupplierClient(json, db, logs, client),
            new CmccQueryPersistence(db, audit),
            json,
            manager);
    var actor = new Actor(1, "admin", "fixture", "Fixture", "SUPER_ADMIN", Map.of());
    long supplier = 0, operator = 0, account = 0, card = 0;
    try (var jobs = new CarrierJobs(db, gateway, json, manager, true)) {
      String marker = "yixi_test_" + UUID.randomUUID().toString().substring(0, 8);
      supplier = db.insert("suppliers", Map.of("name", marker, "code", marker));
      operator =
          db.insert(
              "operator_configs",
              Map.of("name", marker, "code", marker, "adapter_class", "yixi", "config", "{}"));
      var service = new CarrierAccountService(db, audit, cmcc);
      service.endpointPolicy(new SupplierEndpointPolicy(base));
      var body = new LinkedHashMap<String, Object>();
      body.putAll(
          Map.of(
              "name",
              marker,
              "supplier_id",
              supplier,
              "carrier_type",
              "移动",
              "account_type",
              "第三方API",
              "external_api_category",
              YixiClient.CODE,
              "auth_method",
              "ak_sk",
              "api_enabled",
              1,
              "api_server_domain",
              base));
      body.putAll(
          Map.of(
              "api_access_key",
              YixiClientTest.ACCOUNT.ak(),
              "api_secret_key",
              YixiClientTest.ACCOUNT.sk(),
              "api_password",
              YixiClientTest.ACCOUNT.password()));
      var missing = new LinkedHashMap<>(body);
      missing.remove("api_password");
      assertThrows(Api.Failure.class, () -> service.save(actor, null, missing));
      var saved = (Map<?, ?>) service.save(actor, null, body);
      account = ((Number) ((Map<?, ?>) saved.get("data")).get("id")).longValue();
      assertTrue(gateway.modes(account).contains("package"));
      assertFalse(CarrierGateway.tokenSupported(gateway.account(account)));
      card =
          db.insert(
              "cards",
              Map.of(
                  "operator_id",
                  operator,
                  "iccid",
                  iccid,
                  "package_name",
                  "客户销售套餐",
                  "expire_time",
                  "2027-01-01 00:00:00",
                  "flow_used",
                  new BigDecimal("8.88"),
                  "status",
                  "inventory"));
      db.insert(
          "sim_card_inventories",
          Map.of(
              "card_id",
              card,
              "supplier_id",
              supplier,
              "carrier_account_id",
              account,
              "billing_mode",
              "预付"));
      var args = Map.of("account", account, "card", card);
      long job =
          jobs.create(
              actor,
              account,
              Map.of(
                  "query",
                  "details",
                  "iccids",
                  List.of(iccid),
                  "sync",
                  true,
                  "request_key",
                  UUID.randomUUID().toString()));
      jobs.work(account);
      var item = db.one("SELECT * FROM carrier_query_items WHERE job_id=:job", Map.of("job", job));
      assertEquals("partial", item.get("state"));
      assertTrue(item.get("errors_json").toString().contains("usage"));
      var row = db.one("SELECT * FROM cards WHERE id=:card", args);
      assertEquals(imsi, row.get("imsi"));
      assertEquals("861442000000001", row.get("msisdn"));
      assertEquals("0863816040642345", row.get("device_imei"));
      assertEquals("已激活", row.get("carrier_card_status"));
      assertEquals(new BigDecimal("8.88"), row.get("flow_used"));
      assertEquals("供应商30M", row.get("carrier_package_name"));
      assertEquals("provider-13276", row.get("carrier_package_code"));
      assertNotNull(row.get("carrier_expire_time"));
      assertEquals("客户销售套餐", row.get("package_name"));
      assertTrue(row.get("expire_time").toString().startsWith("2027-01-01"));
      assertEquals("inventory", row.get("status"));
      assertNotNull(
          db.one("SELECT data_update_time FROM sim_card_inventories WHERE card_id=:card", args)
              .get("data_update_time"));
      failUsage.set(false);
      long second =
          jobs.create(
              actor,
              account,
              Map.of(
                  "query",
                  "usage",
                  "iccids",
                  List.of(iccid),
                  "sync",
                  true,
                  "request_key",
                  UUID.randomUUID().toString()));
      jobs.work(account);
      assertEquals(
          "succeeded",
          db.one("SELECT state FROM carrier_query_jobs WHERE id=:job", Map.of("job", second))
              .get("state"));
      assertEquals(
          new BigDecimal("1.24"),
          db.one("SELECT flow_used FROM cards WHERE id=:card", args).get("flow_used"));
      var preview =
          gateway.queryOne(
              actor,
              account,
              iccid,
              "details",
              Map.of(),
              false,
              CarrierContracts.Context.manual(),
              Set.of(),
              () -> {});
      assertFalse(preview.synced());
      assertTrue(preview.errors().isEmpty());
      service.save(
          actor, account, Map.of("api_access_key", "", "api_secret_key", "", "api_password", ""));
      assertEquals(
          YixiClientTest.ACCOUNT.password(),
          gateway.credentials(gateway.account(account)).password());
      String log =
          db.rows("SELECT * FROM api_call_logs WHERE carrier_account_id=:account", args).toString();
      assertTrue(log.contains("supplier.SHANGHAI_YIXI.getSIMInfo"));
      assertFalse(log.contains(YixiClientTest.ACCOUNT.password()));
      assertFalse(log.contains(YixiClientTest.ACCOUNT.sk()));
    } finally {
      server.stop(0);
      var p = Map.of("account", account, "supplier", supplier, "operator", operator, "card", card);
      db.update(
          "DELETE i FROM carrier_query_items i JOIN carrier_query_jobs j ON j.id=i.job_id WHERE"
              + " j.account_id=:account",
          p);
      for (String table :
          List.of(
              "carrier_query_jobs",
              "carrier_schedule_runs",
              "carrier_account_leases",
              "carrier_api_permits",
              "carrier_api_buckets",
              "carrier_remote_snapshots",
              "supplier_api_tokens"))
        db.update("DELETE FROM " + table + " WHERE account_id=:account", p);
      for (String table : List.of("api_call_rules", "api_call_logs", "one_link_tokens"))
        db.update("DELETE FROM " + table + " WHERE carrier_account_id=:account", p);
      db.update(
          "DELETE FROM audit_events WHERE target_type='carrier_accounts' AND target_id=:account",
          p);
      db.update("DELETE FROM sim_card_inventories WHERE card_id=:card", p);
      db.update("DELETE FROM cards WHERE id=:card", p);
      db.update("DELETE FROM carrier_accounts WHERE id=:account", p);
      db.update("DELETE FROM operator_configs WHERE id=:operator", p);
      db.update("DELETE FROM suppliers WHERE id=:supplier", p);
    }
  }
}
