package cn.iot.platform.carrier;

import java.math.BigDecimal;
import java.util.*;

/** Vendor-owned fields never replace local customer packages, inventory status or expiry. */
final class YixiReadings {
  static Map<String, Object> parse(String operation, Object raw, String iccid) {
    var row = LegacySupplierClient.first(raw);
    if (!iccid.equals(Objects.toString(row.get("iccid"), "")))
      throw BaseCarrierClient.failure("伊息响应卡号不匹配", "identity_mismatch");
    var out = new LinkedHashMap<String, Object>();
    if (operation.equals("info")) {
      for (String key : List.of("msisdn", "imsi")) {
        String value = Objects.toString(row.get(key), "");
        if (!value.isBlank()) {
          if (!value.matches(key.equals("imsi") ? "[0-9]{15}" : "[0-9]{11,15}"))
            throw BaseCarrierClient.failure("伊息码号格式异常", "invalid_result");
          out.put(key, value);
        }
      }
      String imei = CarrierReadings.imei(row.get("imei"));
      if (imei != null) out.put("device_imei", imei);
      date(row, out, "paddle_date", "open_date");
      date(row, out, "activate_date", "activate_time");
      packageFields(row, out);
    } else if (operation.equals("package")) packageFields(row, out);
    else if (Set.of("usage", "daily", "monthly").contains(operation)) {
      out.put(
          operation.equals("usage") ? "flow_used" : "history_mb",
          CarrierReadings.mb(row.get("totalVolumnGPRS"), new BigDecimal("1048576")));
    } else if (operation.equals("status")) {
      String value = Objects.toString(row.get("simStatus"), "");
      String status =
          switch (value) {
            case "已激活" -> "已激活";
            case "去激活", "停机" -> "停机";
            case "拆机" -> "已销户";
            default -> throw BaseCarrierClient.failure("未知伊息卡状态", "invalid_result");
          };
      String code = Objects.toString(row.get("simStatusType"), "");
      if (!code.isBlank()
          && !code.equals(
              switch (value) {
                case "已激活" -> "0";
                case "去激活" -> "1";
                case "停机" -> "2";
                default -> "3";
              })) throw BaseCarrierClient.failure("伊息状态码与名称不一致", "invalid_result");
      out.put("carrier_card_status", status);
      out.put("carrier_status_code", code.isBlank() ? value : code);
      // Platform lifecycle status does not establish APN/data communication status.
    }
    return out;
  }

  private static void packageFields(Map<String, Object> row, Map<String, Object> out) {
    text(row, out, "pid", "carrier_package_code", 64);
    text(row, out, "p_name", "carrier_package_name", 200);
    date(row, out, "serviceEndTime", "carrier_expire_time");
  }

  private static void text(
      Map<String, Object> row, Map<String, Object> out, String remote, String local, int max) {
    String value = Objects.toString(row.get(remote), "");
    if (value.isBlank()) return;
    if (value.length() > max) throw BaseCarrierClient.failure("伊息字段超出存储范围", "invalid_result");
    out.put(local, value);
  }

  private static void date(
      Map<String, Object> row, Map<String, Object> out, String remote, String local) {
    String value = Objects.toString(row.get(remote), "");
    if (value.isBlank() || value.equals("null")) return;
    var date = CmccClient.parseTime(value);
    if (date == null) throw BaseCarrierClient.failure("伊息日期格式异常", "invalid_result");
    out.put(local, date);
  }
}
