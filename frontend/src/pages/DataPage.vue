<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, watch } from "vue";
import { useRoute } from "vue-router";
import {
  Plus,
  Search,
  Download,
  RefreshCw,
  ChevronLeft,
  ChevronRight,
  PackageOpen,
  X,
  LoaderCircle,
} from "lucide-vue-next";
import { resources, labels, type Field, type Column } from "../resources";
import { useSession, permissionKey } from "../stores/session";
import { request, download, money, date, type Row } from "../api/http";
import Modal from "../components/Modal.vue";
import DeleteConfirmation from "../components/DeleteConfirmation.vue";
import ProductPricing from "../components/ProductPricing.vue";
import CustomerForm from "../components/CustomerForm.vue";
const route = useRoute(),
  session = useSession();
const key = String(route.params.resource),
  config = resources[key]!;
const rows = ref<Row[]>([]),
  total = ref(0),
  page = ref(1),
  size = ref(20),
  keyword = ref(""),
  busy = ref(false),
  error = ref(""),
  notice = ref("");
const accessible = computed(
  () =>
    session.can(key) &&
    (!config.superOnly || session.isSuper) &&
    (!config.clientOnly || session.actor === "client") &&
    (session.actor === "admin" || config.client),
);
const can = (action: string) =>
  session.actor === "admin" &&
  (key !== "card-transfers" || action === "view") &&
  session.can(key, action);
const canCreate = computed(
  () =>
    accessible.value &&
    ((!!config.fields && key !== "card-transfers" && can("create")) ||
      (session.actor === "client" &&
        (key === "recharge-orders" ||
          (config.clientCreate &&
            (key === "card-transfers" ||
              Number(session.user?.agent_level) < 3))))),
);
let loadVersion = 0;
onBeforeUnmount(() => {
  loadVersion++;
});
const pages = computed(() => Math.max(1, Math.ceil(total.value / size.value)));
function query() {
  const q = new URLSearchParams({
    page: String(page.value),
    size: String(size.value),
  });
  if (keyword.value.trim())
    q.set(
      key === "recharge-orders" ? "trade_no" : "keyword",
      keyword.value.trim(),
    );
  return q.toString();
}
async function load() {
  if (!accessible.value) return;
  const version = ++loadVersion;
  busy.value = true;
  error.value = "";
  try {
    const result = await request(`/${config.endpoint || key}?${query()}`);
    if (version !== loadVersion) return;
    rows.value = result.items;
    total.value = result.total;
    if (page.value > pages.value) {
      page.value = pages.value;
      await load();
    }
  } catch (e) {
    if (version === loadVersion) error.value = (e as Error).message;
  } finally {
    if (version === loadVersion) busy.value = false;
  }
}
function search() {
  page.value = 1;
  void load();
}
function changePage(delta: number) {
  page.value += delta;
  void load();
}
function showValue(row: Row, column: Column) {
  const v = row[column.key];
  if (key === "business-persons" && column.key === "status")
    return Number(v) === 1 ? "在职" : "离职";
  if (column.key === "account_enabled")
    return Number(v) === 1 ? "已开启" : "已关闭";
  if (v == null || v === "") return "—";
  if (column.format === "money") return `¥${money(v)}`;
  if (column.format === "date") return date(v);
  if (column.format === "progress") return `${v}%`;
  if (column.format === "status" && typeof v === "number")
    return (
      ({ 0: "无效", 1: "正常", 2: "冻结" } as Record<number, string>)[v] ||
      String(v)
    );
  return labels[String(v)] || String(v);
}
function badge(v: unknown) {
  return [
    "1",
    "normal",
    "active",
    "approved",
    "completed",
    "success",
    "paid",
    "已发布",
    "已完成",
  ].includes(String(v))
    ? "positive"
    : ["2", "failed", "rejected", "cancelled", "已下架", "冻结"].includes(
          String(v),
        )
      ? "negative"
      : "neutral";
}
const detail = ref<Row | null>(null);
const pricing = ref<Row | null>(null);
const detailKey = config.detailKey || config.columns[0]?.key;
function detailLabel(row: Row, column: Column) {
  return row[column.key] == null || row[column.key] === ""
    ? `#${row.id}`
    : showValue(row, column);
}
function availableActions(row: Row) {
  const operableOrder =
    key === "orders" &&
    can("operate") &&
    ["待审核", "处理中", "待划拨", "审核无效"].includes(row.status);
  return {
    pricing:
      ["base-products", "agent-products"].includes(key) &&
      can("edit") &&
      can("view"),
    cancelOrder:
      operableOrder ||
      (key === "orders" &&
        session.actor === "client" &&
        row.status === "待审核"),
    returnOrder: operableOrder,
    toCart:
      key === "orders" && session.actor === "client" && row.status === "已退回",
    edit: !!config.fields && can("edit"),
    permissions:
      key === "roles" && session.isSuper && row.code !== "SUPER_ADMIN",
    review:
      key === "recharge-orders" && row.status === "pending" && can("operate"),
    pay:
      key === "monthly-bills" &&
      session.actor === "client" &&
      ["已出", "欠费"].includes(row.bill_status) &&
      row.payment_status === "待支付" &&
      row.bill_type !== "prepaid" &&
      Number(row.total_amount) > 0,
    delete:
      !!config.fields &&
      can("delete") &&
      !(key === "roles" && row.code === "SUPER_ADMIN") &&
      !(key === "admin-users" && row.id === session.user?.id),
  };
}
const showActions = computed(() =>
  rows.value.some((row) => Object.values(availableActions(row)).some(Boolean)),
);
async function openDetail(row: Row) {
  error.value = "";
  try {
    detail.value = [
      "agents",
      "orders",
      "base-products",
      "agent-products",
    ].includes(key)
      ? (await request(`/${key}/${row.id}`)).data
      : row;
  } catch (e) {
    error.value = (e as Error).message;
  }
}
const detailColumns = computed(() => {
  const cols = [...config.columns];
  for (const f of config.fields || [])
    if (
      !(key === "agents" && f.key === "manager_id") &&
      !f.key.includes("password") &&
      !cols.some((c) => c.key === f.key)
    )
      cols.push({ key: f.key, label: f.label });
  if (key === "orders")
    for (const c of [
      {
        key: "reserved_amount",
        label: "本订单冻结资金",
        format: "money" as const,
      },
      { key: "return_reason", label: "退回原因" },
      { key: "delivery_method", label: "配送方式" },
      { key: "express_company", label: "快递公司" },
      { key: "tracking_no", label: "快递单号" },
      { key: "remarks", label: "订单备注" },
    ])
      if (!cols.some((existing) => existing.key === c.key)) cols.push(c);
  return cols;
});
const editing = ref(false),
  editId = ref<number | null>(null),
  model = ref<Row>({}),
  saving = ref(false),
  formError = ref(""),
  roleOptions = ref<[number, string][]>([]);
