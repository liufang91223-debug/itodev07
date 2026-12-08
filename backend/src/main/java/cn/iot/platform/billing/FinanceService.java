package cn.iot.platform.billing;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.identity.ClientPolicy;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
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
    result.put(
        "repayments",
        db.rows(
            "SELECT * FROM credit_repayments WHERE agent_id=:agent ORDER BY id DESC LIMIT 100",
            Map.of("agent", actor.id())));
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

  public Map<String, Object> creditLogs(Actor actor, int page, int size) { return creditLogs(actor, page, size, Map.of()); }
  public Map<String, Object> creditLogs(Actor actor, int page, int size, Map<String, String> filters) {
    policy.requireFinance(actor);
    var args = new HashMap<String, Object>(); args.put("agent", actor.id());
    var f = new ListFilters(filters, args).like("business_no", "COALESCE(l.business_no,CAST(l.id AS CHAR))").like("remark", "l.remark");
    return db.paginate(
        "FROM wallet_logs l JOIN wallets w ON w.id=l.wallet_id WHERE w.agent_id=:agent AND"
            + " l.log_type IN"
            + " ('admin','order_deduct','order_refund','bill_payment','credit_repay')" + f,
        "l.id,COALESCE(l.business_no,CAST(l.id AS CHAR)) business_no,l.log_type,l.log_type AS"
            + " type,l.amount,l.balance_before,l.balance_after,l.credit_used_before,l.credit_used_after,l.remark,l.created_at",
        "l.id DESC",
        args,
        page,
        size);
  }

  public Map<String, Object> creditRecords(Actor actor, int page, int size) { return creditRecords(actor, page, size, Map.of()); }
  public Map<String, Object> creditRecords(Actor actor, int page, int size, Map<String, String> filters) {
    policy.requireFinance(actor);
    var args = new HashMap<String, Object>(); args.put("agent", actor.id());
    var f = new ListFilters(filters, args).like("allocator", "allocator").like("remarks", "remarks");
    return db.paginate(
        "FROM credit_records WHERE agent_id=:agent" + f,
        "id,credit_limit,push_amount,available_balance,allocator,remarks,created_at,updated_at",
        "id DESC",
        args,
        page,
        size);
  }

  @Transactional
  public Map<String, Object> repayCredit(Actor actor, Map<String, Object> body) {
    policy.requireFinance(actor);
    Values.only(body, Set.of("amount", "request_id", "payment_status", "payment_note"));
    var value = Values.money(body.get("amount"), "amount", false);
    var payment = PaymentConfirmation.parse(body);
    var requestKey = Values.text(body, "request_id", 64, true);
    if (!requestKey.matches("[a-zA-Z0-9_-]{16,64}")) throw Api.bad("请求编号应为16至64位字母、数字、下划线或短横线");
    db.one("SELECT id FROM agents WHERE id=:id FOR UPDATE", Map.of("id", actor.id()));
    var existing =
        db.rows(
            "SELECT * FROM credit_repayments WHERE agent_id=:agent AND request_key=:key FOR UPDATE",
            Map.of("agent", actor.id(), "key", requestKey));
    if (!existing.isEmpty()) {
      var row = new HashMap<>(existing.getFirst());
      if (amount(row, "amount").compareTo(value) != 0
          || !payment.status().equals(row.get("request_status"))
          || !Objects.equals(payment.note(), row.get("request_note")))
        throw Api.conflict("请求编号已用于另一笔还款，请重新确认");
      row.put("replayed", true);
      return row;
    }
    // Keep retries of a previously completed legacy debit from creating a second repayment.
    if (db.count(
            "SELECT COUNT(*) FROM wallet_logs l JOIN wallets w ON w.id=l.wallet_id WHERE"
                + " w.agent_id=:agent AND l.request_key=:key",
            Map.of("agent", actor.id(), "key", requestKey))
        > 0) throw Api.conflict("该请求已在历史还款中处理，请刷新记录");
    var wallet =
        db.one(
            "SELECT * FROM wallets WHERE agent_id=:agent FOR UPDATE", Map.of("agent", actor.id()));
    if (amount(wallet, "credit_used").compareTo(value) < 0) throw Api.conflict("还款金额超过历史已用信用额度");
    var data = new HashMap<String, Object>();
    data.put("agent_id", actor.id());
    data.put("amount", value);
    data.put("request_key", requestKey);
    data.put("request_status", payment.status());
    data.put("request_note", payment.note());
    long id = db.insert("credit_repayments", data);
    applyRepayment(actor, id, value, payment, wallet, false);
    var result =
        new HashMap<>(db.one("SELECT * FROM credit_repayments WHERE id=:id", Map.of("id", id)));
    result.put("replayed", false);
    return result;
  }

  @Transactional
  public Map<String, Object> confirmRepayment(Actor actor, long id, Map<String, Object> body) {
    policy.requireFinance(actor);
    Values.only(body, Set.of("payment_status", "payment_note"));
    var payment = PaymentConfirmation.parse(body);
    var repayment =
        db.one(
            "SELECT * FROM credit_repayments WHERE id=:id AND agent_id=:agent FOR UPDATE",
            Map.of("id", id, "agent", actor.id()));
    var wallet =
        db.one(
            "SELECT * FROM wallets WHERE agent_id=:agent FOR UPDATE", Map.of("agent", actor.id()));
    applyRepayment(
        actor,
        id,
        amount(repayment, "amount"),
        payment,
        wallet,
        "paid".equals(repayment.get("payment_status")));
    return db.one("SELECT * FROM credit_repayments WHERE id=:id", Map.of("id", id));
  }

  private void applyRepayment(
      Actor actor,
      long id,
      BigDecimal value,
      PaymentConfirmation payment,
      Map<String, Object> wallet,
      boolean alreadyPaid) {
    if (alreadyPaid && !payment.paid()) throw Api.conflict("已确认的历史信用还款不能撤回，请保留原记录并联系财务更正");
    if (payment.paid() && !alreadyPaid) {
      var used = amount(wallet, "credit_used");
      if (used.compareTo(value) < 0) throw Api.conflict("还款金额超过当前历史欠款，请重新核对");
      db.update(
          "UPDATE wallets SET credit_used=credit_used-:amount,updated_at=NOW(6) WHERE id=:id",
          Map.of("amount", value, "id", wallet.get("id")));
      var log = new HashMap<String, Object>();
      log.put("wallet_id", wallet.get("id"));
      log.put("amount", BigDecimal.ZERO);
      log.put("balance_before", amount(wallet, "balance"));
      log.put("balance_after", amount(wallet, "balance"));
      log.put("credit_used_before", used);
      log.put("credit_used_after", used.subtract(value));
      log.put("log_type", "credit_repay");
      log.put("ref_id", id);
      log.put("remark", "线下还款人工确认 ¥" + value + "；钱包余额不扣款");
      db.insert("wallet_logs", log);
    }
    payment.save(db, audit, actor, "credit_repayments", id, value);
  }

  public Map<String, Object> recharges(
      Actor actor, int page, int size, String status, String tradeNo) {
    return recharges(actor,page,size,status,tradeNo,Map.of());
  }

  public Map<String,Object> recharges(Actor actor,int page,int size,String status,String tradeNo,Map<String,String> filters) {
    var args = new HashMap<String, Object>();
    String from = "FROM recharge_orders r LEFT JOIN agents a ON a.id=r.agent_id WHERE 1=1";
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
    var f = new ListFilters(filters,args);
    f.equal("agent_id","r.agent_id").equal("amount_type","r.amount_type").dates("from_date","to_date","r.created_at");
    if ("__empty__".equals(f.value("payment_status"))) from += " AND (r.payment_status IS NULL OR r.payment_status='')";
    else f.equal("payment_status","r.payment_status");
    return db.paginate(from+f, "r.*,a.name agent_name, (SELECT v.file_name FROM recharge_payment_vouchers v WHERE v.recharge_order_id=r.id) voucher_file_name", "r.id DESC", args, page, size);
  }

  @Transactional
  public Map<String, Object> submit(Actor actor, Map<String, Object> body) {
    policy.requireFinance(actor);
    Values.only(
        body,
        Set.of(
            "amount_type",
            "amount",
            "voucher_url",
            "promised_time",
            "payment_status",
            "payment_note"));
    return saveRegistration(actor, body, null, null);
  }

  @Transactional
  public Map<String, Object> submitWithVoucher(
      Actor actor, String amount, String type, String note, MultipartFile voucher) {
    policy.requireFinance(actor);
    String registrationNote = Values.text(Map.of("registration_note", note), "registration_note", 500, false);
    var body = Map.<String, Object>of("amount", amount, "amount_type", type, "payment_status", "unpaid");
    return saveRegistration(actor, body, registrationNote, readVoucher(voucher));
  }

  private Map<String, Object> readVoucher(MultipartFile voucher) {
    if (voucher == null) return null;
    if (voucher.isEmpty() || voucher.getSize() > 5 * 1024 * 1024)
      throw Api.bad("付款凭证须为非空文件，且不超过 5 MB");
    String name = Objects.toString(voucher.getOriginalFilename(), "").replace('\\', '/');
    name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").strip();
    if (name.isEmpty() || name.length() > 255) throw Api.bad("付款凭证文件名不正确");
    byte[] content;
    try {
      content = voucher.getBytes();
    } catch (IOException e) {
      throw Api.bad("无法读取付款凭证，请重新选择文件");
    }
    String header = new String(content, 0, Math.min(content.length, 12), StandardCharsets.ISO_8859_1);
    String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    String contentType = switch (extension) {
      case "pdf" -> header.startsWith("%PDF-") ? "application/pdf" : null;
      case "png" -> header.startsWith("\u0089PNG\r\n\u001a\n") ? "image/png" : null;
      case "jpg", "jpeg" -> header.startsWith("ÿØÿ") ? "image/jpeg" : null;
      case "gif" -> header.startsWith("GIF87a") || header.startsWith("GIF89a") ? "image/gif" : null;
      case "webp" -> header.startsWith("RIFF") && header.startsWith("WEBP", 8) ? "image/webp" : null;
      default -> null;
    };
    if (contentType == null) throw Api.bad("付款凭证仅支持 PDF、PNG、JPG、GIF 或 WebP 文件");
    return Map.of("file_name", name, "content_type", contentType, "file_content", content);
  }

  private Map<String, Object> saveRegistration(
      Actor actor, Map<String, Object> body, String registrationNote, Map<String, Object> voucher) {
    var amount = Values.money(body.get("amount"), "amount", false);
    var payment = PaymentConfirmation.parse(body);
    if (!"unpaid".equals(payment.status())) throw Api.denied();
    String type = Values.text(body, "amount_type", 20, true);
    if (!Set.of("bank_transfer", "alipay", "wechat").contains(type)) throw Api.bad("付款方式不正确");
    String tradeNo = db.nextBusinessNumber("SK");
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
    data.put("registration_note", registrationNote);
    long id = db.insert("recharge_orders", data);
    if (voucher != null) {
      var file = new HashMap<>(voucher);
      file.put("id", id);
      db.update(
          "INSERT INTO recharge_payment_vouchers (recharge_order_id,file_name,content_type,file_content)"
              + " VALUES (:id,:file_name,:content_type,:file_content)",
          file);
    }
    payment.save(db, audit, actor, "recharge_orders", id, amount);
    audit.record(actor, "submit", "recharge_orders", id);
    return db.one(
        "SELECT r.*,v.file_name voucher_file_name FROM recharge_orders r"
            + " LEFT JOIN recharge_payment_vouchers v ON v.recharge_order_id=r.id WHERE r.id=:id",
        Map.of("id", id));
  }

  public Map<String, Object> rechargeVoucher(Actor actor, long id) {
    if (actor.admin()) actor.require("recharge-orders", "view");
    else policy.requireFinance(actor);
    return db.one(
        "SELECT v.file_name,v.content_type,v.file_content FROM recharge_payment_vouchers v"
            + " JOIN recharge_orders r ON r.id=v.recharge_order_id WHERE r.id=:id"
            + (actor.admin() ? "" : " AND r.agent_id=:agent"),
        Map.of("id", id, "agent", actor.id()));
  }

  public List<Map<String, Object>> paymentHistory(Actor actor, String resource, long id) {
    String table =
        switch (resource) {
          case "recharge-orders" -> "recharge_orders";
          case "monthly-bills" -> "monthly_bills";
          default -> throw Api.bad("不支持的支付记录类型");
        };
    if (actor.admin()) actor.require(resource, "view");
    else policy.requireFinance(actor);
    db.one(
        "SELECT id FROM " + table + " WHERE id=:id" + (actor.admin() ? "" : " AND agent_id=:agent"),
        Map.of("id", id, "agent", actor.id()));
    return db.rows(
        "SELECT * FROM payment_confirmations WHERE target_type=:type AND target_id=:id ORDER BY id"
            + " DESC",
        Map.of("type", table, "id", id));
  }

  @Transactional
  public Map<String, Object> confirmRecharge(Actor actor, long id, Map<String, Object> body) {
    throw Api.denied();
  }

  @Transactional
  public Map<String, Object> approve(Actor actor, long id, Map<String, Object> body) {
    actor.require("recharge-orders", "operate");
    Values.only(body, Set.of("payment_status", "payment_note"));
    var payment = PaymentConfirmation.parse(body);
    var order = db.one("SELECT * FROM recharge_orders WHERE id=:id FOR UPDATE", Map.of("id", id));
    if (order.get("purchase_order_id") != null) throw Api.conflict("订单关联登记请在采购订单中处理");
    if (!Set.of("pending", "approved").contains(Objects.toString(order.get("status"))))
      throw Api.conflict("该收款登记已被驳回");
    db.update(
        "UPDATE recharge_orders SET"
            + " status='approved',approver_id=:actor,approved_at=COALESCE(approved_at,NOW(6)),updated_at=NOW(6)"
            + " WHERE id=:id",
        Map.of("actor", actor.id(), "id", id));
    payment.save(db, audit, actor, "recharge_orders", id, amount(order, "amount"));
    audit.record(actor, "approve", "recharge_orders", id);
    return db.one("SELECT * FROM recharge_orders WHERE id=:id", Map.of("id", id));
  }

  @Transactional
  public Map<String, Object> approve(Actor actor, long id) {
    return approve(actor, id, Map.of("payment_status", "unpaid"));
  }

  @Transactional
  public void reject(Actor actor, long id, String reason) {
    actor.require("recharge-orders", "operate");
    if (reason == null || reason.trim().isEmpty() || reason.trim().length() > 500)
      throw Api.bad("请填写1至500字的驳回原因");
    if (db.one("SELECT purchase_order_id FROM recharge_orders WHERE id=:id", Map.of("id", id)).get("purchase_order_id") != null) throw Api.conflict("订单关联登记请在采购订单中处理");
    if (db.update(
            "UPDATE recharge_orders SET"
                + " status='rejected',remark=:reason,approver_id=:actor,approved_at=NOW(6),updated_at=NOW(6)"
                + " WHERE id=:id AND status='pending'",
            Map.of("id", id, "reason", reason.trim(), "actor", actor.id()))
        != 1) throw Api.conflict("充值申请已被处理");
    audit.record(actor, "reject", "recharge_orders", id);
  }

  @Transactional
  public Map<String, Object> payBill(Actor actor, long id, Map<String, Object> body) {
    if (actor.admin()) {
      actor.require("monthly-bills", "view");
      actor.require("monthly-bills", "operate");
    } else policy.requireFinance(actor);
    Values.only(body, Set.of("payment_status", "payment_note"));
    var payment = PaymentConfirmation.parse(body);
    var args = Map.of("id", id, "agent", actor.id());
    String own = actor.admin() ? "" : " AND agent_id=:agent";
    var summary = db.one("SELECT * FROM monthly_bills WHERE id=:id" + own, args);
    // Match order payment updates' lock order to prevent deadlocks with receipt confirmation.
    Map<String, Object> order = null;
    if ("prepaid".equals(summary.get("bill_type")) && summary.get("purchase_order_id") != null)
      order =
          db.one(
              "SELECT * FROM purchase_orders WHERE id=:id FOR UPDATE",
              Map.of("id", summary.get("purchase_order_id")));
    var bill = db.one("SELECT * FROM monthly_bills WHERE id=:id" + own + " FOR UPDATE", args);
    if (!Set.of("已出", "欠费").contains(Objects.toString(bill.get("bill_status"))))
      throw Api.conflict("账单尚未出账，请先核对账单金额");
    if (order != null && !Objects.equals(order.get("agent_id"), bill.get("agent_id")))
      throw Api.conflict("订单与账单客户不一致，请先核对");
    if (order != null) throw Api.conflict("采购订单关联账单请在采购订单中办理付款");
    else {
      payment.save(db, audit, actor, "monthly_bills", id, amount(bill, "total_amount"));
      db.update("UPDATE monthly_bills SET pay_time=:time WHERE id=:id", payment.nullableTime(id));
    }
    audit.record(actor, "manual_payment", "monthly_bills", id);
    return Map.of(
        "bill_id",
        id,
        "payment_status",
        payment.paid() ? "已支付" : "待支付",
        "deduct_balance",
        BigDecimal.ZERO,
        "deduct_credit",
        BigDecimal.ZERO);
  }

  @Transactional
  public Map<String, Object> payBill(Actor actor, long id) {
    return payBill(actor, id, Map.of("payment_status", "unpaid"));
  }
}
