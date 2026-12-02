package cn.iot.platform.common;

import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class Audit {
  private final Db db;

  public Audit(Db db) {
    this.db = db;
  }

  public void record(Actor actor, String action, String target, long id) {
    db.insert(
        "audit_events",
        Map.of(
            "actor_id",
            actor.id(),
            "actor_type",
            actor.type(),
            "action",
            action,
            "target_type",
            target,
            "target_id",
            id));
  }
}
