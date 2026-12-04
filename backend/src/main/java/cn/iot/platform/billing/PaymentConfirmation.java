package cn.iot.platform.billing;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.math.BigDecimal;
import java.util.*;

/** Explicit offline payment declarations, with an immutable history. Never moves wallet funds. */
public record PaymentConfirmation(String status, String note) {
  public static PaymentConfirmation parse(Map<String, Object> body) {
    String status = Values.text(body, "payment_status", 16, true);
    if (!Set.of("paid", "unpaid").contains(status)) throw Api.bad("请手动确认已支付或未支付");
    return new PaymentConfirmation(status, Values.text(body, "payment_note", 500, false));
  }

  public boolean paid() {
    return "paid".equals(status);
  }

  public void save(Db db, Audit audit, Actor actor, String table, long id, BigDecimal amount) {
    if (!Set.of("purchase_orders", "recharge_orders", "monthly_bills", "credit_repayments")
        .contains(table)) throw new IllegalArgumentException("Invalid payment target");
    var args = new HashMap<String, Object>();
    args.put("id", id);
    args.put("status", table.equals("monthly_bills") ? (paid() ? "已支付" : "待支付") : status);
    args.put("note", note);
    args.put("actor", actor.name());
    db.update(
        "UPDATE "
            + table
            + " SET payment_status=:status,payment_note=:note,payment_confirmed_by=:actor,payment_confirmed_at=NOW(6),updated_at=NOW(6)"
            + " WHERE id=:id",
        args);
    var history = new HashMap<String, Object>();
    history.put("target_type", table);
    history.put("target_id", id);
    history.put("amount", amount);
    history.put("payment_status", status);
    history.put("payment_note", note);
    history.put("actor_id", actor.id());
    history.put("actor_type", actor.type());
    history.put("actor_name", actor.name());
    long record = db.insert("payment_confirmations", history);
    audit.record(actor, "payment_confirm", "payment_confirmations", record);
  }

  /** Caller holds the order lock; lock order is always order, then linked receipt. */
  public void order(Db db, Audit audit, Actor actor, Map<String, Object> order) {
    long id = Values.id(order, "id");
    BigDecimal amount = new BigDecimal(order.get("total_amount").toString());
    save(db, audit, actor, "purchase_orders", id, amount);
    // Legacy deducted amounts are accounting history and must not be overwritten by a declaration.
    db.update(
        "UPDATE purchase_orders SET settled_amount=:amount,settled_at=IF(:paid=1,NOW(6),NULL) WHERE"
            + " id=:id AND settlement_status IN ('manual','unconfirmed')",
        Map.of("id", id, "amount", paid() ? amount : BigDecimal.ZERO, "paid", paid() ? 1 : 0));
    for (var bill :
        db.rows(
            "SELECT id FROM monthly_bills WHERE purchase_order_id=:id AND bill_type='prepaid' ORDER"
                + " BY id FOR UPDATE",
            Map.of("id", id))) {
      long billId = Values.id(bill, "id");
      save(db, audit, actor, "monthly_bills", billId, amount);
      db.update("UPDATE monthly_bills SET pay_time=:time WHERE id=:id", nullableTime(billId));
    }
  }

  public Map<String, Object> nullableTime(long id) {
    var args = new HashMap<String, Object>();
    args.put("id", id);
    args.put("time", paid() ? System.currentTimeMillis() / 1000 : null);
    return args;
  }
}
