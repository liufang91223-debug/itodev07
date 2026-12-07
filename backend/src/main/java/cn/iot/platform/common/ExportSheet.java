package cn.iot.platform.common;

import java.util.function.Consumer;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

/** Repeats the list header when the result needs more than one Excel sheet. */
public final class ExportSheet {
  private final Workbook workbook;
  private final String title;
  private final Consumer<Sheet> initialize;
  private Sheet sheet;
  private int sheetNumber;
  private int rowIndex;

  public ExportSheet(Workbook workbook, String title, Consumer<Sheet> initialize) {
    this.workbook = workbook;
    this.title = title;
    this.initialize = initialize;
    nextSheet();
  }

  private void nextSheet() {
    sheetNumber++;
    sheet = workbook.createSheet(sheetNumber == 1 ? title : title + " " + sheetNumber);
    initialize.accept(sheet);
    rowIndex = 1;
  }

  public Row addRow() {
    if (rowIndex == SpreadsheetVersion.EXCEL2007.getMaxRows()) nextSheet();
    return sheet.createRow(rowIndex++);
  }
}
