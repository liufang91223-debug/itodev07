package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class CardController {
  public static final String COLUMNS =
      "c.id,c.iccid,c.msisdn,c.imsi,c.agent_id,c.current_holder_agent_id,c.status,c.package_name,c.package_capacity,c.capacity_unit,c.carrier_card_status,c.communication_status,c.flow_used,c.customer_flow_used,c.activate_time,c.expire_time,c.remark,c.created_at,c.updated_at,a.name"
          + " agent_name";
  private final Db db;

  // Client labels retain the legacy customer package/pool and customer lifecycle semantics.
  private static final String CLIENT_COLUMNS =
      ",o.name carrier,h.name current_holder_name,"
          + "COALESCE(p.name,NULLIF(c.package_name,'')) customer_package_name,"
          + "pool.pool_name customer_pool_name,"
          + "COALESCE(p.package_capacity,c.package_capacity) customer_package_capacity,"
          + "COALESCE(p.capacity_unit,c.capacity_unit,'MB') customer_capacity_unit,"
          + "CASE WHEN c.topup_month=:topupMonth THEN COALESCE(c.month_topup_mb,0) ELSE 0 END current_topup,"
          + "COALESCE(c.customer_open_card_date,sc.allocated_at) customer_open_card_date,"
          + "COALESCE(NULLIF(TRIM(c.carrier_card_status),''),NULLIF(TRIM(sc.network_status),'')) online_status,"
          + "c.customer_activate_time activation_time";

  private String cardFrom(Actor actor, Map<String, Object> args) {
    String joins = "FROM cards c LEFT JOIN agents a ON a.id=c.agent_id ";
    if (!actor.admin()) {
      args.put("topupMonth", java.time.YearMonth.now(java.time.ZoneId.of("Asia/Shanghai")).toString());
      joins += "LEFT JOIN operator_configs o ON o.id=c.operator_id "
          + "LEFT JOIN agents h ON h.id=COALESCE(c.current_holder_agent_id,c.agent_id) "
          + "LEFT JOIN agent_sim_cards sc ON sc.iccid=c.iccid "
          + "LEFT JOIN base_products p ON p.id=COALESCE(c.base_product_id,sc.base_product_id) "
          + "LEFT JOIN agent_traffic_pools pool ON pool.id=c.agent_pool_id ";
    }
    return joins + "WHERE " + CardScope.visible(actor, args);
  }

  private String cardColumns(Actor actor) {
    return COLUMNS + (actor.admin() ? "" : CLIENT_COLUMNS);
  }

  public CardController(Db db) {
    this.db = db;
  }

  @GetMapping({
    "/api/v1/admin/cards",
    "/api/v1/admin/sim-cards-list",
    "/api/v1/client/cards",
    "/api/v1/client/sim-cards"
  })
  Object list(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) Long agent_id) {
    Actor actor = Actor.current();
    if (actor.admin()) actor.require("cards", "view");
    var args = new HashMap<String, Object>();
    String from = cardFrom(actor, args);
    if (keyword != null && !keyword.isBlank()) {
      String q = keyword.trim();
      if (q.length() > 100 || q.length() < 6) throw Api.bad("卡号搜索至少输入6位，最多100位");
      if (q.matches("[0-9A-Za-z]+")) {
        from += " AND (c.iccid LIKE :q OR c.msisdn LIKE :q OR c.imsi LIKE :q)";
        args.put("q", q + "%");
      } else {
        from += " AND a.name LIKE :q";
        args.put("q", "%" + q + "%");
      }
    }
    if (status != null && !status.isBlank()) {
      from += " AND c.status=:status";
      args.put("status", status);
    }
    if (agent_id != null) {
      from += " AND c.agent_id=:agent";
      args.put("agent", agent_id);
    }
    return db.paginate(from, cardColumns(actor), "c.id DESC", args, page, size);
  }

  @GetMapping({"/api/v1/admin/cards/{id}", "/api/v1/client/cards/{id}"})
  Object detail(@PathVariable long id) {
    Actor actor = Actor.current();
    if (actor.admin()) actor.require("cards", "view");
    var args = new HashMap<String, Object>();
    args.put("id", id);
    return Api.ok(
        db.one(
            "SELECT "
                + cardColumns(actor)
                + " " + cardFrom(actor, args)
                + " AND c.id=:id",
            args));
  }

  @GetMapping("/api/v1/admin/sim-card-inventories")
  Object inventory(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) Long batch_id) {
    Actor.current().require("sim-card-inventories", "view");
    var args = new HashMap<String, Object>();
    String from =
        "FROM sim_card_inventories i JOIN cards c ON c.id=i.card_id LEFT JOIN inventory_batches b ON b.id=i.batch_id LEFT JOIN carrier_products p ON p.id=i.carrier_product_id LEFT JOIN suppliers s ON"
            + " s.id=i.supplier_id LEFT JOIN carrier_accounts a ON a.id=i.carrier_account_id WHERE"
            + " c.deleted_at IS NULL";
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
      from += " AND i.batch_id=:batch"; args.put("batch", batch_id);
    }
    return db.paginate(
        from,
        "i.id,i.card_id,i.batch_id,b.batch_no,i.carrier_account_id,a.carrier_type,a.account_type,a.api_adapter,a.api_enabled,a.status account_status,p.name product_name,c.iccid,c.msisdn,c.imsi,c.open_date,c.activate_time,c.carrier_card_status,c.carrier_package_code,c.carrier_package_name,c.carrier_expire_time,c.flow_used,s.name supplier_name,a.name"
            + " carrier_account_name,i.billing_mode,"
            // Match the legacy inventory view: synced card data wins over inbound defaults.
            + "COALESCE(NULLIF(TRIM(c.group_name),''),i.vpdn_group_id) vpdn_group_id,"
            + "COALESCE(NULLIF(TRIM(c.apn_info),''),i.apn_params) apn_params,"
            + "COALESCE(NULLIF(TRIM(c.carrier_card_status),''),i.carrier_status) carrier_status,"
            + "COALESCE(c.activate_time,i.activation_time) activation_time,"
            + "i.card_material,i.card_size,i.overspeed_stop,i.test_months,i.silence_period,"
            + "i.status,i.inbound_time,i.data_update_time,i.created_at,i.updated_at",
        "i.id DESC",
        args,
        page,
        size);
  }
}
