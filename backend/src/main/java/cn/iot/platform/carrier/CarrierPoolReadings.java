package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import java.math.BigDecimal;
import java.util.*;

/** Shanghai Yixi v2.29 section 11: pid/name/type/card_nbr, quota and usage in bytes. */
final class CarrierPoolReadings {
  private CarrierPoolReadings() {}

  static List<Map<String, Object>> yixi(Object raw) {
    var rows = CarrierReadings.rows(raw);
    if (raw == null || rows.size() > 10000) throw invalid();
    var result = new ArrayList<Map<String, Object>>();
    var codes = new HashSet<String>();
    for (var row : rows) {
      String code = required(row, "pid", 100), name = required(row, "name", 200);
      if (!code.matches("[0-9]+") || !codes.add(code)) throw invalid();
      String type = Objects.toString(row.get("type"), "");
      if (type.length() > 100) throw invalid();
      BigDecimal quota = integer(row.get("flow_quota")),
          usage = integer(row.get("flow_use")),
          count = integer(row.get("card_nbr"));
      boolean unlimited = quota.compareTo(BigDecimal.valueOf(-1)) == 0;
      if ((!unlimited && quota.signum() < 0)
          || usage.signum() < 0
          || count.signum() < 0
          || count.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) throw invalid();
      var capacity =
          unlimited ? BigDecimal.ZERO : CarrierReadings.mb(quota, BigDecimal.valueOf(1048576));
      if (capacity.compareTo(new BigDecimal("10000000000")) >= 0) throw invalid();
      result.add(
          Map.of(
              "pool_code",
              code,
              "name",
              name,
              "capacity",
              capacity,
              "remote_usage_mb",
              CarrierReadings.mb(usage, BigDecimal.valueOf(1048576)),
              "remote_card_count",
              count.intValueExact(),
              "remote_pool_type",
              type,
              "remote_unlimited",
              unlimited ? 1 : 0));
    }
    return result;
  }

  private static String required(Map<String, Object> row, String key, int max) {
    String value = Objects.toString(row.get(key), "").trim();
    if (value.isEmpty() || value.length() > max) throw invalid();
    return value;
  }

  private static BigDecimal integer(Object value) {
    try {
      var n = new BigDecimal(Objects.toString(value, ""));
      if (n.precision() > 30 || Math.abs(n.scale()) > 20 || n.stripTrailingZeros().scale() > 0)
        throw invalid();
      return n;
    } catch (NumberFormatException e) {
      throw invalid();
    }
  }

  private static Api.Failure invalid() {
    return Api.conflict("上游流量池响应字段异常，本次未更新；请核对接口返回值");
  }

  /** Called under the account row lock, in the same transaction as the task lease guard. */
  static Map<String, Object> save(
      Db db, Map<String, Object> account, List<Map<String, Object>> rows) {
    long id = Values.id(account, "id");
    int created = 0, updated = 0;
    for (var row : rows) {
      var args = new LinkedHashMap<String, Object>(row);
      args.put("account", id);
      var data = new LinkedHashMap<>(row);
      var now = java.time.LocalDateTime.now(CmccClient.ZONE);
      data.put("remote_external_category", account.get("external_api_category"));
      data.putIfAbsent("remote_protocol", account.get("external_api_handler"));
      data.putIfAbsent("remote_sync_state", "complete");
      if (!data.containsKey("remote_sync_error")) data.put("remote_sync_error", null);
      data.put("remote_attempted_at", now);
      if (!"partial".equals(data.get("remote_sync_state"))) data.put("remote_synced_at", now);
      var existing =
          db.rows(
              "SELECT id,remote_protocol FROM carrier_traffic_pools WHERE carrier_account_id=:account AND"
                  + " pool_code=:pool_code FOR UPDATE",
              args);
      if (existing.size() > 1) throw Api.conflict("本账户存在相同编号的流量池，请先核对重复记录；本次未更新");
      if (!existing.isEmpty() && existing.getFirst().get("remote_protocol") != null
          && !Objects.equals(existing.getFirst().get("remote_protocol"), data.get("remote_protocol"))) {
        for (String field : List.of("remote_usage_mb", "remote_card_count", "remote_remaining_mb", "remote_monthly_usage_mb", "remote_tariff_name", "remote_pool_type")) {
          if (!data.containsKey(field)) data.put(field, null);
        }
      }
      if (existing.isEmpty()) {
        data.put("supplier_id", account.get("supplier_id"));
        data.put("carrier_account_id", id);
        db.insert("carrier_traffic_pools", data);
        created++;
      } else {
        var fields = Set.of("name", "capacity", "remote_usage_mb", "remote_card_count", "remote_pool_type", "remote_unlimited", "remote_remaining_mb", "remote_monthly_usage_mb", "remote_tariff_name", "remote_protocol", "remote_sync_state", "remote_sync_error", "remote_attempted_at", "remote_synced_at", "remote_external_category");
        if (!fields.containsAll(data.keySet().stream().filter(k->!k.equals("pool_code")).toList())) throw new IllegalStateException("Unexpected pool reading field");
        data.remove("pool_code");
        var sets = new ArrayList<String>();
        data.keySet().forEach(k->sets.add(k+"=:"+k));
        data.put("id", existing.getFirst().get("id"));
        data.put("account", id);
        db.update("UPDATE carrier_traffic_pools SET " + String.join(",",sets) + ",updated_at=NOW(6) WHERE id=:id AND carrier_account_id=:account", data);
        updated++;
      }
    }
    return Map.of(
        "received",
        rows.size(),
        "created",
        created,
        "updated",
        updated,
        "external_category",
        account.get("external_api_category"),
        "protocol",
        account.get("external_api_handler"));
  }
}
