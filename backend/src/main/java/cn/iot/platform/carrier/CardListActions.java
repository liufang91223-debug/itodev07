package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.inventory.AdminCardList;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Durable commands. A sent/uncertain write is never retried automatically. */
@Service
public class CardListActions implements AutoCloseable {
  public static final Map<String, String> ACTIONS =
      Map.ofEntries(
          Map.entry("customer_activate", "客户卡激活"),
          Map.entry("disconnect_confirm", "确认关停（人工）"),
          Map.entry("disconnect_reject", "拒绝关停（人工）"),
          Map.entry("reconnect_confirm", "已人工处理（复通）"),
          Map.entry("reconnect_reject", "不处理（复通）"),
          Map.entry("reconnect_reset", "重置复通台账"),
          Map.entry("network_stop", "网络关停"),
          Map.entry("network_resume", "网络复通"),
          Map.entry("suspend", "申请停机"),
          Map.entry("resume", "申请复机"),
          Map.entry("activate", "激活卡片"),
          Map.entry("keep", "停机保号"),
          Map.entry("unkeep", "关停停机保号"),
          Map.entry("cancel", "销户卡片"));
  private final cn.iot.platform.inventory.CardCustomerDates dates;
  private final Db db;
  private final Audit audit;
  private final ObjectMapper json;
  private final CarrierGateway gateway;
  private final CmccClient cmcc;
  private final CtClient ct;
  private final TransactionTemplate tx;
  private final boolean enabled;
  private final AtomicBoolean working = new AtomicBoolean();
  private final ExecutorService worker = Executors.newSingleThreadExecutor();

  public CardListActions(
      cn.iot.platform.inventory.CardCustomerDates dates,
      Db db,
      Audit audit,
      ObjectMapper json,
      CarrierGateway gateway,
      CmccClient cmcc,
      CtClient ct,
      PlatformTransactionManager manager,
      @Value("${carrier.worker-enabled:true}") boolean enabled) {
    this.dates = dates;
    this.db = db;
    this.audit = audit;
    this.json = json;
    this.gateway = gateway;
    this.cmcc = cmcc;
    this.ct = ct;
    this.tx = new TransactionTemplate(manager);
    this.enabled = enabled;
  }

