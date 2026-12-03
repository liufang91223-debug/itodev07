export type Row = Record<string, any>;
export interface Result<T = Row> {
  code: number;
  message: string;
  data: T;
  items: Row[];
  total: number;
  page: number;
  size: number;
}
export class ApiError extends Error {
  constructor(
    message: string,
    public status: number,
  ) {
    super(message);
  }
}
export function area(): "admin" | "client" {
  return sessionStorage.getItem("iot_area") === "client" ? "client" : "admin";
}
export async function request<T = Row>(
  path: string,
  options: RequestInit = {},
): Promise<Result<T>> {
  const headers = new Headers(options.headers);
  const token = sessionStorage.getItem("iot_token");
  if (token) headers.set("Authorization", `Bearer ${token}`);
  if (options.body && !(options.body instanceof FormData))
    headers.set("Content-Type", "application/json");
  let response: Response;
  try {
    response = await fetch(`/api/v1/${area()}${path}`, { ...options, headers });
  } catch {
    throw new ApiError("网络连接中断，请检查网络后重试。", 0);
  }
  const result = await response
    .json()
    .catch(() => ({ code: 5000, message: "服务响应异常，请稍后重试" }));
  if (!response.ok || result.code !== 0) {
    if (response.status === 401 && !path.endsWith("/login"))
      window.dispatchEvent(new Event("session-expired"));
    throw new ApiError(result.message || "请求失败", response.status);
  }
  return result;
}
export async function download(
  path: string,
  name: string,
  options: RequestInit = {},
) {
  const headers = new Headers(options.headers);
  headers.set(
    "Authorization",
    `Bearer ${sessionStorage.getItem("iot_token") || ""}`,
  );
  if (options.body && !(options.body instanceof FormData))
    headers.set("Content-Type", "application/json");
  const response = await fetch(`/api/v1/${area()}${path}`, {
    ...options,
    headers,
  });
  if (!response.ok) {
    const data = await response.json().catch(() => ({}));
    throw new ApiError(data.message || "导出失败", response.status);
  }
  const url = URL.createObjectURL(await response.blob());
  const a = document.createElement("a");
  a.href = url;
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
export function money(v: unknown) {
  return new Intl.NumberFormat("zh-CN", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(Number(v) || 0);
}
export function date(v: unknown) {
  return v ? String(v).replace("T", " ").slice(0, 19) : "—";
}
