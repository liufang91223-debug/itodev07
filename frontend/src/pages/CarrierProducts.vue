<script setup lang="ts">
import { ref } from "vue";
import DataPage from "./DataPage.vue";
import CarrierProductPricing from "../components/CarrierProductPricing.vue";
import { useSession } from "../stores/session";
import type { Row } from "../api/http";
const session = useSession(),
  selected = ref<Row | null>(null),
  version = ref(0);
</script>
<template>
  <DataPage :key="version"
    ><template #row-actions="{ row }"
      ><button class="button small" @click="selected = row">
        {{
          session.can("base-carrier-products", "edit") ? "维护资费" : "查看资费"
        }}
      </button></template
    ></DataPage
  >
  <CarrierProductPricing
    v-if="selected"
    :endpoint="`/base-carrier-products/${selected.id}`"
    :name="selected.name"
    :readonly="!session.can('base-carrier-products', 'edit')"
    @close="selected = null"
    @saved="version++"
  />
</template>