  public Object create(Actor actor, Map<String, Object> body) {
    actor.require("cards", "operate");
    actor.require("cards", "edit");
    Values.only(body, Set.of("action", "identifiers", "apn", "method", "request_key", "confirmed"));
    if (!Boolean.TRUE.equals(body.get("confirmed"))) throw Api.bad("请先确认操作范围和动作");
    String action = Values.text(body, "action", 40, true),
        key = Values.text(body, "request_key", 100, true);
    if (!ACTIONS.containsKey(action) || !key.matches("[a-zA-Z0-9:_-]{8,100}"))
      throw Api.bad("操作或请求标识不正确");
    if (!(body.get("identifiers") instanceof List<?> ids)
        || ids.isEmpty()
        || ids.size() > 10000
        || ids.stream()
            .anyMatch(i -> !(i instanceof String) || !i.toString().matches("[0-9A-Za-z]{10,22}")))
      throw Api.bad("请输入1至10000个有效卡号（ICCID/手机号码/IMSI）");
    boolean local =
        (action.equals("customer_activate") || action.equals("cancel"))
            || action.startsWith("disconnect_")
            || action.startsWith("reconnect_");
    if (!local) actor.require("carrier-accounts", "edit");
    String apn = Objects.toString(body.get("apn"), "").trim(),
        method = Objects.toString(body.get("method"), "stop");
    if (apn.length() > 100 || !Set.of("stop", "cut_network").contains(method))
      throw Api.bad("APN或停机方式不正确");
    var params =
        Map.of(
            "apn",
            apn,
            "method",
            method,
            "identifiers",
            ids.stream().map(Object::toString).distinct().sorted().toList());
    String payload = write(params);
    long job =
        Objects.requireNonNull(
            tx.execute(
                s -> {
                  // Lock the requesting user to serialize retries of the same request key.
                  db.one(
                      "SELECT id FROM admin_users WHERE id=:id FOR UPDATE",
                      Map.of("id", actor.id()));
                  var existing =
                      db.rows(
                          "SELECT * FROM card_action_jobs WHERE requested_by=:actor AND"
                              + " request_key=:key",
                          Map.of("actor", actor.id(), "key", key));
                  if (!existing.isEmpty()) {
                    var old = existing.getFirst();
                    if (!action.equals(old.get("action"))
                        || !params.equals(read(old.get("parameters_json"))))
                      throw Api.conflict("请求标识已用于其他操作");
                    return Values.id(old, "id");
                  }
                  var resolved = new TreeMap<Long, String>();
                  var failures = new ArrayList<String>();
                  for (Object ident : ids.stream().distinct().toList()) {
                    var rows =
                        db.rows(
                            "SELECT id,iccid FROM cards WHERE deleted_at IS NULL AND (iccid=:ident"
                                + " OR msisdn=:ident OR imsi=:ident)",
                            Map.of("ident", ident));
                    if (rows.size() != 1) failures.add(ident.toString());
                    else
                      resolved.put(
                          Values.id(rows.getFirst(), "id"),
                          rows.getFirst().get("iccid").toString());
                  }
                  if (!failures.isEmpty())
                    throw Api.bad(
                        "部分号码未匹配或存在歧义："
                            + String.join("、", failures.stream().limit(10).toList())
                            + "。请修正后重试，未提交任何操作。");
                  long id =
                      db.insert(
                          "card_action_jobs",
                          Map.of(
                              "action",
                              action,
                              "request_key",
                              key,
                              "parameters_json",
                              payload,
                              "requested_by",
                              actor.id()));
                  for (var e : resolved.entrySet())
                    db.insert(
                        "card_action_items",
                        Map.of("job_id", id, "card_id", e.getKey(), "iccid", e.getValue()));
                  audit.record(actor, "card_action_" + action, "card_action_jobs", id);
                  return id;
                }));
    return Api.ok(Map.of("id", job));
  }

  public Object detail(Actor actor, long id) {
    actor.require("cards", "view");
    var job =
        new LinkedHashMap<>(
            db.one(
                "SELECT j.*,a.name requested_by_name FROM card_action_jobs j LEFT JOIN admin_users"
                    + " a ON a.id=j.requested_by WHERE j.id=:id",
                Map.of("id", id)));
    job.put(
        "counts",
        db.rows(
            "SELECT state,COUNT(*) count FROM card_action_items WHERE job_id=:id GROUP BY state",
            Map.of("id", id)));
    job.put(
        "items",
        db.rows(
            "SELECT iccid,state,message FROM card_action_items WHERE job_id=:id ORDER BY id LIMIT"
                + " 100",
            Map.of("id", id)));
    return Api.ok(job);
  }

  public Object history(Actor actor) {
    actor.require("cards", "view");
    return Api.ok(
        db.rows(
            "SELECT j.id,j.action,j.created_at,a.name requested_by_name,COUNT(i.id)"
                + " total,SUM(i.state IN ('queued','running')) pending,SUM(i.state='succeeded')"
                + " succeeded,SUM(i.state IN ('failed','unknown','unsupported')) failed FROM"
                + " card_action_jobs j LEFT JOIN card_action_items i ON i.job_id=j.id LEFT JOIN"
                + " admin_users a ON a.id=j.requested_by GROUP BY j.id ORDER BY j.id DESC LIMIT 20",
            Map.of()));
  }

