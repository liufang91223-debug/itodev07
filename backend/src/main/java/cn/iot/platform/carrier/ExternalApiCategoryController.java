package cn.iot.platform.carrier;

import cn.iot.platform.identity.Actor;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/carrier-accounts/external-categories")
public class ExternalApiCategoryController {
  private final ExternalApiCategories service;

  public ExternalApiCategoryController(ExternalApiCategories service) {
    this.service = service;
  }

  @GetMapping
  Object list() {
    return service.list(Actor.current());
  }

  @PostMapping
  Object create(@RequestBody Map<String, Object> body) {
    return service.save(Actor.current(), null, body);
  }

  @PutMapping("/{id:[0-9]+}")
  Object update(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return service.save(Actor.current(), id, body);
  }

  @DeleteMapping("/{id:[0-9]+}")
  Object delete(@PathVariable long id) {
    return service.delete(Actor.current(), id);
  }

  @GetMapping("/{code}/catalog")
  Object catalog(@PathVariable String code) {
    return service.catalog(Actor.current(), code);
  }
}
