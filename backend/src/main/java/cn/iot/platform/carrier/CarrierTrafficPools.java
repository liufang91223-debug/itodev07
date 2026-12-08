package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.math.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Carrier pools, supplier readings, local membership and editable accounting settings. */
@Service
public class CarrierTrafficPools {
  private static final String MODULE = "carrier-traffic-pools";
  private static final Set<String> STATUSES = Set.of("正常", "已用尽", "已停用");
  private static final String COLUMNS =
      "p.id,p.supplier_id,s.name supplier_name,p.carrier_account_id,a.name carrier_account_name,"
          + "p.name,p.pool_code,p.capacity,p.oversell_ratio_book,p.oversell_ratio_pool,p.status,"
          + "p.monthly_limit,p.billing_mode,p.billing_rule,p.created_at,p.updated_at,"
          + "p.remote_remaining_mb,p.remote_monthly_usage_mb,p.remote_tariff_name,p.remote_protocol,p.remote_sync_state,p.remote_sync_error,p.remote_attempted_at,p.tariff_name,p.remote_usage_mb,p.remote_card_count,p.remote_pool_type,p.remote_unlimited,p.remote_external_category,p.remote_synced_at";
  private static final String FROM =
      "FROM carrier_traffic_pools p LEFT JOIN suppliers s ON s.id=p.supplier_id "
          + "LEFT JOIN carrier_accounts a ON a.id=p.carrier_account_id WHERE 1=1";
  private final Db db;
  private final Audit audit;

  public CarrierTrafficPools(Db db, Audit audit) {
    this.db = db;
    this.audit = audit;
  }

  private record Query(String from, Map<String, Object> args) {}

  private Query query(String keyword, String status, Long supplierId, Long accountId) {
    String from = FROM;
    var args = new HashMap<String, Object>();
    String term = keyword(keyword);
    if (!term.isEmpty()) {
      from += " AND (p.name LIKE :keyword OR p.pool_code LIKE :keyword)";
      args.put("keyword", "%" + term + "%");
    }
    if (status != null && !status.isBlank()) {
      if (!STATUSES.contains(status)) throw Api.bad("流量池状态不正确");
      from += " AND p.status=:status";
      args.put("status", status);
    }
    if (supplierId != null) {
      if (supplierId < 1) throw Api.bad("请选择有效供应商");
      from += " AND p.supplier_id=:supplier";
      args.put("supplier", supplierId);
    }
    if (accountId != null) {
      if (accountId < 1) throw Api.bad("请选择有效运营商账户");
      from += " AND p.carrier_account_id=:account";
      args.put("account", accountId);
    }
    return new Query(from, args);
  }

  private String keyword(String value) {
    if (value != null && value.length() > 200) throw Api.bad("搜索关键词过长");
    return value == null ? "" : value.trim();
  }

  public Map<String, Object> options(Actor actor) {
    actor.require(MODULE, "view");
    // Only names and identifiers; pool viewers need no supplier/account management permission.
    return Api.ok(
        Map.of(
            "suppliers", db.rows("SELECT id,name FROM suppliers ORDER BY name,id", Map.of()),
            "accounts",
                db.rows(
                    "SELECT id,name,supplier_id FROM carrier_accounts ORDER BY name,id",
                    Map.of())));
  }

  public Map<String, Object> list(
      Actor actor,
      int page,
      int size,
      String keyword,
      String status,
      Long supplierId,
      Long accountId) {
    actor.require(MODULE, "view");
    var q = query(keyword, status, supplierId, accountId);
    var result = db.paginate(q.from(), COLUMNS, "p.id DESC", q.args(), page, size);
    @SuppressWarnings("unchecked")
    var items = (List<Map<String, Object>>) result.get("items");
    return Api.page(withUsage(items), ((Number) result.get("total")).longValue(), page, size);
  }

