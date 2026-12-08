package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CardPeriods {
  private final Db db;
  private final Audit audit;
  private final CardCustomerDates dates;

  public CardPeriods(Db db, Audit audit, CardCustomerDates dates) {
    this.db = db;
    this.audit = audit;
    this.dates = dates;
  }

  @Transactional
  public Map<String, Object> update(Actor actor, Map<String, Object> body) {
    actor.require("cards", "edit");
    Values.only(body, Set.of("iccids", "opening", "ending"));
    if (!(body.get("iccids") instanceof List<?> input) || input.isEmpty() || input.size() > 500)
      throw Api.bad("请选择1至500张卡");
    var iccids = new TreeSet<String>();
    for (Object item : input) {
      if (!(item instanceof String value) || !value.matches("[0-9A-Za-z_-]{1,50}"))
        throw Api.bad("ICCID格式不正确");
      iccids.add(value);
    }

    var now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
    var opening = readTime(body, "opening", "客户开通时间");
    var ending = readTime(body, "ending", "周期结束时间");
    if (opening == null && ending == null) throw Api.bad("至少填写一个时间");
    if (opening != null && opening.isAfter(now)) throw Api.bad("客户开通时间不能晚于当前时间");

    var rows = db.rows("""
        SELECT c.id,c.iccid,
               COALESCE(c.customer_open_card_date,sc.allocated_at) opening,bp.billing_mode
        FROM cards c LEFT JOIN agent_sim_cards sc ON sc.iccid=c.iccid
        LEFT JOIN base_products bp ON bp.id=COALESCE(sc.base_product_id,c.base_product_id)
        WHERE c.iccid IN (:iccids) AND c.deleted_at IS NULL
        ORDER BY c.id FOR UPDATE
        """, Map.of("iccids", iccids));
    if (rows.size() != iccids.size()) throw Api.bad("部分卡片不存在或不在可修改范围内");

    var ids = new ArrayList<Long>();
    for (var row : rows) {
      long id = Values.id(row, "id");
      String iccid = row.get("iccid").toString();
      var effectiveOpen = opening == null ? CardCustomerDates.time(row.get("opening")) : opening;
      boolean postpaid = CardCustomerDates.postpaid(row.get("billing_mode"));
      if (ending != null && postpaid && !ending.equals(CardCustomerDates.monthEnd(now, 1)))
        throw Api.bad(iccid + "：后付费周期结束时间应为当月最后一天23:59:59");
      if (ending != null && effectiveOpen != null && ending.isBefore(effectiveOpen))
        throw Api.bad(iccid + "：周期结束时间不能早于开通时间");

      var values = new HashMap<String, Object>();
      values.put("id", id);
      if (opening != null) {
        values.put("opening", opening);
        db.update("UPDATE cards SET customer_open_card_date=:opening,customer_open_card_date_manual=1,updated_at=NOW(6) WHERE id=:id", values);
      }
      if (ending != null) {
        values.put("ending", ending);
        values.put("manual", !postpaid);
        db.update("UPDATE cards SET expire_time=:ending,expire_time_manual=:manual,updated_at=NOW(6) WHERE id=:id", values);
      }
      ids.add(id);
      audit.record(actor, "card_service_period_update", "cards", id);
    }

    var warnings = dates.recalculate(ids, opening != null);
    for (var before : rows) {
      var saved = db.one("SELECT customer_open_card_date,expire_time FROM cards WHERE id=:id", Map.of("id", before.get("id")));
      var afterEnd = CardCustomerDates.time(saved.get("expire_time"));
      var afterOpen = CardCustomerDates.time(saved.get("customer_open_card_date"));
      if (afterEnd != null && afterOpen != null && afterEnd.isBefore(afterOpen))
        throw Api.bad(before.get("iccid") + "：周期结束时间不能早于开通时间");
    }
    return Map.of("updated", ids.size(), "warnings", warnings);
  }

  private static LocalDateTime readTime(Map<String, Object> body, String field, String label) {
    if (!body.containsKey(field)) return null;
    Object input = body.get(field);
    if (!(input instanceof String)) throw Api.bad(label + "必须为有效的北京时间");
    var parsed = CardCustomerDates.time(input);
    if (parsed == null || parsed.getYear() < 1970 || parsed.getYear() > 9998)
      throw Api.bad(label + "必须为有效的北京时间");
    return parsed.withNano(0);
  }
}
