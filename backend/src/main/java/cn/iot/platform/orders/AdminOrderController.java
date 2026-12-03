package cn.iot.platform.orders;

import cn.iot.platform.identity.Actor;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/v1/admin/orders", "/api/v1/admin/purchase-orders"})
public class AdminOrderController {
  private final AdminOrders service;
  public AdminOrderController(AdminOrders service) { this.service = service; }
  @GetMapping("/form-options") Object options() { return service.options(Actor.current()); }
  @PostMapping @ResponseStatus(HttpStatus.CREATED)
  Object create(@RequestBody Map<String, Object> body) { return service.create(Actor.current(), body); }
}
