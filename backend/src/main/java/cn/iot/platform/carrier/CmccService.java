package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CmccService {
  private static final Set<String> SECRETS = Set.of("api_password", "api_access_key", "api_secret_key");
  private static final Set<String> FIELDS = Set.of("name", "supplier_id", "api_enabled", "auth_method",
      "api_app_code", "api_password", "api_access_key", "api_secret_key");
  private final Db db;
  private final Audit audit;
  private final CmccClient client;

  public CmccService(Db db, Audit audit, CmccClient client) {
    this.db = db; this.audit = audit; this.client = client;
  }

  public Object accounts(Actor actor) {
    actor.require("carrier-accounts", "view");
    return Api.ok(db.rows("SELECT c.id,c.name,c.supplier_id,s.name supplier_name,c.carrier_type,c.api_enabled,c.auth_method"
        + " FROM carrier_accounts c JOIN suppliers s ON s.id=c.supplier_id WHERE c.carrier_type IN ('移动','中国移动') ORDER BY c.id DESC", Map.of()));
  }

  private Map<String, Object> account(long id) {
    return db.one("SELECT * FROM carrier_accounts WHERE id=:id AND carrier_type IN ('移动','中国移动')", Map.of("id", id));
  }

  public Object read(Actor actor, long id) {
    actor.require("carrier-accounts", "view");
    var row = account(id);
    var safe = new LinkedHashMap<String, Object>();
    for (String key : List.of("id", "name", "supplier_id", "api_enabled", "auth_method", "api_app_code"))
      safe.put(key, row.get(key));
    for (String key : SECRETS) safe.put(key + "_configured", !Objects.toString(row.get(key), "").isBlank());
    return Api.ok(safe);
  }

  @Transactional
  public Object save(Actor actor, Long id, Map<String, Object> body) {
    actor.require("carrier-accounts", id == null ? "create" : "edit");
    Values.only(body, FIELDS);
    Map<String, Object> current = id == null ? Map.of() : db.one(
        "SELECT * FROM carrier_accounts WHERE id=:id AND carrier_type IN ('移动','中国移动') FOR UPDATE", Map.of("id", id));
    var data = new LinkedHashMap<String, Object>();
    for (var field : Map.of("name", 200, "auth_method", 20, "api_app_code", 200).entrySet()) {
      if (id == null || body.containsKey(field.getKey())) {
        String value = Values.text(body, field.getKey(), field.getValue(), field.getKey().equals("name"));
        data.put(field.getKey(), value == null ? field.getKey().equals("auth_method") ? "appid_password" : "" : value);
      }
    }
    if (id == null || body.containsKey("supplier_id")) {
      long supplier = Values.integer(body.get("supplier_id"), "供应商", 1, Long.MAX_VALUE);
      db.one("SELECT id FROM suppliers WHERE id=:id FOR SHARE", Map.of("id", supplier));
      data.put("supplier_id", supplier);
    }
    if (id == null || body.containsKey("api_enabled"))
      data.put("api_enabled", Values.integer(body.getOrDefault("api_enabled", 0), "api_enabled", 0, 1));
    for (String secret : SECRETS) {
      if (!body.containsKey(secret)) continue;
      Object raw = body.get(secret);
      int max = secret.equals("api_access_key") ? 200 : 500;
      if (!(raw instanceof String value) || value.length() > max) throw Api.bad("凭据格式或长度不正确");
      if (!value.isBlank()) data.put(secret, value); // Empty means keep existing; never return saved secrets.
    }
    var merged = new HashMap<String, Object>(current);
    merged.putAll(data);
    String method = Objects.toString(merged.get("auth_method"), "appid_password");
    if (!Set.of("appid_password", "ak_sk").contains(method)) throw Api.bad("仅支持 AppID/Password 或 AK/SK 鉴权");
    if (((Number) merged.get("api_enabled")).intValue() == 1) {
      for (String field : method.equals("ak_sk") ? List.of("api_access_key", "api_secret_key") : List.of("api_app_code", "api_password"))
        if (Objects.toString(merged.get(field), "").isBlank()) throw Api.bad("启用接口前请填写完整鉴权信息");
    }
    long saved;
    if (id == null) {
      data.put("carrier_type", "移动");
      saved = db.insert("carrier_accounts", data);
    } else {
      saved = id;
      if (!data.isEmpty()) {
        var args = new HashMap<String, Object>(data);
        args.put("id", id);
        db.update("UPDATE carrier_accounts SET " + String.join(",", data.keySet().stream().map(k -> k + "=:" + k).toList())
            + ",updated_at=NOW(6) WHERE id=:id", args);
      }
      boolean changed = List.of("auth_method", "api_app_code", "api_password", "api_access_key", "api_secret_key").stream()
          .anyMatch(k -> data.containsKey(k) && !Objects.equals(Objects.toString(current.get(k), ""), data.get(k)));
      if (changed) db.update("DELETE FROM one_link_tokens WHERE carrier_account_id=:id", Map.of("id", id));
      client.invalidate(id);
    }
    audit.record(actor, id == null ? "create_cmcc_account" : "update_cmcc_account", "carrier_accounts", saved);
    return Api.ok(Map.of("id", saved));
  }

  public Object query(Actor actor, long id, Map<String, Object> body) {
    actor.require("carrier-accounts", "edit");
    Values.only(body, Set.of("iccid", "query", "sync"));
    String iccid = Values.text(body, "iccid", 30, true);
    if (!iccid.matches("[0-9]{18,22}")) throw Api.bad("请输入18至22位数字 ICCID");
    String query = Values.text(body, "query", 10, true);
    if (!Set.of("status", "usage", "both").contains(query)) throw Api.bad("请选择卡状态、流量或两项查询");
    Object sync = body.getOrDefault("sync", false);
    if (!(sync instanceof Boolean)) throw Api.bad("sync 必须为布尔值");
    if (Boolean.TRUE.equals(sync)) actor.require("cards", "edit");
    var row = account(id);
    if (Values.id(row, "api_enabled") != 1 || Values.id(row, "status") != 1) throw Api.conflict("该运营商账户未启用 API 或已停用");
    var rules = db.rows("SELECT rule_key,rule_value,status FROM api_call_rules WHERE carrier_account_id=:id"
        + " AND rule_key IN ('rate_limit','batch_query_concurrency')", Map.of("id", id));
    int rate = 20, concurrency = 50;
    Set<String> seen = new HashSet<>();
    for (var rule : rules) {
      String key = rule.get("rule_key").toString();
      if (!seen.add(key)) throw Api.conflict("存在重复接口规则，请先核对配置");
      if (Values.id(rule, "status") != 1) continue;
      int value = (int) Values.integer(rule.get("rule_value"), "接口调用规则", 0, 1_000_000);
      if (key.equals("rate_limit")) rate = value;
      else concurrency = Math.max(1, value);
    }
    // Bounds protect local resource use; request rate still honors the saved rule (0 = unlimited).
    var a = new CmccClient.Account(id, text(row, "auth_method"), text(row, "api_app_code"), text(row, "api_password"),
        text(row, "api_access_key"), text(row, "api_secret_key"), Math.min(rate, 10000), Math.min(concurrency, 384));
    if (!Set.of("appid_password", "ak_sk").contains(a.method())) throw Api.bad("该账户的鉴权方式不受支持");
    if (a.method().equals("ak_sk") ? a.ak().isBlank() || a.sk().isBlank() : a.appid().isBlank() || a.password().isBlank())
      throw Api.bad("请先配置完整的移动鉴权信息");
    var result = new LinkedHashMap<String, Object>();
    result.put("iccid", iccid);
    result.put("account_id", id);
    var reading = new LinkedHashMap<String, Object>();
    var failures = new LinkedHashMap<String, String>();
    if (!query.equals("usage")) {
      try { reading.putAll(client.status(a, iccid)); }
      catch (Api.Failure e) { failures.put("status", e.getMessage()); }
    }
    if (!query.equals("status")) {
      try { reading.putAll(client.usage(a, iccid)); }
      catch (Api.Failure e) { failures.put("usage", e.getMessage()); }
    }
    result.put("reading", reading);
    result.put("errors", failures);
    result.put("complete", failures.isEmpty());
    result.put("synced", Boolean.TRUE.equals(sync) && !reading.isEmpty() && sync(id, iccid, reading));
    audit.record(actor, "cmcc_query_" + query, "carrier_accounts", id);
    return Api.ok(result);
  }

  private boolean sync(long account, String iccid, Map<String, Object> reading) {
    // Only write cards that belong to this account; never infer ownership from ICCID alone.
    var data = new LinkedHashMap<String, Object>();
    if (reading.containsKey("carrier_card_status")) data.put("carrier_card_status", reading.get("carrier_card_status"));
    if (reading.get("carrier_status_changed_at") != null) data.put("carrier_status_changed_at", reading.get("carrier_status_changed_at"));
    if (reading.containsKey("flow_used")) {
      data.put("flow_used", reading.get("flow_used"));
      data.put("customer_flow_used", reading.get("flow_used"));
    }
    if (data.isEmpty()) return false;
    var args = new HashMap<String, Object>(data);
    args.put("account", account); args.put("iccid", iccid);
    return db.update("UPDATE cards c SET " + String.join(",", data.keySet().stream().map(k -> "c." + k + "=:" + k).toList())
        + ",c.updated_at=NOW(6) WHERE c.iccid=:iccid AND c.deleted_at IS NULL"
        + " AND EXISTS(SELECT 1 FROM sim_card_inventories i WHERE i.card_id=c.id AND i.carrier_account_id=:account)", args) > 0;
  }

  private static String text(Map<String, Object> row, String key) { return Objects.toString(row.get(key), ""); }
}
