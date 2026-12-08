package cn.iot.platform.inventory;

import cn.iot.platform.common.Api;
import cn.iot.platform.identity.Actor;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
public class CardPeriodController {
  private final CardPeriods periods;

  public CardPeriodController(CardPeriods periods) {
    this.periods = periods;
  }

  @PutMapping("/api/v1/admin/cards/service-period")
  Object updateAdmin(@RequestBody Map<String, Object> body) {
    return Api.ok(periods.update(Actor.current(), body));
  }
}
