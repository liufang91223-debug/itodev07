<script setup lang="ts">
import { keepListState } from "../layouts/workspacePages";
import { fetchListRows, saveListCsv } from "../listExport";
import { filtersFor } from "../listFilters";
import DateRangePicker from "../components/DateRangePicker.vue";
import { columnGroup } from "../columnColors";
import PaymentConfirmation from "../components/PaymentConfirmation.vue";
import { isStatusField } from "../status";
import StatusBadge from "../components/StatusBadge.vue";
import HolderBadge from "../components/HolderBadge.vue";
import {
  computed,
  onMounted,
  onBeforeUnmount,
  ref,
  watch,
  useSlots,
} from "vue";
import { useRoute } from "vue-router";
import {
  Plus,
  Download,
  ChevronLeft,
  ChevronRight,
  PackageOpen,
  X,
  LoaderCircle,
} from "lucide-vue-next";
import {
  resources,
  resourceFor,
  labels,
  type Field,
  type Column,
} from "../resources";
import { useSession, permissionKey } from "../stores/session";
import { request, download, money, date, type Row } from "../api/http";
import Modal from "../components/Modal.vue";
import PermissionMatrix from "../components/PermissionMatrix.vue";
import DeleteConfirmation from "../components/DeleteConfirmation.vue";
import ProductPricing from "../components/ProductPricing.vue";
import CarrierProductImport from "../components/CarrierProductImport.vue";
import CardPeriodEdit from "../components/CardPeriodEdit.vue";
import CustomerForm from "../components/CustomerForm.vue";
import CustomerDevelopment from "../components/CustomerDevelopment.vue";
const developmentAgent = ref<number | null>(null);
const props = defineProps<{
  statusOptions?: [string, string][];
  externalEditor?: boolean;
  externalCreateOnly?: boolean;
  selectable?: (row: Row) => boolean;
}>();
const slots = useSlots();
const emit = defineEmits<{ create: []; edit: [row: Row] }>();
const route = useRoute(),
  session = useSession();
const key = String(route.params.resource),
  config = resourceFor(key, session.actor);
const inventoryHistory = computed(
  () => key === "sim-card-inventories" && route.query.scope === "history",
);
const columns = computed(() => {
  const base =
    session.actor === "client"
      ? config.clientColumns || config.columns
      : config.columns;
  const visible = inventoryHistory.value
    ? [
        base.find((column) => column.key === "iccid")!,
        base.find((column) => column.key === "status")!,
        { key: "customer_name", label: "收货客户" },
        { key: "order_no", label: "关联订单" },
        { key: "batch_no", label: "入库批次" },
        base.find((column) => column.key === "inbound_time")!,
        { key: "outbound_batch_no", label: "出库批次" },
        { key: "outbound_time", label: "出库时间", format: "date" as const },
        { key: "delivery_method", label: "交付方式" },
        { key: "express_company", label: "快递公司" },
        { key: "tracking_no", label: "快递单号" },
        ...base.filter(
          (column) => !["iccid", "status", "inbound_time"].includes(column.key),
        ),
      ]
    : base;
  const primaryKeys: Record<string, string> = {
    agents: "name",
    "base-products": "name",
    "agent-products": "product_name",
    "monthly-bills": session.actor === "admin" ? "agent_name" : "bill_month",
    "contracting-parties": "name",
    "card-types": "name",
    roles: "name",
    "admin-users": "login_account",
  };
  const primary = visible.find((c) => c.key === primaryKeys[key]);
  return primary ? [primary, ...visible.filter((c) => c !== primary)] : visible;
});
const newColumnsAfter = key === "card-transfers"
  ? { anchor: "key:iccid", keys: ["key:msisdn", "key:imsi"] }
  : undefined;
const rows = ref<Row[]>([]),
  total = ref(0),
  page = ref(1),
  size = ref(20),
  keyword = ref(""),
  busy = ref(false),
  error = ref(""),
  notice = ref("");
const batchSupported = computed(
  () =>
    session.actor === "admin" &&
    [
      "agents",
      "base-products",
      "agent-products",
      "base-carrier-products",
    ].includes(key) &&
    can("edit"),
);
const canEditTransferDates = computed(() => key === "card-transfers" &&
  (session.actor === "admin" && session.can("cards", "edit")));
