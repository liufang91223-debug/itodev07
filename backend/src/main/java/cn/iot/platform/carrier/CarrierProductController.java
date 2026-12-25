package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import cn.iot.platform.identity.Actor;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class CarrierProductController {
  private final CarrierProducts service;
  public CarrierProductController(CarrierProducts service) { this.service=service; }
  @GetMapping("/base-carrier-products")
  Object list(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@RequestParam Map<String,String> filters) { return service.list(Actor.current(),page,size,filters); }
  @GetMapping("/base-carrier-products/{id}")
  Object detail(@PathVariable long id) { return Api.ok(service.detail(Actor.current(),id)); }
  @PostMapping("/base-carrier-products/export")
  org.springframework.http.ResponseEntity<byte[]> export(@RequestBody Map<String,Object> body) {
    return org.springframework.http.ResponseEntity.ok().header("Content-Disposition","attachment; filename=carrier-products.xlsx").header("Content-Type","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet").body(service.export(Actor.current(),body));
  }
  @PostMapping("/base-carrier-products") @ResponseStatus(HttpStatus.CREATED)
  Object create(@RequestBody Map<String,Object> body) { return Api.ok(Map.of("id",service.save(Actor.current(),null,body))); }
  @PutMapping({"/base-carrier-products/{id}","/base-carrier-products/{id}/status"})
  Object update(@PathVariable long id,@RequestBody Map<String,Object> body) { return Api.ok(Map.of("id",service.save(Actor.current(),id,body))); }
  @DeleteMapping("/base-carrier-products/{id}")
  Object delete(@PathVariable long id) { service.delete(Actor.current(),id); return Api.ok(Map.of("id",id)); }
  @GetMapping("/carrier-accounts/{account}/products")
  Object products(@PathVariable long account,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@RequestParam(required=false) String keyword) { return service.bindings(Actor.current(),account,page,size,keyword); }
  @PostMapping("/carrier-accounts/{account}/products") @ResponseStatus(HttpStatus.CREATED)
  Object createAccountProduct(@PathVariable long account,@RequestBody Map<String,Object> body) { return service.createAccountProduct(Actor.current(),account,body); }
  @GetMapping("/carrier-accounts/{account}/products/available-for-import")
  Object available(@PathVariable long account,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@RequestParam(required=false) String keyword) { return service.available(Actor.current(),account,page,size,keyword); }
  @PostMapping("/carrier-accounts/{account}/products/batch-import") @ResponseStatus(HttpStatus.CREATED)
  Object bind(@PathVariable long account,@RequestBody Map<String,Object> body) { return service.bind(Actor.current(),account,body); }
  @PostMapping("/carrier-accounts/{account}/products/batch-delete")
  Object batchDelete(@PathVariable long account,@RequestBody Map<String,Object> body) { throw cn.iot.platform.common.Api.bad("不允许批量删除"); }
  @PostMapping("/carrier-accounts/{account}/products/batch-toggle-status")
  Object batchStatus(@PathVariable long account,@RequestBody Map<String,Object> body) { return service.batchBindings(Actor.current(),account,body,false); }
  @GetMapping("/carrier-accounts/{account}/products/{id}")
  Object binding(@PathVariable long account,@PathVariable long id) { return Api.ok(service.binding(Actor.current(),account,id)); }
  @PutMapping("/carrier-accounts/{account}/products/{id}")
  Object saveBinding(@PathVariable long account,@PathVariable long id,@RequestBody Map<String,Object> body) { service.saveBinding(Actor.current(),account,id,body); return Api.ok(Map.of("id",id)); }
  @DeleteMapping("/carrier-accounts/{account}/products/{id}")
  Object unbind(@PathVariable long account,@PathVariable long id) { service.unbind(Actor.current(),account,id); return Api.ok(Map.of("id",id)); }
  @GetMapping("/carrier-accounts/{account}/logs")
  Object logs(@PathVariable long account,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) { return service.logs(Actor.current(),account,page,size); }
}
