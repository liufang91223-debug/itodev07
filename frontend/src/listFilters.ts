import type { Field } from "./resources";
export interface ListFilter extends Field {
  inputType?: "date" | "month";
  exactKey?: string;
  rowName?: string;
}
const input = (key: string, label: string): ListFilter => ({ key, label });
const named = (
  key: string,
  label: string,
  exactKey: string,
  rowName = key,
): ListFilter => ({
  key,
  label,
  exactKey,
  rowName,
});
const select = (
  key: string,
  label: string,
  values: [string | number, string][],
): ListFilter => ({ key, label, type: "select", options: values });
const choices = (key: string, label: string, values: string[]) =>
  select(
    key,
    label,
    values.map((v) => [v, v]),
  );
const dates: ListFilter[] = [
  { key: "from_date", label: "开始日期", inputType: "date" },
  { key: "to_date", label: "结束日期", inputType: "date" },
];
const status = select("status", "状态", [
  [1, "生效"],
  [2, "冻结"],
]);
const valid = select("status", "状态", [
  [1, "有效"],
  [0, "无效"],
]);
const carrier = choices("carrier_type", "运营商种类", [
  "移动",
  "联通",
  "电信",
  "广电",
  "第三方",
]);
const configs: Record<string, ListFilter[]> = {
  agents: [
    named("agent_name", "客户名称", "agent_id", "name"),
    status,
    input("city", "城市"),
    input("contact_person", "联系人"),
    input("email", "邮箱"),
    input("sales_person", "销售"),
    input("signing_entity", "签约主体"),
    input("login_account", "登录账号"),
    select("postpaid_permission", "后付权限", [
      [0, "否"],
      [1, "是"],
    ]),
    select("agent_level", "客户级别", [
      [1, "一级代理"],
      [2, "二级代理"],
      [3, "零售"],
    ]),
    named("parent_name", "上级客户名称", "parent_id"),
    ...dates,
  ],
  "base-products": [
    carrier,
    choices("user_business_type", "用户业务模式", ["终端用户", "流量池"]),
    choices("status", "套餐有效性", ["有效", "失效"]),
    choices("traffic_property", "流量属性", ["通用", "定向"]),
    choices("billing_mode", "计费模式", ["prepaid", "postpaid"]),
    choices("billing_rule", "计费规则", [
      "single_gear",
      "ladder_accumulation",
      "ladder_fixed_price",
    ]),
    select("is_allow_retail", "是否零售", [
      [0, "否"],
      [1, "是"],
    ]),
  ],
  orders: [
    choices("status", "订单状态", [
      "待审核",
      "处理中",
      "待划拨",
      "已完成",
      "已退回",
      "已取消",
      "审核无效",
    ]),
    input("agent_name", "客户名称"),
    choices("delivery_method", "收货方式", ["商家邮寄", "自提"]),
    input("order_no", "订单编号"),
    select("payment_status", "支付状态", [["__empty__", "—"], ["unpaid", "待支付"], ["deferred", "延期支付"], ["partial", "部分支付"], ["pending_confirm", "待确认"], ["paid", "已支付"]]),
    input("tracking_no", "快递单号"),
    input("project_no", "项目编号"),
    input("sales_person", "责任销售"),
    ...dates,
  ],
  "monthly-bills": [
    named("agent_name", "客户名称", "agent_id"),
    input("bill_month", "账单月份 YYYYMM"),
    choices("status", "支付状态", ["未支付", "待支付", "已支付"]),
    choices("bill_status", "出账状态", ["未出", "已出", "欠费"]),
    select("bill_type", "账单类型", [
      ["prepaid", "预付费"],
      ["postpaid", "后付费"],
      ["suspend_keep", "停机保号费"],
    ]),
    ...dates,
  ],
  "card-transfers": [
    select("transfer_type", "操作类型", [
      ["delivery", "订单交付"],
      ["transfer", "划拨"],
      ["revert", "回退"],
      ["transfer_again", "转划拨"],
    ]),
    input("operator_name", "操作人"),
    ...dates,
  ],
  "recharge-orders": [
    select("payment_status", "支付状态", [["__empty__", "—"], ["unpaid", "待支付"], ["deferred", "延期支付"], ["partial", "部分支付"], ["pending_confirm", "待确认"], ["paid", "已支付"]]),
    choices("status", "审批状态", ["pending", "approved", "rejected"]),
    ...dates,
  ],
  "wallet-logs": [input("log_type", "业务类型"), ...dates],
  wallets: [named("agent_name", "客户名称", "agent_id"), status],
  "async-tasks": [
    input("task_type", "任务类型"),
    choices("status", "任务状态", [
      "pending",
      "running",
      "success",
      "failed",
      "completed",
      "queued",
      "retry",
      "partial",
      "succeeded",
      "cancelled",
      "待处理",
      "处理中",
      "成功",
      "失败",
    ]),
    ...dates,
  ],
  announcements: [
    choices("status", "发布状态", ["草稿", "已发布", "已下架"]),
    input("type", "公告类型"),
    choices("priority", "优先级", ["普通", "重要", "紧急"]),
  ],
  suppliers: [status],
  "contracting-parties": [valid],
  "business-persons": [
    select("status", "任职状态", [
      [1, "在职"],
      [2, "离职"],
    ]),
    input("department", "部门"),
  ],
  "carrier-accounts": [
    carrier,
    valid,
    named("supplier_name", "供应商名称", "supplier_id"),
    choices("account_type", "账户类型", ["运营商API", "第三方API", "手工"]),
  ],
  "agent-products": [
    named("agent_name", "客户名称", "agent_id"),
    choices("status", "状态", ["有效", "失效"]),
    carrier,
    choices("traffic_property", "流量属性", ["通用", "定向"]),
    choices("user_business_type", "用户业务模式", ["自然月", "自定义周期"]),
    choices("billing_mode", "计费模式", ["prepay", "after_pay"]),
    choices("billing_rule", "计费规则", [
      "single_gear",
      "ladder_accumulation",
      "ladder_fixed_price",
    ]),
    select("is_allow_retail", "是否零售", [
      [0, "否"],
      [1, "是"],
    ]),
  ],
  "audit-events": [
    choices("actor_type", "操作身份", ["admin", "client"]),
    input("target_type", "功能模块"),
    named("actor_name", "操作人", "actor_id"),
    input("role_name", "角色"),
    input("action", "动作"),
    select("success", "结果", [
      [1, "成功"],
      [0, "失败"],
    ]),
    ...dates,
  ],
  "admin-users": [status, named("role_name", "角色名称", "role_id")],
  roles: [status],
  notifications: [
    select("is_read", "已读状态", [
      [0, "未读"],
      [1, "已读"],
    ]),
  ],
  "sim-card-inventories": [
    choices("status", "库存状态", ["在库", "已分配"]),
    named("supplier_name", "供应商名称", "supplier_id"),
    named("carrier_account_name", "运营商账户名称", "carrier_account_id"),
    named("batch_no", "入库批次号", "batch_id"),
    carrier,
    choices("billing_mode", "计费模式", ["预付", "后付"]),
    ...dates,
  ],
};
export function filtersFor(key: string, actor: string): ListFilter[] {
  if (actor === "client") {
    if (key === "cards")
      return [
        input("pretty_number", "靓号"),
        select("carrier", "运营商", []),
        select("status", "SIM卡状态", []),
        input("remark", "备注"),
      ];
    if (key === "orders")
      return configs.orders!.filter((f) =>
        ["status", "order_no", "payment_status", "from_date", "to_date"].includes(f.key),
      );
    if (key === "monthly-bills")
      return configs[key]!.filter(
        (f) => !["agent_id", "agent_name"].includes(f.key),
      );
    if (key === "announcements") return [];
  }
  return configs[key] || [];
}
