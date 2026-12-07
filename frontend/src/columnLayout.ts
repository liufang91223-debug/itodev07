export type ListColumn = { key: string; label: string };
export type ColumnChoice = { key: string; visible: boolean };

// Unknown columns disappear; newly added fields remain visible by default.
export function mergeColumnLayout(
  columns: ListColumn[],
  saved: ColumnChoice[],
): ColumnChoice[] {
  const available = new Set(columns.map((column) => column.key));
  const seen = new Set<string>();
  const result: ColumnChoice[] = [];
  for (const item of saved) {
    if (
      item &&
      typeof item.key === "string" &&
      typeof item.visible === "boolean" &&
      available.has(item.key) &&
      !seen.has(item.key)
    ) {
      result.push({ key: item.key, visible: item.visible });
      seen.add(item.key);
    }
  }
  for (const column of columns) {
    if (!seen.has(column.key)) result.push({ key: column.key, visible: true });
  }
  return result;
}
