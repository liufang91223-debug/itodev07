<script setup lang="ts">
import { ref, watch } from "vue";
const props = defineProps<{ src?: string | null }>();
const failed = ref(false);
watch(() => props.src, () => { failed.value = false; });
</script>
<template>
  <span class="brand-mark">
    <img
      :src="src && !failed ? src : '/brand/yanyun-logo.jpg'"
      alt="砚云物联 Logo"
      width="1280"
      height="1280"
      @error="failed = true"
    />
  </span>
</template>
