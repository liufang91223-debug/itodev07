package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * Admin fields follow legacy sim_card_list._serialize_sim_card; customer and carrier stay distinct.
 */
@Service
public class AdminCardList {
  public record Column(String key, String title, String group, String type, String source) {}

  public static final List<Column> COLUMNS =
      List.of(
          col("iccid", "ICCID", "g1", "text", "cards.iccid"),
          col("msisdn", "手机号码", "g1", "text", "cards.msisdn"),
          col("imsi", "IMSI", "g1", "text", "cards.imsi"),
          col(
              "operator",
              "运营商",
              "g1",
              "text",
              "operator_configs.name → carrier_accounts.carrier_type"),
          col("pretty_number", "靓号", "g2", "text", "cards.pretty_number"),
          col(
              "g2_package",
              "运营商产品",
              "g2",
              "text",
              "库存关联 carrier_products.name → cards.package_name"),
          col("g2_status", "运营商SIM卡状态", "g2", "text", "运营商卡状态优先，缺失时使用卡片状态"),
          col(
              "g2_status_changed_at",
              "运营商状态变更时间",
              "g2",
              "datetime",
              "cards.carrier_status_changed_at"),
          col(
              "open_card_date",
              "运营商开卡时间",
              "g2",
              "date",
              "cards.open_date → inventory_batches.open_card_date"),
          col("g2_activate", "运营商激活时间", "g2", "datetime", "cards.activate_time"),
          col("g2_frozen", "管理停机", "g2", "text", "cards.carrier_frozen_status：1 是 / 0 否 / 空 未核查"),
          col("test_period", "测试期", "g2", "months", "sim_card_inventories.test_months（月）"),
          col("silence_period", "沉默期", "g2", "months", "sim_card_inventories.silence_period（月）"),
          col("g2_apn", "APN 信息", "g2", "text", "cards.apn_info"),
          col("g2_group", "归属群组", "g2", "text", "cards.group_name"),
          col("group_unit_name", "管理单位", "g2", "text", "group_unit_mappings.unit_name（按群组名称关联）"),
          col("pcc_code", "PCCcode", "g2", "text", "cards.pcc_code"),
          col("supplier", "供应商", "g2", "text", "库存关联 suppliers.name"),
          col("g2_comm_status", "网络状态", "g2", "text", "cards.communication_status"),
          col(
              "g2_disconnect_state",
              "关停处置",
              "g2",
              "text",
              "cards.disconnect_manual_state / disconnect_fail_count"),
          col(
              "g2_reconnect_state",
              "复通处置",
              "g2",
              "text",
              "cards.reconnect_manual_state / reconnect_fail_count"),
          col("g2_flow", "已用数据", "g2", "traffic", "cards.flow_used（MB）"),
          col("customer_name", "客户名称", "g3", "text", "cards.agent_id → agents.name"),
          col(
              "current_holder_name",
              "当前持有单位",
              "g3",
              "text",
              "cards.current_holder_agent_id → agents.name；空则归属客户"),
          col(
              "g3_package",
              "业务套餐",
              "g3",
              "text",
              "agent_sim_cards.base_product_id → base_products.name；兼容 cards.base_product_id /"
                  + " package_name"),
          col("g3_status", "客户SIM卡状态", "g3", "text", "与运营商SIM卡状态使用同一取值"),
          col(
              "g3_open",
              "客户开通时间",
              "g3",
              "datetime",
              "cards.customer_open_card_date → 分配订单配置 customer_open_card_date / silence_deadline →"
                  + " agent_sim_cards.allocated_at"),
          col("g3_activate", "客户卡激活时间", "g3", "datetime", "cards.customer_activate_time"),
          col("g3_test", "客户测试期", "g3", "months", "分配订单项目配置 test_period（月）"),
          col("g3_silence", "客户沉默期", "g3", "months", "分配订单项目配置 silence_months（月）"),
          col("g3_online", "客户联网状态", "g3", "text", "agent_sim_cards.network_status"),
          col(
              "g3_sharing",
              "共享类型",
              "g3",
              "text",
              "cards.sharing_type → base_products.sharing_type"),
          col(
              "g3_pool",
              "客户流量池",
              "g3",
              "text",
              "cards.agent_pool_id → agent_traffic_pools.pool_name"),
          col(
              "g3_pkg_cap",
              "套餐流量",
              "g3",
              "text",
              "客户 base_products.package_capacity + capacity_unit"),
          col(
              "g3_flow",
              "本月已用流量",
              "g3",
              "traffic",
              "cards.customer_flow_used → cards.flow_used（MB，保留真实零值）"),
          col("g3_expire", "客户周期结束时间", "g3", "datetime", "cards.expire_time"),
          col("g3_remaining", "剩余周期", "g3", "text", "expire_time 自然月差；月初零点归属上月"),
          col("card_separate", "机卡分离状态", "g3", "text", "原项目未采集，保留空值"),
          col("power_status", "开关机状态", "g3", "text", "原项目未采集，保留空值"));

