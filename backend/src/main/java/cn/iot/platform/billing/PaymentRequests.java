package cn.iot.platform.billing;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.identity.ClientPolicy;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@Service
@RestController
public class PaymentRequests {
  private final Db db;
  private final ClientPolicy policy;
  private final Audit audit;

  public PaymentRequests(Db db, ClientPolicy policy, Audit audit) {
    this.db = db;
    this.policy = policy;
    this.audit = audit;
  }

  @PostMapping("/api/v1/client/{resource:orders|recharge-orders}/{id}/payment-request")
  @Transactional
  public Object submit(@PathVariable String resource, @PathVariable long id, @RequestBody Map<String,Object> body) {
    if ("orders".equals(resource)) throw Api.conflict("请使用采购订单分笔付款");
    Actor actor = Actor.current();
    policy.requireFinance(actor);
    Values.only(body, Set.of("payment_request_note"));
    String note = Values.text(body, "payment_request_note", 500, true);
    if (note.isBlank()) throw Api.bad("请填写线下付款信息");
    String table = resource.equals("orders") ? "purchase_orders" : "recharge_orders";
    var row = db.one("SELECT payment_status,status,purchase_order_id FROM " + table + " WHERE id=:id AND agent_id=:agent FOR UPDATE", Map.of("id", id, "agent", actor.id()));
    if (row.get("purchase_order_id") != null) throw Api.conflict("订单关联登记请在采购订单中处理");
    if (!"unpaid".equals(row.get("payment_status"))) throw Api.conflict("仅待支付记录可提交付款信息");
    if (Set.of("rejected", "已取消", "已退回").contains(Objects.toString(row.get("status")))) throw Api.conflict("当前状态不能提交付款信息");
    db.update("UPDATE " + table + " SET payment_request_note=:note,payment_requested_at=NOW(6),updated_at=NOW(6) WHERE id=:id", Map.of("note", note, "id", id));
    audit.record(actor, "payment_request", table, id);
    return Api.ok(Map.of("id", id, "payment_status", "unpaid"));
  }
}
