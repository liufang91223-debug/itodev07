package cn.iot.platform.carrier;

import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/cards")
public class CardListRefreshController {
  private final CardListRefresh refresh;

  public CardListRefreshController(CardListRefresh refresh) {
    this.refresh = refresh;
  }

  @PostMapping("/refresh")
  Object submit(@RequestBody Map<String, Object> body) {
    return refresh.submit(Actor.current(), body);
  }

  @GetMapping("/refresh-jobs/{id}")
  Object task(@PathVariable long id, @RequestParam(defaultValue = "1") int page) {
    return refresh.task(Actor.current(), id, page);
  }
}
