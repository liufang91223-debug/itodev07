package cn.iot.platform.common;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

/** Fixed SQL expressions supplied by services; every value remains a bound parameter. */
public final class ListFilters {
  private final Map<String, String> filters;
  private final Map<String, Object> args;
  private final StringBuilder sql = new StringBuilder();

  public ListFilters(Map<String, String> filters, Map<String, Object> args) {
    this.filters = filters;
    this.args = args;
  }

  public String value(String key) {
    String value = Objects.toString(filters.get(key), "").trim();
    if (value.length() > 200) throw Api.bad("筛选条件过长：" + key);
    return value;
  }

  public ListFilters equal(String key, String expression) {
    return condition(key, expression, false);
  }

  public ListFilters like(String key, String expression) {
    return condition(key, expression, true);
  }

  private ListFilters condition(String key, String expression, boolean like) {
    String value = value(key);
    if (!value.isEmpty()) {
      String binding = "filter_" + key;
      sql.append(" AND ").append(expression).append(like ? " LIKE :" : "=:").append(binding);
      if (like) sql.append(" ESCAPE '!'");
      args.put(
          binding,
          like
              ? "%" + value.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%"
              : value);
    }
    return this;
  }

  public ListFilters dates(String start, String end, String expression) {
    LocalDate first = date(start), last = date(end);
    if (first != null && last != null && first.isAfter(last)) throw Api.bad("起始日期不能晚于结束日期");
    if (first != null) {
      sql.append(" AND ").append(expression).append(">=:filter_").append(start);
      args.put("filter_" + start, first);
    }
    if (last != null) {
      sql.append(" AND ").append(expression).append("<:filter_").append(end);
      args.put("filter_" + end, last.plusDays(1));
    }
    return this;
  }

  private LocalDate date(String key) {
    String raw = value(key);
    if (raw.isEmpty()) return null;
    try {
      return LocalDate.parse(raw);
    } catch (DateTimeParseException e) {
      throw Api.bad("日期格式不正确：" + key);
    }
  }

  @Override
  public String toString() {
    return sql.toString();
  }
}
