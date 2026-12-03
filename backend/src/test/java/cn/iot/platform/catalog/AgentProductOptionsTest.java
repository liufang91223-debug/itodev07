package cn.iot.platform.catalog;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.junit.jupiter.api.Test;

class AgentProductOptionsTest {
  @Test
  void productCreatorsCanSelectCustomersAndProductsWithoutManagingEither() {
    var db = mock(Db.class);
    var customers = List.<Map<String, Object>>of(Map.of("id", 26L, "name", "测试客户"));
    var products = List.<Map<String, Object>>of(Map.of("id", 42L, "name", "测试套餐"));
    when(db.rows(contains("FROM agents"), anyMap())).thenReturn(customers);
    when(db.rows(contains("FROM base_products"), anyMap())).thenReturn(products);
    var service = new ProductCatalog(db, mock(Audit.class));
    var creator = new Actor(1, "admin", "writer", "Writer", "OPERATOR",
        Map.of("/agent_products", Map.of("create", true)));

    var options = service.agentFormOptions(creator);

    assertEquals(customers, options.get("agents"));
    assertEquals(products, options.get("base_products"));
    assertFalse(creator.allowed("agents", "view"));
    assertFalse(creator.allowed("base-products", "view"));
  }

  @Test
  void actorsWithoutProductCreatePermissionCannotReadFormOptions() {
    var db = mock(Db.class);
    var service = new ProductCatalog(db, mock(Audit.class));
    for (Actor actor : List.of(
        new Actor(1, "admin", "viewer", "Viewer", "OPERATOR",
            Map.of("/agent_products", Map.of("view", true, "edit", true))),
        new Actor(2, "admin", "manager", "Manager", "OPERATOR",
            Map.of("/agents", Map.of("view", true), "/base_products", Map.of("view", true))),
        new Actor(3, "client", "client", "Client", "",
            Map.of("/agent_products", Map.of("create", true))))) {
      assertEquals(403, assertThrows(Api.Failure.class,
          () -> service.agentFormOptions(actor)).status);
    }
    verifyNoInteractions(db);
  }
}