const fields = computed<Field[]>(() => {
  if (key === "recharge-orders")
    return [
      { key: "amount", label: "充值金额（元）", type: "money", required: true },
      {
        key: "amount_type",
        label: "充值方式",
        type: "select",
        required: true,
        options: [
          ["bank_transfer", "对公转账"],
          ["alipay", "支付宝"],
          ["wechat", "微信"],
        ],
      },
      { key: "voucher_url", label: "凭证地址", max: 500 },
      {
        key: "promised_time",
        label: "预计到账时间",
        hint: "格式：2026-12-01T12:00:00，可留空",
        max: 30,
      },
    ];
  return (config.fields || [])
    .filter(
      (f) =>
        !(
          key === "agents" &&
          !model.value.account_enabled &&
          ["login_account", "login_password", "status"].includes(f.key)
        ),
    )
    .filter((f) => (editId.value ? !f.createOnly : !f.editOnly))
    .filter(
      (f) =>
        !(
          key === "agents" &&
          f.key === "credit_limit" &&
          Number(model.value.agent_level) !== 1
        ),
    )
    .filter(
      (f) =>
        !(
          key === "card-transfers" &&
          f.key === "target_agent_id" &&
          model.value.transfer_type === "revert"
        ),
    )
    .map((f) => {
      if (key === "agents" && f.key === "manager_id")
        return { ...f, options: managerOptions.value };
      if (key === "agents" && f.key === "login_account")
        return { ...f, required: true };
      if (key === "agents" && f.key === "login_password")
        return {
          ...f,
          required: !hasLoginPassword.value,
          hint: hasLoginPassword.value
            ? "留空表示保留现有密码；新设密码至少12位"
            : "首次开启账号需设置密码，至少12位字符",
        };
      return f.key === "role_id" ? { ...f, options: roleOptions.value } : f;
    });
});
const managerOptions = ref<[number, string][]>([]),
  regions = ref<Row[]>([]);
