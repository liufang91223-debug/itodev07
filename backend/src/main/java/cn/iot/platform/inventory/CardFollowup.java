package cn.iot.platform.inventory;

import cn.iot.platform.carrier.CardListActions;
import cn.iot.platform.common.Api;
import cn.iot.platform.common.Db;
import cn.iot.platform.common.Values;
import cn.iot.platform.identity.Actor;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@Service
@RestController
@RequestMapping("/api/v1/admin/cards/followup")
public class CardFollowup {
  private static final String START = "COALESCE(c.status_changed_at,c.expire_time)";
  private static final String CURRENT = "c.deleted_at IS NULL AND c.status IN ('pre_cancelled','预销户') AND ";
  private final Db db;
  private final CardListActions actions;
  private final boolean enabled;

  public CardFollowup(Db db, CardListActions actions,
      @Value("${carrier.scheduler-enabled:true}") boolean enabled) {
    this.db = db;
    this.actions = actions;
    this.enabled = enabled;
  }

  @Scheduled(cron = "${carrier.pre-cancel-cron:0 0 7 * * *}", zone = "Asia/Shanghai")
  @Transactional
  public void generateRequests() {
    if (!enabled) return;
    var cutoff = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).minusMonths(3);
    int created = db.update("""
        INSERT IGNORE INTO card_cancel_requests(card_id,precancel_started_at)
        SELECT c.id, """ + START + " FROM cards c WHERE " + CURRENT + START + " <= :cutoff",
        Map.of("cutoff",cutoff));
    if (created > 0)
      db.insert("notifications",Map.of("target_type","admin","target_id",0,
          "notify_type","pre_cancelled_matured","content",
          created+" 张卡预销户已满三个月，已生成待确认销卡申请，请到销卡管理核对并处理。"));
  }

  @GetMapping("/requests")
  public Object requests(@RequestParam(defaultValue="1") int page,
      @RequestParam(defaultValue="pending") String status) {
    Actor.current().require("cards","view");
    if (page < 1 || !java.util.Set.of("pending","done","rejected").contains(status))
      throw Api.bad("页码或申请状态无效");
    var args = Map.of("status",status,"offset",(page-1L)*30);
    String from = " FROM card_cancel_requests r JOIN cards c ON c.id=r.card_id WHERE r.status=:status";
    if ("pending".equals(status)) from += " AND "+CURRENT+START+"=r.precancel_started_at";
    return Api.ok(Map.of("items",db.rows("""
        SELECT r.*,c.iccid,c.msisdn,c.status card_status
        """ + from+" ORDER BY r.id DESC LIMIT 30 OFFSET :offset",args),
        "total",db.count("SELECT COUNT(*)"+from,args)));
  }

  @PostMapping("/requests/{id}/{decision:approve|reject}")
  @Transactional
  public Object decide(@PathVariable long id, @PathVariable String decision) {
    var actor = Actor.current();
    actor.require("cards","edit");
    actor.require("cards","operate");
    var args = Map.of("id",id);
    var request = db.one("SELECT * FROM card_cancel_requests WHERE id=:id FOR UPDATE",args);
    String target = "approve".equals(decision) ? "done" : "rejected";
    if (target.equals(request.get("status"))) return Api.ok(Map.of("id",id));
    if (!"pending".equals(request.get("status"))) throw Api.conflict("这条销卡申请已经处理");
    long card = Values.id(request,"card_id");
    if ("done".equals(target)) {
      if (db.rows("SELECT c.id FROM cards c WHERE c.id=:card AND "+CURRENT+START+"=:started FOR UPDATE",
          Map.of("card",card,"started",request.get("precancel_started_at"))).isEmpty())
        throw Api.conflict("卡片已离开申请时的预销户状态，请刷新列表");
      actions.completeCancellationRequest(actor,card);
    }
    db.update("UPDATE card_cancel_requests SET status=:status,processed_by=:actor,processed_at=NOW(6) WHERE id=:id",
        Map.of("status",target,"actor",actor.id(),"id",id));
    return Api.ok(Map.of("id",id));
  }

  private static final String NOTICES = """
      FROM notifications n
      WHERE n.target_type='admin' AND n.target_id=0
        AND n.notify_type IN ('carrier_status_missing','pre_cancelled_matured')
      """;

  @GetMapping("/notifications")
  public Object notifications(@RequestParam(defaultValue="1") int page) {
    var actor = Actor.current();
    actor.require("cards","view");
    if (page < 1) throw Api.bad("页码无效");
    var args = Map.of("offset",(page-1L)*30,"actor",actor.id());
    return Api.ok(Map.of("items",db.rows("""
        SELECT n.*,EXISTS(SELECT 1 FROM admin_notification_reads r
          WHERE r.notification_id=n.id AND r.admin_id=:actor) AS read_by_me
        """+NOTICES+" ORDER BY n.id DESC LIMIT 30 OFFSET :offset",args),
        "total",db.count("SELECT COUNT(*) "+NOTICES,args)));
  }

  @PostMapping("/notifications/{id}/read")
  public Object read(@PathVariable long id) {
    var actor = Actor.current();
    actor.require("cards","view");
    db.update("INSERT IGNORE INTO admin_notification_reads(notification_id,admin_id) SELECT n.id,:actor "
        +NOTICES+" AND n.id=:id",Map.of("id",id,"actor",actor.id()));
    return Api.ok(Map.of("id",id));
  }
}
