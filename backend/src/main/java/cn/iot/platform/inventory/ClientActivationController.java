package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class ClientActivationController {
  private final Db db;
  private final Audit audit;
  private final CardCustomerDates dates;
  public ClientActivationController(Db db, Audit audit, CardCustomerDates dates) { this.db = db; this.audit = audit; this.dates = dates; }

  @PostMapping("/api/v1/client/cards/{id:[0-9]+}/activate")
  @Transactional
  Object create(@PathVariable long id) {
    var actor = Actor.current(); actor.requireClient();
    var args = new HashMap<String,Object>(); args.put("id", id);
    var card = db.one("SELECT c.id," + AdminCardList.SIM_STATUS + " sim_status,CASE WHEN c.customer_activate_time_manual=1 THEN 1 ELSE 0 END manually_activated,COALESCE(c.current_holder_agent_id,c.agent_id) holder FROM cards c WHERE " + CardScope.visible(actor,args) + " AND c.id=:id FOR UPDATE",args);
    if (!Objects.equals(Objects.toString(card.get("holder")),Long.toString(actor.id()))) throw Api.denied();
    if (!"可测试".equals(card.get("sim_status")) || "1".equals(Objects.toString(card.get("manually_activated"))))
      throw Api.bad("当前卡片状态不支持激活");
    var warnings = dates.manualActivate(id);
    db.update("UPDATE client_activation_requests SET status='handled',handled_at=NOW(6),note='客户端直接激活，自动完成历史申请' WHERE card_id=:id AND status='pending'", Map.of("id",id));
    audit.record(actor,"client_activate","cards",id);
    return Api.ok(Map.of("id",id,"warnings",warnings));
  }

  @GetMapping("/api/v1/admin/cards/activation-requests")
  Object list() {
    Actor.current().require("cards","view");
    return Api.ok(db.rows("SELECT r.id,r.status,r.requested_at,r.handled_at,r.note,c.iccid,c.status card_status,COALESCE(c.customer_open_card_date,sc.allocated_at) customer_open_card_date,c.expire_time,a.name agent_name FROM client_activation_requests r JOIN cards c ON c.id=r.card_id LEFT JOIN agent_sim_cards sc ON sc.iccid=c.iccid JOIN agents a ON a.id=r.agent_id ORDER BY (r.status='pending') DESC,r.id DESC LIMIT 500",Map.of()));
  }

  @PostMapping("/api/v1/admin/cards/activation-requests/{id:[0-9]+}/resolve")
  @Transactional
  Object resolve(@PathVariable long id,@RequestBody Map<String,Object> body) {
    var actor=Actor.current(); actor.require("cards","operate"); actor.require("cards","edit");
    Values.only(body,Set.of("status","note"));
    String status=Values.text(body,"status",16,true), note=Values.text(body,"note",256,false);
    if (!Set.of("handled","rejected").contains(status)) throw Api.bad("处理结果不正确");
    var row=db.one("SELECT r.id,c.status card_status FROM client_activation_requests r JOIN cards c ON c.id=r.card_id WHERE r.id=:id AND r.status='pending' FOR UPDATE",Map.of("id",id));
    if (status.equals("handled") && !Set.of("active","已激活").contains(Objects.toString(row.get("card_status"),""))) throw Api.bad("请先在卡号列表执行客户卡激活，再标记处理完成");
    var args=new HashMap<String,Object>(); args.put("id",id);args.put("status",status);args.put("note",note);args.put("actor",actor.id());
    db.update("UPDATE client_activation_requests SET status=:status,note=:note,handled_by=:actor,handled_at=NOW(6) WHERE id=:id",args);
    audit.record(actor,"resolve_activation_request","client_activation_requests",id);
    return Api.ok(Map.of("id",id));
  }
}