  @Scheduled(fixedDelayString = "${carrier.worker-delay-ms:1000}")
  public void dispatch() {
    if (!enabled || !working.compareAndSet(false, true)) return;
    worker.submit(
        () -> {
          try {
            db.update(
                "UPDATE card_action_items SET"
                    + " state='unknown',message='执行中断，结果未知；请核对运营商状态，系统不会自动重发',finished_at=NOW(6)"
                    + " WHERE state='running' AND started_at<DATE_SUB(NOW(6),INTERVAL 15 MINUTE)",
                Map.of());
            for (var item :
                db.rows(
                    "SELECT i.*,j.action,j.parameters_json,j.requested_by FROM card_action_items i"
                        + " JOIN card_action_jobs j ON j.id=i.job_id WHERE i.state='queued' ORDER"
                        + " BY i.id LIMIT 20",
                    Map.of())) {
              var binding = Map.of("id", item.get("id"));
              boolean claimed =
                  Boolean.TRUE.equals(
                      tx.execute(
                          s -> {
                            db.one(
                                "SELECT id FROM cards WHERE id=:card FOR UPDATE",
                                Map.of("card", item.get("card_id")));
                            if (db.count(
                                    "SELECT COUNT(*) FROM card_action_items WHERE card_id=:card AND"
                                        + " state='running'",
                                    Map.of("card", item.get("card_id")))
                                > 0) return false;
                            return db.update(
                                    "UPDATE card_action_items SET state='running',started_at=NOW(6)"
                                        + " WHERE id=:id AND state='queued'",
                                    binding)
                                == 1;
                          }));
              if (!claimed) continue;
              try {
                execute(item);
                complete(item, "succeeded", "操作完成");
              } catch (BaseCarrierClient.CarrierFailure e) {
                complete(
                    item,
                    Set.of(
                                CarrierResponse.Error.INTERRUPTED,
                                CarrierResponse.Error.TRANSPORT,
                                CarrierResponse.Error.INVALID_RESPONSE,
                                CarrierResponse.Error.UPSTREAM)
                            .contains(e.error)
                        ? "unknown"
                        : "failed",
                    e.getMessage() + "；未自动重发");
              } catch (Api.Failure e) {
                complete(item, "failed", e.getMessage());
              } catch (Exception e) {
                complete(item, "unknown", "结果未知，请核对运营商和本地状态；系统不会自动重发");
              }
            }
          } finally {
            working.set(false);
          }
        });
  }

