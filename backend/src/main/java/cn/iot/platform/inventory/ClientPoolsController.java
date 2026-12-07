package cn.iot.platform.inventory;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/client/agent-pools")
public class ClientPoolsController {
  private final Db db;
  private final PoolUsageSnapshots snapshots;
  public ClientPoolsController(Db db, PoolUsageSnapshots snapshots) { this.db = db; this.snapshots = snapshots; }

  Object list(int page, int size, String keyword) { return list(page, size, keyword, null); }

  @GetMapping
  Object list(@RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size,
              @RequestParam(required=false) String keyword, @RequestParam(required=false) String pool_name) {
    if (pool_name != null && !pool_name.isBlank()) keyword = pool_name;
    var actor = Actor.current(); actor.requireClient();
    var args = new HashMap<String,Object>(); args.put("viewer",actor.id());
    String from = "FROM agent_traffic_pools p LEFT JOIN base_products b ON b.id=p.base_product_id"
        + " LEFT JOIN pool_usage_snapshots s ON s.pool_id=p.id AND s.month=DATE_FORMAT(NOW(),'%Y-%m') WHERE p.agent_id=:viewer";
    if(keyword!=null&&!keyword.isBlank()) {
      String term=keyword.trim(); if(term.length()>100)throw Api.bad("流量池名称最多100字");
      args.put("keyword","%"+term.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%");
      from += " AND p.pool_name LIKE :keyword";
    }
    if (page < 1 || size < 1 || size > 100) throw Api.bad("页码至少为1，每页1至100条");
    var pageArgs=new HashMap<String,Object>(args); pageArgs.put("limit",size); pageArgs.put("offset",(long)(page-1)*size);
    var ids=db.rows("SELECT p.id "+from+" ORDER BY p.id DESC LIMIT :limit OFFSET :offset",pageArgs)
        .stream().map(r -> ((Number)r.get("id")).longValue()).toList();
    snapshots.refreshStale(ids);
    return db.paginate(from,"p.id,p.pool_name,p.package_code,p.package_capacity,p.capacity_unit,p.status,p.created_at,b.name product_name,"
        + "s.total_cards,s.activated_cards,s.total_capacity_mb,s.actual_capacity_mb,s.topup_capacity_mb,s.used_capacity_mb,s.remaining_capacity_mb,s.computed_at", "p.id DESC",args,page,size);
  }

  Object cards(long id, int page, int size, String keyword) { return cards(id, page, size, keyword, Map.of()); }

  @GetMapping("/{id}/cards")
  Object cards(@PathVariable long id, @RequestParam(defaultValue="1") int page,
               @RequestParam(defaultValue="20") int size, @RequestParam(required=false) String keyword, @RequestParam Map<String,String> filters) {
    var actor=Actor.current(); actor.requireClient();
    db.one("SELECT id FROM agent_traffic_pools WHERE id=:id AND agent_id=:viewer",Map.of("id",id,"viewer",actor.id()));
    var args=new HashMap<String,Object>(); args.put("pool",id);
    args.put("topupMonth", java.time.YearMonth.now(java.time.ZoneId.of("Asia/Shanghai")).toString());
    String from="FROM cards c LEFT JOIN agent_sim_cards sc ON sc.iccid=c.iccid LEFT JOIN base_products p"
        + " ON p.id=COALESCE(c.base_product_id,sc.base_product_id)" + CardUsageSql.PURCHASE_JOIN
        + " WHERE "+CardScope.visible(actor,args)+" AND c.agent_pool_id=:pool";
    if(keyword!=null&&!keyword.isBlank()) {
      String term=keyword.trim();
      if(term.length()<3||term.length()>100||!term.matches("[0-9A-Za-z]+"))throw Api.bad("卡号搜索请输入3至100位字母或数字");
      args.put("keyword",term+"%"); from+=" AND (c.iccid LIKE :keyword OR c.msisdn LIKE :keyword OR c.imsi LIKE :keyword)";
    }
    var independent = new ListFilters(filters, args).like("iccid", "c.iccid").like("msisdn", "c.msisdn").like("imsi", "c.imsi");
    return db.paginate(from + independent,"c.id,c.iccid,c.msisdn,c.imsi,c.status,c.customer_flow_used,"
        + "COALESCE(c.customer_flow_used,c.flow_used,0) customer_used_mb,(" + CardUsageSql.total("p")
        + " - COALESCE(c.customer_flow_used,c.flow_used,0)) cycle_remaining,c.customer_activate_time,c.expire_time","c.id DESC",args,page,size);
  }
}
