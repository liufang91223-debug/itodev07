package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.stereotype.Service;

/** Read-only migration of the legacy admin pools list, detail and member-card queries. */
@Service
public class CarrierTrafficPools {
  private static final String MODULE = "carrier-traffic-pools";
  private static final Set<String> STATUSES = Set.of("正常", "已用尽", "已停用");
  private static final String COLUMNS =
      "p.id,p.supplier_id,s.name supplier_name,p.carrier_account_id,a.name carrier_account_name,"
          + "p.name,p.pool_code,p.capacity,p.oversell_ratio_book,p.oversell_ratio_pool,p.status,"
          + "p.monthly_limit,p.billing_mode,p.billing_rule,p.created_at,p.updated_at";
  private static final String FROM =
      "FROM carrier_traffic_pools p LEFT JOIN suppliers s ON s.id=p.supplier_id "
          + "LEFT JOIN carrier_accounts a ON a.id=p.carrier_account_id WHERE 1=1";
  private final Db db;

  public CarrierTrafficPools(Db db) {
    this.db = db;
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
    return Api.ok(Map.of(
        "suppliers", db.rows("SELECT id,name FROM suppliers ORDER BY name,id", Map.of()),
        "accounts", db.rows("SELECT id,name,supplier_id FROM carrier_accounts ORDER BY name,id", Map.of())));
  }

  public Map<String, Object> list(
      Actor actor, int page, int size, String keyword, String status, Long supplierId, Long accountId) {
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
    for (var row : db.rows(
        "SELECT pool_id,COUNT(*) card_count,COALESCE(SUM(flow_used),0) operator_usage,"
            + "COALESCE(SUM(COALESCE(customer_flow_used,flow_used,0)),0) customer_usage "
            + "FROM cards WHERE pool_id IN (:ids) AND deleted_at IS NULL GROUP BY pool_id",
        Map.of("ids", ids)))
      usage.put(((Number) row.get("pool_id")).longValue(), row);
    var result = new ArrayList<Map<String, Object>>();
    for (var row : rows) {
      var item = new LinkedHashMap<>(row);
      var metrics = usage.getOrDefault(((Number) row.get("id")).longValue(), Map.of());
      for (String field : List.of("card_count", "operator_usage", "customer_usage"))
        item.put(field, metrics.getOrDefault(field, 0));
      result.add(item);
    }
    return result;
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
    return db.paginate(from,
        "c.id,c.iccid,c.msisdn,c.status,c.carrier_card_status,c.flow_total,c.flow_used,"
            + "COALESCE(c.customer_flow_used,c.flow_used,0) customer_flow_used,c.activate_time,c.updated_at",
        "c.id DESC", args, page, size);
  }

  public List<Map<String, Object>> export(
      Actor actor, String keyword, String status, Long supplierId, Long accountId) {
    actor.require(MODULE, "view");
    actor.require(MODULE, "export");
    var q = query(keyword, status, supplierId, accountId);
    if (db.count("SELECT COUNT(*) " + q.from(), q.args()) > 100000)
      throw Api.bad("单次最多导出10万条，请缩小筛选范围");
    return withUsage(db.rows("SELECT " + COLUMNS + " " + q.from() + " ORDER BY p.id DESC", q.args()));
  }
}
