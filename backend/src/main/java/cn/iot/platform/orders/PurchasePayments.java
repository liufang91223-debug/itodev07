package cn.iot.platform.orders;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Offline declarations and confirmations; no wallet or online funds are moved. */
@Service
@RestController
public class PurchasePayments {
  private final Db db;
  private final Audit audit;
  private final ClientPolicy policy;
  public PurchasePayments(Db db, Audit audit, ClientPolicy policy) {
    this.db=db; this.audit=audit; this.policy=policy;
  }
  private Map<String,Object> lock(Actor actor,long id,boolean adminOnly) {
    if(actor.admin()) { actor.require("orders","view"); actor.require("orders","operate"); }
    else { if(adminOnly) throw Api.denied(); policy.requireFinance(actor); }
    return db.one("SELECT * FROM purchase_orders WHERE id=:id"+(actor.admin()?"":" AND agent_id=:agent")+" FOR UPDATE",Map.of("id",id,"agent",actor.id()));
  }
  private BigDecimal total(long id,String sql) {
    Object value=db.one(sql,Map.of("id",id)).get("amount");
    return value==null?BigDecimal.ZERO:new BigDecimal(value.toString());
  }
  public BigDecimal confirmed(long id) {
    return total(id,"SELECT COALESCE(SUM(amount),0) amount FROM purchase_payment_installments WHERE order_id=:id AND status='confirmed'")
        .subtract(total(id,"SELECT COALESCE(SUM(amount),0) amount FROM purchase_payment_refunds WHERE order_id=:id"));
  }
  public boolean pending(long id) {
    return db.count("SELECT COUNT(*) FROM purchase_payment_installments WHERE order_id=:id AND status='pending'",Map.of("id",id))>0;
  }
  private void payable(Map<String,Object> order) {
    String status=Objects.toString(order.get("payment_status"),"");
    if(!Set.of("unpaid","deferred","partial").contains(status)) throw Api.conflict("当前支付状态不允许付款");
    if(Set.of("已取消","已退回").contains(Objects.toString(order.get("status"),""))) throw Api.conflict("订单已关闭，不能付款");
    if(pending(Values.id(order,"id"))) throw Api.conflict("已有付款等待确认，请先确认或驳回");
  }
  private void update(long id,String status,BigDecimal confirmed) {
    var params=new HashMap<String,Object>();
    params.put("id",id); params.put("status",status); params.put("amount",confirmed);
    db.update("UPDATE purchase_orders SET payment_status=:status,settled_amount=:amount,settled_at=IF(:status='paid',NOW(6),NULL),updated_at=NOW(6) WHERE id=:id",params);
    db.update("UPDATE recharge_orders SET payment_status=:status,updated_at=NOW(6) WHERE purchase_order_id=:id",params);
    db.update("UPDATE monthly_bills SET payment_status=IF(:status='paid','已支付','待支付'),pay_time=IF(:status='paid',UNIX_TIMESTAMP(),NULL),updated_at=NOW(6) WHERE purchase_order_id=:id AND bill_type='prepaid'",params);
  }
  @PostMapping({"/api/v1/admin/orders/{id}/payment-submissions","/api/v1/client/orders/{id}/payment-submissions"})
  @Transactional
  public Object submit(@PathVariable long id,@RequestBody Map<String,Object> body) {
    Actor actor=Actor.current(); var order=lock(actor,id,false);
    Values.only(body,Set.of("amount","note","request_key"));
    String key=Values.text(body,"request_key",64,true);
    if(!key.matches("[a-zA-Z0-9_-]{16,64}")) throw Api.bad("付款请求编号不正确");
    var existing=db.rows("SELECT id,amount,note FROM purchase_payment_installments WHERE order_id=:id AND request_key=:key",Map.of("id",id,"key",key));
    BigDecimal amount=Values.money(body.get("amount"),"付款金额",false);
    String note=Values.text(body,"note",500,false);
    if(!existing.isEmpty()) {
      var old=existing.getFirst();
      if(new BigDecimal(old.get("amount").toString()).compareTo(amount)!=0 || !Objects.equals(old.get("note"),note)) throw Api.conflict("付款请求编号已用于其他付款");
      return Api.ok(Map.of("id",old.get("id"),"idempotent",true));
    }
    payable(order); BigDecimal paid=confirmed(id), total=new BigDecimal(order.get("total_amount").toString());
    if(amount.compareTo(total.subtract(paid))>0) throw Api.bad("付款金额不能超过订单剩余应付金额");
    var data=new HashMap<String,Object>(); data.put("order_id",id);data.put("amount",amount);data.put("status","pending");data.put("request_key",key);data.put("note",note);data.put("previous_status",order.get("payment_status"));data.put("submitted_by",actor.id());data.put("submitted_by_type",actor.type());data.put("submitted_by_name",actor.name());
    long payment=db.insert("purchase_payment_installments",data);
    String state=paid.add(amount).compareTo(total)==0?"pending_confirm":"partial";
    update(id,state,paid); audit.record(actor,"purchase_payment_submit","purchase_orders",id);
    return Api.ok(Map.of("id",payment,"payment_status",state,"idempotent",false));
  }
  @PostMapping({"/api/v1/admin/orders/{id}/payment-deferral","/api/v1/client/orders/{id}/payment-deferral"})
  @Transactional
  public Object defer(@PathVariable long id,@RequestBody Map<String,Object> body) {
    Actor actor=Actor.current(); var order=lock(actor,id,false); Values.only(body,Set.of("days")); payable(order);
    long days=Values.integer(body.get("days"),"延期天数",1,3650);
    LocalDate due=LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(days);
    BigDecimal paid=confirmed(id), remaining=new BigDecimal(order.get("total_amount").toString()).subtract(paid);
    if(remaining.signum()<=0) throw Api.conflict("订单没有待付金额");
    var receipt=new HashMap<String,Object>();
    receipt.put("agent_id",order.get("agent_id"));receipt.put("trade_no",db.nextBusinessNumber("SK"));receipt.put("amount_type","deferred");receipt.put("amount",remaining);receipt.put("status","pending");receipt.put("payment_status","deferred");receipt.put("purchase_order_id",id);receipt.put("promised_time",due.atStartOfDay());receipt.put("creator_name",actor.name());
    long receiptId=db.insert("recharge_orders",receipt);
    db.update("UPDATE purchase_orders SET payment_due_date=:due,payment_deferred_days=:days WHERE id=:id",Map.of("due",due,"days",days,"id",id));
    update(id,"deferred",paid);audit.record(actor,"purchase_payment_defer","purchase_orders",id);
    return Api.ok(Map.of("id",receiptId,"payment_status","deferred","due_date",due.toString()));
  }
  @PostMapping("/api/v1/admin/orders/{id}/payment-submissions/{paymentId}/{decision:confirm|reject}")
  @Transactional
  public Object decide(@PathVariable long id,@PathVariable long paymentId,@PathVariable String decision,@RequestBody Map<String,Object> body) {
    Actor actor=Actor.current(); var order=lock(actor,id,true); Values.only(body,Set.of("reason"));
    var entry=db.one("SELECT * FROM purchase_payment_installments WHERE id=:payment AND order_id=:id FOR UPDATE",Map.of("payment",paymentId,"id",id));
    if(!"pending".equals(entry.get("status"))) throw Api.conflict("该笔付款已经处理");
    var args=new HashMap<String,Object>(); args.put("id",paymentId);args.put("actor",actor.id());args.put("name",actor.name());
    String status;
    if("reject".equals(decision)) {
      args.put("reason",Values.text(body,"reason",500,true));
      db.update("UPDATE purchase_payment_installments SET status='rejected',rejection_reason=:reason,confirmed_by=:actor,confirmed_by_name=:name,confirmed_at=NOW(6),updated_at=NOW(6) WHERE id=:id",args);
      status=Objects.toString(entry.get("previous_status"),"");
    } else {
      db.update("UPDATE purchase_payment_installments SET status='confirmed',confirmed_by=:actor,confirmed_by_name=:name,confirmed_at=NOW(6),updated_at=NOW(6) WHERE id=:id",args);
      status=confirmed(id).compareTo(new BigDecimal(order.get("total_amount").toString()))==0?"paid":"partial";
    }
    update(id,status,confirmed(id));audit.record(actor,"purchase_payment_"+decision,"purchase_orders",id);
    return Api.ok(Map.of("payment_status",status));
  }
}
