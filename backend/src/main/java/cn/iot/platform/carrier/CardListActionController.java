package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/cards/actions")
public class CardListActionController {
  private final CardListActions actions;

  public CardListActionController(CardListActions actions) {
    this.actions = actions;
  }

  @GetMapping("/catalog")
  Object catalog() {
    Actor.current().require("cards", "view");
    return Api.ok(CardListActions.ACTIONS);
  }

  @PostMapping
  Object create(@RequestBody Map<String, Object> body) {
    return actions.create(Actor.current(), body);
  }

  @GetMapping
  Object history() {
    return actions.history(Actor.current());
  }

  @GetMapping("/{id}")
  Object detail(@PathVariable long id) {
    return actions.detail(Actor.current(), id);
  }
}
