package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Scheduled worker configuration. CMCC manual queries are provided separately. */
@Service
public class PollingRules {
  private final Db db;
  private final Audit audit;
  private final List<Map<String, Object>> definitions;
  private final Map<String, Map<String, Object>> byKey = new LinkedHashMap<>();
  private static final Set<String> EDITABLE =
      Set.of("rule_key", "rule_value", "unit", "start_time", "status");
  private static final String CLOCK = "(?:[01]\\d|2[0-3]):[0-5]\\d";

  public PollingRules(Db db, Audit audit, ObjectMapper json) throws java.io.IOException {
    this.db = db;
    this.audit = audit;
    try (var stream = new ClassPathResource("polling-rules.json").getInputStream()) {
      definitions = json.readValue(stream, new TypeReference<>() {});
    }
    for (var rule : definitions) byKey.put((String) rule.get("rule_key"), rule);
  }

  public Map<String, Object> accounts(Actor actor) {
    actor.require("api-call-rules", "view");
    return Api.ok(
        db.rows(
            "SELECT id,name,carrier_type,api_enabled,auth_method FROM carrier_accounts ORDER BY id",
            Map.of()));
  }

  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Map<String, Object> read(Actor actor, long accountId) {
    actor.require("api-call-rules", "view");
    return Api.ok(snapshot(accountId));
  }

  private Map<String, Object> snapshot(long accountId) {
    var account =
        db.one(
            "SELECT id,name,carrier_type,api_enabled,auth_method,account_type,api_adapter,external_api_category FROM carrier_accounts WHERE"
                + " id=:id",
            Map.of("id", accountId));
    try { account = new ExternalApiCategories(db,audit).resolve(account); } catch (Api.Failure ignored) { /* Invalid categories remain visible, without execution capability. */ }
    var existing = new HashMap<String, Map<String, Object>>();
    for (var row :
        db.rows(
            "SELECT * FROM api_call_rules WHERE carrier_account_id=:id ORDER BY id",
            Map.of("id", accountId))) {
      if (existing.put((String) row.get("rule_key"), row) != null)
        throw Api.conflict("该账户存在重复规则，请先核对历史配置");
    }
    // Global schedules are shared across accounts. New accounts inherit the latest saved value.
    for (var row :
        db.rows(
            "SELECT r.* FROM api_call_rules r JOIN carrier_accounts c ON c.id=r.carrier_account_id"
                + " WHERE r.rule_key IN"
                + " ('monthly_usage_collect','daily_usage_collect','carrier_frozen_check','postpaid_bill_generate','carrier_pool_sync')"
                + " ORDER BY r.updated_at,r.id",
            Map.of())) {
      var definition = byKey.get(row.get("rule_key"));
      if (definition != null && Boolean.TRUE.equals(definition.get("global_rule")))
        existing.put((String) row.get("rule_key"), row);
    }
    var rules = new ArrayList<Map<String, Object>>();
    for (var definition : definitions) {
      var rule = new LinkedHashMap<>(definition);
      var stored = existing.get(definition.get("rule_key"));
      if (stored != null) {
        for (String field : List.of("rule_value", "unit", "start_time", "status"))
          if (stored.get(field) != null) rule.put(field, stored.get(field));
        if (Set.of("每月1号", "每天").contains(String.valueOf(rule.get("unit")))) {
          rule.put("unit", "每天".equals(rule.get("unit")) ? "天" : "月");
          if (String.valueOf(rule.get("start_time")).isBlank())
            rule.put("start_time", definition.get("start_time"));
        }
      }
      if (String.valueOf(rule.get("start_time")).isBlank()) {
        if ("天".equals(rule.get("unit"))) rule.put("start_time", "00:00");
        if ("月".equals(rule.get("unit"))) rule.put("start_time", "1-00:00");
      }
      boolean global = Boolean.TRUE.equals(rule.get("global_rule"));
      long status = Values.integer(rule.get("status"), "status", 0, 1);
      if ("token_refresh_interval".equals(rule.get("rule_key"))) {
        status = tokenRequired(account) ? 1 : 0;
        rule.put("status", status);
      }
      rule.put(
          "account_allows_execution",
          !Boolean.TRUE.equals(rule.get("deprecated"))
              && status == 1
              && (global || apiEnabled(account)));
      rule.put("execution_ready", CarrierScheduler.supports(account,Objects.toString(rule.get("rule_key"),"")) || Set.of("rate_limit","batch_query_concurrency").contains(rule.get("rule_key")));
      rules.add(rule);
    }
    var data = new LinkedHashMap<String, Object>();
    data.put("account", account);
    data.put("rules", rules);
    data.put("execution_ready", true);
    data.put("execution_notice", "已接通持久化后台任务；仅已保存且启用的受支持查询规则自动执行。可在运营商账户的“接口调试与任务”中查看进度。自动停复机、账单生成未接入，不会执行。");
    return data;
  }

