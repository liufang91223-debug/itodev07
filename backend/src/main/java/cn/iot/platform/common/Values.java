package cn.iot.platform.common;

import java.math.*;
import java.util.*;

public final class Values {
  private Values() {}

  public static void only(Map<String, Object> body, Set<String> fields) {
    if (body.keySet().stream().anyMatch(k -> !fields.contains(k))) throw Api.bad("包含不支持修改的字段");
  }

  public static String text(Map<String, Object> body, String key, int max, boolean required) {
    Object raw = body.get(key);
    if (raw != null && !(raw instanceof String)) throw Api.bad(key + " 必须为文本");
    String value = raw == null ? null : ((String) raw).trim();
    if (required && (value == null || value.isBlank()) || value != null && value.length() > max)
      throw Api.bad(key + " 长度不正确");
    return value;
  }

  public static long integer(Object raw, String key, long min, long max) {
    try {
      long value = new BigDecimal(raw.toString()).longValueExact();
      if (value < min || value > max) throw Api.bad(key + " 超出范围");
      return value;
    } catch (ArithmeticException | NullPointerException | NumberFormatException e) {
      throw Api.bad(key + " 必须为整数");
    }
  }

  public static BigDecimal money(Object raw, String key, boolean zero) {
    try {
      var value = new BigDecimal(raw.toString()).setScale(2, RoundingMode.UNNECESSARY);
      if (value.compareTo(zero ? BigDecimal.ZERO : new BigDecimal("0.01")) < 0
          || value.compareTo(new BigDecimal("9999999999.99")) > 0) throw Api.bad(key + " 超出范围");
      return value;
    } catch (ArithmeticException | NullPointerException | NumberFormatException e) {
      throw Api.bad(key + " 必须为最多两位小数的金额");
    }
  }

  public static long id(Map<String, Object> row, String key) {
    return ((Number) row.get(key)).longValue();
  }
}
