<script setup lang="ts">
import { ref, watch } from "vue";
import { request, type Row } from "../api/http";
import Modal from "./Modal.vue";
import DeleteConfirmation from "./DeleteConfirmation.vue";
const props = defineProps<{
  endpoint: string;
  name: string;
  binding?: boolean;
  readonly?: boolean;
}>();
const emit = defineEmits<{ close: []; saved: [] }>();
const model = ref<Row>({ tiers: [] }),
  loading = ref(true),
  busy = ref(false),
  error = ref("");
const removeIndex = ref<number | null>(null);
const loaded = ref(false);
let loadVersion = 0;
watch(
  () => props.endpoint,
  async () => {
    const version = ++loadVersion;
    loading.value = true;
    loaded.value = false;
    error.value = "";
    try {
      const result = await request(props.endpoint);
      if (version === loadVersion) {
        model.value = result.data;
        loaded.value = true;
      }
    } catch (e) {
      if (version === loadVersion) error.value = (e as Error).message;
    } finally {
      if (version === loadVersion) loading.value = false;
    }
  },
  { immediate: true },
);
function add() {
  model.value.tiers.push({
    period_count: 1,
    price: "0.00",
    function_fee: "0.00",
    overspeed_fee: "",
    overspeed_unit: "",
  });
}
function remove() {
  if (removeIndex.value !== null)
    model.value.tiers.splice(removeIndex.value, 1);
  removeIndex.value = null;
}
async function save() {
  if (busy.value || !loaded.value || props.readonly) return;
  busy.value = true;
  error.value = "";
  try {
    const body: Row = { tiers: model.value.tiers };
    if (props.binding)
      for (const k of [
        "operator_product_id",
        "traffic_attribute",
        "suspend_fee",
        "status",
      ])
        body[k] = model.value[k];
    await request(props.endpoint, {
      method: "PUT",
      body: JSON.stringify(body),
    });
    emit("saved");
    emit("close");
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <Modal configuration
    open
    :title="`${name} · ${binding ? '账户套餐配置' : '资费档位'}`"
    :busy="busy"
    wide
    @close="emit('close')"
  >
    <template v-if="!loading" #actions="{ formId }">
      <div class="form-actions">
        <button
          type="button"
          class="button modal-dismiss"
          :disabled="busy"
          @click="emit('close')"
          :form="`${formId}-1`"
        >
          {{ readonly ? "关闭" : "取消" }}</button
        ><button
          v-if="!readonly"
          class="button primary"
          :disabled="busy || !loaded"
          :form="`${formId}-1`"
        >
          {{ busy ? "保存中…" : "保存配置" }}
        </button>
      </div>
    </template>
    <template v-if="loaded && !loading" #notice>
      按周期数量设置资费。已被入库记录引用的档位需保留。
    </template>
    <template #default="{ formId }">
      <p v-if="loading" role="status">正在读取套餐资费…</p>
      <form v-else @submit.prevent="save" :id="`${formId}-1`">
        <div v-if="error" class="alert error" role="alert">{{ error }}</div>
        <fieldset
          :disabled="busy || readonly || !loaded"
          class="pricing-fields"
        >
          <div v-if="binding" class="form-grid modal-config-section">
            <label class="field"
              >运营商套餐ID<input
                v-model="model.operator_product_id"
                maxlength="100"
            /></label>
            <label class="field"
              >流量属性<select v-model="model.traffic_attribute">
                <option value="">未设置</option>
                <option>通用流量</option>
                <option>定向流量</option>
              </select></label
            >
            <label class="field"
              >停机保号费（元/月）<input
                v-model="model.suspend_fee"
                type="number"
                min="0"
                step="0.01"
            /></label>
            <label class="field"
              >状态<select v-model="model.status">
                <option :value="1">有效</option>
                <option :value="0">无效</option>
              </select></label
            >
          </div>
          <section class="modal-config-section">
            <div class="modal-config-section-heading">
              <h3>资费档位</h3>
              <button
                v-if="!readonly"
                class="button"
                type="button"
                :disabled="model.tiers?.length >= 100"
                @click="add"
              >
                添加资费档位
              </button>
            </div>
            <p v-if="!model.tiers?.length" class="modal-config-empty">
              {{ readonly ? "暂无资费档位。" : "暂无资费档位。请添加档位，填写周期数量和价格后保存。" }}
            </p>
            <div
              v-for="(tier, index) in model.tiers"
              :key="tier.id || `new-${index}`"
              class="tier-row"
            >
              <label class="field"
                >周期数量<input
                  v-model="tier.period_count"
                  type="number"
                  required
                  min="1"
                  max="10000"
              /></label>
              <label class="field"
                >套餐价格（元）<input
                  v-model="tier.price"
                  type="number"
                  required
                  min="0"
                  step="0.01"
              /></label>
              <label class="field"
                >功能费（元/周期）<input
                  v-model="tier.function_fee"
                  type="number"
                  min="0"
                  step="0.01"
              /></label>
              <label class="field"
                >超额资费（元）<input
                  v-model="tier.overspeed_fee"
                  type="number"
                  min="0"
                  step="0.01"
              /></label>
              <label class="field"
                >超额资费单位<input
                  v-model="tier.overspeed_unit"
                  maxlength="50"
                  placeholder="如：元/MB"
              /></label>
              <button
                v-if="!readonly"
                type="button"
                class="button danger"
                @click="removeIndex = index"
              >
                移除档位 {{ Number(index) + 1 }}
              </button>
            </div>
          </section>
        </fieldset>
      </form>
    </template>
  </Modal>
  <DeleteConfirmation
    :open="removeIndex !== null"
    message="移除这条资费档位？保存套餐配置后生效。"
    @close="removeIndex = null"
    @confirm="remove"
  />
</template>
<style scoped>
.pricing-fields {
  border: 0;
  padding: 0;
  min-width: 0;
}
.tier-row {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  padding: 16px 0;
  border-top: 1px solid var(--border);
}
@media (max-width: 600px) {
  .tier-row {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
