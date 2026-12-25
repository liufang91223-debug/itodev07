package cn.iot.platform.carrier;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/carrier-accounts/{account}/queries")
public class CarrierQueryController {
  private final CarrierJobs jobs;private final CarrierGateway gateway;private final Db db;
  public CarrierQueryController(CarrierJobs jobs,CarrierGateway gateway,Db db){this.jobs=jobs;this.gateway=gateway;this.db=db;}
  @GetMapping("/catalog") Object catalog(@PathVariable long account){Actor.current().require("carrier-accounts","view");return Api.ok(gateway.catalog(account));}
  @PostMapping("/supplier-catalog/{kind}") Object supplierCatalog(@PathVariable long account,@PathVariable String kind,@RequestParam(defaultValue="0") int page){return gateway.supplierCatalog(Actor.current(),account,kind,page);}
  @PostMapping("/kql-preview") Object kqlPreview(@PathVariable long account,@RequestBody Map<String,Object> body){return gateway.kqlPreview(Actor.current(),account,body);}
  @PostMapping("/supplier-preview") Object supplierPreview(@PathVariable long account,@RequestBody Map<String,Object> body){return gateway.supplierPreview(Actor.current(),account,body);}
  @GetMapping("/modes") Object modes(@PathVariable long account){Actor.current().require("carrier-accounts","view");return Api.ok(gateway.modes(account));}
  @PostMapping("/jobs") Object create(@PathVariable long account,@RequestBody Map<String,Object> body){return Api.ok(Map.of("id",jobs.create(Actor.current(),account,body)));}
  @GetMapping("/jobs") Object list(@PathVariable long account){return Api.ok(jobs.list(Actor.current(),account));}
  @GetMapping("/jobs/{job}") Object detail(@PathVariable long account,@PathVariable long job,@RequestParam(defaultValue="1")int page){return Api.ok(jobs.detail(Actor.current(),account,job,page));}
  @PostMapping("/jobs/{job}/cancel") Object cancel(@PathVariable long account,@PathVariable long job){jobs.cancel(Actor.current(),account,job);return Api.ok(Map.of("requested",true));}
  @GetMapping("/snapshots") Object snapshots(@PathVariable long account,@RequestParam String iccid){Actor.current().require("carrier-accounts","view");return Api.ok(db.rows("SELECT endpoint_key,payload,received_at FROM carrier_remote_snapshots WHERE account_id=:account AND iccid=:iccid ORDER BY received_at DESC",Map.of("account",account,"iccid",iccid)));}
  @GetMapping("/schedules") Object schedules(@PathVariable long account){Actor.current().require("api-call-rules","view");return Api.ok(db.rows("SELECT rule_key,next_run_at,last_job_id,last_error FROM carrier_schedule_runs WHERE account_id=:account ORDER BY rule_key",Map.of("account",account)));}
}
