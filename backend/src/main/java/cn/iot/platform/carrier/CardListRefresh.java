package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.inventory.AdminCardList;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class CardListRefresh {
  private final AdminCardList cards;
  private final CarrierJobs jobs;
  private final CarrierGateway gateway;
  private final Db db;

  public CardListRefresh(AdminCardList cards, CarrierJobs jobs, CarrierGateway gateway, Db db) {
    this.cards = cards;
    this.jobs = jobs;
    this.gateway = gateway;
    this.db = db;
  }

  public Object submit(Actor actor, Map<String, Object> body) {
    actor.require("cards", "edit");
    actor.require("carrier-accounts", "edit");
    actor.require("sim-card-inventories", "edit");
    Values.only(body, Set.of("mode", "iccids", "filters", "request_key"));
    String mode = Values.text(body, "mode", 40, true),
        key = Values.text(body, "request_key", 60, true);
    if (!key.matches("[a-zA-Z0-9:_-]{8,60}")) throw Api.bad("任务标识格式错误");
    List<String> modes =
        switch (mode) {
          case "numbers" -> List.of("info");
          case "carrier" -> List.of("info", "status");
          case "groups" -> List.of("group");
          case "apn" -> List.of("apn");
          case "pcc" -> List.of("pcc");
          default -> throw Api.bad("刷新类型不正确");
        };
    List<Map<String, Object>> selected;
    if (body.get("iccids") instanceof List<?> ids && !ids.isEmpty()) {
      if (ids.size() > 10000
          || ids.stream()
              .anyMatch(i -> !(i instanceof String) || !i.toString().matches("[0-9A-Za-z]{18,22}")))
        throw Api.bad("请选择1至10000个有效ICCID");
      selected =
          db.rows(
              "SELECT c.iccid,i.carrier_account_id,ca.name carrier_account_name FROM cards c LEFT"
                  + " JOIN sim_card_inventories i ON i.card_id=c.id LEFT JOIN carrier_accounts ca"
                  + " ON ca.id=i.carrier_account_id WHERE c.deleted_at IS NULL AND c.iccid IN"
                  + " (:ids)",
              Map.of("ids", ids));
      if (selected.size() != ids.stream().distinct().count()) throw Api.bad("部分卡片不存在，请刷新后重试");
    } else {
      var filters = new HashMap<String, String>();
      if (body.get("filters") instanceof Map<?, ?> f)
        f.forEach((k, v) -> filters.put(k.toString(), Objects.toString(v, "")));
      selected = cards.matching(actor, filters, 10000);
    }
    if (selected.isEmpty()) throw Api.bad("当前范围没有卡片");
    var groups = new LinkedHashMap<Long, List<String>>();
    var skipped = new ArrayList<Map<String, Object>>();
    var created = new ArrayList<Map<String, Object>>();
    for (var row : selected) {
      Object id = row.get("carrier_account_id");
      if (id == null) {
        skipped.add(Map.of("iccid", row.get("iccid"), "reason", "未关联运营商账户"));
        continue;
      }
      groups
          .computeIfAbsent(((Number) id).longValue(), k -> new ArrayList<>())
          .add(row.get("iccid").toString());
    }
    groups.forEach(
        (account, iccids) -> {
          for (String query : modes) {
            try {
              if (!gateway.modes(account).contains(query)) throw Api.bad("账户协议不支持此查询");
              long id =
                  jobs.enqueue(
                      actor.id(),
                      account,
                      Map.of(
                          "query",
                          query,
                          "sync",
                          true,
                          "iccids",
                          iccids,
                          "request_key",
                          key + ":" + query),
                      2);
              created.add(
                  Map.of("id", id, "account_id", account, "query", query, "count", iccids.size()));
            } catch (Api.Failure e) {
              skipped.add(
                  Map.of(
                      "account_id",
                      account,
                      "query",
                      query,
                      "count",
                      iccids.size(),
                      "reason",
                      e.getMessage()));
            }
          }
        });
    return Api.ok(Map.of("jobs", created, "skipped", skipped, "total", selected.size()));
  }

  public Object task(Actor actor, long id, int page) {
    actor.require("cards", "view");
    long account =
        ((Number)
                db.one("SELECT account_id FROM carrier_query_jobs WHERE id=:id", Map.of("id", id))
                    .get("account_id"))
            .longValue();
    return Api.ok(jobs.detail(actor, account, id, page));
  }
}