  // Batch only the pools on the requested page; never include soft-deleted cards in totals.
  private List<Map<String, Object>> withUsage(List<Map<String, Object>> rows) {
    if (rows.isEmpty()) return rows;
    var ids = rows.stream().map(r -> ((Number) r.get("id")).longValue()).toList();
    var usage = new HashMap<Long, Map<String, Object>>();
    var month = LocalDate.now(CmccClient.ZONE);
    for (var row :
        db.rows(
            "SELECT pool_id,COUNT(*) card_count,COALESCE(SUM(flow_used),0) operator_usage,"
                + "COALESCE(SUM(COALESCE(customer_flow_used,flow_used,0)),0) customer_usage "
                + "FROM cards WHERE pool_id IN (:ids) AND deleted_at IS NULL GROUP BY pool_id",
            Map.of("ids", ids))) usage.put(((Number) row.get("pool_id")).longValue(), row);
    var monthly = new HashMap<Long, Map<String, Object>>();
    for (var row :
        db.rows(
            "SELECT c.pool_id,COUNT(*) monthly_record_count,SUM(u.flow_used_mb) monthly_usage FROM"
                + " cards c JOIN card_monthly_usage u ON u.iccid=c.iccid AND u.usage_month=:month"
                + " WHERE c.pool_id IN (:ids) AND c.deleted_at IS NULL GROUP BY c.pool_id",
            Map.of("ids", ids, "month", month.format(DateTimeFormatter.ofPattern("yyyyMM")))))
      monthly.put(((Number) row.get("pool_id")).longValue(), row);
    var tariffs = new HashMap<Long, List<String>>();
    for (var row :
        db.rows(
            "SELECT DISTINCT traffic_pool_id,name FROM carrier_products WHERE traffic_pool_id IN"
                + " (:ids) ORDER BY name",
            Map.of("ids", ids)))
      tariffs
          .computeIfAbsent(
              ((Number) row.get("traffic_pool_id")).longValue(), k -> new ArrayList<>())
          .add(row.get("name").toString());
    var result = new ArrayList<Map<String, Object>>();
    for (var row : rows) {
      var item = new LinkedHashMap<>(row);
      var metrics = usage.getOrDefault(((Number) row.get("id")).longValue(), Map.of());
      for (String field : List.of("card_count", "operator_usage", "customer_usage"))
        item.put(field, metrics.getOrDefault(field, 0));
      var monthMetrics = monthly.getOrDefault(((Number) row.get("id")).longValue(), Map.of());
      boolean direct = Set.of("CMCC","CMTE").contains(Objects.toString(row.get("remote_protocol"),""));
      item.put("monthly_usage", direct ? row.get("remote_monthly_usage_mb") : monthMetrics.get("monthly_usage"));
      item.put("monthly_usage_source", direct ? "carrier" : "local");
      item.put("monthly_record_count", monthMetrics.getOrDefault("monthly_record_count", 0));
      item.put("usage_month", month.format(DateTimeFormatter.ofPattern("yyyy-MM")));
      String manualTariff = Objects.toString(row.get("tariff_name"), "").trim();
      item.put(
          "tariff_display",
          manualTariff.isEmpty()
              ? !Objects.toString(row.get("remote_tariff_name"), "").isBlank() ? row.get("remote_tariff_name") : String.join(
                  " / ", tariffs.getOrDefault(((Number) row.get("id")).longValue(), List.of()))
              : manualTariff);
      item.put(
          "member_count",
          row.get("remote_card_count") != null
              ? row.get("remote_card_count")
              : item.get("card_count"));
      item.put("member_count_source", row.get("remote_card_count") != null ? "carrier" : "local");
      item.put(
          "month_progress",
          BigDecimal.valueOf(month.getDayOfMonth())
              .multiply(BigDecimal.valueOf(100))
              .divide(BigDecimal.valueOf(month.lengthOfMonth()), 1, RoundingMode.HALF_UP));
      item.put("remaining_mb", row.get("remote_remaining_mb"));
      item.put("usage_rate", null);
      if (row.get("remote_usage_mb") != null
          && !Objects.toString(row.get("remote_unlimited"), "0").equals("1")) {
        var capacity = new BigDecimal(Objects.toString(row.get("capacity"), "0"));
        var used = new BigDecimal(row.get("remote_usage_mb").toString());
        if (capacity.signum() > 0) {
          if(!direct && row.get("remote_remaining_mb")==null)item.put("remaining_mb", capacity.subtract(used).max(BigDecimal.ZERO));
          item.put(
              "usage_rate",
              used.multiply(BigDecimal.valueOf(100)).divide(capacity, 2, RoundingMode.HALF_UP));
        }
      }
      result.add(item);
    }
    return result;
  }

