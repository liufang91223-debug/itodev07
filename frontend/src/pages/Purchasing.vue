<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useRoute } from "vue-router";
import {
  Package,
  Plus,
  Search,
  ShoppingCart,
  MapPin,
  RefreshCw,
} from "lucide-vue-next";
import { billingRuleLabel } from "../utils/billingRule";
import { ApiError, money, request, type Row } from "../api/http";
import { useSession } from "../stores/session";
import { resources } from "../resources";
import Modal from "../components/Modal.vue";
import DeleteConfirmation from "../components/DeleteConfirmation.vue";

const session = useSession(),
  route = useRoute();
const key = String(route.params.resource),
  config = resources[key]!;
const rows = ref<Row[]>([]),
  addresses = ref<Row[]>([]),
  regions = ref<Row[]>([]),
  total = ref(0),
  page = ref(1),
  keyword = ref("");
const busy = ref(false),
  saving = ref(false),
  error = ref(""),
  notice = ref(route.query.added === "1" && key === "products" ? "已加入购物车，可以继续选购或前往结算。" : ""),
  formError = ref("");
const regionError = ref(""), regionBusy = ref(false);
async function loadRegions() {
  if (regionBusy.value) return;
  regionBusy.value = true;
  regionError.value = "";
  try {
    const result = await request("/regions");
    if (!Array.isArray(result.data?.items) || !result.data.items.length)
      throw new Error("系统省市区字典为空，请联系管理员检查数据库初始化");
    regions.value = result.data.items;
  } catch (e) {
    regionError.value = `省市区加载失败：${(e as Error).message}`;
  } finally {
    regionBusy.value = false;
  }
}
const quote = ref<Row | null>(null),
  quoteError = ref("");
const finance = computed(() => Number(session.user?.agent_level) === 1);
const accessible = computed(() => session.actor === "client");
const model = ref<Row>({}),
  editing = ref(false),
  editId = ref<number | null>(null);
let version = 0;
onBeforeUnmount(() => {
  version++;
});
const pendingKey = `iot_checkout_${session.user?.id}`;
const pending = ref<Row | null>(null);
try {
  const stored = JSON.parse(sessionStorage.getItem(pendingKey) || "null");
  if (
    stored &&
    /^[a-zA-Z0-9_-]{16,64}$/.test(stored.idempotency_key) &&
    ["自提", "商家邮寄"].includes(stored.delivery_method) &&
    [0, 1].includes(stored.auto_deduct) &&
    stored.payment_status === "unpaid" &&
    (stored.remark === null || typeof stored.remark === "string") &&
    (stored.delivery_address_id === null ||
      Number.isSafeInteger(stored.delivery_address_id))
  )
    pending.value = stored;
} catch {
  /* Ignore invalid local recovery data. */
}
const checkoutOpen = ref(false),
  checkout = ref<Row>({
    delivery_method: "商家邮寄",
    delivery_address_id: null,
    auto_deduct: 0,
    payment_status: "unpaid",
    payment_note: "",
    remark: "",
  });

