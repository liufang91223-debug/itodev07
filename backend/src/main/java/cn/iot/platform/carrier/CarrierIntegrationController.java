package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import cn.iot.platform.identity.Actor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/carrier-accounts/integration-capabilities")
public class CarrierIntegrationController {
  private final CarrierRegistry registry;
  public CarrierIntegrationController(CarrierRegistry registry) { this.registry = registry; }
  @GetMapping
  Object capabilities(@RequestParam String carrier) {
    Actor.current().require("carrier-accounts", "view");
    return Api.ok(registry.describe(carrier));
  }
}
