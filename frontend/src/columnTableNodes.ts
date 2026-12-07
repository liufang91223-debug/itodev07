import {
  cloneVNode,
  createTextVNode,
  Fragment,
  isVNode,
  normalizeClass,
  type VNode,
} from "vue";
import {
  mergeColumnLayout,
  type ColumnChoice,
  type ListColumn,
} from "./columnLayout";

export function flatNodes(children: unknown): VNode[] {
  if (Array.isArray(children)) return children.flatMap(flatNodes);
  if (isVNode(children))
    return children.type === Fragment
      ? flatNodes(children.children)
      : [children];
  return typeof children === "string" || typeof children === "number"
    ? [createTextVNode(String(children))]
    : [];
}
function find(nodes: VNode[], type: string): VNode | undefined {
  for (const node of nodes) {
    if (node.type === type) return node;
    const child = Array.isArray(node.children)
      ? find(flatNodes(node.children), type)
      : undefined;
    if (child) return child;
  }
}
function text(node: VNode): string {
  if (typeof node.children === "string") return node.children;
  return flatNodes(node.children).map(text).join("");
}
export type TableColumn = ListColumn & { index: number; fixed: boolean };
export function tableColumns(nodes: VNode[]): TableColumn[] {
  const head = find(nodes, "thead");
  const row = head && find(flatNodes(head.children), "tr");
  if (!row) return [];
  const seen = new Map<string, number>();
  return flatNodes(row.children)
    .filter((node) => node.type === "th" || node.type === "td")
    .map((node, index) => {
      const label = text(node).trim().replace(/\s+/g, " ");
      const base =
        node.props?.["data-column-key"] ||
        (node.key != null ? `key:${String(node.key)}` : `label:${label}`);
      const count = seen.get(base) || 0;
      seen.set(base, count + 1);
      return {
        key: count ? `${base}:${count}` : base,
        label,
        index,
        fixed:
          !label ||
          normalizeClass(node.props?.class)
            .split(" ")
            .some((name) =>
              ["table-actions-heading", "list-selection-heading"].includes(
                name,
              ),
            ) ||
          !!find([node], "input"),
      };
    });
}
function clone(node: VNode, children: VNode[]): VNode {
  const result = cloneVNode(node);
  result.children = children;
  // Slot VNodes may carry compiler block optimizations. Reordered children need a full keyed diff.
  result.patchFlag = -2;
  Object.assign(result, { dynamicChildren: null });
  return result;
}
export function layoutTable(
  nodes: VNode[],
  columns: TableColumn[],
  saved: ColumnChoice[],
): VNode[] {
  if (!columns.length) return nodes;
  const choices = mergeColumnLayout(
    columns.filter((column) => !column.fixed),
    saved,
  );
  const ordered = choices
    .filter((item) => item.visible)
    .map((item) => columns.find((column) => column.key === item.key)!.index);
  const first = columns.findIndex((column) => !column.fixed);
  const indexes = [
    ...columns
      .filter((column) => column.fixed && column.index < first)
      .map((column) => column.index),
    ...ordered,
    ...columns
      .filter((column) => column.fixed && column.index >= first)
      .map((column) => column.index),
  ];
  function visit(node: VNode): VNode {
    if (!Array.isArray(node.children)) return node;
    const children = flatNodes(node.children);
    if (node.type === "tr") {
      const cells = children.filter(
        (child) => child.type === "th" || child.type === "td",
      );
      if (
        cells.length === columns.length &&
        cells.every((cell) => Number(cell.props?.colspan || 1) === 1)
      ) {
        const sticky = cells.some((cell) =>
          normalizeClass(cell.props?.class).split(" ").includes("sticky"),
        );
        return clone(
          node,
          indexes.map((index) => {
            const source = cells[index]!;
            const cell = cloneVNode(source, { key: columns[index]!.key });
            if (sticky) {
              const classes = normalizeClass(source.props?.class)
                .split(" ")
                .filter((name) => name && name !== "sticky");
              if (index === ordered[0]) classes.push("sticky");
              cell.props = { ...cell.props, class: classes.join(" ") };
            }
            cell.patchFlag = -2;
            Object.assign(cell, { dynamicChildren: null });
            return cell;
          }),
        );
      }
      if (cells.length === 1 && Number(cells[0]!.props?.colspan || 1) > 1) {
        return clone(node, [
          cloneVNode(cells[0]!, { colspan: indexes.length }),
        ]);
      }
    }
    return clone(node, children.map(visit));
  }
  return nodes.map(visit);
}
