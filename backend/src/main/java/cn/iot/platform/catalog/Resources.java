package cn.iot.platform.catalog;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.identity.ClientPolicy;
import java.util.*;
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
                  "r.id,r.name,r.carrier_type,r.traffic_property,r.user_business_type,r.service_cycle,r.billing_mode,r.billing_rule,r.sharing_type,r.package_capacity,r.capacity_unit,r.status,r.product_category,r.remark,r.created_at,r.updated_at",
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
                      "code",
                      50,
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
                      + " carrier_account_ref,r.created_at,r.updated_at",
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
                  "r.id,r.name,r.supplier_id,(SELECT s.name FROM suppliers s WHERE s.id=r.supplier_id) supplier_name,r.external_api_category,(SELECT d.name FROM external_api_categories d WHERE d.code=r.external_api_category) external_api_category_name,r.carrier_type,r.province_city,r.contact_person,r.contact_email,r.contact_phone,r.sms_enabled,r.api_enabled,r.account_type,r.platform_account,r.status,r.created_at,r.updated_at",
                  "CONCAT_WS(' ',r.name,r.external_api_category,(SELECT d.name FROM external_api_categories d WHERE d.code=r.external_api_category))",
                  false,
                  Map.of(),
                  Set.of())),
          Map.entry(
              "orders",
              new Spec(
                  "purchase_orders",
                  "r.id,r.order_no,r.agent_id,r.status,r.total_quantity,r.total_amount,r.delivery_method,r.express_company,r.tracking_no,r.return_reason,r.remarks,r.created_at,r.updated_at",
                  "r.order_no",
                  true,
                  Map.of(),
                  Set.of())),
          Map.entry(
              "monthly-bills",
              new Spec(
                  "monthly_bills",
                  "r.id,r.agent_id,r.bill_month,r.bill_type,r.bill_status,r.payment_status,r.auto_deduct,r.purchase_amount,r.renewal_amount,r.postpaid_package_fee,r.postpaid_function_fee,r.postpaid_excess_fee,r.postpaid_card_fee,r.postpaid_suspend_fee,r.total_amount,r.pay_time,r.created_at,r.updated_at",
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
                  "r.id,r.wallet_id,w.agent_id,r.amount,r.balance_before,r.balance_after,r.log_type,r.ref_id,r.remark,r.created_at,r.updated_at",
                  "r.remark",
                  true,
                  Map.of(),
                  Set.of())),
          Map.entry(
              "async-tasks",
              new Spec(
                  "async_tasks",
                  "r.id,r.task_type,r.status,r.progress,r.total,r.completed_count,r.fail_count,r.result_message,r.started_at,r.finished_at,r.parent_task_id,r.step_name,r.created_at,r.updated_at",
                  "r.task_type",
                  false,
                  Map.of(),
                  Set.of())),
          Map.entry(
              "announcements",
              new Spec(
                  "announcements",
                  "r.id,r.title,r.content,r.status,r.creator,r.published_at,r.created_at,r.updated_at",
                  "r.title",
                  true,
                  Map.of("title", 200, "content", 100000, "status", 10),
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
                  "r.id,r.name,r.phone,r.email,r.payee,r.bank_type,r.bank_account,r.remarks,r.status,r.created_at,r.updated_at",
                  "r.name",
                  false,
                  Map.of(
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
                  "audit_events",
                  "r.id,r.actor_id,r.actor_type,r.action,r.target_type,r.target_id,r.created_at",
                  "r.action",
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
    var spec = spec(resource);
    String from = "FROM " + spec.table() + " r";
    var args = new HashMap<String, Object>();
    if (resource.equals("wallet-logs")) from += " JOIN wallets w ON w.id=r.wallet_id";
    if (resource.equals("wallets"))
      from += " JOIN agents a ON a.id=r.agent_id AND a.deleted_at IS NULL";
    from += " WHERE 1=1";
    if (!actor.admin()) {
      if (resource.equals("announcements")) from += " AND r.status='已发布'";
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
    return new Query(from, args);
  }

  public Map<String, Object> list(
      Actor actor, String resource, int page, int size, String keyword, String status) {
    access(actor, resource, "view");
    var q = query(actor, resource, keyword, status);
    return db.paginate(q.from(), spec(resource).columns(), "r.id DESC", q.args(), page, size);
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
    return db.one(
        "SELECT " + spec(resource).columns() + " " + q.from() + " AND r.id=:id", q.args());
  }

  public List<Map<String, Object>> export(
      Actor actor, String resource, String keyword, String status) {
    actor.require(resource, "export");
    access(actor, resource, "view");
    var q = query(actor, resource, keyword, status);
    if (db.count("SELECT COUNT(*) " + q.from(), q.args()) > 100000)
      throw Api.bad("单次最多导出10万条，请缩小筛选范围");
    return db.rows(
        "SELECT " + spec(resource).columns() + " " + q.from() + " ORDER BY r.id DESC", q.args());
  }

  @Transactional
  public long create(Actor actor, String resource, Map<String, Object> body) {
    access(actor, resource, "create");
    var spec = spec(resource);
    if (spec.writable().isEmpty()) throw Api.denied();
    var data = validate(spec, body, true);
    if (resource.equals("announcements")) {
      data.put("creator", actor.name());
      if ("已发布".equals(data.get("status")))
        data.put("published_at", java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")));
    }
    long id = db.insert(spec.table(), data);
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
        && !Set.of("草稿", "已发布", "已下架").contains(Objects.toString(data.get("status"), "")))
      throw Api.bad("公告状态不正确");
    return data;
  }

  @Transactional
  public void update(Actor actor, String resource, long id, Map<String, Object> body) {
    access(actor, resource, "edit");
    var spec = spec(resource);
    if (spec.writable().isEmpty()) throw Api.denied();
    var data = validate(spec, body, false);
    if (data.isEmpty()) throw Api.bad("没有需要更新的字段");
    var current =
        db.one(
            "SELECT id"
                + (resource.equals("announcements") ? ",published_at" : "")
                + " FROM "
                + spec.table()
                + " WHERE id=:id FOR UPDATE",
            Map.of("id", id));
    if (resource.equals("announcements")
        && "已发布".equals(data.get("status"))
        && current.get("published_at") == null)
      data.put("published_at", java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")));
    String sets = String.join(",", data.keySet().stream().map(k -> "`" + k + "`=:" + k).toList());
    data.put("id", id);
    db.update("UPDATE " + spec.table() + " SET " + sets + ",updated_at=NOW(6) WHERE id=:id", data);
    audit.record(actor, "update", spec.table(), id);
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
