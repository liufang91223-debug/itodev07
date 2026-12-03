package cn.iot.platform.catalog;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class SupplierOptionsTest {
  @Test
  void supplierWritersCanSelectPartiesWithoutPartyManagementPermission() {
    Db db = mock(Db.class);
    var service = new Resources(db, mock(Audit.class), mock(ClientPolicy.class));
    for (String action : List.of("create", "edit")) {
      var writer = new Actor(1, "admin", "writer", "Writer", "OPERATOR",
          Map.of("/suppliers", Map.of(action, true)));
      assertDoesNotThrow(() -> service.supplierFormOptions(writer));
    }
  }

  @Test
  void viewersPartyManagersAndClientsCannotReadSupplierFormOptions() {
    Db db = mock(Db.class);
    var service = new Resources(db, mock(Audit.class), mock(ClientPolicy.class));
    for (Actor actor : List.of(
        new Actor(1, "admin", "viewer", "Viewer", "VIEWER", Map.of("/suppliers", Map.of("view", true))),
        new Actor(2, "admin", "party", "Party", "OPERATOR", Map.of("/contracting_parties", Map.of("view", true))),
        new Actor(3, "client", "client", "Client", "", Map.of("/suppliers", Map.of("edit", true))))) {
      assertEquals(403, assertThrows(Api.Failure.class,
          () -> service.supplierFormOptions(actor)).status);
    }
    verifyNoInteractions(db);
  }
}
