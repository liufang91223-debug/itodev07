package cn.iot.platform.inventory;

import cn.iot.platform.common.Api;
import cn.iot.platform.common.Audit;
import cn.iot.platform.common.Db;
import cn.iot.platform.common.IccidWorkbook;
import cn.iot.platform.common.ListFilters;
import cn.iot.platform.common.Values;
import cn.iot.platform.identity.Actor;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/client/agent-pools")
public class ClientPoolMembership {
  private final Db db;
  private final Audit audit;
  private final PoolUsageSnapshots snapshots;

  public ClientPoolMembership(Db db, Audit audit, PoolUsageSnapshots snapshots) {
    this.db = db;
    this.audit = audit;
    this.snapshots = snapshots;
  }

  @GetMapping("/products")
  Object products(@RequestParam(defaultValue = "1") int page,
                  @RequestParam(required = false) String keyword) {
    var actor = Actor.current();
    actor.requireClient();
    var args = new LinkedHashMap<String, Object>(Map.of("agent", actor.id()));
    String term = keyword == null ? "" : keyword.trim();
    if (term.length() > 100) throw Api.bad("套餐名称最多100字");
    args.put("keyword", term);
    return db.paginate("""
        FROM agent_products ap JOIN base_products b ON b.id=ap.base_product_id
        WHERE ap.agent_id=:agent AND ap.status='有效' AND b.status='有效'
          AND (:keyword='' OR LOCATE(:keyword,b.name)>0)
        """, "ap.id,b.name,b.package_capacity,b.capacity_unit", "ap.id DESC", args, page, 20);
  }

  private static final String ELIGIBLE = """
      FROM cards c JOIN agent_sim_cards sc ON sc.iccid=c.iccid
      JOIN sim_card_inventories i ON i.id=sc.sim_inventory_id AND i.card_id=c.id
      JOIN agent_traffic_pools p ON p.id=:pool
      WHERE c.deleted_at IS NULL AND c.agent_id=:agent AND sc.agent_id=:agent
        AND COALESCE(c.current_holder_agent_id,c.agent_id)=:agent
        AND COALESCE(sc.current_holder_agent_id,sc.agent_id)=:agent
        AND COALESCE(c.status,'') NOT IN ('cancelled','pre_cancelled','已销户','已销卡','预销户')
        AND c.base_product_id=p.base_product_id
        AND (sc.base_product_id IS NULL OR sc.base_product_id=p.base_product_id)
        AND c.package_capacity IS NOT NULL AND p.package_capacity IS NOT NULL
        AND c.package_capacity * CASE UPPER(TRIM(COALESCE(c.capacity_unit,'MB'))) WHEN 'GB' THEN 1024 WHEN 'TB' THEN 1048576 ELSE 1 END
          = p.package_capacity * CASE UPPER(TRIM(COALESCE(p.capacity_unit,'MB'))) WHEN 'GB' THEN 1024 WHEN 'TB' THEN 1048576 ELSE 1 END
      """;
  private static final String UNASSIGNED = " c.agent_pool_id IS NULL AND sc.agent_pool_id IS NULL ";

  private void usablePool(Map<String, Object> args, boolean lock) {
    db.one("SELECT id FROM agent_traffic_pools WHERE id=:pool AND agent_id=:agent"
        + " AND status='正常' AND base_product_id IS NOT NULL" + (lock ? " FOR UPDATE" : ""), args);
  }

  Object available(long id, int page, String keyword) {
    return available(id, page, keyword, Map.of());
  }

  @GetMapping("/{id:[0-9]+}/available-cards")
  @Transactional(readOnly = true)
  Object available(@PathVariable long id, @RequestParam(defaultValue = "1") int page,
                   @RequestParam(required = false) String keyword, @RequestParam Map<String, String> filters) {
    var actor = Actor.current();
    actor.requireClient();
    var args = new LinkedHashMap<String, Object>(Map.of("pool", id, "agent", actor.id()));
    usablePool(args, false);
    String from = ELIGIBLE + " AND " + UNASSIGNED;
    if (keyword != null && !keyword.isBlank()) {
      String term = keyword.trim();
      if (!term.matches("[0-9A-Za-z]{3,50}")) throw Api.bad("请输入3至50位字母或数字");
      args.put("keyword", term + "%");
      from += " AND (c.iccid LIKE :keyword OR c.msisdn LIKE :keyword OR c.imsi LIKE :keyword)";
    }
    var independent = new ListFilters(filters, args)
        .like("iccid", "c.iccid").like("msisdn", "c.msisdn").like("imsi", "c.imsi");
    return db.paginate(from + independent, "c.id,c.iccid,c.msisdn,c.imsi", "c.id DESC", args, page, 20);
  }

