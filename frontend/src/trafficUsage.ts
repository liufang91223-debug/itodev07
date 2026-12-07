/** All usage ratios use MB, including package capacity and current-month top-ups. */
export function trafficNumber(value: unknown): number | null {
  if (value == null || String(value).trim() === "") return null;
  const number = Number(value);
  return Number.isFinite(number) ? number : null;
}

export function cardTotalMb(row: Record<string, unknown>): number | null {
  const used = trafficNumber(row.customer_used_mb);
  const remaining = trafficNumber(row.cycle_remaining);
  if (used !== null && remaining !== null) return Math.max(0, used + remaining);
  const capacity = trafficNumber(row.customer_package_capacity);
  const factors: Record<string, number> = {
    KB: 1 / 1024,
    MB: 1,
    GB: 1024,
    TB: 1048576,
  };
  const factor =
    factors[
      String(row.customer_capacity_unit || "MB")
        .trim()
        .toUpperCase()
    ];
  if (capacity === null || capacity < 0 || factor === undefined) return null;
  return capacity * factor + Math.max(0, trafficNumber(row.current_topup) ?? 0);
}
