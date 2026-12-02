package cn.iot.platform.carrier;

import cn.iot.platform.identity.Actor;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class PollingRulesController {
  private final PollingRules rules;

  public PollingRulesController(PollingRules rules) {
    this.rules = rules;
  }

  @GetMapping("/api-call-rules/accounts")
  public Object accounts() {
    return rules.accounts(Actor.current());
  }

  @GetMapping("/carrier-accounts/{accountId}/api-call-rules")
  public Object read(@PathVariable long accountId) {
    return rules.read(Actor.current(), accountId);
  }

  @PutMapping("/carrier-accounts/{accountId}/api-call-rules")
  public Object save(@PathVariable long accountId, @RequestBody Map<String, Object> body) {
    return rules.save(Actor.current(), accountId, body);
  }
}
