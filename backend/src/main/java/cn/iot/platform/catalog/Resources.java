package cn.iot.platform.catalog;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.identity.ClientPolicy;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Resources {
  public record Spec(
      String table,
      String columns,
      String search,
      boolean client,
      Map<String, Integer> writable,
      Set<String> required) {}

  private static final Map<String, Spec> SPECS =
      Map.ofEntries(
          Map.entry(
              "base-products",
              new Spec(
                  "base_products",
                  "r.id,r.name,r.carrier_type,r.traffic_property,r.user_business_type,r.service_cycle,r.billing_mode,r.billing_rule,r.sharing_type,r.package_capacity,r.capacity_unit,r.status,r.product_category,r.remark,r.additional_function,r.is_has_voice_function,r.is_allow_retail,r.created_at,r.updated_at,(SELECT"
                      + " COUNT(DISTINCT ap.agent_id) FROM agent_products ap JOIN agents ca ON"
                      + " ca.id=ap.agent_id AND ca.deleted_at IS NULL WHERE"
                      + " ap.base_product_id=r.id) customer_count,(SELECT COUNT(*) FROM cards c"
                      + " WHERE c.base_product_id=r.id AND c.deleted_at IS NULL) card_count,(SELECT"
                      + " f.distributor_price FROM base_product_favorable_prices f WHERE"
                      + " f.base_product_id=r.id ORDER BY f.effective_at,f.id LIMIT 1)"
                      + " standard_price,(SELECT f.floor_price FROM base_product_favorable_prices f"
                      + " WHERE f.base_product_id=r.id ORDER BY f.effective_at,f.id LIMIT 1)"
                      + " floor_price",
                  "r.name",
                  false,
                  Map.of(),
                  Set.of())),
          Map.entry(
              "suppliers",
              new Spec(
                  "suppliers",
                  "r.id,r.name,r.code,r.status,r.contracting_party_id,(SELECT p.name FROM"
                      + " contracting_parties p WHERE p.id=r.contracting_party_id)"
                      + " contracting_party_name,(SELECT COUNT(*) FROM carrier_accounts c WHERE"
                      + " c.supplier_id=r.id)"
                      + " account_count,r.contact_person,r.contact_phone,r.contact_email,r.created_at,r.updated_at",
                  "CONCAT_WS(' ',r.name,r.code,r.contact_person)",
                  false,
                  Map.of(
                      "name",
                      200,
                      "status",
                      -3,
                      "contracting_party_id",
                      -1,
                      "contact_person",
                      100,
                      "contact_phone",
                      20,
                      "contact_email",
                      200),
                  Set.of("name"))),
          Map.entry(
              "contracting-parties",
              new Spec(
                  "contracting_parties",
                  "r.id,r.name,r.credit_code,r.contact_person,r.phone,r.agent_party_id,r.status,(SELECT"
                      + " COUNT(*) FROM suppliers s WHERE s.contracting_party_id=r.id)"
                      + " supplier_ref,(SELECT COUNT(*) FROM carrier_accounts c JOIN suppliers s ON"
                      + " s.id=c.supplier_id WHERE s.contracting_party_id=r.id)"
                      + " carrier_account_ref,(SELECT COUNT(*) FROM agents a WHERE a.deleted_at IS"
                      + " NULL AND a.signing_entity=r.name) customer_ref,r.created_at,r.updated_at",
                  "r.name",
                  false,
                  Map.of(
                      "name",
                      200,
                      "credit_code",
                      18,
                      "contact_person",
                      100,
                      "phone",
                      20,
                      "agent_party_id",
                      100,
                      "status",
                      -2),
                  Set.of("name"))),
          Map.entry(
              "carrier-accounts",
              new Spec(
                  "carrier_accounts",
                  "r.id,r.name,r.supplier_id,(SELECT s.name FROM suppliers s WHERE"
                      + " s.id=r.supplier_id) supplier_name,r.external_api_category,(SELECT d.name"
                      + " FROM external_api_categories d WHERE d.code=r.external_api_category)"
                      + " external_api_category_name,r.carrier_type,r.province_city,r.contact_person,r.contact_email,r.contact_phone,r.sms_enabled,r.api_enabled,r.account_type,r.platform_account,r.status,r.created_at,r.updated_at",
                  "CONCAT_WS(' ',r.name,r.external_api_category,(SELECT d.name FROM"
                      + " external_api_categories d WHERE d.code=r.external_api_category))",
                  false,
                  Map.of(),
                  Set.of())),
          Map.entry(
              "orders",
              new Spec(
                  "purchase_orders",
                  "r.id,r.order_no,r.agent_id,a.name agent_name,bp.name"
                      + " sales_person_name,r.project_no,r.status,r.total_quantity,r.total_amount,r.payment_status,r.payment_due_date,(SELECT COALESCE(SUM(i.amount),0) FROM purchase_payment_installments i WHERE i.order_id=r.id AND i.status='confirmed')-(SELECT COALESCE(SUM(f.amount),0) FROM purchase_payment_refunds f WHERE f.order_id=r.id) confirmed_amount,(SELECT i.id FROM purchase_payment_installments i WHERE i.order_id=r.id AND i.status='pending' LIMIT 1) pending_payment_id,(SELECT i.amount FROM purchase_payment_installments i WHERE i.order_id=r.id AND i.status='pending' LIMIT 1) pending_payment_amount,r.payment_note,r.payment_request_note,r.payment_requested_at,r.payment_confirmed_by,r.payment_confirmed_at,r.delivery_method,r.express_company,r.tracking_no,r.return_reason,r.remarks,r.created_at,r.updated_at",
                  "r.order_no",
                  true,
                  Map.of(),
                  Set.of())),
          Map.entry(
              "monthly-bills",
              new Spec(
                  "monthly_bills",
                  "r.id,COALESCE(r.business_no,CAST(r.id AS CHAR)) business_no,r.agent_id,r.purchase_order_id,a.name"
                      + " agent_name,r.overdue_months,r.bill_month,r.bill_type,r.bill_status,r.payment_status,r.payment_note,r.payment_confirmed_by,r.payment_confirmed_at,r.auto_deduct,r.purchase_amount,r.renewal_amount,r.postpaid_package_fee,r.postpaid_function_fee,r.postpaid_excess_fee,r.postpaid_card_fee,r.postpaid_suspend_fee,r.total_amount,r.pay_time,r.created_at,r.updated_at",
                  "r.bill_month",
                  true,
                  Map.of(),
                  Set.of())),
          Map.entry(
              "wallets",
              new Spec(
                  "wallets",
                  "r.id,r.agent_id,a.name"
                      + " agent_name,r.balance,r.frozen_amount,r.credit_limit,r.credit_used,r.total_recharged,r.status,r.created_at,r.updated_at",
                  "a.name",
                  false,
                  Map.of(),
                  Set.of())),
          Map.entry(
              "wallet-logs",
              new Spec(
                  "wallet_logs",
                  "r.id,COALESCE(r.business_no,CAST(r.id AS CHAR)) business_no,r.wallet_id,w.agent_id,r.amount,r.balance_before,r.balance_after,r.log_type,r.ref_id,r.remark,r.created_at,r.updated_at,"
                      + """
                        CASE r.log_type
                          WHEN 'recharge' THEN '充值'
                          WHEN 'withdraw' THEN '提现'
                          WHEN 'profit' THEN '分润'
                          WHEN 'refund' THEN '退款'
                          WHEN 'order_deduct' THEN '订单扣款'
                          WHEN 'order_refund' THEN '订单退款'
                          WHEN 'order_lock' THEN '订单锁定'
                          WHEN 'order_unlock' THEN '订单解锁'
                          WHEN 'admin' THEN '管理操作'
                          WHEN 'renewal_deduct' THEN '续费扣款'
                          WHEN 'renewal_refund' THEN '续费退款'
                          WHEN 'topup_deduct' THEN '加油包扣款'
                          WHEN 'topup_refund' THEN '加油包退款'
                          WHEN 'plan_change_deduct' THEN '套餐变更补款'
                          WHEN 'plan_change_refund' THEN '套餐变更退款'
                          WHEN 'bill_payment' THEN '账单支付'
                          WHEN 'credit_repay' THEN '信用还款'
                        END AS log_type_name
                        """,
                  "r.remark",
                  true,
                  Map.of(),
                  Set.of())),
          Map.entry(
              "async-tasks",
              new Spec(TaskRecords.TABLE, "r.*", "r.task_type", false, Map.of(), Set.of())),
          Map.entry(
              "announcements",
              new Spec(
                  "announcements",
                  "r.id,r.title,r.content,r.type,r.priority,r.status,r.creator,r.published_at,r.audience,r.expires_on,r.created_at,r.updated_at",
                  "CONCAT_WS(' ',r.title,r.creator)",
                  true,
                  Map.of("title", 200, "content", 100000, "status", 10, "type", 30, "priority", 20, "audience", 10, "expires_on", 10),
                  Set.of("title", "content"))),
          Map.entry(
              "card-types",
              new Spec(
                  "card_types",
                  "r.id,r.name,r.created_at,r.updated_at",
                  "r.name",
                  false,
                  Map.of("name", 200),
                  Set.of("name"))),
          Map.entry(
              "business-persons",
              new Spec(
                  "business_persons",
                  "r.id,r.name,r.department,r.phone,r.email,r.payee,r.bank_type,r.bank_account,r.remarks,r.status,r.created_at,r.updated_at",
                  "r.name",
                  false,
                  Map.of(
                      "department",
                      100,
                      "name",
                      100,
                      "phone",
                      20,
                      "email",
                      200,
                      "payee",
                      100,
                      "bank_type",
                      100,
                      "bank_account",
                      100,
                      "remarks",
                      100000,
                      "status",
                      -3),
                  Set.of("name"))),
          Map.entry(
              "audit-events",
              new Spec(
                  "(SELECT CONCAT('event:',e.id) id,'业务事件'"
                      + " source,e.actor_id,e.actor_type,COALESCE(u.name,a.name) actor_name,ro.name"
                      + " role_name,e.action,e.target_type,CAST(e.target_id AS CHAR CHARACTER SET"
                      + " utf8mb4) COLLATE utf8mb4_0900_as_cs target_id,NULL success,NULL"
                      + " result_summary,NULL duration_ms,NULL status_code,NULL"
                      + " request_id,e.created_at FROM audit_events e LEFT JOIN admin_users u ON"
                      + " e.actor_type='admin' AND u.id=e.actor_id LEFT JOIN roles ro ON"
                      + " ro.id=u.role_id LEFT JOIN agents a ON e.actor_type='client' AND"
                      + " a.id=e.actor_id UNION ALL SELECT"
                      + " CONCAT('request:',l.id),'请求日志',l.admin_user_id,'admin',l.admin_name,l.role_name,l.action_name,l.module,l.target,l.success,l.result_summary,l.duration_ms,l.status_code,l.request_id,l.created_at"
                      + " FROM admin_operation_logs l)",
                  "r.*",
                  "CONCAT_WS(' ',r.actor_name,r.action,r.target_type,r.target_id,r.result_summary)",
                  false,
                  Map.of(),
                  Set.of())));
  private final Db db;
  private final Audit audit;
  private final ClientPolicy policy;

  public Resources(Db db, Audit audit, ClientPolicy policy) {
    this.db = db;
    this.audit = audit;
    this.policy = policy;
  }

  private Spec spec(String resource) {
    var spec = SPECS.get(resource);
    if (spec == null) throw Api.missing();
    return spec;
  }

  private void access(Actor actor, String resource, String action) {
    var spec = spec(resource);
    if (resource.equals("audit-events")) {
      actor.requireSuper();
      return;
    }
    if (actor.admin()) actor.require(resource, action);
    else {
      actor.requireClient();
      if (!spec.client() || !action.equals("view")) throw Api.denied();
      if (Set.of("monthly-bills", "wallet-logs").contains(resource)) policy.requireFinance(actor);
    }
  }

  private record Query(String from, Map<String, Object> args) {}

  private Query query(Actor actor, String resource, String keyword, String status) {
    return query(actor, resource, keyword, status, Map.of());
  }

  private Query query(
      Actor actor, String resource, String keyword, String status, Map<String, String> filters) {
    var spec = spec(resource);
    String from = "FROM " + spec.table() + " r";
    var args = new HashMap<String, Object>();
    if (Set.of("orders", "monthly-bills").contains(resource))
      from += " LEFT JOIN agents a ON a.id=r.agent_id";
    if (resource.equals("orders"))
      from += " LEFT JOIN business_persons bp ON bp.id=r.sales_person_id";
    if (resource.equals("wallet-logs")) from += " JOIN wallets w ON w.id=r.wallet_id";
    if (resource.equals("wallets"))
      from += " JOIN agents a ON a.id=r.agent_id AND a.deleted_at IS NULL";
    from += " WHERE 1=1";
    if (resource.equals("async-tasks") && !actor.allowed("carrier-accounts", "view"))
      from += " AND r.source<>'carrier'";
    if (!actor.admin()) {
      if (resource.equals("announcements")) {
        from += " AND r.status='已发布' AND (r.expires_on IS NULL OR r.expires_on>=:today)"
            + " AND (r.audience='all' OR EXISTS (SELECT 1 FROM announcement_recipients ar"
            + " WHERE ar.announcement_id=r.id AND ar.agent_id=:agent))";
        args.put("today", announcementToday());
        args.put("agent", actor.id());
      }
      else {
        from += " AND " + (resource.equals("wallet-logs") ? "w" : "r") + ".agent_id=:agent";
        args.put("agent", actor.id());
      }
    }
    if (keyword != null && !keyword.isBlank()) {
      if (keyword.length() > 200) throw Api.bad("搜索关键词过长");
      from += " AND " + spec.search() + " LIKE :q";
      args.put("q", "%" + keyword.trim() + "%");
    }
    if (status != null
        && !status.isBlank()
        && !Set.of("wallet-logs", "audit-events", "card-types", "carrier-accounts")
            .contains(resource)) {
      from +=
          " AND r." + (resource.equals("monthly-bills") ? "payment_status" : "status") + "=:status";
      args.put("status", status);
    }
    var f = new ListFilters(filters, args);
    f.dates("from_date", "to_date", "r.created_at");
    switch (resource) {
      case "suppliers" -> f.like("name", "r.name").like("code", "r.code").like("contact_person", "r.contact_person");
      case "contracting-parties", "card-types" -> f.like("name", "r.name");
      case "base-products" -> {
        f.like("name", "r.name");
        for (String key :
            List.of(
                "carrier_type",
                "user_business_type",
                "billing_mode",
                "billing_rule",
                "is_allow_retail",
                "traffic_property",
                "product_category")) f.equal(key, "r." + key);
      }
      case "orders" -> {
        f.equal("agent_id", "r.agent_id")
            .like("agent_name", "a.name")
            .equal("delivery_method", "r.delivery_method")
            .like("order_no", "r.order_no")
            .like("tracking_no", "r.tracking_no")
            .like("project_no", "r.project_no")
            .like("sales_person", "bp.name");
        if ("__empty__".equals(f.value("payment_status")))
          from += " AND (r.payment_status IS NULL OR r.payment_status='')";
        else f.equal("payment_status", "r.payment_status");
      }
      case "monthly-bills" ->
          f.equal("agent_id", "r.agent_id")
              .like("agent_name", "a.name")
              .equal("bill_month", "r.bill_month")
              .equal("bill_type", "r.bill_type")
              .equal("bill_status", "r.bill_status");
      case "wallets" -> f.equal("agent_id", "r.agent_id").like("agent_name", "a.name");
      case "wallet-logs" -> f.equal("log_type", "r.log_type").like("remark", "r.remark");
      case "announcements" -> f.equal("type", "r.type").equal("priority", "r.priority").like("title", "r.title").like("creator", "r.creator");
      case "carrier-accounts" ->
          f.like("name", "r.name").like("external_api_category", "r.external_api_category").like("category_name", "(SELECT d.name FROM external_api_categories d WHERE d.code=r.external_api_category)")
              .equal("supplier_id", "r.supplier_id")
              .like("supplier_name", "(SELECT s.name FROM suppliers s WHERE s.id=r.supplier_id)")
              .equal("carrier_type", "r.carrier_type")
              .equal("account_type", "r.account_type")
              .equal("status", "r.status");
      case "business-persons" -> f.like("name", "r.name").like("department", "r.department");
      case "async-tasks" -> f.equal("task_type", "r.task_type");
      case "audit-events" ->
          f.equal("actor_type", "r.actor_type")
              .equal("actor_id", "r.actor_id")
              .like("target_type", "r.target_type")
              .like("actor_name", "r.actor_name")
              .like("role_name", "r.role_name")
              .equal("success", "r.success")
              .like("action", "r.action").like("target_id", "r.target_id").like("result_summary", "r.result_summary");
      default -> {}
    }
    return new Query(from + f, args);
  }

  public Map<String, Object> list(
      Actor actor, String resource, int page, int size, String keyword, String status) {
    return list(actor, resource, page, size, keyword, status, Map.of());
  }

  public Map<String, Object> list(
      Actor actor,
      String resource,
      int page,
      int size,
      String keyword,
      String status,
      Map<String, String> filters) {
    access(actor, resource, "view");
    var q = query(actor, resource, keyword, status, filters);
    return db.paginate(
        q.from(),
        spec(resource).columns(),
        resource.equals("announcements") && !actor.admin()
            ? "CASE r.priority WHEN '紧急' THEN 1 WHEN '重要' THEN 2 ELSE 3 END,"
                + "r.published_at DESC,r.id DESC"
            : resource.equals("async-tasks") || resource.equals("audit-events")
                ? "r.created_at DESC,r.id DESC"
                : "r.id DESC",
        q.args(),
        page,
        size);
  }

  public Map<String, Object> supplierFormOptions(Actor actor) {
    if (!actor.allowed("suppliers", "create") && !actor.allowed("suppliers", "edit"))
      throw Api.denied();
    return Map.of(
        "contracting_parties",
        db.rows(
            "SELECT id,name,credit_code,status FROM contracting_parties ORDER BY name,id",
            Map.of()));
  }

  public Map<String, Object> detail(Actor actor, String resource, long id) {
    access(actor, resource, "view");
    var q = query(actor, resource, null, null);
    q.args().put("id", id);
    var result = db.one(
        "SELECT " + spec(resource).columns() + " " + q.from() + " AND r.id=:id", q.args());
    if (actor.admin() && resource.equals("announcements"))
      result.put("recipient_ids", announcementRecipients(id));
    return result;
  }

  public List<Map<String, Object>> export(
      Actor actor, String resource, String keyword, String status) {
    return export(actor, resource, keyword, status, Map.of());
  }

  public List<Map<String, Object>> export(
      Actor actor, String resource, String keyword, String status, Map<String, String> filters) {
    if (actor.admin()) actor.require(resource, "export");
    access(actor, resource, "view");
    var q = query(actor, resource, keyword, status, filters);
    return db.rows(
        "SELECT " + spec(resource).columns() + " " + q.from() + " ORDER BY r.id DESC", q.args());
  }

  @Transactional
  public long create(Actor actor, String resource, Map<String, Object> body) {
    access(actor, resource, "create");
    var spec = spec(resource);
    if (spec.writable().isEmpty()) throw Api.denied();
    var data = validate(spec, announcementFields(resource, body), true);
    Set<Long> recipients = Set.of();
    if (resource.equals("announcements")) {
      recipients = validateAnnouncement(data, Map.of(), body, null);
      data.put("creator", actor.name());
      if ("已发布".equals(data.get("status")))
        data.put("published_at", java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")));
    }
    long id = db.insert(spec.table(), data);
    if (resource.equals("announcements")) saveAnnouncementRecipients(id, recipients);
    audit.record(actor, "create", spec.table(), id);
    return id;
  }

  private Map<String, Object> validate(Spec spec, Map<String, Object> body, boolean create) {
    Values.only(body, spec.writable().keySet());
    var data = new LinkedHashMap<String, Object>();
    for (var f : spec.writable().entrySet())
      if (body.containsKey(f.getKey()) || create && spec.required().contains(f.getKey())) {
        if (f.getValue() > 0)
          data.put(
              f.getKey(),
              Values.text(body, f.getKey(), f.getValue(), spec.required().contains(f.getKey())));
        else if (f.getValue() == -1) {
          data.put(
              f.getKey(),
              body.get(f.getKey()) == null
                  ? null
                  : Values.integer(body.get(f.getKey()), f.getKey(), 1, Long.MAX_VALUE));
        } else
          data.put(
              f.getKey(),
              Values.integer(
                  body.get(f.getKey()),
                  f.getKey(),
                  f.getValue() == -2 ? 0 : 1,
                  f.getValue() == -2 ? 1 : 2));
      }
    if (spec.table().equals("suppliers")) {
      String phone = Objects.toString(data.get("contact_phone"), "");
      if (!phone.isBlank() && !phone.matches("1[3-9][0-9]{9}")) throw Api.bad("请输入11位有效手机号码");
      if (data.get("contracting_party_id") != null)
        db.one(
            "SELECT id FROM contracting_parties WHERE id=:id FOR SHARE",
            Map.of("id", data.get("contracting_party_id")));
    }
    if (spec.table().equals("announcements")
        && data.containsKey("status")
        && !Set.of("草稿", "已发布", "已下架", "已过期").contains(Objects.toString(data.get("status"), "")))
      throw Api.bad("公告状态不正确");
    if (spec.table().equals("announcements")
        && data.containsKey("priority")
        && !Set.of("普通", "重要", "紧急").contains(Objects.toString(data.get("priority"), "")))
      throw Api.bad("公告优先级不正确");
    return data;
  }

  @Transactional
  public void update(Actor actor, String resource, long id, Map<String, Object> body) {
    access(actor, resource, "edit");
    var spec = spec(resource);
    if (spec.writable().isEmpty()) throw Api.denied();
    var data = validate(spec, announcementFields(resource, body), false);
    boolean announce = resource.equals("announcements");
    if (data.isEmpty() && !(announce && body.containsKey("recipient_ids")))
      throw Api.bad("没有需要更新的字段");
    var current =
        db.one(
            "SELECT id"
                + (announce ? ",status,audience,expires_on" : "")
                + " FROM "
                + spec.table()
                + " WHERE id=:id FOR UPDATE",
            Map.of("id", id));
    if (announce) {
      var recipients = validateAnnouncement(data, current, body, id);
      if ("已发布".equals(data.get("status")) && !"已发布".equals(current.get("status")))
        data.put("published_at", java.time.LocalDateTime.now(ZoneId.of("Asia/Shanghai")));
      if (body.containsKey("recipient_ids") || data.containsKey("audience"))
        saveAnnouncementRecipients(id, recipients);
    }
    String sets = String.join("", data.keySet().stream().map(k -> "`" + k + "`=:" + k + ",").toList());
    data.put("id", id);
    db.update("UPDATE " + spec.table() + " SET " + sets + "updated_at=NOW(6) WHERE id=:id", data);
    audit.record(actor, "update", spec.table(), id);
  }

  public List<Map<String, Object>> announcementCustomerOptions(Actor actor) {
    if (!actor.admin()
        || (!actor.allowed("announcements", "create") && !actor.allowed("announcements", "edit")))
      throw Api.denied();
    return db.rows(
        "SELECT id,name FROM agents WHERE deleted_at IS NULL ORDER BY name,id", Map.of());
  }

  private static LocalDate announcementToday() {
    return LocalDate.now(ZoneId.of("Asia/Shanghai"));
  }

  @Scheduled(fixedDelayString = "${announcements.expiry-delay-ms:60000}")
  public void expireAnnouncements() {
    db.update(
        "UPDATE announcements SET status='已过期',updated_at=NOW(6)"
            + " WHERE status='已发布' AND expires_on<:today",
        Map.of("today", announcementToday()));
  }

  private static Map<String, Object> announcementFields(String resource, Map<String, Object> body) {
    if (!resource.equals("announcements") || !body.containsKey("recipient_ids")) return body;
    var fields = new LinkedHashMap<>(body);
    fields.remove("recipient_ids");
    return fields;
  }

  private List<Long> announcementRecipients(long id) {
    return db.rows(
            "SELECT agent_id FROM announcement_recipients WHERE announcement_id=:id ORDER BY agent_id",
            Map.of("id", id)).stream()
        .map(row -> ((Number) row.get("agent_id")).longValue()).toList();
  }

  private Set<Long> validateAnnouncement(
      Map<String, Object> data, Map<String, Object> current, Map<String, Object> body, Long id) {
    Object audience = data.getOrDefault("audience", current.getOrDefault("audience", "all"));
    if (!"all".equals(audience) && !"targeted".equals(audience))
      throw Api.bad("公告发布范围不正确");
    Object status = data.getOrDefault("status", current.getOrDefault("status", "草稿"));
    if ("已过期".equals(status) && !"已过期".equals(current.get("status")))
      throw Api.bad("公告过期状态由系统更新");
    Object expiry = data.getOrDefault("expires_on", current.get("expires_on"));
    if (expiry != null) {
      LocalDate day;
      try {
        day = LocalDate.parse(expiry.toString());
      } catch (DateTimeParseException e) {
        throw Api.bad("公告失效日期不正确");
      }
      if (day.getYear() < 1000 || ("已发布".equals(status) && day.isBefore(announcementToday())))
        throw Api.bad("公告失效日期不正确或已过期");
      if (data.containsKey("expires_on")) data.put("expires_on", day);
    }
    if ("all".equals(audience)) return Set.of();

    var recipients = new LinkedHashSet<Long>();
    if (body.containsKey("recipient_ids")) {
      if (!(body.get("recipient_ids") instanceof List<?> ids))
        throw Api.bad("请选择公告接收客户");
      for (Object value : ids) {
        if (value == null) throw Api.bad("客户编号不正确");
        recipients.add(Values.integer(value, "客户编号", 1, Long.MAX_VALUE));
      }
      if (!recipients.isEmpty() && db.count(
              "SELECT COUNT(*) FROM agents WHERE id IN (:ids) AND deleted_at IS NULL",
              Map.of("ids", recipients)) != recipients.size())
        throw Api.bad("所选客户不存在或已删除");
    } else if (id != null) {
      recipients.addAll(announcementRecipients(id));
    }
    if (recipients.isEmpty() && !"已下架".equals(status) && !"已过期".equals(status))
      throw Api.bad("定向公告至少选择一个客户");
    return recipients;
  }

  private void saveAnnouncementRecipients(long id, Set<Long> recipients) {
    db.update("DELETE FROM announcement_recipients WHERE announcement_id=:id", Map.of("id", id));
    for (long agent : recipients)
      db.update("INSERT INTO announcement_recipients(announcement_id,agent_id) VALUES(:id,:agent)",
          Map.of("id", id, "agent", agent));
  }

  @Transactional
  public void delete(Actor actor, String resource, long id) {
    access(actor, resource, "delete");
    var spec = spec(resource);
    if (spec.writable().isEmpty()) throw Api.denied();
    db.one("SELECT id FROM " + spec.table() + " WHERE id=:id FOR UPDATE", Map.of("id", id));
    if (resource.equals("business-persons")
        && db.count("SELECT COUNT(*) FROM agents WHERE manager_id=:id", Map.of("id", id)) > 0)
      throw Api.conflict("该人员已被客户引用，请改为离职状态，保留历史关联");
    if (resource.equals("contracting-parties")
        && db.count(
                "SELECT COUNT(*) FROM suppliers WHERE contracting_party_id=:id", Map.of("id", id))
            > 0) throw Api.conflict("签约主体仍被供应商引用，不能删除");
    if (db.update("DELETE FROM " + spec.table() + " WHERE id=:id", Map.of("id", id)) != 1)
      throw Api.missing();
    audit.record(actor, "delete", spec.table(), id);
  }
}