  @Transactional
  public Map<String, Object> save(Actor actor, long accountId, Map<String, Object> body) {
    actor.require("api-call-rules", "edit");
    Values.only(body, Set.of("rules"));
    if (!(body.get("rules") instanceof List<?> inputs)
        || inputs.isEmpty()
        || inputs.size() > definitions.size()) throw Api.bad("请提交需要修改的规则");
    // Lock all accounts in a stable order: global schedules must be updated atomically.
    var accounts =
        db.rows(
            "SELECT id,api_enabled,auth_method FROM carrier_accounts ORDER BY id FOR UPDATE",
            Map.of());
    var account =
        accounts.stream()
            .filter(r -> Values.id(r, "id") == accountId)
            .findFirst()
            .orElseThrow(Api::missing);
    var changes = new LinkedHashMap<String, Map<String, Object>>();
    for (Object input : inputs) {
      if (!(input instanceof Map<?, ?> raw)) throw Api.bad("规则格式不正确");
      var rule = new LinkedHashMap<String, Object>();
      for (var entry : raw.entrySet()) {
        if (!(entry.getKey() instanceof String key)) throw Api.bad("规则字段不正确");
        rule.put(key, entry.getValue());
      }
      Values.only(rule, EDITABLE);
      String key = Values.text(rule, "rule_key", 64, true);
      var definition = byKey.get(key);
      if (definition == null || Boolean.TRUE.equals(definition.get("deprecated")))
        throw Api.bad("未知或已废弃的规则");
      if (changes.containsKey(key)) throw Api.bad("规则不能重复提交");
      validate(rule, definition);
      if ("token_refresh_interval".equals(key)) rule.put("status", tokenRequired(account) ? 1 : 0);
      changes.put(key, rule);
    }
    // Validate every input before writing; unknown historical rules are left untouched.
    for (var rule : changes.values()) {
      var definition = byKey.get(rule.get("rule_key"));
      if (Boolean.TRUE.equals(definition.get("global_rule"))) {
        for (var target : accounts) upsert(Values.id(target, "id"), rule, definition);
      } else upsert(accountId, rule, definition);
    }
    audit.record(actor, "save_polling_rules", "carrier_accounts", accountId);
    return Api.ok(snapshot(accountId));
  }

  private void validate(Map<String, Object> rule, Map<String, Object> definition) {
    String value = Values.text(rule, "rule_value", 16, true);
    long number = Values.integer(value, "规则值", 0, 1000000);
    String unit = Values.text(rule, "unit", 32, true);
    if (!((List<?>) definition.get("units")).contains(unit)) throw Api.bad("该规则不支持所选单位");
    if (Boolean.TRUE.equals(definition.get("global_rule"))
        || "reserved_6".equals(rule.get("rule_key"))) {
      if (number != 1) throw Api.bad("定时或事件规则的规则值应为1，请通过状态开关控制启停");
    }
    long status = Values.integer(rule.get("status"), "status", 0, 1);
    String time = Values.text(rule, "start_time", 16, false);
    time = time == null ? "" : time;
    boolean pool = "carrier_pool_sync".equals(rule.get("rule_key"));
    boolean needsTime = number != 0 && (pool || Set.of("天", "月", "周").contains(unit));
    String pattern =
        pool ? "[0-5][0-9]" : switch (unit) {
          case "天" -> CLOCK;
          case "月" -> "(?:0?[1-9]|[12]\\d|3[01])-" + CLOCK;
          case "周" -> "[1-7]-" + CLOCK;
          default -> "";
        };
    if ((!time.isBlank() && !time.matches(pattern)) || needsTime && time.isBlank())
      throw Api.bad("开始时间格式不正确：流量池为分钟00至59，天为HH:mm，月为日-HH:mm，周为星期-HH:mm");
    rule.put("rule_value", String.valueOf(number));
    rule.put("unit", unit);
    rule.put("start_time", time);
    rule.put("status", status);
  }

  private void upsert(long accountId, Map<String, Object> rule, Map<String, Object> definition) {
    if(CarrierScheduler.MODES.containsKey(rule.get("rule_key")))db.update("UPDATE carrier_schedule_runs SET next_run_at=:next,last_error=NULL WHERE account_id=:account AND rule_key=:key",Map.of("account",accountId,"key",rule.get("rule_key"),"next",CarrierScheduler.next(rule,java.time.LocalDateTime.now(CmccClient.ZONE))));
    var args = new LinkedHashMap<>(rule);
    args.put("carrier_account_id", accountId);
    var rows =
        db.rows(
            "SELECT id FROM api_call_rules WHERE carrier_account_id=:carrier_account_id AND"
                + " rule_key=:rule_key",
            args);
    if (rows.size() > 1) throw Api.conflict("存在重复历史规则，已取消本次保存");
    if (rows.isEmpty()) {
      for (String field : List.of("rule_name", "description", "sort_order"))
        args.put(field, definition.get(field));
      db.insert("api_call_rules", args);
    } else {
      args.put("id", rows.getFirst().get("id"));
      db.update(
          "UPDATE api_call_rules SET"
              + " rule_value=:rule_value,unit=:unit,start_time=:start_time,status=:status,updated_at=NOW(6)"
              + " WHERE id=:id",
          args);
    }
  }

  private static boolean apiEnabled(Map<String, Object> account) {
    return account.get("api_enabled") instanceof Number n && n.intValue() == 1;
  }

  private static boolean tokenRequired(Map<String, Object> account) {
    return apiEnabled(account)
        && (account.get("auth_method") == null
            || "appid_password".equals(account.get("auth_method")));
  }
}
