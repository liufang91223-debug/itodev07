package cn.iot.platform.common;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.springframework.web.multipart.MultipartFile;

/** Reads the ICCID column as text without evaluating spreadsheet formulas. */
public final class IccidWorkbook {
  private IccidWorkbook() {}

  public record Entry(int row, String iccid, String error) {}

  public record Input(List<Entry> rows, String digest) {}

  public static Input parse(MultipartFile file, int maxRows) {
    return parse(file, maxRows, "[0-9A-Za-z]{18,20}", "ICCID格式错误，应为18至20位数字或字母", false);
  }

  public static Input parse(MultipartFile file, int maxRows, String format, String formatError, boolean skipEmptyIccid) {
    if (file == null
        || file.isEmpty()
        || file.getSize() > 2_000_000
        || !Objects.toString(file.getOriginalFilename(), "")
            .toLowerCase(Locale.ROOT)
            .matches(".*\\.(xlsx|xls)")) throw Api.bad("请选择2MB以内的 .xlsx 或 .xls 文件");
    try {
      byte[] content = file.getBytes();
      try (Workbook book = WorkbookFactory.create(new ByteArrayInputStream(content))) {
        if (book.getNumberOfSheets() == 0) throw Api.bad("Excel 没有工作表");
        var sheet = book.getSheetAt(0);
        var formatter = new DataFormatter(Locale.ROOT);
        Row header = null;
        for (Row row : sheet)
          if (hasContent(row)) {
            header = row;
            break;
          }
        if (header == null) throw Api.bad("Excel 没有数据，请在首行填写 ICCID 列名");
        int column = -1;
        for (Cell cell : header) {
          if (cell.getCellType() == CellType.STRING
              && cell.getStringCellValue().replace("\uFEFF", "").trim().equalsIgnoreCase("ICCID")) {
            if (column != -1) throw Api.bad("Excel 存在多个 ICCID 列，请保留一个");
            column = cell.getColumnIndex();
          }
        }
        if (column == -1) throw Api.bad("未找到 ICCID 列，只识别列名为 ICCID 的数据");
        var entries = new ArrayList<Entry>();
        for (Row row : sheet) {
          if (row.getRowNum() <= header.getRowNum() || (!skipEmptyIccid && !hasContent(row))) continue;
          Cell cell = row.getCell(column);
          String value = cell == null ? "" : formatter.formatCellValue(cell).trim();
          if (skipEmptyIccid && (cell == null || cell.getCellType() == CellType.BLANK
              || (cell.getCellType() == CellType.STRING && value.isEmpty()))) continue;
          if (entries.size() == maxRows) throw Api.bad("文件最多包含" + maxRows + "行数据，请拆分文件");
          String error = "";
          if (cell != null && cell.getCellType() == CellType.FORMULA)
            error = "ICCID不允许使用公式，请粘贴为原始文本值";
          else if (cell != null && cell.getCellType() == CellType.NUMERIC)
            error = "ICCID为数值，长卡号可能已丢失精度，请使用原始文本卡号";
          else if (value.isEmpty()) error = "ICCID为空";
          else if (!value.matches(format)) error = formatError;
          entries.add(new Entry(row.getRowNum() + 1, value, error));
        }
        if (entries.isEmpty()) throw Api.bad("ICCID列没有数据");
        return new Input(
            List.copyOf(entries),
            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)));
      }
    } catch (Api.Failure e) {
      throw e;
    } catch (Exception e) {
      throw Api.bad("无法读取Excel，请上传未加密的 .xlsx 或 .xls 文件");
    }
  }

  private static boolean hasContent(Row row) {
    for (Cell cell : row) {
      if (cell.getCellType() != CellType.BLANK
          && !(cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank()))
        return true;
    }
    return false;
  }

}