  private static Column col(String key, String title, String group, String type, String source) {
    return new Column(key, title, group, type, source);
  }

  public static final Map<String, String> STATUSES =
      Map.ofEntries(
          Map.entry("inventory", "库存"),
          Map.entry("pending", "待激活"),
          Map.entry("active", "已激活"),
          Map.entry("paused", "停机"),
          Map.entry("expired", "已过期"),
          Map.entry("cancelled", "已销户"),
          Map.entry("testable", "可测试"),
          Map.entry("pre_cancelled", "预销户"),
          Map.entry("suspend_keep", "停机保号"));
  private static final String SIM_STATUS_SOURCE =
      "COALESCE(NULLIF(TRIM(c.carrier_card_status),''),NULLIF(TRIM(c.status),''))";
  private static final String MISSING_CARRIER_STATUS =
      "NULLIF(TRIM(c.carrier_card_status),'') IS NULL"
          + " AND NULLIF(TRIM(c.msisdn),'') IS NOT NULL"
          + " AND COALESCE(c.status,'') NOT IN ('cancelled','已销户','已销卡')"
          + " AND EXISTS (SELECT 1 FROM sim_card_inventories stock"
          + " WHERE stock.card_id=c.id AND stock.carrier_account_id IS NOT NULL)";
  static final String SIM_STATUS =
      "CASE LOWER(" + SIM_STATUS_SOURCE + ") "
          + String.join(
              " ",
              STATUSES.entrySet().stream()
                  .map(e -> "WHEN '" + e.getKey() + "' THEN '" + e.getValue() + "'")
                  .toList())
          + " ELSE " + SIM_STATUS_SOURCE + " END";
  static final String FROM =
      "FROM cards c LEFT JOIN agents a ON a.id=c.agent_id LEFT JOIN agents h ON"
          + " h.id=COALESCE(c.current_holder_agent_id,c.agent_id) LEFT JOIN operator_configs op ON"
          + " op.id=c.operator_id LEFT JOIN sim_card_inventories i ON i.card_id=c.id LEFT JOIN"
          + " inventory_batches b ON b.id=i.batch_id LEFT JOIN carrier_accounts ca ON"
          + " ca.id=i.carrier_account_id LEFT JOIN carrier_products cp ON"
          + " cp.id=i.carrier_product_id LEFT JOIN suppliers s ON s.id=i.supplier_id LEFT JOIN"
          + " agent_sim_cards sc ON sc.iccid=c.iccid LEFT JOIN base_products bp ON"
          + " bp.id=COALESCE(sc.base_product_id,c.base_product_id) LEFT JOIN agent_traffic_pools"
          + " pool ON pool.id=c.agent_pool_id LEFT JOIN group_unit_mappings gu ON"
          + " gu.group_name=c.group_name" + CardUsageSql.PURCHASE_JOIN + " WHERE c.deleted_at IS NULL";
  static final String SELECT =
      "c.id,c.iccid,c.msisdn,c.imsi,c.status,c.agent_id,c.current_holder_agent_id,COALESCE(op.name,ca.carrier_type)"
          + " operator,c.pretty_number,COALESCE(cp.name,c.package_name) g2_package,"
          + SIM_STATUS
          + " g2_status,c.carrier_status_changed_at"
          + " g2_status_changed_at,COALESCE(c.open_date,b.open_card_date)"
          + " open_card_date,c.activate_time"
          + " g2_activate,c.carrier_frozen_status,c.carrier_frozen_at,c.carrier_frozen_reason,c.carrier_frozen_checked_at,i.test_months"
          + " test_period,i.silence_period,c.apn_info g2_apn,c.group_name g2_group,gu.unit_name"
          + " group_unit_name,c.pcc_code,s.name supplier,c.communication_status"
          + " g2_comm_status,c.disconnect_manual_state,c.disconnect_fail_count,c.disconnect_fail_code,c.disconnect_fail_msg,c.reconnect_manual_state,c.reconnect_fail_count,c.reconnect_fail_code,c.reconnect_fail_msg,"
          + "c.disconnect_fail_last_at,c.disconnect_manual_at,c.disconnect_manual_by,"
          + "c.reconnect_fail_last_at,c.reconnect_manual_at,c.reconnect_manual_by,c.flow_used"
          + " g2_flow,a.name customer_name,h.name"
          + " current_holder_name,COALESCE(bp.name,c.package_name) g3_package,"
          + SIM_STATUS
          + " g3_status,c.customer_open_card_date g3_open,bp.billing_mode customer_billing_mode,sc.allocated_at,c.customer_activate_time"
          + " g3_activate,sc.network_status"
          + " g3_online,COALESCE(NULLIF(c.sharing_type,''),bp.sharing_type)"
          + " g3_sharing,pool.pool_name g3_pool,bp.package_capacity"
          + " customer_package_capacity,bp.capacity_unit"
          + " customer_capacity_unit,COALESCE(c.customer_flow_used,c.flow_used)"
          + " g3_flow," + CardUsageSql.total("bp") + " monthly_capacity_mb,c.expire_time g3_expire,i.carrier_account_id,ca.name"
          + " carrier_account_name,ca.api_enabled,ca.status"
          + " account_status,ca.carrier_type,ca.account_type,ca.api_adapter,b.batch_no,i.inbound_time";
  private final Db db;
  private final ObjectMapper json;

