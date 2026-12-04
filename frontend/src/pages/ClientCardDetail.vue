<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { request, date, money, type Row } from "../api/http";
import { labels } from "../resources";
import StatusBadge from "../components/StatusBadge.vue";
import Modal from "../components/Modal.vue";
import { useSession } from "../stores/session";
const props = defineProps<{ id: number }>();
defineEmits<{ back: [] }>();
const session = useSession();
const card = ref<Row | null>(null),
  error = ref(""),
  notice = ref(""),
  busy = ref(false),
  confirming = ref(false);
async function load() {
  busy.value = true;
  error.value = "";
  try {
    card.value = (await request(`/cards/${props.id}`)).data;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function activate() {
  busy.value = true;
  error.value = "";
  try {
    const result = await request(`/cards/${props.id}/activate`, { method: "POST" });
    confirming.value = false;
    notice.value = `卡片已激活。${(result.data?.warnings || []).join("；")}`;
    await load();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function copy() {
  try {
    await navigator.clipboard.writeText(String(card.value?.iccid || ""));
    notice.value = "ICCID 已复制";
  } catch {
    error.value = "复制失败，请手动复制 ICCID";
  }
}
const eligible = computed(
  () =>
    card.value &&
    ["inventory", "pending", "paused", "testable", "库存", "待激活", "停机", "可测试"].includes(
      String(card.value.status),
    ) &&
    Number(card.value.current_holder_agent_id ?? card.value.agent_id) ===
      Number(session.user?.id),
);
function value(v: unknown) {
  return v == null || v === "" ? "—" : String(v);
}
function traffic(v: unknown, unit = "MB") {
  return v == null || v === "" ? "—" : `${Number(v).toFixed(2)} ${unit}`;
}
const totalMb = computed(() => {
  if (card.value?.cycle_remaining != null && card.value?.customer_used_mb != null)
    return Number(card.value.cycle_remaining) + Number(card.value.customer_used_mb);
  if (card.value?.customer_package_capacity == null) return null;
  const factor: Record<string, number> = {
    KB: 1 / 1024,
    MB: 1,
    GB: 1024,
    TB: 1048576,
  };
  const multiplier =
    factor[String(card.value.customer_capacity_unit || "MB").toUpperCase()];
  return multiplier == null
    ? null
    : Number(card.value.customer_package_capacity) * multiplier +
        Number(card.value.current_topup || 0);
});
const progress = computed(() =>
  totalMb.value
    ? Math.max(
        0,
        Math.min(
          100,
          (Number(card.value?.customer_used_mb || 0) / totalMb.value) * 100,
        ),
      )
    : 0,
);
onMounted(load);
</script>
<template>
  <section class="client-card-detail">
    <div class="detail-toolbar">
      <button class="text-button primary" @click="$emit('back')">
        ← 返回卡片列表
      </button>
      <div>
        最后更新 {{ date(card?.updated_at) }}
        <button class="button" :disabled="busy" @click="load">刷新</button>
      </div>
    </div>
    <div v-if="error" class="alert error" role="alert">{{ error }}</div>
    <div v-if="notice" class="alert success" role="status">{{ notice }}</div>
    <template v-if="card">
      <div class="panel detail-hero">
        <div>
          <h1>
            {{ card.iccid }}
            <button class="text-button" aria-label="复制 ICCID" @click="copy">
              ⧉
            </button>
          </h1>
          <p>手机号：{{ value(card.msisdn) }}　 IMSI：{{ value(card.imsi) }}</p>
        </div>
        <div>
          <StatusBadge
            :value="card.status"
            :label="labels[String(card.status)] || value(card.status)"
          />
          <StatusBadge
            :value="card.online_status"
            :label="
              labels[String(card.online_status)] || value(card.online_status)
            "
          />
        </div>
      </div>
      <div class="panel detail-block">
        <h2>卡片信息</h2>
        <dl class="detail-grid">
          <div>
            <dt>当前套餐</dt>
            <dd>{{ value(card.customer_package_name) }}</dd>
          </div>
          <div>
            <dt>历史套餐</dt>
            <dd>—</dd>
          </div>
          <div>
            <dt>运营商</dt>
            <dd>{{ value(card.carrier) }}</dd>
          </div>
          <div>
            <dt>套餐流量</dt>
            <dd>
              {{
                traffic(
                  card.customer_package_capacity,
                  card.customer_capacity_unit || "MB",
                )
              }}
            </dd>
          </div>
          <div>
            <dt>加油包</dt>
            <dd>{{ traffic(card.current_topup) }}</dd>
          </div>
          <div>
            <dt>业务模式</dt>
            <dd>{{ value(card.user_business_type) }}</dd>
          </div>
          <div>
            <dt>客户流量池</dt>
            <dd>{{ value(card.customer_pool_name) }}</dd>
          </div>
          <div>
            <dt>当前持有单位</dt>
            <dd>{{ value(card.current_holder_name) }}</dd>
          </div>
          <div>
            <dt>客户开卡时间</dt>
            <dd>{{ date(card.customer_open_card_date) }}</dd>
          </div>
          <div>
            <dt>激活时间</dt>
            <dd>{{ date(card.activation_time) }}</dd>
          </div>
          <div>
            <dt>套餐到期时间</dt>
            <dd>{{ date(card.expire_time) }}</dd>
          </div>
          <div>
            <dt>剩余周期</dt>
            <dd>{{ value(card.remaining_cycles) }}</dd>
          </div>
          <div>
            <dt>设备名称</dt>
            <dd>{{ value(card.device_name) }}</dd>
          </div>
          <div>
            <dt>备注</dt>
            <dd>{{ value(card.remarks) }}</dd>
          </div>
          <div>
            <dt>变更时间</dt>
            <dd>{{ date(card.status_changed_at) }}</dd>
          </div>
        </dl>
      </div>
      <div class="panel detail-block">
        <h2>当月用量</h2>
        <div class="usage-line">
          <span
            >已用 <strong>{{ traffic(card.customer_used_mb) }}</strong> / 总量
            <strong>{{ traffic(totalMb) }}</strong></span
          ><span>剩余 {{ traffic(card.cycle_remaining) }}</span>
        </div>
        <progress :value="progress" max="100" aria-label="当月用量"></progress>
      </div>
      <div class="panel detail-block">
        <h2>订单信息</h2>
        <dl v-if="card.purchase_order" class="detail-grid">
          <div>
            <dt>采购订单号</dt>
            <dd>
              <RouterLink
                :to="{
                  path: '/client/orders',
                  query: { order_no: card.purchase_order.order_no },
                }"
                >{{ card.purchase_order.order_no }}</RouterLink
              >
            </dd>
          </div>
          <div>
            <dt>订单状态</dt>
            <dd>{{ value(card.purchase_order.status) }}</dd>
          </div>
          <div>
            <dt>下单时间</dt>
            <dd>{{ date(card.purchase_order.created_at) }}</dd>
          </div>
          <div>
            <dt>套餐周期</dt>
            <dd>{{ value(card.purchase_order.service_cycle) }}</dd>
          </div>
          <div>
            <dt>采购周期数量</dt>
            <dd>{{ value(card.purchase_order.period_count) }}</dd>
          </div>
          <div>
            <dt>成交单价</dt>
            <dd>¥{{ money(card.purchase_order.unit_price) }}</dd>
          </div>
          <div>
            <dt>本单该套餐卡数</dt>
            <dd>{{ value(card.purchase_order.quantity) }}</dd>
          </div>
          <div>
            <dt>划拨时间</dt>
            <dd>{{ date(card.purchase_order.allocated_at) }}</dd>
          </div>
          <div>
            <dt>划拨批次</dt>
            <dd>{{ value(card.purchase_order.batch_no) }}</dd>
          </div>
        </dl>
        <p v-else>暂无可查看的关联订单信息</p>
      </div>
      <button
        v-if="eligible"
        class="button primary activation-button"
        :disabled="busy"
        @click="confirming = true"
      >
        激活此卡片
      </button>
    </template>
    <Modal
      v-if="confirming"
      :open="true"
      title="激活卡片"
      @close="confirming = false"
      ><p>确认后将立即激活平台内的客户卡，并按套餐规则计算到期时间。</p>
      <div class="modal-footer">
        <button class="button" @click="confirming = false">取消</button
        ><button class="button primary" :disabled="busy" @click="activate">
          确认激活
        </button>
      </div></Modal
    >
  </section>
</template>
