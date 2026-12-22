package cn.iot.platform.openapi;

import cn.iot.platform.common.Db;
import cn.iot.platform.inventory.OpenQueries;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/open/v1")
public class OpenQueryController {
  private final Db db;
  private final ObjectMapper json;
  private final OpenQueries queries;
  private final Map<String,Deque<Long>> rates = new ConcurrentHashMap<>();
  private final String trustedProxyHost;
  public OpenQueryController(Db db,ObjectMapper json,OpenQueries queries,@org.springframework.beans.factory.annotation.Value("${OPEN_API_TRUSTED_PROXY_HOST:}") String trustedProxyHost) {
    this.db=db; this.json=json; this.queries=queries; this.trustedProxyHost=trustedProxyHost;
  }
  public static class Failure extends RuntimeException {
    final int code;
    Failure(int code,String msg){super(msg);this.code=code;}
  }
  public static Failure fail(int code,String message){return new Failure(code,message);}
  public static int number(Object value,int fallback) {
    try { return Integer.parseInt(String.valueOf(value)); } catch(Exception e){return fallback;}
  }
  static boolean validIp(String value) {
    try { String[] parts=value.split("/",-1); byte[] addr=address(parts[0]); return parts.length==1 || parts.length==2 && Integer.parseInt(parts[1])>=0 && Integer.parseInt(parts[1])<=addr.length*8; }
    catch(Exception e){return false;}
  }
  private static byte[] address(String value) throws Exception {
    if(!value.matches("[0-9a-fA-F:.]+") || (!value.contains(".")&&!value.contains(":"))) throw new IllegalArgumentException();
    return InetAddress.getByName(value).getAddress();
  }
  private static boolean matchesIp(String rule,String ip) {
    try {
      String[] parts=rule.split("/"); byte[] a=address(parts[0]), b=address(ip);
      if(a.length!=b.length)return false;
      int bits=parts.length==1?a.length*8:Integer.parseInt(parts[1]);
      if(bits<0||bits>a.length*8)return false;
      for(int i=0;i<bits;i++) if(((a[i/8]^b[i/8]) & (128>>(i%8)))!=0)return false;
      return true;
    } catch(Exception e){return false;}
  }
  private void rate(String api,String rule) {
    var matcher=java.util.regex.Pattern.compile("(\\d+)次/(秒|分钟|小时)").matcher(rule);
    if(!matcher.matches())return;
    long window=switch(matcher.group(2)){case "分钟"->60000L;case "小时"->3600000L;default->1000L;};
    int limit=number(matcher.group(1),20);
    var queue=rates.computeIfAbsent(api,k->new ArrayDeque<>());
    synchronized(queue){
      long now=System.currentTimeMillis();
      while(!queue.isEmpty()&&queue.peekFirst()<=now-window)queue.removeFirst();
      if(queue.size()>=limit)throw fail(42901,"请求过于频繁");
      queue.addLast(now);
    }
  }
  private boolean trustedProxy(String ip) {
    if(trustedProxyHost.isBlank())return false;
    try { return Arrays.stream(InetAddress.getAllByName(trustedProxyHost)).anyMatch(addr->addr.getHostAddress().equals(ip)); } catch(Exception e){return false;}
  }
  private static String header(HttpServletRequest req,String name) { return Objects.toString(req.getHeader(name), "").trim(); }
  @PostMapping({"/account/info","/simcard/info","/simcard/info/batch","/simcard/list","/simcard/flow","/simcard/flow/batch","/pool/list","/pool/usage","/pool/members","/package/list"})
  public Map<String,Object> query(HttpServletRequest req,@RequestBody(required=false) byte[] raw) {
    long started=System.nanoTime();
    String requestId=UUID.randomUUID().toString(), api=header(req,"X-Api-Id");
    String code=req.getRequestURI().substring("/api/open/v1/".length()).replace('/','.');
    String ip=req.getRemoteAddr();
    // The deployment reverse proxy overwrites X-Real-IP. Direct callers cannot override their address.
    if(trustedProxy(ip)) {
      String forwarded=req.getHeader("X-Real-IP");
      if(forwarded!=null&&validIp(forwarded)&&!forwarded.contains("/"))ip=forwarded;
    }
    Map<String,Object> conf=null;
    int result=0; String message="success"; Object data=null;
    try {
      if(api.isEmpty()||api.length()>100)throw fail(40101,"鉴权失败");
      var configs=db.rows("SELECT i.*,a.path,a.status agent_status FROM agent_api_info i JOIN agents a ON a.id=i.agent_id WHERE i.api_id=:api AND a.deleted_at IS NULL",Map.of("api",api));
      if(configs.size()!=1)throw fail(40101,"鉴权失败");
      conf=configs.getFirst();
      if(number(conf.get("api_enabled"),0)!=1 || number(conf.get("agent_status"),0)!=1)throw fail(40101,"API未启用");
      String timestamp=header(req,"X-Timestamp"),nonce=header(req,"X-Nonce"),sign=header(req,"X-Sign").toLowerCase(Locale.ROOT);
      if(timestamp.isEmpty()||nonce.isBlank()||nonce.length()>128||sign.isEmpty())throw fail(40101,"缺少鉴权参数");
      long seconds;
      try { seconds=Long.parseLong(timestamp); } catch(NumberFormatException e){throw fail(40001,"时间戳无效");}
      long now=System.currentTimeMillis()/1000;
      if(seconds<now-300||seconds>now+300)throw fail(40103,"请求已过期");
      if(raw==null)raw=new byte[0];
      String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
      var mac=Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(String.valueOf(conf.get("api_secret")).getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
      String expected=HexFormat.of().formatHex(mac.doFinal(String.join("\n",api,timestamp,nonce,hash).getBytes(StandardCharsets.UTF_8)));
      if(!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),sign.getBytes(StandardCharsets.US_ASCII)))throw fail(40102,"签名错误");
      if(number(conf.get("whitelist_exempt"),0)!=1){
        boolean allowed=false;
        for(int i=1;i<=10;i++)for(String rule:Objects.toString(conf.get("ip_whitelist_"+i),"").split("[,\\s]+"))allowed|=matchesIp(rule,ip);
        if(!allowed)throw fail(40105,"IP未授权");
      }
      db.update("DELETE FROM open_api_nonces WHERE expires_at<NOW()",Map.of());
      if(db.update("INSERT IGNORE INTO open_api_nonces(api_id,nonce,expires_at) VALUES(:api,:nonce,DATE_ADD(NOW(),INTERVAL 10 MINUTE))",Map.of("api",api,"nonce",nonce))!=1)throw fail(40104,"重复请求");
      var permissions=db.rows("SELECT i.default_enabled,a.is_enabled FROM api_interfaces i LEFT JOIN agent_api_interfaces a ON a.api_interface_id=i.id AND a.agent_id=:id WHERE i.code=:code",Map.of("id",conf.get("agent_id"),"code",code));
      if(permissions.size()!=1||number(Objects.requireNonNullElse(permissions.getFirst().get("is_enabled"),permissions.getFirst().get("default_enabled")),0)!=1)throw fail(40301,"接口未授权");
      rate(api,Objects.toString(conf.get("query_rate_limit"),"20次/秒"));
      if(raw.length>2_000_000)throw fail(40001,"请求体过大");
      Map<String,Object> body;
      try { body=raw.length==0?Map.of():json.readValue(raw,new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){}); if(body==null)throw new IllegalArgumentException(); }
      catch(Exception e){throw fail(40001,"请求参数无效");}
      data=queries.execute(code,conf,body);
    } catch(Failure e){result=e.code;message=e.getMessage();}
      catch(Exception e){result=50000;message="系统异常";org.slf4j.LoggerFactory.getLogger(getClass()).error("Open API request {} failed",requestId,e);}
    if(conf!=null){
      try { db.insert("open_api_call_logs",Map.of("agent_id",conf.get("agent_id"),"api_id",api,"interface_code",code,"request_id",requestId,"request_ip",ip,"result_code",result,"result_message",message,"success",result==0?1:0,"duration_ms",(System.nanoTime()-started)/1000000)); }catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Open API audit failed {}",requestId);}
    }
    var response=new LinkedHashMap<String,Object>();
    response.put("code",result);response.put("message",message);response.put("request_id",requestId);response.put("data",data);
    return response;
  }
}
