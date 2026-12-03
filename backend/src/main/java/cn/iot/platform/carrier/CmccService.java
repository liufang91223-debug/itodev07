package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CmccService {
  private static final Set<String> FIELDS = Set.of("name", "supplier_id", "api_enabled", "auth_method",
      "api_app_code", "api_password", "api_access_key", "api_secret_key");
  private final Db db;
  private final CarrierAccountService accounts;
  private final CarrierRegistry registry;
  private final CmccQueryPersistence persistence;

  public CmccService(Db db, Audit audit, CmccClient client, CarrierAccountService accounts) {
    this(db, accounts, new CarrierRegistry(client), new CmccQueryPersistence(db, audit));
  }

  @org.springframework.beans.factory.annotation.Autowired
  public CmccService(Db db, CarrierAccountService accounts, CarrierRegistry registry, CmccQueryPersistence persistence) {
    this.db = db; this.accounts = accounts; this.registry = registry; this.persistence = persistence;
  }

  public Object accounts(Actor actor) {
    actor.require("carrier-accounts", "view");
    return Api.ok(db.rows("SELECT c.id,c.name,c.supplier_id,s.name supplier_name,c.carrier_type,c.external_api_category,c.api_enabled,c.auth_method"
        + " FROM carrier_accounts c JOIN suppliers s ON s.id=c.supplier_id WHERE c.carrier_type IN ('移动','中国移动') AND c.account_type='运营商API' AND (c.external_api_category IS NULL OR EXISTS(SELECT 1 FROM external_api_categories d WHERE d.code=c.external_api_category AND d.handler='CMCC' AND d.status=1)) ORDER BY c.id DESC", Map.of()));
  }

  private Map<String, Object> account(long id) {
    return db.one("SELECT * FROM carrier_accounts WHERE id=:id AND carrier_type IN ('移动','中国移动')", Map.of("id", id));
  }

  public Object read(Actor actor, long id) {
    actor.require("carrier-accounts", "view");
    account(id);
    return accounts.read(actor, id);
  }

  @Transactional
  public Object save(Actor actor, Long id, Map<String, Object> body) {
    actor.require("carrier-accounts", id == null ? "create" : "edit");
    Values.only(body, FIELDS);
    if (id != null) account(id);
    return accounts.save(actor, id, body);
  }

  @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
  public Object query(Actor actor, long id, Map<String, Object> body) {
    actor.require("carrier-accounts", "edit");
    Values.only(body, Set.of("iccid", "query", "sync"));
    String iccid = Values.text(body, "iccid", 30, true);
    if (!iccid.matches("[0-9]{18,22}")) throw Api.bad("请输入18至22位数字 ICCID");
    String query = Values.text(body, "query", 10, true);
    if (!Set.of("info", "status", "usage", "both", "details").contains(query)) throw Api.bad("请选择卡号资料、卡状态、流量、两项查询或详细信息");
    Object sync = body.getOrDefault("sync", false);
    if (!(sync instanceof Boolean)) throw Api.bad("sync 必须为布尔值");
    if (Boolean.TRUE.equals(sync)) actor.require("cards", "edit");
    if (Boolean.TRUE.equals(sync) && Set.of("info", "details").contains(query)) actor.require("sim-card-inventories", "edit");
    var row = accounts.resolveCategory(account(id));
    if (!"运营商API".equals(Objects.toString(row.get("account_type"), "运营商API")))
      throw Api.conflict("该账户未接入移动直连接口，请使用已接入的运营商API账户");
    if (!"CMCC".equals(row.get("external_api_handler")))throw Api.conflict("该分类不支持移动直连快捷查询，请使用分类查询入口");
    var client = registry.require("CMCC", CmccClient.class);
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
    if (Set.of("info", "details").contains(query)) {
      try { reading.putAll(client.identity(a, iccid)); }
      catch (Api.Failure e) { failures.put("identity", e.getMessage()); }
      try { reading.putAll(client.basic(a, iccid)); }
      catch (Api.Failure e) { failures.put("basic", e.getMessage()); }
    }
    if (Set.of("status", "both", "details").contains(query)) {
      try { reading.putAll(client.status(a, iccid)); }
      catch (Api.Failure e) { failures.put("status", e.getMessage()); }
    }
    if (Set.of("usage", "both", "details").contains(query)) {
      try { reading.putAll(client.usage(a, iccid)); }
      catch (Api.Failure e) { failures.put("usage", e.getMessage()); }
    }
    result.put("reading", reading);
    result.put("errors", failures);
    result.put("complete", failures.isEmpty());
    result.put("synced", persistence.apply(actor, id, iccid, query, reading, Boolean.TRUE.equals(sync)));
    return Api.ok(result);
  }

  private static String text(Map<String, Object> row, String key) { return Objects.toString(row.get(key), ""); }
}
