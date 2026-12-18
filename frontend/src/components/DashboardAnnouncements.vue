<script setup lang="ts">
import { onMounted, ref } from "vue";
import { Megaphone } from "lucide-vue-next";
import { date, request, type Row } from "../api/http";
import Modal from "./Modal.vue";

const pageSize = 5;
const rows = ref<Row[]>([]);
const total = ref(0);
const page = ref(1);
const expanded = ref(false);
const busy = ref(false);
const error = ref("");
const selected = ref<Row>();
const detailBusy = ref(false);

async function load(nextPage = 1) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    let result = await request(
      `/announcements?page=${nextPage}&size=${pageSize}`,
    );
    if (nextPage > 1 && !result.items.length) {
      nextPage = Math.max(1, Math.ceil(result.total / pageSize));
      result = await request(
        `/announcements?page=${nextPage}&size=${pageSize}`,
      );
    }
    rows.value = result.items;
    total.value = result.total;
    page.value = nextPage;
  } catch (e) {
    rows.value = [];
    total.value = 0;
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}

async function view(id: number) {
  if (detailBusy.value) return;
  detailBusy.value = true;
  error.value = "";
  try {
    selected.value = (await request(`/announcements/${id}`)).data;
  } catch (e) {
    const message = (e as Error).message;
    await load(page.value);
    error.value ||= message;
  } finally {
    detailBusy.value = false;
  }
}

function toggleExpanded() {
  expanded.value = !expanded.value;
  if (!expanded.value && page.value > 1) void load();
}

onMounted(() => void load());
</script>

<template>
  <section
    class="panel dashboard-announcements"
    aria-labelledby="dashboard-announcements-title"
  >
    <div class="panel-heading">
      <h3 id="dashboard-announcements-title"><Megaphone :size="18" /> 公告</h3>
      <button
        v-if="total > pageSize"
        class="button"
        type="button"
        :disabled="busy"
        @click="toggleExpanded"
      >
        {{ expanded ? "收起" : `查看全部（${total} 条）` }}
      </button>
    </div>
    <p v-if="error" class="alert error" role="alert">{{ error }}</p>
    <ul v-if="rows.length">
      <li v-for="row in rows" :key="row.id">
        <div class="announcement-row">
          <span class="announcement-priority" :data-priority="row.priority">{{
            row.priority || "普通"
          }}</span>
          <button
            type="button"
            class="announcement-title"
            :disabled="detailBusy"
            @click="view(row.id)"
          >
            {{ row.title }}
          </button>
          <time :datetime="row.published_at">{{ date(row.published_at) }}</time>
        </div>
        <p class="announcement-content">{{ row.content }}</p>
      </li>
    </ul>
    <p v-else-if="!error" class="message-empty" :aria-busy="busy">
      {{ busy ? "加载中…" : "暂无有效公告" }}
    </p>
    <div v-if="expanded && total > pageSize" class="announcement-pagination">
      <button
        class="button"
        type="button"
        :disabled="busy || page === 1"
        @click="load(page - 1)"
      >
        上一页
      </button>
      <span>{{ page }} / {{ Math.ceil(total / pageSize) }}</span>
      <button
        class="button"
        type="button"
        :disabled="busy || page * pageSize >= total"
        @click="load(page + 1)"
      >
        下一页
      </button>
    </div>
  </section>
  <Modal
    :open="!!selected"
    :title="selected?.title || '公告详情'"
    wide
    @close="selected = undefined"
  >
    <article v-if="selected" class="announcement-detail">
      <div class="announcement-meta">
        <span
          class="announcement-priority"
          :data-priority="selected.priority"
          >{{ selected.priority || "普通" }}</span
        >
        <span>{{ selected.creator }}</span>
        <time :datetime="selected.published_at">{{
          date(selected.published_at)
        }}</time>
      </div>
      <p>{{ selected.content }}</p>
    </article>
  </Modal>
</template>

<style scoped>
.message-empty {
  margin: 0;
  padding: 20px;
  color: #526770;
  text-align: center;
}

.dashboard-announcements .panel-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.dashboard-announcements h3 {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0;
}
.dashboard-announcements ul {
  list-style: none;
  margin: 0;
  padding: 0 20px;
}
.dashboard-announcements li {
  padding: 10px 0;
  border-top: 1px solid #eaf0f1;
}
.announcement-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
}
.announcement-title {
  flex: 1 1 10rem;
  min-width: 0;
  border: 0;
  background: transparent;
  padding: 0;
  text-align: left;
  color: #087d72;
  cursor: pointer;
  overflow-wrap: anywhere;
}
.announcement-title:hover {
  text-decoration: underline;
}
.announcement-priority {
  background: #edf4f5;
  color: #45606a;
  border-radius: 4px;
  padding: 2px 7px;
  white-space: nowrap;
}
.announcement-priority[data-priority="紧急"] {
  color: #a52525;
  background: #fcebea;
}
.announcement-priority[data-priority="重要"] {
  color: #825400;
  background: #fff3d9;
}
.announcement-meta,
.announcement-pagination {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}
.announcement-pagination {
  justify-content: flex-end;
  padding: 10px 20px;
}
.announcement-content {
  margin: 8px 0 0;
}
.announcement-content,
.announcement-detail p {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
time {
  color: #526770;
  font-size: 0.85rem;
}
</style>
