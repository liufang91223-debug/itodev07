<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { request, download, money, date, type Row } from "../api/http";
import CardPeriodEdit from "./CardPeriodEdit.vue";
import { useSession } from "../stores/session";
import Modal from "./Modal.vue";
import StatusBadge from "./StatusBadge.vue";
import OrderIccidImportResult from "./OrderIccidImportResult.vue";
const props = defineProps<{ orderId: number }>();
const emit = defineEmits<{ close: []; changed: [] }>();
const session = useSession();
const canOperate = computed(() => session.can("orders", "operate"));
const order = ref<Row | null>(null),
  options = ref<Row>({}),
  batches = ref<Row[]>([]);
const busy = ref(false),
  loading = ref(false),
  error = ref(""),
  notice = ref("");
const panel = ref<
  | "item"
  | "approve"
  | "ship"
  | "logistics"
  | "cards"
  | "funds"
  | "delete"
  | "item-detail"
  | null
>(null);
const refundAction = ref<{path: string; method: string; body?: Row; amount: string} | null>(null);
const refundChecked = ref(false);
const paymentStatus = ref("");
const paymentNote = ref("");
const form = ref<Row>({}),
  itemId = ref<number | null>(null),
  batchId = ref<number | null>(null);
const showPoolCreate = ref(false),
  poolName = ref(""),
  poolError = ref("");
const currentGroup = ref<Row>({}),
  currentSub = ref<Row>({});
const stock = ref<Row[]>([]),
  stockPage = ref(1),
  stockTotal = ref(0),
  keyword = ref("");
const selected = ref<number[]>([]),
  selectionMode = ref("select"),
  identifiers = ref("");
const importFile = ref<File | null>(null),
  importPreview = ref<Row | null>(null),
  importResult = ref<Row | null>(null);
const deliverySelection = ref<string[]>([]);
const canEditDeliveryDates = computed(() => session.actor === "admin" && session.can("cards", "edit"));
const cards = ref<Row[]>([]),
  cardsPage = ref(1),
  cardsTotal = ref(0);
