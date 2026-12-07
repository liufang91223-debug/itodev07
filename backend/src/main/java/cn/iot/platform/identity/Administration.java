package cn.iot.platform.identity;

import cn.iot.platform.common.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Administration {
  private final Db db;
  private final Audit audit;
  private final Passwords passwords;
  private final ObjectMapper json;

  public Administration(Db db, Audit audit, Passwords passwords, ObjectMapper json) {
    this.db = db;
    this.audit = audit;
    this.passwords = passwords;
    this.json = json;
  }

  public Map<String, Object> list(Actor actor, boolean roles, int page, int size, String keyword) {
    return list(actor, roles, page, size, keyword, Map.of());
  }

  public Map<String, Object> list(
      Actor actor, boolean roles, int page, int size, String keyword, Map<String, String> filters) {
    actor.requireSuper();
    var args = new HashMap<String, Object>();
    String from =
        roles
            ? "FROM roles r WHERE 1=1"
            : "FROM admin_users a JOIN roles r ON r.id=a.role_id WHERE 1=1";
    if (keyword != null && !keyword.isBlank()) {
      from += roles ? " AND r.name LIKE :q" : " AND (a.login_account LIKE :q OR a.name LIKE :q)";
      args.put("q", "%" + keyword + "%");
    }
    var f = new ListFilters(filters, args).equal("status", roles ? "r.status" : "a.status");
    if (!roles) f.equal("role_id", "a.role_id").like("role_name", "r.name").like("name", "a.name").like("login_account", "a.login_account");
    else f.like("name", "r.name");
    return db.paginate(
        from + f,
        roles
            ? "r.id,r.name,r.code,r.description,r.status,r.created_at,r.updated_at,(SELECT COUNT(*)"
                  + " FROM admin_users u WHERE u.role_id=r.id) user_count"
            : "a.id,a.login_account,a.name,a.phone,a.email,a.role_id,r.name role_name,r.code"
                + " role_code,a.status,a.login_count,a.last_login_time,a.created_at,a.updated_at",
        roles ? "r.id" : "a.id DESC",
        args,
        page,
        size);
  }

  public Map<String, Object> detail(Actor actor, boolean roles, long id) {
    actor.requireSuper();
    return db.one(
        roles
            ? "SELECT id,name,code,description,status,created_at,updated_at FROM roles WHERE id=:id"
            : "SELECT"
                  + " id,login_account,name,phone,email,role_id,status,login_count,last_login_time,created_at,updated_at"
                  + " FROM admin_users WHERE id=:id",
        Map.of("id", id));
  }

  @Transactional
  public long save(Actor actor, boolean role, Long id, Map<String, Object> body) {
    actor.requireSuper();
    db.one("SELECT id FROM bootstrap_lock WHERE id=1 FOR UPDATE", Map.of());
    Set<String> allowed =
        role
            ? Set.of("name", "description", "status")
            : Set.of("login_account", "name", "password", "phone", "email", "role_id", "status");
    Values.only(body, allowed);
    var data = new LinkedHashMap<String, Object>();
    Map<String, Integer> fields =
        role
            ? Map.of("name", 50, "description", 500)
            : Map.of("name", 100, "login_account", 100, "phone", 20, "email", 200);
    for (var f : fields.entrySet())
      if (body.containsKey(f.getKey())
          || id == null && (f.getKey().equals("name") || f.getKey().equals("login_account")))
        data.put(
            f.getKey(),
            Values.text(
                body,
                f.getKey(),
                f.getValue(),
                Set.of("name", "login_account").contains(f.getKey())));
    if (body.containsKey("status"))
      data.put("status", Values.integer(body.get("status"), "status", 1, 2));
    if (!role) {
      if (body.containsKey("password")
          && body.get("password") != null
          && !body.get("password").toString().isBlank())
        data.put("password", passwords.hash(Values.text(body, "password", 72, true)));
      if (id == null && !data.containsKey("password")) throw Api.bad("请输入初始密码");
      if (id == null || body.containsKey("role_id")) {
        long rid = Values.integer(body.get("role_id"), "role_id", 1, Long.MAX_VALUE);
        db.one("SELECT id FROM roles WHERE id=:id AND status=1", Map.of("id", rid));
        data.put("role_id", rid);
      }
    }
    String table = role ? "roles" : "admin_users";
    long target;
    if (id == null) target = db.insert(table, data);
    else {
      var existing =
          db.one("SELECT * FROM " + table + " WHERE id=:id FOR UPDATE", Map.of("id", id));
      if (role
          && "SUPER_ADMIN".equals(existing.get("code"))
          && data.containsKey("status")
          && !data.get("status").equals(1L)) throw Api.conflict("超级管理员角色不能冻结");
      if (!role) {
        long finalRole =
            data.containsKey("role_id")
                ? ((Number) data.get("role_id")).longValue()
                : Values.id(existing, "role_id");
        long finalStatus =
            data.containsKey("status")
                ? ((Number) data.get("status")).longValue()
                : Values.id(existing, "status");
        ensureSuperRemains(id, finalRole, finalStatus);
        if (id == actor.id() && finalStatus != 1) throw Api.conflict("不能冻结当前登录账号");
      }
      if (data.isEmpty()) throw Api.bad("没有需要修改的字段");
      String sets = String.join(",", data.keySet().stream().map(k -> "`" + k + "`=:" + k).toList());
      data.put("id", id);
      db.update("UPDATE " + table + " SET " + sets + ",updated_at=NOW(6) WHERE id=:id", data);
      target = id;
    }
    audit.record(actor, id == null ? "create" : "update", table, target);
    return target;
  }

  private void ensureSuperRemains(long id, long newRole, long newStatus) {
    if (newStatus == 1
        && db.count(
                "SELECT COUNT(*) FROM roles WHERE id=:id AND code='SUPER_ADMIN' AND status=1",
                Map.of("id", newRole))
            == 1) return;
    if (db.count(
            "SELECT COUNT(*) FROM admin_users a JOIN roles r ON r.id=a.role_id WHERE a.id<>:id AND"
                + " a.status=1 AND r.status=1 AND r.code='SUPER_ADMIN'",
            Map.of("id", id))
        == 0) throw Api.conflict("必须保留至少一个可用的超级管理员");
  }

  @Transactional
  public void delete(Actor actor, boolean role, long id) {
    actor.requireSuper();
    db.one("SELECT id FROM bootstrap_lock WHERE id=1 FOR UPDATE", Map.of());
    if (role) {
      var current = db.one("SELECT code FROM roles WHERE id=:id FOR UPDATE", Map.of("id", id));
      if ("SUPER_ADMIN".equals(current.get("code"))) throw Api.conflict("超级管理员角色不能删除");
      if (db.count("SELECT COUNT(*) FROM admin_users WHERE role_id=:id", Map.of("id", id)) > 0)
        throw Api.conflict("该角色仍有用户，不能删除");
      db.update("DELETE FROM role_menu_permissions WHERE role_id=:id", Map.of("id", id));
    } else {
      if (id == actor.id()) throw Api.conflict("不能删除当前登录账号");
      db.one("SELECT id FROM admin_users WHERE id=:id FOR UPDATE", Map.of("id", id));
      ensureSuperRemains(id, 0, 2);
    }
    if (db.update(
            "DELETE FROM " + (role ? "roles" : "admin_users") + " WHERE id=:id", Map.of("id", id))
        != 1) throw Api.missing();
    audit.record(actor, "delete", role ? "roles" : "admin_users", id);
  }

  public Map<String, Object> permissions(Actor actor, long id) {
    actor.requireSuper();
    db.one("SELECT id FROM roles WHERE id=:id", Map.of("id", id));
    var result = new LinkedHashMap<String, Object>();
    for (var row :
        db.rows(
            "SELECT menu_key,permissions FROM role_menu_permissions WHERE role_id=:id",
            Map.of("id", id)))
      try {
        result.put(
            (String) row.get("menu_key"),
            json.readValue(Objects.toString(row.get("permissions"), "{}"), Map.class));
      } catch (Exception e) {
        throw Api.conflict("历史权限配置格式错误，请重新配置");
      }
    return Map.of("role_id", id, "permissions", result);
  }

  @Transactional
  public void permissions(Actor actor, long id, Map<String, Object> body) {
    actor.requireSuper();
    Values.only(body, Set.of("permissions"));
    var role = db.one("SELECT id,code FROM roles WHERE id=:id FOR UPDATE", Map.of("id", id));
    if ("SUPER_ADMIN".equals(role.get("code"))) throw Api.conflict("超级管理员始终拥有所有权限，无需配置");
    if (!(body.get("permissions") instanceof Map<?, ?> tree) || tree.size() > 200)
      throw Api.bad("权限配置不正确");
    var rows = new ArrayList<Map<String, Object>>();
    for (var entry : tree.entrySet()) {
      if (!(entry.getKey() instanceof String key)
          || !key.matches("/[a-zA-Z0-9_/]*")
          || key.length() > 100
          || !(entry.getValue() instanceof Map<?, ?> grants)) throw Api.bad("权限项格式不正确");
      for (var grant : grants.entrySet())
        if (!Set.of(
                    "view",
                    "create",
                    "edit",
                    "delete",
                    "export",
                    "operate",
                    "batch_op",
                    "approve",
                    "send")
                .contains(grant.getKey())
            || !(grant.getValue() instanceof Boolean)) throw Api.bad("权限动作格式不正确");
      try {
        rows.add(
            Map.of("role_id", id, "menu_key", key, "permissions", json.writeValueAsString(grants)));
      } catch (Exception e) {
        throw Api.bad("权限配置不正确");
      }
    }
    db.update("DELETE FROM role_menu_permissions WHERE role_id=:id", Map.of("id", id));
    for (var row : rows) db.insert("role_menu_permissions", row);
    audit.record(actor, "set_permissions", "roles", id);
  }
}
