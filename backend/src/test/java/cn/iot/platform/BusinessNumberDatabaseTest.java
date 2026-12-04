package cn.iot.platform;

import static org.junit.jupiter.api.Assertions.*;
import cn.iot.platform.common.Api;
import cn.iot.platform.common.Db;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties={"logging.level.root=WARN", "carrier.worker-enabled=false", "carrier.scheduler-enabled=false"})
@ContextConfiguration(initializers=BusinessIntegrationTest.TestDatabaseOnly.class)
@EnabledIfEnvironmentVariable(named="IOT_MYSQL_TESTS", matches="true")
class BusinessNumberDatabaseTest {
  @Autowired Db db;
  @Autowired TransactionTemplate transaction;

  @Test void concurrentAllocationAndLimit() throws Exception {
    String day=LocalDate.now(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.ofPattern("yyMMdd"));
    var args=Map.of("day",day);
    db.update("DELETE FROM business_number_sequences WHERE prefix IN ('QA','QB') AND day_code=:day",args);
    try (var pool=Executors.newFixedThreadPool(8)) {
      List<Future<String>> futures=new ArrayList<>();
      for(int i=0;i<32;i++) futures.add(pool.submit(()->transaction.execute(s->db.nextBusinessNumber("QA"))));
      Set<String> numbers=new HashSet<>();
      for(var future:futures) numbers.add(future.get(20,TimeUnit.SECONDS));
      assertEquals(32,numbers.size());
      assertTrue(numbers.stream().allMatch(n->n.matches("QA[0-9]{9}")));
      assertTrue(numbers.contains("QA"+day+"001"));
      transaction.executeWithoutResult(s->{
        db.nextBusinessNumber("QB");
        db.update("UPDATE business_number_sequences SET last_seq=999 WHERE prefix='QB' AND day_code=:day",args);
      });
      assertThrows(Api.Failure.class,()->transaction.execute(s->db.nextBusinessNumber("QB")));
    } finally { db.update("DELETE FROM business_number_sequences WHERE prefix IN ('QA','QB') AND day_code=:day",args); }
  }
}
