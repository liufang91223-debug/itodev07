package cn.iot.platform.inventory;
import cn.iot.platform.common.Api;
import cn.iot.platform.identity.Actor;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/client/cards")
public class ClientCardOperationsController {
  private final ClientCardOperations service;
  public ClientCardOperationsController(ClientCardOperations service) { this.service=service; }
  @PutMapping("/{id:[0-9]+}/remark")
  Object remark(@PathVariable long id,@RequestBody Map<String,Object> body) { service.remark(Actor.current(),id,body);return Api.ok(Map.of("id",id)); }
  @PostMapping("/import-remarks")
  Object remarks(@RequestParam MultipartFile file,@RequestParam(defaultValue="false") boolean commit) { return Api.ok(service.apply(Actor.current(),service.read(file,true),true,commit)); }
  @PostMapping("/preview-numbers")
  Object numbers(@RequestParam MultipartFile file) { return Api.ok(service.apply(Actor.current(),service.read(file,false),false,false)); }
}
