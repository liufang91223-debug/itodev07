package cn.iot.platform.carrier;

import cn.iot.platform.identity.Actor;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/cmcc/accounts")
public class CmccController {
  private final CmccService service;
  public CmccController(CmccService service) { this.service = service; }
  @GetMapping public Object accounts() { return service.accounts(Actor.current()); }
  @PostMapping @ResponseStatus(HttpStatus.CREATED)
  public Object create(@RequestBody Map<String, Object> body) { return service.save(Actor.current(), null, body); }
  @GetMapping("/{id}") public Object read(@PathVariable long id) { return service.read(Actor.current(), id); }
  @PutMapping("/{id}") public Object save(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return service.save(Actor.current(), id, body);
  }
  @PostMapping("/{id}/query") public Object query(@PathVariable long id, @RequestBody Map<String, Object> body) {
    return service.query(Actor.current(), id, body);
  }
}
