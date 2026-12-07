package cn.iot.platform.catalog;

import cn.iot.platform.carrier.CarrierProducts;
import cn.iot.platform.common.*;
import cn.iot.platform.identity.*;
import java.util.*;
import java.util.function.IntFunction;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@Service
public class ListOperations {
  private final AgentService agents;
  private final ProductCatalog products;
  private final CarrierProducts carrierProducts;

  public ListOperations(
      AgentService agents, ProductCatalog products, CarrierProducts carrierProducts) {
    this.agents = agents;
    this.products = products;
    this.carrierProducts = carrierProducts;
  }

  @Transactional
  public Object batch(Actor actor, String resource, Map<String, Object> body) {
    if (!Set.of("agents", "base-products", "agent-products", "base-carrier-products")
        .contains(resource)) throw Api.bad("不支持的批量操作");
    Values.only(body, Set.of("ids", "action"));
    String action = Values.text(body, "action", 20, true);
    if (!Set.of("enable", "disable").contains(action)) throw Api.bad("批量操作不正确");
    actor.require(resource, "edit");
    actor.require(resource, "view");
    if (!(body.get("ids") instanceof List<?> raw) || raw.isEmpty() || raw.size() > 500)
      throw Api.bad("每次请选择1至500条");
    var ids = new TreeSet<Long>();
    for (var id : raw) ids.add(Values.integer(id, "id", 1, Long.MAX_VALUE));
    for (long id : ids) {
      if (resource.equals("agents")) {
        if (action.equals("delete")) agents.delete(actor, id);
        else agents.update(actor, id, Map.of("status", action.equals("enable") ? 1 : 2));
      } else if (resource.equals("base-carrier-products")) {
        if (action.equals("delete")) carrierProducts.delete(actor, id);
        else carrierProducts.save(actor, id, Map.of("status", action.equals("enable") ? 1 : 0));
      } else {
        boolean customer = resource.equals("agent-products");
        if (action.equals("delete")) products.delete(actor, customer, id);
        else
          products.save(
              actor, customer, id, Map.of("status", action.equals("enable") ? "有效" : "失效"));
      }
    }
    return Map.of("count", ids.size(), "action", action);
  }

  public static ResponseEntity<String> csv(String name, List<Map<String, Object>> rows) {
    var out = new StringBuilder("\uFEFF");
    if (!rows.isEmpty()) {
      var keys = new ArrayList<>(rows.getFirst().keySet());
      out.append(String.join(",", keys)).append("\r\n");
      for (var row : rows)
        out.append(
                String.join(
                    ",", keys.stream().map(k -> ResourceController.csv(row.get(k))).toList()))
            .append("\r\n");
    }
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + ".csv\"")
        .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
        .body(out.toString());
  }

  @SuppressWarnings("unchecked")
  public static List<Map<String, Object>> collect(IntFunction<Map<String, Object>> load) {
    var first = load.apply(1);
    long total = ((Number) first.get("total")).longValue();
    var rows = new ArrayList<>((List<Map<String, Object>>) first.get("items"));
    for (int p = 2; (p - 1) * 100L < total; p++)
      rows.addAll((List<Map<String, Object>>) load.apply(p).get("items"));
    return rows;
  }
}

@RestController
@RequestMapping("/api/v1/admin")
class ListOperationsController {
  private final ListOperations service;
  private final AgentService agents;
  private final ProductCatalog products;

  ListOperationsController(ListOperations service, AgentService agents, ProductCatalog products) {
    this.service = service;
    this.agents = agents;
    this.products = products;
  }

  @PostMapping("/{resource:agents|base-products|agent-products|base-carrier-products}/batch")
  Object batch(@PathVariable String resource, @RequestBody Map<String, Object> body) {
    return Api.ok(service.batch(Actor.current(), resource, body));
  }

  @GetMapping("/agents/export")
  ResponseEntity<String> agents(
      @RequestParam Map<String, String> filters,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) Integer status,
      @RequestParam(required = false) Integer agent_level) {
    var actor = Actor.current();
    actor.require("agents", "export");
    return ListOperations.csv(
        "agents",
        ListOperations.collect(
            p -> agents.list(actor, p, 100, keyword, status, agent_level, filters)));
  }

  @GetMapping("/agents/export-data")
  Object agentsData(@RequestParam Map<String, String> filters,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) Integer status,
      @RequestParam(required = false) Integer agent_level) {
    var actor = Actor.current();
    actor.require("agents", "export");
    return Api.ok(ListOperations.collect(p -> agents.list(actor, p, 100, keyword, status, agent_level, filters)));
  }

  @GetMapping("/agent-products/export-data")
  Object productsData(@RequestParam Map<String, String> filters,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) Long agent_id) {
    var actor = Actor.current();
    actor.require("agent-products", "export");
    return Api.ok(ListOperations.collect(p -> products.listAgents(actor, p, 100, agent_id, keyword, filters)));
  }

  @GetMapping("/agent-products/export")
  ResponseEntity<String> products(
      @RequestParam Map<String, String> filters,
      @RequestParam(required = false) String keyword,
      @RequestParam(required = false) Long agent_id) {
    var actor = Actor.current();
    actor.require("agent-products", "export");
    return ListOperations.csv(
        "agent-products",
        ListOperations.collect(
            p -> products.listAgents(actor, p, 100, agent_id, keyword, filters)));
  }
}
