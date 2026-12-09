package cn.iot.platform.carrier;

import java.math.BigDecimal;
import java.util.*;

final class YiranCmReadings {
  private YiranCmReadings() {}

  static Map<String, Object> parse(String operation, Object result, String iccid) {
    var matches = CarrierReadings.rows(result).stream()
        .filter(row -> iccid.equals(row.get("iccid"))).toList();
    if (matches.size() != 1)
      throw BaseCarrierClient.failure("意然CM 未返回唯一匹配的卡号", "identity_mismatch");
    var row = matches.getFirst();
    if (operation.equals("usage"))
      return Map.of("flow_used", CarrierReadings.mb(row.get("usage"), BigDecimal.ONE));
    var out = new LinkedHashMap<String, Object>();
    if (operation.equals("info") || operation.equals("basic_status")) {
      copyNumber(row, out, "msisdn", "[0-9]{1,20}");
      copyNumber(row, out, "imsi", "[0-9]{1,15}");
      String imei = CarrierReadings.imei(row.get("imei"));
      if (imei != null) out.put("device_imei", imei);
      copyTime(row, out, "activeTime", "activate_time");
      copyTime(row, out, "expireTime", "carrier_expire_time");
    }
    if (operation.equals("status") || operation.equals("basic_status")) {
      String code = Objects.toString(row.get("phaseStatus"), "");
      String label = phaseLabel(code);
      if (label == null) throw BaseCarrierClient.failure("意然CM 返回未知卡状态", "invalid_result");
      out.put("carrier_card_status", label);
      out.put("carrier_status_code", code);
    }
    return out;
  }

  static String phaseLabel(String code) {
    return switch (code) {
      case "10" -> "待激活";
      case "20" -> "可测试";
      case "30" -> "已激活";
      case "40", "41", "42", "99" -> "停机";
      case "60" -> "已销户";
      default -> null;
    };
  }

  private static void copyNumber(Map<String, Object> row, Map<String, Object> out, String key, String pattern) {
    String value = Objects.toString(row.get(key), "");
    if (value.matches(pattern)) out.put(key, value);
  }

  private static void copyTime(Map<String, Object> row, Map<String, Object> out, String from, String to) {
    String value = Objects.toString(row.get(from), "");
    if (value.matches("[0-9]{14}")) {
      var time = CmccClient.parseTime(value);
      if (time != null) out.put(to, time);
    }
  }
}
