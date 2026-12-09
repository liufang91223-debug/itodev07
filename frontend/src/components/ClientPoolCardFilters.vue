<script setup lang="ts">
const filters = defineModel<Record<string, string>>({ required: true });
defineProps<{ disabled?: boolean }>();
defineEmits<{ search: [] }>();

const fields = [
  { key: "iccid", label: "ICCID" },
  { key: "msisdn", label: "手机号码" },
  { key: "imsi", label: "IMSI" },
];
</script>

<template>
  <form
    class="list-filters pool-card-filters"
    @submit.prevent="$emit('search')"
  >
    <label v-for="{ key, label } in fields" :key="key" class="field">
      {{ label }}
      <input v-model.trim="filters[key]" maxlength="200" :disabled="disabled" />
    </label>
    <button type="submit" class="button primary" :disabled="disabled">
      查询
    </button>
    <div class="pool-card-actions"><slot /></div>
  </form>
</template>

<style scoped>
.modal[open] .modal-body .pool-card-filters {
  align-items: center;
  padding: 0;
  margin-bottom: 12px;
}
.modal[open] .modal-body .pool-card-filters > .field {
  margin: 0;
  gap: 6px;
}
.pool-card-filters > .field > input {
  width: 120px;
}
.pool-card-actions {
  margin-left: auto;
}
.pool-card-actions :deep(.column-table-tools) {
  padding: 0;
}
</style>
