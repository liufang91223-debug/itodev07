package cn.iot.platform.carrier;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class KqlExReadings {
  private KqlExReadings() {}

  static Map<String,Object> parse(String operation, Object result, String iccid) {
    return parse(operation, result, iccid, ZonedDateTime.now(CmccClient.ZONE));
  }

  static Map<String,Object> parse(String operation, Object result, String iccid, ZonedDateTime now) {
    var row = LegacySupplierClient.first(result);
    if (!iccid.equalsIgnoreCase(Objects.toString(row.get("iccid"), "")))
      throw BaseCarrierClient.failure("康琪乐EX 响应卡号不匹配", "identity_mismatch");
    if (operation.equals("usage")) {
      // Upstream resets the natural-month counter at 06:00 Beijing time.
      if (now.getDayOfMonth() == 1 && now.getHour() < 6)
        throw BaseCarrierClient.failure("康琪乐EX 月初流量尚未归零", "invalid_result");
      String updated = Objects.toString(row.get("data_update_time"), "");
      if (!updated.isBlank()) {
        try {
          var collected = LocalDateTime.parse(updated, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
          if (collected.isBefore(now.toLocalDate().withDayOfMonth(1).atTime(6, 0)))
            throw BaseCarrierClient.failure("康琪乐EX 流量数据尚未更新至本月", "invalid_result");
        } catch (java.time.format.DateTimeParseException e) {
          throw BaseCarrierClient.failure("康琪乐EX 流量采集时间格式异常", "invalid_result");
        }
      }
      return Map.of("flow_used", CarrierReadings.mb(row.get("cycle_used"), BigDecimal.ONE));
    }
    var out = new LinkedHashMap<String,Object>();
    if (Set.of("info", "basic_status").contains(operation)) {
      copy(row, out, "msisdn", "msisdn", "[0-9]{1,20}");
      copy(row, out, "imsi", "imsi", "[0-9]{15}");
      copy(row, out, "package_name", "carrier_package_name", ".{1,100}");
      // Customer billing dates belong to the supplier customer account; retain in raw snapshots.
    }
    if (Set.of("status", "basic_status").contains(operation)) {
      String code = Objects.toString(row.get("carrier_card_status"), "");
      String label = switch (code) {
        case "00" -> "已激活";
        case "01" -> "待激活";
        case "10" -> "可测试";
        case "02", "12" -> "停机";
        case "03" -> "预销户";
        case "04" -> "已销户";
        case "11" -> "沉默期";
        default -> null;
      };
      if (label == null) throw BaseCarrierClient.failure("康琪乐EX 未返回明确的运营商卡状态", "invalid_result");
      out.put("carrier_card_status", label);
      out.put("carrier_status_code", code);
    }
    return out;
  }

  private static void copy(Map<String,Object> row, Map<String,Object> out, String from, String to, String pattern) {
    String value = Objects.toString(row.get(from), "");
    if (value.matches(pattern)) out.put(to, value);
  }

}
