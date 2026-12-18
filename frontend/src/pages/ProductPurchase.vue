<script setup lang="ts">
import { trackWorkspaceEdit } from "../layouts/workspacePages";
import { computed, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ArrowLeft, ShoppingCart } from "lucide-vue-next";
import { billingRuleLabel } from "../utils/billingRule";
import { money, request, type Row } from "../api/http";

const route = useRoute(),
  router = useRouter();
const product = ref<Row | null>(null);
const loading = ref(false),
  saving = ref(false);
const loadError = ref(""),
  saveError = ref("");
const form = ref({
  card_material: "",
  card_size: "",
  quantity: 1,
  period_count: 1,
  sharing_type: "non_shared",
  agent_pool_id: null as number | string | null,
  remark: "",
});
const creatingPool = ref(false),
  newPoolName = ref(""),
  poolBusy = ref(false);
async function createPool() {
  const activeProduct = product.value;
  if (!activeProduct || !newPoolName.value.trim() || poolBusy.value) return;
  poolBusy.value = true;
  saveError.value = "";
  try {
    const result = await request(`/products/${activeProduct.id}/pools`, {
      method: "POST",
      body: JSON.stringify({ name: newPoolName.value.trim() }),
    });
    if (product.value !== activeProduct) return;
    activeProduct.pools = [...pools.value, result.data];
    form.value.agent_pool_id = result.data.id;
    newPoolName.value = "";
    creatingPool.value = false;
  } catch (e) {
    saveError.value = (e as Error).message;
  } finally {
    poolBusy.value = false;
  }
}
const postpaid = computed(() => product.value?.billing_mode === "after_pay");
const pools = computed<Row[]>(() => product.value?.pools ?? []);
const poolSelected = computed(
  () =>
    form.value.sharing_type !== "shared" ||
    pools.value.some((pool) => pool.id === form.value.agent_pool_id),
);
const materials = computed(() =>
  Object.entries<string[]>(product.value?.materials ?? {}).map(
    ([name, sizes]) => {
      const cardPrice = (product.value?.card_prices as Row[] | undefined)?.find(
        (row) => row.card_type_name === name,
      );
      return {
        name,
        sizes,
        enabled:
          sizes.length > 0 &&
          (!cardPrice ||
            cardPrice.is_enabled === true ||
            cardPrice.is_enabled === 1),
        price: Number(cardPrice?.distributor_price ?? 0),
      };
    },
  ),
);
const selectedMaterial = computed(() =>
  materials.value.find(
    (material) => material.name === form.value.card_material,
  ),
);
watch(selectedMaterial, (material) => {
  const sizes = material?.sizes ?? [];
  if (!sizes.includes(form.value.card_size))
    form.value.card_size = sizes[0] ?? "";
});

