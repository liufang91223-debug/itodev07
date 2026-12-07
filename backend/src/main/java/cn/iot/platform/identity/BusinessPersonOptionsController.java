package cn.iot.platform.identity;

import cn.iot.platform.common.Api;
import cn.iot.platform.common.Db;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/v1/admin/business-person-options", "/api/v1/client/business-person-options"})
public class BusinessPersonOptionsController {
  private final Db db;

  public BusinessPersonOptionsController(Db db) {
    this.db = db;
  }

  @GetMapping
  Object active() {
    Actor.current();
    return Api.ok(db.rows("SELECT id,name FROM business_persons WHERE status=1 ORDER BY name,id", Map.of()));
  }
}
