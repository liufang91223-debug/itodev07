package cn.iot.platform.catalog;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class ProductCatalogController {
  private final ProductCatalog catalog;

  public ProductCatalogController(ProductCatalog catalog) {
    this.catalog = catalog;
  }

  @GetMapping("/agent-products")
  Object agents(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) Long agent_id,
      @RequestParam(required = false) String keyword, @RequestParam Map<String,String> filters) {
    return catalog.listAgents(Actor.current(), page, size, agent_id, keyword, filters);
  }

  @GetMapping("/{resource:base-products|agent-products}/{id:[0-9]+}")
  Object detail(@PathVariable String resource, @PathVariable long id) {
    return Api.ok(catalog.detail(Actor.current(), resource.equals("agent-products"), id));
  }

  @GetMapping("/agent-products/form-options")
  Object agentFormOptions() {
    return Api.ok(catalog.agentFormOptions(Actor.current()));
  }

  @GetMapping("/{resource:base-products|agent-products}/pricing-options")
  Object pricingOptions(@PathVariable String resource) {
    return Api.ok(catalog.pricingOptions(Actor.current(), resource.equals("agent-products")));
  }

  @PostMapping("/{resource:base-products|agent-products}")
  @ResponseStatus(HttpStatus.CREATED)
  Object create(@PathVariable String resource, @RequestBody Map<String, Object> body) {
    return Api.ok(catalog.save(Actor.current(), resource.equals("agent-products"), null, body));
  }

  @PutMapping("/{resource:base-products|agent-products}/{id:[0-9]+}")
  Object update(
      @PathVariable String resource, @PathVariable long id, @RequestBody Map<String, Object> body) {
    return Api.ok(catalog.save(Actor.current(), resource.equals("agent-products"), id, body));
  }

  @DeleteMapping("/{resource:base-products|agent-products}/{id:[0-9]+}")
  Object delete(@PathVariable String resource, @PathVariable long id) {
    catalog.delete(Actor.current(), resource.equals("agent-products"), id);
    return Api.ok(null);
  }

  @PostMapping("/agent-products/batch-import")
  @ResponseStatus(HttpStatus.CREATED)
  Object importProducts(@RequestBody Map<String, Object> body) {
    return Api.ok(catalog.importProducts(Actor.current(), body));
  }

  @PatchMapping("/{resource:base-products|agent-products}/{id:[0-9]+}/status")
  Object status(
      @PathVariable String resource, @PathVariable long id, @RequestBody Map<String, Object> body) {
    Values.only(body, Set.of("status"));
    return Api.ok(catalog.save(Actor.current(), resource.equals("agent-products"), id, body));
  }
}
