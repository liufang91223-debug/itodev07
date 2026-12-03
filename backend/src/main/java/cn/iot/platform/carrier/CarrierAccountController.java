package cn.iot.platform.carrier;

import cn.iot.platform.identity.Actor;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/carrier-accounts")
public class CarrierAccountController {
  private final CarrierAccountService service;

  public CarrierAccountController(CarrierAccountService service) { this.service = service; }

  @GetMapping("/form-options")
  Object formOptions() { return service.formOptions(Actor.current()); }

  @GetMapping("/{id:[0-9]+}")
  Object read(@PathVariable long id) { return service.read(Actor.current(), id); }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Object create(@RequestBody Map<String, Object> body) { return service.save(Actor.current(), null, body); }

  @PutMapping("/{id:[0-9]+}")
  Object update(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return service.save(Actor.current(), id, body);
  }
}