  public Map<String, Object> update(Actor actor, long id, Map<String, Object> body) {
    actor.require(MODULE, "view");
    actor.require(MODULE, "edit");
    Values.only(
        body,
        Set.of("capacity", "tariff_name", "oversell_ratio_book", "oversell_ratio_pool", "status"));
    if (body.isEmpty()) throw Api.bad("请填写需要修改的内容");
    var data = new LinkedHashMap<String, Object>();
    for (String field : List.of("capacity", "oversell_ratio_book", "oversell_ratio_pool")) {
      if (!body.containsKey(field)) continue;
      try {
        var value =
            new BigDecimal(Objects.toString(body.get(field), ""))
                .setScale(2, RoundingMode.UNNECESSARY);
        var max = new BigDecimal(field.equals("capacity") ? "9999999999.99" : "999.99");
        if (value.signum() < 0
            || (!field.equals("capacity") && value.signum() == 0)
            || value.compareTo(max) > 0) throw Api.bad("容量或超卖比例超出范围");
        data.put(field, value);
      } catch (NumberFormatException | ArithmeticException e) {
        throw Api.bad("容量和超卖比例须为最多两位小数的有效数值");
      }
    }
    if (body.containsKey("tariff_name"))
      data.put("tariff_name", Values.text(body, "tariff_name", 200, false));
    if (body.containsKey("status")) {
      var status = Values.text(body, "status", 10, true);
      if (!STATUSES.contains(status)) throw Api.bad("流量池状态不正确");
      data.put("status", status);
    }
    db.one("SELECT id FROM carrier_traffic_pools WHERE id=:id", Map.of("id", id));
    var sets = new ArrayList<String>();
    data.keySet().forEach(k -> sets.add(k + "=:" + k));
    data.put("id", id);
    db.update(
        "UPDATE carrier_traffic_pools SET "
            + String.join(",", sets)
            + ",updated_at=NOW(6) WHERE id=:id",
        data);
    return detail(actor, id);
  }

  public Map<String, Object> detail(Actor actor, long id) {
    actor.require(MODULE, "view");
    var row = db.one("SELECT " + COLUMNS + " " + FROM + " AND p.id=:id", Map.of("id", id));
    return Api.ok(withUsage(List.of(row)).getFirst());
  }

  public Map<String, Object> cards(Actor actor, long id, int page, int size, String keyword) {
    actor.require(MODULE, "view");
    db.one("SELECT id FROM carrier_traffic_pools WHERE id=:id", Map.of("id", id));
    var args = new HashMap<String, Object>();
    args.put("id", id);
    String from = "FROM cards c WHERE c.pool_id=:id AND c.deleted_at IS NULL";
    String term = keyword(keyword);
    if (!term.isEmpty()) {
      from += " AND (c.iccid LIKE :keyword OR c.msisdn LIKE :keyword)";
      args.put("keyword", "%" + term + "%");
    }
    return db.paginate(
        from,
        "c.id,c.iccid,c.msisdn,c.status,c.carrier_card_status,c.flow_total,c.flow_used,COALESCE(c.customer_flow_used,c.flow_used,0)"
            + " customer_flow_used,c.activate_time,c.updated_at",
        "c.id DESC",
        args,
        page,
        size);
  }

  private static final String BINDABLE = """
      FROM cards c JOIN sim_card_inventories i ON i.card_id=c.id
      WHERE c.deleted_at IS NULL AND i.carrier_account_id=:account
        AND COALESCE(c.status,'') NOT IN ('cancelled','pre_cancelled','已销户','已销卡','预销户')
      """;

  public Map<String, Object> availableCards(Actor actor, long id, int page, int size, String keyword) {
    actor.require(MODULE, "view");
    actor.require(MODULE, "edit");
    var pool = db.one("SELECT carrier_account_id FROM carrier_traffic_pools WHERE id=:id", Map.of("id", id));
    var args = new HashMap<String, Object>();
    args.put("account", pool.get("carrier_account_id"));
    String from = BINDABLE + " AND c.pool_id IS NULL";
    String term = keyword(keyword);
    if (!term.isEmpty()) {
      args.put("keyword", "%" + term + "%");
      from += " AND (c.iccid LIKE :keyword OR c.msisdn LIKE :keyword OR c.imsi LIKE :keyword)";
    }
    return db.paginate(from, "c.id,c.iccid,c.msisdn,c.imsi,c.status", "c.id DESC", args, page, size);
  }

