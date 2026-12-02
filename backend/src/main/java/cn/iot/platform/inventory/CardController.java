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
    String from =
        "FROM cards c LEFT JOIN agents a ON a.id=c.agent_id WHERE "
            + CardScope.visible(actor, args);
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
    return db.paginate(from, COLUMNS, "c.id DESC", args, page, size);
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
                + COLUMNS
                + " FROM cards c LEFT JOIN agents a ON a.id=c.agent_id WHERE "
                + CardScope.visible(actor, args)
                + " AND c.id=:id",
            args));
  }

  @GetMapping("/api/v1/admin/sim-card-inventories")
  Object inventory(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status) {
    Actor.current().require("sim-card-inventories", "view");
    var args = new HashMap<String, Object>();
    String from =
        "FROM sim_card_inventories i JOIN cards c ON c.id=i.card_id LEFT JOIN suppliers s ON"
            + " s.id=i.supplier_id LEFT JOIN carrier_accounts a ON a.id=i.carrier_account_id WHERE"
            + " c.deleted_at IS NULL";
    if (keyword != null && !keyword.isBlank()) {
      String q = keyword.trim();
      if (q.length() < 6 || q.length() > 50 || !q.matches("[0-9A-Za-z]+"))
        throw Api.bad("请输入至少6位的卡号前缀");
      from += " AND (c.iccid LIKE :q OR c.msisdn LIKE :q)";
      args.put("q", q + "%");
    }
    if (status != null && !status.isBlank()) {
      from += " AND i.status=:status";
      args.put("status", status);
    }
    return db.paginate(
        from,
        "i.id,i.card_id,c.iccid,c.msisdn,c.imsi,s.name supplier_name,a.name"
            + " carrier_account_name,i.billing_mode,i.carrier_status,i.status,i.inbound_time,i.data_update_time,i.created_at,i.updated_at",
        "i.id DESC",
        args,
        page,
        size);
  }
}
