<script setup lang="ts">
import { computed, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref } from 'vue';
import { CalendarDays, ChevronLeft, ChevronRight, X } from 'lucide-vue-next';

const props = withDefaults(defineProps<{ start?: string; end?: string; label: string }>(), { start: '', end: '' });
const emit = defineEmits<{ 'update:start': [value: string]; 'update:end': [value: string] }>();
const root = ref<HTMLElement>();
const popup = ref<HTMLElement>();
const opened = ref(false);
const choosingEnd = ref(false);
const anchor = ref(new Date(new Date().getFullYear(), new Date().getMonth(), 1));
const position = ref({ left: 0, top: 0 });
const weekdays = ['日', '一', '二', '三', '四', '五', '六'];
function format(d: Date) { return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`; }
function parse(value: string) { const [y, m, d] = value.split('-').map(Number); return new Date(y!, m! - 1, d!); }
function month(offset: number) { return new Date(anchor.value.getFullYear(), anchor.value.getMonth() + offset, 1); }
function days(offset: number) {
  const first = month(offset), start = new Date(first.getFullYear(), first.getMonth(), 1 - first.getDay());
  return Array.from({ length: 42 }, (_, i) => { const date = new Date(start.getFullYear(), start.getMonth(), start.getDate() + i); return { value: format(date), day: date.getDate(), outside: date.getMonth() !== first.getMonth() }; });
}
const months = computed(() => [0, 1].map(i => ({ title: `${month(i).getFullYear()} 年 ${month(i).getMonth() + 1} 月`, days: days(i) })));
function move(n: number) { anchor.value = month(n); }
function updatePosition() {
  const rect = root.value?.getBoundingClientRect(); if (!rect) return;
  const width = Math.min(650, window.innerWidth - 16);
  position.value = { left: Math.max(8, Math.min(rect.left, window.innerWidth - width - 8)), top: Math.max(8, Math.min(rect.bottom + 4, window.innerHeight - (window.innerWidth < 650 ? 440 : 360) - 8)) };
}
async function toggle() {
  opened.value = !opened.value; choosingEnd.value = false;
  if (opened.value) { const d = props.start ? parse(props.start) : new Date(); anchor.value = new Date(d.getFullYear(), d.getMonth(), 1); await nextTick(); popup.value?.showPopover(); updatePosition(); }
}
function choose(value: string) {
  if (!choosingEnd.value) { emit('update:start', value); emit('update:end', ''); choosingEnd.value = true; }
  else { if (value < props.start) { emit('update:start', value); emit('update:end', props.start); } else emit('update:end', value); opened.value = false; choosingEnd.value = false; }
}
function preset(kind: 'week' | 'month' | 'quarter') {
  const end = new Date(), start = new Date(end.getFullYear(), end.getMonth(), end.getDate());
  if (kind === 'week') start.setDate(start.getDate() - 6);
  else { const day = start.getDate(); start.setDate(1); start.setMonth(start.getMonth() - (kind === 'month' ? 1 : 3)); start.setDate(Math.min(day, new Date(start.getFullYear(), start.getMonth() + 1, 0).getDate())); }
  emit('update:start', format(start)); emit('update:end', format(end)); opened.value = false;
}
function clear() { emit('update:start', ''); emit('update:end', ''); opened.value = false; }
function outside(event: MouseEvent) { const target = event.target as Node; if (!root.value?.contains(target) && !popup.value?.contains(target)) opened.value = false; }
function keydown(event: KeyboardEvent) { if (event.key === 'Escape' && opened.value) { event.preventDefault(); event.stopPropagation(); opened.value = false; } }
function attach() { document.addEventListener('mousedown', outside); document.addEventListener('keydown', keydown); window.addEventListener('resize', updatePosition); window.addEventListener('scroll', updatePosition, true); }
function detach() {
  opened.value = false; document.removeEventListener('mousedown', outside); document.removeEventListener('keydown', keydown); window.removeEventListener('resize', updatePosition); window.removeEventListener('scroll', updatePosition, true); }
onMounted(attach);
onActivated(attach);
onDeactivated(detach);
onBeforeUnmount(detach);
</script>

<template>
  <div ref="root" class="date-range-picker">
    <button type="button" class="date-range-trigger" :aria-label="label + '日期范围'" :aria-expanded="opened" @click="toggle"><CalendarDays :size="15" /><span :class="{ placeholder: !start }">{{ start || '开始日期' }}</span><span class="separator">—</span><span :class="{ placeholder: !end }">{{ end || '结束日期' }}</span></button>
    <button v-if="start || end" type="button" class="date-range-clear" :aria-label="'清除' + label" @click="clear"><X :size="14" /></button>
    <Teleport :to="root?.closest('dialog') || 'body'"><div v-if="opened" ref="popup" popover="manual" class="date-range-popup" :style="{ left: position.left + 'px', top: position.top + 'px' }" role="dialog" :aria-label="label + '日期选择'">
      <div class="date-range-presets"><button type="button" @click="preset('week')">最近一周</button><button type="button" @click="preset('month')">最近一个月</button><button type="button" @click="preset('quarter')">最近三个月</button></div>
      <div class="date-range-calendars"><div v-for="(calendar, index) in months" :key="index" class="date-range-month"><div class="date-range-month-heading"><button v-if="index === 0" type="button" aria-label="上个月" @click="move(-1)"><ChevronLeft :size="16" /></button><span>{{ calendar.title }}</span><button v-if="index === 1" type="button" aria-label="下个月" @click="move(1)"><ChevronRight :size="16" /></button></div><div class="date-range-grid"><span v-for="day in weekdays" :key="day" class="weekday">{{ day }}</span><button v-for="day in calendar.days" :key="day.value" type="button" :aria-label="day.value" :class="{ outside: day.outside, selected: day.value === start || day.value === end, between: start && end && day.value > start && day.value < end }" @click="choose(day.value)">{{ day.day }}</button></div></div></div>
    </div></Teleport>
  </div>
</template>
<style scoped>
.date-range-picker{position:relative;min-width:0;flex:1}.date-range-trigger{width:100%;height:34px;display:flex;align-items:center;gap:7px;background:#fff;border:1px solid #dce3e7;border-radius:5px;padding:0 9px;color:#39444b;white-space:nowrap;font:inherit;cursor:pointer}.date-range-trigger span:not(.separator){flex:1;text-align:center}.date-range-trigger .placeholder{color:#a8b0b5}.date-range-clear{position:absolute;right:2px;top:5px;border:0;background:white;color:#89969c;cursor:pointer}.date-range-popup{position:fixed;margin:0;right:auto;bottom:auto;z-index:2000;display:flex;width:min(650px,calc(100vw - 16px));background:#fff;border:1px solid #dce3e7;border-radius:5px;box-shadow:0 8px 28px #0003;padding:10px}.date-range-presets{display:flex;flex-direction:column;gap:5px;flex:0 0 100px;border-right:1px solid #e9edf0}.date-range-presets button,.date-range-month-heading button{background:none;border:0;cursor:pointer;color:#51616b;padding:6px;text-align:left}.date-range-presets button:hover{color:#008f82}.date-range-calendars{display:flex;flex:1;min-width:0}.date-range-month{flex:1;min-width:0;padding:0 8px}.date-range-month+.date-range-month{border-left:1px solid #edf0f2}.date-range-month-heading{display:flex;align-items:center;justify-content:space-between;height:34px}.date-range-month-heading span{flex:1;text-align:center;font-weight:600}.date-range-grid{display:grid;grid-template-columns:repeat(7,1fr);text-align:center;gap:2px}.date-range-grid .weekday{padding:6px 0;color:#77848b}.date-range-grid button{height:29px;padding:0;border:0;background:transparent;border-radius:4px;color:#35424a;cursor:pointer}.date-range-grid button.outside{color:#bcc4c8}.date-range-grid button.between{background:#e2f5f2}.date-range-grid button.selected,.date-range-grid button:hover{background:#079a8b;color:#fff}@media(max-width:650px){.date-range-popup{display:block;max-height:calc(100vh - 16px);overflow:auto}.date-range-presets{flex-direction:row;border-right:0;border-bottom:1px solid #e9edf0}.date-range-month{padding:0 3px}.date-range-grid button{height:27px}}
</style>
