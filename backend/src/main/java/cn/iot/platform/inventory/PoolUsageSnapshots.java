package cn.iot.platform.inventory;

import cn.iot.platform.common.Db;
import java.math.BigDecimal;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Customer-pool display snapshots. All capacities and usage are stored in MB. */
@Service
public class PoolUsageSnapshots {
  private static final Logger log = LoggerFactory.getLogger(PoolUsageSnapshots.class);
  private final Db db;
  public PoolUsageSnapshots(Db db) { this.db = db; }

  @Scheduled(fixedDelayString="${pool-snapshots.refresh-delay-ms:60000}", initialDelayString="${pool-snapshots.initial-delay-ms:60000}")
  public void refreshAll() {
    try {
      long last = 0;
      while (true) {
        var pools = db.rows("SELECT id FROM agent_traffic_pools WHERE id>:last ORDER BY id LIMIT 100", Map.of("last", last));
        if (pools.isEmpty()) return;
        var ids = pools.stream().map(p -> ((Number)p.get("id")).longValue()).toList();
        refresh(ids);
        last = ids.getLast();
      }
    } catch (RuntimeException ex) {
      log.warn("Failed to refresh customer pool usage snapshots", ex);
    }
  }

  public void refreshStale(List<Long> ids) {
    if (ids.isEmpty()) return;
    var rows = db.rows("SELECT p.id FROM agent_traffic_pools p LEFT JOIN pool_usage_snapshots s ON s.pool_id=p.id "
        + "WHERE p.id IN (:ids) AND (s.id IS NULL OR s.month<>DATE_FORMAT(NOW(),'%Y-%m') "
        + "OR s.computed_at<DATE_SUB(NOW(), INTERVAL 300 SECOND))", Map.of("ids", ids));
    refresh(rows.stream().map(r -> ((Number)r.get("id")).longValue()).toList());
  }

  public void refresh(List<Long> ids) {
    if (ids.isEmpty()) return;
    String eligible = "c.id IS NOT NULL AND NOT (COALESCE(c.status,'') IN ('suspend_keep','停机保号') "
        + "AND c.keep_number_start_at IS NOT NULL AND c.keep_number_start_at<DATE_FORMAT(NOW(),'%Y-%m-01'))";
    String cap = "COALESCE(c.package_capacity,0)*CASE WHEN UPPER(TRIM(COALESCE(c.capacity_unit,'')))='GB' THEN 1024 ELSE 1 END";
    var rows = db.rows("SELECT p.id,COUNT(c.id) raw_cards,"
        + "SUM(CASE WHEN " + eligible + " THEN 1 ELSE 0 END) total_cards,"
        + "SUM(CASE WHEN " + eligible + " AND c.status='active' THEN 1 ELSE 0 END) activated_cards,"
        + "ROUND(SUM(CASE WHEN " + eligible + " THEN " + cap + " ELSE 0 END),2) total_capacity_mb,"
        + "ROUND(SUM(CASE WHEN " + eligible + " AND c.status='active' THEN " + cap + " ELSE 0 END),2) actual_capacity_mb,"
        + "ROUND(SUM(CASE WHEN " + eligible + " AND c.topup_month=DATE_FORMAT(NOW(),'%Y-%m') THEN COALESCE(c.month_topup_mb,0) ELSE 0 END) "
        + "+ CASE WHEN COUNT(c.id)>0 AND p.pool_topup_month=DATE_FORMAT(NOW(),'%Y-%m') THEN COALESCE(p.pool_topup_mb,0) ELSE 0 END,2) topup_capacity_mb,"
        + "ROUND(SUM(CASE WHEN " + eligible + " THEN COALESCE(c.flow_used,0) ELSE 0 END),2) used_capacity_mb "
        + "FROM agent_traffic_pools p LEFT JOIN cards c ON c.agent_pool_id=p.id AND c.deleted_at IS NULL "
        + "WHERE p.id IN (:ids) GROUP BY p.id,p.pool_topup_month,p.pool_topup_mb", Map.of("ids",ids));
    for (var row : rows) {
      var values = new HashMap<String,Object>(row);
      BigDecimal remaining = decimal(row.get("actual_capacity_mb")).add(decimal(row.get("topup_capacity_mb")))
          .subtract(decimal(row.get("used_capacity_mb")));
      values.put("remaining_capacity_mb",remaining);
      db.update("INSERT INTO pool_usage_snapshots (pool_id,month,total_cards,activated_cards,total_capacity_mb,actual_capacity_mb,topup_capacity_mb,used_capacity_mb,remaining_capacity_mb,computed_at) "
          + "VALUES (:id,DATE_FORMAT(NOW(),'%Y-%m'),:total_cards,:activated_cards,:total_capacity_mb,:actual_capacity_mb,:topup_capacity_mb,:used_capacity_mb,:remaining_capacity_mb,NOW(6)) "
          + "ON DUPLICATE KEY UPDATE month=VALUES(month),total_cards=VALUES(total_cards),activated_cards=VALUES(activated_cards),"
          + "total_capacity_mb=VALUES(total_capacity_mb),actual_capacity_mb=VALUES(actual_capacity_mb),topup_capacity_mb=VALUES(topup_capacity_mb),"
          + "used_capacity_mb=VALUES(used_capacity_mb),remaining_capacity_mb=VALUES(remaining_capacity_mb),computed_at=VALUES(computed_at)",values);
    }
  }
  private static BigDecimal decimal(Object value) { return new BigDecimal(value.toString()); }
}
