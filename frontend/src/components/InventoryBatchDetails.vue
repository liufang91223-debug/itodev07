<script setup lang="ts">
import { isStatusField } from "../status";
import StatusBadge from "./StatusBadge.vue";
import { ref, watch, onBeforeUnmount } from "vue";
import { request, date, money, type Row } from "../api/http";
import { useSession } from "../stores/session";
import Modal from "./Modal.vue";
import DeleteConfirmation from "./DeleteConfirmation.vue";
const props = defineProps<{ id: number }>();
const emit = defineEmits<{ close: []; changed: []; cards: [row: Row] }>();
const session = useSession(),
  row = ref<Row | null>(null),
  loading = ref(false),
  busy = ref(false),
  error = ref(""),
  notice = ref(""),
  deleting = ref(false),
  remarks = ref("");
let version = 0;
onBeforeUnmount(() => version++);
async function load() {
  const current = ++version;
  loading.value = true;
  error.value = "";
  row.value = null;
  try {
    const result = await request(`/inventory-batches/${props.id}`);
    if (current === version) {
      row.value = result.data;
      remarks.value = row.value!.remarks || "";
    }
  } catch (e) {
    if (current === version) error.value = (e as Error).message;
  } finally {
    if (current === version) loading.value = false;
  }
}
watch(() => props.id, load, { immediate: true });
async function save() {
  if (busy.value || !row.value) return;
  busy.value = true;
  error.value = "";
  try {
    await request(`/inventory-batches/${props.id}`, {
      method: "PUT",
      body: JSON.stringify({ remarks: remarks.value }),
    });
    notice.value = "批次备注已保存";
    emit("changed");
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function remove() {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    await request(`/inventory-batches/${props.id}`, { method: "DELETE" });
    emit("changed");
    emit("close");
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
const fields = [
  ["supplier_name", "供应商"],
  ["carrier_account_name", "运营商账户"],
  ["product_name", "入库配置套餐"],
  ["carrier_package_name", "供应商实际套餐"],
  ["carrier_package_code", "供应商套餐编号"],
  ["carrier_expire_time", "供应商到期时间"],
  ["billing_mode", "计费模式"],
  ["service_cycle", "服务周期"],
  ["flow_attribute", "流量属性"],
  ["cycle_quantity", "周期数量"],
  ["tier_period_count", "资费周期数量"],
  ["tier_price", "入库资费价格（元）"],
  ["tier_function_fee_snapshot", "入库功能费（元/周期）"],
  ["tier_overspeed_fee_snapshot", "入库超额资费（元）"],
  ["tier_overspeed_unit_snapshot", "入库超额资费单位"],
  ["apn_params", "APN参数"],
  ["other_services", "其他服务"],
  ["open_card_date", "开卡日期"],
  ["silence_period", "运营商沉默期（月）"],
  ["test_days", "测试月份"],
  ["test_traffic", "测试流量(MB)"],
  ["card_price", "卡板单价（元/张）"],
  ["total_card_price", "卡板总金额（元）"],
  ["total_count", "入库总数"],
  ["success_count", "成功数量"],
  ["fail_count", "失败数量"],
  ["inventory_count", "关联卡片总数（含已出库）"],
  ["in_stock_count", "当前在库"],
  ["outbound_count", "累计出库"],
  ["status", "批次状态"],
  ["operator", "入库人"],
  ["created_at", "创建时间"],
  ["updated_at", "更新时间"],
];
function value(key: string) {
  const v = row.value?.[key];
  if (v === null || v === undefined || v === "") return "—";
  if (key.endsWith("_at") || key === "open_card_date") return date(v);
  if (["tier_price", "card_price", "total_card_price"].includes(key))
    return money(v);
  return v;
}
</script>
<template>
  <Modal
    open
    :title="row ? `批次详情 · ${row.batch_no}` : '批次详情'"
    :busy="busy"
    wide
    @close="emit('close')"
  >
    <template #actions="{ formId }">
      <template v-if="row">
        <div class="form-actions">
          <button
            v-if="session.can('sim-card-inventories', 'edit')"
            class="button primary"
            :disabled="busy"
            :form="`${formId}-1`"
          >
            保存批次备注</button
          ><button
            class="button"
            type="button"
            :disabled="busy"
            @click="emit('cards', row)"
            :form="`${formId}-1`"
          >
            查看本批次收发记录</button
          ><button
            v-if="
              session.can('sim-card-inventories', 'delete') &&
              Number(row.inventory_count) === 0
            "
            type="button"
            class="button danger"
            :disabled="busy"
            @click="deleting = true"
            :form="`${formId}-1`"
          >
            删除空批次
          </button>
        </div>
      </template>
    </template>
    <template #default="{ formId }">
      <p v-if="loading" role="status">正在读取批次详情…</p>
      <div v-if="error && !deleting" class="alert error" role="alert">
        {{ error
        }}<button v-if="!row" class="text-button" @click="load">重试</button>
      </div>
      <p v-if="notice" role="status">{{ notice }}</p>
      <template v-if="row">
        <div class="form-grid">
          <div v-for="[key, label] in fields" :key="key" class="field">
            <span>{{ label }}</span
            ><StatusBadge
              v-if="isStatusField(key)"
              :value="row[key]"
              :label="value(key)"
            /><strong v-else>{{ value(key) }}</strong>
          </div>
          <div class="field">
            <span>测试功能</span
            ><strong>{{ Number(row.test_enabled) === 1 ? "是" : "否" }}</strong>
          </div>
        </div>
        <form @submit.prevent="save" :id="`${formId}-1`">
          <label class="field"
            >批次备注<textarea
              v-model="remarks"
              maxlength="5000"
              rows="3"
              :disabled="busy || !session.can('sim-card-inventories', 'edit')"
            />
          </label>
        </form>
        <p class="muted">批次备注不修改卡片属性；有关联库存的批次不能删除。</p>
      </template>
    </template>
  </Modal>
  <DeleteConfirmation
    :open="deleting"
    :busy="busy"
    :error="error"
    message="删除这个没有关联库存的批次记录？"
    @close="deleting = false"
    @confirm="remove"
  />
</template>
