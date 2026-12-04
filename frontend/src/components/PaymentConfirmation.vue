<script setup lang="ts">
import { money } from "../api/http";
defineProps<{ amount?: unknown; disabled?: boolean }>();
const status = defineModel<string>("status", { required: true });
const note = defineModel<string>("note", { required: true });
</script>

<template>
  <fieldset class="payment-confirmation" :disabled="disabled">
    <legend>
      人工确认支付<span v-if="amount != null"> · ¥{{ money(amount) }}</span>
    </legend>
    <p class="field-help">
      支持预付和后付。未支付也可继续办理；确认仅登记实际付款情况，不扣余额、不占用授信、不冻结金额。后续可补录付款。
    </p>
    <label class="field"
      ><span>是否已支付 *</span>
      <select v-model="status" aria-label="是否已支付 *" required>
        <option value="" disabled>请选择实际支付情况</option>
        <option value="paid">已支付</option>
        <option value="unpaid">未支付，继续办理（后付）</option>
      </select>
    </label>
    <label class="field"
      ><span>支付备注</span>
      <textarea
        v-model="note"
        aria-label="支付备注"
        maxlength="500"
        rows="3"
        placeholder="可填写转账凭证号、付款方式或约定付款日期"
      />
    </label>
  </fieldset>
</template>

<style scoped>
.payment-confirmation {
  margin: 20px 0;
  padding: 16px;
  border: 1px solid var(--border, #dce7e4);
  border-radius: 12px;
  min-width: 0;
}
legend {
  padding: 0 6px;
  font-weight: 600;
}
.field {
  margin-top: 12px;
}
</style>