  @Transactional(readOnly = true)
  public Object previewMembership(Actor actor, long poolId, boolean bind,
      org.springframework.web.multipart.MultipartFile file) {
    actor.require(MODULE, "view");
    actor.require(MODULE, "edit");
    var pool = db.one("SELECT carrier_account_id FROM carrier_traffic_pools WHERE id=:pool", Map.of("pool", poolId));
    var entries = new LinkedHashMap<String, IccidWorkbook.Entry>();
    for (var entry : IccidWorkbook.parse(file, 1000).rows()) {
      if (!entry.error().isEmpty()) throw Api.bad("第" + entry.row() + "行：" + entry.error());
      entries.putIfAbsent(entry.iccid().toUpperCase(Locale.ROOT), entry);
    }
    var args = new HashMap<String, Object>(Map.of("pool", poolId, "iccids", entries.keySet()));
    args.put("account", pool.get("carrier_account_id"));
    var matches = new HashMap<String, List<Long>>();
    for (var card : db.rows("SELECT c.id,c.iccid " + membershipFilter(bind)
        + " AND UPPER(c.iccid) IN (:iccids)", args)) {
      matches.computeIfAbsent(card.get("iccid").toString().toUpperCase(Locale.ROOT), key -> new ArrayList<>())
          .add(Values.id(card, "id"));
    }
    var ids = new ArrayList<Long>();
    for (var item : entries.entrySet()) {
      var entry = item.getValue();
      var found = matches.getOrDefault(item.getKey(), List.of());
      if (found.size() != 1) throw Api.bad("第" + entry.row() + "行 ICCID " + entry.iccid()
          + (found.isEmpty() ? (bind ? " 不存在或不符合入池条件" : " 不在当前池") : " 对应多张卡，请核对卡片资料"));
      ids.add(found.getFirst());
    }
    return Api.ok(Map.of("card_ids", ids));
  }

  private static String membershipFilter(boolean bind) {
    return bind
        ? BINDABLE + " AND (c.pool_id IS NULL OR c.pool_id=:pool)"
        : " FROM cards c WHERE c.deleted_at IS NULL AND c.pool_id=:pool";
  }

  @Transactional
  public Object changeMembership(Actor actor, long poolId, Map<String, Object> body, boolean bind) {
    actor.require(MODULE, "view");
    actor.require(MODULE, "edit");
    Values.only(body, Set.of("card_ids"));
    if (!(body.get("card_ids") instanceof List<?> raw) || raw.isEmpty() || raw.size() > 1000)
      throw Api.bad("每次请选择1至1000张卡");
    var ids = new TreeSet<Long>();
    for (Object value : raw) ids.add(Values.integer(value, "卡片ID", 1, Long.MAX_VALUE));
    var pool = db.one("SELECT carrier_account_id FROM carrier_traffic_pools WHERE id=:pool FOR UPDATE", Map.of("pool", poolId));
    var args = new HashMap<String, Object>(Map.of("pool", poolId, "ids", ids));
    args.put("account", pool.get("carrier_account_id"));
    var cards = db.rows("SELECT c.id,c.pool_id " + membershipFilter(bind) + " AND c.id IN (:ids) ORDER BY c.id FOR UPDATE", args);
    if (cards.size() != ids.size()) throw Api.conflict(bind
        ? "部分卡片已入其他池、归属其他账户或已不可用，请刷新后重新选择"
        : "部分卡片已不在当前池，请刷新后重新选择");
    var changed = cards.stream().filter(card -> !bind || card.get("pool_id") == null)
        .map(card -> Values.id(card, "id")).toList();
    if (!changed.isEmpty()) {
      args.put("ids", changed);
      db.update("UPDATE cards SET pool_id=" + (bind ? ":pool" : "NULL") + ",updated_at=NOW(6) WHERE id IN (:ids)", args);
      for (long card : changed) audit.record(actor, bind ? "carrier_pool_card_bind" : "carrier_pool_card_unbind", "cards", card);
    }
    return Api.ok(Map.of("affected", changed.size(), "pool_id", poolId));
  }

  public List<Map<String, Object>> export(
      Actor actor, String keyword, String status, Long supplierId, Long accountId) {
    actor.require(MODULE, "view");
    actor.require(MODULE, "export");
    var q = query(keyword, status, supplierId, accountId);
    return withUsage(
        db.rows("SELECT " + COLUMNS + " " + q.from() + " ORDER BY p.id DESC", q.args()));
  }
}
