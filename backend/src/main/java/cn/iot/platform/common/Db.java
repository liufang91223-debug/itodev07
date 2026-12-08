package cn.iot.platform.common;

import java.util.*;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;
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

  // The caller's transaction holds the sequence row until the document commits.
  public String nextBusinessNumber(String prefix) {
    if (!prefix.matches("[A-Z]{2}")) throw new IllegalArgumentException("Invalid number prefix");
    if (!TransactionSynchronizationManager.isActualTransactionActive())
      throw new IllegalStateException("Business numbers require a transaction");
    LocalDate date = LocalDate.now(ZoneId.of("Asia/Shanghai"));
    String day = date.format(DateTimeFormatter.ofPattern("yyMMdd"));
    var args = Map.of("prefix", prefix, "day", day, "date", date);
    update("INSERT INTO business_number_sequences(prefix,day_code,full_date,last_seq) VALUES(:prefix,:day,:date,0) ON DUPLICATE KEY UPDATE prefix=prefix", args);
    var current = one("SELECT full_date,last_seq FROM business_number_sequences WHERE prefix=:prefix AND day_code=:day FOR UPDATE", args);
    if (!date.equals(((java.sql.Date) current.get("full_date")).toLocalDate()))
      throw Api.conflict("编号日期与历史记录冲突，请联系管理员");
    int value = ((Number) current.get("last_seq")).intValue();
    if (value >= 999) throw Api.conflict("当天该类编号已用完（最多999个），请联系管理员");
    update("UPDATE business_number_sequences SET last_seq=last_seq+1 WHERE prefix=:prefix AND day_code=:day", args);
    return prefix + day + String.format(Locale.ROOT, "%03d", value + 1);
  }

  // Table and column names must be internal constants; user input is always bound.
  @Transactional
  public long insert(String table, Map<String, ?> data) {
    if (!table.matches("[a-z_]+")
        || data.isEmpty()
        || data.keySet().stream().anyMatch(k -> !k.matches("[a-z_]+")))
      throw new IllegalArgumentException("Invalid internal identifier");
    if ((table.equals("monthly_bills") || table.equals("wallet_logs")) && !data.containsKey("business_no")) {
      var numbered = new HashMap<String, Object>(data);
      numbered.put("business_no", nextBusinessNumber(table.equals("monthly_bills") ? "ZD" : "ZJ"));
      data = numbered;
    }
    if (table.equals("suppliers") && data.get("code") == null) {
      var numbered = new HashMap<String, Object>(data);
      numbered.put("code", nextBusinessNumber("SU"));
      data = numbered;
    }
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
