package cn.iot.platform.inventory;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;

public final class ClientExpiryScope {
  private ClientExpiryScope() {}

  // A timestamp exactly at the start of a month belongs to the previous month.
  public static final String PREDICATE =
      "c.agent_id=:viewer AND c.deleted_at IS NULL AND c.status='active'"
          + " AND c.base_product_id NOT IN (SELECT id FROM base_products WHERE billing_mode='after_pay')"
          + " AND c.expire_time>:start AND c.expire_time<=:end";

  public static Map<String, Object> parameters(long viewer, YearMonth month) {
    var start = month.atDay(1).atStartOfDay();
    var args = new HashMap<String, Object>();
    args.put("viewer", viewer);
    args.put("start", start);
    args.put("next", start.plusMonths(1));
    args.put("second", start.plusMonths(2));
    args.put("end", start.plusMonths(3));
    return args;
  }
}
