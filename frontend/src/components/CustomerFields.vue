<script setup lang="ts">
import type { Field } from "../resources";
import type { Row } from "../api/http";
defineProps<{ fields: Field[]; model: Row; busy: boolean }>();
</script>
<template>
  <div class="form-grid customer-fields">
    <label
      v-for="f in fields"
      :key="f.key"
      class="field"
      :class="{ 'full-width': f.type === 'textarea' }"
    >
      <span>{{ f.label }}<b v-if="f.required" class="required"> *</b></span>
      <textarea
        v-if="f.type === 'textarea'"
        v-model="model[f.key]"
        :required="f.required"
        :maxlength="f.max"
        rows="3"
        :disabled="busy"
      />
      <select
        v-else-if="f.type === 'select'"
        v-model="model[f.key]"
        :required="f.required"
        :disabled="busy"
      >
        <option value="" disabled>请选择{{ f.label }}</option>
        <option v-for="option in f.options" :key="option[0]" :value="option[0]">
          {{ option[1] }}
        </option>
      </select>
      <input
        v-else
        v-model="model[f.key]"
        :type="
          ['money', 'number'].includes(f.type || '')
            ? 'number'
            : f.type || 'text'
        "
        :required="f.required"
        :maxlength="f.max"
        :step="
          f.type === 'money' ? '0.01' : f.type === 'number' ? '1' : undefined
        "
        :min="['money', 'number'].includes(f.type || '') ? 0 : undefined"
        :autocomplete="f.type === 'password' ? 'new-password' : 'off'"
        :disabled="busy"
      />
      <small v-if="f.hint">{{ f.hint }}</small>
    </label>
  </div>
</template>
