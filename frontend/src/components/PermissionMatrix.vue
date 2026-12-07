<script setup lang="ts">
import { computed } from "vue";
import { permissionKey } from "../stores/session";

const props = defineProps<{
  menus: { key: string; title: string }[];
  actions: [string, string][];
  disabled?: boolean;
}>();
const permissions = defineModel<Record<string, Record<string, boolean>>>({ required: true });
function cells(menu?: string, action?: string) {
  return props.menus.filter(m => !menu || m.key === menu).flatMap(m =>
    props.actions.filter(a => !action || a[0] === action).map(a => [permissionKey(m.key), a[0]] as const));
}
function state(menu?: string, action?: string) {
  const group = cells(menu, action);
  const selected = group.filter(([m, a]) => permissions.value[m]?.[a] === true).length;
  return { checked: group.length > 0 && selected === group.length, indeterminate: selected > 0 && selected < group.length };
}
function toggle(event: Event, menu?: string, action?: string) {
  const checked = (event.target as HTMLInputElement).checked;
  for (const [m, a] of cells(menu, action)) (permissions.value[m] ||= {})[a] = checked;
}
const selectedCount = computed(() => cells().filter(([m, a]) => permissions.value[m]?.[a] === true).length);
</script>

<template>
  <div class="permission-toolbar">
    <label><input type="checkbox" v-bind="state()" :disabled="disabled" aria-label="全选所有权限" @change="toggle($event)" />全选所有权限</label>
    <span class="muted">已选 {{ selectedCount }} 项 · 可按菜单或操作批量勾选</span>
  </div>
  <div class="table-wrap">
    <table class="permission-table">
      <thead><tr>
        <th>菜单 / 全选</th>
        <th v-for="a in actions" :key="a[0]"><label><input type="checkbox" v-bind="state(undefined, a[0])" :disabled="disabled" :aria-label="`全选${a[1]}权限`" @change="toggle($event, undefined, a[0])" />{{ a[1] }}</label></th>
      </tr></thead>
      <tbody><tr v-for="m in menus" :key="m.key">
        <th><label><input type="checkbox" v-bind="state(m.key)" :disabled="disabled" :aria-label="`全选${m.title}权限`" @change="toggle($event, m.key)" />{{ m.title }}</label></th>
        <td v-for="a in actions" :key="a[0]"><input :checked="permissions[permissionKey(m.key)]?.[a[0]] === true" @change="toggle($event, m.key, a[0])" type="checkbox" :aria-label="`${m.title} ${a[1]}`" :disabled="disabled" /></td>
      </tr></tbody>
    </table>
  </div>
</template>

<style scoped>
.permission-toolbar { display:flex; align-items:center; flex-wrap:wrap; gap:12px; margin:12px 0; }
label { display:inline-flex; align-items:center; gap:7px; cursor:pointer; }
input[type="checkbox"] { flex-shrink:0; accent-color:var(--primary, #0d9488); width:16px; height:16px; }
.permission-table th { white-space:nowrap; }
.permission-table thead th { padding:12px 10px; }
</style>
