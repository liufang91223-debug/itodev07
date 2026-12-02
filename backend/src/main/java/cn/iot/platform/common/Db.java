package cn.iot.platform.common;

import java.util.*;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

@Component
public class Db {
  private final NamedParameterJdbcTemplate jdbc;

  public Db(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Map<String, Object>> rows(String sql, Map<String, ?> args) {
    return jdbc.queryForList(sql, args);
  }

  public Map<String, Object> one(String sql, Map<String, ?> args) {
    var rows = rows(sql, args);
    if (rows.isEmpty()) throw Api.missing();
    if (rows.size() != 1) throw Api.conflict("数据不唯一，请联系管理员");
    return rows.getFirst();
  }

  public long count(String sql, Map<String, ?> args) {
    var n = jdbc.queryForObject(sql, args, Long.class);
    return n == null ? 0 : n;
  }

  public int update(String sql, Map<String, ?> args) {
    return jdbc.update(sql, args);
  }

  // Table and column names must be internal constants; user input is always bound.
  public long insert(String table, Map<String, ?> data) {
    if (!table.matches("[a-z_]+")
        || data.isEmpty()
        || data.keySet().stream().anyMatch(k -> !k.matches("[a-z_]+")))
      throw new IllegalArgumentException("Invalid internal identifier");
    var keys = new ArrayList<>(data.keySet());
    String columns = String.join(",", keys.stream().map(k -> "`" + k + "`").toList());
    String bindings = String.join(",", keys.stream().map(k -> ":" + k).toList());
    var holder = new GeneratedKeyHolder();
    jdbc.update(
        "INSERT INTO `" + table + "` (" + columns + ") VALUES (" + bindings + ")",
        new MapSqlParameterSource(data),
        holder,
        new String[] {"id"});
    return Objects.requireNonNull(holder.getKey()).longValue();
  }

  public Map<String, Object> paginate(
      String from, String columns, String order, Map<String, Object> args, int page, int size) {
    if (page < 1 || size < 1 || size > 100) throw Api.bad("页码至少为1，每页1至100条");
    var bindings = new HashMap<>(args);
    bindings.put("limit", size);
    bindings.put("offset", (long) (page - 1) * size);
    long total = count("SELECT COUNT(*) " + from, args);
    return Api.page(
        rows(
            "SELECT "
                + columns
                + " "
                + from
                + " ORDER BY "
                + order
                + " LIMIT :limit OFFSET :offset",
            bindings),
        total,
        page,
        size);
  }
}
