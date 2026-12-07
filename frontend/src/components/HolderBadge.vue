<script setup lang="ts">
import { computed } from "vue";

const props = defineProps<{ value: unknown }>();
const text = computed(() => String(props.value ?? "").trim());
</script>

<template>
  <span v-if="text && text !== '—'" class="holder-tag" :title="text">{{
    text
  }}</span>
  <span v-else>—</span>
</template>

<style scoped>
.holder-tag {
  display: inline-block;
  max-width: 100%;
  padding: 1px 6px;
  border-radius: 6px;
  background: #f2fae7;
  color: #61a832;
  font-weight: 400;
  vertical-align: middle;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