const originallyEnabled = ref(false),
  hasLoginPassword = ref(false),
  accountDisableConfirmed = ref(false),
  confirmingAccountDisable = ref(false);
function toggleAccount() {
  if (model.value.account_enabled && originallyEnabled.value) {
    confirmingAccountDisable.value = true;
    return;
  }
  model.value.account_enabled = !model.value.account_enabled;
  accountDisableConfirmed.value = false;
}
function confirmAccountDisable() {
  model.value.account_enabled = false;
  model.value.login_password = "";
  accountDisableConfirmed.value = true;
  confirmingAccountDisable.value = false;
}
const deepWarning = ref(""),
  deepConfirmed = ref(false);
watch(
  model,
  () => {
    deepWarning.value = "";
    deepConfirmed.value = false;
  },
  { deep: true },
);
async function openEdit(row?: Row) {
  formError.value = "";
  if (row && ["agents", "base-products", "agent-products"].includes(key)) {
    try {
      row = (await request(`/${key}/${row.id}`)).data;
    } catch (e) {
      error.value = (e as Error).message;
      return;
    }
  }
  editId.value = row?.id || null;
  originallyEnabled.value = Number(row?.account_enabled) === 1;
  hasLoginPassword.value = Number(row?.has_credentials) === 1;
  accountDisableConfirmed.value = false;
  confirmingAccountDisable.value = false;
  model.value = {
    account_enabled: originallyEnabled.value,
    status:
      key === "announcements"
        ? "草稿"
        : ["base-products", "agent-products"].includes(key)
          ? "有效"
          : 1,
    carrier_type: "中国移动",
    traffic_property: "通用",
    user_business_type: "自然月",
    service_cycle: 1,
    billing_mode: "prepay",
    billing_rule: "single_gear",
    sharing_type: "non_shared",
    capacity_unit: "MB",
    product_category: "main",
    is_has_voice_function: 0,
    is_allow_retail: 0,
    agent_level: 1,
    credit_limit: "0.00",
    amount_type: "bank_transfer",
    transfer_type: "transfer",
  };
  if (row)
    for (const f of config.fields || [])
      if (!f.key.includes("password"))
        model.value[f.key] =
          typeof row[f.key] === "boolean" &&
          f.options?.some((o) => typeof o[0] === "number")
            ? Number(row[f.key])
            : (row[f.key] ?? "");
  if (key === "agents") {
    model.value.contacts = (row?.contacts || []).map((c: Row) =>
      Object.fromEntries(
        [
          "id",
          "name",
          "phone",
          "landline",
          "department",
          "email",
          "province_code",
          "city_code",
          "district_code",
          "address",
          "is_default",
        ].map((k) => [
          k,
          k === "is_default" ? Number(c[k]) === 1 : (c[k] ?? ""),
        ]),
      ),
    );
    try {
      const [options, geography] = await Promise.all([
        request("/agents/form-options"),
        request("/regions"),
      ]);
      managerOptions.value = options.data.managers.map((r: Row) => [
        Number(r.id),
        r.name,
      ]);
      regions.value = geography.data.items;
      if (
        !managerOptions.value.some(
          ([id]) => id === Number(model.value.manager_id),
        )
      )
        model.value.manager_id = "";
    } catch (e) {
      error.value = (e as Error).message;
      return;
    }
  }
  if (key === "admin-users") {
    try {
      const all: Row[] = [];
      let p = 1,
        count = 0;
      do {
        const result = await request(`/roles?page=${p++}&size=100`);
        all.push(...result.items);
        count = result.total;
      } while (all.length < count);
      roleOptions.value = all
        .filter((r) => Number(r.status) === 1)
        .map((r) => [Number(r.id), r.name]);
    } catch (e) {
      error.value = (e as Error).message;
      return;
    }
  }
  editing.value = true;
}
async function save() {
  saving.value = true;
  formError.value = "";
  try {
    const body: Row = {};
    if (key === "agents") {
      body.account_enabled = !!model.value.account_enabled;
      body.contacts = model.value.contacts;
      if (accountDisableConfirmed.value) body.confirm_account_disable = true;
    }
    for (const f of fields.value) {
      const value = model.value[f.key];
      if (value == null || value === "") {
        if (f.key.includes("password") || (!editId.value && !f.required))
          continue;
        body[f.key] = null;
      } else
        body[f.key] =
          f.type === "number" ||
          (f.type === "select" &&
            f.options?.some((o) => typeof o[0] === "number"))
            ? Number(value)
            : value;
    }
    if (key === "card-transfers") {
      body.iccids = String(body.iccids || "")
        .split(/[\s,，;；]+/)
        .filter(Boolean);
      body.deep_confirm = deepConfirmed.value;
    }
    const result = await request(
      `/${key}${editId.value ? `/${editId.value}` : ""}`,
      {
        method: editId.value ? "PUT" : "POST",
        body: JSON.stringify(body),
      },
    );
    if (key === "card-transfers" && result.data.need_confirm) {
      deepWarning.value = result.data.message;
      deepConfirmed.value = false;
      return;
    }
    editing.value = false;
    notice.value =
      key === "card-transfers"
        ? `操作完成，共处理${result.data.success_count}张卡片`
        : editId.value
          ? "修改已保存"
          : "新增成功";
    await load();
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
const action = ref<{
    type:
      | "delete"
      | "approve"
      | "reject"
      | "pay"
      | "cancel-order"
      | "return-order"
      | "to-cart";
    row: Row;
  } | null>(null),
  reason = ref("");
const actionTitle = computed(() =>
  action.value
    ? {
        delete: "确认删除",
        approve: "确认通过充值申请",
        reject: "驳回充值申请",
        pay: "确认支付账单",
        "cancel-order": "确认取消采购订单",
        "return-order": "退回采购订单",
        "to-cart": "重新加入购物车",
      }[action.value.type]
    : "",
);
const deletionMessage = computed(() => {
  const row = action.value?.row;
  if (!row) return "";
  return `确认删除「${row.name || row.title || row.login_account || row.id}」？${key === "agents" ? "此操作会同时停用并删除全部下级客户，历史财务记录会保留。" : ""}`;
});
function confirmAction(
  type:
    | "delete"
    | "approve"
    | "reject"
    | "pay"
    | "cancel-order"
    | "return-order"
    | "to-cart",
  row: Row,
) {
  action.value = { type, row };
  reason.value = "";
  formError.value = "";
}
async function executeAction() {
  if (!action.value || saving.value) return;
  saving.value = true;
  formError.value = "";
  const { type, row } = action.value;
  try {
    if (["cancel-order", "return-order", "to-cart"].includes(type)) {
      const path =
        type === "to-cart"
          ? `/orders/${row.id}/to-cart`
          : session.actor === "client"
            ? `/orders/${row.id}`
            : `/orders/${row.id}/${type === "cancel-order" ? "cancel" : "return"}`;
      const result = await request(path, {
        method: type === "to-cart" ? "POST" : "PUT",
        ...(type === "return-order"
          ? { body: JSON.stringify({ reason: reason.value }) }
          : type === "cancel-order" && session.actor === "client"
            ? { body: JSON.stringify({ status: "已取消" }) }
            : {}),
      });
      action.value = null;
      notice.value =
        type === "to-cart"
          ? `已将${result.data.added.length}项套餐加入购物车${result.data.skipped?.length ? `；已跳过不可采购套餐：${result.data.skipped.join("、")}` : ""}`
          : "订单已更新，本订单剩余冻结资金已按规则释放。";
      await load();
      return;
    }
    const path =
      type === "delete"
        ? `/${key}/${row.id}`
        : type === "pay"
          ? `/monthly-bills/${row.id}/pay`
          : `/recharge-orders/${row.id}/${type}`;
    await request(path, {
      method: type === "delete" ? "DELETE" : type === "pay" ? "POST" : "PUT",
      ...(type === "reject"
        ? { body: JSON.stringify({ remark: reason.value }) }
        : {}),
    });
    action.value = null;
    notice.value = "操作已完成";
    await load();
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
const exportBusy = ref(false);
async function exportRows() {
  exportBusy.value = true;
  error.value = "";
  try {
    await download(
      `/${key}/export?${query()}`,
      `${config.title}-${new Date().toISOString().slice(0, 10)}.csv`,
    );
    notice.value = "导出文件已下载";
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    exportBusy.value = false;
  }
}
const permissionRole = ref<Row | null>(null),
  tree = ref<Record<string, Record<string, boolean>>>({});
const permissionActions: [string, string][] = [
  ["view", "查看"],
  ["create", "新增"],
  ["edit", "修改"],
  ["delete", "删除"],
  ["export", "导出"],
  ["operate", "操作"],
  ["batch_op", "批量"],
  ["approve", "审批"],
  ["send", "发送"],
];
const permissionMenus = computed(() =>
  [
    { key: "dashboard", title: "工作台" },
    ...Object.entries(resources)
      .filter(([, v]) => !v.superOnly && !v.clientOnly)
      .map(([k, v]) => ({ key: k, title: v.title })),
  ].filter(
    (item, i, arr) =>
      arr.findIndex((x) => permissionKey(x.key) === permissionKey(item.key)) ===
      i,
  ),
);
async function openPermissions(row: Row) {
  error.value = "";
  try {
    tree.value = (
      await request(`/auth/roles/${row.id}/permissions`)
    ).data.permissions;
    for (const m of permissionMenus.value)
      tree.value[permissionKey(m.key)] ||= {};
    formError.value = "";
    permissionRole.value = row;
  } catch (e) {
    error.value = (e as Error).message;
  }
}
async function savePermissions() {
  saving.value = true;
  formError.value = "";
  try {
    await request(`/auth/roles/${permissionRole.value!.id}/permissions`, {
      method: "PUT",
      body: JSON.stringify({ permissions: tree.value }),
    });
    permissionRole.value = null;
    notice.value = "角色权限已保存，立即生效";
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
onMounted(load);
</script>
<template>
  <section class="data-page">
    <div class="page-heading">
      <div>
        <span class="eyebrow">{{ config.group }}</span>
        <h1>{{ config.title }}<span class="heading-dot">.</span></h1>
        <p>{{ config.subtitle }}</p>
      </div>
      <div class="heading-actions">
        <button
          v-if="config.export && can('export')"
          class="button"
          :disabled="exportBusy"
          @click="exportRows"
        >
          <Download :size="16" />{{
            exportBusy ? "正在导出…" : "导出数据"
          }}</button
        ><button v-if="canCreate" class="button primary" @click="openEdit()">
          <Plus :size="17" />{{
            key === "recharge-orders" ? "申请充值" : "新增"
          }}
        </button>
      </div>
    </div>
    <div v-if="!accessible" class="panel empty-state">
      <PackageOpen :size="36" /><strong>当前账号没有此页面的访问权限</strong
      ><span>如需访问，请联系管理员调整角色权限。</span>
    </div>
    <template v-else
      ><div v-if="error" class="alert error" role="alert">{{ error }}</div>
      <div v-if="notice" class="alert success" role="status">
        {{ notice
        }}<button
          class="icon-button"
          aria-label="关闭提示"
          @click="notice = ''"
        >
          <X :size="16" />
        </button>
      </div>
      <section class="panel data-panel">
        <div class="table-toolbar">
          <div class="table-title">
            <span class="live-dot" />
            <h2>{{ config.title }}</h2>
            <span class="count-tag">{{ total.toLocaleString() }} 条</span>
          </div>
          <form class="search-bar" @submit.prevent="search">
            <div class="search-input">
              <Search :size="17" /><input
                v-model="keyword"
                aria-label="搜索关键词"
                :placeholder="
                  config.search ||
                  (key === 'recharge-orders' ? '搜索交易流水号' : '搜索关键词…')
                "
                maxlength="200"
              /><button
                v-if="keyword"
                type="button"
                class="icon-button"
                aria-label="清空搜索"
                @click="
                  keyword = '';
                  search();
                "
              >
                <X :size="14" />
              </button>
            </div>
            <button class="button" type="submit" :disabled="busy">查询</button
            ><button
              class="icon-button refresh-button"
              type="button"
              aria-label="刷新列表"
              :disabled="busy"
              @click="load"
            >
              <RefreshCw :size="17" :class="{ spinning: busy }" />
            </button>
          </form>
        </div>
        <div v-if="busy && !rows.length" class="empty-state">
          <LoaderCircle class="spinning" :size="30" /><span>正在读取数据…</span>
        </div>
        <div v-else-if="!rows.length" class="empty-state">
          <PackageOpen :size="42" stroke-width="1.2" /><strong>{{
            keyword ? "没有找到匹配的记录" : "暂时没有记录"
          }}</strong
          ><span>{{
            keyword
              ? "试试其他关键词，或清空搜索条件"
              : "业务记录会在这里有序展示"
          }}</span>
        </div>
        <div v-else class="table-wrap" :class="{ 'is-loading': busy }">
          <table>
            <thead>
              <tr>
                <th v-for="c in config.columns" :key="c.key">{{ c.label }}</th>
                <th v-if="showActions" class="sticky-actions">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.id">
                <td
                  v-for="c in config.columns"
                  :key="c.key"
                  :class="{
                    amount: c.format === 'money',
                    mono: ['iccid', 'msisdn', 'order_no', 'trade_no'].includes(
                      c.key,
                    ),
                  }"
                >
                  <button
                    v-if="c.key === detailKey"
                    type="button"
                    class="record-link cell-text"
                    aria-haspopup="dialog"
                    :title="`查看${config.title}详情：${detailLabel(row, c)}`"
                    @click="openDetail(row)"
                  >
                    {{ detailLabel(row, c) }}
                  </button>
                  <span
                    v-else-if="c.format === 'status'"
                    class="badge"
                    :class="badge(row[c.key])"
                    >{{ showValue(row, c) }}</span
                  ><span v-else class="cell-text" :title="showValue(row, c)">{{
                    showValue(row, c)
                  }}</span>
                </td>
                <td v-if="showActions" class="sticky-actions">
                  <div class="row-actions">
                    <button
                      v-if="availableActions(row).pricing"
                      class="text-button"
                      @click="pricing = row"
                    >
                      定价</button
                    ><template v-if="key === 'orders'">
                      <button
                        v-if="availableActions(row).cancelOrder"
                        class="text-button danger-text"
                        @click="confirmAction('cancel-order', row)"
                      >
                        取消订单
                      </button>
                      <button
                        v-if="availableActions(row).returnOrder"
                        class="text-button"
                        @click="confirmAction('return-order', row)"
                      >
                        退回
                      </button>
                      <button
                        v-if="availableActions(row).toCart"
                        class="text-button"
                        @click="confirmAction('to-cart', row)"
                      >
                        重新选购
                      </button> </template
                    ><button
                      v-if="availableActions(row).edit"
                      class="text-button"
                      @click="openEdit(row)"
                    >
                      编辑</button
                    ><button
                      v-if="availableActions(row).permissions"
                      class="text-button"
                      @click="openPermissions(row)"
                    >
                      权限</button
                    ><template v-if="availableActions(row).review"
                      ><button
                        class="text-button"
                        @click="confirmAction('approve', row)"
                      >
                        通过</button
                      ><button
                        class="text-button danger-text"
                        @click="confirmAction('reject', row)"
                      >
                        驳回
                      </button></template
                    ><button
                      v-if="availableActions(row).pay"
                      class="text-button"
                      @click="confirmAction('pay', row)"
                    >
                      支付</button
                    ><button
                      v-if="availableActions(row).delete"
                      class="text-button danger-text"
                      @click="confirmAction('delete', row)"
                    >
                      删除
                    </button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="pagination">
          <span>共 {{ total.toLocaleString() }} 条记录</span>
          <div>
            <select
              v-model.number="size"
              aria-label="每页条数"
              :disabled="busy"
              @change="search"
            >
              <option :value="20">20 条 / 页</option>
              <option :value="50">50 条 / 页</option>
              <option :value="100">100 条 / 页</option></select
            ><button
              class="icon-button"
              aria-label="上一页"
              :disabled="page <= 1 || busy"
              @click="changePage(-1)"
            >
              <ChevronLeft :size="17" /></button
            ><span class="page-number">{{ page }} / {{ pages }}</span
            ><button
              class="icon-button"
              aria-label="下一页"
              :disabled="page >= pages || busy"
              @click="changePage(1)"
            >
              <ChevronRight :size="17" />
            </button>
          </div>
        </div></section
    ></template>
    <Modal
      :open="!!detail"
      :title="`${config.title} · 记录详情`"
      wide
      @close="detail = null"
      ><dl v-if="detail" class="detail-grid">
        <div
          v-for="c in detailColumns"
          :key="c.key"
          :class="{
            'full-width': [
              'content',
              'remark',
              'remarks',
              'description',
            ].includes(c.key),
          }"
        >
          <dt>{{ c.label }}</dt>
          <dd>{{ showValue(detail, c) }}</dd>
        </div>
      </dl>
      <section v-if="key === 'agents'" class="customer-section">
        <div class="section-heading"><h3>客户联系人</h3></div>
        <p v-if="!detail?.contacts?.length" class="muted">暂无联系人</p>
        <div v-else class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>联系人</th>
                <th>联系电话</th>
                <th>座机</th>
                <th>部门</th>
                <th>邮箱</th>
                <th>地址</th>
                <th>默认</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="c in detail?.contacts" :key="c.id">
                <td>{{ c.name }}</td>
                <td>{{ c.phone || "—" }}</td>
                <td>{{ c.landline || "—" }}</td>
                <td>{{ c.department || "—" }}</td>
                <td>{{ c.email || "—" }}</td>
                <td>
                  {{
                    [
                      c.province_name,
                      c.city_name === c.province_name ? "" : c.city_name,
                      c.district_name,
                      c.address,
                    ]
                      .filter(Boolean)
                      .join(" ") || "—"
                  }}
                </td>
                <td>{{ Number(c.is_default) === 1 ? "是" : "否" }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
      <div v-if="key === 'orders' && detail?.items?.length" class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>套餐 / 卡片规格</th>
              <th>数量</th>
              <th>周期</th>
              <th>套餐费</th>
              <th>卡板费</th>
              <th>功能费</th>
              <th>小计</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in detail.items" :key="item.id">
              <td>
                {{ item.product_name
                }}<small class="cell-subtext">{{ item.card_type_desc }}</small>
              </td>
              <td>{{ item.quantity }}</td>
              <td>{{ item.period_count }}</td>
              <td>¥{{ money(item.package_fee) }}</td>
              <td>¥{{ money(item.card_fee) }}</td>
              <td>¥{{ money(item.function_fee_total) }}</td>
              <td class="amount">¥{{ money(item.subtotal) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="form-actions">
        <button class="button" @click="detail = null">关闭</button>
      </div></Modal
    >
    <ProductPricing
      v-if="pricing"
      :resource="key"
      :id="pricing.id"
      @close="pricing = null"
      @saved="
        pricing = null;
        notice = '套餐定价已保存';
        load();
      "
    />
    <Modal
      :open="editing"
      :title="
        key === 'recharge-orders'
          ? '申请充值'
          : `${editId ? '编辑' : '新增'}${config.title}`
      "
      :busy="saving"
      :wide="fields.length > 5"
      @close="editing = false"
      ><form @submit.prevent="save">
        <CustomerForm
          v-if="key === 'agents'"
          :fields="fields"
          :model="model"
          :regions="regions"
          :busy="saving"
          @toggle-account="toggleAccount"
        />
        <div v-else class="form-grid" :class="{ single: fields.length <= 5 }">
          <label
            v-for="f in fields"
            :key="f.key"
            class="field"
            :class="{ 'full-width': f.type === 'textarea' }"
            ><span
              >{{ f.label }}<b v-if="f.required" class="required"> *</b></span
            ><textarea
              v-if="f.type === 'textarea'"
              v-model="model[f.key]"
              :required="f.required"
              :maxlength="f.max"
              rows="5"
              :disabled="saving"
            /><select
              v-else-if="f.type === 'select'"
              v-model="model[f.key]"
              :required="f.required"
              :disabled="saving"
            >
              <option value="" disabled>请选择</option>
              <option
                v-for="option in f.options"
                :key="option[0]"
                :value="option[0]"
              >
                {{ option[1] }}
              </option></select
            ><input
              v-else
              v-model="model[f.key]"
              :type="
                ['money', 'number'].includes(f.type || '')
                  ? 'number'
                  : f.type || 'text'
              "
              :required="
                f.required ||
                (key === 'admin-users' && f.key === 'password' && !editId)
              "
              :maxlength="f.max"
              :step="
                f.type === 'money'
                  ? '0.01'
                  : f.type === 'number'
                    ? '1'
                    : undefined
              "
              :min="['money', 'number'].includes(f.type || '') ? 0 : undefined"
              :autocomplete="f.type === 'password' ? 'new-password' : 'off'"
              :disabled="saving"
            /><small v-if="f.hint">{{ f.hint }}</small></label
          >
        </div>
        <label v-if="deepWarning" class="alert warning">
          <input
            v-model="deepConfirmed"
            type="checkbox"
            :disabled="saving"
            required
          />
          {{ deepWarning }}勾选表示确认收回。
        </label>
        <div v-if="formError" class="alert error" role="alert">
          {{ formError }}
        </div>
        <div class="form-actions">
          <button
            type="button"
            class="button"
            :disabled="saving"
            @click="editing = false"
          >
            取消</button
          ><button class="button primary" :disabled="saving">
            {{ saving ? "正在保存…" : "确认保存" }}
          </button>
        </div>
      </form></Modal
    >
    <Modal
      :open="confirmingAccountDisable"
      title="确认关闭账号"
      @close="confirmingAccountDisable = false"
    >
      <p class="confirmation-text">
        确认关闭该客户的登录账号？保存后，该账号将无法登录，已登录的会话也会失效。客户资料、业务数据及原有账号密码会保留，可重新开启。
      </p>
      <div class="form-actions">
        <button
          type="button"
          class="button"
          @click="confirmingAccountDisable = false"
        >
          取消
        </button>
        <button
          type="button"
          class="button primary"
          @click="confirmAccountDisable"
        >
          确认关闭
        </button>
      </div>
    </Modal>
    <DeleteConfirmation
      :open="action?.type === 'delete'"
      :message="deletionMessage"
      :busy="saving"
      :error="formError"
      @close="action = null"
      @confirm="executeAction"
    />
    <Modal
      :open="!!action && action.type !== 'delete'"
      :title="actionTitle"
      :busy="saving"
      @close="action = null"
      ><form v-if="action" @submit.prevent="executeAction">
        <p class="confirmation-text" v-if="action.type === 'approve'">
          确认向「{{ action.row.agent_name }}」的钱包充值
          <strong class="amount">¥{{ money(action.row.amount) }}</strong
          >？
        </p>
        <p class="confirmation-text" v-else-if="action.type === 'pay'">
          本次支付
          <strong class="amount">¥{{ money(action.row.total_amount) }}</strong
          >，系统将优先使用钱包余额，再使用可用信用额度。
        </p>
        <p
          v-else-if="
            action.type === 'cancel-order' || action.type === 'return-order'
          "
        >
          确认处理订单「{{
            action.row.order_no
          }}」？系统会检查是否已经划拨，并只解冻本订单的资金。已交付的订单无法在这里撤回。
        </p>
        <p v-else-if="action.type === 'to-cart'">
          将可采购的套餐重新加入购物车，采用当前价格。再次操作会继续添加，请核对购物车数量。
        </p>
        <label
          v-if="action.type === 'reject' || action.type === 'return-order'"
          class="field"
          >驳回原因<textarea
            v-model="reason"
            required
            maxlength="500"
            rows="4"
            :disabled="saving"
            placeholder="请填写明确的驳回原因"
          />
        </label>
        <div v-if="formError" class="alert error" role="alert">
          {{ formError }}
        </div>
        <div class="form-actions">
          <button
            type="button"
            class="button"
            :disabled="saving"
            @click="action = null"
          >
            取消</button
          ><button
            class="button"
            :class="
              action.type === 'delete' || action.type === 'reject'
                ? 'danger'
                : 'primary'
            "
            :disabled="saving"
          >
            {{ saving ? "处理中…" : "确认" }}
          </button>
        </div>
      </form></Modal
    >
    <Modal
      :open="!!permissionRole"
      :title="`${permissionRole?.name || ''} · 菜单权限`"
      :busy="saving"
      wide
      @close="permissionRole = null"
      ><form @submit.prevent="savePermissions">
        <p class="muted permission-hint">
          选择此角色允许访问的菜单与操作，保存后立即生效。
        </p>
        <div class="table-wrap">
          <table class="permission-table">
            <thead>
              <tr>
                <th>菜单</th>
                <th v-for="a in permissionActions" :key="a[0]">{{ a[1] }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="m in permissionMenus" :key="m.key">
                <th>{{ m.title }}</th>
                <td v-for="a in permissionActions" :key="a[0]">
                  <input
                    v-if="tree[permissionKey(m.key)]"
                    v-model="tree[permissionKey(m.key)]![a[0]]"
                    type="checkbox"
                    :aria-label="`${m.title} ${a[1]}`"
                    :disabled="saving"
                  />
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-if="formError" class="alert error" role="alert">
          {{ formError }}
        </div>
        <div class="form-actions">
          <button
            type="button"
            class="button"
            :disabled="saving"
            @click="permissionRole = null"
          >
            取消</button
          ><button class="button primary" :disabled="saving">
            {{ saving ? "正在保存…" : "保存权限" }}
          </button>
        </div>
      </form></Modal
    >
  </section>
</template>
