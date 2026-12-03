package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CarrierProductsTest {
  @Test void legacyOptionalAttributesCanBeClearedWithoutLosingRequiredValidation() {
    var body=new HashMap<String,Object>();
    for(String field:List.of("tags","billing_rule","capacity","service_cycle_value")) body.put(field,null);
    var data=CarrierProducts.validateProduct(body,false);
    assertTrue(data.containsKey("capacity"));assertNull(data.get("capacity"));
    assertTrue(data.containsKey("billing_rule"));assertNull(data.get("billing_rule"));
    assertEquals(0L,CarrierProducts.validateProduct(Map.of("service_cycle_value",0),false).get("service_cycle_value"));
    assertThrows(Api.Failure.class,()->CarrierProducts.validateProduct(Map.of("service_cycle_value",-1),false));
    body.put("status",null);
    assertThrows(Api.Failure.class,()->CarrierProducts.validateProduct(body,false));
    assertThrows(Api.Failure.class,()->CarrierProducts.validateProduct(Map.of("name",""),true));
  }
  @Test void validatesPricesAndPreservesIdentifiers() {
    var tier=CarrierProducts.validateTiers(List.of(Map.of("id",42,"period_count",3,"price","0.00","function_fee","1.23","overspeed_fee","0.01"))).getFirst();
    assertEquals(42L,tier.get("id"));
    assertEquals(new BigDecimal("1.23"),tier.get("function_fee"));
    for(Object raw:List.of("bad",List.of(Map.of("period_count",0,"price",1)),List.of(Map.of("period_count",1,"price","0.001")),List.of(Map.of("period_count",1,"price",-1)),List.of(Map.of("period_count",1,"price",1),Map.of("period_count",1,"price",2))))
      assertThrows(Api.Failure.class,()->CarrierProducts.validateTiers(raw));
    assertThrows(Api.Failure.class,()->CarrierProducts.validateProduct(Map.of("name","p","carrier_account_id",4),true));
    assertThrows(Api.Failure.class,()->CarrierProducts.validateProduct(Map.of("name","p","billing_mode","prepay"),true));
    assertThrows(Api.Failure.class,()->CarrierProducts.validateProduct(Map.of("name","p","capacity",-1),true));
    assertThrows(Api.Failure.class,()->CarrierProducts.validateProduct(Map.of("name","p","service_cycle_value","1.5"),true));
  }
  @Test void customerAndReadOnlyStaffCannotMutateAccountBindingsOrOriginals() {
    var db=mock(Db.class); var service=new CarrierProducts(db,mock(Audit.class));
    var viewer=new Actor(2,"admin","viewer","Viewer","VIEWER",Map.of("/carrier_accounts",Map.of("view",true),"/base_carrier_products",Map.of("view",true)));
    var customer=new Actor(3,"client","customer","Customer","",Map.of());
    for(Actor actor:List.of(viewer,customer)) {
      assertEquals(403,assertThrows(Api.Failure.class,()->service.save(actor,null,Map.of("name","x"))).status);
      assertEquals(403,assertThrows(Api.Failure.class,()->service.bind(actor,1,Map.of("base_product_ids",List.of(1)))).status);
      assertEquals(403,assertThrows(Api.Failure.class,()->service.saveBinding(actor,1,2,Map.of("status",1))).status);
      assertEquals(403,assertThrows(Api.Failure.class,()->service.unbind(actor,1,2)).status);
      assertEquals(403,assertThrows(Api.Failure.class,()->service.delete(actor,1)).status);
      assertEquals(403,assertThrows(Api.Failure.class,()->service.batchBindings(actor,1,Map.of("ids",List.of(1),"status",0),false)).status);
      assertEquals(403,assertThrows(Api.Failure.class,()->service.export(actor,Map.of())).status);
    }
    verifyNoInteractions(db);
  }
  @Test void accountCardListAndExportRespectPermissionsBeforeReading() {
    var db=mock(Db.class);var service=new CarrierAccountCards(db);
    var customer=new Actor(3,"client","customer","Customer","",Map.of());
    var viewer=new Actor(2,"admin","viewer","Viewer","VIEWER",Map.of("/carrier_accounts",Map.of("view",true)));
    assertEquals(403,assertThrows(Api.Failure.class,()->service.list(customer,1,1,20,Map.of())).status);
    assertEquals(403,assertThrows(Api.Failure.class,()->service.export(viewer,1,Map.of())).status);
    verifyNoInteractions(db);
  }
}