  void execute(Map<String, Object> item) {
    String action = item.get("action").toString();
    var params = read(item.get("parameters_json"));
    long card = Values.id(item, "card_id"), actorId = Values.id(item, "requested_by");
    var actor = new Actor(actorId, "admin", "worker", "Card worker", "SUPER_ADMIN", Map.of());
    if ((action.equals("customer_activate") || action.equals("cancel"))
        || action.startsWith("disconnect_")
        || action.startsWith("reconnect_")) {
      tx.executeWithoutResult(s -> local(actor, card, action));
      return;
    }
    var row =
        db.one(
            "SELECT c.*,i.carrier_account_id FROM cards c LEFT JOIN sim_card_inventories i ON"
                + " i.card_id=c.id WHERE c.id=:id AND c.deleted_at IS NULL",
            Map.of("id", card));
    if (row.get("carrier_account_id") == null) throw Api.bad("未关联运营商账户");
    var account = gateway.account(Values.id(row, "carrier_account_id"));
    if (CarrierGateway.third(account)) throw Api.bad("该第三方协议尚未接入状态写操作，未调用上游");

    String remote = action;
    String method = Objects.toString(params.get("method"), "stop");
    if (action.equals("keep")) {
      if (!Set.of("active", "paused", "已激活", "停机")
          .contains(Objects.toString(row.get("status"), ""))) throw Api.bad("仅已激活或停机卡可停机保号");
      remote = method.equals("cut_network") ? "network_stop" : "suspend";
    }
    if (action.equals("unkeep")) {
      if (!Set.of("suspend_keep", "停机保号").contains(Objects.toString(row.get("status"), "")))
        throw Api.bad("卡片当前不是停机保号");
      method = Objects.toString(row.get("keep_number_method"), "stop");
      remote = method.equals("cut_network") ? "network_resume" : "resume";
    }
    if (!Set.of("keep", "unkeep").contains(action)
        && Set.of("suspend_keep", "停机保号").contains(Objects.toString(row.get("status"), "")))
      throw Api.bad("请先使用关停停机保号操作");
    String apn = Objects.toString(params.get("apn"), "");
    var credentials = gateway.credentials(account);
    CarrierResponse result =
        CarrierGateway.carrier(account).equals("移动")
            ? cmcc.command(
                credentials,
                remote,
                row.get("iccid").toString(),
                apn,
                Objects.toString(row.get("carrier_card_status"), ""))
            : ct.command(credentials, remote, row.get("iccid").toString(), apn);
    CarrierGateway.check(result);
    String recordedMethod = method;
    String operation = remote;
    tx.executeWithoutResult(
        s -> {
          db.one("SELECT id FROM cards WHERE id=:id FOR UPDATE", Map.of("id", card));
          var p = new HashMap<String, Object>();
          p.put("id", card);
          p.put("method", recordedMethod);
          String set = "";
          String status = null, network = null;
          if (action.equals("keep")) {
            set =
                "keep_number_prev_status=status,status_before_change=status,status='suspend_keep',status_changed_at=NOW(6),keep_number_start_at=NOW(6),keep_number_end_at=NULL,keep_number_method=:method,disconnect_reason='keep_number',last_platform_disconnect_reason='keep_number',";
            status = "停机保号";
            network = "停机";
          } else if (action.equals("unkeep")) {
            set =
                "status_before_change=status,status=COALESCE(NULLIF(keep_number_prev_status,''),'active'),status_changed_at=NOW(6),keep_number_end_at=NOW(6),keep_number_prev_status=NULL,disconnect_reason='',last_platform_disconnect_reason=NULL,";
            status =
                AdminCardList.STATUSES.getOrDefault(
                    Objects.toString(row.get("keep_number_prev_status"), "active"), "已激活");
            network = "正常";
          } else if (operation.startsWith("network_")) {
            boolean stop = operation.equals("network_stop");
            set =
                "communication_status='"
                    + (stop ? "关闭" : "正常")
                    + "',disconnect_reason='"
                    + (stop ? "manual_stop" : "")
                    + "',last_platform_disconnect_reason="
                    + (stop ? "'manual_stop'" : "NULL")
                    + ",";
            network = stop ? "停机" : "正常";
          }
          // A vendor command acknowledgement is not a lifecycle reading. SIM state is updated by
          // refresh.
          if (!set.isEmpty())
            db.update("UPDATE cards SET " + set + "updated_at=NOW(6) WHERE id=:id", p);
          if (status != null) {
            p.put("lifecycle", status);
            db.update(
                "UPDATE agent_sim_cards sc JOIN cards c ON c.iccid=sc.iccid SET"
                    + " sc.lifecycle=:lifecycle,sc.updated_at=NOW(6) WHERE c.id=:id",
                p);
          }
          if (network != null) {
            p.put("network", network);
            db.update(
                "UPDATE agent_sim_cards sc JOIN cards c ON c.iccid=sc.iccid SET"
                    + " sc.network_status=:network,sc.updated_at=NOW(6) WHERE c.id=:id",
                p);
          }
          audit.record(actor, "card_command_" + action, "cards", card);
        });
  }

  public void completeCancellationRequest(Actor actor,long card) {
    actor.require("cards","edit");
    actor.require("cards","operate");
    local(actor,card,"cancel");
    audit.record(actor,"card_command_cancel","cards",card);
  }

