/** Only status values, never timestamps such as carrier_status_changed_at. */
export function isStatusField(key: string) {
  return /(^|_)(status|state)$/.test(key) || key === "carrier_status_code";
}
