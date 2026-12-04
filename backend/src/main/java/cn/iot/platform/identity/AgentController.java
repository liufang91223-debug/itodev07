package cn.iot.platform.identity;

import cn.iot.platform.common.Api;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/agents")
public class AgentController {
  private final AgentService service;

  public AgentController(AgentService service) {
    this.service = service;
  }

  @GetMapping
  Object list(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) Integer status,
      @RequestParam(required = false) Integer agent_level, @RequestParam Map<String,String> filters) {
    return service.list(Actor.current(), page, size, keyword, status, agent_level, filters);
  }

  @GetMapping("/form-options")
  Object formOptions() {
    return Api.ok(service.formOptions(Actor.current()));
  }

  @GetMapping("/{id}")
  Object detail(@PathVariable long id) {
    return Api.ok(service.detail(Actor.current(), id));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Object create(@RequestBody Map<String, Object> body) {
    return Api.ok(Map.of("id", service.create(Actor.current(), body)));
  }

  @PutMapping("/{id}")
  Object update(@PathVariable long id, @RequestBody Map<String, Object> body) {
    service.update(Actor.current(), id, body);
    return Api.ok(Map.of("id", id));
  }

  @DeleteMapping("/{id}")
  Object delete(@PathVariable long id) {
    service.delete(Actor.current(), id);
    return Api.ok(Map.of("id", id));
  }

  @PostMapping("/{id}/toggle-status")
  Object toggle(@PathVariable long id) {
    service.toggle(Actor.current(), id);
    return Api.ok(Map.of("id", id));
  }
}
