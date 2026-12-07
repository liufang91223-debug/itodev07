package cn.iot.platform.identity;

import cn.iot.platform.common.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AgentService {
  private final Db db;
  private final Passwords passwords;
  private final Audit audit;
  private final CustomerContacts contacts;
  public static final String COLUMNS =
      "a.id,a.name,a.phone,a.agent_level,a.parent_id,a.path,a.status,a.remark,a.city,a.login_account,a.account_enabled,CASE"
          + " WHEN NULLIF(a.login_password,'') IS NULL THEN 0 ELSE 1 END"
          + " has_credentials,a.contact_person,a.email,a.sales_person,a.manager_id,(SELECT b.name"
          + " FROM business_persons b WHERE b.id=a.manager_id)"
          + " manager_name,a.legal_representative,a.business_license_no,a.registered_address,a.registered_capital,a.signing_entity,a.finance_id,a.service_hotline,a.postpaid_permission,a.overage_exempt,(SELECT"
          + " COUNT(*) FROM agent_vpdn_groups vg WHERE vg.agent_id=a.id)"
          + " vpdn_group_count,a.enterprise_count,a.created_at,a.updated_at,COALESCE(w.balance,0)"
          + " balance,COALESCE(w.credit_limit,0) credit_limit,COALESCE(w.credit_used,0)"
          + " credit_used,COALESCE(w.frozen_amount,0) frozen_amount,p.name parent_name,(SELECT"
          + " COUNT(*) FROM cards c WHERE c.agent_id=a.id AND c.deleted_at IS NULL) card_count";
  private static final Map<String, Integer> TEXT =
      Map.ofEntries(
          Map.entry("name", 64),
          Map.entry("short_name", 4),
          Map.entry("phone", 20),
          Map.entry("remark", 256),
          Map.entry("city", 50),
          Map.entry("login_account", 100),
          Map.entry("contact_person", 50),
          Map.entry("email", 100),
          Map.entry("sales_person", 50),
          Map.entry("legal_representative", 100),
          Map.entry("business_license_no", 50),
          Map.entry("registered_address", 500),
          Map.entry("signing_entity", 100),
          Map.entry("finance_id", 50),
          Map.entry("service_hotline", 20));
  private static final Set<String> FIELDS;

  static {
    var f = new HashSet<>(TEXT.keySet());
    f.addAll(
        List.of(
            "login_password",
            "logo_data",
            "account_enabled",
            "confirm_account_disable",
            "manager_id",
            "registered_capital",
            "contacts",
            "agent_level",
            "parent_id",
            "status",
            "postpaid_permission",
            "overage_exempt",
            "credit_limit",
            "balance"));
    FIELDS = Set.copyOf(f);
  }

  public AgentService(Db db, Passwords passwords, Audit audit, CustomerContacts contacts) {
    this.db = db;
    this.passwords = passwords;
    this.audit = audit;
    this.contacts = contacts;
  }

  public Map<String, Object> list(
      Actor actor, int page, int size, String keyword, Integer status, Integer level) {
    return list(actor, page, size, keyword, status, level, Map.of());
  }

  public Map<String, Object> list(
      Actor actor,
      int page,
      int size,
      String keyword,
      Integer status,
      Integer level,
      Map<String, String> filters) {
    actor.require("agents", "view");
    var args = new HashMap<String, Object>();
    String from =
        "FROM agents a LEFT JOIN wallets w ON w.agent_id=a.id LEFT JOIN agents p ON"
            + " p.id=a.parent_id WHERE a.deleted_at IS NULL";
    if (keyword != null && !keyword.isBlank()) {
      from +=
          " AND (a.name LIKE :q OR a.phone LIKE :q OR a.login_account LIKE :q OR a.contact_person"
              + " LIKE :q OR EXISTS (SELECT 1 FROM customer_contacts cc WHERE cc.customer_id=a.id"
              + " AND (cc.name LIKE :q OR cc.phone LIKE :q OR cc.email LIKE :q)))";
      args.put("q", "%" + keyword.trim() + "%");
    }
    if (status != null) {
      from += " AND a.status=:status";
      args.put("status", status);
    }
    if (level != null) {
      from += " AND a.agent_level=:level";
      args.put("level", level);
    }
    var f = new ListFilters(filters, args);
    f.equal("agent_id", "a.id")
        .equal("parent_id", "a.parent_id")
        .like("agent_name", "a.name").like("phone", "a.phone")
        .like("parent_name", "p.name")
        .like("city", "a.city")
        .like("contact_person", "a.contact_person")
        .like("email", "a.email")
        .like("sales_person", "a.sales_person")
        .like("signing_entity", "a.signing_entity")
        .like("login_account", "a.login_account")
        .equal("postpaid_permission", "a.postpaid_permission")
        .dates("from_date", "to_date", "a.created_at");
    return db.paginate(from + f, COLUMNS, "a.id DESC", args, page, size);
  }

  public Map<String, Object> detail(Actor actor, long id) {
    actor.require("agents", "view");
    var result =
        new LinkedHashMap<String, Object>(
            db.one(
                "SELECT "
                    + COLUMNS + ",a.short_name,a.logo_data"
                    + " FROM agents a LEFT JOIN wallets w ON w.agent_id=a.id LEFT JOIN agents p ON"
                    + " p.id=a.parent_id WHERE a.id=:id AND a.deleted_at IS NULL",
                Map.of("id", id)));
    result.put("contacts", contacts.list(id));
    return result;
  }

  public Map<String, Object> formOptions(Actor actor) {
    actor.require("agents", "view");
    return Map.of(
        "managers",
        db.rows("SELECT id,name FROM business_persons WHERE status=1 ORDER BY name,id", Map.of()),
        "parents",
        db.rows(
            "SELECT id,name,agent_level FROM agents WHERE status=1 AND deleted_at IS NULL AND"
                + " agent_level IN (1,2) ORDER BY name,id",
            Map.of()));
  }

  @Transactional
  public long create(Actor actor, Map<String, Object> body) {
    actor.require("agents", "create");
    Values.only(body, FIELDS);
    var data = profile(body, true);
    manager(body, data, true);
    accountState(body, data, null);
    int level = (int) Values.integer(body.getOrDefault("agent_level", 1), "agent_level", 1, 3);
    data.put("agent_level", level);
    String parentPath = "";
    if (level == 1) {
      if (body.get("parent_id") != null) throw Api.bad("一级客户不能指定上级");
    } else {
      long parentId = Values.integer(body.get("parent_id"), "parent_id", 1, Long.MAX_VALUE);
      var parent =
          db.one(
              "SELECT id,path,agent_level FROM agents WHERE id=:id AND deleted_at IS NULL AND"
                  + " status=1 FOR UPDATE",
              Map.of("id", parentId));
      if (Values.id(parent, "agent_level") != level - 1) throw Api.bad("上级客户的层级不匹配");
      data.put("parent_id", parentId);
      parentPath = (String) parent.get("path");
    }
    var credit = Values.money(body.getOrDefault("credit_limit", 0), "credit_limit", true);
    var balance = Values.money(body.getOrDefault("balance", 0), "balance", true);
    data.put("path", "/pending");
    long id = db.insert("agents", data);
    db.update(
        "UPDATE agents SET path=:path WHERE id=:id",
        Map.of("id", id, "path", parentPath + "/" + id));
    if (level > 1 && (balance.signum() > 0 || credit.signum() > 0))
      throw Api.bad("下级单位不单独设置余额或信用额度");
    long wallet =
        level == 1
            ? db.insert(
                "wallets", Map.of("agent_id", id, "balance", balance, "credit_limit", credit))
            : 0;
    if (balance.signum() > 0)
      db.insert(
          "wallet_logs",
          Map.of(
              "wallet_id",
              wallet,
              "amount",
              balance,
              "balance_before",
              BigDecimal.ZERO,
              "balance_after",
              balance,
              "log_type",
              "admin",
              "remark",
              "开户初始余额"));
    if (body.containsKey("contacts")) contacts.save(id, body.get("contacts"));
    else if (body.get("contact_person") instanceof String name && !name.isBlank()) {
      var legacy = new HashMap<String, Object>();
      legacy.put("name", name);
      legacy.put("phone", body.get("phone"));
      legacy.put("email", body.get("email"));
      legacy.put("is_default", true);
      contacts.save(id, List.of(legacy));
    }
    audit.record(actor, "create", "agents", id);
    return id;
  }

  private Map<String, Object> profile(Map<String, Object> body, boolean create) {
    var data = new LinkedHashMap<String, Object>();
    if (body.containsKey("logo_data")) data.put("logo_data", CustomerLogo.validate(body.get("logo_data")));
    for (var entry : TEXT.entrySet())
      if (body.containsKey(entry.getKey()) || create && entry.getKey().equals("name")) {
        String value =
            Values.text(body, entry.getKey(), entry.getValue(), entry.getKey().equals("name"));
        if (entry.getKey().equals("login_account") && value != null && value.isBlank())
          value = null;
        data.put(entry.getKey(), value);
      }
    if (body.containsKey("login_password")
        && body.get("login_password") != null
        && !body.get("login_password").toString().isBlank())
      data.put("login_password", passwords.hash(Values.text(body, "login_password", 72, true)));
    if (body.containsKey("status"))
      data.put("status", Values.integer(body.get("status"), "status", 1, 2));
    if (body.containsKey("overage_exempt"))
      data.put(
          "overage_exempt", Values.integer(body.get("overage_exempt"), "overage_exempt", 0, 1));
    if (body.containsKey("postpaid_permission")) {
      if (!(body.get("postpaid_permission") instanceof Boolean))
        throw Api.bad("postpaid_permission 必须为布尔值");
      data.put("postpaid_permission", body.get("postpaid_permission"));
    }
    return data;
  }

  @Transactional
  public void update(Actor actor, long id, Map<String, Object> body) {
    actor.require("agents", "edit");
    Values.only(body, FIELDS);
    if (body.containsKey("parent_id")
        || body.containsKey("agent_level")
        || body.containsKey("balance")) throw Api.bad("客户层级和余额不可通过资料编辑修改");
    var current =
        db.one(
            "SELECT"
                + " id,agent_level,account_enabled,login_account,login_password,login_session_version"
                + " FROM agents WHERE id=:id AND deleted_at IS NULL FOR UPDATE",
            Map.of("id", id));
    var data = profile(body, false);
    manager(body, data, false);
    accountState(body, data, current);
    if (!data.isEmpty()) {
      var args = new HashMap<String, Object>(data);
      args.put("id", id);
      String sets = String.join(",", data.keySet().stream().map(k -> "`" + k + "`=:" + k).toList());
      db.update("UPDATE agents SET " + sets + ",updated_at=NOW(6) WHERE id=:id", args);
    }
    if (body.containsKey("credit_limit")) {
      if (Values.id(current, "agent_level") != 1) throw Api.bad("下级单位不单独设置信用额度");
      var credit = Values.money(body.get("credit_limit"), "credit_limit", true);
      if (db.update(
              "UPDATE wallets SET credit_limit=:credit,updated_at=NOW(6) WHERE agent_id=:id AND"
                  + " credit_used<=:credit",
              Map.of("id", id, "credit", credit))
          != 1) throw Api.conflict("信用额度不能低于已使用额度，且客户必须有钱包");
    }
    if (body.containsKey("contacts")) contacts.save(id, body.get("contacts"));
    else contacts.synchronizeLegacy(id, body);
    audit.record(actor, "update", "agents", id);
  }

  private void manager(Map<String, Object> body, Map<String, Object> data, boolean create) {
    if (create || body.containsKey("manager_id")) {
      long id = Values.integer(body.get("manager_id"), "客户经理", 1, Long.MAX_VALUE);
      var people =
          db.rows(
              "SELECT id,name FROM business_persons WHERE id=:id AND status=1 FOR SHARE",
              Map.of("id", id));
      if (people.isEmpty()) throw Api.bad("请选择系统内的在职客户经理");
      data.put("manager_id", id);
      data.put("sales_person", people.getFirst().get("name"));
    }
    if (body.containsKey("registered_capital"))
      data.put(
          "registered_capital",
          body.get("registered_capital") == null
              ? null
              : Values.money(body.get("registered_capital"), "注册资本", true));
  }

  private void accountState(
      Map<String, Object> body, Map<String, Object> data, Map<String, Object> current) {
    for (String key : List.of("account_enabled", "confirm_account_disable"))
      if (body.containsKey(key) && !(body.get(key) instanceof Boolean))
        throw Api.bad(key + " 必须为布尔值");
    boolean wasEnabled = current != null && Values.id(current, "account_enabled") == 1;
    boolean enabled = (boolean) body.getOrDefault("account_enabled", wasEnabled);
    if (wasEnabled && !enabled) {
      if (!Boolean.TRUE.equals(body.get("confirm_account_disable")))
        throw Api.bad("关闭已开启的账号需要二次确认");
      data.put("login_session_version", Values.id(current, "login_session_version") + 1);
    }
    if (enabled) {
      Object account =
          data.getOrDefault("login_account", current == null ? null : current.get("login_account"));
      Object password =
          data.getOrDefault(
              "login_password", current == null ? null : current.get("login_password"));
      if (account == null || account.toString().isBlank()) throw Api.bad("开启账号时必须填写登录账号");
      if (password == null || password.toString().isBlank()) throw Api.bad("首次开启账号时必须设置登录密码");
    } else {
      for (String key : List.of("login_account", "login_password"))
        if (body.get(key) != null && !body.get(key).toString().isBlank())
          throw Api.bad("请先开启账号，再维护登录账号和密码");
      data.remove("login_account");
      data.remove("login_password");
    }
    data.put("account_enabled", enabled ? 1 : 0);
  }

  @Transactional
  public void delete(Actor actor, long id) {
    actor.require("agents", "delete");
    var agent =
        db.one(
            "SELECT path FROM agents WHERE id=:id AND deleted_at IS NULL FOR UPDATE",
            Map.of("id", id));
    db.update(
        "UPDATE agents SET deleted_at=NOW(6),updated_at=NOW(6),status=2 WHERE deleted_at IS NULL"
            + " AND (id=:id OR path LIKE :descendants)",
        Map.of("id", id, "descendants", agent.get("path") + "/%"));
    audit.record(actor, "delete_subtree", "agents", id);
  }

  @Transactional
  public void toggle(Actor actor, long id) {
    actor.require("agents", "edit");
    if (db.update(
            "UPDATE agents SET status=IF(status=1,2,1),updated_at=NOW(6) WHERE id=:id AND"
                + " deleted_at IS NULL",
            Map.of("id", id))
        != 1) throw Api.missing();
    audit.record(actor, "toggle_status", "agents", id);
  }
}
