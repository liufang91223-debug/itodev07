package cn.iot.platform.inventory;

import cn.iot.platform.identity.Actor;
import java.util.Map;

public final class CardScope {
  private CardScope() {}

  public static String visible(Actor actor, Map<String, Object> args) {
    String predicate = "c.deleted_at IS NULL";
    if (!actor.admin()) {
      actor.requireClient();
      args.put("viewer", actor.id());
      predicate +=
          " AND (c.agent_id=:viewer OR c.current_holder_agent_id IN (SELECT v.id FROM agents v JOIN"
              + " agents me ON me.id=:viewer WHERE v.deleted_at IS NULL AND (v.id=me.id OR v.path"
              + " LIKE CONCAT(me.path,'/%'))))";
    }
    return predicate;
  }
}