async function load() {
  if (!accessible.value) return;
  const current = ++version;
  busy.value = true;
  error.value = "";
  try {
    const query = new URLSearchParams({
      page: String(page.value),
      size: "20",
      keyword: keyword.value.trim(),
    });
    const result = await request(key === "products" ? `/products?${query}` : `/${key}`);
    if (current !== version) return;
    rows.value =
      key === "products" ? result.items : (result.data as unknown as Row[]);
    total.value = key === "products" ? result.total : rows.value.length;
    if (key === "shopping-cart" && finance.value) {
      quote.value = null;
      quoteError.value = "";
      const [preview, delivery] = await Promise.allSettled([
        request("/shopping-cart/quote"),
        request<Row[]>("/addresses"),
      ]);
      if (current !== version) return;
      if (preview.status === "fulfilled") quote.value = preview.value.data;
      else
        quoteError.value =
          preview.reason instanceof Error
            ? preview.reason.message
            : "无法取得结算金额";
      if (delivery.status === "fulfilled")
        addresses.value = delivery.value.data;
      else quoteError.value ||= "收货地址加载失败，请刷新后再试";
    }
  } catch (e) {
    if (current === version) error.value = (e as Error).message;
  } finally {
    if (current === version) busy.value = false;
  }
}
const cities = computed<Row[]>(
  () =>
    regions.value.find((p) => p.code === model.value.province_code)?.children ||
    [],
);
const districts = computed<Row[]>(
  () =>
    cities.value.find((c) => c.code === model.value.city_code)?.children || [],
);
function editRow(row?: Row) {
  if (key === "addresses" && !regions.value.length) void loadRegions();
  editId.value = row?.id || null;
  formError.value = "";
  model.value =
    key === "addresses"
      ? {
          receiver_name: row?.receiver_name || "",
          phone: row?.phone || "",
          region: row?.region || "",
          province_code: row?.province_code || "",
          city_code: row?.city_code || "",
          district_code: row?.district_code || "",
          zipcode: row?.zipcode || "",
          detail_address: row?.detail_address || "",
          is_default: row?.is_default ? 1 : 0,
        }
      : { quantity: row?.quantity || 1, period_count: row?.period_count || 1 };
  editing.value = true;
}
async function save() {
  saving.value = true;
  formError.value = "";
  try {
    await request(`/${key}${editId.value ? `/${editId.value}` : ""}`, {
      method: editId.value ? "PUT" : "POST",
      body: JSON.stringify(model.value),
    });
    notice.value = "已保存";
    editing.value = false;
    await load();
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
const deleting = ref<Row | null>(null);
const deletionMessage = computed(() => {
  const row = deleting.value;
  if (!row) return "";
  return key === "addresses"
    ? `确认删除收货地址「${row.receiver_name} · ${row.region || ""} ${row.detail_address || ""}」？已被订单引用的地址无法删除。`
    : `确认从购物车删除套餐「${row.product_name || row.name || row.id}」？`;
});
async function remove() {
  if (!deleting.value || saving.value) return;
  saving.value = true;
  formError.value = "";
  try {
    await request(`/${key}/${deleting.value.id}`, { method: "DELETE" });
    deleting.value = null;
    notice.value = "已删除";
    await load();
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
function openCheckout() {
  formError.value = "";
  checkout.value = pending.value
    ? { ...pending.value }
    : {
        delivery_method: "商家邮寄",
        delivery_address_id:
          addresses.value.find((a) => a.is_default)?.id ||
          addresses.value[0]?.id ||
          null,
        auto_deduct: 0,
        payment_status: "unpaid",
        payment_note: "",
        remark: "",
      };
  checkoutOpen.value = true;
}
async function submitCheckout() {
  saving.value = true;
  formError.value = "";
  try {
    if (!pending.value) {
      const bytes = crypto.getRandomValues(new Uint8Array(24));
      const id = Array.from(bytes, (n) => n.toString(16).padStart(2, "0")).join(
        "",
      );
      const payload = {
        ...checkout.value,
        idempotency_key: id,
        delivery_address_id:
          checkout.value.delivery_method === "自提"
            ? null
            : checkout.value.delivery_address_id || null,
        remark: checkout.value.remark.trim() || null,
      };
      // Persist before sending: retry uses precisely the same request after a lost response.
      sessionStorage.setItem(pendingKey, JSON.stringify(payload));
      pending.value = payload;
    }
    const result = await request("/orders/checkout", {
      method: "POST",
      body: JSON.stringify(pending.value),
    });
    sessionStorage.removeItem(pendingKey);
    pending.value = null;
    checkoutOpen.value = false;
    notice.value = `${result.data.idempotent ? "已核对上次订单" : "下单成功"}：${result.data.order_no}。可前往采购订单查看详情。`;
    await load();
  } catch (e) {
    if (e instanceof ApiError && e.status >= 400 && e.status < 500) {
      sessionStorage.removeItem(pendingKey);
      pending.value = null;
    }
    formError.value =
      (e as Error).message +
      (pending.value
        ? " 请使用“核对上次下单”重试，系统会避免重复创建订单。"
        : "");
  } finally {
    saving.value = false;
  }
}
onMounted(() => {
  void load();
  if (key === "addresses") void loadRegions();
});
</script>

<template>
  <section class="purchase-page">
    <div class="page-heading">
      <div>
        <span class="eyebrow">{{ config.group }}</span>
        <h1>{{ config.title }}<span class="heading-dot">.</span></h1>
        <p>{{ config.subtitle }}</p>
      </div>
      <div class="heading-actions">
        <RouterLink
          v-if="key === 'products'"
          class="button primary"
          to="/client/shopping-cart"
          ><ShoppingCart :size="17" />查看购物车</RouterLink
        ><button
          v-if="key === 'addresses'"
          class="button primary"
          @click="editRow()"
        >
          <Plus :size="17" />新增地址</button
        ><button class="button" :disabled="busy" @click="load">
          <RefreshCw :size="16" />刷新
        </button>
      </div>
    </div>
    <div v-if="!accessible" class="panel empty-state">
      请使用客户账号访问此页面。
    </div>
    <template v-else>
      <div v-if="error" class="alert error" role="alert">{{ error }}</div>
      <div v-if="notice" class="alert success" role="status">
        {{ notice
        }}<RouterLink v-if="key === 'shopping-cart'" to="/client/orders"
          >查看订单</RouterLink
        >
      </div>
      <div
        v-if="pending && key === 'shopping-cart'"
        class="alert"
        role="status"
      >
        有一笔下单请求需要核对。核对完成后可继续修改购物车。<button
          class="button primary"
          :disabled="busy"
          @click="openCheckout"
        >
          核对上次下单
        </button>
      </div>
      <form
        v-if="key === 'products'"
        class="panel product-search"
        @submit.prevent="
          page = 1;
          load();
        "
      >
        <div class="search-bar">
          <div class="search-input">
            <Search :size="17" /><input
              v-model="keyword"
              maxlength="100"
              aria-label="搜索套餐名称"
              placeholder="搜索套餐名称…"
            />
          </div>
          <button class="button" :disabled="busy">查询</button>
        </div>
      </form>
      <div v-if="busy" class="panel empty-state">正在加载…</div>
      <div v-else-if="!rows.length" class="panel empty-state">
        <component
          :is="key === 'addresses' ? MapPin : Package"
          :size="38"
        /><strong>{{
          key === "products"
            ? "暂时没有可采购套餐"
            : key === "shopping-cart"
              ? "购物车还是空的"
              : "还没有收货地址"
        }}</strong
        ><span>{{
          key === "products"
            ? "请联系管理员配置客户套餐与价格。"
            : key === "shopping-cart"
              ? "选好套餐后，在这里统一结算。"
              : "添加常用地址，让配送更方便。"
        }}</span
        ><RouterLink
          v-if="key === 'shopping-cart'"
          class="button primary"
          to="/client/products"
          >去选购套餐</RouterLink
        >
      </div>
      <div v-else-if="key === 'products'" class="product-grid">
        <article
          v-for="row in rows"
          :key="row.id"
          class="panel product-card catalog-card"
        >
          <div class="catalog-card-heading">
            <h2>{{ row.name }}</h2>
            <strong v-if="row.unit_price != null" class="catalog-price"
              >¥{{ money(row.unit_price) }}</strong
            >
            <span v-else>价格未配置</span>
          </div>
          <div class="catalog-badges">
            <span v-if="row.carrier_type" class="badge positive">{{
              row.carrier_type
            }}</span>
            <span
              class="badge"
              :class="{ 'catalog-postpaid': row.billing_mode === 'after_pay' }"
            >
              {{ row.billing_mode === "after_pay" ? "后付费" : "预付费" }}
            </span>
            <span class="badge">{{
              row.sharing_type === "shared" ? "流量共享" : "独立套餐"
            }}</span>
          </div>
          <dl class="catalog-facts">
            <div>
              <dt>业务</dt>
              <dd>{{ row.user_business_type || "—" }}</dd>
            </div>
            <div>
              <dt>周期</dt>
              <dd>
                {{
                  row.service_cycle == null ? "—" : `${row.service_cycle} 个月`
                }}
              </dd>
            </div>
            <div>
              <dt>容量</dt>
              <dd>{{ row.package_capacity ?? "—" }} {{ row.capacity_unit }}</dd>
            </div>
            <div>
              <dt>规则</dt>
              <dd>{{ billingRuleLabel(row.billing_rule) }}</dd>
            </div>
            <div>
              <dt>功能费</dt>
              <dd>
                {{
                  row.function_fee == null
                    ? "—"
                    : `¥${money(row.function_fee)} / 周期`
                }}
              </dd>
            </div>
            <div>
              <dt>超额资费</dt>
              <dd>
                {{
                  row.overspeed_fee == null
                    ? "未配置"
                    : `¥${money(row.overspeed_fee)}${row.overspeed_unit ? ` / ${row.overspeed_unit}` : ""}`
                }}
              </dd>
            </div>
          </dl>
          <table
            v-if="row.price_tiers?.length"
            class="catalog-tiers"
            :aria-label="`${row.name}价格档位`"
          >
            <thead>
              <tr>
                <th scope="col">采购周期</th>
                <th scope="col">套餐价格</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(tier, index) in row.price_tiers" :key="index">
                <td>{{ tier.period_count }} 周期</td>
                <td>¥{{ money(tier.price) }}</td>
              </tr>
            </tbody>
          </table>
          <RouterLink class="button primary" :to="`/client/products/${row.id}`">
            <Plus :size="17" />选规格与采购数量
          </RouterLink>
        </article>
      </div>
      <div v-else-if="key === 'addresses'" class="product-grid">
        <article
          v-for="row in rows"
          :key="row.id"
          class="panel product-card address-card"
        >
          <div class="product-card-top">
            <h2>{{ row.receiver_name }}</h2>
            <span v-if="row.is_default" class="badge positive">默认地址</span>
          </div>
          <strong>{{ row.phone }}</strong>
          <p>{{ row.region }} {{ row.detail_address }}</p>
          <p v-if="row.zipcode">邮编 {{ row.zipcode }}</p>
          <div class="row-actions">
            <button class="text-button" @click="editRow(row)">编辑</button
            ><button
              class="text-button danger-text"
              @click="
                deleting = row;
                formError = '';
              "
            >
              删除
            </button>
          </div>
        </article>
      </div>
      <template v-else
        ><section class="panel data-panel">
          <div class="list-table table-wrap">
            <ColumnTable list-key="Purchasing-1">
              <thead>
                <tr>
                  <th class="field-basic">套餐与卡片规格</th>
                  <th class="field-basic">数量</th>
                  <th class="field-state">周期</th>
                  <th class="field-finance">套餐价格快照</th>
                  <th class="table-actions-heading">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in rows" :key="row.id">
                  <td>
                    <strong>{{ row.product_name }}</strong
                    ><small class="cell-subtext"
                      >{{ row.card_material }} · {{ row.card_size }}</small
                    >
                    <small v-if="row.sharing_type === 'shared'" class="cell-subtext">
                      流量共享 · {{ row.pool_name || "流量池不可用" }}
                    </small>
                    <small v-if="row.remark" class="cell-subtext">{{ row.remark }}</small>
                  </td>
                  <td>{{ row.quantity }}</td>
                  <td>
                    {{
                      row.billing_mode === "after_pay" ? "后付费" : "预付费"
                    }}
                    <small class="cell-subtext">{{ row.period_count }} 周期</small>
                  </td>
                  <td class="amount">¥{{ money(row.unit_price) }}</td>
                  <td class="table-actions">
                    <div class="row-actions">
                      <button
                        class="text-button"
                        :disabled="!!pending"
                        @click="editRow(row)"
                      >
                        修改</button
                      ><button
                        class="text-button danger-text"
                        :disabled="!!pending"
                        @click="
                          deleting = row;
                          formError = '';
                        "
                      >
                        移除
                      </button>
                    </div>
                  </td>
                </tr>
              </tbody>
            </ColumnTable>
          </div>
        </section>
        <section v-if="finance" class="panel checkout-summary">
          <div>
            <h2>结算明细</h2>
            <p>价格包含套餐费、卡板费与功能费，金额以服务端结算为准。</p>
          </div>
          <div v-if="quoteError" class="alert error" role="alert">
            {{ quoteError }}
          </div>
          <div v-if="quote" class="list-table table-wrap">
            <ColumnTable list-key="Purchasing-2">
              <thead>
                <tr>
                  <th class="field-basic">套餐</th>
                  <th class="field-finance">套餐费</th>
                  <th class="field-finance">卡板费</th>
                  <th class="field-finance">功能费</th>
                  <th class="field-finance">小计</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in quote.items" :key="item.cart_id">
                  <td>{{ item.product_name }}</td>
                  <td>¥{{ money(item.package_fee) }}</td>
                  <td>¥{{ money(item.card_fee) }}</td>
                  <td>¥{{ money(item.function_fee_total) }}</td>
                  <td class="amount">¥{{ money(item.subtotal) }}</td>
                </tr>
              </tbody>
            </ColumnTable>
          </div>
          <div class="checkout-total">
            <span
              >共 {{ quote?.total_quantity || 0 }} 张卡
              <strong>¥{{ money(quote?.total_amount) }}</strong></span
            ><button
              class="button primary"
              :disabled="busy || (!pending && (!quote || !!quoteError))"
              @click="openCheckout"
            >
              {{ pending ? "核对上次下单" : "确认采购" }}
            </button>
          </div>
          <p v-if="quote">
            支付状态由人工确认，未支付也可下单及交付。订单不冻结金额，付款后可补录确认。
          </p>
        </section>
        <div v-else class="alert">
          当前账号无独立财务结算权限，请由一级客户完成采购。
        </div>
      </template>
      <div v-if="key === 'products' && total > 20" class="pagination">
        <button
          class="button"
          :disabled="page <= 1 || busy"
          @click="
            page--;
            load();
          "
        >
          上一页</button
        ><span>第 {{ page }} 页</span
        ><button
          class="button"
          :disabled="page * 20 >= total || busy"
          @click="
            page++;
            load();
          "
        >
          下一页
        </button>
      </div>
    </template>
    <Modal configuration
      :open="editing"
      :title="key === 'addresses' ? `${editId ? '编辑' : '新增'}收货地址` : '调整采购数量'"
      :busy="saving"
      wide
      @close="editing = false"
    >
      <template #actions="{ formId }">
        <div class="form-actions">
          <button
            type="button"
            class="button modal-dismiss"
            :disabled="saving"
            @click="editing = false"
            :form="`${formId}-1`"
          >
            取消</button
          ><button
            class="button primary"
            :disabled="saving"
            :form="`${formId}-1`"
          >
            {{ saving ? "正在保存…" : "保存" }}
          </button>
        </div>
      </template>
      <template #default="{ formId }">
        <form @submit.prevent="save" :id="`${formId}-1`">
          <div class="form-grid">
            <template v-if="key === 'addresses'"
              ><label class="field"
                ><span>收件人 *</span
                ><input
                  v-model="model.receiver_name"
                  required
                  maxlength="100"
                  :disabled="saving" /></label
              ><label class="field"
                ><span>联系电话 *</span
                ><input
                  v-model="model.phone"
                  required
                  maxlength="20"
                  :disabled="saving" /></label
              ><label class="field full-width"
                ><span>所在地区 *</span>
                <div v-if="regionError" class="alert error" role="alert">
                  {{ regionError }}
                  <button
                    type="button"
                    class="text-button"
                    :disabled="regionBusy"
                    @click="loadRegions"
                  >
                    重试
                  </button>
                </div>
                <small v-if="regionBusy">正在加载省市区…</small>
                <div class="contact-region-selects">
                  <select
                    v-model="model.province_code"
                    required
                    :disabled="saving"
                    aria-label="省份"
                    @change="
                      model.city_code = '';
                      model.district_code = '';
                    "
                  >
                    <option value="" disabled>请选择省份</option>
                    <option v-for="p in regions" :key="p.code" :value="p.code">
                      {{ p.name }}
                    </option>
                  </select>
                  <select
                    v-model="model.city_code"
                    required
                    :disabled="saving || !model.province_code"
                    aria-label="城市"
                    @change="model.district_code = ''"
                  >
                    <option value="" disabled>请选择城市</option>
                    <option v-for="c in cities" :key="c.code" :value="c.code">
                      {{ c.name }}
                    </option>
                  </select>
                  <select
                    v-model="model.district_code"
                    required
                    :disabled="saving || !model.city_code"
                    aria-label="区县"
                  >
                    <option value="" disabled>请选择区县</option>
                    <option v-for="d in districts" :key="d.code" :value="d.code">
                      {{ d.name }}
                    </option>
                  </select>
                </div>
                <small v-if="editId && model.region && !model.province_code"
                  >原地区：{{ model.region }}，请重新选择省市区。</small
                ></label
              ><label class="field full-width"
                ><span>详细地址 *</span
                ><textarea
                  v-model="model.detail_address"
                  required
                  maxlength="500"
                  rows="3"
                  :disabled="saving"
                /></label
              ><label class="field"
                ><span>邮政编码</span
                ><input
                  v-model="model.zipcode"
                  maxlength="20"
                  :disabled="saving" /></label
              ><label class="field"
                ><span>默认地址</span
                ><select v-model="model.is_default" :disabled="saving">
                  <option :value="0">否</option>
                  <option :value="1">是</option>
                </select></label
              ></template
            >
            <template v-else
              ><label class="field"
                ><span>采购数量 *</span
                ><input
                  v-model.number="model.quantity"
                  type="number"
                  min="1"
                  max="999999"
                  step="1"
                  required
                  :disabled="saving" /></label
              ><label class="field"
                ><span>采购周期数 *</span
                ><input
                  v-model.number="model.period_count"
                  type="number"
                  min="1"
                  max="999"
                  step="1"
                  required
                  :disabled="saving"
                /></label
            ></template>
          </div>
          <div v-if="formError" class="alert error" role="alert">
            {{ formError }}
          </div>
        </form>
      </template>
    </Modal>
    <DeleteConfirmation
      :open="!!deleting"
      :message="deletionMessage"
      :busy="saving"
      :error="formError"
      @close="deleting = null"
      @confirm="remove"
    />
    <Modal
      :open="checkoutOpen"
      :title="pending ? '核对上次下单' : '确认采购订单'"
      :busy="saving"
      @close="checkoutOpen = false"
    >
      <template #actions="{ formId }">
        <div class="form-actions">
          <button
            type="button"
            class="button"
            :disabled="saving"
            @click="checkoutOpen = false"
            :form="`${formId}-1`"
          >
            稍后处理</button
          ><button
            class="button primary"
            :disabled="saving"
            :form="`${formId}-1`"
          >
            {{ saving ? "正在处理…" : pending ? "核对上次下单" : "提交订单" }}
          </button>
        </div>
      </template>
      <template #default="{ formId }"
        ><form @submit.prevent="submitCheckout" :id="`${formId}-1`">
          <p>
            {{
              pending
                ? "将核对上次请求的结果，已成功的订单不会重复创建。"
                : "提交后生成待审核订单，请确认配送信息。"
            }}
          </p>
          <div class="form-grid single">
            <label class="field"
              ><span>配送方式 *</span
              ><select
                v-model="checkout.delivery_method"
                :disabled="saving || !!pending"
              >
                <option>商家邮寄</option>
                <option>自提</option>
              </select></label
            ><label v-if="checkout.delivery_method === '商家邮寄'" class="field"
              ><span>收货地址 *</span
              ><select
                v-model="checkout.delivery_address_id"
                required
                :disabled="saving || !!pending"
              >
                <option :value="null" disabled>请选择收货地址</option>
                <option v-for="a in addresses" :key="a.id" :value="a.id">
                  {{ a.receiver_name }} · {{ a.region }} {{ a.detail_address }}
                </option></select
              ><RouterLink
                v-if="!addresses.length && !pending"
                to="/client/addresses"
                >先添加收货地址</RouterLink
              ></label
            ><label class="field"
              ><span>订单备注</span
              ><textarea
                v-model="checkout.remark"
                maxlength="500"
                rows="3"
                :disabled="saving || !!pending"
              />
            </label>
          </div>
          <p class="field-help">
            订单提交后可填写线下付款信息，由管理端核实确认。
          </p>
          <div v-if="formError" class="alert error" role="alert">
            {{ formError }}
          </div>
        </form>
      </template>
    </Modal>
  </section>
</template>

<style scoped>
.catalog-card {
  min-width: 0;
  background: linear-gradient(150deg, #e5f4f2, #f6fbfa 72%);
  border: 1px solid #bcded9;
  box-shadow: 0 3px 10px rgb(28 93 86 / 8%);
  gap: 14px;
  padding: 20px;
}
.catalog-card-heading,
.catalog-badges {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 8px;
}
.catalog-card-heading {
  justify-content: space-between;
}
.catalog-card-heading h2 {
  min-width: 0;
  flex: 1 1 150px;
}
.catalog-price {
  color: var(--primary, #087e76);
  font-size: 22px;
}
.catalog-badges .catalog-postpaid {
  background: #fff3dc;
  color: #83500b;
}
.catalog-facts {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px 12px;
  margin: 0;
  font-size: 13px;
}
.catalog-facts dt {
  color: var(--text-secondary, #526772);
}
.catalog-facts dd {
  margin: 2px 0 0;
  overflow-wrap: anywhere;
}
.catalog-tiers {
  width: 100%;
  background: #fff;
  border: 1px solid #dce9ea;
  border-spacing: 0;
  border-radius: 10px;
  overflow: hidden;
  font-size: 13px;
}
.catalog-tiers th,
.catalog-tiers td {
  padding: 7px 10px;
  text-align: left;
}
.catalog-tiers th {
  background: #eef7f7;
}
.catalog-tiers th:last-child,
.catalog-tiers td:last-child {
  text-align: right;
}
.catalog-tiers td {
  border-top: 1px solid #e5eeee;
}
.catalog-card > .button {
  margin-top: auto;
}
</style>