  @PostMapping("/{id:[0-9]+}/import-iccids")
  @Transactional(readOnly = true)
  Object importIccids(@PathVariable long id, @RequestParam("file") MultipartFile file) {
    var actor = Actor.current();
    actor.requireClient();
    var args = new LinkedHashMap<String, Object>(Map.of("pool", id, "agent", actor.id()));
    usablePool(args, false);

    var entries = IccidWorkbook.parse(file, 100).rows();
    var rowByIccid = new LinkedHashMap<String, Integer>();
    for (var entry : entries) {
      if (!entry.error().isEmpty()) throw Api.bad("第" + entry.row() + "行：" + entry.error());
      rowByIccid.putIfAbsent(entry.iccid().toUpperCase(Locale.ROOT), entry.row());
    }

    args.put("iccids", rowByIccid.keySet());
    var cards = db.rows("SELECT c.id,c.iccid " + ELIGIBLE
        + " AND " + UNASSIGNED + " AND c.iccid IN (:iccids)", args);
    var cardIds = new LinkedHashMap<String, Long>();
    for (var card : cards)
      cardIds.put(card.get("iccid").toString().toUpperCase(Locale.ROOT), Values.id(card, "id"));
    for (var entry : rowByIccid.entrySet()) {
      if (!cardIds.containsKey(entry.getKey()))
        throw Api.bad("第" + entry.getValue() + "行的 ICCID 不在可分配卡片中，请核对后重新导入");
    }
    return Api.ok(Map.of("card_ids", rowByIccid.keySet().stream().map(cardIds::get).toList()));
  }

  @PostMapping("/{id:[0-9]+}/cards")
  @Transactional
  Object assign(@PathVariable long id, @RequestBody Map<String, Object> body) {
    var actor = Actor.current();
    actor.requireClient();
    Values.only(body, Set.of("card_ids"));
    if (!(body.get("card_ids") instanceof java.util.List<?> raw) || raw.isEmpty() || raw.size() > 100)
      throw Api.bad("每次请选择1至100张卡");
    var ids = new TreeSet<Long>();
    for (Object value : raw) ids.add(Values.integer(value, "card_ids", 1, Long.MAX_VALUE));

    var args = new LinkedHashMap<String, Object>(Map.of("pool", id, "agent", actor.id(), "ids", ids));
    db.one("SELECT id FROM agents WHERE id=:agent AND status=1 AND deleted_at IS NULL FOR UPDATE", args);
    usablePool(args, true);
    var cards = db.rows("SELECT c.id,c.agent_pool_id,sc.id customer_card " + ELIGIBLE
        + " AND c.id IN (:ids) AND (" + UNASSIGNED
        + " OR (c.agent_pool_id=:pool AND sc.agent_pool_id=:pool AND c.sharing_type='shared' AND sc.sharing_type='shared'))"
        + " ORDER BY c.id FOR UPDATE", args);
    if (cards.size() != ids.size()) throw Api.conflict("选中卡片中有卡已入其他池、已转出或套餐容量不符，请重新查询");
    int added = 0;
    for (var card : cards) {
      if (card.get("agent_pool_id") != null) continue;
      var update = Map.of("pool", id, "card", Values.id(card, "id"), "customerCard", Values.id(card, "customer_card"));
      db.update("UPDATE cards SET agent_pool_id=:pool,sharing_type='shared',updated_at=NOW(6) WHERE id=:card", update);
      db.update("UPDATE agent_sim_cards SET agent_pool_id=:pool,sharing_type='shared',updated_at=NOW(6) WHERE id=:customerCard", update);
      audit.record(actor, "client_pool_card_add", "cards", Values.id(card, "id"));
      added++;
    }
    if (added > 0) {
      db.update("UPDATE agent_traffic_pools SET total_cards=COALESCE(total_cards,0)+:added,updated_at=NOW(6) WHERE id=:pool",
          Map.of("added", added, "pool", id));
      snapshots.refresh(java.util.List.of(id));
    }
    return Api.ok(Map.of("added", added, "total", ids.size()));
  }
}
