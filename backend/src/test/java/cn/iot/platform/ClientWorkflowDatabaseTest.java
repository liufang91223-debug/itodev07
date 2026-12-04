package cn.iot.platform;

import static org.junit.jupiter.api.Assertions.*;
import cn.iot.platform.billing.*;
import cn.iot.platform.common.*;
import cn.iot.platform.identity.*;
import cn.iot.platform.inventory.CardTransfers;
import cn.iot.platform.orders.Purchasing;
import cn.iot.platform.orders.PurchasePayments;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@SpringBootTest(properties={"logging.level.root=WARN", "carrier.worker-enabled=false", "carrier.scheduler-enabled=false"})
@ContextConfiguration(initializers=BusinessIntegrationTest.TestDatabaseOnly.class)
@EnabledIfEnvironmentVariable(named="IOT_MYSQL_TESTS", matches="true")
@Transactional
class ClientWorkflowDatabaseTest {
  @Autowired Db db;
  @Autowired Purchasing purchasing;
  @Autowired PurchasePayments payments;
  @Autowired PaymentRequests requests;
  @Autowired FinanceService finance;
  @Autowired CardTransfers transfers;

  @Test void addressContactPaymentAndTransfers() {
    String tag = "workflow_" + UUID.randomUUID().toString().substring(0,8);
    long owner = db.insert("agents", Map.of("name",tag,"agent_level",1,"path",tag));
    long other = db.insert("agents", Map.of("name",tag+"x","agent_level",1,"path",tag+"x"));
    var client = new Actor(owner,"client",tag,tag,"",Map.of());
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(client,null,List.of()));
    try {
      var area = db.one("SELECT p.code province,c.code city,d.code district FROM administrative_regions p JOIN administrative_regions c ON c.parent_code=p.code JOIN administrative_regions d ON d.parent_code=c.code WHERE p.level=1 LIMIT 1",Map.of());
      var address = new HashMap<String,Object>(Map.of("receiver_name","张三","phone","13800000000","detail_address","测试路1号","is_default",1,"province_code",area.get("province"),"city_code",area.get("city"),"district_code",area.get("district")));
      long addressId = ((Number)purchasing.saveAddress(client,null,address).get("id")).longValue();
      var contact = db.one("SELECT c.* FROM customer_contacts c JOIN agent_addresses a ON a.customer_contact_id=c.id WHERE a.id=:id",Map.of("id",addressId));
      assertEquals("张三",contact.get("name"));
      assertEquals(0,((Number)contact.get("is_default")).intValue());
      address.put("receiver_name","李四");
      address.put("detail_address","测试路2号");
      purchasing.saveAddress(client,addressId,address);
      assertEquals("李四",db.one("SELECT name FROM customer_contacts WHERE id=:id",Map.of("id",contact.get("id"))).get("name"));
      address.put("city_code",area.get("district"));
      assertThrows(Api.Failure.class,()->purchasing.saveAddress(client,addressId,address));
      long order = db.insert("purchase_orders",Map.of("agent_id",owner,"order_no",tag,"total_quantity",1,"total_amount",10,"payment_status","unpaid"));
      long receipt = db.insert("recharge_orders",Map.of("agent_id",owner,"trade_no",tag,"amount_type","bank_transfer","amount",10,"payment_status","unpaid"));
      requests.submit("recharge-orders",receipt,Map.of("payment_request_note","已线下转账"));
      payments.defer(order,Map.of("days",7));
      assertEquals("deferred",db.one("SELECT payment_status FROM purchase_orders WHERE id=:id",Map.of("id",order)).get("payment_status"));
      assertEquals(1,db.count("SELECT COUNT(*) FROM recharge_orders WHERE purchase_order_id=:id AND payment_status='deferred'",Map.of("id",order)));
      payments.submit(order,Map.of("amount",4,"request_key","payment_request_001"));
      assertEquals("partial",db.one("SELECT payment_status FROM purchase_orders WHERE id=:id",Map.of("id",order)).get("payment_status"));
      assertThrows(Api.Failure.class,()->payments.submit(order,Map.of("amount",1,"request_key","payment_request_002")));
      long first=((Number)db.one("SELECT id FROM purchase_payment_installments WHERE order_id=:id AND status='pending'",Map.of("id",order)).get("id")).longValue();
      var admin = new Actor(1,"admin","admin","管理员","SUPER_ADMIN",Map.of());
      SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(admin,null,List.of()));
      payments.decide(order,first,"reject",Map.of("reason","核对失败"));
      assertEquals("deferred",db.one("SELECT payment_status FROM purchase_orders WHERE id=:id",Map.of("id",order)).get("payment_status"));
      payments.submit(order,Map.of("amount",4,"request_key","payment_request_003"));
      long second=((Number)db.one("SELECT id FROM purchase_payment_installments WHERE order_id=:id AND status='pending'",Map.of("id",order)).get("id")).longValue();
      payments.decide(order,second,"confirm",Map.of());
      assertEquals(0,payments.confirmed(order).compareTo(new java.math.BigDecimal("4")));
      payments.submit(order,Map.of("amount",6,"request_key","payment_request_004"));
      assertEquals("pending_confirm",db.one("SELECT payment_status FROM purchase_orders WHERE id=:id",Map.of("id",order)).get("payment_status"));
      long third=((Number)db.one("SELECT id FROM purchase_payment_installments WHERE order_id=:id AND status='pending'",Map.of("id",order)).get("id")).longValue();
      payments.decide(order,third,"confirm",Map.of());
      assertEquals("paid",db.one("SELECT payment_status FROM purchase_orders WHERE id=:id",Map.of("id",order)).get("payment_status"));
      assertThrows(Api.Failure.class,()->purchasing.close(admin,order,"cancel",null,false));
      purchasing.close(admin,order,"cancel",null,true);
      assertEquals(0,payments.confirmed(order).signum());
      SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(client,null,List.of()));
      db.insert("card_transfer_records",Map.of("batch_no",tag,"iccid",tag,"operator_agent_id",owner,"transfer_type","transfer"));
      db.insert("card_transfer_records",Map.of("batch_no",tag,"iccid",tag,"operator_agent_id",owner,"transfer_type","delivery"));
      assertEquals(1,((Number)transfers.list(client,1,20,tag,null,null,null,null,null).get("total")).intValue());
    } finally { SecurityContextHolder.clearContext(); }
  }
}
