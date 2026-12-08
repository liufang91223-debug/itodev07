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
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.*;

@EnabledIfEnvironmentVariable(named = "IOT_CARRIER_JOB_DB_TESTS", matches = "true")
class CarrierPoolSyncDatabaseTest {
  @Test
  void routesByExternalCategoryAndRunsDurableAccountScopedAtomicSync() throws Exception {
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
    var calls = new AtomicInteger();
    var reply = new AtomicReference<Object>(List.of(CarrierPoolSyncTest.pool("13276")));
    var fail = new AtomicBoolean(false);
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        YixiClient.PATH,
        ex -> {
          try {
            var params =
                YixiClientTest.decode(
                    new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            assertEquals("getPoolList", params.get("method"));
            assertFalse(params.containsKey("iccid"));
            calls.incrementAndGet();
            byte[] body =
                json.writeValueAsBytes(
                    Map.of("resultCode", fail.get() ? "301" : "0", "description", reply.get()));
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
          } catch (Exception e) {
            throw new java.io.IOException(e);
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
    var yixi = new YixiClient(json, logs);
    yixi.sharedQuota(new CarrierSharedQuota(db, manager));
    var supplierClient = new LegacySupplierClient(json, db, logs, yixi);
    supplierClient.endpointPolicy(new SupplierEndpointPolicy(base));
    var gateway =
        new CarrierGateway(
            db,
            cmcc,
            new CtClient(json, logs, base),
            supplierClient,
            new CmccQueryPersistence(db, audit),
            json,
            manager);
    String marker = "pool_sync_" + UUID.randomUUID().toString().substring(0, 8),
        category = marker.toUpperCase();
    long supplier = 0, account = 0, other = 0, direct = 0;
    try (var jobs = new CarrierJobs(db, gateway, json, manager, true)) {
      supplier = db.insert("suppliers", Map.of("name", marker, "code", marker));
      db.insert(
          "external_api_categories",
          Map.of(
              "code",
              category,
              "name",
              marker,
              "handler",
              YixiClient.CODE,
              "account_type",
              "第三方API"));
      var accountData =
          new LinkedHashMap<String, Object>(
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
                  category,
                  "api_adapter",
                  "JASPER",
                  "auth_method",
                  "ak_sk",
                  "api_enabled",
                  1,
                  "api_server_domain",
                  base));
      accountData.putAll(
          Map.of(
              "api_access_key",
              YixiClientTest.ACCOUNT.ak(),
              "api_secret_key",
              YixiClientTest.ACCOUNT.sk(),
              "api_password",
              YixiClientTest.ACCOUNT.password()));
      account = db.insert("carrier_accounts", accountData);
      accountData.put("name", marker + "other");
      other = db.insert("carrier_accounts", accountData);
      direct =
          db.insert(
              "carrier_accounts",
              Map.of(
                  "name",
                  marker + "direct",
                  "supplier_id",
                  supplier,
                  "carrier_type",
                  "移动",
                  "account_type",
                  "运营商API",
                  "external_api_category",
                  "CMCC",
                  "api_enabled",
                  1));
      var service = new CarrierPoolSync(db, gateway, jobs);
      var actor =
          new Actor(
              1,
              "admin",
              "pool-editor",
              "Pool editor",
              "OPERATOR",
              Map.of("/carrier_traffic_pools", Map.of("view", true, "edit", true)));
      assertFalse(actor.allowed("carrier-accounts", "edit"));
      assertFalse(actor.allowed("cards", "edit"));
      long first = create(service, actor, account, "pool-sync-key-0001");
      assertEquals(first, create(service, actor, account, "pool-sync-key-0001"));
      assertEquals(first, create(service, actor, account, "pool-sync-key-0002"));
      assertEquals(
          1,
          db.count(
              "SELECT COUNT(*) FROM carrier_query_items WHERE job_id=:job", Map.of("job", first)));
      jobs.work(account);
      var p = Map.of("account", account);
      var pool = db.one("SELECT * FROM carrier_traffic_pools WHERE carrier_account_id=:account", p);
      assertEquals(new BigDecimal("449370.00"), pool.get("capacity"));
      assertEquals(new BigDecimal("14076.91"), pool.get("remote_usage_mb"));
      assertEquals(category, pool.get("remote_external_category"));
      assertEquals(1, calls.get());
      assertEquals("succeeded", detail(service, actor, account, first).get("state"));
      assertEquals(
          0,
          db.count(
              "SELECT COUNT(*) FROM carrier_traffic_pools WHERE carrier_account_id=:account",
              Map.of("account", other)));
      db.update(
          "UPDATE carrier_traffic_pools SET oversell_ratio_book=1.25,billing_mode='后付',status='已停用'"
              + " WHERE carrier_account_id=:account",
          p);
      var changed = CarrierPoolSyncTest.pool("13276");
      changed.put("name", "更新名称");
      reply.set(List.of(changed));
      long second = create(service, actor, account, "pool-sync-key-0003");
      jobs.work(account);
      var updated =
          db.one("SELECT * FROM carrier_traffic_pools WHERE carrier_account_id=:account", p);
      assertEquals(pool.get("id"), updated.get("id"));
      assertEquals("更新名称", updated.get("name"));
      assertEquals("已停用", updated.get("status"));
      assertEquals("后付", updated.get("billing_mode"));
      assertEquals(new BigDecimal("1.25"), updated.get("oversell_ratio_book"));
      // A malformed second row must prevent even the first valid row from being changed.
      changed.put("name", "不可部分保存");
      var bad = CarrierPoolSyncTest.pool("2");
      bad.remove("flow_use");
      reply.set(List.of(changed, bad));
      long invalid = create(service, actor, account, "pool-sync-key-0004");
      jobs.work(account);
      assertEquals(
          "更新名称",
          db.one("SELECT name FROM carrier_traffic_pools WHERE carrier_account_id=:account", p)
              .get("name"));
      assertEquals("partial", detail(service, actor, account, invalid).get("state"));
      // Failure and an empty successful list both preserve historical pools.
      fail.set(true);
      long failed = create(service, actor, account, "pool-sync-key-0005");
      jobs.work(account);
      assertEquals("running", detail(service, actor, account, failed).get("state"));
      assertEquals(
          "retry",
          db.one("SELECT state FROM carrier_query_items WHERE job_id=:job", Map.of("job", failed))
              .get("state"));
      fail.set(false);
      reply.set(List.of());
      db.update(
          "UPDATE carrier_query_jobs SET next_run_at=NOW(6) WHERE id=:job", Map.of("job", failed));
      db.update(
          "UPDATE carrier_query_items SET next_run_at=NOW(6) WHERE job_id=:job",
          Map.of("job", failed));
      jobs.work(account);
      assertEquals("succeeded", detail(service, actor, account, failed).get("state"));
      long empty = create(service, actor, account, "pool-sync-key-0006");
      jobs.work(account);
      assertEquals("succeeded", detail(service, actor, account, empty).get("state"));
      assertEquals(
          1,
          db.count(
              "SELECT COUNT(*) FROM carrier_traffic_pools WHERE carrier_account_id=:account", p));
      final long wrong = other, unsupported = direct;
      assertEquals(
          404, assertThrows(Api.Failure.class, () -> service.detail(actor, wrong, first)).status);
      int before = calls.get();
      assertThrows(
          Api.Failure.class, () -> create(service, actor, unsupported, "pool-sync-key-0007"));
      assertEquals(before, calls.get());
      assertFalse(service.options(actor).toString().contains(YixiClientTest.ACCOUNT.sk()));
    } finally {
      server.stop(0);
      for (long id : List.of(account, other, direct))
        if (id > 0) {
          var p = Map.of("account", id);
          db.update(
              "DELETE i FROM carrier_query_items i JOIN carrier_query_jobs j ON j.id=i.job_id WHERE"
                  + " j.account_id=:account",
              p);
          for (String table :
              List.of(
                  "carrier_query_jobs",
                  "carrier_account_leases",
                  "carrier_api_permits",
                  "carrier_api_buckets",
                  "carrier_remote_snapshots"))
            db.update("DELETE FROM " + table + " WHERE account_id=:account", p);
          db.update("DELETE FROM api_call_logs WHERE carrier_account_id=:account", p);
          db.update("DELETE FROM carrier_traffic_pools WHERE carrier_account_id=:account", p);
          db.update("DELETE FROM carrier_accounts WHERE id=:account", p);
        }
      db.update("DELETE FROM external_api_categories WHERE code=:code", Map.of("code", category));
      if (supplier > 0) db.update("DELETE FROM suppliers WHERE id=:id", Map.of("id", supplier));
    }
  }

  private long create(CarrierPoolSync service, Actor actor, long account, String key) {
    return ((Number)
            ((Map<?, ?>)
                    ((Map<?, ?>) service.create(actor, account, Map.of("request_key", key)))
                        .get("data"))
                .get("id"))
        .longValue();
  }

  private Map<?, ?> detail(CarrierPoolSync service, Actor actor, long account, long job) {
    return (Map<?, ?>) ((Map<?, ?>) service.detail(actor, account, job)).get("data");
  }
}
