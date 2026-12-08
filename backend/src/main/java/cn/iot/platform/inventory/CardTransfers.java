package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class CardTransfers {
  private final Db db;
  private final Audit audit;
  private static final Set<String> TYPES = Set.of("transfer", "revert", "transfer_again");

  public CardTransfers(Db db, Audit audit) {
    this.db = db;
    this.audit = audit;
  }

  private static final int MAX_IDENTIFIERS = 5000;
  private static final String IDENTIFIER_FORMAT = "[0-9A-Za-z_-]{1,50}";
  private static final String IDENTIFIER_ERROR = "卡号必须为1至50位字母、数字、下划线或短横线";

  public Object options(Actor actor) {
    requireTransferAccess(actor);
    return Api.ok(Map.of("targets", db.rows("SELECT id,name FROM agents WHERE parent_id=:id AND status=1 AND deleted_at IS NULL ORDER BY name,id", Map.of("id",actor.id()))));
  }

  private void requireTransferAccess(Actor actor) {
    actor.requireClient();
    db.one("SELECT id FROM agents WHERE id=:id AND status=1 AND deleted_at IS NULL AND agent_level<3", Map.of("id", actor.id()));
  }

  public List<String> readIccids(Actor actor, MultipartFile file) {
    requireTransferAccess(actor);
    var input = IccidWorkbook.parse(file, MAX_IDENTIFIERS, IDENTIFIER_FORMAT, IDENTIFIER_ERROR, true);
    var identifiers = new LinkedHashSet<String>();
    for (var row : input.rows()) {
      if (!row.error().isEmpty()) throw Api.bad("第" + row.row() + "行：" + row.error());
      identifiers.add(row.iccid());
    }
    return List.copyOf(identifiers);
  }

  public Map<String, Object> list(
      Actor actor,
      int page,
      int size,
      String keyword,
      String iccid,
      String type,
      String operator,
      LocalDate fromDate,
      LocalDate toDate) {
    return list(actor, page, size, keyword, iccid, type, operator, fromDate, toDate, Map.of());
  }

  public Map<String, Object> list(Actor actor, int page, int size, String keyword, String iccid, String type, String operator, LocalDate fromDate, LocalDate toDate, Map<String, String> filters) {
    if (actor.admin()) actor.require("card-transfers", "view");
    else actor.requireClient();
    var args = new HashMap<String, Object>();
    // Platform delivery remains visible to admins; clients see only customer transfer records.
    // Negative ids identify delivery details.
    String from = """
        FROM (
          SELECT t.id,t.batch_no,t.iccid,t.card_id,t.from_agent_id,t.from_agent_name,
                 t.to_agent_id,t.to_agent_name,t.operator_agent_id,t.operator_name,t.transfer_type,
                 t.deep_confirm,t.remark,t.created_at,NULL order_no,NULL inbound_batch_no,
                 NULL delivery_method,NULL express_company,NULL tracking_no
          FROM card_transfer_records t
          UNION ALL
          SELECT -d.id,a.batch_no,d.iccid,i.card_id,NULL,'平台库存',d.agent_id,recipient.name,
                 NULL,a.allocator,'delivery',0,a.remarks,a.created_at,o.order_no,b.batch_no,
                 a.delivery_method,a.express_company,a.tracking_no
          FROM allocation_details d JOIN allocation_records a ON a.id=d.allocation_id
          JOIN purchase_orders o ON o.id=a.order_id
          LEFT JOIN sim_card_inventories i ON i.id=d.sim_inventory_id
          LEFT JOIN inventory_batches b ON b.id=i.batch_id
          LEFT JOIN agents recipient ON recipient.id=d.agent_id
          WHERE d.status='成功'
        ) r LEFT JOIN cards current_card ON current_card.id=r.card_id
        LEFT JOIN cards legacy_card ON r.card_id IS NULL AND legacy_card.iccid=r.iccid
        LEFT JOIN agents holder ON holder.id=COALESCE(current_card.current_holder_agent_id,current_card.agent_id)
        WHERE 1=1
        """;
    if (!actor.admin()) {
      from +=
          " AND r.transfer_type<>'delivery' AND r.operator_agent_id IN (SELECT a.id FROM agents a JOIN agents me ON me.id=:me WHERE"
              + " a.deleted_at IS NULL AND (a.id=me.id OR a.path LIKE CONCAT(me.path,'/%')))";
      args.put("me", actor.id());
    }
    if (keyword != null && !keyword.isBlank()) {
      if (keyword.length() > 200) throw Api.bad("关键词过长");
      from +=
          " AND CONCAT_WS(' ',r.iccid,r.batch_no,r.from_agent_name,r.to_agent_name,r.operator_name,r.order_no,r.inbound_batch_no)"
              + " LIKE :keyword";
      args.put("keyword", "%" + keyword.trim() + "%");
    }
    if (iccid != null && !iccid.isBlank()) {
      if (iccid.length() > 50) throw Api.bad("卡号过长");
      from += " AND r.iccid LIKE :iccid";
      args.put("iccid", "%" + iccid.trim() + "%");
    }
    if (type != null && !type.isBlank()) {
      if (!TYPES.contains(type) && !"delivery".equals(type)) throw Api.bad("划拨类型不正确");
      from += " AND r.transfer_type=:type";
      args.put("type", type);
    }
    if (operator != null && !operator.isBlank()) {
      if (operator.length() > 64) throw Api.bad("操作人名称过长");
      from += " AND r.operator_name LIKE :operator";
      args.put("operator", "%" + operator.trim() + "%");
    }
    if (fromDate != null) {
      from += " AND r.created_at>=:start";
      args.put("start", fromDate);
    }
    if (toDate != null) {
      from += " AND r.created_at<:end";
      args.put("end", toDate.plusDays(1));
    }
    if (fromDate != null && toDate != null && fromDate.isAfter(toDate))
      throw Api.bad("起始日期不能晚于结束日期");
    var independent = new cn.iot.platform.common.ListFilters(filters, args);
    for (String field : List.of("batch_no", "from_agent_name", "to_agent_name", "order_no", "inbound_batch_no")) independent.like(field, "r." + field);
    String opening = "COALESCE(current_card.customer_open_card_date,legacy_card.customer_open_card_date)";
    String ending = "COALESCE(current_card.expire_time,legacy_card.expire_time)";
    if (!actor.admin()) {
      String visible = "COALESCE(current_card.current_holder_agent_id,current_card.agent_id,legacy_card.current_holder_agent_id,legacy_card.agent_id)=:me"
          + " OR COALESCE(current_card.agent_id,legacy_card.agent_id)=:me";
      opening = "CASE WHEN " + visible + " THEN " + opening + " END";
      ending = "CASE WHEN " + visible + " THEN " + ending + " END";
    }
    return db.paginate(
        from + independent,
        "r.id,r.batch_no,r.iccid,COALESCE(current_card.msisdn,legacy_card.msisdn) msisdn,COALESCE(current_card.imsi,legacy_card.imsi) imsi,r.card_id,holder.name current_holder_name,r.from_agent_id,r.from_agent_name,r.to_agent_id,r.to_agent_name,r.operator_agent_id,r.operator_name,r.transfer_type,CASE"
            + " r.transfer_type WHEN 'transfer' THEN '划拨' WHEN 'revert' THEN '回退' WHEN 'delivery' THEN '订单交付' ELSE '转划拨' END"
            + " transfer_type_display,r.deep_confirm,r.remark,r.created_at,r.order_no,r.inbound_batch_no,r.delivery_method,r.express_company,r.tracking_no,"
            + opening + " customer_open_card_date," + ending + " expire_time",
        "r.created_at DESC,r.id DESC",
        args,
        page,
        size);
  }

  @Transactional
  public Map<String, Object> transfer(Actor actor, Map<String, Object> body) {
    actor.requireClient();
    Values.only(
        body, Set.of("iccids", "iccid_only", "transfer_type", "target_agent_id", "deep_confirm", "remark"));
    String type = Values.text(body, "transfer_type", 20, true);
    if (!TYPES.contains(type)) throw Api.bad("划拨类型不正确");
    if (!(body.get("iccids") instanceof List<?> raw) || raw.isEmpty() || raw.size() > MAX_IDENTIFIERS)
      throw Api.bad("每次请提交1至5000个卡号");
    var identifiers = new LinkedHashSet<String>();
    for (Object item : raw) {
      if (!(item instanceof String value) || !value.trim().matches(IDENTIFIER_FORMAT))
        throw Api.bad(IDENTIFIER_ERROR);
      identifiers.add(value.trim());
    }
    if (body.containsKey("deep_confirm") && !(body.get("deep_confirm") instanceof Boolean))
      throw Api.bad("deep_confirm 必须为布尔值");
    if (body.containsKey("iccid_only") && !(body.get("iccid_only") instanceof Boolean))
      throw Api.bad("iccid_only 必须为布尔值");
    boolean iccidOnly = Boolean.TRUE.equals(body.get("iccid_only"));
    boolean confirmed = Boolean.TRUE.equals(body.get("deep_confirm"));
    String remark = Values.text(body, "remark", 256, false);

    // Hold hierarchy rows while checking the target and writing both card representations.
    var units =
        db.rows(
            "SELECT a.id,a.name,a.parent_id,a.agent_level,a.status FROM agents a JOIN agents me ON"
                + " me.id=:me WHERE me.deleted_at IS NULL AND me.status=1 AND a.deleted_at IS NULL"
                + " AND (a.id=me.id OR a.path LIKE CONCAT(me.path,'/%')) ORDER BY a.id FOR SHARE",
            Map.of("me", actor.id()));
    var byId = new HashMap<Long, Map<String, Object>>();
    for (var unit : units) byId.put(Values.id(unit, "id"), unit);
    if (!byId.containsKey(actor.id())) throw Api.denied();
    Map<String, Object> target = null;
    if (!type.equals("revert")) {
      long targetId =
          Values.integer(body.get("target_agent_id"), "target_agent_id", 1, Long.MAX_VALUE);
      target = byId.get(targetId);
      if (target == null
          || target.get("parent_id") == null
          || Values.id(target, "parent_id") != actor.id()
          || Values.id(target, "status") != 1) throw Api.denied();
    }

    var args = new HashMap<String, Object>();
    args.put("identifiers", identifiers);
    args.put("units", byId.keySet());
    args.put("me", actor.id());
    var rows =
        db.rows(
            "SELECT c.id,c.iccid,c.msisdn,c.imsi,c.agent_id,c.current_holder_agent_id FROM"
                + " agent_sim_cards c WHERE (c.agent_id=:me OR c.current_holder_agent_id IN"
                + " (:units)) AND NOT EXISTS (SELECT 1 FROM cards d WHERE d.iccid=c.iccid AND"
                + " d.deleted_at IS NOT NULL) AND (c.iccid IN (:identifiers)"
                + (iccidOnly ? "" : " OR c.msisdn IN (:identifiers) OR c.imsi IN (:identifiers)")
                + ") ORDER BY c.id FOR UPDATE",
            args);
    var resolved = new LinkedHashMap<String, Map<String, Object>>();
    // Exact ICCID wins over phone, which wins over IMSI. Ambiguous phones never pick an arbitrary
    // card.
    var fields = iccidOnly ? List.of("iccid") : List.of("iccid", "msisdn", "imsi");
    for (String identifier : identifiers) {
      List<Map<String, Object>> matches = List.of();
      for (String field : fields) {
        matches = rows.stream().filter(r -> identifier.equals(r.get(field))).toList();
        if (!matches.isEmpty()) break;
      }
      if (matches.isEmpty()) throw Api.missing();
      if (matches.size() > 1) throw Api.conflict("号码对应多张卡，请改用ICCID后重试");
      var card = matches.getFirst();
      resolved.put(card.get("iccid").toString(), card);
    }
    var deepCards = new ArrayList<String>();
    for (var card : resolved.values()) {
      Long holder =
          card.get("current_holder_agent_id") == null
              ? null
              : Values.id(card, "current_holder_agent_id");
      if (type.equals("transfer")) {
        if (holder != null && holder != actor.id()) throw Api.conflict("部分卡片不在当前单位，请刷新后重新选择");
      } else {
        if (holder == null || holder == actor.id() || !byId.containsKey(holder))
          throw Api.conflict("回退或转划拨的卡片必须由下级持有");
        var unit = byId.get(holder);
        if (unit.get("parent_id") == null || Values.id(unit, "parent_id") != actor.id())
          deepCards.add(card.get("iccid").toString());
        if (target != null && holder == Values.id(target, "id"))
          throw Api.conflict("目标单位已持有部分卡片，无需重复划拨");
      }
    }
    if (!deepCards.isEmpty() && !confirmed)
      return Map.of(
          "need_confirm",
          true,
          "confirm_cards",
          deepCards,
          "message",
          deepCards.size() + "张卡已划拨到次次级单位，继续后将从原持有单位收回，请再次确认。");

    var mainCards =
        db.rows(
            "SELECT id,iccid,agent_id,current_holder_agent_id FROM cards WHERE iccid IN (:iccids)"
                + " AND deleted_at IS NULL ORDER BY id FOR UPDATE",
            Map.of("iccids", resolved.keySet()));
    var mainByIccid = new HashMap<String, Map<String, Object>>();
    for (var main : mainCards) mainByIccid.put(main.get("iccid").toString(), main);
    String batch = db.nextBusinessNumber("KH");
    for (var entry : resolved.entrySet()) {
      var card = entry.getValue();
      var main = mainByIccid.get(entry.getKey());
      if (main != null
          && (!Objects.equals(
                  main.get("current_holder_agent_id"), card.get("current_holder_agent_id"))
              || !Objects.equals(main.get("agent_id"), card.get("agent_id"))))
        throw Api.conflict("卡片持有信息不一致，请联系管理员核对");
      long owner = Values.id(card, "agent_id");
      // A level-two unit reverts to itself, rather than making the card invisible by clearing its
      // holder.
      Long newHolder;
      if (type.equals("revert")) newHolder = owner == actor.id() ? null : Long.valueOf(actor.id());
      else newHolder = Values.id(target, "id");
      var update = new HashMap<String, Object>();
      update.put("holder", newHolder);
      update.put("id", card.get("id"));
      db.update(
          "UPDATE agent_sim_cards SET current_holder_agent_id=:holder,updated_at=NOW(6) WHERE"
              + " id=:id",
          update);
      if (main != null) {
        update.put("id", main.get("id"));
        db.update(
            "UPDATE cards SET current_holder_agent_id=:holder,updated_at=NOW(6) WHERE id=:id",
            update);
      }
      var record = new LinkedHashMap<String, Object>();
      record.put("batch_no", batch);
      record.put("iccid", entry.getKey());
      record.put("card_id", main == null ? null : main.get("id"));
      record.put("from_agent_id", card.get("current_holder_agent_id"));
      var old =
          card.get("current_holder_agent_id") == null
              ? null
              : byId.get(Values.id(card, "current_holder_agent_id"));
      record.put("from_agent_name", old == null ? null : old.get("name"));
      record.put("to_agent_id", newHolder);
      record.put("to_agent_name", newHolder == null ? null : byId.get(newHolder).get("name"));
      record.put("operator_agent_id", actor.id());
      record.put("operator_name", actor.name());
      record.put("transfer_type", type);
      record.put("deep_confirm", deepCards.contains(entry.getKey()) ? 1 : 0);
      record.put("remark", remark);
      long recordId = db.insert("card_transfer_records", record);
      audit.record(actor, type, "card_transfer_records", recordId);
    }
    return Map.of("need_confirm", false, "success_count", resolved.size(), "batch_no", batch);
  }
}
