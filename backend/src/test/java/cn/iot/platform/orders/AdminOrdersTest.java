package cn.iot.platform.orders;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminOrdersTest {
  @Test void creationRequiresBothViewAndCreateAndRejectsFinancialFields() {
    var db=mock(Db.class); var service=new AdminOrders(db,mock(Audit.class));
    for(Actor actor:List.of(new Actor(1,"client","c","c","",Map.of()),new Actor(1,"admin","v","v","VIEWER",Map.of("/agent_purchase_orders",Map.of("view",true))))) {
      assertEquals(403,assertThrows(Api.Failure.class,()->service.create(actor,Map.of())).status);
      assertEquals(403,assertThrows(Api.Failure.class,()->service.options(actor)).status);
    }
    var admin=new Actor(1,"admin","a","a","SUPER_ADMIN",Map.of());
    for(String field:List.of("status","reserved_amount","auto_deduct","projects"))
      assertEquals(400,assertThrows(Api.Failure.class,()->service.create(admin,Map.of(field,1))).status);
    verifyNoInteractions(db);
  }
}
