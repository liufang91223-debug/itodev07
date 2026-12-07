<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { Plus, Trash2 } from "lucide-vue-next";
import { request, type Row } from "../api/http";
import Modal from "./Modal.vue";
import DeleteConfirmation from "./DeleteConfirmation.vue";
const props = defineProps<{ resource: string; id: number }>();
const emit = defineEmits<{ close: []; saved: [] }>();
const busy = ref(true),
  saving = ref(false),
  loaded = ref(false),
  error = ref("");
const agent = computed(() => props.resource === "agent-products");
const product = ref<Row>({}),
  prices = ref<Row[]>([]),
  cards = ref<Row[]>([]),
  types = ref<Row[]>([]);
const functionEnabled = ref(false),
  excessEnabled = ref(false);
const deletion = ref<{ kind: "price" | "card"; row: Row } | null>(null);
const deletionMessage = computed(() => {
  if (!deletion.value) return "";
  const { kind, row } = deletion.value;
  const target =
    kind === "price"
      ? `套餐价格（${row.cycles}周期，标准价${row.distributor_price || "未填写"}元）`
      : `材质「${types.value.find((t) => Number(t.id) === Number(row.card_type_id))?.name || row.card_type_name || row.card_type_id}」的卡板定价`;
  return `确认删除${target}？删除将在保存定价后生效。`;
});
function removePricing() {
  if (saving.value || !deletion.value) return;
  const rows = deletion.value.kind === "price" ? prices.value : cards.value;
  const index = rows.indexOf(deletion.value.row);
  if (index >= 0) rows.splice(index, 1);
  deletion.value = null;
}
const functionFee = ref<Row>({
  function_cycle: 1,
  function_distributor_price: "0.00",
  function_floor_price: "0.00",
});
const excess = ref<Row>({
  excess_rate_quantity: 1,
  excess_rate_unit: "MB",
  excess_distributor_price: "0.00",
  excess_floor_price: "0.00",
});
const only = (row: Row, keys: string[]) =>
  Object.fromEntries(
    keys.map((key) => [key, row[key] === "" ? null : (row[key] ?? null)]),
  );
