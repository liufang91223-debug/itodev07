package cn.iot.platform.identity;

import cn.iot.platform.common.Db;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class Bootstrap implements ApplicationRunner {
  private final Db db;
  private final Passwords passwords;
  private final boolean enabled;
  private final String account, password;

  public Bootstrap(
      Db db,
      Passwords passwords,
      @Value("${app.bootstrap.enabled}") boolean enabled,
      @Value("${app.bootstrap.account}") String account,
      @Value("${app.bootstrap.password}") String password) {
    this.db = db;
    this.passwords = passwords;
    this.enabled = enabled;
    this.account = account;
    this.password = password;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    if (!enabled) return;
    if (account.isBlank() || account.length() > 100)
      throw new IllegalStateException("Invalid BOOTSTRAP_ACCOUNT");
    cn.iot.platform.config.SecretPolicy.require("BOOTSTRAP_PASSWORD", password, 12);
    passwords.validate(password);
    // Serialize first-start initialization across replicas, without overwriting any existing
    // account.
    db.one("SELECT id FROM bootstrap_lock WHERE id=1 FOR UPDATE", Map.of());
    if (db.count("SELECT COUNT(*) FROM admin_users", Map.of()) > 0) return;
    var roles = db.rows("SELECT id FROM roles WHERE code='SUPER_ADMIN'", Map.of());
    long role =
        roles.isEmpty()
            ? db.insert("roles", Map.of("name", "超级管理员", "code", "SUPER_ADMIN", "status", 1))
            : ((Number) roles.getFirst().get("id")).longValue();
    db.insert(
        "admin_users",
        Map.of(
            "login_account",
            account,
            "name",
            "系统管理员",
            "password",
            passwords.hash(password),
            "role_id",
            role,
            "status",
            1));
  }
}
