package cn.iot.platform.dashboard;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.identity.ClientPolicy;
import cn.iot.platform.inventory.CardScope;
import cn.iot.platform.inventory.ClientExpiryScope;
import java.math.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class DashboardController {
  private final Db db;
  private final ClientPolicy policy;

  public DashboardController(Db db, ClientPolicy policy) {
    this.db = db;
    this.policy = policy;
  }

  private BigDecimal sum(String sql, Map<String, ?> args) {
    Object value = db.one(sql, args).get("amount");
    return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
  }

  private List<Map<String, Object>> trend(
      String table, String value, String condition, Map<String, Object> args, boolean cents) {
    var params = new HashMap<>(args);
    LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
    params.put("start", today.minusDays(6));
    params.put("end", today.plusDays(1));
    var data =
        db.rows(
            "SELECT DATE(created_at) day,"
                + value
                + " value FROM "
                + table
                + " WHERE created_at>=:start AND created_at<:end "
                + condition
                + " GROUP BY DATE(created_at)",
            params);
    var byDay = new HashMap<String, Object>();
    for (var row : data) byDay.put(row.get("day").toString(), row.get("value"));
    var result = new ArrayList<Map<String, Object>>();
    for (int i = 6; i >= 0; i--) {
      String date = today.minusDays(i).toString();
      Object v = byDay.getOrDefault(date, 0);
      result.add(
          Map.of(
              "date",
              date,
              "value",
              cents
                  ? new BigDecimal(v.toString()).movePointRight(2).setScale(0, RoundingMode.HALF_UP)
                  : v));
    }
    return result;
  }

  private record TrafficDay(LocalDate date, BigDecimal value) {}

  private List<TrafficDay> trafficTrend(
      String cardWhere, Map<String, Object> args, LocalDate today) {
    var dateFormat = DateTimeFormatter.BASIC_ISO_DATE;
    var first = today.minusDays(6);
    var params = new HashMap<>(args);
    params.put("firstDay", first.format(dateFormat));
    params.put("lastDay", today.format(dateFormat));
    var rows = db.rows(
        "SELECT u.usage_date day,SUM(u.flow_used_mb) amount FROM card_daily_usage u"
            + " JOIN cards c ON c.iccid=u.iccid AND c.agent_id=u.agent_id"
            + " WHERE u.usage_date BETWEEN :firstDay AND :lastDay AND "
            + cardWhere + " GROUP BY u.usage_date",
        params);
    var byDay = new HashMap<String, BigDecimal>();
    for (var row : rows) {
      byDay.put(row.get("day").toString(), new BigDecimal(row.get("amount").toString()));
    }
    return first.datesUntil(today.plusDays(1))
        .map(day -> new TrafficDay(day, byDay.get(day.format(dateFormat))))
        .toList();
  }

  @GetMapping({"/api/v1/admin/dashboard", "/api/v1/client/dashboard"})
  Object dashboard() {
    Actor actor = Actor.current();
    if (actor.admin()) actor.require("dashboard", "view");
    else actor.requireClient();
    var args = new HashMap<String, Object>();
    String cardWhere = CardScope.visible(actor, args);
    String own = actor.admin() ? "" : " AND agent_id=:viewer";
    var now = LocalDate.now(ZoneId.of("Asia/Shanghai"));
    args.put("today", now);
    args.put("tomorrow", now.plusDays(1));
    args.put("month", now.withDayOfMonth(1));
    var stats = new LinkedHashMap<String, Object>();
    stats.put(
        "totalAgents",
        actor.admin()
            ? db.count("SELECT COUNT(*) FROM agents WHERE deleted_at IS NULL", args)
            : db.count(
                "SELECT COUNT(*) FROM agents a JOIN agents me ON me.id=:viewer WHERE a.deleted_at"
                    + " IS NULL AND a.path LIKE CONCAT(me.path,'/%')",
                args));
    stats.put("totalSimCards", db.count("SELECT COUNT(*) FROM cards c WHERE " + cardWhere, args));
    stats.put(
        "activeSimCards",
        db.count(
            "SELECT COUNT(*) FROM cards c WHERE " + cardWhere + " AND c.status='active'", args));
    stats.put(
        "todayNewOrders",
        db.count(
            "SELECT COUNT(*) FROM purchase_orders WHERE created_at>=:today AND created_at<:tomorrow"
                + own,
            args));
    stats.put(
        "monthlyRevenue",
        sum(
                "SELECT COALESCE(SUM(total_amount),0) amount FROM purchase_orders WHERE"
                    + " status='已完成' AND created_at>=:month"
                    + own,
                args)
            .movePointRight(2));
    stats.put(
        "totalBalance",
        sum("SELECT COALESCE(SUM(balance),0) amount FROM wallets WHERE 1=1" + own, args)
            .movePointRight(2));
    stats.put(
        "pendingRecharges",
        db.count("SELECT COUNT(*) FROM recharge_orders WHERE status='pending'" + own, args));
    if (!actor.admin() && Values.id(policy.account(actor), "agent_level") != 1) {
      stats.remove("totalBalance");
      stats.remove("pendingRecharges");
    }
    if (actor.admin()) {
      stats.put(
          "monthlyNewAgents",
          db.count(
              "SELECT COUNT(*) FROM agents WHERE deleted_at IS NULL AND created_at>=:month", args));
      stats.put(
          "todayNewAgents",
          db.count(
              "SELECT COUNT(*) FROM agents WHERE deleted_at IS NULL AND created_at>=:today AND"
                  + " created_at<:tomorrow",
              args));
    }
    if (!actor.admin()) {
      stats.put(
          "expiringSimCards",
          db.count("SELECT COUNT(*) FROM cards c WHERE " + ClientExpiryScope.PREDICATE,
              ClientExpiryScope.parameters(actor.id(), YearMonth.from(now))));
      stats.put(
          "monthlyUsedMb",
          sum("SELECT SUM(COALESCE(c.customer_flow_used,c.flow_used,0)) amount"
              + " FROM cards c WHERE " + cardWhere, args));
    }
    var distribution =
        db.rows(
            "SELECT c.status,COUNT(*) count FROM cards c WHERE "
                + cardWhere
                + " GROUP BY c.status ORDER BY count DESC",
            args);
    var recent =
        db.rows(
            "SELECT p.id,p.order_no,p.agent_id,a.name agentName,(SELECT i.product_name FROM"
                + " order_items i WHERE i.order_id=p.id ORDER BY i.id LIMIT 1)"
                + " productName,p.total_quantity quantity,p.total_amount"
                + " totalAmount,p.status,p.created_at createdAt FROM purchase_orders p LEFT JOIN"
                + " agents a ON a.id=p.agent_id WHERE 1=1"
                + (actor.admin() ? "" : " AND p.agent_id=:viewer")
                + " ORDER BY p.id DESC LIMIT 6",
            args);
    var trend =
        new LinkedHashMap<String, Object>(Map.of(
            "orderTrend",
            trend("purchase_orders", "COUNT(*)", own, args, false),
            "revenueTrend",
            trend(
                "purchase_orders",
                "COALESCE(SUM(total_amount),0)",
                " AND status='已完成'" + own,
                args,
                true)));
    if (!actor.admin()) trend.put("trafficTrend", trafficTrend(cardWhere, args, now));
    return Api.ok(
        Map.of(
            "stats",
            stats,
            "trend",
            trend,
            "simCardDistribution",
            distribution,
            "recentOrders",
            recent));
  }
}
