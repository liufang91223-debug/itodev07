package cn.iot.platform.identity;

import cn.iot.platform.common.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientPortal {
  private final Db db;
  private final Audit audit;
  private final Passwords passwords;
  private final ClientPolicy policy;
  private final CustomerContacts contacts;
  private static final Map<String, Integer> PROFILE =
      Map.of("contact_person", 50, "email", 100, "phone", 20, "city", 50, "remark", 256);

  public ClientPortal(
      Db db, Audit audit, Passwords passwords, ClientPolicy policy, CustomerContacts contacts) {
    this.db = db;
    this.audit = audit;
    this.passwords = passwords;
    this.policy = policy;
    this.contacts = contacts;
  }

  public Map<String, Object> profile(Actor actor) {
    policy.account(actor);
    return db.one(
        "SELECT"
            + " a.id,a.name,a.login_account,a.phone,a.agent_level,a.status,a.contact_person,a.email,a.city,a.sales_person,a.remark,a.created_at,COALESCE(w.credit_limit,0)"
            + " credit_limit,COALESCE(w.balance,0) balance FROM agents a LEFT JOIN wallets w ON"
            + " w.agent_id=a.id WHERE a.id=:id AND a.deleted_at IS NULL",
        Map.of("id", actor.id()));
  }

  public Map<String, Object> branding(Actor actor) {
    policy.account(actor);
    return db.one("SELECT short_name,logo_data FROM agents WHERE id=:id AND deleted_at IS NULL", Map.of("id", actor.id()));
  }

  @Transactional
  public void updateProfile(Actor actor, Map<String, Object> body) {
    policy.account(actor);
    db.one(
        "SELECT id FROM agents WHERE id=:id AND deleted_at IS NULL FOR UPDATE",
        Map.of("id", actor.id()));
    Values.only(body, PROFILE.keySet());
    var fields = new LinkedHashMap<String, Object>();
    for (var entry : PROFILE.entrySet())
      if (body.containsKey(entry.getKey()))
        fields.put(entry.getKey(), Values.text(body, entry.getKey(), entry.getValue(), false));
    if (fields.isEmpty()) throw Api.bad("没有需要更新的字段");
    String sets = String.join(",", fields.keySet().stream().map(k -> "`" + k + "`=:" + k).toList());
    fields.put("id", actor.id());
    db.update(
        "UPDATE agents SET " + sets + ",updated_at=NOW(6) WHERE id=:id AND deleted_at IS NULL",
        fields);
    contacts.synchronizeLegacy(actor.id(), body);
    audit.record(actor, "update_profile", "agents", actor.id());
  }

  public Map<String, Object> units(Actor actor, int page, int size, String keyword) { return units(actor, page, size, keyword, Map.of()); }
  public Map<String, Object> units(Actor actor, int page, int size, String keyword, Map<String, String> filters) {
    policy.account(actor);
    var args = new HashMap<String, Object>();
    args.put("id", actor.id());
    String from = "FROM agents a WHERE a.parent_id=:id AND a.deleted_at IS NULL";
    if (keyword != null && !keyword.isBlank()) {
      if (keyword.length() > 100) throw Api.bad("关键词过长");
      from += " AND (a.name LIKE :q OR a.login_account LIKE :q OR a.phone LIKE :q)";
      args.put("q", "%" + keyword.trim() + "%");
    }
    var independent = new ListFilters(filters, args).like("name", "a.name").like("login_account", "a.login_account").like("phone", "a.phone");
    return db.paginate(
        from + independent,
        "a.id,a.name,a.phone,a.agent_level,a.status,a.login_account,a.remark,a.created_at,(SELECT"
            + " COUNT(*) FROM agent_sim_cards c WHERE c.agent_id=a.id) card_count",
        "a.id DESC",
        args,
        page,
        size);
  }

  @Transactional
  public Map<String, Object> createUnit(Actor actor, Map<String, Object> body) {
    actor.requireClient();
    Values.only(body, Set.of("name", "phone", "login_account", "login_password", "remark"));
    // Lock the parent so concurrent subtree deletion cannot leave a newly active orphan.
    var parent =
        db.one(
            "SELECT id,path,agent_level FROM agents WHERE id=:id AND status=1 AND deleted_at IS"
                + " NULL FOR UPDATE",
            Map.of("id", actor.id()));
    long level = Values.id(parent, "agent_level");
    if (level >= 3) throw Api.bad("三级单位不能继续创建下级单位");
    var fields = new LinkedHashMap<String, Object>();
    fields.put("name", Values.text(body, "name", 64, true));
    fields.put("phone", Values.text(body, "phone", 20, false));
    fields.put("remark", Values.text(body, "remark", 256, false));
    fields.put("login_account", Values.text(body, "login_account", 100, true));
    fields.put("login_password", passwords.hash(Values.text(body, "login_password", 72, true)));
    fields.put("account_enabled", 1);
    fields.put("parent_id", actor.id());
    fields.put("agent_level", level + 1);
    fields.put("path", "/pending");
    long id = db.insert("agents", fields);
    db.update(
        "UPDATE agents SET path=:path WHERE id=:id",
        Map.of("id", id, "path", parent.get("path") + "/" + id));
    audit.record(actor, "create_sub_unit", "agents", id);
    return Map.of(
        "id",
        id,
        "name",
        fields.get("name"),
        "agent_level",
        level + 1,
        "login_account",
        fields.get("login_account"));
  }

  public void readNotification(Actor actor, long id) {
    actor.requireClient();
    var args = Map.of("id", id, "agent", actor.id());
    String owned = " WHERE id=:id AND target_type='agent' AND target_id=:agent";
    if (db.update("UPDATE notifications SET is_read=1" + owned + " AND is_read=0", args) == 0
        && db.count("SELECT COUNT(*) FROM notifications" + owned, args) == 0) {
      throw Api.missing();
    }
  }

  public Map<String, Object> notifications(
      Actor actor, int page, int size, Integer isRead, String keyword) { return notifications(actor, page, size, isRead, keyword, Map.of()); }
  public Map<String, Object> notifications(Actor actor, int page, int size, Integer isRead, String keyword, Map<String, String> filters) {
    actor.requireClient();
    var args = new HashMap<String, Object>();
    args.put("agent", actor.id());
    String from = "FROM notifications n WHERE n.target_type='agent' AND n.target_id=:agent";
    if (isRead != null) {
      if (isRead < 0 || isRead > 1) throw Api.bad("已读筛选不正确");
      from += " AND n.is_read=:read";
      args.put("read", isRead);
    }
    if (keyword != null && !keyword.isBlank()) {
      if (keyword.length() > 200) throw Api.bad("关键词过长");
      from += " AND n.content LIKE :q";
      args.put("q", "%" + keyword.trim() + "%");
    }
    var result =
        new LinkedHashMap<String, Object>(
            db.paginate(
                from + new ListFilters(filters, args).like("content", "n.content"),
                "n.id,n.notify_type,n.content,n.is_read,n.created_at",
                "n.created_at DESC,n.id DESC",
                args,
                page,
                size));
    // Preserve the original client notification contract as well as the shared table envelope.
    @SuppressWarnings("unchecked")
    var items = (List<Map<String, Object>>) result.get("items");
    var titles =
        Map.of(
            "system",
            "系统通知",
            "bill",
            "账单通知",
            "order",
            "订单通知",
            "recharge",
            "付款通知",
            "expire",
            "到期提醒",
            "card_status",
            "卡状态变更",
            "audit",
            "审核通知");
    for (var row : items) {
      row.put("title", titles.getOrDefault(Objects.toString(row.get("notify_type"), ""), ""));
      row.put("isRead", Values.id(row, "is_read") == 1);
      row.put("notifyType", row.get("notify_type"));
      row.put("createdAt", row.get("created_at"));
    }
    result.put(
        "data",
        Map.of(
            "items",
            items,
            "meta",
            Map.of(
                "page",
                page,
                "size",
                size,
                "total",
                result.get("total"),
                "totalPages",
                (((Number) result.get("total")).longValue() + size - 1) / size)));
    return result;
  }
}
