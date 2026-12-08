package cn.iot.platform.inventory;

import cn.iot.platform.common.Db;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Customer date import follows the original natural-month rule; carrier dates are never touched.
 */
@Service
public class CardCustomerDates {
  private final Db db;
  private final AdminCardList cards;

  public CardCustomerDates(Db db, AdminCardList cards) {
    this.db = db;
    this.cards = cards;
  }

  /** Client manual activation uses the click time, independently of carrier activation. */
  public List<String> manualActivate(long id) {
    var row = db.one("SELECT c.*,bp.service_cycle,bp.billing_mode FROM cards c LEFT JOIN agent_sim_cards sc ON sc.iccid=c.iccid LEFT JOIN base_products bp ON bp.id=COALESCE(sc.base_product_id,c.base_product_id) WHERE c.id=:id AND c.deleted_at IS NULL", Map.of("id", id));
    var cfg = cards.configurations(List.of(row.get("iccid"))).getOrDefault(row.get("iccid"), Map.of());
    long total = number(cfg.get("service_cycle"), number(row.get("service_cycle"), 0))
        * number(cfg.get("purchase_period_count"), 1) * number(cfg.get("period_count"), 1);
    var now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
    boolean postpaid = postpaid(cfg.getOrDefault("billing_mode", row.get("billing_mode")));
    LocalDateTime expire = postpaid ? monthEnd(now, 1)
        : total > 0 ? monthEnd(now, total + number(row.get("renewed_months"), 0)) : null;
    var p = new HashMap<String,Object>(); p.put("id", id); p.put("now", now); p.put("expire", expire);
    db.update("UPDATE cards SET status_before_change=status,status='active',status_changed_at=:now,customer_activate_time=:now,customer_activate_time_manual=1,expire_time=IF(expire_time_manual=1,expire_time,COALESCE(:expire,expire_time)),updated_at=:now WHERE id=:id", p);
    db.update("UPDATE agent_sim_cards sc JOIN cards c ON c.iccid=sc.iccid SET sc.lifecycle='已激活',sc.activation_time=:now,sc.updated_at=:now WHERE c.id=:id", p);
    db.update("UPDATE sim_card_inventories SET status='已激活',updated_at=:now WHERE card_id=:id", p);
    return postpaid || total > 0 ? List.of() : List.of("缺少客户套餐服务周期，保留原到期时间");
  }

