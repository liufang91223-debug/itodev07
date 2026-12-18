<script setup lang="ts">
import { onMounted, ref } from "vue";
import { Bell } from "lucide-vue-next";
import { date, request, type Row } from "../api/http";
import Modal from "./Modal.vue";

const rows = ref<Row[]>([]);
const unread = ref(0);
const selected = ref<Row>();
const busy = ref(false);
const marking = ref(false);
const error = ref("");

async function load() {
  if (busy.value || marking.value) return;
  busy.value = true;
  error.value = "";
  try {
    const [recent, unreadMessages] = await Promise.all([
      request("/notifications?size=5"),
      request("/notifications?size=1&is_read=0"),
    ]);
    rows.value = recent.items;
    unread.value = unreadMessages.total;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}

async function view(row: Row) {
  selected.value = row;
  if (row.isRead) return;
  error.value = "";
  marking.value = true;
  try {
    await request(`/notifications/${row.id}/read`, { method: "POST" });
    row.isRead = true;
    unread.value = Math.max(0, unread.value - 1);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    marking.value = false;
  }
}

onMounted(() => void load());
</script>

<template>
  <section
    class="panel dashboard-notifications"
    aria-labelledby="dashboard-notifications-title"
  >
    <div class="panel-heading">
      <h3 id="dashboard-notifications-title">
        <Bell :size="18" /> 消息通知
        <span v-if="unread" class="unread-count">{{ unread }} 条未读</span>
      </h3>
      <RouterLink class="button" to="/client/notifications">查看全部</RouterLink>
    </div>
    <p v-if="error" class="alert error" role="alert">{{ error }}</p>
    <ul v-if="rows.length">
      <li v-for="row in rows" :key="row.id">
        <button
          type="button"
          class="notification-link"
          :disabled="busy || marking"
          aria-haspopup="dialog"
          @click="view(row)"
        >
          <span v-if="!row.isRead" class="unread-dot" aria-label="未读"></span>
          <span class="notification-type">{{ row.title || "消息通知" }}</span>
          <span class="notification-preview">{{ row.content }}</span>
        </button>
        <time :datetime="row.created_at">{{ date(row.created_at) }}</time>
      </li>
    </ul>
    <p v-else-if="!error" class="message-empty" :aria-busy="busy">
      {{ busy ? "加载中…" : "暂无消息通知" }}
    </p>
  </section>
  <Modal
    :open="!!selected"
    :title="selected?.title || '消息通知'"
    @close="selected = undefined"
  >
    <article v-if="selected">
      <time :datetime="selected.created_at">{{ date(selected.created_at) }}</time>
      <p class="notification-content">{{ selected.content }}</p>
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

.panel-heading,
h3,
li,
.notification-link {
  display: flex;
  align-items: center;
}
.panel-heading {
  justify-content: space-between;
  gap: 12px;
}
h3 {
  flex-wrap: wrap;
  gap: 8px;
  margin: 0;
}
ul {
  list-style: none;
  margin: 0;
  padding: 0 20px;
}
li {
  gap: 12px;
  padding: 10px 0;
  border-top: 1px solid #eaf0f1;
}
.notification-link {
  flex: 1;
  min-width: 0;
  gap: 8px;
  border: 0;
  background: transparent;
  padding: 0;
  text-align: left;
  color: #087d72;
  cursor: pointer;
}
.notification-link:hover {
  text-decoration: underline;
}
.notification-type,
time {
  white-space: nowrap;
}
.notification-preview {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.unread-count {
  color: #087d72;
  font-size: 0.8rem;
}
.unread-dot {
  flex: 0 0 7px;
  height: 7px;
  border-radius: 50%;
  background: currentColor;
}
time {
  color: #526770;
  font-size: 0.85rem;
}
.notification-content {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
@media (max-width: 540px) {
  li {
    flex-wrap: wrap;
    gap: 4px;
  }
  .notification-link {
    flex-basis: 100%;
  }
}
</style>
