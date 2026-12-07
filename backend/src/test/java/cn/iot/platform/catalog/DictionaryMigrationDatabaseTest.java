package cn.iot.platform.catalog;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/** Requires a dedicated EMPTY verification database; never modifies a business database. */
@EnabledIfEnvironmentVariable(named = "IOT_DICTIONARY_DB_TESTS", matches = "true")
class DictionaryMigrationDatabaseTest {
  private static final String SEED = "db/migration/V31__deployment_dictionary_seeds.sql";
  private static final List<String> TABLES =
      List.of("card_types", "user_business_types", "operator_configs", "external_api_categories");

  @Test
  void seedsFreshDatabaseAndPreservesExistingDictionaryIdsSettingsAndReferences() throws Exception {
    String url = System.getenv("DB_URL");
    if (url == null || !url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"))
      throw new IllegalStateException("Dictionary tests require a dedicated empty *_verify_* database");
    String user = System.getenv("DB_USERNAME"), password = System.getenv("DB_PASSWORD");
    try (Connection connection = DriverManager.getConnection(url, user, password)) {
      var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()", Integer.class),
          "Refusing a nonempty verification database");
      Flyway.configure().dataSource(url, user, password).target("30").load().migrate();
      ScriptUtils.executeSqlScript(connection, new ClassPathResource(SEED));
      assertEquals(6, count(jdbc, "card_types"));
      assertEquals(2, count(jdbc, "user_business_types"));
      assertEquals(3, count(jdbc, "operator_configs"));
      assertEquals(11, count(jdbc, "external_api_categories"));
      assertEquals(3222, count(jdbc, "administrative_regions"));

      // Simulate an existing installation with unrelated IDs, customized/disabled entries and prices.
      jdbc.update("UPDATE card_types SET id=7001 WHERE name='插拔卡'");
      jdbc.update("INSERT INTO card_types(name) VALUES ('自定义验收材质')");
      jdbc.update("INSERT INTO base_product_card_prices(card_type_id,card_type_name,distributor_price) VALUES (7001,'插拔卡',3.50)");
      jdbc.update("UPDATE operator_configs SET name='已有移动名称',status=0,config=JSON_OBJECT('endpoint','https://supplier.invalid') WHERE code='CMCC'");
      jdbc.update("UPDATE external_api_categories SET name='已有分类名称',status=0,sort_order=999 WHERE code='CMCC'");
      jdbc.update("DELETE FROM external_api_categories WHERE code='SHANGHAI_YIXI'");
      var before = TABLES.stream().map(table -> jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id")).toList();
      var references = jdbc.queryForList("SELECT * FROM base_product_card_prices");

      var flyway = Flyway.configure().dataSource(url, user, password).target("31").load();
      assertEquals(1, flyway.migrate().migrationsExecuted);
      assertEquals("31", flyway.info().current().getVersion().getVersion());
      assertEquals(7, count(jdbc, "card_types"));
      assertEquals(references, jdbc.queryForList("SELECT * FROM base_product_card_prices"));
      for (int i = 0; i < TABLES.size(); i++) {
        for (var previous : before.get(i))
          assertEquals(previous, jdbc.queryForMap("SELECT * FROM " + TABLES.get(i) + " WHERE id=?", previous.get("id")));
      }
      assertEquals(11, count(jdbc, "external_api_categories"));
      var after = TABLES.stream().map(table -> jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id")).toList();
      ScriptUtils.executeSqlScript(connection, new ClassPathResource(SEED));
      assertEquals(after, TABLES.stream().map(table -> jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id")).toList());
      assertEquals(0, flyway.migrate().migrationsExecuted);
      flyway.validate();
    }
  }

  private int count(JdbcTemplate jdbc, String table) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
  }
}
