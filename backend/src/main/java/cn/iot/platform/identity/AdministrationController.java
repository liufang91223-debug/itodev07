package cn.iot.platform.identity;

import cn.iot.platform.common.Api;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdministrationController {
  private final Administration service;

  public AdministrationController(Administration service) {
    this.service = service;
  }

  @GetMapping("/{resource:roles|admin-users}")
  Object list(
      @PathVariable String resource,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword, @RequestParam Map<String,String> filters) {
    return service.list(Actor.current(), resource.equals("roles"), page, size, keyword, filters);
  }

  @GetMapping("/{resource:roles|admin-users}/{id}")
  Object detail(@PathVariable String resource, @PathVariable long id) {
    return Api.ok(service.detail(Actor.current(), resource.equals("roles"), id));
  }

  @PostMapping("/{resource:roles|admin-users}")
  @ResponseStatus(HttpStatus.CREATED)
  Object create(@PathVariable String resource, @RequestBody Map<String, Object> body) {
    return Api.ok(
        Map.of("id", service.save(Actor.current(), resource.equals("roles"), null, body)));
  }

  @PutMapping("/{resource:roles|admin-users}/{id}")
  Object update(
      @PathVariable String resource, @PathVariable long id, @RequestBody Map<String, Object> body) {
    return Api.ok(Map.of("id", service.save(Actor.current(), resource.equals("roles"), id, body)));
  }

  @DeleteMapping("/{resource:roles|admin-users}/{id}")
  Object delete(@PathVariable String resource, @PathVariable long id) {
    service.delete(Actor.current(), resource.equals("roles"), id);
    return Api.ok(Map.of("id", id));
  }

  @GetMapping("/auth/roles/{id}/permissions")
  Object permissions(@PathVariable long id) {
    return Api.ok(service.permissions(Actor.current(), id));
  }

  @PutMapping("/auth/roles/{id}/permissions")
  Object permissions(@PathVariable long id, @RequestBody Map<String, Object> body) {
    service.permissions(Actor.current(), id, body);
    return Api.ok(Map.of("id", id));
  }
}
