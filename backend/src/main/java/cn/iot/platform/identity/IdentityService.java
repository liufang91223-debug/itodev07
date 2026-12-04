package cn.iot.platform.identity;

import cn.iot.platform.common.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdentityService {
  private final Db db;
  private final Passwords passwords;
  private final Tokens tokens;
  private final ObjectMapper json;
  private final Audit audit;
  private final String dummyHash;

  public IdentityService(
      Db db, Passwords passwords, Tokens tokens, ObjectMapper json, Audit audit) {
    this.db = db;
    this.passwords = passwords;
    this.tokens = tokens;
    this.json = json;
    this.audit = audit;
    dummyHash = passwords.hash(UUID.randomUUID().toString());
  }

  private static long number(Object n) {
    return ((Number) n).longValue();
  }

  private Map<String, Map<String, Boolean>> permissions(long roleId) {
    var result = new LinkedHashMap<String, Map<String, Boolean>>();
    for (var row :
        db.rows(
            "SELECT menu_key,permissions FROM role_menu_permissions WHERE role_id=:id",
            Map.of("id", roleId))) {
      try {
        result.put(
            (String) row.get("menu_key"),
            json.readValue(
                Objects.toString(row.get("permissions"), "{}"),
                new TypeReference<Map<String, Boolean>>() {}));
      } catch (Exception ignored) {
        /* Invalid legacy grants fail closed. */
      }
    }
    return result;
  }

  public Actor load(Tokens.Subject subject) {
    if ("admin".equals(subject.type())) {
      var rows =
          db.rows(
              "SELECT a.*,r.name role_name,r.code role_code,r.status role_status FROM admin_users a"
                  + " JOIN roles r ON r.id=a.role_id WHERE a.id=:id AND a.status=1 AND r.status=1",
              Map.of("id", subject.id()));
      if (rows.size() != 1) throw Api.unauthenticated();
      var r = rows.getFirst();
      checkVersion(subject, (String) r.get("password"));
      return new Actor(
          subject.id(),
          "admin",
          (String) r.get("login_account"),
          (String) r.get("name"),
          (String) r.get("role_code"),
          permissions(number(r.get("role_id"))));
    }
    var rows =
        db.rows(
            "SELECT id,login_account,name,login_password,login_session_version FROM agents WHERE"
                + " id=:id AND account_enabled=1 AND status=1 AND deleted_at IS NULL",
            Map.of("id", subject.id()));
    if (rows.size() != 1) throw Api.unauthenticated();
    var r = rows.getFirst();
    checkVersion(subject, clientCredential((String) r.get("login_password"), r));
    return new Actor(
        subject.id(),
        "client",
        (String) r.get("login_account"),
        (String) r.get("name"),
        "CLIENT",
        Map.of());
  }

  private void checkVersion(Tokens.Subject s, String hash) {
    if (s.version() == null
        || hash == null
        || !MessageDigest.isEqual(
            s.version().getBytes(StandardCharsets.UTF_8),
            tokens.version(hash).getBytes(StandardCharsets.UTF_8))) throw Api.unauthenticated();
  }

  private String clientCredential(String hash, Map<String, Object> row) {
    long version = Values.id(row, "login_session_version");
    return hash == null ? null : version == 0 ? hash : hash + ":session:" + version;
  }

  @Transactional
  public Map<String,Object> loginAsClient(Actor actor,long id) {
    actor.require("agents","view");actor.require("agents","edit");
    var row=db.one("SELECT id,login_password,login_session_version FROM agents WHERE id=:id AND deleted_at IS NULL AND status=1 AND account_enabled=1 FOR SHARE",Map.of("id",id));
    String hash=(String)row.get("login_password");
    if(hash==null||hash.isBlank())throw Api.conflict("该客户尚未设置登录密码");
    audit.record(actor,"login_as_client","agents",id);
    return Map.of("token",tokens.issue(id,"client",clientCredential(hash,row)));
  }

  public void checkRate(String type, String account, String ip) {
    try {
      String key =
          HexFormat.of()
              .formatHex(
                  MessageDigest.getInstance("SHA-256")
                      .digest((type + ":" + account + ":" + ip).getBytes(StandardCharsets.UTF_8)));
      db.update(
          "INSERT INTO login_rate_limits (bucket_key,attempts,window_start) VALUES (:key,1,NOW(6))"
              + " ON DUPLICATE KEY UPDATE attempts=IF(window_start<DATE_SUB(NOW(6),INTERVAL 15"
              + " MINUTE),1,attempts+1),window_start=IF(window_start<DATE_SUB(NOW(6),INTERVAL 15"
              + " MINUTE),NOW(6),window_start)",
          Map.of("key", key));
      if (db.count(
              "SELECT attempts FROM login_rate_limits WHERE bucket_key=:key", Map.of("key", key))
          > 20) throw new Api.Failure(429, 3002, "尝试次数过多，请15分钟后重试");
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  @Transactional
  public Map<String, Object> login(String type, String account, String password) {
    if (account == null
        || account.isBlank()
        || account.length() > 100
        || password == null
        || password.length() > 1024) throw Api.bad("请输入有效账号和密码");
    boolean admin = "admin".equals(type);
    var rows =
        db.rows(
            admin
                ? "SELECT a.*,r.name role_name,r.code role_code,r.status role_status FROM"
                    + " admin_users a JOIN roles r ON a.role_id=r.id WHERE"
                    + " a.login_account=:account FOR UPDATE"
                : "SELECT * FROM agents WHERE login_account=:account AND deleted_at IS NULL FOR"
                    + " UPDATE",
            Map.of("account", account));
    String field = admin ? "password" : "login_password";
    if (rows.size() != 1) {
      passwords.verify(password, dummyHash);
      throw new Api.Failure(401, 1002, "账号或密码不正确");
    }
    var r = rows.getFirst();
    if (!admin && Values.id(r, "account_enabled") != 1) {
      passwords.verify(password, dummyHash);
      throw new Api.Failure(401, 1002, "账号或密码不正确");
    }
    String hash = (String) r.get(field);
    if (!passwords.verify(password, hash)) throw new Api.Failure(401, 1002, "账号或密码不正确");
    if (number(r.get("status")) != 1 || admin && number(r.get("role_status")) != 1)
      throw new Api.Failure(403, 1003, "账号或角色已被冻结");
    long id = number(r.get("id"));
    if (!passwords.modern(hash)) {
      String upgraded = passwords.upgrade(password);
      if (upgraded != null) {
        hash = upgraded;
        db.update(
            "UPDATE "
                + (admin ? "admin_users" : "agents")
                + " SET "
                + field
                + "=:hash,updated_at=NOW(6) WHERE id=:id",
            Map.of("hash", hash, "id", id));
      }
    }
    Actor actor =
        new Actor(
            id,
            type,
            account,
            (String) r.get("name"),
            admin ? (String) r.get("role_code") : "CLIENT",
            admin ? permissions(number(r.get("role_id"))) : Map.of());
    String token = tokens.issue(id, type, admin ? hash : clientCredential(hash, r));
    var user = new LinkedHashMap<String, Object>();
    for (String k :
        admin
            ? List.of("id", "login_account", "name", "role_id", "role_name", "status")
            : List.of("id", "login_account", "name", "agent_level", "parent_id", "status"))
      user.put(k, r.get(k));
    user.put("role_code", actor.roleCode());
    if (admin)
      db.update(
          "UPDATE admin_users SET"
              + " login_count=COALESCE(login_count,0)+1,last_login_time=NOW(6),updated_at=NOW(6)"
              + " WHERE id=:id",
          Map.of("id", id));
    audit.record(actor, "login", admin ? "admin_users" : "agents", id);
    if (!admin) {
      user.put("phone", Objects.toString(r.get("phone"), ""));
      user.put("role", "agent");
      user.put("agentId", id);
    }
    var response = new LinkedHashMap<String, Object>();
    response.put("token", token);
    response.put("user", user);
    response.put("permissions", actor.permissions());
    if (!admin) response.put("accessToken", token);
    return response;
  }

  public Map<String, Object> me(Actor actor) {
    var user = new LinkedHashMap<String, Object>();
    user.put("id", actor.id());
    user.put("name", actor.name());
    user.put("login_account", actor.account());
    user.put("role_code", actor.roleCode());
    user.put("type", actor.type());
    if (!actor.admin())
      user.putAll(
          db.one(
              "SELECT agent_level,parent_id,status FROM agents WHERE id=:id",
              Map.of("id", actor.id())));
    return Map.of("user", user, "permissions", actor.permissions());
  }

  @Transactional
  public void changePassword(Actor actor, String oldPassword, String newPassword) {
    String table = actor.admin() ? "admin_users" : "agents",
        field = actor.admin() ? "password" : "login_password";
    var r =
        db.one(
            "SELECT " + field + " FROM " + table + " WHERE id=:id FOR UPDATE",
            Map.of("id", actor.id()));
    if (!passwords.verify(oldPassword, (String) r.get(field))) throw Api.bad("原密码不正确");
    db.update(
        "UPDATE " + table + " SET " + field + "=:hash,updated_at=NOW(6) WHERE id=:id",
        Map.of("hash", passwords.hash(newPassword), "id", actor.id()));
    audit.record(actor, "change_password", table, actor.id());
  }
}
