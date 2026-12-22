package cn.iot.platform.openapi;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/agents/{id}/development")
public class OpenApiSettings {
  static final List<String> CODES = List.of("account.info","simcard.info","simcard.info.batch","simcard.list","simcard.flow","simcard.flow.batch","pool.list","pool.usage","pool.members","package.list");
  private final Db db;
  public OpenApiSettings(Db db) { this.db = db; }

  @GetMapping
  public Map<String,Object> get(@PathVariable long id) {
    Actor.current().require("agents","edit");
    db.one("SELECT id FROM agents WHERE id=:id AND deleted_at IS NULL",Map.of("id",id));
    var args = Map.of("id",id,"codes",CODES);
    var result = new LinkedHashMap<String,Object>();
    var settings = db.rows("SELECT agent_id,api_enabled,api_id,api_secret,whitelist_exempt,query_rate_limit,batch_limit,ip_whitelist_1,ip_whitelist_2,ip_whitelist_3,ip_whitelist_4,ip_whitelist_5,ip_whitelist_6,ip_whitelist_7,ip_whitelist_8,ip_whitelist_9,ip_whitelist_10 FROM agent_api_info WHERE agent_id=:id",args);
    if (settings.size()>1) throw Api.conflict("客户开发配置重复");
    result.put("settings",settings.isEmpty()?Map.of():settings.getFirst());
    result.put("interfaces",db.rows("SELECT i.code,i.name,COALESCE(a.is_enabled,i.default_enabled) enabled FROM api_interfaces i LEFT JOIN agent_api_interfaces a ON a.api_interface_id=i.id AND a.agent_id=:id WHERE i.code IN (:codes)",args));
    var bot = db.rows("SELECT * FROM agent_feishu_configs WHERE agent_id=:id",args);
    result.put("feishu",bot.isEmpty()?Map.of():bot.getFirst());
    return Api.ok(result);
  }

  @PutMapping
  @Transactional
  public Map<String,Object> save(@PathVariable long id,@RequestBody Map<String,Object> body) {
    Actor.current().require("agents","edit");
    db.one("SELECT id FROM agents WHERE id=:id AND deleted_at IS NULL FOR UPDATE",Map.of("id",id));
    var existing = db.rows("SELECT * FROM agent_api_info WHERE agent_id=:id",Map.of("id",id));
    if(existing.size()>1) throw Api.conflict("客户开发配置重复");
    var args = new HashMap<String,Object>();
    args.put("id",id);
    args.put("enabled",flag(body.get("api_enabled")));
    args.put("exempt",flag(body.get("whitelist_exempt")));
    String rate = Objects.toString(body.get("query_rate_limit"),"20次/秒");
    if(!rate.matches("[1-9][0-9]{0,5}次/(秒|分钟|小时)")) throw Api.bad("查询频率格式错误");
    args.put("rate",rate);
    int batch;
    try { batch=Integer.parseInt(Objects.toString(body.get("batch_limit"),"1000")); } catch(NumberFormatException e) { throw Api.bad("批量上限无效"); }
    if(batch<1||batch>5000) throw Api.bad("批量上限应为1至5000");
    args.put("batch",batch);
    if(existing.isEmpty()) db.insert("agent_api_info",Map.of("agent_id",id,"api_enabled",0,"api_id",UUID.randomUUID().toString().replace("-",""),"api_secret",UUID.randomUUID().toString().replace("-","")+UUID.randomUUID().toString().replace("-","")));
    StringBuilder sql = new StringBuilder("UPDATE agent_api_info SET api_enabled=:enabled,whitelist_exempt=:exempt,query_rate_limit=:rate,batch_limit=:batch,updated_at=NOW()");
    for(int i=1;i<=10;i++) {
      String key="ip_whitelist_"+i;
      String value=Objects.toString(body.get(key),"").trim();
      if(value.length()>50 || (!value.isEmpty()&&!OpenQueryController.validIp(value))) throw Api.bad("IP白名单格式无效");
      args.put(key,value);
      sql.append(",").append(key).append("=:").append(key);
    }
    db.update(sql+" WHERE agent_id=:id",args);
    if(body.get("interfaces") instanceof List<?> enabled) {
      for(var row:db.rows("SELECT id,code FROM api_interfaces WHERE code IN (:codes)",Map.of("codes",CODES))) {
        var binding=Map.of("id",id,"interface",row.get("id"),"enabled",enabled.contains(row.get("code"))?1:0);
        db.update("DELETE FROM agent_api_interfaces WHERE agent_id=:id AND api_interface_id=:interface",binding);
        db.update("INSERT INTO agent_api_interfaces(agent_id,api_interface_id,is_enabled) VALUES(:id,:interface,:enabled)",binding);
      }
    }
    if(body.get("feishu") instanceof Map<?,?> bot) {
      var binding=new HashMap<String,Object>();
      binding.put("id",id);
      binding.put("enabled",flag(bot.get("enabled")));
      for(String key:List.of("app_id","app_secret","verification_token","chat_id","bot_open_id")) binding.put(key,Objects.toString(bot.get(key),"").trim());
      if (flag(bot.get("enabled"))==1 && List.of("app_id","app_secret","verification_token","chat_id","bot_open_id").stream().anyMatch(key->Objects.toString(binding.get(key),"").isBlank())) throw Api.bad("启用飞书机器人前请填写全部配置");
      db.update("INSERT INTO agent_feishu_configs(agent_id,enabled,app_id,app_secret,verification_token,chat_id,bot_open_id) VALUES(:id,:enabled,:app_id,:app_secret,:verification_token,:chat_id,:bot_open_id) ON DUPLICATE KEY UPDATE enabled=VALUES(enabled),app_id=VALUES(app_id),app_secret=VALUES(app_secret),verification_token=VALUES(verification_token),chat_id=VALUES(chat_id),bot_open_id=VALUES(bot_open_id)",binding);
    }
    return get(id);
  }
  private static int flag(Object value) { return Boolean.TRUE.equals(value)||"1".equals(String.valueOf(value))?1:0; }
}
