package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class CardController {
  public static final String COLUMNS =
      "c.id,c.iccid,c.msisdn,c.imsi,c.agent_id,c.current_holder_agent_id,c.status,c.status_changed_at,c.package_name,c.package_capacity,c.capacity_unit,c.carrier_card_status,c.communication_status,c.flow_used,c.customer_flow_used,c.activate_time,c.expire_time,c.remark,c.created_at,c.updated_at,a.name"
          + " agent_name";
  private final Db db;

  private static final String TOPUP = CardUsageSql.TOPUP;
  // Keep the client list and detail aligned with the SIM status shown by the admin list.
  private static final String CLIENT_COLUMNS =
      "," + AdminCardList.SIM_STATUS + " sim_status,COALESCE(c.customer_activate_time_manual,0) manually_activated,o.name carrier,CASE WHEN COALESCE(c.current_holder_agent_id,c.agent_id)=:viewer THEN '当前单位' ELSE h.name END current_holder_name,COALESCE(p.name,NULLIF(c.package_name,''))"
          + " customer_package_name,pool.pool_name"
          + " customer_pool_name,COALESCE(p.package_capacity,c.package_capacity)"
          + " customer_package_capacity,COALESCE(p.capacity_unit,c.capacity_unit,'MB')"
          + " customer_capacity_unit,"
          + TOPUP
          + " current_topup,COALESCE(c.customer_open_card_date,sc.allocated_at)"
          + " customer_open_card_date,COALESCE(NULLIF(TRIM(c.carrier_card_status),''),NULLIF(TRIM(sc.network_status),''))"
          + " carrier_network_status,sc.network_status online_status,c.customer_activate_time"
          + " activation_time,c.customer_open_card_date"
          + " manual_customer_open_date,COALESCE(sc.user_business_type,p.user_business_type)"
          + " user_business_type,p.billing_mode customer_billing_mode,sc.device_name,c.device_imei,COALESCE(sc.remarks,c.remark)"
          + " remarks,COALESCE(c.customer_flow_used,c.flow_used,0)"
          + " customer_used_mb,(" + CardUsageSql.total("p")
          + " - COALESCE(c.customer_flow_used,c.flow_used,0)) cycle_remaining";

  private String cardFrom(Actor actor, Map<String, Object> args) {
    String joins = "FROM cards c LEFT JOIN agents a ON a.id=c.agent_id ";
    if (!actor.admin()) {
      args.put(
          "topupMonth", java.time.YearMonth.now(java.time.ZoneId.of("Asia/Shanghai")).toString());
      joins +=
          "LEFT JOIN operator_configs o ON o.id=c.operator_id LEFT JOIN agents h ON"
              + " h.id=COALESCE(c.current_holder_agent_id,c.agent_id) LEFT JOIN agent_sim_cards sc"
              + " ON sc.iccid=c.iccid LEFT JOIN base_products p ON"
              + " p.id=COALESCE(c.base_product_id,sc.base_product_id) LEFT JOIN agent_traffic_pools"
              + " pool ON pool.id=c.agent_pool_id" + CardUsageSql.PURCHASE_JOIN;
    }
    return joins + "WHERE " + CardScope.visible(actor, args);
  }

  private String cardColumns(Actor actor) {
    return COLUMNS + (actor.admin() ? "" : CLIENT_COLUMNS);
  }

  public CardController(Db db) {
    this.db = db;
  }

  Object list(int page, int size, String keyword, String status, Long agentId) {
    return list(page, size, keyword, status, agentId, Map.of());
  }

  @GetMapping({"/api/v1/client/cards", "/api/v1/client/sim-cards"})
  Object list(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) Long agent_id,
      @RequestParam Map<String, String> filters) {
    Actor actor = Actor.current();
    if (actor.admin()) actor.require("cards", "view");
    var args = new HashMap<String, Object>();
    String from = cardFrom(actor, args);
    if (keyword != null && !keyword.isBlank()) {
      String q = keyword.trim();
      if (q.length() > 100 || q.length() < 3) throw Api.bad("卡号搜索至少输入3位，最多100位");
      if (q.matches("[0-9A-Za-z]+")) {
        from += " AND (c.iccid LIKE :q OR c.msisdn LIKE :q OR c.imsi LIKE :q)";
        args.put("q", q + "%");
      } else {
        from += " AND a.name LIKE :q";
        args.put("q", "%" + q + "%");
      }
    }
    if (status != null && !status.isBlank()) {
      from += " AND " + AdminCardList.SIM_STATUS + "=:status";
      args.put("status", AdminCardList.STATUSES.getOrDefault(status, status));
    }
    if (agent_id != null) {
      from += " AND c.agent_id=:agent";
      args.put("agent", agent_id);
    }
    var f = new ListFilters(filters, args);
    f.like("iccid", "c.iccid").like("msisdn", "c.msisdn").like("imsi", "c.imsi").like("pretty_number", "c.pretty_number").like("remark", "COALESCE(sc.remarks,c.remark)").equal("carrier", "o.name");
    var result = db.paginate(from + f, cardColumns(actor), "c.id DESC", args, page, size);
    enrich((List<Map<String, Object>>) result.get("items"));
    return result;
  }

  private void enrich(List<Map<String, Object>> rows) {
    if (rows.isEmpty()) return;
    var configs =
        new AdminCardList(db, new com.fasterxml.jackson.databind.ObjectMapper())
            .configurations(rows.stream().map(r -> r.get("iccid")).toList());
    for (var row : rows) {
      if (row.containsKey("sim_status")) row.put("status", row.remove("sim_status"));
      row.put(
          "online_status",
          CardNetworkStatus.resolve(
              row.get("online_status"),
              row.get("communication_status"),
              row.get("carrier_card_status")));
      row.put(
          "remaining_cycles",
          CardCustomerDates.postpaid(row.get("customer_billing_mode")) ? "按月结算" : AdminCardList.remaining(
              row.get("expire_time"),
              java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))));
      if (row.get("manual_customer_open_date") == null) {
        var cfg = configs.getOrDefault(Objects.toString(row.get("iccid"), ""), Map.of());
        for (String field : List.of("customer_open_card_date", "silence_deadline")) {
          Object value = cfg.get(field);
          if (value != null && !value.toString().isBlank()) {
            row.put("customer_open_card_date", value);
            break;
          }
        }
      }
      row.remove("manual_customer_open_date");
    }
  }

  @GetMapping("/api/v1/client/cards/filter-options")
  Object options() {
    var actor = Actor.current();
    actor.requireClient();
    var args = new HashMap<String, Object>();
    String scope = CardScope.visible(actor, args);
    var statuses = new LinkedHashMap<>(AdminCardList.STATUSES);
    for (var row : db.rows(
        "SELECT DISTINCT " + AdminCardList.SIM_STATUS + " AS status FROM cards c WHERE " + scope + " ORDER BY status", args)) {
      String status = Objects.toString(row.get("status"), "");
      if (!status.isEmpty() && !statuses.containsValue(status)) statuses.put(status, status);
    }
    var carriers = db.rows(
        "SELECT DISTINCT o.name FROM cards c JOIN operator_configs o ON o.id=c.operator_id WHERE " + scope + " ORDER BY o.name", args);
    return Api.ok(Map.of("statuses", statuses, "carriers", carriers));
  }

  @GetMapping("/api/v1/client/cards/{id:[0-9]+}")
  Object detail(@PathVariable long id) {
    Actor actor = Actor.current();
    if (actor.admin()) actor.require("cards", "view");
    var args = new HashMap<String, Object>();
    args.put("id", id);
    var row =
        db.one(
            "SELECT " + cardColumns(actor) + " " + cardFrom(actor, args) + " AND c.id=:id", args);
    enrich(List.of(row));
    if (!actor.admin()) {
      var order = db.rows("SELECT po.id,po.order_no,po.status,po.created_at,oi.billing_mode,oi.service_cycle,oi.period_count,oi.quantity,oi.unit_price,ar.batch_no,d.created_at allocated_at FROM allocation_details d JOIN allocation_records ar ON ar.id=d.allocation_id JOIN purchase_orders po ON po.id=ar.order_id JOIN order_items oi ON oi.order_id=po.id AND oi.base_product_id=(SELECT COALESCE(sc.base_product_id,c.base_product_id) FROM cards c LEFT JOIN agent_sim_cards sc ON sc.iccid=c.iccid WHERE c.id=:id) WHERE d.iccid=:iccid AND d.status='成功' AND po.agent_id=:viewer ORDER BY d.id DESC,oi.id LIMIT 1", Map.of("id",id,"iccid",row.get("iccid"),"viewer",actor.id()));
      row.put("purchase_order", order.isEmpty() ? null : order.getFirst());
      var pending = db.rows("SELECT id FROM client_activation_requests WHERE card_id=:id AND status='pending' LIMIT 1", Map.of("id",id));
      row.put("activation_pending", !pending.isEmpty());
    }
    return Api.ok(row);
  }

  Object inventory(int page, int size, String keyword, String status, Long batchId, String scope) {
    return inventory(page, size, keyword, status, batchId, scope, Map.of());
  }

  @GetMapping("/api/v1/admin/sim-card-inventories")
  Object inventory(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) Long batch_id,
      @RequestParam(defaultValue = "stock") String scope,
      @RequestParam Map<String, String> filters) {
    Actor.current().require("sim-card-inventories", "view");
    var args = new HashMap<String, Object>();
    String from =
        "FROM sim_card_inventories i JOIN cards c ON c.id=i.card_id LEFT JOIN inventory_batches b"
            + " ON b.id=i.batch_id LEFT JOIN carrier_products p ON p.id=i.carrier_product_id LEFT"
            + " JOIN suppliers s ON s.id=i.supplier_id LEFT JOIN carrier_accounts a ON"
            + " a.id=i.carrier_account_id LEFT JOIN agents holder ON"
            + " holder.id=COALESCE(c.current_holder_agent_id,c.agent_id)"
            + InventoryLedger.DELIVERY_JOINS
            + " WHERE c.deleted_at IS NULL";
    if (!Set.of("stock", "history").contains(scope)) throw Api.bad("库存范围不正确");
    if (scope.equals("stock")) from += " AND " + InventoryLedger.AVAILABLE;
    if (keyword != null && !keyword.isBlank()) {
      String q = keyword.trim();
      if (q.length() < 6 || q.length() > 50 || !q.matches("[0-9A-Za-z]+"))
        throw Api.bad("请输入至少6位的卡号前缀");
      from += " AND (c.iccid LIKE :q OR c.msisdn LIKE :q OR c.imsi LIKE :q)";
      args.put("q", q + "%");
    }
    if (status != null && !status.isBlank()) {
      from += " AND i.status=:status";
      args.put("status", status);
    }
    if (batch_id != null) {
      if (batch_id < 1) throw Api.bad("入库批次不正确");
      from += " AND i.batch_id=:batch";
      args.put("batch", batch_id);
    }
    var inventoryFilters = new ListFilters(filters, args);
    inventoryFilters
        .like("iccid", "c.iccid").like("msisdn", "c.msisdn").like("imsi", "c.imsi")
        .equal("supplier_id", "i.supplier_id")
        .equal("carrier_account_id", "i.carrier_account_id")
        .like("supplier_name", "s.name")
        .like("carrier_account_name", "a.name")
        .like("batch_no", "b.batch_no")
        .equal("carrier_type", "a.carrier_type")
        .equal("billing_mode", "i.billing_mode")
        .dates("from_date", "to_date", "i.inbound_time");
    return db.paginate(
        from + inventoryFilters,
        "i.id,i.card_id,i.batch_id,b.batch_no,i.carrier_account_id,a.carrier_type,a.account_type,a.api_adapter,a.api_enabled,a.status"
            + " account_status,p.name"
            + " product_name,c.customer_open_card_date,c.expire_time,c.iccid,c.msisdn,c.imsi,c.open_date,c.activate_time,c.carrier_card_status,c.carrier_package_code,c.carrier_package_name,c.carrier_expire_time,c.flow_used,s.name"
            + " supplier_name,a.name carrier_account_name,i.billing_mode,"
            // Match the legacy inventory view: synced card data wins over inbound defaults.
            + "COALESCE(NULLIF(TRIM(c.group_name),''),i.vpdn_group_id) vpdn_group_id,"
            + "COALESCE(NULLIF(TRIM(c.apn_info),''),i.apn_params) apn_params,"
            + "COALESCE(NULLIF(TRIM(c.carrier_card_status),''),i.carrier_status) carrier_status,"
            + "COALESCE(c.activate_time,i.activation_time) activation_time,"
            + "i.card_material,i.card_size,i.overspeed_stop,i.test_months,i.silence_period,"
            + "i.status,i.inbound_time,i.data_update_time,i.created_at,i.updated_at,"
            + "CASE WHEN COALESCE(c.current_holder_agent_id,c.agent_id) IS NULL THEN '平台库存'"
            + " ELSE holder.name END current_holder_name,"
            + InventoryLedger.DELIVERY_COLUMNS,
        "i.id DESC",
        args,
        page,
        size);
  }
}
