export function columnGroup(column: { key: string; label: string }) {
  const field = `${column.key} ${column.label}`.toLowerCase();
  if (/amount|price|fee|balance|credit|cost|money|金额|费用|余额|价格|授信|支付|收款|付款/.test(field)) return "field-finance";
  if (/status|state|time|date|created|updated|状态|时间|日期|周期|到期/.test(field)) return "field-state";
  if (/customer|agent|supplier|carrier|operator|客户|单位|供应商|运营商/.test(field)) return "field-business";
  return "field-basic";
}