const settlementNames: Record<string, string> = {
  unconfirmed: "待确认订单金额",
  manual: "人工确认，不占用金额",
  reserved: "订单金额已锁定",
  settled: "已结算",
  postpaid_pending: "后付费待出账",
  postpaid_card_settled: "后付费卡板费已结算",
  released: "资金已释放",
};
const open = computed(() =>
  ["待审核", "处理中", "待划拨"].includes(order.value?.status),
);
const editable = computed(
  () => canOperate.value && open.value && batches.value.length === 0,
);
const groups = computed<Row[]>(() => {
  try {
    return typeof order.value?.projects === "string"
      ? JSON.parse(order.value.projects)
      : order.value?.projects || [];
  } catch {
    return [];
  }
});
const delivered = computed(() =>
  batches.value.reduce((sum, b) => sum + Number(b.success_count || 0), 0),
);
const materials = computed(() => Object.keys(options.value.materials || {}));
const sizes = computed<string[]>(
  () => options.value.materials?.[form.value.card_material] || [],
);
const lineProduct = computed(() =>
  options.value.products?.find(
    (p: Row) => Number(p.id) === Number(form.value.agent_product_id),
  ),
);
const pools = computed<Row[]>(() =>
  (options.value.pools || []).filter(
    (p: Row) =>
      Number(p.base_product_id) === Number(lineProduct.value?.base_product_id),
  ),
);
const accounts = computed<Row[]>(() =>
  (options.value.accounts || []).filter(
    (a: Row) => Number(a.supplier_id) === Number(form.value.supplier_id),
  ),
);
const carrierProducts = computed<Row[]>(() =>
  (options.value.carrier_products || []).filter(
    (p: Row) =>
      Number(p.carrier_account_id) === Number(form.value.carrier_account_id),
  ),
);
const base = computed(() => `/orders/${props.orderId}`);
const subPath = computed(
  () =>
    `${base.value}/projects/${encodeURIComponent(currentGroup.value.project_no)}/sub/${encodeURIComponent(currentSub.value.sub_no)}`,
);
let deliveryRequest = { payload: "", key: "" };
async function load() {
  loading.value = true;
  error.value = "";
  try {
    const [detail, opts, deliveries] = await Promise.all([
      request(base.value),
      request(`${base.value}/fulfillment-options`),
      request<Row[]>(`${base.value}/deliveries`),
    ]);
    order.value = detail.data;
    options.value = opts.data;
    batches.value = deliveries.data;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
}
async function mutate(path: string, method = "POST", body?: Row) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  notice.value = "";
  try {
    const result = await request(path, {
      method,
      ...(body ? { body: JSON.stringify(body) } : {}),
    });
    panel.value = null;
    await load();
    emit("changed");
    notice.value = error.value
      ? "操作已保存，刷新失败，请重新打开订单核对。"
      : "操作已保存";
    return result;
  } catch (e) {
    error.value = (e as Error).message;
    const match = error.value.match(/需线下退款\s*([\d.]+)\s*元并确认后继续/);
    if (match) { refundChecked.value = false; refundAction.value = { path, method, body, amount: match[1] }; }
  } finally {
    busy.value = false;
  }
}
function editItem(item?: Row) {
  error.value = "";
  resetPoolCreate();
  itemId.value = item ? Number(item.id) : null;
  const spec = String(item?.card_type_desc || "普通插拔卡 标准卡").split(" ");
  const product = item
    ? options.value.products?.find(
        (p: Row) => Number(p.base_product_id) === Number(item.base_product_id),
      )
    : null;
  form.value = {
    agent_product_id: item?.agent_product_id || product?.id || "",
    quantity: item?.quantity || 1,
    period_count:
      item?.billing_mode === "after_pay" ? 1 : item?.period_count || 1,
    card_material: spec[0],
    card_size: spec.slice(1).join(" "),
    sharing_type: item?.sharing_type || "non_shared",
    agent_pool_id: item?.agent_pool_id || "",
    remark: item?.remarks || "",
  };
  panel.value = "item";
}
function changeProduct() {
  resetPoolCreate();
  form.value.sharing_type =
    lineProduct.value?.sharing_type === "shared" ? "shared" : "non_shared";
  form.value.agent_pool_id = "";
  if (lineProduct.value?.billing_mode === "after_pay")
    form.value.period_count = 1;
}
function resetPoolCreate() {
  showPoolCreate.value = false;
  poolName.value = "";
  poolError.value = "";
}
function changeSharing() {
  form.value.agent_pool_id = "";
  resetPoolCreate();
}
async function createPool() {
  if (busy.value || !lineProduct.value) return;
  if (!poolName.value.trim()) {
    poolError.value = "请填写流量池名称";
    return;
  }
  busy.value = true;
  poolError.value = "";
  try {
    const result = await request<Row>(`${base.value}/customer-pools`, {
      method: "POST",
      body: JSON.stringify({
        agent_product_id: Number(form.value.agent_product_id),
        pool_name: poolName.value.trim(),
      }),
    });
    options.value.pools = [...(options.value.pools || []), result.data];
    form.value.agent_pool_id = result.data.id;
    resetPoolCreate();
  } catch (e) {
    poolError.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
function saveItem() {
  const body = {
    ...form.value,
    agent_product_id: Number(form.value.agent_product_id),
    quantity: Number(form.value.quantity),
    period_count: Number(form.value.period_count),
    agent_pool_id:
      form.value.sharing_type === "shared" && form.value.agent_pool_id
        ? Number(form.value.agent_pool_id)
        : null,
  };
  return mutate(
    `${base.value}/items${itemId.value ? `/${itemId.value}` : ""}`,
    itemId.value ? "PUT" : "POST",
    body,
  );
}
function configure(group: Row, sub: Row) {
  currentGroup.value = group;
  currentSub.value = sub;
  form.value = {
    supplier_id: "",
    carrier_account_id: "",
    carrier_product_id: "",
    real_name_auth: "否",
    silence_months: 0,
    test_period: 0,
    customer_open_card_date: "",
    can_renew: "是",
    is_limit: "否",
    limit_value: null,
    limit_unit: "MB",
    exclude_revenue: "否",
    ...sub.project_config,
  };
  panel.value = "approve";
  error.value = "";
}
function saveConfig(approve: boolean) {
  const body = {
    ...form.value,
    supplier_id: Number(form.value.supplier_id),
    carrier_account_id: Number(form.value.carrier_account_id),
    carrier_product_id: Number(form.value.carrier_product_id),
    customer_open_card_date: form.value.customer_open_card_date || null,
    limit_value:
      form.value.is_limit === "是" ? Number(form.value.limit_value) : null,
  };
  return mutate(
    `${subPath.value}/${approve ? "approve" : "config"}`,
    approve ? "POST" : "PUT",
    body,
  );
}
function shipment(source: Row = order.value || {}): Row {
  return {
    delivery_method: source.delivery_method || "自提",
    express_company: source.express_company || "",
    tracking_no: source.tracking_no || "",
    receiver_name: source.receiver_name || "",
    receiver_phone: source.receiver_phone || "",
    delivery_address: source.delivery_address || "",
    remarks:
      (source === order.value ? source.logistics_remarks : source.remarks) ||
      "",
  };
}
function useAddress(event: Event) {
  const address = options.value.addresses?.find(
    (a: Row) =>
      Number(a.id) === Number((event.target as HTMLSelectElement).value),
  );
  if (address)
    Object.assign(form.value, {
      receiver_name: address.receiver_name,
      receiver_phone: address.phone,
      delivery_address: `${address.region} ${address.detail_address}`,
    });
}
async function openShipment(group: Row, sub: Row) {
  currentGroup.value = group;
  currentSub.value = sub;
  selected.value = [];
  stockPage.value = 1;
  keyword.value = "";
  identifiers.value = "";
  selectionMode.value = "select";
  importFile.value = null;
  importPreview.value = null;
  deliveryRequest = { payload: "", key: "" };
  form.value = shipment();
  if (!form.value.receiver_name && order.value?.delivery_address_id) {
    const address = options.value.addresses?.find(
      (a: Row) => Number(a.id) === Number(order.value?.delivery_address_id),
    );
    if (address)
      Object.assign(form.value, {
        receiver_name: address.receiver_name,
        receiver_phone: address.phone,
        delivery_address: `${address.region} ${address.detail_address}`,
      });
  }
  panel.value = "ship";
  await loadStock();
}
async function loadStock() {
  loading.value = true;
  error.value = "";
  try {
    const r = await request(
      `${subPath.value}/stock?page=${stockPage.value}&size=20&keyword=${encodeURIComponent(keyword.value)}`,
    );
    stock.value = r.items;
    stockTotal.value = r.total;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
}
function choose(id: number, checked: boolean) {
  selected.value = checked
    ? [...new Set([...selected.value, id])]
    : selected.value.filter((v) => v !== id);
}
function newRequestKey() {
  // LAN pages may use HTTP, where crypto.randomUUID is unavailable.
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}
async function deliver() {
  if (selectionMode.value === "excel") return deliverExcel();
  const body: Row = {
    logistics: { ...form.value },
    ...(selectionMode.value === "select"
      ? { card_ids: [...selected.value].sort((a, b) => a - b) }
      : {
          identifiers: [
            ...new Set(identifiers.value.split(/[\s,，;；]+/).filter(Boolean)),
          ].sort(),
        }),
  };
  const payload = JSON.stringify(body);
  if (deliveryRequest.payload !== payload)
    deliveryRequest = { payload, key: newRequestKey() };
  body.idempotency_key = deliveryRequest.key;
  await mutate(`${subPath.value}/allocate`, "POST", body);
}
async function readIccidFile(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file || busy.value) return;
  importFile.value = file;
  importPreview.value = null;
  deliveryRequest = { payload: "", key: "" };
  error.value = "";
  if (!/\.(xlsx|xls)$/i.test(file.name) || file.size > 2_000_000) {
    error.value = "请选择2MB以内的 .xlsx 或 .xls 文件";
    return;
  }
  busy.value = true;
  try {
    const body = new FormData();
    body.append("file", file);
    importPreview.value = (
      await request(`${subPath.value}/stock/import-excel`, {
        method: "POST",
        body,
      })
    ).data;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function deliverExcel() {
  if (busy.value || !importFile.value || !importPreview.value?.matched_count)
    return;
  busy.value = true;
  error.value = "";
  notice.value = "";
  try {
    const logistics = JSON.stringify(form.value);
    const payload = JSON.stringify({
      logistics,
      name: importFile.value.name,
      size: importFile.value.size,
      modified: importFile.value.lastModified,
    });
    if (deliveryRequest.payload !== payload)
      deliveryRequest = { payload, key: newRequestKey() };
    const body = new FormData();
    body.append("file", importFile.value);
    body.append("idempotency_key", deliveryRequest.key);
    body.append(
      "logistics",
      new Blob([logistics], { type: "application/json" }),
    );
    const result = (
      await request(`${subPath.value}/allocate-excel`, { method: "POST", body })
    ).data;
    importPreview.value = result.import;
    importResult.value = result.import;
    if (Number(result.success) > 0) {
      panel.value = null;
      await load();
      emit("changed");
      notice.value = `本批成功交付 ${result.success} 张，跳过 ${result.import.failed_count} 行。${error.value ? "刷新失败，请重新打开订单核对。" : ""}`;
    } else error.value = "没有可交付的卡片，未执行划拨。请下载失败明细核对。";
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function downloadImportErrors(batch: Row) {
  try {
    await download(
      `${base.value}/deliveries/${batch.id}/import-errors`,
      `${batch.batch_no}-失败明细.xlsx`,
    );
  } catch (e) {
    error.value = (e as Error).message;
  }
}
function editLogistics(batch?: Row) {
  batchId.value = batch ? Number(batch.id) : null;
  form.value = shipment(batch);
  panel.value = "logistics";
  error.value = "";
}
async function viewCards(batch: Row) {
  batchId.value = Number(batch.id);
  cardsPage.value = 1;
  panel.value = "cards";
  await loadCards();
}
async function loadCards() {
  deliverySelection.value = [];
  loading.value = true;
  error.value = "";
  try {
    const r = await request(
      `${base.value}/deliveries/${batchId.value}/cards?page=${cardsPage.value}&size=20`,
    );
    cards.value = r.items;
    cardsTotal.value = r.total;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
}
const title = computed(
  () =>
    ({
      item: itemId.value ? "编辑商品明细" : "添加商品明细",
      approve: "项目配置与审批",
      ship: "库存选卡与分批交付",
      logistics: "维护物流",
      cards: "本批交付卡片",
      funds: "确认订单金额",
      delete: "删除商品明细",
      "item-detail": "商品明细详情",
    })[panel.value || "item"],
);
onMounted(load);
</script>
<template>
  <Modal
    open
    :title="`订单交付 · ${order?.order_no || orderId}`"
    wide
    :busy="busy"
    @close="emit('close')"
  >
    <p v-if="error && !panel" class="form-error" role="alert">{{ error }}</p>
    <p v-if="notice" class="notice" role="status">{{ notice }}</p>
    <OrderIccidImportResult
      v-if="importResult && !panel"
      :report="importResult"
      title="本批Excel交付结果"
      :busy="busy"
    />
    <p v-if="loading && !order">正在读取订单…</p>
    <template v-if="order">
      <div class="order-summary">
        <span>订单状态 <StatusBadge :value="order.status" /></span>
        <span
          >金额核对
          <StatusBadge
            :value="order.settlement_status"
            :label="
              settlementNames[order.settlement_status] ||
              order.settlement_status
            "
        /></span>
        <span
          >总额 ¥{{ money(order.total_amount) }} ·
          {{ order.total_quantity }} 张</span
        >
        <span
          >已交付 {{ delivered }} 张 · 待交付
          {{ Math.max(0, Number(order.total_quantity) - delivered) }} 张</span
        >
        <span
          >支付状态
          <StatusBadge
            :value="order.payment_status"
            :label="({unpaid:'待支付',deferred:'延期支付',partial:'部分支付',pending_confirm:'待确认',paid:'已支付'} as Record<string,string>)[order.payment_status] || '—'"
        /></span>
        <span v-if="order.payment_note"
          >支付备注：{{ order.payment_note }}</span
        >
      </div>
      <p class="field-help">
        流程：维护商品 → 确认订单金额 → 生成项目并审批 →
        选卡分批交付。未支付也可办理，交付不扣余额、不占用授信、不冻结卡板费，后续可补录付款。
      </p>
      <div class="order-section-title">
        <h3>商品明细</h3>
        <div class="row-actions">
          <button
            v-if="editable"
            class="button"
            :disabled="busy || loading"
            @click="editItem()"
          >
            添加商品</button
          ><button
            v-if="
              editable &&
              order.items?.length &&
              order.settlement_status === 'unconfirmed'
            "
            class="button"
            :disabled="busy"
            @click="
              paymentStatus = order.payment_status || 'unpaid';
              paymentNote = order.payment_note || '';
              panel = 'funds';
            "
          >
            确认订单金额
          </button>
        </div>
      </div>
      <p v-if="!order.items?.length" class="field-help">
        暂无商品明细，请从该客户已维护的套餐中添加。保存明细后自动重算订单张数和金额。
      </p>
      <div v-else class="list-table table-wrap">
        <ColumnTable list-key="OrderWorkbench-1">
          <thead>
            <tr>
              <th>商品 / 规格</th>
              <th class="field-state">数量 / 周期</th>
              <th class="field-finance">套餐费</th>
              <th class="field-finance">卡板费</th>
              <th class="field-finance">功能费</th>
              <th class="field-finance">小计</th>
              <th class="table-actions-heading" v-if="editable">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in order.items" :key="item.id">
              <td>
                {{ item.product_name
                }}<small class="order-secondary">{{
                  item.card_type_desc
                }}</small>
              </td>
              <td>{{ item.quantity }} 张 / {{ item.period_count }} 周期</td>
              <td>¥{{ money(item.package_fee) }}</td>
              <td>¥{{ money(item.card_fee) }}</td>
              <td>¥{{ money(item.function_fee_total) }}</td>
              <td>¥{{ money(item.subtotal) }}</td>
              <td class="table-actions" v-if="editable">
                <div class="row-actions">
                  <button
                    class="text-button"
                    :disabled="busy"
                    @click="editItem(item)"
                  >
                    编辑</button
                  ><button
                    class="text-button"
                    :disabled="busy"
                    @click="
                      itemId = Number(item.id);
                      panel = 'item-detail';
                    "
                  >
                    查看详情
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </ColumnTable>
      </div>
      <p v-if="editable && groups.length" class="field-help">
        修改明细会重算订单金额并清除项目审批；金额变更后需要重新确认实付情况。
      </p>
      <div class="order-section-title">
        <h3>订单项目</h3>
        <button
          v-if="editable && order.items?.length && !groups.length"
          class="button"
          :disabled="busy"
          @click="mutate(`${base}/init-project`)"
        >
          生成订单项目
        </button>
      </div>
      <p v-if="!groups.length" class="field-help">
        添加商品后生成项目，按项目配置供货渠道并审批。
      </p>
      <section
        v-for="group in groups"
        :key="group.project_no"
        class="order-project"
      >
        <h4>
          {{ group.product_name }} · {{ group.project_no }} ·
          {{ group.quantity }} 张
        </h4>
        <div
          v-for="sub in group.sub_projects"
          :key="sub.sub_no"
          class="order-project-row"
        >
          <div>
            <span>{{ sub.sub_no }}</span
            ><small class="order-secondary"
              >本段数量 {{ sub.quantity }} 张 · 已交付
              {{ sub.allocated_count || 0 }} 张</small
            ><small v-if="sub.project_config" class="order-secondary"
              >{{
                options.accounts?.find(
                  (a: Row) =>
                    Number(a.id) ===
                    Number(sub.project_config.carrier_account_id),
                )?.name
              }}
              /
              {{
                options.carrier_products?.find(
                  (p: Row) =>
                    Number(p.id) ===
                    Number(sub.project_config.carrier_product_id),
                )?.name
              }}</small
            >
          </div>
          <StatusBadge :value="sub.project_status" />
          <div v-if="canOperate && open" class="row-actions">
            <button
              v-if="['待审核', '待划拨'].includes(sub.project_status)"
              class="button"
              :disabled="busy"
              @click="configure(group, sub)"
            >
              {{
                sub.project_status === "待审核" ? "配置 / 审批" : "修改配置"
              }}</button
            ><button
              v-if="sub.project_status === '待划拨'"
              class="button primary"
              :disabled="busy"
              @click="openShipment(group, sub)"
            >
              选卡交付
            </button>
          </div>
        </div>
      </section>
      <div class="order-section-title">
        <h3>物流与交付批次</h3>
        <button
          v-if="canOperate && !['已取消', '已退回'].includes(order.status)"
          class="button"
          :disabled="busy"
          @click="editLogistics()"
        >
          订单物流
        </button>
      </div>
      <p class="field-help">
        默认配送：{{ order.delivery_method }} {{ order.express_company }}
        {{ order.tracking_no }}。每批物流单独维护，支持不同批次分开发货。
      </p>
      <p v-if="!batches.length" class="field-help">尚未交付库存卡。</p>
      <div v-else class="list-table table-wrap">
        <ColumnTable list-key="OrderWorkbench-2">
          <thead>
            <tr>
              <th class="field-state">批次 / 时间</th>
              <th>项目</th>
              <th>交付数量</th>
              <th>物流</th>
              <th class="table-actions-heading">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="batch in batches" :key="batch.id">
              <td>
                {{ batch.batch_no
                }}<small class="order-secondary">{{
                  date(batch.created_at)
                }}</small>
              </td>
              <td>{{ batch.project_no }}</td>
              <td>{{ batch.success_count }} 张</td>
              <td>
                {{ batch.delivery_method
                }}<small class="order-secondary"
                  >{{ batch.express_company }} {{ batch.tracking_no }}</small
                >
              </td>
              <td class="table-actions">
                <div class="row-actions">
                  <button
                    class="text-button"
                    :disabled="busy"
                    @click="viewCards(batch)"
                  >
                    交付卡片</button
                  ><button
                    v-if="canOperate"
                    class="text-button"
                    :disabled="busy"
                    @click="editLogistics(batch)"
                  >
                    维护物流
                  </button>
                  <button
                    v-if="Number(batch.fail_count) > 0"
                    class="text-button"
                    :disabled="busy"
                    @click="downloadImportErrors(batch)"
                  >
                    下载导入失败明细
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </ColumnTable>
      </div>
    </template>
  </Modal>
  <Modal
    class="fulfillment-dialog"
    :open="!!panel"
    :title="title"
    wide
    :busy="busy"
    @close="panel = null"
  >
    <template #actions="{ formId }">
      <template v-if="panel === 'item'">
        <footer class="form-actions order-form-actions">
          <button
            class="button modal-dismiss"
            type="button"
            :disabled="busy"
            @click="panel = null"
            :form="`${formId}-1`"
          >
            取消
          </button>
          <button
            class="button primary"
            :disabled="
              busy ||
              showPoolCreate ||
              !lineProduct ||
              (form.sharing_type === 'shared' && !form.agent_pool_id)
            "
            :form="`${formId}-1`"
          >
            保存明细并重算
          </button>
        </footer>
      </template>
      <template v-if="panel === 'approve'">
        <footer class="form-actions span-2">
          <button
            class="button modal-dismiss"
            type="button"
            :disabled="busy"
            @click="panel = null"
            :form="`${formId}-2`"
          >
            取消</button
          ><button
            v-if="currentSub.project_status === '待审核'"
            class="button"
            type="button"
            :disabled="busy"
            @click="saveConfig(false)"
            :form="`${formId}-2`"
          >
            仅保存配置</button
          ><button
            class="button primary"
            :disabled="busy || order?.settlement_status === 'unconfirmed'"
            :form="`${formId}-2`"
          >
            {{
              currentSub.project_status === "待审核" ? "审核通过" : "保存配置"
            }}
          </button>
        </footer>
      </template>
      <template v-if="panel === 'ship' || panel === 'logistics'">
        <footer class="form-actions order-form-actions">
          <button
            class="button modal-dismiss"
            type="button"
            :disabled="busy"
            @click="panel = null"
            :form="`${formId}-3`"
          >
            取消</button
          ><button
            class="button primary"
            :disabled="
              busy ||
              loading ||
              (panel === 'ship' &&
                (selectionMode === 'select'
                  ? !selected.length
                  : selectionMode === 'excel'
                    ? !importPreview?.matched_count
                    : !identifiers.trim()))
            "
            :form="`${formId}-3`"
          >
            {{ panel === "ship" ? "确认交付本批" : "保存物流" }}
          </button>
        </footer>
      </template>
      <template v-if="panel === 'funds'">
        <footer class="form-actions">
          <button class="button modal-dismiss" :disabled="busy" @click="panel = null">
            取消
          </button>
          <button
            class="button primary"
            :disabled="busy"
            @click="
              mutate(`${base}/confirm-funds`, 'POST', {
                payment_status: 'unpaid',
                payment_note: paymentNote || null,
              })
            "
          >
            确认并继续
          </button>
        </footer>
      </template>
      <template v-if="panel === 'item-detail'">
        <div class="form-actions">
          <button
            class="button danger"
            :disabled="busy"
            @click="panel = 'delete'"
          >
            删除</button
          ><button class="button modal-dismiss" @click="panel = null">关闭</button>
        </div>
      </template>
      <template v-if="panel === 'delete'">
        <footer class="form-actions">
          <button class="button modal-dismiss" :disabled="busy" @click="panel = null">
            取消</button
          ><button
            class="button danger"
            :disabled="busy"
            @click="mutate(`${base}/items/${itemId}`, 'DELETE')"
          >
            确认删除
          </button>
        </footer>
      </template>
    </template>
    <template #default="{ formId }">
      <p v-if="error" class="form-error" role="alert">{{ error }}</p>
      <form
        v-if="panel === 'item'"
        class="fulfillment-form"
        @submit.prevent="saveItem"
        :id="`${formId}-1`"
      >
        <p class="order-form-intro">
          选择客户已开通的套餐，设置卡片规格与交付数量。
        </p>
        <fieldset class="order-form-content" :disabled="busy">
          <section class="order-form-section">
            <div class="order-form-heading">
              <h3>套餐与卡片</h3>
              <span>使用已维护的客户套餐与价格</span>
            </div>
            <div class="form-grid">
              <label class="field span-2"
                ><span>客户套餐</span
                ><select
                  v-model="form.agent_product_id"
                  required
                  @change="changeProduct"
                >
                  <option value="" disabled>请选择已维护的客户套餐</option>
                  <option
                    v-for="p in options.products"
                    :key="p.id"
                    :value="p.id"
                  >
                    {{ p.name }} ·
                    {{ p.billing_mode === "after_pay" ? "后付费" : "预付费" }}
                  </option>
                </select></label
              >
              <p v-if="!options.products?.length" class="field-help span-2">
                该客户尚无有效套餐，请先在“客户套餐”中维护。
              </p>
              <label class="field"
                ><span>卡片材质</span
                ><select
                  v-model="form.card_material"
                  required
                  @change="form.card_size = sizes[0]"
                >
                  <option v-for="m in materials" :key="m">{{ m }}</option>
                </select></label
              >
              <label class="field"
                ><span>卡片尺寸</span
                ><select v-model="form.card_size" required>
                  <option v-for="s in sizes" :key="s">{{ s }}</option>
                </select></label
              >
            </div>
          </section>
          <section class="order-form-section">
            <div class="order-form-heading">
              <h3>数量与共享</h3>
              <span>共享卡片需关联客户流量池</span>
            </div>
            <div class="form-grid">
              <label class="field"
                ><span>数量</span
                ><input
                  v-model.number="form.quantity"
                  type="number"
                  min="1"
                  max="999999"
                  required
              /></label>
              <label class="field"
                ><span>周期数</span
                ><input
                  v-model.number="form.period_count"
                  type="number"
                  min="1"
                  max="999"
                  :disabled="lineProduct?.billing_mode === 'after_pay'"
                  required
              /></label>
              <label class="field"
                ><span>共享类型</span
                ><select
                  v-model="form.sharing_type"
                  :disabled="lineProduct?.sharing_type === 'shared'"
                  @change="changeSharing"
                >
                  <option value="non_shared">非共享</option>
                  <option value="shared">共享</option>
                </select></label
              >
              <div v-if="form.sharing_type === 'shared'" class="field">
                <div class="pool-field-heading">
                  <label for="order-customer-pool">客户流量池</label
                  ><button
                    class="text-button"
                    type="button"
                    :disabled="!lineProduct || showPoolCreate"
                    @click="showPoolCreate = true"
                  >
                    新建流量池
                  </button>
                </div>
                <select
                  id="order-customer-pool"
                  v-model="form.agent_pool_id"
                  required
                  :disabled="!lineProduct"
                  aria-describedby="order-pool-help"
                >
                  <option value="" disabled>
                    {{
                      !lineProduct
                        ? "请先选择客户套餐"
                        : pools.length
                          ? "请选择客户流量池"
                          : "暂无可用流量池，请先新建"
                    }}
                  </option>
                  <option v-for="p in pools" :key="p.id" :value="p.id">
                    {{ p.name }}
                  </option>
                </select>
              </div>
              <p
                v-if="form.sharing_type === 'shared'"
                id="order-pool-help"
                class="field-help span-2 pool-explanation"
              >
                仅显示本订单客户、同一通用套餐下的正常流量池。新建时自动关联客户和套餐，交付后卡片加入所选池；此处维护的是客户池，与运营商流量池分开。
              </p>
              <div
                v-if="showPoolCreate && form.sharing_type === 'shared'"
                class="pool-create span-2"
              >
                <div class="order-form-heading">
                  <h4>新建客户流量池</h4>
                  <span>保存后自动选中，可供该客户后续订单复用</span>
                </div>
                <label class="field"
                  ><span>流量池名称</span
                  ><input
                    v-model="poolName"
                    maxlength="50"
                    placeholder="例如：项目一共享池"
                    @keydown.enter.prevent="createPool"
                /></label>
                <p class="field-help">
                  关联套餐：{{
                    lineProduct?.name
                  }}。创建流量池会单独保存，取消商品明细不会删除已创建的池。
                </p>
                <p v-if="poolError" class="form-error" role="alert">
                  {{ poolError }}
                </p>
                <div class="pool-create-actions">
                  <button class="button" type="button" @click="resetPoolCreate">
                    取消新建</button
                  ><button
                    class="button primary"
                    type="button"
                    @click="createPool"
                  >
                    创建并选用
                  </button>
                </div>
              </div>
            </div>
          </section>
          <section class="order-form-section">
            <label class="field"
              ><span>备注</span
              ><textarea
                v-model="form.remark"
                maxlength="500"
                rows="3"
                placeholder="填写本条商品的交付要求或其他说明（选填）"
              />
            </label>
          </section>
        </fieldset>
        <p class="order-form-note">
          保存时按客户套餐价格计算套餐费、卡板费、功能费与总额。修改会清除已有审批；已交付订单不能改明细。
        </p>
      </form>
      <form
        v-else-if="panel === 'approve'"
        class="form-grid"
        @submit.prevent="saveConfig(currentSub.project_status === '待审核')"
        :id="`${formId}-2`"
      >
        <label class="field"
          >供应商<select
            v-model="form.supplier_id"
            required
            @change="
              form.carrier_account_id = '';
              form.carrier_product_id = '';
            "
          >
            <option value="" disabled>请选择供应商</option>
            <option v-for="s in options.suppliers" :key="s.id" :value="s.id">
              {{ s.name }}
            </option>
          </select></label
        >
        <label class="field"
          >运营商账户<select
            v-model="form.carrier_account_id"
            required
            @change="form.carrier_product_id = ''"
          >
            <option value="" disabled>请选择该供应商的账户</option>
            <option v-for="a in accounts" :key="a.id" :value="a.id">
              {{ a.name }}
            </option>
          </select></label
        >
        <label class="field span-2"
          >运营商套餐<select v-model="form.carrier_product_id" required>
            <option value="" disabled>请选择该账户的运营商套餐</option>
            <option v-for="p in carrierProducts" :key="p.id" :value="p.id">
              {{ p.name }}
            </option>
          </select></label
        >
        <label class="field"
          >实名认证<select v-model="form.real_name_auth">
            <option>否</option>
            <option>是</option>
          </select></label
        ><label class="field"
          >允许续期<select v-model="form.can_renew">
            <option>是</option>
            <option>否</option>
          </select></label
        >
        <label class="field"
          >沉默期（月）<input
            v-model.number="form.silence_months"
            type="number"
            min="0"
            max="12"
            required /></label
        ><label class="field"
          >测试期（月）<input
            v-model.number="form.test_period"
            type="number"
            min="0"
            max="3"
            required
        /></label>
        <label class="field"
          >客户开卡日期<input
            v-model="form.customer_open_card_date"
            type="date" /></label
        ><label class="field"
          >不计入营收成本<select v-model="form.exclude_revenue">
            <option>否</option>
            <option>是</option>
          </select></label
        >
        <label class="field"
          >是否限额<select v-model="form.is_limit">
            <option>否</option>
            <option>是</option>
          </select></label
        ><label class="field" v-if="form.is_limit === '是'"
          >流量限额<input
            v-model.number="form.limit_value"
            type="number"
            min="0.01"
            step="0.01"
            required
          /><select v-model="form.limit_unit">
            <option>MB</option>
            <option>GB</option>
          </select></label
        >
        <p class="field-help span-2">
          审批后仅能选择匹配供应商、账户、运营商套餐及卡片规格的在库卡。交付会建立客户归属；运营商网络状态以实际查询结果为准。
        </p>

        <p
          v-if="order?.settlement_status === 'unconfirmed'"
          class="form-error span-2"
        >
          请先核对订单金额并确认支付状态，未支付也可继续。
        </p>
      </form>
      <template v-else-if="panel === 'ship' || panel === 'logistics'">
        <form
          class="fulfillment-form"
          @submit.prevent="
            panel === 'ship'
              ? deliver()
              : mutate(
                  `${base}${batchId ? `/deliveries/${batchId}` : ''}/logistics`,
                  'PUT',
                  form,
                )
          "
          :id="`${formId}-3`"
        >
          <template v-if="panel === 'ship'">
            <p>
              项目 {{ currentSub.sub_no }} · 剩余
              {{
                Number(currentSub.quantity) -
                Number(currentSub.allocated_count || 0)
              }}
              张。本次最多 1000 张。
            </p>
            <label class="field"
              >选卡方式<select v-model="selectionMode" :disabled="busy">
                <option value="select">勾选库存卡</option>
                <option value="paste">粘贴 ICCID / 手机号 / IMSI</option>
                <option value="excel">导入 ICCID Excel 文件</option>
              </select></label
            >
            <template v-if="selectionMode === 'select'">
              <div class="order-section-title">
                <input
                  v-model="keyword"
                  placeholder="搜索卡号、手机号或 IMSI"
                  aria-label="搜索库存卡"
                  :disabled="busy"
                  @keydown.enter.prevent="
                    stockPage = 1;
                    loadStock();
                  "
                /><button
                  class="button"
                  type="button"
                  :disabled="busy || loading"
                  @click="
                    stockPage = 1;
                    loadStock();
                  "
                >
                  查询库存
                </button>
              </div>
              <p class="field-help">
                匹配库存 {{ stockTotal }} 张，已选
                {{ selected.length }} 张（跨页保留）。
              </p>
              <div class="list-table table-wrap">
                <ColumnTable list-key="OrderWorkbench-3">
                  <thead>
                    <tr>
                      <th class="list-selection-heading">选择</th>
                      <th>ICCID</th>
                      <th>手机号</th>
                      <th>IMSI</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="c in stock" :key="c.id">
                      <td>
                        <input
                          type="checkbox"
                          class="row-selection"
                          :aria-label="`选择 ${c.iccid}`"
                          :checked="selected.includes(Number(c.id))"
                          :disabled="busy"
                          @change="
                          choose(
                            Number(c.id),
                            ($event.target as HTMLInputElement).checked,
                          )
                        "
                        />
                      </td>
                      <td>{{ c.iccid }}</td>
                      <td>{{ c.msisdn || "—" }}</td>
                      <td>{{ c.imsi || "—" }}</td>
                    </tr>
                    <tr v-if="!stock.length">
                      <td colspan="4">
                        暂无匹配库存，请核对入库套餐和卡片规格。
                      </td>
                    </tr>
                  </tbody>
                </ColumnTable>
              </div>
              <div class="order-pagination">
                <button
                  class="button"
                  type="button"
                  :disabled="stockPage <= 1 || loading || busy"
                  @click="
                    stockPage--;
                    loadStock();
                  "
                >
                  上一页</button
                ><span
                  >{{ stockPage }} /
                  {{ Math.max(1, Math.ceil(stockTotal / 20)) }}</span
                ><button
                  class="button"
                  type="button"
                  :disabled="stockPage * 20 >= stockTotal || loading || busy"
                  @click="
                    stockPage++;
                    loadStock();
                  "
                >
                  下一页
                </button>
              </div> </template
            ><label class="field" v-else-if="selectionMode === 'paste'"
              >待交付卡号<textarea
                v-model="identifiers"
                rows="6"
                placeholder="每行一个，可用逗号或空格分隔"
                :disabled="busy"
                required
              />
            </label>
            <section v-else aria-label="Excel导入选卡">
              <label class="field"
                >导入ICCID文件<input
                  type="file"
                  accept=".xlsx,.xls"
                  :disabled="busy"
                  @change="readIccidFile"
              /></label>
              <p class="field-help">
                仅识别首个工作表中名为“ICCID”的列，其他列不参与匹配。请使用文本格式保存卡号；支持2MB以内的
                .xlsx /
                .xls，最多10000行。本批最多交付1000张，超出项目余量或批次上限的行会标记失败。
              </p>
              <p v-if="importFile" class="field-help">
                当前文件：{{
                  importFile.name
                }}。导入仅核对库存，确认交付时重新校验，通过的卡才会划拨；失败行跳过并可下载。
              </p>
              <OrderIccidImportResult
                v-if="importPreview"
                :report="importPreview"
                title="Excel库存核对结果"
                :busy="busy"
              />
            </section>
          </template>
          <p v-if="panel === 'logistics'" class="order-form-intro">
            {{
              batchId
                ? "维护当前交付批次的配送与收货信息。"
                : "维护整单配送信息，具体发货以各交付批次为准。"
            }}
          </p>
          <fieldset class="form-grid order-logistics" :disabled="busy">
            <legend>
              本{{ panel === "ship" || batchId ? "批" : "单" }}配送信息
            </legend>
            <label class="field span-2"
              >配送方式<select v-model="form.delivery_method">
                <option>自提</option>
                <option>商家邮寄</option>
              </select></label
            >
            <template v-if="form.delivery_method === '商家邮寄'"
              ><label class="field span-2"
                >已维护收货地址<select @change="useAddress">
                  <option value="">选择地址以填充</option>
                  <option
                    v-for="a in options.addresses"
                    :key="a.id"
                    :value="a.id"
                  >
                    {{ a.receiver_name }} · {{ a.region }}
                    {{ a.detail_address }}
                  </option>
                </select></label
              ><label class="field"
                >快递公司<input
                  v-model="form.express_company"
                  maxlength="100"
                  placeholder="例如：顺丰速运"
                  :required="panel === 'ship' || !!batchId" /></label
              ><label class="field"
                >快递单号<input
                  v-model="form.tracking_no"
                  maxlength="100"
                  :required="panel === 'ship' || !!batchId" /></label
              ><label class="field"
                >收货人<input
                  v-model="form.receiver_name"
                  maxlength="100"
                  :required="panel === 'ship' || !!batchId" /></label
              ><label class="field"
                >联系电话<input
                  v-model="form.receiver_phone"
                  maxlength="20"
                  :required="panel === 'ship' || !!batchId" /></label
              ><label class="field span-2"
                >收货地址<textarea
                  v-model="form.delivery_address"
                  maxlength="700"
                  :required="panel === 'ship' || !!batchId"
                /></label></template
            ><label class="field span-2"
              >物流备注<textarea
                v-model="form.remarks"
                maxlength="500"
                rows="3"
                placeholder="填写配送说明或自提安排（选填）"
              />
            </label>
          </fieldset>
          <p v-if="panel === 'ship'" class="field-help">
            提交后建立客户卡片归属并扣减库存，部分交付自动保留下一批项目。整单完成时同步处理资金；资金校验失败时本批全部回滚。
          </p>
        </form>
      </template>
      <template v-else-if="panel === 'cards'"
        ><p>共 {{ cardsTotal }} 张</p>
        <CardPeriodEdit v-if="canEditDeliveryDates" :iccids="deliverySelection" :disabled="loading"
          @changed="async (message) => { await loadCards(); notice = message; }" />
        <div class="list-table table-wrap">
          <ColumnTable list-key="OrderWorkbench-4">
            <thead>
              <tr>
                <th v-if="canEditDeliveryDates">选择</th>
                <th>ICCID</th>
                <th class="field-state">交付状态</th>
                <th class="field-state">客户开通时间</th>
                <th class="field-state">客户周期结束时间</th>
                <th class="field-state">交付时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="c in cards" :key="c.id">
                <td v-if="canEditDeliveryDates"><input v-if="c.status === '成功'" v-model="deliverySelection" :value="c.iccid"
                  type="checkbox" :aria-label="`选择 ${c.iccid}`" /></td>
                <td>{{ c.iccid }}</td>
                <td><StatusBadge :value="c.status" /></td>
                <td>{{ date(c.customer_open_card_date) }}</td>
                <td>{{ date(c.expire_time) }}</td>
                <td>{{ date(c.created_at) }}</td>
              </tr>
            </tbody>
          </ColumnTable>
        </div>
        <div class="order-pagination">
          <button
            class="button"
            :disabled="cardsPage <= 1 || loading"
            @click="
              cardsPage--;
              loadCards();
            "
          >
            上一页</button
          ><span
            >{{ cardsPage }} /
            {{ Math.max(1, Math.ceil(cardsTotal / 20)) }}</span
          ><button
            class="button"
            :disabled="cardsPage * 20 >= cardsTotal || loading"
            @click="
              cardsPage++;
              loadCards();
            "
          >
            下一页
          </button>
        </div></template
      >
      <template v-else-if="panel === 'funds'">
        <p>
          确认订单金额 ¥{{
            money(order?.total_amount)
          }}，付款请在销售订单列表操作。
        </p>
      </template>
      <template v-else-if="panel === 'item-detail'">
        <dl
          v-if="order?.items?.find((item: Row) => Number(item.id) === itemId)"
          class="detail-grid"
        >
          <div>
            <dt>商品名称</dt>
            <dd>
              {{ order.items.find((item: Row) => Number(item.id) === itemId)?.product_name }}
            </dd>
          </div>
          <div>
            <dt>数量</dt>
            <dd>
              {{ order.items.find((item: Row) => Number(item.id) === itemId)?.quantity }}
            </dd>
          </div>
        </dl>
      </template>
      <template v-else-if="panel === 'delete'"
        ><p>
          删除这条商品明细后会重算订单金额，并清除项目审批。金额变更后需要重新核对付款情况。
        </p>
      </template>
    </template>
  </Modal>
  <Modal warning
    :open="!!refundAction"
    title="确认线下退款"
    :busy="busy"
    @close="refundAction = null"
  >
    <template #footer>
      <template v-if="refundAction">
        <div class="form-actions">
          <button class="button modal-dismiss" @click="refundAction = null">取消</button
          ><button
            class="button warning-confirm"
            :disabled="!refundChecked || busy"
            @click="
              mutate(refundAction.path, refundAction.method, {
                ...refundAction.body,
                refund_confirmed: true,
              });
              refundAction = null;
            "
          >
            确认并继续
          </button>
        </div>
      </template>
    </template>
    <template #default>
      <template v-if="refundAction">
        <p>
          已确认收款：¥{{ money(order?.confirmed_amount || 0) }}；应退金额：¥{{
            refundAction.amount
          }}。
        </p>
        <label
          ><input type="checkbox" v-model="refundChecked" /> 已线下退款</label
        >
      </template>
    </template>
  </Modal>
</template>
<style scoped>
.fulfillment-dialog :deep(header) {
  position: sticky;
  top: 0;
  z-index: 2;
  background: white;
}
.field-help {
  color: #64748b;
  font-size: 13px;
  line-height: 1.7;
}
.form-error {
  padding: 10px 12px;
  border-radius: 6px;
  background: #fff1f2;
  color: #b91c1c;
}
.notice {
  padding: 10px 12px;
  border-radius: 6px;
  background: #ecfdf5;
  color: #047857;
}

.order-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 22px;
  padding: 14px;
  background: #f7f8fb;
  border-radius: 8px;
}
.order-section-title {
  display: flex;
  gap: 12px;
  align-items: center;
  justify-content: space-between;
  margin: 22px 0 12px;
}
.order-section-title h3 {
  margin: 0;
}
.order-secondary {
  display: block;
  color: #6b7280;
  font-size: 12px;
  margin-top: 4px;
}
.order-project {
  border: 1px solid #e5e7eb;
  padding: 14px;
  border-radius: 8px;
  margin: 12px 0;
}
.order-project h4 {
  margin: 0 0 12px;
  font-size: 14px;
}
.order-project-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 0;
  border-top: 1px solid #eef0f4;
}
.order-pagination {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: 12px;
  margin: 12px 0;
}
.order-logistics {
  border: 1px solid #e1e9ec;
  padding: 20px;
  margin: 20px 0 0;
  min-width: 0;
  border-radius: 12px;
}
.order-logistics legend {
  padding: 0 8px;
  font-size: 14px;
  font-weight: 600;
}
.span-2 {
  grid-column: 1 / -1;
}
.order-form-intro {
  margin: 0 0 20px;
  color: #718087;
  font-size: 13px;
  line-height: 1.7;
}
.order-form-content {
  display: grid;
  gap: 16px;
  min-width: 0;
  padding: 0;
  margin: 0;
  border: 0;
}
.order-form-section {
  padding: 20px;
  border: 1px solid #e1e9ec;
  border-radius: 12px;
}
.order-form-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 6px 12px;
  margin-bottom: 18px;
}
.order-form-heading h3,
.order-form-heading h4 {
  margin: 0;
  color: #263b41;
  font-size: 14px;
  font-weight: 600;
}
.order-form-heading > span {
  color: #718087;
  font-size: 12px;
  line-height: 1.6;
}
.fulfillment-form .form-grid {
  gap: 18px 22px;
}
.fulfillment-form .field {
  min-width: 0;
  margin: 0;
}
.fulfillment-form .field > input,
.fulfillment-form .field > select {
  min-height: 42px;
}
.fulfillment-form .field > textarea {
  min-height: 80px;
  line-height: 1.6;
}
.fulfillment-form input:disabled,
.fulfillment-form select:disabled {
  background: #f2f5f6;
  color: #829197;
  cursor: not-allowed;
}
.pool-field-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  min-height: 18px;
}
.pool-field-heading .text-button {
  padding: 0;
  font-size: 12px;
}
.pool-explanation {
  margin: -4px 0 0;
}
.pool-create {
  min-width: 0;
  padding: 18px;
  background: #f3fbf8;
  border: 1px solid #cce9e3;
  border-radius: 10px;
}
.pool-create-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 10px;
}
.order-form-note {
  margin: 18px 0 0;
  padding: 12px 14px;
  background: #f5f8fa;
  border-radius: 8px;
  color: #64748b;
  font-size: 12px;
  line-height: 1.8;
}
.order-form-actions {
  position: sticky;
  bottom: -24px;
  z-index: 1;
  margin-top: 22px;
  margin-bottom: -24px;
  padding: 18px 0 24px;
  border-top: 1px solid #e9eff1;
  background: white;
  box-shadow: 0 -8px 18px #ffffffed;
}
@media (max-width: 640px) {
  .fulfillment-form .form-grid {
    grid-template-columns: minmax(0, 1fr);
  }
  .order-form-section,
  .order-logistics,
  .pool-create {
    padding: 16px;
  }
  .order-form-actions {
    bottom: -20px;
    margin-bottom: -20px;
    padding-bottom: 20px;
    flex-wrap: wrap;
  }
  .order-form-actions .button {
    flex: 1;
  }
}
</style>
