package cn.iot.platform.billing;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.identity.ClientPolicy;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FinanceService {
  private final Db db;
  private final Audit audit;
  private final ClientPolicy policy;

  public FinanceService(Db db, Audit audit, ClientPolicy policy) {
    this.db = db;
    this.audit = audit;
    this.policy = policy;
  }

  private static BigDecimal amount(Map<String, Object> row, String key) {
    return row.get(key) == null ? BigDecimal.ZERO : new BigDecimal(row.get(key).toString());
  }

  public Map<String, Object> wallet(Actor actor) {
    policy.requireFinance(actor);
    var result =
        new HashMap<>(
            db.one(
                "SELECT"
                    + " id,agent_id,balance,frozen_amount,credit_limit,credit_used,total_recharged,total_withdrawn,total_profit,status,updated_at"
                    + " FROM wallets WHERE agent_id=:id",
                Map.of("id", actor.id())));
    result.put("locked_amount", amount(result, "frozen_amount"));
    result.put(
        "available_balance",
        amount(result, "balance").subtract(amount(result, "frozen_amount")).max(BigDecimal.ZERO));
    result.put(
        "available_credit",
        amount(result, "credit_limit")
            .subtract(amount(result, "credit_used"))
            .max(BigDecimal.ZERO));
    result.put(
        "available",
        amount(result, "balance")
            .add(amount(result, "credit_limit"))
            .subtract(amount(result, "credit_used"))
            .subtract(amount(result, "frozen_amount")));
    return result;
  }

  public Map<String, Object> credit(Actor actor) {
    var wallet = wallet(actor);
    return Map.of(
        "credit_limit",
        wallet.get("credit_limit"),
        "used_credit",
        wallet.get("credit_used"),
        "available_credit",
        wallet.get("available_credit"),
        "overdue_amount",
        BigDecimal.ZERO);
  }

  public Map<String, Object> creditLogs(Actor actor, int page, int size) {
    policy.requireFinance(actor);
    return db.paginate(
        "FROM wallet_logs l JOIN wallets w ON w.id=l.wallet_id WHERE w.agent_id=:agent AND"
            + " l.log_type IN"
            + " ('admin','order_deduct','order_refund','bill_payment','credit_repay')",
        "l.id,l.log_type,l.log_type AS"
            + " type,l.amount,l.balance_before,l.balance_after,l.credit_used_before,l.credit_used_after,l.remark,l.created_at",
        "l.id DESC",
        Map.of("agent", actor.id()),
        page,
        size);
  }

  public Map<String, Object> creditRecords(Actor actor, int page, int size) {
    policy.requireFinance(actor);
    return db.paginate(
        "FROM credit_records WHERE agent_id=:agent",
        "id,credit_limit,push_amount,available_balance,allocator,remarks,created_at,updated_at",
        "id DESC",
        Map.of("agent", actor.id()),
        page,
        size);
  }

  @Transactional
  public Map<String, Object> repayCredit(Actor actor, Map<String, Object> body) {
    policy.requireFinance(actor);
    Values.only(body, Set.of("amount", "request_id"));
    var value = Values.money(body.get("amount"), "amount", false);
    var requestKey = Values.text(body, "request_id", 64, false);
    if (requestKey != null && !requestKey.matches("[a-zA-Z0-9_-]{16,64}"))
      throw Api.bad("请求编号应为16至64位字母、数字、下划线或短横线");
    var wallet =
        db.one(
            "SELECT * FROM wallets WHERE agent_id=:agent FOR UPDATE", Map.of("agent", actor.id()));
    if (requestKey != null) {
      var existing =
          db.rows(
              "SELECT id,amount,balance_after,credit_used_after FROM wallet_logs WHERE"
                  + " wallet_id=:wallet AND request_key=:key",
              Map.of("wallet", wallet.get("id"), "key", requestKey));
      if (!existing.isEmpty()) {
        var log = existing.getFirst();
        if (amount(log, "amount").negate().compareTo(value) != 0
            || log.get("credit_used_after") == null) throw Api.conflict("请求编号已用于另一笔操作，请重新确认");
        return Map.of(
            "log_id",
            log.get("id"),
            "balance",
            log.get("balance_after"),
            "credit_used",
            log.get("credit_used_after"),
            "credit_limit",
            wallet.get("credit_limit"),
            "replayed",
            true);
      }
    }
    if (Values.id(wallet, "status") != 1) throw Api.conflict("钱包已冻结");
    var before = amount(wallet, "balance");
    var used = amount(wallet, "credit_used");
    if (used.compareTo(value) < 0) throw Api.conflict("还款金额超过已用信用额度");
    if (before.subtract(amount(wallet, "frozen_amount")).compareTo(value) < 0)
      throw Api.conflict("可用余额不足，冻结资金不可用于还款");
    var after = before.subtract(value);
    var usedAfter = used.subtract(value);
    db.update(
        "UPDATE wallets SET balance=:balance,credit_used=:used,updated_at=NOW(6) WHERE id=:id",
        Map.of("balance", after, "used", usedAfter, "id", wallet.get("id")));
    var entry = new HashMap<String, Object>();
    entry.put("wallet_id", wallet.get("id"));
    entry.put("amount", value.negate());
    entry.put("balance_before", before);
    entry.put("balance_after", after);
    entry.put("credit_used_before", used);
    entry.put("credit_used_after", usedAfter);
    entry.put("log_type", "credit_repay");
    entry.put("request_key", requestKey);
    entry.put("remark", "信用额度还款: ¥" + value.toPlainString());
    long log = db.insert("wallet_logs", entry);
    audit.record(actor, "repay", "wallet_logs", log);
    return Map.of(
        "log_id",
        log,
        "balance",
        after,
        "credit_used",
        usedAfter,
        "credit_limit",
        wallet.get("credit_limit"),
        "replayed",
        false);
  }

  public Map<String, Object> recharges(
      Actor actor, int page, int size, String status, String tradeNo) {
    var args = new HashMap<String, Object>();
    String from = "FROM recharge_orders r WHERE 1=1";
    if (actor.admin()) actor.require("recharge-orders", "view");
    else {
      policy.requireFinance(actor);
      from += " AND r.agent_id=:agent";
      args.put("agent", actor.id());
    }
    if (status != null && !status.isBlank()) {
      if (!Set.of("pending", "approved", "rejected").contains(status)) throw Api.bad("状态不正确");
      from += " AND r.status=:status";
      args.put("status", status);
    }
    if (tradeNo != null && !tradeNo.isBlank()) {
      from += " AND r.trade_no LIKE :trade";
      args.put("trade", "%" + tradeNo + "%");
    }
    return db.paginate(from, "r.*", "r.id DESC", args, page, size);
  }

  @Transactional
  public Map<String, Object> submit(Actor actor, Map<String, Object> body) {
    policy.requireFinance(actor);
    Values.only(body, Set.of("amount_type", "amount", "voucher_url", "promised_time"));
    var amount = Values.money(body.get("amount"), "amount", false);
    String type = Values.text(body, "amount_type", 20, true);
    if (!Set.of("bank_transfer", "alipay", "wechat").contains(type)) throw Api.bad("充值方式不正确");
    String tradeNo =
        "CZ"
            + LocalDateTime.now(ZoneId.of("Asia/Shanghai"))
                .format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
            + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    var data = new HashMap<String, Object>();
    data.put("agent_id", actor.id());
    data.put("trade_no", tradeNo);
    data.put("amount_type", type);
    data.put("amount", amount);
    data.put("agent_name", actor.name());
    data.put("creator_name", actor.name());
    data.put("status", "pending");
    data.put("voucher_url", Values.text(body, "voucher_url", 500, false));
    String promised = Values.text(body, "promised_time", 50, false);
    if (promised != null && !promised.isBlank()) {
      try {
        data.put("promised_time", LocalDateTime.parse(promised.replace(' ', 'T')));
      } catch (Exception e) {
        throw Api.bad("承诺到账时间格式不正确");
      }
    }
    long id = db.insert("recharge_orders", data);
    audit.record(actor, "submit", "recharge_orders", id);
    return db.one(
        "SELECT id,trade_no,amount,amount_type,status,created_at FROM recharge_orders WHERE id=:id",
        Map.of("id", id));
  }

  @Transactional
  public Map<String, Object> approve(Actor actor, long id) {
    actor.require("recharge-orders", "operate");
    // Order first, then wallet: every approval uses the same locking order.
    var order = db.one("SELECT * FROM recharge_orders WHERE id=:id FOR UPDATE", Map.of("id", id));
    if (!"pending".equals(order.get("status"))) throw Api.conflict("该充值申请已经处理，请刷新列表");
    long agent = Values.id(order, "agent_id");
    db.one(
        "SELECT id FROM agents WHERE id=:id AND deleted_at IS NULL AND status=1",
        Map.of("id", agent));
    db.update(
        "INSERT INTO wallets (agent_id) VALUES (:agent) ON DUPLICATE KEY UPDATE"
            + " agent_id=VALUES(agent_id)",
        Map.of("agent", agent));
    var wallet =
        db.one("SELECT * FROM wallets WHERE agent_id=:agent FOR UPDATE", Map.of("agent", agent));
    if (Values.id(wallet, "status") != 1) throw Api.conflict("钱包已冻结");
    var value = amount(order, "amount");
    if (value.signum() <= 0) throw Api.conflict("充值金额不正确");
    var before = amount(wallet, "balance");
    if (db.update(
            "UPDATE recharge_orders SET"
                + " status='approved',approver_id=:actor,approved_at=NOW(6),updated_at=NOW(6) WHERE"
                + " id=:id AND status='pending'",
            Map.of("id", id, "actor", actor.id()))
        != 1) throw Api.conflict("充值申请已被其他人处理");
    db.update(
        "UPDATE wallets SET"
            + " balance=balance+:amount,total_recharged=COALESCE(total_recharged,0)+:amount,updated_at=NOW(6)"
            + " WHERE id=:id",
        Map.of("amount", value, "id", wallet.get("id")));
    var after =
        amount(
            db.one("SELECT balance FROM wallets WHERE id=:id", Map.of("id", wallet.get("id"))),
            "balance");
    db.insert(
        "wallet_logs",
        Map.of(
            "wallet_id",
            wallet.get("id"),
            "amount",
            value,
            "balance_before",
            before,
            "balance_after",
            after,
            "log_type",
            "recharge",
            "ref_id",
            id,
            "remark",
            "充值审批通过: " + order.get("trade_no")));
    audit.record(actor, "approve", "recharge_orders", id);
    return Map.of(
        "id", id, "trade_no", order.get("trade_no"), "status", "approved", "balance", after);
  }

  @Transactional
  public void reject(Actor actor, long id, String reason) {
    actor.require("recharge-orders", "operate");
    if (reason == null || reason.trim().isEmpty() || reason.trim().length() > 500)
      throw Api.bad("请填写1至500字的驳回原因");
    db.one("SELECT id FROM recharge_orders WHERE id=:id", Map.of("id", id));
    if (db.update(
            "UPDATE recharge_orders SET"
                + " status='rejected',remark=:reason,approver_id=:actor,approved_at=NOW(6),updated_at=NOW(6)"
                + " WHERE id=:id AND status='pending'",
            Map.of("id", id, "reason", reason.trim(), "actor", actor.id()))
        != 1) throw Api.conflict("充值申请已被处理");
    audit.record(actor, "reject", "recharge_orders", id);
  }

  @Transactional
  public Map<String, Object> payBill(Actor actor, long id) {
    policy.requireFinance(actor);
    var bill =
        db.one(
            "SELECT * FROM monthly_bills WHERE id=:id AND agent_id=:agent FOR UPDATE",
            Map.of("id", id, "agent", actor.id()));
    if (!Set.of("已出", "欠费").contains(Objects.toString(bill.get("bill_status"), ""))
        || !"待支付".equals(bill.get("payment_status"))
        || "prepaid".equals(bill.get("bill_type"))) throw Api.conflict("该账单当前不可支付");
    var value = amount(bill, "total_amount");
    if (value.signum() <= 0) throw Api.conflict("账单金额为0，无需支付");
    var wallet =
        db.one(
            "SELECT * FROM wallets WHERE agent_id=:agent FOR UPDATE", Map.of("agent", actor.id()));
    if (Values.id(wallet, "status") != 1) throw Api.conflict("钱包已冻结");
    var before = amount(wallet, "balance");
    var frozen = amount(wallet, "frozen_amount");
    var cardFee = amount(bill, "postpaid_card_fee");
    if (cardFee.compareTo(frozen) > 0) throw Api.conflict("账单卡板费与冻结金额不一致，请联系管理员核对");
    // An unrelated bill must never release the locks owned by newly delivered orders.
    var protectedFees =
        amount(
            db.one(
                "SELECT COALESCE(SUM(postpaid_card_reserved),0) fees FROM purchase_orders"
                    + " WHERE agent_id=:agent AND postpaid_card_reserved>0"
                    + " AND (card_fee_bill_id IS NULL OR card_fee_bill_id<>:bill)",
                Map.of("agent", actor.id(), "bill", id)),
            "fees");
    if (cardFee.compareTo(frozen.subtract(protectedFees)) > 0)
      throw Api.conflict("该账单尚未关联对应订单卡板费，不能释放其他订单冻结资金");
    var available = before.subtract(frozen.subtract(cardFee)).max(BigDecimal.ZERO);
    var fromBalance = available.min(value);
    var fromCredit = value.subtract(fromBalance);
    if (amount(wallet, "credit_limit").subtract(amount(wallet, "credit_used")).compareTo(fromCredit)
        < 0) throw new Api.Failure(409, 4001, "可用余额与信用额度不足");
    if (db.update(
            "UPDATE monthly_bills SET"
                + " payment_status='已支付',bill_status='已出',pay_time=:time,updated_at=NOW(6) WHERE"
                + " id=:id AND payment_status='待支付'",
            Map.of("id", id, "time", Instant.now().getEpochSecond()))
        != 1) throw Api.conflict("该账单已支付");
    db.update(
        "UPDATE wallets SET"
            + " balance=balance-:balance,credit_used=credit_used+:credit,frozen_amount=frozen_amount-:cardFee,updated_at=NOW(6)"
            + " WHERE id=:id",
        Map.of(
            "id",
            wallet.get("id"),
            "balance",
            fromBalance,
            "credit",
            fromCredit,
            "cardFee",
            cardFee));
    if (cardFee.signum() > 0)
      db.update(
          "UPDATE purchase_orders p SET"
              + " p.card_fee_deducted=1,p.settled_amount=p.settled_amount+p.postpaid_card_reserved,"
              + " p.postpaid_card_reserved=0,p.settlement_status='postpaid_card_settled',p.updated_at=NOW(6)"
              + " WHERE p.agent_id=:agent AND p.card_fee_bill_id=:bill AND p.status='已完成' AND"
              + " p.card_fee_deducted=0 AND EXISTS(SELECT 1 FROM order_items i WHERE"
              + " i.order_id=p.id AND i.billing_mode='after_pay')",
          Map.of("agent", actor.id(), "bill", id));
    db.insert(
        "wallet_logs",
        Map.of(
            "wallet_id",
            wallet.get("id"),
            "amount",
            value.negate(),
            "balance_before",
            before,
            "balance_after",
            before.subtract(fromBalance),
            "log_type",
            "bill_payment",
            "ref_id",
            id,
            "remark",
            "月账单支付 " + bill.get("bill_month") + "，余额 " + fromBalance + "，信用 " + fromCredit));
    audit.record(actor, "pay", "monthly_bills", id);
    return Map.of(
        "bill_id",
        id,
        "payment_status",
        "已支付",
        "deduct_balance",
        fromBalance,
        "deduct_credit",
        fromCredit);
  }
}
