package cn.iot.platform.identity;

import cn.iot.platform.common.*;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class ClientPolicy {
  private final Db db;

  public ClientPolicy(Db db) {
    this.db = db;
  }

  public Map<String, Object> account(Actor actor) {
    actor.requireClient();
    return db.one(
        "SELECT id,agent_level,path FROM agents WHERE id=:id AND status=1 AND deleted_at IS NULL",
        Map.of("id", actor.id()));
  }

  public void requireFinance(Actor actor) {
    if (Values.id(account(actor), "agent_level") != 1) throw Api.denied();
  }
}
