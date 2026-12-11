<script setup lang="ts">
import { computed } from "vue";

const props = defineProps<{
  value: unknown;
  label?: unknown;
  simStatus?: boolean;
}>();
const text = computed(
  () => {
    const label = String(props.label ?? props.value ?? "").trim();
    return label === "在库" ? "库存" : label || "—";
  },
);
const tones: Record<string, string[]> = {
  positive: [
    "正常",
    "已分配",
    "已审核",
    "已处理",
    "审批完成",
    "执行成功",
    "已完结",
    "库存",
    "有效",
    "启用",
    "已启用",
    "接口已启用",
    "已开启",
    "在用",
    "已激活",
    "在职",
    "已通过",
    "审核通过",
    "已完成",
    "成功",
    "已支付",
    "资金已释放",
    "已发布",
    "已生效",
    "激活",
    "可用",
    "已入库",
    "已出库",
    "入库成功",
    "正常使用",
    "已出",
    "已划拨",
    "已上架",
    "已结清",
    "已结算",
    "后付费卡板费已结算",
    "normal",
    "active",
    "enabled",
    "approved",
    "completed",
    "success",
    "succeeded",
    "paid",
  ],
  negative: [
    "无效",
    "已取消",
    "取消",
    "异常结束",
    "已终止",
    "已退款",
    "已销卡",
    "cancelled",
    "canceled",
    "terminated",
    "closed",
    "refunded",
    "offline",
    "失效",
    "停用",
    "已停用",
    "禁用",
    "已禁用",
    "已关闭",
    "未启用",
    "接口未启用",
    "离职",
    "冻结",
    "已冻结",
    "停机",
    "已停机",
    "已过期",
    "过期",
    "已销户",
    "已注销",
    "已驳回",
    "审核无效",
    "失败",
    "执行失败",
    "欠费",
    "异常",
    "已下架",
    "已失效",
    "已退回",
    "failed",
    "rejected",
    "disabled",
    "paused",
    "expired",
    "frozen",
    "error",
    "invalid",
  ],
  warning: [
    "待处理",
    "待审核",
    "待支付",
    "待激活",
    "待划拨",
    "待入库",
    "未支付",
    "未出账",
    "待确认结算",
    "后付费待出账",
    "未出",
    "未入库",
    "未出库",
    "未关闭",
    "待确认",
    "延期支付",
    "草稿",
    "沉默期",
    "draft",
    "deferred",
    "pending_confirm",
    "silence",
    "排队中",
    "等待重试",
    "预销卡",
    "pending",
    "queued",
    "retry",
    "pre_cancelled",
    "unpaid",
    "订单金额已锁定",
    "处理中",
    "执行中",
    "运行中",
    "进行中",
    "running",
    "processing",
  ],
  info: [
    "部分失败",
    "部分成功",
    "部分完成",
    "部分完结",
    "部分入库",
    "部分出库",
    "部分支付",
    "partial",
    "partially_completed",
    "partially_paid",
  ],
};
const tone = computed(() => {
  // Prefer the business-specific label: numeric codes differ between resources.
  for (const candidate of [text.value, String(props.value ?? "")]) {
    const normalized = candidate.trim().toLowerCase();
    for (const [name, values] of Object.entries(tones))
      if (values.includes(normalized)) return name;
  }
  if (props.simStatus) {
    if (text.value === "—") return "neutral";
    const status = String(props.value ?? "").trim().toLowerCase() || text.value;
    if (/^(待|预|沉默期|处理中)|^(pending|pre_cancelled|processing|silence)$/.test(status)) {
      return "warning";
    }
    if (/停机|停用|禁用|断网|断开|冻结|过期|销户|销卡|注销|失效|关闭/.test(status)
      || /^(paused|disabled|expired|frozen|cancelled|suspend_keep|suspended|deactivated|retired)$/.test(status)) {
      return "negative";
    }
    return "positive";
  }
  return "neutral";
});
</script>

<template>
  <span class="badge status-badge" :class="tone">{{ text }}</span>
</template>
