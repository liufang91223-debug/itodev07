<script setup lang="ts">
import { ref } from "vue";
import DataPage from "./DataPage.vue";
import OrderWorkbench from "../components/OrderWorkbench.vue";
import { useSession } from "../stores/session";
import type { Row } from "../api/http";
const session = useSession();
const order = ref<Row | null>(null);
const version = ref(0);
</script>
<template>
  <DataPage :key="version">
    <template #row-actions="{ row }">
      <button
        v-if="session.actor === 'admin'"
        class="text-button primary"
        @click="order = row"
      >
        订单交付
      </button>
    </template>
  </DataPage>
  <OrderWorkbench
    v-if="order"
    :order-id="Number(order.id)"
    @close="order = null"
    @changed="version++"
  />
</template>
