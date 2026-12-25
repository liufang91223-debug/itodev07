package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dictionary metadata selects a reviewed handler, never executable code or arbitrary HTTP
 * templates.
 */
@Service
public class ExternalApiCategories {
  private final Db db;
  private final Audit audit;

  public ExternalApiCategories(Db db, Audit audit) {
    this.db = db;
    this.audit = audit;
  }

  static String text(Map<String, Object> row, String field) {
    return Objects.toString(row.get(field), "");
  }

  public static String legacyCode(Map<String, Object> row) {
    String type = Objects.toString(row.get("account_type"), "运营商API");
    if (type.equals("第三方API"))
      return supportedSupplier(text(row, "api_adapter")) ? text(row, "api_adapter") : "";
    if (!type.equals("运营商API")) return "";
    return switch (CarrierContracts.normalizeCarrierType(text(row, "carrier_type"))) {
      case "移动" -> "CMCC";
      case "电信" -> "CMTE";
      default -> "";
    };
  }

  private static boolean supportedSupplier(String code) {
    return KqlExClient.CODE.equals(code) || YiranCmClient.CODE.equals(code) || LegacySupplierClient.ADAPTERS.contains(code);
  }

  public static List<Map<String, Object>> handlers() {
    var result = new ArrayList<Map<String, Object>>();
    result.add(
        Map.of("code", "CMCC", "name", "中国移动直连", "account_type", "运营商API", "carrier_type", "移动"));
    result.add(
        Map.of("code", "CMTE", "name", "中国电信直连", "account_type", "运营商API", "carrier_type", "电信"));
    for (String code : new TreeSet<>(LegacySupplierClient.ADAPTERS))
      result.add(Map.of("code", code, "name", code.equals(YixiClient.CODE)?"上海伊息":code, "account_type", "第三方API", "carrier_type", ""));
    result.add(Map.of("code", YiranCmClient.CODE, "name", YiranCmClient.NAME,
        "account_type", "第三方API", "carrier_type", ""));
    result.add(Map.of("code", KqlExClient.CODE, "name", KqlExClient.NAME, "account_type", "第三方API", "carrier_type", ""));
    return result;
  }

  private static Map<String, Object> handler(String code) {
    return handlers().stream()
        .filter(h -> code.equals(h.get("code")))
        .findFirst()
        .orElseThrow(() -> Api.bad("该协议处理器尚未接入"));
  }

  public List<Map<String, Object>> options() {
    return db.rows(
        "SELECT code,name,handler,account_type,carrier_type,status,description FROM"
            + " external_api_categories ORDER BY sort_order,id",
        Map.of());
  }

  private Map<String, Object> category(String code) {
    return db.one("SELECT * FROM external_api_categories WHERE code=:code", Map.of("code", code));
  }

  private Map<String, Object> validate(Map<String, Object> row, String code, boolean enabled) {
    var category = category(code);
    if (enabled && Values.id(category, "status") != 1) throw Api.conflict("外部分类已停用，请先维护分类配置");
    var definition = handler(text(category, "handler"));
    String type = Objects.toString(row.get("account_type"), "运营商API");
    if (!type.equals(definition.get("account_type"))) throw Api.bad("外部分类与账户类型不匹配");
    if (type.equals("运营商API")
        && !definition
            .get("carrier_type")
            .equals(CarrierContracts.normalizeCarrierType(text(row, "carrier_type"))))
      throw Api.bad("外部分类与运营商种类不匹配");
    return category;
  }

  /**
   * Legacy fields remain readable, but every actual dispatch resolves and validates the dictionary.
   */
  public Map<String, Object> resolve(Map<String, Object> row) {
    String code = text(row, "external_api_category");
    if (code.isBlank()) code = legacyCode(row);
    if (code.isBlank()) throw Api.conflict("请配置已接入的外部API分类");
    var category = validate(row, code, true);
    var result = new LinkedHashMap<String, Object>(row);
    result.put("external_api_category", code);
    result.put("external_api_category_name", category.get("name"));
    result.put("external_api_handler", category.get("handler"));
    if ("第三方API".equals(category.get("account_type")))
      result.put("api_adapter", category.get("handler"));
    return result;
  }

  public void bind(
      Map<String, Object> data, Map<String, Object> current, Map<String, Object> body) {
    var merged = new HashMap<String, Object>(current);
    merged.putAll(data);
    boolean changed =
        List.of("carrier_type", "account_type", "api_adapter").stream()
            .anyMatch(k -> data.containsKey(k) && !Objects.equals(text(current, k), text(data, k)));
    String code =
        body.containsKey("external_api_category")
            ? text(merged, "external_api_category")
            : (changed ? legacyCode(merged) : text(merged, "external_api_category"));
    if (code.isBlank() && !body.containsKey("external_api_category")) code = legacyCode(merged);
    boolean enabled = Objects.toString(merged.get("api_enabled"), "0").equals("1");
    if (code.isBlank()) {
      if (enabled) throw Api.bad("启用接口前请选择外部分类");
      data.put("external_api_category", null);
      return;
    }
    // Serialize account binding with dictionary edits/deletion; dispatch itself holds no lock.
    db.one(
        "SELECT id FROM external_api_categories WHERE code=:code FOR SHARE", Map.of("code", code));
    var category = validate(merged, code, enabled);
    data.put("external_api_category", code);
    if ("第三方API".equals(category.get("account_type")))
      data.put("api_adapter", category.get("handler"));
  }

  public Object list(Actor actor) {
    actor.require("carrier-accounts", "view");
    return Api.ok(
        Map.of(
            "items",
            db.rows(
                "SELECT d.*,(SELECT COUNT(*) FROM carrier_accounts c WHERE"
                    + " c.external_api_category=d.code) account_count FROM external_api_categories"
                    + " d ORDER BY d.sort_order,d.id",
                Map.of()),
            "handlers",
            handlers()));
  }

