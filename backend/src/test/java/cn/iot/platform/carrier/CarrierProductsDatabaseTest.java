package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import cn.iot.platform.inventory.Inbound;
import java.math.BigDecimal;
import java.sql.DriverManager;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="IOT_CARRIER_PRODUCT_DB_TESTS", matches="true")
class CarrierProductsDatabaseTest {
  @SuppressWarnings("unchecked") static Map<String,Object> data(Object result) { return (Map<String,Object>)((Map<?,?>)result).get("data"); }
  @SuppressWarnings("unchecked") static List<Map<String,Object>> tiers(Map<String,Object> row) { return (List<Map<String,Object>>)row.get("tiers"); }
  @Test void sharedOriginalsAccountPricesAndInboundReferencesStaySeparated() throws Exception {
    String url=System.getenv("DB_URL");
    assertTrue(url!=null && url.matches("jdbc:mysql://[^/]+/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\\?.*)?"));
    try(var connection=DriverManager.getConnection(url,System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"))) {
      connection.setAutoCommit(false);
      try {
        org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(true);
        var db=new Db(new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection,true)));
        var actor=new Actor(1,"admin","test","Test","SUPER_ADMIN",Map.of());
        var service=new CarrierProducts(db,new Audit(db)); var inbound=new Inbound(db,new Audit(db));
        String marker="parity_"+UUID.randomUUID();
        long supplier=db.insert("suppliers",Map.of("name",marker));
        long a=db.insert("carrier_accounts",Map.of("name",marker+"a","supplier_id",supplier,"carrier_type","移动"));
        long b=db.insert("carrier_accounts",Map.of("name",marker+"b","supplier_id",supplier,"carrier_type","移动"));
        long product=service.save(actor,null,Map.of("name",marker,"tiers",List.of(Map.of("period_count",1,"price","10.00"))));
        long originalTier=Values.id(tiers(service.detail(actor,product)).getFirst(),"id");
        var stock=new HashMap<String,Object>(Map.of("supplier_id",supplier,"carrier_account_id",b,"carrier_product_id",product,"card_material","普通插拔卡","card_size","三切卡","validate_only",true,"card_text","8986"+String.format("%016d",Math.floorMod(System.nanoTime(),1_000_000_000_000_000L))));
        assertEquals(404,assertThrows(Api.Failure.class,()->inbound.create(actor,stock)).status); // Unbound originals are not global account products.
        assertEquals(1,data(service.bind(actor,a,Map.of("base_product_ids",List.of(product)))).get("imported"));
        assertEquals(1,data(service.bind(actor,a,Map.of("base_product_ids",List.of(product)))).get("skipped"));
        long binding=Values.id(db.one("SELECT id FROM carrier_account_product_bindings WHERE carrier_account_id=:a AND carrier_product_id=:p",Map.of("a",a,"p",product)),"id");
        assertTrue(tiers(service.binding(actor,a,binding)).isEmpty());
        assertEquals(404,assertThrows(Api.Failure.class,()->service.binding(actor,b,binding)).status);
        assertEquals(404,assertThrows(Api.Failure.class,()->service.saveBinding(actor,b,binding,Map.of("status",0))).status);
        service.saveBinding(actor,a,binding,Map.of("operator_product_id","cmcc-test","traffic_attribute","定向流量","suspend_fee","2.50","tiers",List.of(Map.of("period_count",3,"price","18.50"))));
        long tier=Values.id(tiers(service.binding(actor,a,binding)).getFirst(),"id");
        service.saveBinding(actor,a,binding,Map.of("tiers",List.of(Map.of("id",tier,"period_count",3,"price","19.50"))));
        assertEquals(tier,Values.id(tiers(service.binding(actor,a,binding)).getFirst(),"id"));
        assertEquals(originalTier,Values.id(tiers(service.detail(actor,product)).getFirst(),"id"));
        assertEquals(new BigDecimal("10.00"),tiers(service.detail(actor,product)).getFirst().get("price"));
        assertEquals(400,assertThrows(Api.Failure.class,()->service.saveBinding(actor,a,binding,Map.of("tiers",List.of(Map.of("id",originalTier,"period_count",1,"price",2))))).status);
        stock.put("carrier_account_id",a); stock.put("carrier_product_tier_id",originalTier);
        assertEquals(400,assertThrows(Api.Failure.class,()->inbound.create(actor,stock)).status);
        stock.put("carrier_product_tier_id",tier); stock.put("validate_only",false);
        assertEquals(1,data(inbound.create(actor,stock)).get("success"));
        var cards=new CarrierAccountCards(db);
        @SuppressWarnings("unchecked") var accountRows=(List<Map<String,Object>>)((Map<?,?>)cards.list(actor,a,1,20,Map.of())).get("items");
        assertEquals(1,accountRows.size());
        assertEquals(0L,((Number)((Map<?,?>)cards.list(actor,b,1,20,Map.of())).get("total")).longValue());
        db.update("UPDATE cards SET carrier_card_status='运营商已激活',activate_time='2026-12-01 13:14:15',status='active' WHERE iccid=:iccid",Map.of("iccid",stock.get("card_text")));
        db.update("UPDATE sim_card_inventories SET carrier_status='旧入库状态',activation_time='2025-01-01 00:00:00' WHERE carrier_account_id=:a",Map.of("a",a));
        @SuppressWarnings("unchecked") var filtered=(List<Map<String,Object>>)((Map<?,?>)cards.list(actor,a,1,20,Map.of("keyword",stock.get("card_text").toString(),"card_status","active","status","在库"))).get("items");
        assertEquals(1,filtered.size()); assertEquals("运营商已激活",filtered.getFirst().get("carrier_status"));
        String csv=new String(cards.export(actor,a,Map.of("card_status","active")),java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csv.contains("\t"+stock.get("card_text")));assertTrue(csv.contains("运营商已激活"));assertTrue(csv.contains("2026-12-01 13:14:15"));assertFalse(csv.contains("旧入库状态"));
        assertFalse(new String(cards.export(actor,b,Map.of()),java.nio.charset.StandardCharsets.UTF_8).contains(stock.get("card_text").toString()));
        assertEquals(0L,((Number)((Map<?,?>)cards.list(actor,a,1,20,Map.of("card_status","pending"))).get("total")).longValue());
        assertEquals(409,assertThrows(Api.Failure.class,()->service.saveBinding(actor,a,binding,Map.of("tiers",List.of()))).status);
        assertEquals(409,assertThrows(Api.Failure.class,()->service.unbind(actor,a,binding)).status);
        assertEquals(409,assertThrows(Api.Failure.class,()->service.delete(actor,product)).status);
        service.bind(actor,b,Map.of("base_product_ids",List.of(product)));
        long unused=Values.id(db.one("SELECT id FROM carrier_account_product_bindings WHERE carrier_account_id=:a AND carrier_product_id=:p",Map.of("a",b,"p",product)),"id");
        assertEquals(400,assertThrows(Api.Failure.class,()->service.batchBindings(actor,a,Map.of("ids",List.of(binding,unused),"status",0),false)).status);
        assertEquals(1L,Values.id(service.binding(actor,a,binding),"status"));
        service.batchBindings(actor,b,Map.of("ids",List.of(unused),"status",0),false);
        assertEquals(0L,Values.id(service.binding(actor,b,unused),"status"));
        service.batchBindings(actor,b,Map.of("ids",List.of(unused),"status",1),false);
        // A referenced binding blocks the whole selection before any unused row is removed.
        long extra=service.save(actor,null,Map.of("name",marker+"unused"));
        service.bind(actor,a,Map.of("base_product_ids",List.of(extra)));
        long extraBinding=Values.id(db.one("SELECT id FROM carrier_account_product_bindings WHERE carrier_account_id=:a AND carrier_product_id=:p",Map.of("a",a,"p",extra)),"id");
        assertEquals(409,assertThrows(Api.Failure.class,()->service.batchBindings(actor,a,Map.of("binding_ids",List.of(extraBinding,binding)),true)).status);
        assertEquals(extraBinding,Values.id(service.binding(actor,a,extraBinding),"id"));
        service.batchBindings(actor,a,Map.of("binding_ids",List.of(extraBinding)),true);
        service.delete(actor,extra);
        try(var workbook=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(service.export(actor,Map.of("keyword",marker,"status",1))))) {
          var sheet=workbook.getSheetAt(0);
          assertEquals(1,sheet.getLastRowNum());
          assertEquals(marker,sheet.getRow(1).getCell(0).getStringCellValue());
          assertEquals(1d,sheet.getRow(1).getCell(9).getNumericCellValue());
          assertEquals("有效",sheet.getRow(1).getCell(8).getStringCellValue());
          assertEquals(11,sheet.getRow(0).getLastCellNum());
          assertEquals("自然月",sheet.getRow(1).getCell(6).getStringCellValue());
          assertEquals(1d,sheet.getRow(1).getCell(7).getNumericCellValue());
          assertTrue(sheet.getRow(1).getCell(10).getStringCellValue().matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
        }
        service.save(actor,product,Map.of("service_cycle_value",0,"service_cycle_type","按天"));
        try(var workbook=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(service.export(actor,Map.of("ids",List.of(product)))))) {
          assertEquals("按天",workbook.getSheetAt(0).getRow(1).getCell(6).getStringCellValue());
        }
        var nullable=new HashMap<String,Object>();nullable.put("service_cycle_value",null);nullable.put("service_cycle_type",null);nullable.put("billing_rule",null);
        service.save(actor,product,nullable);
        try(var workbook=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(service.export(actor,Map.of("ids",List.of(product)))))) {
          assertEquals("",workbook.getSheetAt(0).getRow(1).getCell(6).getStringCellValue());
        }
        service.batchBindings(actor,b,Map.of("binding_ids",List.of(unused)),true);
        assertEquals(0L,db.count("SELECT COUNT(*) FROM carrier_account_product_bindings WHERE id=:id",Map.of("id",unused)));
        assertTrue(db.count("SELECT COUNT(*) FROM carrier_account_logs WHERE carrier_account_id=:a",Map.of("a",a))>=4);
        assertEquals(1L,db.count("SELECT COUNT(*) FROM carrier_products WHERE id=:p",Map.of("p",product)));
      } finally {
        org.springframework.transaction.support.TransactionSynchronizationManager.setActualTransactionActive(false);
        connection.rollback();
      }
    }
  }
}
