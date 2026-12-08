package cn.iot.platform.orders;

import cn.iot.platform.common.IccidWorkbook;
import java.io.*;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.web.multipart.MultipartFile;

/** Read identifiers as text; never evaluate formulas or infer identifiers from other columns. */
final class OrderIccidImport {
  static final int MAX_ROWS = 10000;
  static final int BATCH_LIMIT = 1000;

  record Entry(int row, String iccid, String error) {}

  record Input(List<Entry> rows, String digest) {}

  record Checked(SortedSet<Long> ids, Map<String, Object> report) {}

  static Input parse(MultipartFile file) {
    var input = IccidWorkbook.parse(file, MAX_ROWS);
    return new Input(input.rows().stream().map(e -> new Entry(e.row(), e.iccid(), e.error())).toList(), input.digest());
  }

  static Checked check(
      Input input,
      List<Map<String, Object>> stock,
      Map<String, Object> config,
      String spec,
      long remaining) {
    var byIccid = new HashMap<String, List<Map<String, Object>>>();
    for (var card : stock)
      byIccid
          .computeIfAbsent(
              card.get("iccid").toString().toUpperCase(Locale.ROOT), k -> new ArrayList<>())
          .add(card);
    var seen = new HashSet<String>();
    var ids = new TreeSet<Long>();
    var failures = new ArrayList<Entry>();
    var matched = new ArrayList<Map<String, Object>>();
    for (Entry entry : input.rows()) {
      String error = entry.error(), key = entry.iccid().toUpperCase(Locale.ROOT);
      var matches = byIccid.getOrDefault(key, List.of());
      if (error.isEmpty() && !seen.add(key)) error = "文件内ICCID重复";
      if (error.isEmpty()) {
        if (matches.isEmpty()) error = "卡号不存在或未入库";
        else if (matches.size() != 1) error = "ICCID对应多条库存记录，请先核对库存";
        else error = mismatch(matches.getFirst(), config, spec);
      }
      if (error.isEmpty() && ids.size() >= remaining) error = "超出本项目剩余可交付数量";
      if (error.isEmpty() && ids.size() >= BATCH_LIMIT) error = "单批最多交付1000张，请将剩余卡号分批导入";
      if (!error.isEmpty()) failures.add(new Entry(entry.row(), entry.iccid(), error));
      else {
        var card = matches.getFirst();
        ids.add(((Number) card.get("id")).longValue());
        if (matched.size() < 20)
          matched.add(Map.of("row", entry.row(), "iccid", card.get("iccid"), "id", card.get("id")));
      }
    }
    var report = new LinkedHashMap<String, Object>();
    report.put("total", input.rows().size());
    report.put("matched_count", ids.size());
    report.put("failed_count", failures.size());
    report.put("matched", matched);
    report.put(
        "errors",
        failures.stream()
            .limit(20)
            .map(e -> Map.of("row", e.row(), "iccid", e.iccid(), "reason", e.error()))
            .toList());
    if (!failures.isEmpty())
      report.put(
          "error_file",
          Map.of(
              "name",
              "order-iccid-errors.xlsx",
              "base64",
              Base64.getEncoder().encodeToString(errors(failures))));
    return new Checked(ids, report);
  }

  private static String mismatch(
      Map<String, Object> card, Map<String, Object> config, String spec) {
    if (card.get("deleted_at") != null) return "卡片已删除";
    if (card.get("id") == null) return "卡号存在但尚未入库";
    if (!"在库".equals(card.get("inventory_status"))) return "库存卡不在库或已分配";
    if (card.get("agent_id") != null
        || card.get("current_holder_agent_id") != null
        || ((Number) card.get("assigned")).intValue() != 0) return "卡片已归属客户，不能重复划拨";
    if (!"inventory".equals(card.get("card_status"))) return "卡片状态不允许出库";
    for (var field :
        Map.of("supplier_id", "供应商", "carrier_account_id", "运营商账户", "carrier_product_id", "运营商套餐")
            .entrySet())
      if (!Objects.toString(card.get(field.getKey()), "")
          .equals(Objects.toString(config.get(field.getKey()), "")))
        return field.getValue() + "与审批配置不匹配";
    if (!spec.equals(card.get("card_material") + " " + card.get("card_size")))
      return "卡片材质或尺寸与订单商品不匹配";
    return "";
  }

  private static byte[] errors(List<Entry> failures) {
    try (var book = new XSSFWorkbook();
        var out = new ByteArrayOutputStream()) {
      var sheet = book.createSheet("导入失败行");
      String[] headers = {"原始行号", "ICCID", "失败原因"};
      var header = sheet.createRow(0);
      var style = book.createCellStyle();
      var font = book.createFont();
      font.setBold(true);
      style.setFont(font);
      for (int i = 0; i < headers.length; i++) {
        var c = header.createCell(i);
        c.setCellValue(headers[i]);
        c.setCellStyle(style);
      }
      int index = 1;
      for (Entry entry : failures) {
        var row = sheet.createRow(index++);
        row.createCell(0).setCellValue(entry.row());
        row.createCell(1, CellType.STRING).setCellValue(entry.iccid());
        row.createCell(2, CellType.STRING).setCellValue(entry.error());
      }
      sheet.setColumnWidth(0, 14 * 256);
      sheet.setColumnWidth(1, 27 * 256);
      sheet.setColumnWidth(2, 70 * 256);
      sheet.createFreezePane(0, 1);
      book.write(out);
      return out.toByteArray();
    } catch (IOException e) {
      throw new IllegalStateException("无法生成导入错误文件", e);
    }
  }
}