  private void local(Actor actor, long card, String action) {
    var row =
        db.one(
            "SELECT * FROM cards WHERE id=:id AND deleted_at IS NULL FOR UPDATE",
            Map.of("id", card));
    var p = new HashMap<String, Object>();
    p.put("id", card);
    p.put("actor", Long.toString(actor.id()));
    String sql;
    if (action.equals("cancel")) {
      if (!AdminCardList.STATUSES.containsKey(Objects.toString(row.get("status"), ""))
          && !AdminCardList.STATUSES.containsValue(Objects.toString(row.get("status"), "")))
        throw Api.bad("卡片状态不支持销户");
      if (Set.of("cancelled", "已销户").contains(Objects.toString(row.get("status"), "")))
        throw Api.bad("卡片已销户");
      db.update(
          "UPDATE cards SET"
              + " status_before_change=status,status='cancelled',status_changed_at=NOW(6),updated_at=NOW(6)"
              + " WHERE id=:id",
          p);
      db.update(
          "UPDATE sim_card_inventories SET status='已销卡',updated_at=NOW(6) WHERE card_id=:id", p);
      db.update(
          "UPDATE agent_sim_cards sc JOIN cards c ON c.iccid=sc.iccid SET"
              + " sc.lifecycle='已销户',sc.updated_at=NOW(6) WHERE c.id=:id",
          p);
    } else if (action.equals("customer_activate")) {
      if (!Set.of("pending", "testable", "待激活", "可测试")
          .contains(Objects.toString(row.get("status"), ""))) throw Api.bad("客户卡仅待激活或可测试状态允许激活");
      sql =
          "status_before_change=status,status='active',status_changed_at=NOW(6),customer_activate_time=COALESCE(customer_activate_time,NOW(6))";
      db.update("UPDATE cards SET " + sql + ",updated_at=NOW(6) WHERE id=:id", p);
      db.update(
          "UPDATE agent_sim_cards sc JOIN cards c ON c.iccid=sc.iccid SET"
              + " sc.lifecycle='已激活',sc.activation_time=c.customer_activate_time,sc.updated_at=NOW(6)"
              + " WHERE c.id=:id",
          p);
    } else {
      boolean disconnect = action.startsWith("disconnect_");
      String prefix = disconnect ? "disconnect" : "reconnect";
      String choice = action.substring(prefix.length() + 1);
      String target =
          choice.equals("confirm") ? "confirmed" : choice.equals("reject") ? "rejected" : "";
      p.put("state", target);
      sql =
          prefix
              + "_manual_state=:state,"
              + prefix
              + "_manual_at=NOW(6),"
              + prefix
              + "_manual_by=:actor";
      if (choice.equals("reset"))
        sql +=
            ","
                + prefix
                + "_fail_count=0,"
                + prefix
                + "_fail_code=NULL,"
                + prefix
                + "_fail_msg=NULL,"
                + prefix
                + "_fail_first_at=NULL,"
                + prefix
                + "_fail_last_at=NULL";
      if (disconnect && choice.equals("confirm"))
        sql +=
            ",communication_status='关闭',disconnect_reason='expired',last_platform_disconnect_reason='expired'";
      db.update("UPDATE cards SET " + sql + ",updated_at=NOW(6) WHERE id=:id", p);
      if (disconnect && choice.equals("confirm"))
        db.update(
            "UPDATE agent_sim_cards sc JOIN cards c ON c.iccid=sc.iccid SET"
                + " sc.network_status='停机',sc.updated_at=NOW(6) WHERE c.id=:id",
            p);
    }
    if (action.equals("customer_activate")) dates.recalculate(List.of(card), false);
    audit.record(actor, "card_" + action, "cards", card);
  }

  private void complete(Map<String, Object> item, String state, String message) {
    db.update(
        "UPDATE card_action_items SET state=:state,message=:message,finished_at=NOW(6) WHERE id=:id"
            + " AND state='running'",
        Map.of(
            "id",
            item.get("id"),
            "state",
            state,
            "message",
            message.substring(0, Math.min(message.length(), 500))));
  }

  private String write(Object o) {
    try {
      return json.writeValueAsString(o);
    } catch (Exception e) {
      throw Api.bad("参数格式不正确");
    }
  }

  private Map<String, Object> read(Object o) {
    try {
      return json.readValue(o.toString(), new TypeReference<>() {});
    } catch (Exception e) {
      throw Api.bad("任务参数无法解析");
    }
  }

  @jakarta.annotation.PreDestroy
  public void close() {
    worker.shutdownNow();
  }
}
