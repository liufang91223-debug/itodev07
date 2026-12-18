<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { ArrowUp, ArrowDown, GripVertical } from "lucide-vue-next";
import { trackWorkspaceEdit } from "../layouts/workspacePages";
import Modal from "./Modal.vue";
import {
  mergeColumnLayout,
  type ListColumn,
  type ColumnChoice,
} from "../columnLayout";

const props = defineProps<{
  open: boolean;
  columns: ListColumn[];
  value: ColumnChoice[];
  busy: boolean;
  loading: boolean;
  ready: boolean;
  error: string;
}>();
const emit = defineEmits<{
  close: [];
  save: [value: ColumnChoice[]];
  retry: [];
}>();
const draft = ref<ColumnChoice[]>([]);
const selected = ref("");
const dragging = ref("");
const selectedIndex = computed(() =>
  draft.value.findIndex((item) => item.key === selected.value),
);
const labels = computed(
  () => new Map(props.columns.map((column) => [column.key, column.label])),
);
trackWorkspaceEdit(computed(() => props.open && !props.loading &&
  JSON.stringify(draft.value) !== JSON.stringify(mergeColumnLayout(props.columns, props.value)),
));
const shown = computed(() => draft.value.filter((item) => item.visible).length);
watch([() => props.open, () => props.loading], ([open, loading]) => {
  if (open && !loading) {
    draft.value = mergeColumnLayout(props.columns, props.value);
    selected.value = draft.value[0]?.key || "";
  }
});
function move(offset: number) {
  const index = selectedIndex.value;
  const target = index + offset;
  if (index < 0 || target < 0 || target >= draft.value.length) return;
  draft.value.splice(target, 0, ...draft.value.splice(index, 1));
}
function drop(key: string) {
  const from = draft.value.findIndex((item) => item.key === dragging.value);
  const to = draft.value.findIndex((item) => item.key === key);
  if (from >= 0 && to >= 0 && from !== to) {
    selected.value = dragging.value;
    draft.value.splice(to, 0, ...draft.value.splice(from, 1));
  }
  dragging.value = "";
}
function reset() {
  draft.value = props.columns.map((column) => ({
    key: column.key,
    visible: true,
  }));
  selected.value = draft.value[0]?.key || "";
}
</script>

<template>
  <Modal configuration
    :open="open"
    title="列设置"
    :busy="busy"
    class="column-settings-dialog"
    @close="emit('close')"
  >
    <template #actions>
      <button
        type="button"
        class="button modal-dismiss"
        :disabled="busy"
        @click="emit('close')"
      >
        取消
      </button>
      <button
        type="button"
        class="button primary"
        :disabled="busy || loading || !ready || !shown"
        @click="
          emit(
            'save',
            draft.map((item) => ({ ...item })),
          )
        "
      >
        {{ busy ? "保存中…" : "保存" }}
      </button>
    </template>
    <template #notice>
      按账号保存当前列表的显示列和顺序。拖动行或选中后上移、下移。
    </template>
    <div v-if="error" class="alert error" role="alert">
      {{ error }}
      <button
        type="button"
        class="text-button"
        :disabled="busy || loading"
        @click="emit('retry')"
      >
        重新加载
      </button>
    </div>
    <div class="column-settings-toolbar">
      <span>已显示 {{ shown }} / {{ draft.length }} 列</span>
      <button
        type="button"
        class="text-button"
        :disabled="busy || loading"
        @click="reset"
      >
        恢复默认
      </button>
      <button
        type="button"
        class="text-button"
        :disabled="busy || loading"
        @click="draft.forEach((item) => (item.visible = true))"
      >
        全部显示
      </button>
      <button
        type="button"
        class="button"
        aria-label="上移所选列"
        :disabled="busy || loading || selectedIndex <= 0"
        @click="move(-1)"
      >
        <ArrowUp :size="14" />上移
      </button>
      <button
        type="button"
        class="button"
        aria-label="下移所选列"
        :disabled="
          busy ||
          loading ||
          selectedIndex < 0 ||
          selectedIndex >= draft.length - 1
        "
        @click="move(1)"
      >
        <ArrowDown :size="14" />下移
      </button>
    </div>
    <p v-if="loading" class="column-settings-hint">正在读取列设置…</p>
    <div class="column-settings-list" role="list" aria-label="列表字段">
      <div class="column-settings-labels">
        <span>顺序 / 字段名</span><span>显示</span>
      </div>
      <div
        v-for="(item, index) in draft"
        :key="item.key"
        class="column-settings-row"
        :class="{ selected: selected === item.key }"
        role="listitem"
        :draggable="!busy && !loading"
        @click="selected = item.key"
        @dragstart="
          dragging = item.key;
          selected = item.key;
          $event.dataTransfer?.setData('text/plain', item.key);
        "
        @dragover.prevent
        @drop.prevent="drop(item.key)"
        @dragend="dragging = ''"
      >
        <button
          type="button"
          class="column-settings-select"
          :aria-label="`选择列 ${labels.get(item.key)}`"
          :aria-pressed="selected === item.key"
          :disabled="busy || loading"
          @click="selected = item.key"
        >
          <GripVertical :size="15" /><span class="column-settings-number">{{
            index + 1
          }}</span
          ><span>{{ labels.get(item.key) }}</span>
        </button>
        <input
          v-model="item.visible"
          type="checkbox"
          role="switch"
          :aria-label="`显示列 ${labels.get(item.key)}`"
          class="column-visibility-switch"
          :disabled="busy || loading"
        />
      </div>
    </div>
    <p v-if="!shown" class="column-settings-hint" role="alert">
      至少保留一个显示列。
    </p>
  </Modal>
</template>
