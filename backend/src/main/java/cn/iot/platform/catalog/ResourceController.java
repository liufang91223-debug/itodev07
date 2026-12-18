package cn.iot.platform.catalog;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/{area:admin|client}/{resource}")
public class ResourceController {
  private final Resources service;

  public ResourceController(Resources service) {
    this.service = service;
  }

  @GetMapping
  Object list(
      @PathVariable String resource,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status, @RequestParam Map<String,String> filters) {
    return service.list(Actor.current(), resource, page, size, keyword, status, filters);
  }

  @GetMapping("/customer-options")
  Object customerOptions(@PathVariable String resource) {
    if (!"announcements".equals(resource)) throw Api.missing();
    return Api.ok(service.announcementCustomerOptions(Actor.current()));
  }

  @GetMapping("/{id:[0-9]+}")
  Object detail(@PathVariable String resource, @PathVariable long id) {
    return Api.ok(service.detail(Actor.current(), resource, id));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Object create(@PathVariable String resource, @RequestBody Map<String, Object> body) {
    return Api.ok(Map.of("id", service.create(Actor.current(), resource, body)));
  }

  @PutMapping("/{id:[0-9]+}")
  Object update(
      @PathVariable String resource, @PathVariable long id, @RequestBody Map<String, Object> body) {
    service.update(Actor.current(), resource, id, body);
    return Api.ok(Map.of("id", id));
  }

  @DeleteMapping("/{id:[0-9]+}")
  Object delete(@PathVariable String resource, @PathVariable long id) {
    service.delete(Actor.current(), resource, id);
    return Api.ok(Map.of("id", id));
  }

  // Authorized full result set; the web client uses its complete list schema and
  // the same display formatters as the table to generate the downloadable file.
  @GetMapping("/export-data")
  Object exportData(
      @PathVariable String resource,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status, @RequestParam Map<String,String> filters) {
    return Api.ok(service.export(Actor.current(), resource, keyword, status, filters));
  }

  @GetMapping("/export")
  ResponseEntity<String> export(
      @PathVariable String resource,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) String status, @RequestParam Map<String,String> filters) {
    var rows = service.export(Actor.current(), resource, keyword, status, filters);
    var out = new StringBuilder("\uFEFF");
    if (!rows.isEmpty()) {
      var keys = new ArrayList<>(rows.getFirst().keySet());
      out.append(String.join(",", keys)).append("\r\n");
      for (var row : rows) {
        out.append(String.join(",", keys.stream().map(k -> csv(row.get(k))).toList()))
            .append("\r\n");
      }
    }
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + resource + ".csv\"")
        .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
        .body(out.toString());
  }

  public static String csv(Object value) {
    String s = Objects.toString(value, "");
    if (s.matches("(?s)^\\s*[=+@-].*") || s.startsWith("\t") || s.startsWith("\r")) s = "'" + s;
    return "\"" + s.replace("\"", "\"\"") + "\"";
  }
}