  public AdminCardList(Db db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  public Object list(Actor actor, int page, int size, Map<String, String> filters) {
    actor.require("cards", "view");
    var args = new HashMap<String, Object>();
    String from = filtered(filters, args);
    var response = db.paginate(from, SELECT, "c.id DESC", args, page, size);
    enrich((List<Map<String, Object>>) response.get("items"));
    return response;
  }

  public Map<String, Object> detail(Actor actor, long id) {
    actor.require("cards", "view");
    var row = db.one("SELECT " + SELECT + " " + FROM + " AND c.id=:id", Map.of("id", id, "topupMonth", currentMonth()));
    enrich(List.of(row));
    return row;
  }

  /** Read existing ledger states only. This reminder never initiates a carrier command. */
  public Map<String, Object> manualSummary(Actor actor) {
    actor.require("cards", "view");
    var result = new LinkedHashMap<String, Object>();
    var reminders = new ArrayList<Map<String, Object>>();
    for (String type : List.of("disconnect", "reconnect")) {
      var counts = new HashMap<String, Map<String, Object>>();
      for (var row : db.rows("SELECT " + type + "_manual_state state,COUNT(*) count,"
          + "COUNT(DISTINCT agent_id) agent_count,MAX(COALESCE(" + type + "_fail_last_at,"
          + type + "_manual_at)) latest_at FROM cards WHERE deleted_at IS NULL AND "
          + type + "_manual_state IN ('pending','confirmed','rejected') GROUP BY " + type + "_manual_state", Map.of()))
        counts.put(row.get("state").toString(), row);
      for (String state : List.of("pending", "confirmed", "rejected"))
        result.put((type.equals("disconnect") ? "" : "reconnect_") + state,
            counts.containsKey(state) ? counts.get(state).get("count") : 0L);
      var pending = counts.get("pending");
      result.put(type.equals("disconnect") ? "latest_at" : "reconnect_latest_at",
          pending == null ? null : pending.get("latest_at"));
      if (pending == null) continue;
      var reminder = new LinkedHashMap<String, Object>();
      reminder.put("key", type + "_manual_pending");
      reminder.put("level", type.equals("disconnect") ? "warning" : "error");
      reminder.put("title", pending.get("count") + (type.equals("disconnect") ? " 张卡关停待人工确认" : " 张卡复通待人工处理"));
      reminder.put("desc", "请核对卡片的运营商状态、失败原因及实际处理结果，再进行人工登记。");
      reminder.put("count", pending.get("count"));
      reminder.put("agent_count", pending.get("agent_count"));
      reminder.put("latest_at", pending.get("latest_at"));
      reminder.put("target_route", "/admin/cards?" + type + "_state=pending");
      reminders.add(reminder);
    }
    long matured = db.count("SELECT COUNT(*) FROM cards c WHERE c.deleted_at IS NULL"
        + " AND c.status IN ('pre_cancelled','预销户')"
        + " AND COALESCE(c.status_changed_at,c.expire_time) <= DATE_SUB(NOW(), INTERVAL 3 MONTH)", Map.of());
    result.put("pre_cancelled_matured", matured);
    if (matured > 0) {
      var reminder = new LinkedHashMap<String, Object>();
      reminder.put("key", "pre_cancelled_matured");
      reminder.put("title", matured + " 张卡预销户已满三个月");
      reminder.put("desc", "请核对卡片并决定是否销户；此提醒不会自动变更状态。");
      reminder.put("count", matured);
      reminder.put("target_route", "/admin/cards?pre_cancelled_matured=1");
      reminders.add(reminder);
    }
    long missing = db.count(
        "SELECT COUNT(*) FROM cards c WHERE c.deleted_at IS NULL AND " + MISSING_CARRIER_STATUS,
        Map.of());
    result.put("carrier_status_missing", missing);
    if (missing > 0) {
      reminders.add(Map.of(
          "key", "carrier_status_missing",
          "level", "warning",
          "title", missing + " 张卡缺少运营商状态",
          "desc", "这些卡已有号码和运营商账户，尚未保存运营商返回的卡状态。",
          "count", missing,
          "target_route", "/admin/cards?carrier_status_missing=1"));
    }
    result.put("reminders", reminders);
    return result;
  }

  public List<Map<String, Object>> matching(Actor actor, Map<String, String> filters, int limit) {
    actor.require("cards", "view");
    var args = new HashMap<String, Object>();
    String from = filtered(filters, args);
    if (limit > 0 && db.count("SELECT COUNT(*) " + from, args) > limit)
      throw Api.bad("当前范围超过" + limit + "张，请增加筛选条件后重试");
    return db.rows("SELECT " + SELECT + " " + from + " ORDER BY c.id DESC", args);
  }

  static String filtered(Map<String, String> f, Map<String, Object> args) {
    args.put("topupMonth", currentMonth());
    StringBuilder sql = new StringBuilder(FROM);
    String keyword = value(f, "keyword");
    if (!keyword.isEmpty()) {
      if (keyword.length() > 100) throw Api.bad("搜索最多100位");
      if (keyword.matches("[0-9A-Za-z\\s]+")) {
        int n = 0;
        for (String part : keyword.split("\\s+")) {
          if (part.length() < 3) throw Api.bad("卡号搜索每个号码至少输入3位");
          String key = "q" + n++;
          sql.append(
              " AND (c.iccid LIKE :"
                  + key
                  + " OR c.msisdn LIKE :"
                  + key
                  + " OR c.imsi LIKE :"
                  + key
                  + ")");
          args.put(key, part + "%");
        }
      } else like(sql, args, "a.name", "keyword", keyword);
    }
    for (String key : List.of("iccid", "msisdn", "imsi")) like(sql, args, "c." + key, key, value(f, key));
    like(sql, args, "c.pretty_number", "pretty_number", value(f, "pretty_number"));
    like(sql, args, "a.name", "customer_name", value(f, "customer_name"));
    like(sql, args, "b.batch_no", "batch_no", value(f, "batch_no"));
    for (var e : Map.of("supplier_id", "i.supplier_id", "agent_id", "c.agent_id").entrySet())
      if (!value(f, e.getKey()).isEmpty()) {
        args.put(e.getKey(), Values.integer(f.get(e.getKey()), e.getKey(), 1, Long.MAX_VALUE));
        sql.append(" AND " + e.getValue() + "=:" + e.getKey());
      }
    String status = value(f, "status");
    equal(sql, args, SIM_STATUS, "status", STATUSES.getOrDefault(status, status));
    String carrierStatus = value(f, "carrier_status");
    equal(sql, args, SIM_STATUS, "carrier_status", STATUSES.getOrDefault(carrierStatus, carrierStatus));
    for (String key : List.of("disconnect_state", "reconnect_state")) {
      String v = value(f, key);
      if (!v.isEmpty() && !Set.of("pending", "confirmed", "rejected").contains(v))
        throw Api.bad("处置状态不正确");
      equal(sql, args, "c." + key.replace("_state", "_manual_state"), key, v);
    }
    String matured = value(f, "pre_cancelled_matured");
    if (!matured.isEmpty()) {
      if (!matured.equals("1")) throw Api.bad("预销户满期筛选不正确");
      sql.append(" AND c.status IN ('pre_cancelled','预销户') AND COALESCE(c.status_changed_at,c.expire_time) <= DATE_SUB(NOW(), INTERVAL 3 MONTH)");
    }
    String missing = value(f, "carrier_status_missing");
    if (!missing.isEmpty()) {
      if (!missing.equals("1")) throw Api.bad("运营商状态缺失筛选不正确");
      sql.append(" AND ").append(MISSING_CARRIER_STATUS);
    }
    String frozen = value(f, "frozen_status");
    if (!frozen.isEmpty()) {
      if (frozen.equals("none")) sql.append(" AND NULLIF(c.carrier_frozen_status,'') IS NULL");
      else if (Set.of("1", "0").contains(frozen))
        equal(sql, args, "c.carrier_frozen_status", "frozen_status", frozen);
      else throw Api.bad("管理停机状态不正确");
    }
    for (var e :
        Map.of(
                "inbound_time",
                "i.inbound_time",
                "activate_time",
                "c.activate_time",
                "customer_activate",
                "c.customer_activate_time")
            .entrySet()) {
      LocalDate start = bound(f, e.getKey() + "_from"), end = bound(f, e.getKey() + "_to");
      if (start != null && end != null && start.isAfter(end)) throw Api.bad("开始日期不能晚于结束日期");
      if (start != null) {
        args.put(e.getKey() + "_from", start.atStartOfDay());
        sql.append(" AND " + e.getValue() + ">=:" + e.getKey() + "_from");
      }
      if (end != null) {
        args.put(e.getKey() + "_to", end.plusDays(1).atStartOfDay());
        sql.append(" AND " + e.getValue() + "<:" + e.getKey() + "_to");
      }
    }
    return sql.toString();
  }

  private static LocalDate bound(Map<String, String> f, String key) {
    String v = value(f, key);
    if (v.isEmpty()) return null;
    try {
      return LocalDate.parse(v);
    } catch (Exception e) {
      throw Api.bad("日期格式应为YYYY-MM-DD");
    }
  }

  private static String currentMonth() {
    return YearMonth.now(ZoneId.of("Asia/Shanghai")).toString();
  }

  private static String value(Map<String, String> f, String key) {
    String s = Objects.toString(f.get(key), "").trim();
    if (s.length() > 100) throw Api.bad("筛选条件过长");
    return s;
  }

  private static void equal(
      StringBuilder sql, Map<String, Object> args, String field, String key, String value) {
    if (!value.isEmpty()) {
      sql.append(" AND " + field + "=:" + key);
      args.put(key, value);
    }
  }

  private static void like(
      StringBuilder sql, Map<String, Object> args, String field, String key, String value) {
    if (!value.isEmpty()) {
      sql.append(" AND " + field + " LIKE :" + key + " ESCAPE '!'");
      args.put(key, "%" + value.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
    }
  }

  public void enrich(List<Map<String, Object>> rows) {
    if (rows.isEmpty()) return;
    var configs =
        configurations(rows.stream().map(r -> r.get("iccid")).filter(Objects::nonNull).toList());
    for (var r : rows) {
      var cfg = configs.getOrDefault(r.get("iccid"), Map.of());
      Object communication = r.get("g2_comm_status");
      r.put("g3_online", CardNetworkStatus.resolve(r.get("g3_online"), communication, r.get("g2_status")));
      r.put("g2_comm_status", CardNetworkStatus.normalize(communication));
      r.put(
          "g2_frozen",
          switch (Objects.toString(r.get("carrier_frozen_status"), "")) {
            case "1" -> "是";
            case "0" -> "否";
            default -> "未核查";
          });
      r.put("g2_disconnect_state", disposition(r, "disconnect"));
      r.put("g2_reconnect_state", disposition(r, "reconnect"));
      if (r.get("g3_open") == null)
        r.put(
            "g3_open",
            nonempty(
                cfg.get("customer_open_card_date"),
                cfg.get("silence_deadline"),
                r.get("allocated_at")));
      r.put("g3_test", cfg.get("test_period"));
      r.put("g3_silence", cfg.get("silence_months"));
      Object cap = r.get("customer_package_capacity");
      r.put(
          "g3_pkg_cap",
          cap == null
              ? null
              : cap.toString() + Objects.toString(r.get("customer_capacity_unit"), "MB"));
      r.put(
          "g3_remaining", CardCustomerDates.postpaid(r.get("customer_billing_mode"))
              ? "按月结算" : remaining(r.get("g3_expire"), LocalDate.now(ZoneId.of("Asia/Shanghai"))));
      r.put("card_separate", null);
      r.put("power_status", null);
    }
  }

  public Map<String, Map<String, Object>> configurations(List<?> iccids) {
    var configs = new HashMap<String, Map<String, Object>>();
    if (iccids.isEmpty()) return configs;
    for (var allocation :
        db.rows(
            "SELECT d.iccid,r.id allocation_id,r.project_no,o.project_config,o.projects FROM"
                + " allocation_details d JOIN allocation_records r ON r.id=d.allocation_id JOIN"
                + " purchase_orders o ON o.id=r.order_id WHERE d.iccid IN (:iccids) AND"
                + " d.status='成功' ORDER BY d.id",
            Map.of("iccids", iccids))) {
      Map<String, Object> cfg = map(allocation.get("project_config"));
      for (var group : list(allocation.get("projects")))
        for (var sub : list(group.get("sub_projects"))) {
          if (Objects.toString(sub.get("allocation_id"), "")
                  .equals(allocation.get("allocation_id").toString())
              || Objects.equals(sub.get("sub_no"), allocation.get("project_no"))) {
            cfg = new HashMap<>(map(sub.get("project_config")));
            for (String key : List.of("period_count", "purchase_period_count", "billing_mode"))
              if (group.get(key) != null) cfg.putIfAbsent(key, group.get(key));
          }
        }
      configs.put(allocation.get("iccid").toString(), cfg);
    }
    return configs;
  }

  private static Object nonempty(Object... values) {
    for (Object v : values) if (v != null && !v.toString().isBlank()) return v;
    return null;
  }

  private static String disposition(Map<String, Object> r, String prefix) {
    String state = Objects.toString(r.get(prefix + "_manual_state"), "");
    return switch (state) {
      case "pending" -> prefix.equals("disconnect") ? "待人工确认" : "待人工处理";
      case "confirmed" -> prefix.equals("disconnect") ? "已确认关停" : "已人工处理";
      case "rejected" -> prefix.equals("disconnect") ? "已拒绝关停" : "不处理";
      default -> {
        long count = ((Number) r.getOrDefault(prefix + "_fail_count", 0)).longValue();
        yield count > 0 ? "失败 " + count + " 轮" : "";
      }
    };
  }

  static String remaining(Object raw, LocalDate now) {
    if (raw == null) return "";
    LocalDateTime t =
        raw instanceof LocalDateTime d ? d : LocalDateTime.parse(raw.toString().replace(' ', 'T'));
    if (t.getDayOfMonth() == 1 && t.toLocalTime().equals(LocalTime.MIDNIGHT)) t = t.minusDays(1);
    long months = ChronoUnit.MONTHS.between(YearMonth.from(now), YearMonth.from(t));
    return months < 0 ? "已过期" : months == 0 ? "本月到期" : months + "个月";
  }

  private Map<String, Object> map(Object raw) {
    if (raw instanceof Map<?, ?> m) return (Map<String, Object>) m;
    if (raw == null) return Map.of();
    try {
      return json.readValue(raw.toString(), new TypeReference<>() {});
    } catch (Exception e) {
      return Map.of();
    }
  }

  private List<Map<String, Object>> list(Object raw) {
    if (raw instanceof List<?> l) return (List<Map<String, Object>>) l;
    if (raw == null) return List.of();
    try {
      return json.readValue(raw.toString(), new TypeReference<>() {});
    } catch (Exception e) {
      return List.of();
    }
  }
}
