<script setup lang="ts">
import { computed } from "vue";
import { trafficNumber } from "../trafficUsage";

const props = defineProps<{ used: unknown; total: unknown; label?: string }>();
const used = computed(() => trafficNumber(props.used));
const total = computed(() => trafficNumber(props.total));
const percent = computed(() =>
  used.value === null ||
  used.value < 0 ||
  total.value === null ||
  total.value <= 0
    ? null
    : Math.max(0, Math.min(100, (used.value / total.value) * 100)),
);
const text = computed(() =>
  used.value === null || used.value < 0
    ? "—"
    : (props.label ?? `${used.value.toFixed(2)} MB`),
);
const description = computed(() =>
  percent.value === null
    ? `${text.value}；暂无可用总量，无法计算用量比例`
    : `本月已用 ${text.value} / 总量 ${total.value!.toFixed(2)} MB（${percent.value.toFixed(1)}%）`,
);
</script>

<template>
  <span class="usage-cell" :title="description">
    <span class="usage-value">{{ text }}</span>
    <span
      v-if="used !== null && used >= 0"
      class="usage-track"
      :class="{ 'usage-unknown': percent === null }"
      :role="percent === null ? undefined : 'progressbar'"
      :aria-label="percent === null ? undefined : '本月已用流量'"
      :aria-valuenow="percent === null ? undefined : Number(percent.toFixed(1))"
      :aria-valuemin="percent === null ? undefined : 0"
      :aria-valuemax="percent === null ? undefined : 100"
      :aria-valuetext="percent === null ? undefined : description"
      ><span class="usage-fill" :style="{ width: `${percent ?? 0}%` }"></span
    ></span>
  </span>
</template>

<style scoped>
.usage-cell {
  display: inline-flex;
  flex-direction: column;
  vertical-align: middle;
  gap: 1px;
  width: 112px;
  max-width: 100%;
  padding: 0;
}
.usage-value {
  line-height: 14px;
  white-space: nowrap;
}
.usage-track {
  display: block;
  width: 100%;
  height: 5px;
  overflow: hidden;
  border-radius: 999px;
  background: #e7edf3;
}
.usage-fill {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: #2693cf;
}
</style>
