package cn.iot.platform.catalog;

import cn.iot.platform.common.*;
import cn.iot.platform.identity.Actor;
import java.util.*;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;

@Service
public class TaskRecords {
  // Collations differ in the legacy baseline and the carrier queue migration.
  private static String text(String sql) {
    return "(" + sql + ") COLLATE utf8mb4_0900_as_cs";
  }

  public static final String TABLE =
      "("
          + "SELECT CONCAT('async:',id) id,id record_id,'async' source,"
          + text("task_type")
          + " task_type,"
          + text("status")
          + " status,progress,total,completed_count,fail_count,"
          + text("result_message")
          + " result_message,started_at,finished_at,parent_task_id,"
          + text("step_name")
          + " step_name,created_at,updated_at,NULL"
          + " account_name,TIMESTAMPDIFF(MICROSECOND,started_at,finished_at)/1000 duration_ms FROM"
          + " async_tasks UNION ALL SELECT CONCAT('batch:',id),id,'batch',"
          + text("operation_type")
          + ","
          + text("status")
          + ",progress,total_count,success_count,fail_count,"
          + text("remarks")
          + ",NULL,NULL,NULL,NULL,created_at,updated_at,NULL,NULL FROM batch_operations UNION ALL "
          + "SELECT CONCAT('carrier:',j.id),j.id,'carrier',"
          + text("j.mode")
          + ","
          + text("j.state")
          + ",CASE WHEN j.total_count>0 THEN 100*(SELECT COUNT(*) FROM carrier_query_items i WHERE"
          + " i.job_id=j.id AND i.state IN"
          + " ('succeeded','partial','failed','cancelled'))/j.total_count ELSE 0"
          + " END,j.total_count,(SELECT COUNT(*) FROM carrier_query_items i WHERE i.job_id=j.id AND"
          + " i.state='succeeded'),(SELECT COUNT(*) FROM carrier_query_items i WHERE i.job_id=j.id"
          + " AND i.state IN"
          + " ('partial','failed')),NULL,NULL,NULL,NULL,NULL,j.created_at,j.updated_at,"
          + text("a.name")
          + ",NULL FROM carrier_query_jobs j LEFT JOIN carrier_accounts a ON a.id=j.account_id)";
  private final Db db;

  public TaskRecords(Db db) {
    this.db = db;
  }

  private void access(Actor actor, String source) {
    actor.require("async-tasks", "view");
    if (!Set.of("async", "batch", "carrier").contains(source)) throw Api.missing();
    if (source.equals("carrier")) actor.require("carrier-accounts", "view");
  }

  public List<Map<String, Object>> statusOptions(Actor actor) {
    actor.require("async-tasks", "view");
    return db.rows("SELECT code, label FROM task_status_dictionary ORDER BY sort_order, code", Map.of());
  }

  public Map<String, Object> detail(
      Actor actor, String source, long id, int page, int size, boolean failedOnly) {
    access(actor, source);
    var args = new HashMap<String, Object>();
    args.put("id", id);
    args.put("source", source);
    var task =
        db.one("SELECT r.* FROM " + TABLE + " r WHERE r.source=:source AND r.record_id=:id", args);
    String from, columns;
    if (source.equals("batch")) {
      from =
          "FROM batch_operation_details WHERE batch_operation_id=:id"
              + (failedOnly ? " AND status NOT IN ('成功','success','completed')" : "");
      columns = "id,iccid,status,fail_reason,retry_count,created_at";
    } else if (source.equals("carrier")) {
      from =
          "FROM carrier_query_items WHERE job_id=:id"
              + (failedOnly ? " AND state IN ('partial','failed')" : "");
      columns = "id,iccid,state status,errors_json fail_reason,attempts retry_count,updated_at";
    } else {
      from =
          "FROM async_tasks WHERE parent_task_id=:id"
              + (failedOnly ? " AND (fail_count>0 OR status='failed')" : "");
      columns =
          "id,step_no,step_name,status,progress,total,completed_count,fail_count,result_message,started_at,finished_at,created_at";
      task.put(
          "result_data",
          db.one("SELECT result_data FROM async_tasks WHERE id=:id", args).get("result_data"));
    }
    var out = new LinkedHashMap<>(db.paginate(from, columns, "id", args, page, size));
    out.put("task", task);
    return out;
  }

  @SuppressWarnings("unchecked")
  public String export(Actor actor, String source, long id, boolean failedOnly) {
    access(actor, source);
    actor.require("async-tasks", "export");
    var rows = new ArrayList<Map<String, Object>>();
    for (int page = 1; ; page++) {
      var data = detail(actor, source, id, page, 100, failedOnly);
      long total = ((Number) data.get("total")).longValue();
      var chunk = (List<Map<String, Object>>) data.get("items");
      rows.addAll(chunk);
      if (chunk.isEmpty() || rows.size() >= total) break;
    }
    if (rows.isEmpty()) throw Api.bad("没有符合条件的明细，请在任务详情查看已保存的处理结果");
    var keys = new ArrayList<>(rows.getFirst().keySet());
    var out = new StringBuilder("\uFEFF");
    var labels = Map.ofEntries(
        Map.entry("id", "编号"), Map.entry("iccid", "ICCID"), Map.entry("status", "状态"),
        Map.entry("fail_reason", "失败原因"), Map.entry("retry_count", "重跑/尝试次数"),
        Map.entry("created_at", "创建时间"), Map.entry("updated_at", "更新时间"),
        Map.entry("step_name", "步骤"), Map.entry("step_no", "步骤编号"),
        Map.entry("result_message", "处理说明"), Map.entry("progress", "进度"),
        Map.entry("total", "总数"), Map.entry("completed_count", "完成数"), Map.entry("fail_count", "失败数"),
        Map.entry("started_at", "开始时间"), Map.entry("finished_at", "完成时间"));
    out.append(String.join(",", keys.stream().map(k -> ResourceController.csv(labels.getOrDefault(k, k))).toList())).append("\r\n");
    for (var row : rows)
      out.append(
              String.join(",", keys.stream().map(k -> k.equals("iccid") && Objects.toString(row.get(k), "").matches("[0-9]+") ? "\"\t" + row.get(k) + "\"" : ResourceController.csv(row.get(k))).toList()))
          .append("\r\n");
    return out.toString();
  }
}

@RestController
@RequestMapping("/api/v1/admin/async-tasks")
class TaskRecordController {
  private final TaskRecords service;

  TaskRecordController(TaskRecords service) {
    this.service = service;
  }

  @GetMapping("/status-options")
  Object statusOptions() {
    return Map.of("data", service.statusOptions(Actor.current()));
  }

  @GetMapping("/{source:async|batch|carrier}/{id}/details")
  Object details(
      @PathVariable String source,
      @PathVariable long id,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(defaultValue = "false") boolean failed_only) {
    return service.detail(Actor.current(), source, id, page, size, failed_only);
  }

  @GetMapping("/{source:async|batch|carrier}/{id}/export")
  ResponseEntity<String> export(
      @PathVariable String source,
      @PathVariable long id,
      @RequestParam(defaultValue = "false") boolean failed_only) {
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=\"task-" + source + "-" + id + ".csv\"")
        .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
        .body(service.export(Actor.current(), source, id, failed_only));
  }
}