async function load() {
  loading.value = true;
  loadError.value = "";
  try {
    product.value = (await request(`/products/${route.params.productId}`)).data;
    const available = materials.value.filter((material) => material.enabled);
    form.value.card_material =
      (
        available.find((material) => material.name === "普通插拔卡") ??
        available[0]
      )?.name ?? "";
    form.value.agent_pool_id = null;
    form.value.sharing_type =
      product.value?.sharing_type === "shared" ? "shared" : "non_shared";
  } catch (e) {
    loadError.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
}
onMounted(load);

const fees = computed(() => {
  const { quantity, period_count: period } = form.value;
  if (
    !selectedMaterial.value?.enabled ||
    !Number.isInteger(quantity) ||
    quantity < 1 ||
    quantity > 999999 ||
    !Number.isInteger(period) ||
    period < 1 ||
    period > 999
  )
    return null;
  // Match checkout: postpaid bills package and function fees later; prepaid function fees are per order line.
  const chargedPeriods = postpaid.value ? 0 : period;
  const packageFee =
    Math.round(Number(product.value?.unit_price) * 100) *
    chargedPeriods *
    quantity;
  const cardFee = Math.round(selectedMaterial.value.price * 100) * quantity;
  const functionFee =
    Math.round(Number(product.value?.function_fee) * 100) * chargedPeriods;
  return [
    packageFee,
    cardFee,
    functionFee,
    packageFee + cardFee + functionFee,
  ].map((cents) => cents / 100);
});

const purchaseEdited = ref(false);
trackWorkspaceEdit(purchaseEdited);

async function addToCart() {
  if (!fees.value || !poolSelected.value || saving.value) return;
  saving.value = true;
  saveError.value = "";
  try {
    await request("/shopping-cart", {
      method: "POST",
      body: JSON.stringify({
        ...form.value,
        agent_product_id: product.value?.id,
        period_count: postpaid.value ? 1 : form.value.period_count,
        agent_pool_id:
          form.value.sharing_type === "shared"
            ? form.value.agent_pool_id
            : null,
      }),
    });
    purchaseEdited.value = false;
    await router.replace({ path: "/client/products", query: { added: "1" } });
  } catch (e) {
    saveError.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <section class="product-purchase">
    <nav class="purchase-nav" aria-label="套餐选购">
      <RouterLink class="button" to="/client/products"
        ><ArrowLeft :size="17" />返回套餐列表</RouterLink
      >
      <RouterLink class="button" to="/client/shopping-cart"
        ><ShoppingCart :size="17" />查看购物车</RouterLink
      >
    </nav>
    <div v-if="loading" class="panel empty-state" role="status">
      正在加载套餐…
    </div>
    <div v-else-if="loadError" class="alert error" role="alert">
      {{ loadError }}
      <button class="button" type="button" @click="load">重试</button>
    </div>
    <template v-else-if="product">
      <header class="purchase-hero">
        <div>
          <h1>{{ product.name }}</h1>
          <p>
            {{ product.carrier_type }} · {{ postpaid ? "后付费" : "预付费" }} ·
            {{ product.user_business_type }}
          </p>
        </div>
        <div class="hero-capacity">
          <span>套餐容量</span>
          <strong
            >{{ product.package_capacity }}
            <small>{{ product.capacity_unit }}</small></strong
          >
        </div>
      </header>
      <section class="panel purchase-section" aria-labelledby="purchase-info">
        <h2 id="purchase-info">套餐信息</h2>
        <dl class="purchase-details">
          <div>
            <dt>流量属性</dt>
            <dd>{{ product.traffic_property || "—" }}</dd>
          </div>
          <div>
            <dt>基础服务周期</dt>
            <dd>{{ product.service_cycle }} 个月</dd>
          </div>
          <div>
            <dt>计费规则</dt>
            <dd>{{ billingRuleLabel(product.billing_rule) }}</dd>
          </div>
          <div>
            <dt>套餐共享类型</dt>
            <dd>
              {{ product.sharing_type === "shared" ? "流量共享" : "非共享" }}
            </dd>
          </div>
          <div>
            <dt>语音功能</dt>
            <dd>
              {{
                product.is_has_voice_function == null
                  ? "—"
                  : product.is_has_voice_function
                    ? "有"
                    : "无"
              }}
            </dd>
          </div>
        </dl>
        <div class="purchase-rates">
          <div>
            <span>套餐档位</span
            ><strong>{{ product.tier_period_count }} 周期</strong>
          </div>
          <div>
            <span>套餐单价</span
            ><strong>¥{{ money(product.unit_price) }}</strong>
          </div>
          <div>
            <span>功能费</span
            ><strong
              >¥{{ money(product.function_fee) }} <small>/ 周期</small></strong
            >
          </div>
          <div>
            <span>超额资费</span>
            <strong v-if="product.overspeed_fee != null">
              ¥{{ money(product.overspeed_fee) }}
              <small v-if="product.overspeed_unit"
                >/ {{ product.overspeed_unit }}</small
              >
            </strong>
            <strong v-else>未配置</strong>
          </div>
        </div>
      </section>

      <form
        aria-label="采购信息"
        class="purchase-form"
        @input="purchaseEdited = true"
        @change="purchaseEdited = true"
        @submit.prevent="addToCart"
      >
        <section
          class="panel purchase-section"
          aria-labelledby="purchase-options"
        >
          <h2 id="purchase-options">采购信息</h2>
          <fieldset :disabled="saving">
            <legend>卡片材质</legend>
            <div class="material-grid">
              <label
                v-for="material in materials"
                :key="material.name"
                class="material-option"
              >
                <input
                  v-model="form.card_material"
                  type="radio"
                  name="card_material"
                  :value="material.name"
                  :disabled="!material.enabled"
                  required
                />
                <span>
                  <strong>{{ material.name }}</strong>
                  <small v-if="material.enabled"
                    >¥{{ money(material.price) }} / 张</small
                  >
                  <small v-else>暂不可选</small>
                </span>
              </label>
            </div>
            <p
              v-if="!materials.some((material) => material.enabled)"
              class="alert error"
              role="alert"
            >
              当前套餐没有可选的卡片材质。
            </p>
          </fieldset>
          <fieldset v-if="selectedMaterial" :disabled="saving">
            <legend>卡片尺寸</legend>
            <div class="size-options">
              <label
                v-for="size in selectedMaterial.sizes"
                :key="size"
                class="size-option"
              >
                <input
                  v-model="form.card_size"
                  type="radio"
                  name="card_size"
                  :value="size"
                  required
                />
                {{ size }}
              </label>
            </div>
          </fieldset>
          <div class="form-grid purchase-inputs">
            <label class="field">
              <span>采购周期数</span>
              <input
                v-model.number="form.period_count"
                type="number"
                min="1"
                max="999"
                required
                :disabled="saving"
                :readonly="postpaid"
              />
              <small v-if="postpaid">后付费套餐固定为 1 个周期。</small>
            </label>
            <label class="field">
              <span>采购数量</span>
              <input
                v-model.number="form.quantity"
                type="number"
                min="1"
                max="999999"
                required
                :disabled="saving"
              />
            </label>
            <label class="field">
              <span>共享类型</span>
              <select
                v-model="form.sharing_type"
                :disabled="saving || product.sharing_type === 'shared'"
              >
                <option value="non_shared">独立卡片</option>
                <option value="shared">流量共享</option>
              </select>
            </label>
            <label v-if="form.sharing_type === 'shared'" class="field">
              <span id="purchase-pool-label">客户流量池</span>
              <select
                v-model="form.agent_pool_id"
                aria-labelledby="purchase-pool-label"
                required
                :disabled="saving || !pools.length"
              >
                <option :value="null" disabled>请选择流量池</option>
                <option v-for="pool in pools" :key="pool.id" :value="pool.id">
                  {{ pool.name }}
                </option>
              </select>
              <small v-if="!pools.length">当前套餐没有可用的客户流量池。</small>
            </label>
            <div v-if="form.sharing_type === 'shared'" class="field">
              <button
                v-if="!creatingPool"
                class="button"
                type="button"
                :disabled="saving"
                @click="creatingPool = true"
              >
                新建客户流量池
              </button>
              <template v-else>
                <label for="new-pool-name">流量池名称</label>
                <input
                  id="new-pool-name"
                  v-model="newPoolName"
                  maxlength="50"
                  :disabled="poolBusy"
                  @keydown.enter.prevent="createPool"
                />
                <div class="toolbar">
                  <button
                    class="button primary"
                    type="button"
                    :disabled="poolBusy || !newPoolName.trim()"
                    @click="createPool"
                  >
                    创建
                  </button>
                  <button
                    class="button"
                    type="button"
                    :disabled="poolBusy"
                    @click="creatingPool = false"
                  >
                    取消
                  </button>
                </div>
              </template>
            </div>
            <label class="field full-width">
              <span>备注</span>
              <textarea
                v-model="form.remark"
                maxlength="200"
                rows="3"
                :disabled="saving"
              />
              <small class="remark-count">{{ form.remark.length }} / 200</small>
            </label>
          </div>
        </section>

        <section
          class="panel purchase-section purchase-summary"
          aria-labelledby="purchase-fees"
        >
          <h2 id="purchase-fees">费用预估</h2>
          <dl class="fee-grid" aria-live="polite">
            <div
              v-for="(label, index) in [
                '套餐费用',
                '卡板费用',
                '功能费用',
                '本次采购小计',
              ]"
              :key="label"
              :class="{ 'fee-total': index === 3 }"
            >
              <dt>{{ label }}</dt>
              <dd>{{ fees ? `¥${money(fees[index])}` : "—" }}</dd>
            </div>
          </dl>
          <p v-if="postpaid" class="checkout-hint">
            后付费套餐的套餐费用和功能费用在后续账单结算。
          </p>
          <p class="checkout-hint">实际金额以购物车结算明细为准。</p>
          <div v-if="saveError" class="alert error" role="alert">
            {{ saveError }}
          </div>
          <div class="purchase-submit">
            <button
              class="button primary"
              :disabled="saving || !fees || !poolSelected"
            >
              <ShoppingCart :size="18" />{{
                saving ? "正在加入…" : "加入购物车"
              }}
            </button>
          </div>
        </section>
      </form>
    </template>
  </section>
</template>

<style scoped>
.product-purchase {
  width: min(100%, 1040px);
  margin-inline: auto;
  display: grid;
  gap: 18px;
}
.purchase-nav {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}
.purchase-hero {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: clamp(20px, 4vw, 34px);
  border-radius: 18px;
  color: #fff;
  background: linear-gradient(115deg, #104354, #087e78);
}
.purchase-hero h1 {
  margin: 0;
  color: inherit;
  overflow-wrap: anywhere;
}
.purchase-hero p {
  margin: 8px 0 0;
  color: #e1f5f4;
}
.hero-capacity {
  display: grid;
  gap: 3px;
  border: 1px solid #ffffff55;
  border-radius: 12px;
  padding: 10px 16px;
}
.hero-capacity strong {
  font-size: 25px;
}
.hero-capacity small {
  font-size: 14px;
}
.purchase-form {
  display: grid;
  gap: 18px;
}
.purchase-section {
  padding: clamp(16px, 3vw, 26px);
}
.purchase-section h2 {
  margin: 0 0 16px;
  font-size: 19px;
}
.purchase-details,
.purchase-rates,
.fee-grid {
  display: grid;
  gap: 12px;
  margin: 0;
}
.purchase-details {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}
.purchase-details > div {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}
.purchase-rates {
  grid-template-columns: repeat(4, minmax(0, 1fr));
  margin-top: 18px;
  padding: 14px;
  border-radius: 12px;
  background: #f1f8f8;
}
.purchase-rates > div {
  display: grid;
  gap: 4px;
}
.purchase-rates span,
dt,
.checkout-hint {
  color: #526772;
}
.purchase-rates small {
  font-weight: 400;
}
dd {
  margin: 0;
  font-weight: 600;
}
fieldset {
  border: 0;
  padding: 0;
  margin: 0 0 18px;
  min-width: 0;
}
legend {
  font-weight: 650;
  margin-bottom: 8px;
  padding: 0;
}
.material-grid,
.size-options {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.material-option,
.size-option {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  border: 1px solid #d8e3e7;
  border-radius: 10px;
  cursor: pointer;
  min-height: 44px;
}
.material-option {
  flex: 1 1 172px;
}
.material-option span {
  display: grid;
  gap: 3px;
}
.material-option small {
  color: #436572;
}
.material-option:has(:checked),
.size-option:has(:checked) {
  border-color: #07837d;
  background: #eaf8f7;
}
.material-option:has(:disabled) {
  opacity: 0.65;
  cursor: default;
}
input[type="radio"] {
  flex: 0 0 auto;
  accent-color: #087e78;
}
.purchase-inputs :is(input, select) {
  min-height: 44px;
}
.remark-count {
  text-align: right;
}
.fee-grid {
  grid-template-columns: repeat(4, minmax(0, 1fr));
}
.fee-grid dd {
  font-size: clamp(16px, 2vw, 23px);
  overflow-wrap: anywhere;
}
.fee-total dd {
  color: #08766f;
}
.checkout-hint {
  margin: 8px 0 0;
  font-size: 13px;
}
.purchase-submit {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}
.purchase-submit .button {
  min-height: 44px;
}
@media (max-width: 600px) {
  .purchase-rates,
  .fee-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .purchase-submit .button {
    width: 100%;
  }
}
</style>
