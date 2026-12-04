package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.stereotype.Service;

/** Pool-specific permissions and job scope; never expose account credentials or card tasks. */
@Service
public class CarrierPoolSync {
  private final Db db;
  private final CarrierGateway gateway;
  private final CarrierJobs jobs;

  public CarrierPoolSync(Db db, CarrierGateway gateway, CarrierJobs jobs) {
    this.db = db;
    this.gateway = gateway;
    this.jobs = jobs;
  }

  public Object options(Actor actor) {
    actor.require("carrier-traffic-pools", "view");
    var rows =
        db.rows(
            "SELECT a.id,a.name,a.supplier_id,a.account_type,a.external_api_category,c.name"
                + " external_api_category_name FROM carrier_accounts a LEFT JOIN"
                + " external_api_categories c ON c.code=a.external_api_category ORDER BY"
                + " a.name,a.id",
            Map.of());
    var result = new ArrayList<Map<String, Object>>();
    for (var row : rows) {
      var item = new LinkedHashMap<>(row);
      try {
        var resolved = gateway.account(Values.id(row, "id"));
        item.put("external_api_category", resolved.get("external_api_category"));
        item.put("external_api_category_name", resolved.get("external_api_category_name"));
        item.put("protocol", resolved.get("external_api_handler"));
        boolean supported = CarrierGateway.poolSyncSupported(resolved);
        if (supported) gateway.credentials(resolved);
        item.put("supported", supported);
        item.put("reason", supported ? switch(Objects.toString(resolved.get("external_api_handler"),"")){case "CMCC" -> "移动直连：群组列表 + 套餐余量 + 本月用量 + 成员数";case "CMTE" -> "电信直连：群组列表 + 群组用量（容量需人工维护）";default -> "获取流量池列表 getPoolList";} : "该外部分类尚未接入流量池列表接口");
      } catch (Api.Failure e) {
        item.put("supported", false);
        item.put("reason", e.getMessage());
      }
      result.add(item);
    }
    return Api.ok(result);
  }

  public Object create(Actor actor, long account, Map<String, Object> body) {
    actor.require("carrier-traffic-pools", "view");
    actor.require("carrier-traffic-pools", "edit");
    Values.only(body, Set.of("request_key"));
    String key = Values.text(body, "request_key", 100, true);
    return Api.ok(
        Map.of(
            "id",
            jobs.enqueue(
                actor.id(),
                account,
                Map.of("query", "pool_sync", "sync", true, "request_key", key),
                2)));
  }

  public Object list(Actor actor, long account) {
    actor.require("carrier-traffic-pools", "view");
    return Api.ok(
        db.rows(
            "SELECT id,account_id,state,created_at,updated_at FROM carrier_query_jobs WHERE"
                + " account_id=:account AND mode='pool_sync' ORDER BY id DESC LIMIT 20",
            Map.of("account", account)));
  }

  public Object detail(Actor actor, long account, long job) {
    actor.require("carrier-traffic-pools", "view");
    var row =
        db.one(
            "SELECT id,account_id,state,created_at,updated_at FROM carrier_query_jobs WHERE id=:job"
                + " AND account_id=:account AND mode='pool_sync'",
            Map.of("job", job, "account", account));
    var result = new LinkedHashMap<>(row);
    var items =
        db.rows(
            "SELECT state,attempts,reading_json,errors_json,next_run_at FROM carrier_query_items"
                + " WHERE job_id=:job ORDER BY id",
            Map.of("job", job));
    result.put(
        "items",
        items.stream()
            .map(
                i -> {
                  var item = new LinkedHashMap<>(i);
                  item.put("reading", jobs.readMap(item.remove("reading_json")));
                  item.put("errors", jobs.readMap(item.remove("errors_json")));
                  return item;
                })
            .toList());
    return Api.ok(result);
  }
}