const hasSelection = computed(() => !!props.selectable || batchSupported.value || canEditTransferDates.value);
function isSelectable(row: Row) {
  return props.selectable ? props.selectable(row) : batchSupported.value || (canEditTransferDates.value && !!row.iccid);
}
const batchAction = ref("");
async function runBatch() {
  saving.value = true;
  formError.value = "";
  try {
    const result = await request(`/${key}/batch`, {
      method: "POST",
      body: JSON.stringify({
        ids: selectedIds.value,
        action: batchAction.value,
      }),
    });
    batchAction.value = "";
    notice.value = `已处理${result.data.count}条记录`;
    await load();
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
const selectedIds = ref<number[]>([]);
const selectableRows = computed(() =>
  rows.value.filter((row) => isSelectable(row)),
);
const selectedRows = computed(() =>
  selectableRows.value.filter((row) =>
    selectedIds.value.includes(Number(row.id)),
  ),
);
function selectRow(row: Row, checked: boolean) {
  selectedIds.value = checked
    ? [...selectedIds.value, Number(row.id)]
    : selectedIds.value.filter((id) => id !== Number(row.id));
}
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
    (((!!config.fields || props.externalEditor) &&
      key !== "card-transfers" &&
      can("create")) ||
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
const listFilters = ref(
  filtersFor(key, session.actor).map((f) => ({
    ...f,
    options:
      key === "card-transfers" &&
      f.key === "transfer_type" &&
      session.actor === "client"
        ? f.options?.filter((option) => option[0] !== "delivery")
        : config.fields?.find((x) => x.key === f.key)?.options || f.options,
  })),
);
watch(
  () => props.statusOptions,
  (options) => {
    if (!options) return;
    const status = listFilters.value.find((field) => field.key === "status");
    if (status) status.options = options;
  },
  { immediate: true },
);
const primaryFilterCount = computed(() => key === "agents" && session.actor === "admin" ? 4 : batchSupported.value || slots["table-actions"] ? 1 : 2);
const moreFilters = ref(false);
const defaultFilters = (): Record<string, string> => key === "agents" && session.actor === "admin"
  ? { status: "1", agent_level: "1" }
  : key === "business-persons" ? { status: "1" } : {};
const filterValues = ref<Record<string, string>>(
  { ...defaultFilters(), ...Object.fromEntries(
    listFilters.value
      .filter((f) => typeof route.query[f.key] === "string")
      .map((f) => [f.key, String(route.query[f.key])]),
  ) },
);
// Keep exact scopes from linked pages; users edit names rather than database IDs.
const exactFilters = ref<Record<string, string>>(
  Object.fromEntries(
    listFilters.value
      .filter((f) => f.exactKey && typeof route.query[f.exactKey] === "string")
      .map((f) => [f.exactKey!, String(route.query[f.exactKey!])]),
  ),
);
const exactNames = ref<Record<string, string>>({});
const scopedFilters = computed(() =>
  listFilters.value.filter((f) => f.exactKey && exactFilters.value[f.exactKey]),
);
function editNameFilter(field: string) {
  const exactKey = listFilters.value.find((f) => f.key === field)?.exactKey;
  if (exactKey) delete exactFilters.value[exactKey];
}
function clearScope(field: string) {
  editNameFilter(field);
  delete filterValues.value[field];
  search();
}
function resetFilters() {
  keyword.value = "";
  filterValues.value = defaultFilters();
  exactFilters.value = {};
  for (const name of Object.keys(carrierFilters.value))
    carrierFilters.value[name] = "";
  search();
}
async function loadFilterOptions() {
  try {
    if (listFilters.value.some((f) => f.activeBusinessPerson)) {
      const people = (await request("/business-person-options")).data as Row[];
      const options: [string, string][] = [...new Set(people.map((p) => String(p.name)))].map((name) => [name, name]);
      for (const field of listFilters.value)
        if (field.activeBusinessPerson) field.options = options;
    }
    if (key !== "cards" || session.actor !== "client") return;
    const options = (await request("/cards/filter-options")).data;
    const carrier = listFilters.value.find((f) => f.key === "carrier");
    if (carrier) carrier.options = (options.carriers || []).map((c: Row) => [c.name, c.name]);
    const field = listFilters.value.find((f) => f.key === "status");
    if (field)
      field.options = Object.entries(options.statuses || {}).map(([value, label]) => [
        value,
        String(label),
      ]);
  } catch (e) {
    error.value = (e as Error).message;
  }
}
onMounted(loadFilterOptions);
const carrierFilters = ref<Record<string, string>>({
  share_type: "",
  billing_mode: "",
  billing_rule: "",
  status: "",
});
const carrierFilterFields = computed(() =>
  key === "base-carrier-products"
    ? config.fields!.filter((f) =>
        ["share_type", "billing_mode", "billing_rule", "status"].includes(
          f.key,
        ),
      )
    : [],
);
function query() {
  const q = new URLSearchParams({
    page: String(page.value),
    size: String(size.value),
  });
  if (key === "sim-card-inventories")
    q.set("scope", inventoryHistory.value ? "history" : "stock");
  if (key === "base-carrier-products")
    for (const [field, value] of Object.entries(carrierFilters.value))
      if (value !== "") q.set(field, value);
  for (const [field, value] of Object.entries(exactFilters.value))
    q.set(field, value);
  for (const [field, value] of Object.entries(filterValues.value))
    if (value !== "") q.set(field, value);
  return q.toString();
}
async function load() {
  if (!accessible.value) return;
  const version = ++loadVersion;
  busy.value = true;
  error.value = "";
  try {
    const requestedQuery = query();
    const result = await request(`/${config.endpoint || key}?${requestedQuery}`);
    if (version !== loadVersion) return;
    appliedQuery.value = requestedQuery;
    rows.value = result.items;
    for (const field of scopedFilters.value) {
      const name = result.items[0]?.[field.rowName || field.key];
      if (name) exactNames.value[field.key] = String(name);
    }
    selectedIds.value = [];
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
  if (v == null || v === "") return "—";
  if (column.key === "status" && props.statusOptions)
    return props.statusOptions.find(([code]) => code === String(v))?.[1] ?? String(v);
  if (key === "wallet-logs" && column.key === "log_type" && row.log_type_name)
    return String(row.log_type_name);
  if (key === "agents" && column.key === "agent_level")
    return ({ "1": "一级客户", "2": "二级客户", "3": "三级客户" } as Record<string, string>)[String(v)] || String(v);
  if (["orders", "recharge-orders"].includes(key) && column.key === "payment_status")
    return ({ unpaid: "待支付", deferred: "延期支付", partial: "部分支付", pending_confirm: "待确认", paid: "已支付" } as Record<string,string>)[String(v)] || String(v);
  if (column.key === "overspeed_stop")
    return Number(v) === 1 ? "已开启" : "已关闭";
  if (key === "carrier-accounts" && column.key === "api_enabled")
    return Number(v) === 1 ? "启用" : "停用";
  if (key === "business-persons" && column.key === "status")
    return Number(v) === 1 ? "在职" : "离职";
  if (
    [
      "carrier-accounts",
      "base-carrier-products",
      "contracting-parties",
    ].includes(key) &&
    column.key === "status"
  )
    return Number(v) === 1 ? "有效" : "无效";
  if (key === "suppliers" && column.key === "status")
    return Number(v) === 1 ? "有效" : "停用";
  if (column.key === "account_enabled")
    return Number(v) === 1 ? "已开启" : "已关闭";
  if (column.format === "boolean") return Number(v) === 1 ? "是" : "否";
  if (column.format === "money") return `¥${money(v)}`;
  if (column.format === "date") return date(v);
  if (column.format === "months") return `${v}个月`;
  if (column.format === "traffic")
    return `${Number(v).toFixed(2)} ${["current_topup", "customer_used_mb", "cycle_remaining"].includes(column.key) ? "MB" : row.customer_capacity_unit || "MB"}`;
  if (column.format === "progress") return `${v}%`;
  if (column.format === "status" && typeof v === "number")
    return (
      ({ 0: "无效", 1: "正常", 2: "冻结" } as Record<number, string>)[v] ||
      String(v)
    );
  if (key === "announcements" && column.key === "audience")
    return v === "targeted" ? "指定客户" : "全量发布";
  if (column.key === "login_account") return String(v);
  return labels[String(v)] || String(v);
}
const detail = ref<Row | null>(null);
const paymentHistory = ref<Row[]>([]);
const paymentStatus = ref("");
const paymentNote = ref("");
const pricing = ref<Row | null>(null);
const detailKey = ["agents", "contracting-parties"].includes(key)
  ? "name"
  : config.detailKey || config.columns[0]?.key;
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
    pools: key === "carrier-accounts" && session.can("carrier-traffic-pools"),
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
    edit:
      key !== "orders" &&
      !props.externalCreateOnly &&
      (!!config.fields || props.externalEditor) &&
      can("edit"),
    permissions:
      key === "roles" && session.isSuper && row.code !== "SUPER_ADMIN",
    review:
      key === "recharge-orders" &&
      ["pending", "approved"].includes(row.status) &&
      !row.purchase_order_id && !["paid", "已支付"].includes(row.payment_status) && can("operate"),
    payment: key === "orders" && (session.actor === "client" ? Number(session.user?.agent_level) === 1 : can("operate")) && ["unpaid", "deferred", "partial"].includes(row.payment_status) && !["已取消", "已退回"].includes(row.status),
    orderDecision: key === "orders" && session.actor !== "client" && can("operate") && !!row.pending_payment_id,
    requestPayment:
      key === "recharge-orders" && !row.purchase_order_id &&
      session.actor === "client" &&
      Number(session.user?.agent_level) === 1 &&
      ["unpaid", "待支付"].includes(row.payment_status) &&
      !["rejected", "已取消", "已退回"].includes(row.status),
    pay:
      key === "monthly-bills" &&
      (session.actor === "client" || can("operate")) &&
      ["已出", "欠费"].includes(row.bill_status) && !row.purchase_order_id,
    delete:
      !!config.fields &&
      key !== "orders" &&
      can("delete") &&
      !(key === "roles" && row.code === "SUPER_ADMIN") &&
      !(key === "admin-users" && row.id === session.user?.id),
  };
}
const showActions = computed(
  () =>
    !!slots["row-actions"] ||
    rows.value.some((row) =>
      Object.entries(availableActions(row)).some(([name, enabled]) => name !== "delete" && enabled),
    ),
);
async function openDetail(row: Row) {
  error.value = "";
  paymentHistory.value = [];
  voucherError.value = "";
  try {
    detail.value = [
      "agents",
      "orders",
      "base-products",
      "agent-products",
    ].includes(key)
      ? (await request(`/${key}/${row.id}`)).data
      : row;
    if (key === "notifications" && !row.isRead) {
      await request(`/notifications/${row.id}/read`, { method: "POST" });
      row.is_read = 1;
      row.isRead = true;
    }
    paymentHistory.value =
      ["orders", "recharge-orders", "monthly-bills"].includes(key) &&
      (session.actor === "admin" || Number(session.user?.agent_level) === 1)
        ? (await request<Row[]>(`/${key}/${row.id}/payment-history`)).data
        : [];
  } catch (e) {
    error.value = (e as Error).message;
  }
}
const hideRechargeConfirmer = computed(
  () => key === "recharge-orders" && session.actor === "client",
);
const voucherFile = ref<File | null>(null);
function selectVoucher(event: Event) {
  voucherFile.value = (event.target as HTMLInputElement).files?.[0] ?? null;
  formError.value = "";
}
const voucherError = ref("");
async function downloadVoucher(row: Row) {
  voucherError.value = "";
  try {
    await download(`/recharge-orders/${row.id}/voucher`, row.voucher_file_name);
  } catch (e) {
    voucherError.value = (e as Error).message;
    if (!detail.value && !action.value) error.value = voucherError.value;
  }
}
const detailColumns = computed(() => {
  const cols = [...columns.value];
  for (const f of config.fields || [])
    if (
      !(key === "agents" && f.key === "manager_id") &&
      !f.key.includes("password") &&
      !cols.some((c) => c.key === f.key)
    )
      cols.push({ key: f.key, label: f.label });
  if (["orders", "monthly-bills", "recharge-orders"].includes(key))
    for (const c of [
      {
        key: "payment_note",
        label: "支付备注",
      },
      { key: "payment_confirmed_by", label: "支付确认人" },
      {
        key: "payment_confirmed_at",
        label: "支付确认时间",
        format: "date" as const,
      },
    ])
      if (!(hideRechargeConfirmer.value && c.key === "payment_confirmed_by") &&
          !cols.some((existing) => existing.key === c.key)) cols.push(c);
  if (key === "orders")
    for (const c of [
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
  roleOptions = ref<[number, string][]>([]),
  contractingPartyOptions = ref<[number, string][]>([]),
  productCustomerOptions = ref<[number, string][]>([]),
  baseProductOptions = ref<[number, string][]>([]);
const showCarrierProductImport = ref(false);
const importingCarrierProduct = ref(false);
const fields = computed<Field[]>(() => {
  if (key === "recharge-orders")
    return [
      { key: "amount", label: "登记金额（元）", type: "money", required: true },
      {
        key: "amount_type",
        label: "付款方式",
        type: "select",
        required: true,
        options: [
          ["bank_transfer", "对公转账"],
          ["alipay", "支付宝"],
          ["wechat", "微信"],
        ],
      },
      { key: "registration_note", label: "备注", type: "textarea", max: 500 },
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
          f.key === "parent_id" &&
          Number(model.value.agent_level) === 1
        ),
    )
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
      if (importingCarrierProduct.value && f.key === "billing_rule")
        return { ...f, clearable: true };
      if (key === "agents" && f.key === "parent_id")
        return {
          ...f,
          required: true,
          options: parentOptions.value
            .filter(
              (p) =>
                Number(p.agent_level) === Number(model.value.agent_level) - 1,
            )
            .map((p) => [Number(p.id), p.name] as [number, string]),
        };
      if (key === "card-transfers" && f.key === "target_agent_id")
        return {
          ...f,
          options: transferTargets.value,
          hint: transferTargets.value.length
            ? f.hint
            : "暂无可用的直接下级单位，请先维护下级单位。",
        };
      if (key === "orders" && f.key === "agent_id")
        return { ...f, options: productCustomerOptions.value };
      if (key === "agent-products" && f.key === "agent_id")
        return {
          ...f,
          options: productCustomerOptions.value,
          hint: productCustomerOptions.value.length
            ? f.hint
            : "暂无有效客户，请先在“客户管理”页面维护。",
        };
      if (key === "agent-products" && f.key === "base_product_id")
        return {
          ...f,
          options: baseProductOptions.value,
          hint: baseProductOptions.value.length
            ? f.hint
            : "暂无通用套餐，请先在“通用套餐”页面维护。",
        };
      if (key === "suppliers" && f.key === "contracting_party_id")
        return {
          ...f,
          options: contractingPartyOptions.value,
          hint: contractingPartyOptions.value.length
            ? f.hint
            : "暂无签约主体，请先在基础资料的“签约主体”页面维护，也可暂不选择",
        };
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
const parentOptions = ref<Row[]>([]),
  transferTargets = ref<[number, string][]>([]);
watch(
  () => model.value.agent_level,
  () => {
    if (!editId.value) model.value.parent_id = "";
  },
);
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
const importingTransferIccids = ref(false);
const transferIccidCount = ref(0);

async function importTransferIccids(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file) return;

  importingTransferIccids.value = true;
  formError.value = "";
  try {
    const body = new FormData();
    body.append("file", file);
    const { data } = await request<{ iccids: string[] }>("/card-transfers/import-iccids", {
      method: "POST",
      body,
    });
    model.value.iccids = data.iccids.join("\n");
    transferIccidCount.value = data.iccids.length;
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    importingTransferIccids.value = false;
  }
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
function importCarrierProduct(source: Row) {
  showCarrierProductImport.value = false;
  const naturalMonth = source.service_cycle_type === "自然月";
  const singlePeriodPrice = source.tiers.find((tier: Row) => Number(tier.period_count) === 1);
  void openEdit(undefined, {
    name: source.name,
    carrier_type: "",
    service_cycle: naturalMonth ? (source.service_cycle_value || 1) : "",
    billing_mode: { 预付: "prepay", 后付: "after_pay" }[source.billing_mode as string] ?? "",
    billing_rule: source.billing_rule === "单档位计费" ? "single_gear" : "",
    sharing_type: source.share_type === "单卡" ? "non_shared" : "shared",
    package_capacity: source.capacity,
    status: Number(source.status) === 1 ? "有效" : "失效",
    standard_price: naturalMonth ? (singlePeriodPrice?.price ?? "") : "",
    floor_price: "",
  });
}

const announcementCustomers = ref<Row[]>([]);
const announcementCustomerSearch = ref("");
const visibleAnnouncementCustomers = computed(() => {
  const search = announcementCustomerSearch.value.trim().toLowerCase();
  return announcementCustomers.value.filter(
    (customer) =>
      !search ||
      customer.name.toLowerCase().includes(search) ||
      String(customer.id) === search,
  );
});

async function openEdit(row?: Row, importDraft?: Row) {
  if (props.externalEditor) {
    if (row) emit("edit", row);
    else emit("create");
    return;
  }
  error.value = "";
  formError.value = "";
  if (row && ["agents", "base-products", "agent-products", "announcements"].includes(key)) {
    try {
      row = (await request(`/${key}/${row.id}`)).data;
    } catch (e) {
      error.value = (e as Error).message;
      return;
    }
  }
  voucherFile.value = null;
  editId.value = row?.id || null;
  importingCarrierProduct.value = !!importDraft;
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
    type: "通知",
    priority: "普通",
    ...importDraft,
  };
  if (key === "base-carrier-products")
    Object.assign(model.value, {
      billing_mode: "预付",
      billing_rule: "单档位计费",
      share_type: "单卡",
      capacity: 0,
      service_cycle_type: "自然月",
      service_cycle_value: 1,
    });
  if (row)
    for (const f of config.fields || [])
      if (!f.key.includes("password"))
        model.value[f.key] =
          typeof row[f.key] === "boolean" &&
          f.options?.some((o) => typeof o[0] === "number")
            ? Number(row[f.key])
            : (row[f.key] ?? "");
  if (key === "announcements") {
    model.value.audience = row?.audience ?? "all";
    announcementCustomerSearch.value = "";
    try {
      announcementCustomers.value = (
        await request<Row[]>("/announcements/customer-options")
      ).data;
      const available = new Set(announcementCustomers.value.map(({ id }) => String(id)));
      model.value.recipient_ids = (row?.recipient_ids ?? []).map(String).filter(
        (id: string) => available.has(id),
      );
    } catch (e) {
      error.value = (e as Error).message;
      return;
    }
  }
  if (key === "agent-products") {
    model.value.agent_name = row?.agent_name;
    model.value.product_name = row?.product_name;
    if (!row) {
      model.value.agent_id = "";
      model.value.base_product_id = "";
      try {
        const result = await request("/agent-products/form-options");
        productCustomerOptions.value = result.data.agents.map((r: Row) => [
          Number(r.id),
          r.name,
        ]);
        baseProductOptions.value = result.data.base_products.map((r: Row) => [
          Number(r.id),
          `${r.name}${r.carrier_type ? ` · ${r.carrier_type}` : ""}${r.status === "失效" ? "（失效）" : ""}`,
        ]);
      } catch (e) {
        error.value = (e as Error).message;
        return;
      }
    }
  }
  if (key === "card-transfers") {
    transferIccidCount.value = 0;
    model.value.target_agent_id = "";
    try {
      transferTargets.value = (
        await request("/card-transfers/form-options")
      ).data.targets.map((r: Row) => [Number(r.id), r.name]);
    } catch (e) {
      error.value = (e as Error).message;
      return;
    }
  }
  if (key === "orders") {
    model.value.agent_id = "";
    model.value.delivery_method = "自提";
    try {
      const result = await request("/orders/form-options");
      productCustomerOptions.value = result.data.agents.map((r: Row) => [
        Number(r.id),
        r.name,
      ]);
    } catch (e) {
      error.value = (e as Error).message;
      return;
    }
  }
  if (key === "suppliers") {
    model.value.contracting_party_id =
      row?.contracting_party_id == null ? "" : Number(row.contracting_party_id);
    try {
      const result = await request("/suppliers/form-options");
      contractingPartyOptions.value = result.data.contracting_parties.map(
        (r: Row) => [
          Number(r.id),
          `${r.name}${r.credit_code ? `（${r.credit_code}）` : ""}${Number(r.status) === 0 ? "（无效）" : ""}`,
        ],
      );
    } catch (e) {
      error.value = (e as Error).message;
      return;
    }
  }
  if (key === "agents") {
    model.value.logo_data = row?.logo_data || "";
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
      parentOptions.value = options.data.parents || [];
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
  paymentStatus.value =
    session.actor === "client"
      ? "unpaid"
      : row?.payment_status === "paid"
        ? "paid"
        : "";
  paymentNote.value = row?.payment_note || "";
  editing.value = true;
}
async function save() {
  if (importingTransferIccids.value) return;
  const voucher = voucherFile.value;
  if (voucher && (!voucher.size || voucher.size > 5 * 1024 * 1024)) {
    formError.value = "付款凭证须为非空文件，且不超过 5 MB";
    return;
  }
  saving.value = true;
  formError.value = "";
  try {
    const body: Row = {};
    if (key === "announcements")
      body.recipient_ids = model.value.audience === "targeted" ? model.value.recipient_ids : [];
    if (key === "agents") {
      body.account_enabled = !!model.value.account_enabled;
      body.logo_data = model.value.logo_data || null;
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
    if (importingCarrierProduct.value && model.value.standard_price !== "") {
      body.favorable_prices = [{
        cycles: 1,
        distributor_price: model.value.standard_price,
        floor_price: model.value.floor_price === "" ? 0 : model.value.floor_price,
      }];
    }
    if (["orders", "recharge-orders"].includes(key)) {
      body.payment_status = key === "orders" ? "unpaid" : paymentStatus.value;
      body.payment_note = paymentNote.value || null;
    }
    if (key === "card-transfers") {
      body.iccids = String(body.iccids || "")
        .split(/[\s,，;；]+/)
        .filter(Boolean);
      body.deep_confirm = deepConfirmed.value;
      if (transferIccidCount.value) body.iccid_only = true;
    }
    let payload: string | FormData = JSON.stringify(body);
    if (key === "recharge-orders" && session.actor === "client") {
      const form = new FormData();
      form.set("amount", String(body.amount));
      form.set("amount_type", body.amount_type);
      form.set("registration_note", body.registration_note ?? "");
      if (voucher) form.set("voucher", voucher);
      payload = form;
    }
    const result = await request(
      `/${key}${editId.value ? `/${editId.value}` : ""}`,
      {
        method: editId.value ? "PUT" : "POST",
        body: payload,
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
          : importingCarrierProduct.value ? "运营商套餐已导入" : "新增成功";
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
      | "payment"
      | "request-payment"
      | "order-confirm"
      | "order-reject"
      | "cancel-order"
      | "return-order"
      | "to-cart";
    row: Row;
  } | null>(null),
  reason = ref("");
const paymentAmount = ref<number | string>(""), deferDays = ref<number | string>(""), requestKey = ref(""), refundConfirmed = ref(false);
const actionTitle = computed(() =>
  action.value
    ? {
        delete: "确认删除",
        approve: "确认收款登记",
        payment: "提交线下付款",
        "order-confirm": "确认收款",
        "order-reject": "驳回付款",
        "request-payment": "提交线下付款信息",
        reject: "驳回收款登记",
        pay: "确认账单支付状态",
        "cancel-order": `确认取消${config.title}`,
        "return-order": `退回${config.title}`,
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
    | "payment"
    | "request-payment"
    | "order-confirm"
    | "order-reject"
    | "cancel-order"
    | "return-order"
    | "to-cart",
  row: Row,
) {
  voucherError.value = "";
  action.value = { type, row };
  paymentAmount.value = Math.max(0, Number(row.total_amount || 0) - Number(row.confirmed_amount || 0)).toFixed(2);
  deferDays.value = "";
  requestKey.value = crypto.randomUUID();
  refundConfirmed.value = false;
  paymentStatus.value = ["paid", "已支付"].includes(row.payment_status)
    ? "paid"
    : "unpaid";
  paymentNote.value =
    (type === "request-payment"
      ? row.payment_request_note
      : row.payment_note) || "";
  reason.value = "";
  formError.value = "";
}
async function deferPayment() {
  if (!action.value || saving.value) return;
  saving.value = true; formError.value = "";
  try {
    await request(`/orders/${action.value.row.id}/payment-deferral`, { method: "POST", body: JSON.stringify({ days: deferDays.value }) });
    action.value = null; notice.value = "已延期支付并生成登记单。"; await load();
  } catch (e) { formError.value = (e as Error).message; }
  finally { saving.value = false; }
}
async function executeAction() {
  if (!action.value || saving.value) return;
  saving.value = true;
  formError.value = "";
  const { type, row } = action.value;
  try {
    if (type === "payment" || type === "order-confirm" || type === "order-reject") {
      const path = type === "payment" ? `/orders/${row.id}/payment-submissions` : `/orders/${row.id}/payment-submissions/${row.pending_payment_id}/${type === "order-confirm" ? "confirm" : "reject"}`;
      await request(path, { method: "POST", body: JSON.stringify(type === "payment" ? { amount: paymentAmount.value, note: paymentNote.value || null, request_key: requestKey.value } : type === "order-reject" ? { reason: reason.value } : {}) });
      action.value = null;
      notice.value = type === "payment" ? "付款信息已提交，等待管理端确认。" : "付款记录已处理。";
      await load();
      return;
    }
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
          ? { body: JSON.stringify({ reason: reason.value, refund_confirmed: refundConfirmed.value }) }
          : type === "cancel-order" && session.actor === "client"
            ? { body: JSON.stringify({ status: "已取消", refund_confirmed: refundConfirmed.value }) }
            : type === "cancel-order" ? { body: JSON.stringify({ refund_confirmed: refundConfirmed.value }) } : {}),
      });
      action.value = null;
      notice.value =
        type === "to-cart"
          ? `已将${result.data.added.length}项套餐加入购物车${result.data.skipped?.length ? `；已跳过不可采购套餐：${result.data.skipped.join("、")}` : ""}`
          : "订单状态已更新，支付记录已保留。";
      await load();
      return;
    }
    const path =
      type === "delete"
        ? `/${key}/${row.id}`
        : type === "request-payment"
          ? `/${key}/${row.id}/payment-request`
          : type === "pay"
              ? `/monthly-bills/${row.id}/pay`
              : `/recharge-orders/${row.id}/${type}`;
    await request(path, {
      method:
        type === "delete"
          ? "DELETE"
          : ["pay", "payment", "request-payment"].includes(type)
            ? "POST"
            : "PUT",
      ...(type === "request-payment"
        ? { body: JSON.stringify({ payment_request_note: paymentNote.value }) }
        : type === "reject"
          ? { body: JSON.stringify({ remark: reason.value }) }
          : ["approve", "pay", "payment"].includes(type)
            ? {
                body: JSON.stringify({
                  payment_status: paymentStatus.value,
                  payment_note: paymentNote.value || null,
                }),
              }
            : {}),
    });
    if (type === "delete") detail.value = null;
    action.value = null;
    notice.value =
      type === "request-payment"
        ? "付款信息已提交，等待管理端确认。"
        : "操作已完成";
    await load();
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
const exportBusy = ref(false);
const appliedQuery = ref<string | null>(null);
async function exportRows() {
  if (exportBusy.value || busy.value || appliedQuery.value === null) return;
  exportBusy.value = true;
  error.value = "";
  const filters = new URLSearchParams(appliedQuery.value);
  filters.delete("page");
  filters.delete("size");
  const exportColumns = columns.value;
  try {
    if (key === "base-carrier-products") {
      await download(`/${key}/export`, `${config.title}.xlsx`, {
        method: "POST",
        body: JSON.stringify(Object.fromEntries(filters)),
      });
    } else {
      const exportedRows = config.export
        ? (await request<Row[]>(`/${key}/export-data?${filters}`)).data
        : await fetchListRows(`/${config.endpoint || key}`, filters);
      saveListCsv(`${config.title}-${new Date().toISOString().slice(0, 10)}.csv`, exportedRows, exportColumns, showValue);
    }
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
keepListState({
  filterValues, exactFilters, exactNames, carrierFilters, keyword, moreFilters,
  page, size, rows, total, appliedQuery,
});
onMounted(() => {
  if (appliedQuery.value === null) void load();
});
</script>
<template>
  <CustomerDevelopment v-if="developmentAgent !== null" :agent-id="developmentAgent" @close="developmentAgent = null" />
  <Modal warning
    :open="true"
    v-if="batchAction"
    title="确认批量操作"
    @close="!saving && (batchAction = '')"
  >
    <template #footer>
      <div class="modal-footer">
        <button class="button modal-dismiss" :disabled="saving" @click="batchAction = ''">
          取消</button
        ><button class="button warning-confirm" :disabled="saving" @click="runBatch">
          确认执行
        </button>
      </div>
    </template>
    <template #default>
      <p>
        确认对选中的 {{ selectedRows.length }} 条记录执行{{
          batchAction === "delete"
            ? "删除"
            : batchAction === "enable"
              ? "生效"
              : key === "agents"
                ? "冻结"
                : "失效"
        }}？
      </p>
      <p v-if="key === 'agents' && batchAction === 'delete'">
        删除客户将同时删除其全部下级单位的账号，请确认客户范围。
      </p>
      <div v-if="formError" class="alert error">{{ formError }}</div>
    </template>
  </Modal>
  <section class="data-page" :class="{ 'client-card-list': key === 'cards' && session.actor === 'client' }">
    <div class="page-heading">
      <div>
        <span class="eyebrow">{{ config.group }}</span>
        <h1>{{ config.title }}<span class="heading-dot">.</span></h1>
        <p>{{ config.subtitle }}</p>
      </div>
      <div class="heading-actions">
        <slot name="heading-actions" :reload="load" />
        <span id="list-column-tools" />
        <div
          v-if="accessible && batchSupported"
          class="heading-actions list-batch-actions"
        >
          <span>已选 {{ selectedRows.length }} 条</span>
          <button
            v-if="can('edit')"
            class="button"
            :disabled="busy || !selectedRows.length"
            @click="
              batchAction = 'enable';
              formError = '';
            "
          >
            批量生效
          </button>
          <button
            v-if="can('edit')"
            class="button"
            :disabled="busy || !selectedRows.length"
            @click="
              batchAction = 'disable';
              formError = '';
            "
          >
            {{ key === "agents" ? "批量冻结" : "批量失效" }}
          </button>
        </div>
        <div v-if="accessible" class="list-extra-actions">
        <CardPeriodEdit v-if="canEditTransferDates" :iccids="selectedRows.map(row => row.iccid)" :disabled="busy"
          @changed="async (message) => { await load(); notice = message; }" />
        <slot
          name="table-actions"
          :selected="selectedRows"
          :busy="busy"
          :refresh="load"
        />
        </div>
        <button
          v-if="key === 'base-products' && canCreate && session.can('base-carrier-products', 'view')"
          class="button"
          @click="showCarrierProductImport = true"
        >
          运营商套餐导入
        </button>
        <button
          v-if="accessible && (session.actor === 'client' || session.can(key, 'export'))"
          class="button"
          :disabled="exportBusy || busy || appliedQuery === null"
          @click="exportRows"
        >
          <Download :size="16" />{{
            exportBusy ? "正在导出…" : "导出数据"
          }}</button
        ><button v-if="canCreate" class="button primary" @click="openEdit()">
          <Plus :size="17" />{{
            key === "recharge-orders"
              ? session.actor === "client"
                ? "登记付款"
                : "登记收款"
              : "新增"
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
        <div class="list-controls">
        <div
          v-if="scopedFilters.length"
          class="filter-scopes"
          aria-label="关联页面筛选范围"
        >
          <button
            v-for="field in scopedFilters"
            :key="field.key"
            class="button"
            type="button"
            @click="clearScope(field.key)"
          >
            {{ field.label }}：{{
              exactNames[field.key] ||
              filterValues[field.key] ||
              "关联页面指定范围"
            }}
            <X :size="14" />
          </button>
        </div>
        <form class="list-filters carrier-filters unified-list-filters" @submit.prevent="search">
          <label
            v-for="(field, index) in listFilters"
            :key="field.key"
            v-show="index < primaryFilterCount && field.key !== 'to_date'"
            class="field"
            :class="
              field.inputType
                ? 'filter-date'
                : field.type === 'select'
                  ? 'filter-select'
                  : 'filter-text'
            "
          >
            {{ field.key === "from_date" ? "日期" : field.label }}
            <DateRangePicker v-if="field.key === 'from_date'" v-model:start="filterValues.from_date" v-model:end="filterValues.to_date" label="日期" />
            <select
              v-else-if="field.type === 'select'"
              v-model="filterValues[field.key]"
              :aria-label="field.label + '筛选'"
              @change="editNameFilter(field.key)"
            >
              <option value="">全部</option>
              <option
                v-for="option in field.options"
                :key="option[0]"
                :value="String(option[0])"
              >
                {{ labels[String(option[0])] || option[1] }}
              </option>
            </select>
            <input
              v-else
              v-model="filterValues[field.key]"
              :type="field.inputType || 'text'"
              :aria-label="field.label + '筛选'"
              :placeholder="
                field.exactKey
                  ? `输入${field.label}，支持模糊查询`
                  : field.label
              "
              maxlength="200"
              @input="editNameFilter(field.key)"
            />
          </label>
          <label
            v-for="(field, index) in carrierFilterFields"
            :key="field.key"
            v-show="index < 2"
            class="field"
            >{{ field.label }}筛选<select
              v-model="carrierFilters[field.key]"
              @change="search"
            >
              <option value="">全部</option>
              <option
                v-for="option in field.options"
                :key="option[0]"
                :value="String(option[0])"
              >
                {{ option[1] }}
              </option>
            </select></label
          >
          <div class="heading-actions filter-actions">
            <button class="button primary" type="submit" :disabled="busy">查询</button>
            <button class="button" type="button" :disabled="busy" @click="resetFilters">重置</button>
            <button v-if="listFilters.length > primaryFilterCount || carrierFilterFields.length > 2" class="button" type="button" :aria-expanded="moreFilters" @click="moreFilters = true">更多查询</button>
          </div>
        </form>
        </div>
        <Modal
          v-if="moreFilters"
          :open="true"
          title="更多查询"
          wide
          draggable
          @close="moreFilters = false"
        >
          <template #actions="{ formId }">
            <div class="advanced-filter-actions">
              <button
                class="button"
                type="button"
                :disabled="busy"
                @click="resetFilters"
                :form="`${formId}-1`"
              >
                重置</button
              ><button
                class="button primary"
                type="submit"
                :disabled="busy"
                :form="`${formId}-1`"
              >
                查询
              </button>
            </div>
          </template>
          <template #default="{ formId }">
            <form
              class="advanced-filter-form"
              @submit.prevent="
                search();
                moreFilters = false;
              "
              :id="`${formId}-1`"
            >
              <div class="advanced-filter-grid">
                <label
                  v-for="field in listFilters"
                  v-show="field.key !== 'to_date'"
                  :key="field.key"
                  class="field"
                >
                  <span>{{ field.key === "from_date" ? "日期" : field.label }}</span>
                  <DateRangePicker
                    v-if="field.key === 'from_date'"
                    v-model:start="filterValues.from_date"
                    v-model:end="filterValues.to_date"
                    label="日期"
                  />
                  <select
                    v-else-if="field.type === 'select'"
                    v-model="filterValues[field.key]"
                    :aria-label="field.label + '筛选'"
                    @change="editNameFilter(field.key)"
                  >
                    <option value="">全部</option>
                    <option
                      v-for="option in field.options"
                      :key="option[0]"
                      :value="String(option[0])"
                    >
                      {{ labels[String(option[0])] || option[1] }}
                    </option>
                  </select>
                  <input
                    v-else
                    v-model="filterValues[field.key]"
                    :type="field.inputType || 'text'"
                    :aria-label="field.label + '筛选'"
                    :placeholder="field.label"
                    maxlength="200"
                    @input="editNameFilter(field.key)"
                  />
                </label>
                <label
                  v-for="field in carrierFilterFields"
                  :key="field.key"
                  class="field"
                >
                  <span>{{ field.label }}筛选</span>
                  <select
                    v-model="carrierFilters[field.key]"
                    :aria-label="field.label + '筛选'"
                  >
                    <option value="">全部</option>
                    <option
                      v-for="option in field.options"
                      :key="option[0]"
                      :value="String(option[0])"
                    >
                      {{ option[1] }}
                    </option>
                  </select>
                </label>
              </div>
            </form>
          </template>
        </Modal>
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
        <div
          v-show="busy || rows.length"
          class="list-table table-wrap"
          :class="{ 'is-loading': busy }"
          tabindex="0"
          role="region"
          :aria-label="config.title + '列表，可横向滚动'"
        >
          <ColumnTable
            list-key="DataPage-main"
            tools-target="#list-column-tools"
            :new-columns-after="newColumnsAfter"
          >
            <thead>
              <tr>
                <th v-if="hasSelection">
                  <input
                    type="checkbox"
                    aria-label="选择本页可查询卡片"
                    :disabled="busy || !selectableRows.length"
                    :checked="
                      !!selectableRows.length &&
                      selectedRows.length === selectableRows.length
                    "
                    :indeterminate="
                      !!selectedRows.length &&
                      selectedRows.length < selectableRows.length
                    "
                    @change="
                      selectedIds = ($event.target as HTMLInputElement).checked
                        ? selectableRows.map((row) => Number(row.id))
                        : []
                    "
                  />
                </th>
                <th v-for="c in columns" :key="c.key" :class="columnGroup(c)">{{ c.label }}</th>
                <th
                  v-if="showActions"
                  class="table-actions-heading sticky-actions"
                >
                  操作
                </th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.id">
                <td v-if="hasSelection">
                  <input
                    type="checkbox"
                    class="row-selection"
                    :aria-label="`选择卡片 ${row.iccid || row.id}`"
                    :disabled="busy || !isSelectable(row)"
                    :checked="selectedIds.includes(Number(row.id))"
                    @change="
                      selectRow(
                        row,
                        ($event.target as HTMLInputElement).checked,
                      )
                    "
                  />
                </td>
                <td
                  v-for="c in columns"
                  :key="c.key"
                  :class="{
                    amount: c.format === 'money',
                    mono: [
                      'iccid',
                      'msisdn',
                      'imsi',
                      'order_no',
                      'trade_no',
                    ].includes(c.key),
                  }"
                >
                  <slot v-if="slots.cell" name="cell" :row="row" :column="c" :value="showValue(row, c)" />
                  <button
                    v-else-if="c.key === detailKey"
                    type="button"
                    class="record-link cell-text"
                    aria-haspopup="dialog"
                    :title="`查看${config.title}详情：${detailLabel(row, c)}`"
                    @click="openDetail(row)"
                  >
                    {{ detailLabel(row, c) }}
                  </button>
                  <button v-else-if="c.key === 'voucher_file_name' && row.voucher_file_name"
                    type="button" class="record-link cell-text" :title="row.voucher_file_name"
                    @click="downloadVoucher(row)">下载凭证</button>
                  <HolderBadge
                    v-else-if="['current_holder_name', 'from_agent_name', 'to_agent_name'].includes(c.key)"
                    :value="row[c.key]"
                  /><StatusBadge
                    v-else-if="c.format === 'status' || isStatusField(c.key)"
                    :value="row[c.key]"
                    :label="showValue(row, c)"
                  /><span v-else class="cell-text" :title="showValue(row, c)">{{
                    showValue(row, c)
                  }}</span>
                </td>
                <td v-if="showActions" class="table-actions sticky-actions">
                  <div class="row-actions">
                    <slot name="row-actions" :row="row" :reload="load" />
                    <RouterLink
                      v-if="availableActions(row).pools"
                      class="text-button"
                      :to="{
                        path: '/admin/carrier-traffic-pools',
                        query: { carrier_account_id: row.id },
                      }"
                      >流量池</RouterLink
                    >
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
                        class="text-button danger-text"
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
                        class="text-button primary"
                        @click="confirmAction('approve', row)"
                      >
                        {{
                          row.status === "approved"
                            ? "确认支付"
                            : "审核并确认支付"
                        }}</button
                      ><button
                        class="text-button danger-text"
                        v-if="row.status === 'pending'"
                        @click="confirmAction('reject', row)"
                      >
                        驳回
                      </button></template
                    ><button
                      v-if="availableActions(row).payment"
                      class="text-button"
                      :disabled="!!row.pending_payment_id"
                      :title="row.pending_payment_id ? '请先确认或驳回待确认付款' : ''"
                      @click="confirmAction('payment', row)"
                    >
                      支付</button
                    ><template v-if="availableActions(row).orderDecision"><button class="text-button primary" @click="confirmAction('order-confirm', row)">确认支付</button><button class="text-button danger-text" @click="confirmAction('order-reject', row)">驳回付款</button></template
                    ><button
                      v-if="availableActions(row).requestPayment"
                      class="text-button primary"
                      @click="confirmAction('request-payment', row)"
                    >
                      付款</button
                    ><button
                      v-if="availableActions(row).pay"
                      class="text-button primary"
                      @click="confirmAction('pay', row)"
                    >
                      确认支付</button
                    >
                  </div>
                </td>
              </tr>
            </tbody>
          </ColumnTable>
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
    >
      <template #actions>
        <div class="form-actions">
          <slot v-if="detail" name="detail-actions" :row="detail" />
          <button v-if="detail && key === 'agents' && session.actor === 'admin' && availableActions(detail).edit" class="button primary" @click="developmentAgent = Number(detail.id); detail = null">开发信息</button>
          <button
            v-if="detail && availableActions(detail).delete"
            class="button danger"
            @click="confirmAction('delete', detail)"
          >
            删除
          </button>
          <button class="button modal-dismiss" @click="detail = null">关闭</button>
        </div>
      </template>
      <template #default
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
            <dd>
              <button v-if="c.key === 'voucher_file_name' && detail.voucher_file_name"
                type="button" class="record-link" @click="downloadVoucher(detail)">
                {{ detail.voucher_file_name }}
              </button>
              <span v-else-if="c.key === 'voucher_file_name' && detail.voucher_url">{{ detail.voucher_url }}</span>
              <HolderBadge
                v-else-if="
                  [
                    'current_holder_name',
                    'from_agent_name',
                    'to_agent_name',
                  ].includes(c.key)
                "
                :value="detail[c.key]"
              /><StatusBadge
                v-else-if="c.format === 'status' || isStatusField(c.key)"
                :value="detail[c.key]"
                :label="showValue(detail, c)"
              />
              <template v-else>{{ showValue(detail, c) }}</template>
            </dd>
          </div>
        </dl>
        <p v-if="voucherError" role="alert">{{ voucherError }}</p>
        <section v-if="paymentHistory.length" class="customer-section">
          <h3>支付确认历史</h3>
          <div class="list-table table-wrap">
            <ColumnTable list-key="DataPage-2">
              <thead>
                <tr>
                  <th class="field-finance">金额</th>
                  <th class="field-finance">支付状态</th>
                  <th>备注</th>
                  <th v-if="!hideRechargeConfirmer">确认人</th>
                  <th class="field-state">确认时间</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="entry in paymentHistory" :key="entry.id">
                  <td>¥{{ money(entry.amount) }}</td>
                  <td>
                    <StatusBadge
                      :value="entry.payment_status"
                      :label="
                        ({paid:'已支付',pending_confirm:'待确认',rejected:'已驳回'} as Record<string,string>)[entry.payment_status] || '—'
                      "
                    />
                  </td>
                  <td>{{ entry.payment_note || "—" }}</td>
                  <td v-if="!hideRechargeConfirmer">{{ entry.actor_name }}</td>
                  <td>{{ date(entry.created_at) }}</td>
                </tr>
              </tbody>
            </ColumnTable>
          </div>
        </section>
        <section v-if="key === 'agents'" class="customer-section">
          <div class="section-heading"><h3>客户联系人</h3></div>
          <p v-if="!detail?.contacts?.length" class="muted">暂无联系人</p>
          <div v-else class="list-table table-wrap">
            <ColumnTable list-key="DataPage-3">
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
            </ColumnTable>
          </div>
        </section>
        <div
          v-if="key === 'orders' && detail?.items?.length"
          class="list-table table-wrap"
        >
          <ColumnTable list-key="DataPage-4">
            <thead>
              <tr>
                <th>套餐 / 卡片规格</th>
                <th>数量</th>
                <th class="field-state">周期</th>
                <th class="field-finance">套餐费</th>
                <th class="field-finance">卡板费</th>
                <th class="field-finance">功能费</th>
                <th class="field-finance">小计</th>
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
          </ColumnTable>
        </div>
      </template>
    </Modal>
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
    <CarrierProductImport
      v-if="showCarrierProductImport"
      @close="showCarrierProductImport = false"
      @select="importCarrierProduct"
    />
    <Modal configuration
      :open="editing"
      :title="
        key === 'recharge-orders'
          ? session.actor === 'client'
            ? '登记付款'
            : '登记收款'
          : importingCarrierProduct ? '导入为通用套餐' : `${editId ? '编辑' : '新增'}${config.title}`
      "
      :busy="saving || importingTransferIccids"
      :wide="fields.length > 5"
      @close="editing = false"
    >
      <template #actions="{ formId }">
        <div class="form-actions">
          <button
            type="button"
            class="button modal-dismiss"
            :disabled="saving || importingTransferIccids"
            @click="editing = false"
            :form="`${formId}-1`"
          >
            取消</button
          ><button
            class="button primary"
            :disabled="saving || importingTransferIccids"
            :form="`${formId}-1`"
          >
            {{ saving ? "正在保存…" : "确认保存" }}
          </button>
        </div>
      </template>
      <template #default="{ formId }"
        ><form @submit.prevent="save" :id="`${formId}-1`">
          <div v-if="key === 'orders'" class="alert">
            新订单默认为待支付，可在订单列表登记线下付款。
          </div>
          <div v-if="key === 'agent-products' && editId" class="alert">
            <p>客户：{{ model.agent_name }}</p>
            <p>通用套餐：{{ model.product_name }}</p>
            <small>客户和通用套餐关联创建后不能修改。</small>
          </div>
          <div v-if="key === 'card-transfers' && session.actor === 'client'" class="field">
            <label class="field">
              <span>导入 Excel</span>
              <input type="file" accept=".xlsx,.xls" :disabled="saving || importingTransferIccids"
                @change="importTransferIccids" />
            </label>
            <small>读取首个工作表中名为 ICCID 的列。请将卡号保存为文本，导入成功后会替换当前卡号列表。</small>
            <small v-if="importingTransferIccids" role="status">正在读取 Excel…</small>
            <div v-else-if="transferIccidCount" class="heading-actions">
              <small role="status">已导入 {{ transferIccidCount }} 个 ICCID，保存时仅按 ICCID 匹配。</small>
              <button type="button" class="button" :disabled="saving"
                @click="transferIccidCount = 0; model.iccids = ''; formError = ''">清空并手动输入</button>
            </div>
          </div>
          <CustomerForm
            v-if="key === 'agents'"
            :fields="fields"
            :model="model"
            :regions="regions"
            :busy="saving"
            @toggle-account="toggleAccount"
          />
          <div v-else class="form-grid" :class="{ single: fields.length <= 5 }">
            <template v-for="f in fields" :key="f.key">
              <label v-if="f.key === 'registration_note' && key === 'recharge-orders' && session.actor === 'client'" class="field">
                <span>上传付款凭证</span>
                <input type="file" accept=".pdf,.png,.jpg,.jpeg,.gif,.webp" :disabled="saving" @change="selectVoucher" />
                <small>支持 PDF、PNG、JPG、GIF、WebP，最多 5 MB，可留空。</small>
              </label>
              <label
                class="field"
                :class="{ 'full-width': f.type === 'textarea' }"
                ><span
                  >{{ f.label }}<b v-if="f.required" class="required"> *</b></span
                ><textarea
                  v-if="f.type === 'textarea'"
                  v-model="model[f.key]"
                  :required="f.required"
                  :maxlength="f.max"
                  rows="3"
                  :disabled="saving || importingTransferIccids"
                /><select
                  v-else-if="f.type === 'select'"
                  v-model="model[f.key]"
                  :required="f.required"
                  :disabled="saving"
                >
                  <option value="" :disabled="!f.clearable">
                    {{ f.clearable ? "不选择" : "请选择" }}
                  </option>
                  <option
                    v-for="option in f.options"
                    :key="option[0]"
                    :value="option[0]"
                    :disabled="key === 'announcements' && f.key === 'status' && option[0] === '已过期'"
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
            </template>
          </div>
          <fieldset
            v-if="key === 'announcements' && model.audience === 'targeted'"
            class="announcement-recipients"
            :disabled="saving"
          >
            <legend>接收客户（已选 {{ model.recipient_ids.length }} 个）</legend>
            <input v-model="announcementCustomerSearch" type="search" aria-label="搜索接收客户" placeholder="搜索客户名称或编号" />
            <div class="announcement-recipient-list">
              <label v-for="customer in visibleAnnouncementCustomers" :key="customer.id">
                <input v-model="model.recipient_ids" type="checkbox" :value="String(customer.id)" />
                <span>{{ customer.name }} · {{ customer.id }}</span>
              </label>
              <small v-if="!visibleAnnouncementCustomers.length">没有匹配的客户</small>
            </div>
          </fieldset>
          <div v-if="importingCarrierProduct" class="form-grid">
            <label class="field">
              <span>标准价（元 / 周期）</span>
              <input v-model="model.standard_price" type="number" min="0" step="0.01"
                :required="model.floor_price !== ''" :disabled="saving" />
              <small>可参考运营商单周期资费，留空则暂不设置价格。</small>
            </label>
            <label class="field">
              <span>底价（元 / 周期）</span>
              <input v-model="model.floor_price" type="number" min="0" step="0.01" :disabled="saving" />
              <small>填写标准价时，底价留空按 0 元保存。</small>
            </label>
          </div>
          <PaymentConfirmation
            v-if="key === 'recharge-orders' && session.actor !== 'client'"
            v-model:status="paymentStatus"
            v-model:note="paymentNote"
            :amount="model.total_amount ?? model.amount"
            :disabled="saving"
          />
          <p v-if="key === 'recharge-orders'" class="field-help">
            {{
              session.actor === "client"
                ? "此处登记线下付款及付款约定，支持预付或后付，不影响订单流转。"
                : "此处登记线下收款及审批情况，不增加可消费钱包余额，也不作为下单前提。"
            }}
          </p>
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
        </form>
      </template>
    </Modal>
    <Modal warning
      :open="confirmingAccountDisable"
      title="确认关闭账号"
      @close="confirmingAccountDisable = false"
    >
      <template #footer>
        <div class="form-actions">
          <button
            type="button"
            class="button modal-dismiss"
            @click="confirmingAccountDisable = false"
          >
            取消
          </button>
          <button
            type="button"
            class="button warning-confirm"
            @click="confirmAccountDisable"
          >
            确认关闭
          </button>
        </div>
      </template>
      <template #default>
        <p class="confirmation-text">
          确认关闭该客户的登录账号？保存后，该账号将无法登录，已登录的会话也会失效。客户资料、业务数据及原有账号密码会保留，可重新开启。
        </p>
      </template>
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
    >
      <template #actions="{ formId }">
        <template v-if="action && action.type === 'payment'">
          <button
            type="button"
            class="button"
            :disabled="saving || !deferDays"
            @click="deferPayment"
            :form="`${formId}-1`"
          >
            延期支付
          </button>
        </template>
        <template v-if="action">
          <div class="form-actions">
            <button
              type="button"
              class="button modal-dismiss"
              :disabled="saving"
              @click="action = null"
              :form="`${formId}-1`"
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
              :form="`${formId}-1`"
            >
              {{ saving ? "处理中…" : "确认" }}
            </button>
          </div>
        </template>
      </template>
      <template #default="{ formId }"
        ><form v-if="action" @submit.prevent="executeAction" :id="`${formId}-1`">
          <template v-if="action.type === 'payment'">
            <p>
              订单金额：¥{{ money(action.row.total_amount) }}；{{
                session.actor === "client" ? "已确认付款" : "已确认收款"
              }}：¥{{ money(action.row.confirmed_amount || 0) }}
            </p>
            <label class="field"
              >本次付款金额<input
                v-model="paymentAmount"
                type="number"
                step="0.01"
                min="0.01"
                required
            /></label>
            <label class="field"
              >线下付款信息<textarea
                v-model="paymentNote"
                maxlength="500"
                rows="3"
              />
            </label>
            <label class="field"
              >延期天数<input
                v-model="deferDays"
                type="number"
                min="1"
                max="3650"
                step="1"
            /></label>
          </template>
          <p
            v-else-if="
              action.type === 'order-confirm' || action.type === 'order-reject'
            "
          >
            待确认金额：¥{{ money(action.row.pending_payment_amount) }}
          </p>
          <template v-else-if="['approve', 'pay'].includes(action.type)">
            <template v-if="key === 'recharge-orders'">
              <p>付款备注：{{ action.row.registration_note || '—' }}</p>
              <p>付款凭证：
                <button v-if="action.row.voucher_file_name" type="button" class="record-link"
                  @click="downloadVoucher(action.row)">{{ action.row.voucher_file_name }}</button>
                <span v-else>{{ action.row.voucher_url || '—' }}</span>
              </p>
              <p v-if="voucherError" role="alert">{{ voucherError }}</p>
            </template>
            <PaymentConfirmation
              v-model:status="paymentStatus"
              v-model:note="paymentNote"
              :amount="action.row.total_amount ?? action.row.amount"
              :disabled="saving"
            />
            <p v-if="action.type === 'approve'" class="field-help">
              收款登记可在未支付时通过审核；实际付款后再次确认即可。本操作不增加钱包余额。
            </p>
          </template>
          <label v-else-if="action.type === 'request-payment'" class="field">
            线下付款信息<textarea
              v-model="paymentNote"
              required
              maxlength="500"
              rows="4"
              :disabled="saving"
              placeholder="请填写付款时间、方式及凭证等信息"
            />
            <small>提交后仍为待支付，等待管理端核实确认。</small>
          </label>
          <p
            v-else-if="
              action.type === 'cancel-order' || action.type === 'return-order'
            "
          >
            确认处理订单「{{
              action.row.order_no
            }}」？系统会检查是否已经划拨。已交付的订单无法在这里撤回，支付记录会保留。
          </p>
          <p
            v-if="
              ['cancel-order', 'return-order'].includes(action.type) &&
              Number(action.row.confirmed_amount) > 0
            "
          >
            {{ session.actor === "client" ? "已确认付款" : "已确认收款" }}：¥{{
              money(action.row.confirmed_amount)
            }}；应退金额：¥{{ money(action.row.confirmed_amount) }}。<label
              ><input type="checkbox" v-model="refundConfirmed" required />
              已线下退款</label
            >
          </p>
          <p v-if="action.type === 'to-cart'">
            将可采购的套餐重新加入购物车，采用当前价格。再次操作会继续添加，请核对购物车数量。
          </p>
          <label
            v-if="
              action.type === 'reject' ||
              action.type === 'return-order' ||
              action.type === 'order-reject'
            "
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
        </form>
      </template>
    </Modal>
    <Modal configuration
      :open="!!permissionRole"
      :title="`${permissionRole?.name || ''} · 菜单权限`"
      :busy="saving"
      wide
      @close="permissionRole = null"
    >
      <template #actions="{ formId }">
        <div class="form-actions">
          <button
            type="button"
            class="button modal-dismiss"
            :disabled="saving"
            @click="permissionRole = null"
            :form="`${formId}-1`"
          >
            取消</button
          ><button
            class="button primary"
            :disabled="saving"
            :form="`${formId}-1`"
          >
            {{ saving ? "正在保存…" : "保存权限" }}
          </button>
        </div>
      </template>
      <template #notice>选择此角色允许访问的菜单与操作，保存后立即生效。</template>
      <template #default="{ formId }"
        ><form @submit.prevent="savePermissions" :id="`${formId}-1`">
          <PermissionMatrix v-if="permissionRole" v-model="tree" :menus="permissionMenus" :actions="permissionActions" :disabled="saving" />
          <div v-if="formError" class="alert error" role="alert">
            {{ formError }}
          </div>
        </form>
      </template>
    </Modal>
  </section>
</template>

<style scoped>
.announcement-recipients {
  margin: 16px 0;
  padding: 12px;
  border: 1px solid #dce7e8;
  border-radius: 8px;
}
.announcement-recipient-list {
  display: grid;
  gap: 8px;
  margin-top: 10px;
  max-height: 180px;
  overflow: auto;
}
.announcement-recipient-list label {
  display: flex;
  gap: 8px;
  align-items: center;
}
.announcement-recipient-list input {
  width: auto;
}
</style>
