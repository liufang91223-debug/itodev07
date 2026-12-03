package cn.iot.platform.carrier;

import cn.iot.platform.identity.Actor;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/carrier-accounts/{account}/sim-cards")
public class CarrierAccountCardController {
  private final CarrierAccountCards service;
  public CarrierAccountCardController(CarrierAccountCards service) { this.service=service; }
  @GetMapping
  Object list(@PathVariable long account,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@RequestParam Map<String,String> filters) {
    return service.list(Actor.current(),account,page,size,filters);
  }
  @GetMapping("/export")
  ResponseEntity<byte[]> export(@PathVariable long account,@RequestParam Map<String,String> filters) {
    return ResponseEntity.ok().header("Content-Disposition","attachment; filename=sim_cards_"+account+".csv").header("Content-Type","text/csv; charset=UTF-8").body(service.export(Actor.current(),account,filters));
  }
}
