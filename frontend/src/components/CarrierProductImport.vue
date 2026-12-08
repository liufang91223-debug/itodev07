<script setup lang="ts">
import { onMounted, ref } from "vue";
import { request, type Row } from "../api/http";
import Modal from "./Modal.vue";

const emit = defineEmits<{ close: []; select: [product: Row] }>();
const size = 20;
const keyword = ref("");
const appliedKeyword = ref("");
const page = ref(1);
const total = ref(0);
const products = ref<Row[]>([]);
const selectedId = ref<number | "">("");
const busy = ref(false);
const error = ref("");

async function load(nextPage: number, name: string) {
  busy.value = true;
  error.value = "";
  try {
    const params = new URLSearchParams({
      page: String(nextPage),
      size: String(size),
      keyword: name,
    });
    const result = await request(`/base-carrier-products?${params}`);
    products.value = result.items;
    total.value = result.total;
    page.value = nextPage;
    appliedKeyword.value = name;
    selectedId.value = "";
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}

async function select() {
  if (busy.value || selectedId.value === "") return;
  busy.value = true;
  error.value = "";
  try {
    const result = await request<Row>(
      `/base-carrier-products/${selectedId.value}`,
    );
    emit("select", result.data);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}

onMounted(() => load(1, ""));
</script>

<template>
  <Modal
    :open="true"
    title="运营商套餐导入"
    :busy="busy"
    @close="emit('close')"
  >
    <template #actions>
      <button
        type="button"
        class="button primary"
        :disabled="busy || selectedId === ''"
        @click="select"
      >
        下一步
      </button>
    </template>
    <form class="form-grid single" @submit.prevent="load(1, keyword.trim())">
      <label class="field">
        <span>套餐名称</span>
        <input v-model="keyword" maxlength="200" :disabled="busy" />
      </label>
      <div><button class="button" :disabled="busy">搜索</button></div>
    </form>
    <label class="field">
      <span>选择一条运营商套餐</span>
      <select v-model="selectedId" :disabled="busy || !products.length">
        <option value="" disabled>请选择</option>
        <option
          v-for="product in products"
          :key="product.id"
          :value="product.id"
        >
          {{ product.name }}（#{{ product.id }}，{{ product.capacity }} MB{{
            Number(product.status) === 1 ? "" : "，无效"
          }}）
        </option>
      </select>
    </label>
    <p v-if="busy" role="status">加载中…</p>
    <p v-else-if="!products.length && !error">暂无匹配的运营商套餐。</p>
    <div v-if="total > size" class="form-actions">
      <button
        type="button"
        class="button"
        :disabled="busy || page === 1"
        @click="load(page - 1, appliedKeyword)"
      >
        上一页
      </button>
      <button
        type="button"
        class="button"
        :disabled="busy || page * size >= total"
        @click="load(page + 1, appliedKeyword)"
      >
        下一页
      </button>
    </div>
    <div v-if="error" class="alert error" role="alert">{{ error }}</div>
  </Modal>
</template>