const priceKeys = computed(() => [
  "cycles",
  "distributor_price",
  "floor_price",
  "effective_at",
  ...(agent.value ? ["topup_price", "keep_number_price"] : []),
]);
const cardKeys = [
  "card_type_id",
  "card_type_name",
  "is_enabled",
  "distributor_price",
  "floor_price",
];
function addPrice() {
  prices.value.push({
    cycles: 1,
    distributor_price: "",
    floor_price: "0.00",
    effective_at: null,
    topup_price: null,
    keep_number_price: null,
  });
}
function addCard() {
  const type = types.value.find(
    (t) => !cards.value.some((c) => Number(c.card_type_id) === Number(t.id)),
  );
  if (type)
    cards.value.push({
      card_type_id: type.id,
      card_type_name: type.name,
      is_enabled: 1,
      distributor_price: "0.00",
      floor_price: "0.00",
    });
}
async function load() {
  busy.value = true;
  error.value = "";
  loaded.value = false;
  try {
    const result = await request(`/${props.resource}/${props.id}`);
    product.value = result.data;
    prices.value = (result.data.favorable_prices || []).map((row: Row) =>
      only(row, priceKeys.value),
    );
    functionEnabled.value = !!result.data.function_fee;
    if (functionEnabled.value)
      functionFee.value = only(result.data.function_fee, [
        "function_cycle",
        "function_distributor_price",
        "function_floor_price",
      ]);
    excessEnabled.value = !!result.data.excess_pricing;
    if (excessEnabled.value)
      excess.value = only(result.data.excess_pricing, [
        "excess_rate_quantity",
        "excess_rate_unit",
        "excess_distributor_price",
        "excess_floor_price",
      ]);
    cards.value = (result.data.card_prices || []).map((row: Row) => ({
      ...only(row, cardKeys),
      is_enabled: row.is_enabled ? 1 : 0,
    }));
    const options = await request(`/${props.resource}/pricing-options`);
    types.value = options.data.card_types;
    loaded.value = true;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function save() {
  if (!loaded.value) return;
  saving.value = true;
  error.value = "";
  try {
    await request(`/${props.resource}/${props.id}`, {
      method: "PUT",
      body: JSON.stringify({
        favorable_prices: prices.value.map((row) => only(row, priceKeys.value)),
        function_fee: functionEnabled.value
          ? only(functionFee.value, [
              "function_cycle",
              "function_distributor_price",
              "function_floor_price",
            ])
          : null,
        excess_pricing: excessEnabled.value
          ? only(excess.value, [
              "excess_rate_quantity",
              "excess_rate_unit",
              "excess_distributor_price",
              "excess_floor_price",
            ])
          : null,
        card_prices: cards.value.map((row) => ({
          ...only(row, cardKeys),
          is_enabled: !!row.is_enabled,
        })),
      }),
    });
    emit("saved");
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
onMounted(load);
</script>
<template>
  <Modal
    :open="true"
    :title="`套餐定价 · ${product.name || product.product_name || ''}`"
    :busy="saving || busy"
    wide
    @close="emit('close')"
  >
    <template #actions="{ formId }">
      <template v-if="!(!loaded || busy)">
        <div class="form-actions">
          <button
            type="button"
            class="button"
            :disabled="saving"
            @click="emit('close')"
            :form="`${formId}-1`"
          >
            取消</button
          ><button
            class="button primary"
            :disabled="saving || !loaded || !product.id"
            :form="`${formId}-1`"
          >
            {{ saving ? "正在保存…" : "保存定价" }}
          </button>
        </div>
      </template>
    </template>
    <template #default="{ formId }">
      <div v-if="busy" class="empty-state">正在读取定价…</div>
      <div v-else-if="!loaded" class="empty-state">
        <p class="alert error" role="alert">{{ error }}</p>
        <button class="button" @click="load">重新读取定价</button>
      </div>
      <form v-else @submit.prevent="save" :id="`${formId}-1`">
        <div class="alert">
          {{
            agent
              ? "没有专属套餐价格时沿用通用套餐价格；设置后采用客户专属价格与费用。"
              : "设置套餐费、功能费、超额计费和卡板费，客户选购时由系统计算。"
          }}
          后付费价格周期固定为1。
        </div>
        <div class="pricing-heading">
          <h3>套餐费设置</h3>
          <button
            type="button"
            class="button"
            :disabled="saving"
            @click="addPrice"
          >
            <Plus :size="16" />添加价格
          </button>
        </div>
        <p v-if="!prices.length" class="muted">
          {{
            agent
              ? "沿用通用套餐价格。"
              : "暂未设置套餐费；如有历史梯阶配置则继续采用，否则无法采购。"
          }}
        </p>
        <div v-for="(row, index) in prices" :key="index" class="pricing-row">
          <div class="form-grid">
            <label class="field"
              ><span>周期数 *</span
              ><input
                v-model.number="row.cycles"
                type="number"
                min="1"
                max="1000"
                step="1"
                required
                :disabled="saving" /></label
            ><label class="field"
              ><span>标准价（元 / 周期） *</span
              ><input
                v-model="row.distributor_price"
                type="text"
                inputmode="decimal"
                maxlength="12"
                required
                :disabled="saving" /></label
            ><label class="field"
              ><span>底价（元 / 周期） *</span
              ><input
                v-model="row.floor_price"
                type="text"
                inputmode="decimal"
                maxlength="12"
                required
                :disabled="saving" /></label
            ><label class="field"
              ><span>生效时间</span
              ><input
                v-model="row.effective_at"
                type="datetime-local"
                :disabled="saving"
              /><small>留空时采用保存时间。</small></label
            ><template v-if="agent"
              ><label class="field"
                ><span>加油包价格</span
                ><input
                  v-model="row.topup_price"
                  type="text"
                  inputmode="decimal"
                  maxlength="12"
                  :disabled="saving" /></label
              ><label class="field"
                ><span>停机保号价格</span
                ><input
                  v-model="row.keep_number_price"
                  type="text"
                  inputmode="decimal"
                  maxlength="12"
                  :disabled="saving" /></label
            ></template>
          </div>
          <button
            type="button"
            class="text-button danger-text"
            :disabled="saving"
            @click="deletion = { kind: 'price', row }"
          >
            <Trash2 :size="14" />移除此价格
          </button>
        </div>
        <div class="pricing-heading">
          <h3>功能费</h3>
          <label class="check-label"
            ><input
              v-model="functionEnabled"
              type="checkbox"
              :disabled="saving"
            />设置功能费</label
          >
        </div>
        <div v-if="functionEnabled" class="form-grid">
          <label class="field"
            ><span>周期数 *</span
            ><input
              v-model.number="functionFee.function_cycle"
              type="number"
              min="1"
              max="1000"
              required
              :disabled="saving" /></label
          ><label class="field"
            ><span>功能费标准价 *</span
            ><input
              v-model="functionFee.function_distributor_price"
              type="text"
              inputmode="decimal"
              maxlength="12"
              required
              :disabled="saving" /></label
          ><label class="field"
            ><span>功能费底价</span
            ><input
              v-model="functionFee.function_floor_price"
              type="text"
              inputmode="decimal"
              maxlength="12"
              :disabled="saving"
          /></label>
        </div>
        <div class="pricing-heading">
          <h3>超额计费</h3>
          <label class="check-label"
            ><input
              v-model="excessEnabled"
              type="checkbox"
              :disabled="saving"
            />设置超额计费</label
          >
        </div>
        <div v-if="excessEnabled" class="form-grid">
          <label class="field"
            ><span>超额单位数 *</span
            ><input
              v-model.number="excess.excess_rate_quantity"
              type="number"
              min="1"
              max="100000000"
              required
              :disabled="saving" /></label
          ><label class="field"
            ><span>容量单位</span
            ><select v-model="excess.excess_rate_unit" :disabled="saving">
              <option>MB</option>
              <option>GB</option>
            </select></label
          ><label class="field"
            ><span>超额标准价 *</span
            ><input
              v-model="excess.excess_distributor_price"
              type="text"
              inputmode="decimal"
              maxlength="12"
              required
              :disabled="saving" /></label
          ><label class="field"
            ><span>超额底价</span
            ><input
              v-model="excess.excess_floor_price"
              type="text"
              inputmode="decimal"
              maxlength="12"
              :disabled="saving"
          /></label>
        </div>
        <div class="pricing-heading">
          <h3>卡板费</h3>
          <button
            type="button"
            class="button"
            :disabled="saving || cards.length >= types.length"
            @click="addCard"
          >
            <Plus :size="16" />添加材质
          </button>
        </div>
        <p v-if="!types.length" class="muted">
          请先在卡板类型中维护普通插拔卡、工业级插拔卡等材质。
        </p>
        <div v-for="(row, index) in cards" :key="index" class="pricing-row">
          <div class="form-grid">
            <label class="field"
              ><span>卡片材质 *</span
              ><select v-model="row.card_type_id" required :disabled="saving">
                <option v-for="type in types" :key="type.id" :value="type.id">
                  {{ type.name }}
                </option>
              </select></label
            ><label class="field"
              ><span>状态</span
              ><select v-model="row.is_enabled" :disabled="saving">
                <option :value="1">启用</option>
                <option :value="0">停用</option>
              </select></label
            ><label class="field"
              ><span>卡板标准价 *</span
              ><input
                v-model="row.distributor_price"
                type="text"
                inputmode="decimal"
                maxlength="12"
                required
                :disabled="saving" /></label
            ><label class="field"
              ><span>卡板底价</span
              ><input
                v-model="row.floor_price"
                type="text"
                inputmode="decimal"
                maxlength="12"
                :disabled="saving"
            /></label>
          </div>
          <button
            type="button"
            class="text-button danger-text"
            :disabled="saving"
            @click="deletion = { kind: 'card', row }"
          >
            移除此材质
          </button>
        </div>
        <div v-if="error" class="alert error" role="alert">{{ error }}</div>
      </form>
    </template>
  </Modal>
  <DeleteConfirmation
    :open="!!deletion"
    :message="deletionMessage"
    :busy="saving"
    @close="deletion = null"
    @confirm="removePricing"
  />
</template>
