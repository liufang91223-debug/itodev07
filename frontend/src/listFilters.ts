import type { Field } from "./resources";
export interface ListFilter extends Field {
  inputType?: "date" | "month";
  exactKey?: string;
  rowName?: string;
  activeBusinessPerson?: boolean;
}
const input = (key: string, label: string): ListFilter => ({ key, label });
const person = (key: string, label: string, exactKey?: string): ListFilter => ({
  key, label, type: "select", options: [], activeBusinessPerson: true, exactKey,
});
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
  "base-carrier-products": [input("name", "套餐名称")],
  "card-types": [input("name", "卡板类型")],
  "sub-units": [input("name", "单位名称"), input("login_account", "登录账号"), input("phone", "手机号")],
  "agent-pools": [input("pool_name", "流量池名称")],
  "credit-logs": [input("business_no", "业务编号"), input("remark", "备注")],
  "credit-records": [person("allocator", "操作人"), input("remarks", "备注")],
  agents: [
    named("agent_name", "客户名称", "agent_id", "name"),
    status,
    person("sales_person", "销售"),
    select("agent_level", "客户级别", [
      [1, "一级客户"],
      [2, "二级客户"],
      [3, "三级客户"],
    ]),
    input("phone", "手机号"),
    input("city", "城市"),
    person("contact_person", "联系人"),
    input("email", "邮箱"),
    input("signing_entity", "签约主体"),
    input("login_account", "登录账号"),
    select("postpaid_permission", "后付权限", [
      [0, "否"],
      [1, "是"],
    ]),
    named("parent_name", "上级客户名称", "parent_id"),
    ...dates,
  ],
  "base-products": [
    input("name", "套餐名称"),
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
    person("sales_person", "责任销售"),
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
    input("iccid", "ICCID"),
    input("batch_no", "划拨批次"),
    input("from_agent_name", "划出客户"),
    input("to_agent_name", "划入客户"),
    input("order_no", "订单编号"),
    input("inbound_batch_no", "入库批次"),
    select("transfer_type", "操作类型", [
      ["delivery", "订单交付"],
      ["transfer", "划拨"],
      ["revert", "回退"],
      ["transfer_again", "转划拨"],
    ]),
    person("operator_name", "操作人"),
    ...dates,
  ],
  "recharge-orders": [
    input("trade_no", "交易流水号"),
    select("payment_status", "支付状态", [["__empty__", "—"], ["unpaid", "待支付"], ["deferred", "延期支付"], ["partial", "部分支付"], ["pending_confirm", "待确认"], ["paid", "已支付"]]),
    choices("status", "审批状态", ["pending", "approved", "rejected"]),
    ...dates,
  ],
  "wallet-logs": [input("remark", "备注"), input("log_type", "业务类型"), ...dates],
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
    input("title", "公告标题"),
    person("creator", "创建人"),
    choices("status", "发布状态", ["草稿", "已发布", "已下架"]),
    input("type", "公告类型"),
    choices("priority", "优先级", ["普通", "重要", "紧急"]),
  ],
  suppliers: [input("name", "供应商名称"), input("code", "编码"), person("contact_person", "联系人"), status],
  "contracting-parties": [input("name", "签约主体名称"), valid],
  "business-persons": [
    input("name", "姓名"),
    select("status", "任职状态", [
      [1, "在职"],
      [2, "离职"],
    ]),
    input("department", "部门"),
  ],
  "carrier-accounts": [
    input("name", "账户名称"),
    input("external_api_category", "接口类别"),
    input("category_name", "接口分类名称"),
    carrier,
    valid,
    named("supplier_name", "供应商名称", "supplier_id"),
    choices("account_type", "账户类型", ["运营商API", "第三方API", "手工"]),
  ],
  "agent-products": [
    input("product_name", "套餐名称"),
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
    input("target_id", "目标编号"),
    input("result_summary", "结果摘要"),
    choices("actor_type", "操作身份", ["admin", "client"]),
    input("target_type", "功能模块"),
    person("actor_name", "操作人", "actor_id"),
    input("role_name", "角色"),
    input("action", "动作"),
    select("success", "结果", [
      [1, "成功"],
      [0, "失败"],
    ]),
    ...dates,
  ],
  "admin-users": [input("name", "姓名"), input("login_account", "登录账号"), status, named("role_name", "角色名称", "role_id")],
  roles: [input("name", "角色名称"), status],
  notifications: [
    input("content", "消息内容"),
    select("is_read", "已读状态", [
      [0, "未读"],
      [1, "已读"],
    ]),
  ],
  "sim-card-inventories": [
    input("iccid", "ICCID"), input("msisdn", "手机号码"), input("imsi", "IMSI"),
    select("status", "库存状态", [["在库", "库存"], ["已分配", "已分配"]]),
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
        input("iccid", "ICCID"), input("msisdn", "手机号码"), input("imsi", "IMSI"),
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
    if (key === "announcements") return configs.announcements!;
  }
  return configs[key] || [];
}
