package cn.iot.platform.common;

import cn.iot.platform.identity.Actor;
import jakarta.servlet.http.*;
import java.util.*;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Request outcomes are separate from transactional business events; no bodies or secrets are
 * logged.
 */
@Service
public class RequestAudit {
  private final Db db;

  public RequestAudit(Db db) {
    this.db = db;
  }

  public void record(
      Actor actor,
      HttpServletRequest request,
      HttpServletResponse response,
      long started,
      boolean failed) {
    if (actor == null
        || !actor.admin()
        || Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())) return;
    try {
      String path = request.getRequestURI();
      String[] parts = path.split("/");
      int status = failed ? 500 : response.getStatus();
      var data = new LinkedHashMap<String, Object>();
      data.put("admin_user_id", actor.id());
      data.put("admin_name", actor.name());
      data.put("login_account", actor.account());
      var roles =
          db.rows(
              "SELECT r.id,r.name FROM admin_users u JOIN roles r ON r.id=u.role_id WHERE u.id=:id",
              Map.of("id", actor.id()));
      if (!roles.isEmpty()) {
        data.put("role_id", roles.getFirst().get("id"));
        data.put("role_name", roles.getFirst().get("name"));
      }
      data.put("module", cut(parts.length > 4 ? parts[4] : "admin", 64));
      data.put("action_name", request.getMethod() + " " + cut(path, 110));
      data.put("method", request.getMethod());
      data.put("path", cut(path, 255));
      data.put("target", cut(path, 300));
      data.put("status_code", status);
      data.put("success", status < 400 ? 1 : 0);
      data.put("result_summary", "HTTP " + status);
      data.put("duration_ms", Math.max(0, (System.nanoTime() - started) / 1_000_000));
      data.put("request_id", response.getHeader("X-Request-ID"));
      db.insert("admin_operation_logs", data);
    } catch (RuntimeException ex) {
      LoggerFactory.getLogger(RequestAudit.class).warn("Unable to persist request audit", ex);
    }
  }

  private static String cut(String s, int max) {
    return s.length() > max ? s.substring(0, max) : s;
  }
}
