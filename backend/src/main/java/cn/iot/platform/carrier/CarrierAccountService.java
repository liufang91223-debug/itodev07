package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CarrierAccountService {
  private static final Map<String, Integer> TEXT_FIELDS =
      Map.ofEntries(
          Map.entry("name", 200),
          Map.entry("carrier_type", 20),
          Map.entry("province_city", 100),
          Map.entry("contact_person", 100),
          Map.entry("contact_phone", 20),
          Map.entry("contact_email", 200),
          Map.entry("platform_url", 500),
          Map.entry("platform_account", 200),
          Map.entry("account_type", 20),
          Map.entry("auth_method", 20),
          Map.entry("api_app_code", 200),
          Map.entry("cust_nbr", 50),
          Map.entry("api_adapter", 40),
          Map.entry("external_api_category", 40),
          Map.entry("api_server_domain", 500),
          Map.entry("remarks", 100000));
  private static final Map<String, Integer> SECRETS =
      Map.of(
          "platform_password",
          500,
          "api_password",
          500,
          "api_access_key",
          200,
          "api_secret_key",
          500);
  private static final Set<String> FIELDS = new HashSet<>(TEXT_FIELDS.keySet());

  static {
    FIELDS.addAll(SECRETS.keySet());
    FIELDS.addAll(
        Set.of(
            "supplier_id",
            "api_enabled",
            "status",
            "billing_cycle_day",
            "cancel_card_day",
            "suspend_duration_normal",
            "suspend_duration_nb"));
  }

  private final Db db;
  private final Audit audit;
  private final CmccClient client;
  private final ExternalApiCategories categories;
  private SupplierEndpointPolicy endpointPolicy = new SupplierEndpointPolicy(SupplierEndpointPolicy.DEFAULT_ORIGINS);
  @org.springframework.beans.factory.annotation.Autowired
  public void endpointPolicy(SupplierEndpointPolicy policy) { this.endpointPolicy = policy; }

  public CarrierAccountService(Db db, Audit audit, CmccClient client) {
    this(db, audit, client, new ExternalApiCategories(db, audit));
  }

  @org.springframework.beans.factory.annotation.Autowired
  public CarrierAccountService(
      Db db, Audit audit, CmccClient client, ExternalApiCategories categories) {
    this.db = db;
    this.audit = audit;
    this.client = client;
    this.categories = categories;
  }

  public Object formOptions(Actor actor) {
    if (!actor.allowed("carrier-accounts", "create") && !actor.allowed("carrier-accounts", "edit"))
      throw Api.denied();
    return Api.ok(
        Map.of(
            "external_categories",
            categories.options(),
            "suppliers",
            db.rows("SELECT id,name,code,status FROM suppliers ORDER BY name,id", Map.of())));
  }

  public Object read(Actor actor, long id) {
    actor.require("carrier-accounts", "view");
    var row = db.one("SELECT * FROM carrier_accounts WHERE id=:id", Map.of("id", id));
    var safe = new LinkedHashMap<String, Object>();
    safe.put("id", id);
    safe.put("active_query_job_count", activeQueryJobCount(id));
    for (String key : FIELDS) if (!SECRETS.containsKey(key)) safe.put(key, row.get(key));
    for (String key : SECRETS.keySet())
      safe.put(key + "_configured", !Objects.toString(row.get(key), "").isBlank());
    return Api.ok(safe);
  }

  @Transactional
  public Object save(Actor actor, Long id, Map<String, Object> body) {
    actor.require("carrier-accounts", id == null ? "create" : "edit");
    Values.only(body, FIELDS);
    Map<String, Object> current =
        id == null
            ? Map.of()
            : db.one("SELECT * FROM carrier_accounts WHERE id=:id FOR UPDATE", Map.of("id", id));
    var data = new LinkedHashMap<String, Object>();
    if (id == null) {
      data.putAll(
          Map.of(
              "carrier_type",
              "移动",
              "auth_method",
              "appid_password",
              "account_type",
              "运营商API",
              "api_enabled",
              0,
              "status",
              1));
    }
    for (var field : TEXT_FIELDS.entrySet())
      if (body.containsKey(field.getKey()) || id == null && field.getKey().equals("name"))
        data.put(
            field.getKey(),
            Values.text(
                body,
                field.getKey(),
                field.getValue(),
                Set.of("name", "carrier_type", "auth_method", "account_type")
                    .contains(field.getKey())));
    if (id == null || body.containsKey("supplier_id")) {
      long supplier = Values.integer(body.get("supplier_id"), "供应商", 1, Long.MAX_VALUE);
      db.one("SELECT id FROM suppliers WHERE id=:id FOR SHARE", Map.of("id", supplier));
      data.put("supplier_id", supplier);
    }
    for (String field : List.of("api_enabled", "status"))
      if (body.containsKey(field)) data.put(field, Values.integer(body.get(field), field, 0, 1));
    for (String field :
        List.of(
            "billing_cycle_day",
            "cancel_card_day",
            "suspend_duration_normal",
            "suspend_duration_nb"))
      if (body.containsKey(field))
        data.put(
            field,
            Values.integer(
                body.get(field),
                field,
                field.endsWith("_day") ? 1 : 0,
                field.endsWith("_day") ? 31 : 1200));
    for (var secret : SECRETS.entrySet()) {
      if (!body.containsKey(secret.getKey())) continue;
      Object raw = body.get(secret.getKey());
      if (!(raw instanceof String value) || value.length() > secret.getValue())
        throw Api.bad("凭据格式或长度不正确");
      if (!value.isBlank()) data.put(secret.getKey(), value);
    }
    var merged = new HashMap<String, Object>(current);
    merged.putAll(data);
    String carrier = Objects.toString(merged.getOrDefault("carrier_type", "移动"));
    carrier = CarrierContracts.normalizeCarrierType(carrier);
    if (!Set.of("移动", "联通", "电信", "广电", "第三方").contains(carrier)) throw Api.bad("请选择有效的运营商种类");
    if (data.containsKey("carrier_type")) data.put("carrier_type", carrier);
    if (id == null && carrier.equals("电信") && !body.containsKey("auth_method")) {
      data.put("auth_method", "ak_sk");
      merged.put("auth_method", "ak_sk");
    }
    String method = Objects.toString(merged.get("auth_method"), "appid_password");
    if (!Set.of("appid_password", "ak_sk").contains(method))
      throw Api.bad("仅支持 AppID/Password 或 AK/SK 鉴权");
    if (carrier.equals("电信")
        && !"第三方API".equals(merged.get("account_type"))
        && !method.equals("ak_sk")) throw Api.bad("电信账户仅支持 AK/SK 鉴权");
    String type = Objects.toString(merged.getOrDefault("account_type", "运营商API"));
    if (!Set.of("运营商API", "第三方API", "无API").contains(type)) throw Api.bad("账户类型不正确");
    categories.bind(data, current, body);
    merged.putAll(data);
    // The account FOR UPDATE lock also serializes task enqueue, closing the edit/submit race.
    if (id != null
        && !effectiveCategory(current).equals(effectiveCategory(merged))
        && activeQueryJobCount(id) > 0) throw Api.conflict("账户存在排队、执行或等待重试中的查询任务，任务全部结束后才能修改外部分类");
    if (((Number) merged.get("api_enabled")).intValue() == 1) {
      if (type.equals("无API")) throw Api.bad("无API账户不能启用接口调用");
      boolean serverCredentials = type.equals("第三方API") && Set.of(YiranCmClient.CODE, KqlExClient.CODE).contains(Objects.toString(merged.get("api_adapter"), ""));
      if (type.equals("第三方API") && !serverCredentials) {
        String adapter = Objects.toString(merged.get("api_adapter"), "");
        if (!LegacySupplierClient.ADAPTERS.contains(adapter))
          throw Api.bad("请选择已接入的第三方协议；SY666旧代码没有可迁移的查询实现");
        endpointPolicy.check(LegacySupplierClient.base(merged));
        if (!method.equals("ak_sk")) throw Api.bad("第三方协议使用 Access Key / Secret Key 字段配置账号和密钥");
        if (adapter.equals("HUAWEI_CT")
            && Objects.toString(merged.get("api_password"), "").length() != 9)
          throw Api.bad("华为 API Credential 必须为9位");
        if (Set.of("HUAWEI_CT", "JASPER", YixiClient.CODE).contains(adapter)
            && Objects.toString(merged.get("api_password"), "").isBlank())
          throw Api.bad("请填写 API Credential / License Key / API_PWD");
      }
      if (!serverCredentials) for (String field :
          method.equals("ak_sk")
              ? List.of("api_access_key", "api_secret_key")
              : List.of("api_app_code", "api_password"))
        if (Objects.toString(merged.get(field), "").isBlank()) throw Api.bad("启用接口前请填写完整鉴权信息");
    }
    long saved;
    if (id == null) {
      saved = db.insert("carrier_accounts", data);
      db.update(
          "INSERT INTO"
              + " api_call_rules(carrier_account_id,rule_key,rule_name,rule_value,unit,start_time,status,description,sort_order)"
              + " SELECT"
              + " :id,r.rule_key,r.rule_name,r.rule_value,r.unit,r.start_time,r.status,r.description,r.sort_order"
              + " FROM api_call_rules r WHERE r.rule_key IN"
              + " ('monthly_usage_collect','daily_usage_collect','carrier_frozen_check','postpaid_bill_generate')"
              + " AND NOT EXISTS(SELECT 1 FROM api_call_rules newer WHERE newer.rule_key=r.rule_key"
              + " AND (newer.updated_at>r.updated_at OR newer.updated_at=r.updated_at AND"
              + " newer.id>r.id))",
          Map.of("id", saved));
    } else {
      saved = id;
      if (!data.isEmpty()) {
        var args = new HashMap<String, Object>(data);
        args.put("id", id);
        db.update(
            "UPDATE carrier_accounts SET "
                + String.join(",", data.keySet().stream().map(k -> k + "=:" + k).toList())
                + ",updated_at=NOW(6) WHERE id=:id",
            args);
      }
      boolean changed =
          List.of(
                  "carrier_type",
                  "auth_method",
                  "api_app_code",
                  "api_password",
                  "api_access_key",
                  "api_secret_key",
                  "supplier_id",
                  "api_adapter",
                  "external_api_category",
                  "api_server_domain",
                  "account_type")
              .stream()
              .anyMatch(
                  k ->
                      data.containsKey(k)
                          && !Objects.equals(
                              k.equals("external_api_category")
                                  ? effectiveCategory(current)
                                  : Objects.toString(current.get(k), ""),
                              Objects.toString(data.get(k), "")));
      if (changed) {
        db.update("DELETE FROM one_link_tokens WHERE carrier_account_id=:id", Map.of("id", id));
        db.update("DELETE FROM supplier_api_tokens WHERE account_id=:id", Map.of("id", id));
      }
      client.invalidate(id);
    }
    audit.record(
        actor,
        id == null ? "create_carrier_account" : "update_carrier_account",
        "carrier_accounts",
        saved);
    return Api.ok(Map.of("id", saved));
  }

  private long activeQueryJobCount(long id) {
    // Retrying/cancelling items keep their parent job queued/running until fully finished.
    return db.count(
        "SELECT COUNT(*) FROM carrier_query_jobs WHERE account_id=:id AND state IN"
            + " ('queued','running')",
        Map.of("id", id));
  }

  private static String effectiveCategory(Map<String, Object> row) {
    String code = Objects.toString(row.get("external_api_category"), "");
    return code.isBlank() ? ExternalApiCategories.legacyCode(row) : code;
  }

  Map<String, Object> resolveCategory(Map<String, Object> row) {
    return categories.resolve(row);
  }
}
