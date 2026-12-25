package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.orders.AdminOrders;
import java.math.BigDecimal;
import java.sql.DriverManager;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="IOT_INBOUND_DB_TESTS", matches="true")
class InboundDatabaseTest {
  @SuppressWarnings("unchecked")
  static Map<String,Object> data(Object result) { return (Map<String,Object>) ((Map<?,?>)result).get("data"); }
  @Test void createsManualOrderAndTransactionalInventoryWithoutCallingACarrier() throws Exception {
    String url=System.getenv("DB_URL");
    assertTrue(url != null && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    try(var connection=DriverManager.getConnection(url,System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"))) {
      connection.setAutoCommit(false);
      try {
        org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(true);
        var db=new Db(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection,true)));
        var actor=new Actor(1,"admin","test","test","SUPER_ADMIN",Map.of());
        String marker="inbound_test_"+UUID.randomUUID().toString().substring(0,8);
        long supplier=db.insert("suppliers",Map.of("name",marker));
        long account=db.insert("carrier_accounts",Map.of("name",marker,"supplier_id",supplier,"carrier_type","移动"));
        var service=new Inbound(db,new Audit(db));
        var created=data(service.product(actor,Map.of("supplier_id",supplier,"carrier_account_id",account,"name",marker,"billing_mode","预付")));
        long product=Values.id(created,"id");
        String prefix="8986"+String.format("%015d",Math.floorMod(System.nanoTime(),1_000_000_000_000_000L));
        var body=new HashMap<String,Object>(Map.of("supplier_id",supplier,"carrier_account_id",account,"carrier_product_id",product,"open_card_date","2026-12-01","card_price","1.23","card_text",prefix+"1\t106"+prefix.substring(7,17)+"\t001234567890123\t2026-11-30\n"+prefix+"2\n"+prefix+"2"));
        long binding=Values.id(created,"binding_id");
        db.update("UPDATE carrier_account_product_bindings SET traffic_attribute='定向流量' WHERE id=:id",Map.of("id",binding));
        long tier=db.insert("carrier_product_tiers",Map.of("binding_id",binding,"period_count",3,"price",new BigDecimal("18.50")));
        body.putAll(Map.of("card_material","工业级贴片卡","card_size","5mm*6mm","carrier_product_tier_id",tier,"cycle_quantity",3,"apn_params","CMIOT","other_services","短信","silence_period",6,"overspeed_stop",true,"test_enabled",true));
        body.put("test_days",3); body.put("test_traffic",6); body.put("validate_only",true);
        assertEquals(2,data(service.create(actor,body)).get("success"));
        assertEquals(0L,db.count("SELECT COUNT(*) FROM inventory_batches WHERE carrier_account_id=:id",Map.of("id",account)));
        assertEquals(0L,db.count("SELECT COUNT(*) FROM cards WHERE iccid=:id",Map.of("id",prefix+"1")));
        body.put("card_size","标准卡");
        assertEquals(400,assertThrows(Api.Failure.class,()->service.create(actor,body)).status);
        body.put("card_size","5mm*6mm"); body.put("carrier_product_tier_id",Long.MAX_VALUE);
        assertEquals(400,assertThrows(Api.Failure.class,()->service.create(actor,body)).status);
        body.put("carrier_product_tier_id",tier); body.put("test_traffic",7);
        assertEquals(400,assertThrows(Api.Failure.class,()->service.create(actor,body)).status);
        body.put("test_traffic",6); body.put("validate_only",false);
        var result=data(service.create(actor,body));
        assertEquals(2,result.get("success")); assertEquals(1,result.get("duplicates"));
        long batch=((Number)result.get("batch_id")).longValue();
        assertEquals(2L,db.count("SELECT COUNT(*) FROM sim_card_inventories WHERE batch_id=:id",Map.of("id",batch)));
        assertEquals(0,new BigDecimal("2.46").compareTo((BigDecimal)db.one("SELECT total_card_price FROM inventory_batches WHERE id=:id",Map.of("id",batch)).get("total_card_price")));
        assertEquals(2L,Values.id(data(service.batch(actor,batch)),"inventory_count"));
        service.updateBatch(actor,batch,Map.of("remarks","核对后的批次备注"));
        assertEquals("核对后的批次备注",data(service.batch(actor,batch)).get("remarks"));
        assertEquals(400,assertThrows(Api.Failure.class,()->service.updateBatch(actor,batch,Map.of("success_count",1))).status);
        assertEquals(400,assertThrows(Api.Failure.class,()->service.updateBatch(actor,batch,Map.of("fail_count",1))).status);
        assertEquals(409,assertThrows(Api.Failure.class,()->service.deleteBatch(actor,batch)).status);
        var row=db.one("SELECT c.* FROM cards c JOIN sim_card_inventories i ON i.card_id=c.id WHERE i.batch_id=:id AND c.iccid=:iccid",Map.of("id",batch,"iccid",prefix+"1"));
        assertEquals("001234567890123",row.get("imsi")); assertEquals("inventory",row.get("status")); assertNull(row.get("agent_id")); assertNull(row.get("carrier_card_status"));
        var inventory=db.one("SELECT * FROM sim_card_inventories WHERE batch_id=:id LIMIT 1",Map.of("id",batch));
        assertEquals("工业级贴片卡",inventory.get("card_material")); assertEquals("5mm*6mm",inventory.get("card_size"));
        assertEquals("定向流量",inventory.get("flow_attribute")); assertEquals("CMIOT",inventory.get("apn_params")); assertEquals("短信",inventory.get("other_services"));
        assertEquals(3L,((Number)inventory.get("cycle_quantity")).longValue()); assertEquals(6L,((Number)inventory.get("silence_period")).longValue());
        assertEquals(1,((Number)inventory.get("overspeed_stop")).intValue()); assertEquals(3L,((Number)inventory.get("test_months")).longValue());
        assertEquals(tier,((Number)inventory.get("carrier_product_tier_id")).longValue());
        db.update("UPDATE carrier_product_tiers SET price=99 WHERE id=:id",Map.of("id",tier));
        assertEquals(0,new BigDecimal("18.50").compareTo((BigDecimal)data(service.batch(actor,batch)).get("tier_price")));
        var detail=data(service.detail(actor,((Number)inventory.get("id")).longValue()));
        assertEquals(0,new BigDecimal("18.50").compareTo((BigDecimal)detail.get("tier_price")));
        assertEquals("1自然月",detail.get("service_cycle")); assertEquals(3L,((Number)detail.get("test_days")).longValue());
        assertEquals(0,new BigDecimal("6.00").compareTo((BigDecimal)detail.get("test_traffic")));
        assertEquals(0,data(service.create(actor,body)).get("success"));
        body.put("card_text",prefix+"3\t\t001234567890123");
        assertEquals(409,assertThrows(Api.Failure.class,()->service.create(actor,body)).status);
        assertEquals(1L,db.count("SELECT COUNT(*) FROM inventory_batches WHERE carrier_account_id=:id",Map.of("id",account)));
        body.put("supplier_id",Long.MAX_VALUE);
        assertEquals(404,assertThrows(Api.Failure.class,()->service.create(actor,body)).status);

        body.put("supplier_id",supplier); body.remove("open_card_date"); body.put("card_text","106"+prefix.substring(7,17));
        // Phone already attached to an existing card: skip rather than assigning another account.
        assertEquals(0,data(service.create(actor,body)).get("success"));
        body.put("card_text","9"+prefix.substring(6,18)); body.put("total_card_price","5.67");
        body.put("test_enabled",false); body.put("test_days",null); body.put("test_traffic",null);
        var phone=data(service.create(actor,body)); assertEquals(1,phone.get("success"));
        var phoneDetail=data(service.detail(actor,((Number)db.one("SELECT id FROM sim_card_inventories WHERE batch_id=:id",Map.of("id",phone.get("batch_id"))).get("id")).longValue()));
        assertNull(phoneDetail.get("iccid")); assertNull(phoneDetail.get("test_months")); assertNull(phoneDetail.get("test_days"));
        assertEquals(0,new BigDecimal("5.67").compareTo((BigDecimal)phoneDetail.get("total_card_price")));
        body.put("card_text","7"+prefix.substring(6,18)); body.put("card_price",""); body.put("total_card_price","");
        var noCost=data(service.create(actor,body));
        var noCostBatch=db.one("SELECT card_price,total_card_price FROM inventory_batches WHERE id=:id",Map.of("id",noCost.get("batch_id")));
        assertNull(noCostBatch.get("card_price")); assertNull(noCostBatch.get("total_card_price"));
        long agent=db.insert("agents",Map.of("name",marker,"agent_level",1,"path","/"+marker));
        var orders=new AdminOrders(db,new Audit(db));
        var order=data(orders.create(actor,Map.of("agent_id",agent,"delivery_method","自提","total_quantity",2,"total_amount","12.34","payment_status","unpaid")));
        var saved=db.one("SELECT * FROM purchase_orders WHERE id=:id",Map.of("id",order.get("id")));
        assertEquals("待审核",saved.get("status")); assertEquals(0,((BigDecimal)saved.get("reserved_amount")).signum());
        assertEquals(0L,((Number)saved.get("auto_deduct")).longValue());
        assertEquals(0L,db.count("SELECT COUNT(*) FROM wallets WHERE agent_id=:id",Map.of("id",agent)));
        assertEquals(400,assertThrows(Api.Failure.class,()->orders.create(actor,Map.of("agent_id",agent,"delivery_method","自提","total_quantity",0,"total_amount","12.34","payment_status","unpaid"))).status);
      } finally {
        org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(false);
        connection.rollback();
      }
    }
  }
}
