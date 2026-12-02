package cn.iot.platform.identity;

import cn.iot.platform.common.Api;
import java.util.Map;
import org.springframework.security.core.context.SecurityContextHolder;

public record Actor(
    long id,
    String type,
    String account,
    String name,
    String roleCode,
    Map<String, Map<String, Boolean>> permissions) {
  public static Actor current() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !(auth.getPrincipal() instanceof Actor actor)) throw Api.unauthenticated();
    return actor;
  }

  public boolean admin() {
    return "admin".equals(type);
  }

  public boolean superAdmin() {
    return admin() && "SUPER_ADMIN".equals(roleCode);
  }

  public static String permissionKey(String module) {
    return switch (module) {
      case "dashboard" -> "/";
      case "cards", "sim-cards" -> "/sim_cards";
      case "sim-card-inventories" -> "/sim_card_inventories";
      case "orders" -> "/agent_purchase_orders";
      case "recharge-orders" -> "/account_recharge";
      case "wallet-logs" -> "/wallets";
      case "business-persons" -> "/businesses";
      case "admin-users" -> "/user_management";
      case "async-tasks" -> "/batch_operation_records";
      default -> "/" + module.replace('-', '_');
    };
  }

  public boolean allowed(String module, String action) {
    return superAdmin()
        || admin()
            && Boolean.TRUE.equals(
                permissions.getOrDefault(permissionKey(module), Map.of()).get(action));
  }

  public void require(String module, String action) {
    if (!allowed(module, action)) throw Api.denied();
  }

  public void requireSuper() {
    if (!superAdmin()) throw Api.denied();
  }

  public void requireClient() {
    if (!"client".equals(type)) throw Api.denied();
  }
}
