package cn.iot.platform.openapi;

import cn.iot.platform.common.Db;
import cn.iot.platform.inventory.OpenQueries;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/open/v1/feishu/events")
public class FeishuQueryController {
  private final Db db;
  private final OpenQueries queries;
  private final ObjectMapper json;
  private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final ExecutorService workers=new ThreadPoolExecutor(2,4,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(100));
  private static final String BASE="https://open.feishu.cn/open-apis";
  private static final Pattern ICCID=Pattern.compile("(?i)(?<![a-z0-9])89[a-z0-9]{16,20}(?![a-z0-9])");
  public FeishuQueryController(Db db,OpenQueries queries,ObjectMapper json){this.db=db;this.queries=queries;this.json=json;}
  @PreDestroy public void shutdown(){workers.shutdown();}
  private Map<String,Object> config(long id){
    var rows=db.rows("SELECT f.*,i.api_enabled,i.api_id,i.batch_limit,a.path,a.status agent_status FROM agent_feishu_configs f JOIN agent_api_info i ON i.agent_id=f.agent_id JOIN agents a ON a.id=f.agent_id WHERE f.agent_id=:id AND f.enabled=1 AND a.deleted_at IS NULL",Map.of("id",id));
    return rows.size()==1?rows.getFirst():Map.of();
  }
  private static String str(Map<String,Object> config,String key){return Objects.toString(config.get(key),"");}
  private static boolean same(String a,String b){return !a.isBlank()&&MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8),b.getBytes(StandardCharsets.UTF_8));}
  @PostMapping("/{id}")
  public ResponseEntity<?> event(@PathVariable long id,@RequestBody JsonNode body){
    var config=config(id);
    var header=body.path("header");
    boolean challenge="url_verification".equals(body.path("type").asText());
    if(!same(str(config,"verification_token"),challenge?body.path("token").asText():header.path("token").asText()))return ResponseEntity.status(403).build();
    if(challenge)return ResponseEntity.ok(Map.of("challenge",body.path("challenge").asText()));
    if(!same(str(config,"app_id"),header.path("app_id").asText()))return ResponseEntity.status(403).build();
    if(!"im.message.receive_v1".equals(header.path("event_type").asText()))return ResponseEntity.ok(Map.of());
    var event=body.path("event");var message=event.path("message");
    if(!"group".equals(message.path("chat_type").asText())||!"text".equals(message.path("message_type").asText())||!"user".equals(event.path("sender").path("sender_type").asText())||!same(str(config,"chat_id"),message.path("chat_id").asText()))return ResponseEntity.ok(Map.of());
    boolean mentioned=false;
    for(var mention:message.path("mentions"))if(same(str(config,"bot_open_id"),mention.path("id").path("open_id").asText()))mentioned=true;
    if(!mentioned)return ResponseEntity.ok(Map.of());
    String mid=message.path("message_id").asText();
    if(!mid.matches("[A-Za-z0-9_-]{1,100}"))return ResponseEntity.badRequest().build();
    var args=Map.of("api","feishu:"+id,"nonce",mid);
    db.update("DELETE FROM open_api_nonces WHERE expires_at<NOW()",Map.of());
    if(db.update("INSERT IGNORE INTO open_api_nonces(api_id,nonce,expires_at) VALUES(:api,:nonce,DATE_ADD(NOW(),INTERVAL 1 DAY))",args)!=1)return ResponseEntity.ok(Map.of());
    try{workers.execute(()->reply(id,mid,message.path("content").asText(),str(config,"chat_id"),str(config,"app_id")));}
    catch(RejectedExecutionException e){db.update("DELETE FROM open_api_nonces WHERE api_id=:api AND nonce=:nonce",args);return ResponseEntity.status(503).build();}
    return ResponseEntity.ok(Map.of());
  }
  private boolean granted(long id,String code){return db.count("SELECT COUNT(*) FROM api_interfaces i LEFT JOIN agent_api_interfaces a ON a.api_interface_id=i.id AND a.agent_id=:id WHERE i.code=:code AND COALESCE(a.is_enabled,i.default_enabled)=1",Map.of("id",id,"code",code))==1;}
  private void reply(long id,String mid,String content,String chat,String app){
    try{
      var config=config(id);
      if(!same(chat,str(config,"chat_id"))||!same(app,str(config,"app_id"))||OpenQueryController.number(config.get("api_enabled"),0)!=1||OpenQueryController.number(config.get("agent_status"),0)!=1)return;
      String input=json.readTree(content).path("text").asText();var matcher=ICCID.matcher(input);
      String answer="请 @机器人 并输入需要查询的 ICCID。";
      if(matcher.find()){
        String iccid=matcher.group().toUpperCase(Locale.ROOT);
        if(!granted(id,"simcard.info")||!granted(id,"simcard.flow"))answer="当前客户未授权卡片详情及流量查询。";
        else try{
          var card=(Map<?,?>)queries.execute("simcard.info",config,Map.of("iccid",iccid));
          answer="ICCID："+iccid+"\n卡片状态："+card.get("status_text")+"\n已用流量："+card.get("cycle_used")+" MB\n剩余流量："+card.get("cycle_remaining")+" MB";
        }catch(OpenQueryController.Failure e){answer="未找到可查询的卡片。";}
      }
      var token=post("/auth/v3/tenant_access_token/internal",Map.of("app_id",str(config,"app_id"),"app_secret",str(config,"app_secret")),null).path("tenant_access_token").asText();
      if(token.isBlank())throw new IllegalStateException("Missing Feishu token");
      post("/im/v1/messages/"+mid+"/reply",Map.of("msg_type","text","content",json.writeValueAsString(Map.of("text",answer))),token);
    }catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Feishu query reply failed for customer {}: {}",id,e.getClass().getSimpleName());}
  }
  private JsonNode post(String path,Object data,String token)throws Exception{
    var builder=HttpRequest.newBuilder(URI.create(BASE+path)).timeout(Duration.ofSeconds(10)).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(data)));
    if(token!=null)builder.header("Authorization","Bearer "+token);
    var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofString());var result=json.readTree(response.body());
    if(response.statusCode()/100!=2||result.path("code").asInt(-1)!=0)throw new IllegalStateException("Feishu API failed");
    return result;
  }
}
