package cn.iot.platform.orders;

import cn.iot.platform.billing.PaymentConfirmation;
import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Legacy admin/orders.py manual order registration; client checkout remains a separate operation.
 */
@Service
public class AdminOrders {
  private final Db db;
  private final Audit audit;

  public AdminOrders(Db db, Audit audit) {
    this.db = db;
    this.audit = audit;
  }

  public Object options(Actor actor) {
    actor.require("orders", "view");
    actor.require("orders", "create");
    return Api.ok(
        Map.of(
            "agents",
            db.rows(
                "SELECT id,name FROM agents WHERE status=1 AND deleted_at IS NULL ORDER BY name,id",
                Map.of())));
  }

  @Transactional
  public Object create(Actor actor, Map<String, Object> body) {
    actor.require("orders", "view");
    actor.require("orders", "create");
    Values.only(
        body,
        Set.of(
            "agent_id",
            "order_no",
            "total_quantity",
            "total_amount",
            "delivery_method",
            "express_company",
            "tracking_no",
            "remarks",
            "payment_status",
            "payment_note"));
    var payment = PaymentConfirmation.parse(body);
    if (!"unpaid".equals(payment.status())) throw Api.bad("新订单请先登记为待支付，再通过付款记录确认收款");
    long agent = Values.integer(body.get("agent_id"), "客户", 1, Long.MAX_VALUE);
    var customer = db.one(
        "SELECT manager_id FROM agents WHERE id=:id AND status=1 AND deleted_at IS NULL FOR SHARE",
        Map.of("id", agent));
    if (body.get("order_no") != null && !body.get("order_no").toString().isBlank())
      throw Api.bad("订单编号由系统自动生成");
    String number = db.nextBusinessNumber("XS");
    String delivery = Values.text(body, "delivery_method", 100, true);
    if (!Set.of("商家邮寄", "自提").contains(delivery)) throw Api.bad("请选择配送方式");
    var data = new HashMap<String, Object>();
    data.put("agent_id", agent);
    data.put("sales_person_id", customer.get("manager_id"));
    data.put("order_no", number);
    data.put("total_quantity", Values.integer(body.get("total_quantity"), "总张数", 1, 999999));
    data.put("total_amount", Values.money(body.get("total_amount"), "总金额", false));
    data.put("delivery_method", delivery);
    for (String k : List.of("express_company", "tracking_no", "remarks"))
      data.put(k, Values.text(body, k, k.equals("remarks") ? 500 : 100, false));
    data.put("status", "待审核");
    // Manual records do not claim ownership of any wallet lock and cannot trigger deductions.
    data.put("reserved_amount", 0);
    data.put("auto_deduct", 0);
    long id = db.insert("purchase_orders", data);
    audit.record(actor, "manual_order_create", "purchase_orders", id);
    return Api.ok(Map.of("id", id, "order_no", number));
  }
}