  public List<String> recalculate(Collection<Long> ids, boolean importedOpening) {
    var warnings = new ArrayList<String>();
    var all = new ArrayList<>(ids);
    for (int offset = 0; offset < all.size(); offset += 500) {
      var rows =
          db.rows(
              "SELECT c.*,bp.service_cycle,bp.billing_mode FROM cards c LEFT JOIN agent_sim_cards"
                  + " sc ON sc.iccid=c.iccid LEFT JOIN base_products bp ON"
                  + " bp.id=COALESCE(sc.base_product_id,c.base_product_id) WHERE c.id IN (:ids) AND"
                  + " c.deleted_at IS NULL",
              Map.of("ids", all.subList(offset, Math.min(offset + 500, all.size()))));
      var configs = cards.configurations(rows.stream().map(r -> r.get("iccid")).toList());
      for (var r : rows) {
        if (r.get("agent_id") == null) continue;
        var cfg = configs.getOrDefault(r.get("iccid"), Map.of());
        var now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        String old = Objects.toString(r.get("status"), "");
        if (Set.of("cancelled", "已销户", "suspend_keep", "停机保号").contains(old)) continue;
        boolean postpaid = postpaid(cfg.getOrDefault("billing_mode", r.get("billing_mode")));
        long test = number(cfg.get("test_period"), 0),
            silence = number(cfg.get("silence_months"), 0),
            cycle = number(cfg.get("service_cycle"), number(r.get("service_cycle"), 0));
        long total =
            cycle
                * number(cfg.get("purchase_period_count"), 1)
                * number(cfg.get("period_count"), 1);
        LocalDateTime opening = time(r.get("customer_open_card_date")),
            activation = time(r.get("customer_activate_time"));
        boolean manual =
            Boolean.TRUE.equals(r.get("customer_activate_time_manual"))
                || number(r.get("customer_activate_time_manual"), 0) == 1;
        if (importedOpening && !manual && test + silence == 0 && opening != null)
          activation = opening;
        LocalDateTime predicted =
            opening == null
                ? null
                : YearMonth.from(opening).plusMonths(test + silence).atDay(1).atStartOfDay();
        if (test + silence == 0) predicted = opening;
        if (activation == null && predicted != null && !predicted.isAfter(now))
          activation = predicted;
        String status = old;
        if (!Set.of("paused", "停机", "pre_cancelled", "预销户").contains(old)) {
          if (activation != null) status = "active";
          else if (opening != null) {
            LocalDateTime testEnd =
                YearMonth.from(opening).plusMonths(test).atDay(1).atStartOfDay();
            status = test > 0 && now.isBefore(testEnd) ? "testable" : "pending";
          }
        }
        LocalDateTime base = activation == null ? predicted : activation, expire = null;
        if (postpaid && !Set.of("pre_cancelled", "预销户").contains(old)) expire = monthEnd(now, 1);
        else if (!postpaid && (Boolean.TRUE.equals(r.get("expire_time_manual")) || number(r.get("expire_time_manual"), 0) == 1)) expire = time(r.get("expire_time"));
        else if (!postpaid && total > 0 && base != null)
          expire = monthEnd(base, total + number(r.get("renewed_months"), 0));
        if (!postpaid && expire == null && total <= 0)
          warnings.add(r.get("iccid") + "：缺少客户套餐服务周期，保留原到期时间");
        if (expire != null && !postpaid && !now.isBefore(expire) && status.equals("active"))
          status = "pre_cancelled";
        var p = new HashMap<String, Object>();
        p.put("id", r.get("id"));
        p.put("activation", activation);
        p.put("expire", expire);
        p.put("status", status);
        p.put("lifecycle", AdminCardList.STATUSES.getOrDefault(status, status));
        db.update(
            "UPDATE cards SET"
                + " status_before_change=IF(status<>:status,status,status_before_change),status_changed_at=IF(status<>:status,NOW(6),status_changed_at),status=:status,customer_activate_time=:activation,expire_time=COALESCE(:expire,expire_time),updated_at=NOW(6)"
                + " WHERE id=:id",
            p);
        db.update(
            "UPDATE agent_sim_cards sc JOIN cards c ON c.iccid=sc.iccid SET"
                + " sc.activation_time=c.customer_activate_time,sc.lifecycle=:lifecycle,sc.updated_at=NOW(6)"
                + " WHERE c.id=:id",
            p);
      }
    }
    return warnings;
  }

  static final Set<String> POSTPAID_MODES = Set.of("after_pay", "后付", "后付费");

  static boolean postpaid(Object mode) {
    return POSTPAID_MODES.contains(Objects.toString(mode, ""));
  }

  static LocalDateTime monthEnd(LocalDateTime start, long months) {
    return YearMonth.from(start).plusMonths(months).atDay(1).atStartOfDay().minusSeconds(1);
  }

  @Scheduled(cron = "${cards.postpaid-rollover-cron:0 5 0 * * *}", zone = "Asia/Shanghai")
  public void rollPostpaidCycles() {
    var end = monthEnd(LocalDateTime.now(ZoneId.of("Asia/Shanghai")), 1);
    db.update("""
        UPDATE cards c LEFT JOIN agent_sim_cards sc ON sc.iccid=c.iccid
        JOIN base_products bp ON bp.id=COALESCE(sc.base_product_id,c.base_product_id)
        SET c.expire_time=:end,c.updated_at=NOW(6)
        WHERE c.deleted_at IS NULL AND c.agent_id IS NOT NULL AND bp.billing_mode IN (:modes)
          AND c.status NOT IN ('pre_cancelled','预销户','cancelled','已销户','已销卡')
          AND (c.expire_time IS NULL OR c.expire_time<>:end)
        """, Map.of("end",end,"modes",POSTPAID_MODES));
  }

  private static long number(Object o, long fallback) {
    try {
      return Long.parseLong(o.toString());
    } catch (Exception e) {
      return fallback;
    }
  }

  static LocalDateTime time(Object o) {
    if (o == null) return null;
    if (o instanceof LocalDateTime d) return d;
    if (o instanceof java.sql.Timestamp t) return t.toLocalDateTime();
    try {
      return LocalDateTime.parse(o.toString().replace(' ', 'T'));
    } catch (Exception e) {
      return null;
    }
  }
}
