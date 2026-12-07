import { request, type Row } from "./api/http";

export type ExportColumn = { key: string; label: string };

// Use the complete list schema, independently of personal column visibility.
export function listCsv<C extends ExportColumn>(rows: Row[], columns: readonly C[], format: (row: Row, column: C) => unknown) {
  function cell(value: unknown, key = "") {
    let text = value == null ? "" : String(value);
    // Excel otherwise rounds long card numbers, strips leading zeros, or evaluates formulas.
    if (/^(iccid|imsi|msisdn|.*_no|.*_code)$/.test(key) && /^[0-9]+$/.test(text)) text = "\t" + text;
    else if (/^\s*[=+@-]/.test(text) || /^[\t\r]/.test(text)) text = "'" + text;
    return `"${text.replaceAll('"', '""')}"`;
  }
  return "\uFEFF" + [
    columns.map(c => cell(c.label)).join(","),
    ...rows.map(row => columns.map(c => cell(format(row, c), c.key)).join(",")),
  ].join("\r\n") + "\r\n";
}

export function saveListCsv<C extends ExportColumn>(name: string, rows: Row[], columns: readonly C[], format: (row: Row, column: C) => unknown) {
  const url = URL.createObjectURL(new Blob([listCsv(rows, columns, format)], { type: "text/csv;charset=utf-8" }));
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = name;
  anchor.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

// Fetch through the same scoped list API when there is no dedicated export endpoint.
export async function fetchListRows(path: string, filters: URLSearchParams) {
  const query = new URLSearchParams(filters);
  const rows: Row[] = [];
  let expectedTotal: number | undefined;
  query.set("size", "100");
  for (let page = 1; ; page++) {
    query.set("page", String(page));
    const result = await request(`${path}?${query}`);
    expectedTotal ??= result.total;
    rows.push(...result.items);
    if (result.total !== expectedTotal || rows.length > expectedTotal)
      throw new Error("列表数据在导出期间发生变化，请重试");
    if (rows.length === expectedTotal) return rows;
    if (!result.items.length) throw new Error("列表数据在导出期间发生变化，请重试");
  }
}
