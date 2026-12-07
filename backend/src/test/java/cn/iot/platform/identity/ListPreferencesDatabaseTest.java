package cn.iot.platform.identity;

import static org.junit.jupiter.api.Assertions.*;

import cn.iot.platform.common.Api;
import cn.iot.platform.common.Db;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.DriverManager;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

@EnabledIfEnvironmentVariable(named = "IOT_LIST_PREF_DB_TESTS", matches = "true")
class ListPreferencesDatabaseTest {
  private Actor actor(long id, String type) {
    return new Actor(id, type, "test", "test", "", Map.of());
  }

  @Test
  void migrationPersistsOrderedVisibilityAndIsolatesAccountsAreasAndLists() throws Exception {
    String url = System.getenv("DB_URL"), user = System.getenv("DB_USERNAME"), password = System.getenv("DB_PASSWORD");
    assertTrue(url != null && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"), "必须使用独立验证库");
    Flyway.configure().dataSource(url, user, password).load().migrate();
    String list = "/admin/cards|verify-" + UUID.randomUUID();
    var admin = actor(90001, "admin");
    var layout = new ListPreferences.Layout(List.of(new ListPreferences.Column("key:msisdn", true), new ListPreferences.Column("key:iccid", false), new ListPreferences.Column("key:status", true)));
    try {
      try (var connection = DriverManager.getConnection(url, user, password)) {
        var db = new Db(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
        var service = new ListPreferences(db, new ObjectMapper());
        assertTrue(service.load(admin, list).columns().isEmpty());
        service.save(admin, list, layout);
        assertEquals(layout, service.load(admin, list));
        assertTrue(service.load(actor(90002, "admin"), list).columns().isEmpty());
        assertTrue(service.load(actor(90001, "client"), list).columns().isEmpty());
        assertTrue(service.load(admin, list + "-other").columns().isEmpty());
        service.save(actor(90001, "client"), list, new ListPreferences.Layout(List.of(new ListPreferences.Column("key:name", true))));
        assertEquals(layout, service.load(admin, list));
      }
      // A new connection and service instance must read the committed database value.
      try (var connection = DriverManager.getConnection(url, user, password)) {
        var db = new Db(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true)));
        var service = new ListPreferences(db, new ObjectMapper());
        assertEquals(layout, service.load(admin, list));
        var replacement = new ListPreferences.Layout(List.of(new ListPreferences.Column("key:iccid", true)));
        service.save(admin, list, replacement);
        assertEquals(replacement, service.load(admin, list));
        assertEquals(1, db.count("SELECT COUNT(*) FROM user_list_preferences WHERE actor_type='admin' AND user_id=90001 AND list_key=:list", Map.of("list", list)));
        assertThrows(Api.Failure.class, () -> service.save(admin, "../?invalid", replacement));
        assertThrows(Api.Failure.class, () -> service.save(admin, list, new ListPreferences.Layout(List.of(new ListPreferences.Column("x", false)))));
        assertThrows(Api.Failure.class, () -> service.save(admin, list, new ListPreferences.Layout(List.of(new ListPreferences.Column("x", true), new ListPreferences.Column("x", true)))));
        assertThrows(Api.Failure.class, () -> service.save(admin, list, new ListPreferences.Layout(List.of(new ListPreferences.Column("x", null)))));
        assertEquals(replacement, service.load(admin, list));
      }
    } finally {
      try (var connection = DriverManager.getConnection(url, user, password); var statement = connection.prepareStatement("DELETE FROM user_list_preferences WHERE list_key=?")) {
        statement.setString(1, list);
        statement.executeUpdate();
      }
    }
  }
}