  @Transactional
  public Object save(Actor actor, Long id, Map<String, Object> body) {
    actor.require("carrier-accounts", id == null ? "create" : "edit");
    Values.only(body, Set.of("code", "name", "handler", "status", "sort_order", "description"));
    var current =
        id == null
            ? Map.<String, Object>of()
            : db.one(
                "SELECT * FROM external_api_categories WHERE id=:id FOR UPDATE", Map.of("id", id));
    var data = new LinkedHashMap<String, Object>();
    for (var field : Map.of("code", 40, "name", 100, "handler", 40, "description", 500).entrySet())
      if (id == null || body.containsKey(field.getKey()))
        data.put(
            field.getKey(),
            Values.text(
                body, field.getKey(), field.getValue(), !field.getKey().equals("description")));
    for (String key : List.of("status", "sort_order"))
      if (body.containsKey(key))
        data.put(key, Values.integer(body.get(key), key, 0, key.equals("status") ? 1 : 99999));
    var merged = new HashMap<String, Object>(current);
    merged.putAll(data);
    String code = text(merged, "code");
    if (!code.matches("[A-Z][A-Z0-9_]{1,39}")) throw Api.bad("分类编码须为2至40位大写字母、数字或下划线，以字母开头");
    var definition = handler(text(merged, "handler"));
    boolean routingChanged =
        !text(current, "code").equals(code)
            || !text(current, "handler").equals(text(merged, "handler"));
    if (id != null
        && routingChanged
        && (Values.id(current, "builtin") == 1
            || db.count(
                    "SELECT COUNT(*) FROM carrier_accounts WHERE external_api_category=:code",
                    Map.of("code", current.get("code")))
                > 0)) throw Api.conflict("内置或已被账户引用的分类不能修改编码或协议处理器");
    if (db.count(
            "SELECT COUNT(*) FROM external_api_categories WHERE code=:code AND id<>:id",
            Map.of("code", code, "id", id == null ? 0 : id))
        > 0) throw Api.conflict("分类编码已存在");
    data.put("account_type", definition.get("account_type"));
    data.put(
        "carrier_type",
        definition.get("carrier_type").toString().isBlank()
            ? null
            : definition.get("carrier_type"));
    long saved;
    if (id == null) saved = db.insert("external_api_categories", data);
    else {
      saved = id;
      var p = new HashMap<String, Object>(data);
      p.put("id", id);
      db.update(
          "UPDATE external_api_categories SET "
              + String.join(",", data.keySet().stream().map(k -> k + "=:" + k).toList())
              + ",updated_at=NOW(6) WHERE id=:id",
          p);
    }
    audit.record(actor, "save_external_api_category", "external_api_categories", saved);
    return Api.ok(Map.of("id", saved));
  }

  @Transactional
  public Object delete(Actor actor, long id) {
    actor.require("carrier-accounts", "delete");
    var row =
        db.one("SELECT * FROM external_api_categories WHERE id=:id FOR UPDATE", Map.of("id", id));
    if (Values.id(row, "builtin") == 1) throw Api.conflict("内置分类不能删除，可将其停用");
    if (db.count(
            "SELECT COUNT(*) FROM carrier_accounts WHERE external_api_category=:code",
            Map.of("code", row.get("code")))
        > 0) throw Api.conflict("分类已被账户引用，不能删除");
    db.update("DELETE FROM external_api_categories WHERE id=:id", Map.of("id", id));
    audit.record(actor, "delete_external_api_category", "external_api_categories", id);
    return Api.ok(null);
  }

  public Object catalog(Actor actor, String code) {
    actor.require("carrier-accounts", "view");
    var row = category(code);
    var h = handler(text(row, "handler"));
    String carrier = text(h, "carrier_type");
    return Api.ok(
        Map.of(
            "category",
            row,
            "authentication",
            switch (text(h, "code")) {
              case "CMCC" ->
                  List.of(
                      "AppID/Password：独立 Token 策略，GET /get/token（专用维护任务）",
                      "AK/SK：独立 HmacSHA256 签名策略");
              case "CMTE" -> List.of("AK/SK：独立电信签名策略");
              case KqlExClient.CODE -> List.of("HTTPS；X-Api-Id、X-Timestamp、X-Nonce、X-Sign（HMAC-SHA256）；凭据由服务端配置");
              case YiranCmClient.CODE -> List.of("HTTPS；AppId、TransId、Timestamp、Ciphertext（MD5）；凭据由服务端配置");
              case YixiClient.CODE -> List.of("API_ID/API_KEY/API_PWD：UTF-8 JSON、循环 XOR、Base64、表单编码；无 Token");
              default -> List.of("供应商账号和密钥：按所选协议独立鉴权和签名");
            },
            "endpoints",
            switch (text(h, "code")) {
              case YixiClient.CODE -> YixiClient.catalog();
              case KqlExClient.CODE -> KqlExClient.catalog();
              case YiranCmClient.CODE -> YiranCmClient.catalog();
              default -> carrier.isBlank() ? List.of() : CarrierEndpointCatalog.all(carrier);
            },
            "operations",
            switch (text(h, "code")) {
              case YixiClient.CODE -> List.of("info", "status", "usage", "both", "details", "package", "daily", "monthly", "packages", "pools", "cards");
              case KqlExClient.CODE -> KqlExClient.MODES;
              case YiranCmClient.CODE -> YiranCmClient.MODES;
              case "SUNMAO" -> List.of("info", "status");
              default -> List.of("info", "status", "usage", "both", "details");
            }));
  }
}
