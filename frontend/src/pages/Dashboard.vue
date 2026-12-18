<script setup lang="ts">
import DashboardNotifications from "../components/DashboardNotifications.vue";
import DashboardAnnouncements from "../components/DashboardAnnouncements.vue";
import IcpFooter from "../components/IcpFooter.vue";
import StatusBadge from "../components/StatusBadge.vue";
import { computed, onMounted, ref } from "vue";
import {
  UsersRound,
  CalendarClock,
  Activity,
  Radio,
  Wallet,
  ShoppingBag,
  ArrowUpRight,
  ArrowRight,
  RefreshCw,
  PackageOpen,
  CircleCheck,
  AlertCircle,
} from "lucide-vue-next";
import { request, money, date } from "../api/http";
import { labels } from "../resources";
import { useSession } from "../stores/session";
const session = useSession(),
  data = ref<any>(null),
  busy = ref(false),
  error = ref("");
async function load() {
  busy.value = true;
  error.value = "";
  try {
    data.value = (await request("/dashboard")).data;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
onMounted(() => {
  if (session.can("dashboard")) void load();
});
const isClient = computed(() => session.actor === "client");
const formatMb = new Intl.NumberFormat("zh-CN", { maximumFractionDigits: 2 });
const trendTitle = computed(() =>
  isClient.value ? "近七日流量趋势" : "近七日订单趋势",
);
const stats = computed(() => data.value?.stats || {});
const cards = computed(() =>
  [
    isClient.value
      ? {
          label: "即将到期卡数",
          value: stats.value.expiringSimCards,
          unit: "张",
          icon: CalendarClock,
          color: "teal",
          note: "本月及随后两个月到期",
        }
      : {
          label: "合作客户",
          value: stats.value.totalAgents,
          unit: "位",
          icon: UsersRound,
          color: "teal",
          note: "共同拓展连接的边界",
        },
    {
      label: "物联卡总数",
      value: stats.value.totalSimCards,
      unit: "张",
      icon: Radio,
      color: "blue",
      note: `其中在用 ${stats.value.activeSimCards ?? "—"} 张`,
    },
    isClient.value
      ? {
          label: "当月已用流量",
          value:
            stats.value.monthlyUsedMb == null
              ? null
              : formatMb.format(stats.value.monthlyUsedMb),
          unit: "MB",
          icon: Activity,
          color: "violet",
          note: "按卡号列表的本月已用流量汇总",
        }
      : {
          label: "客户钱包总余额",
          value:
            stats.value.totalBalance == null
              ? null
              : money(stats.value.totalBalance / 100),
          unit: "元",
          icon: Wallet,
          color: "violet",
          note: "资金明细可在财务中心查看",
        },
    {
      label: "今日新增订单",
      value: stats.value.todayNewOrders,
      unit: "笔",
      icon: ShoppingBag,
      color: "orange",
      note: "每一次合作，都有迹可循",
    },
  ].filter(
    (card) =>
      isClient.value || card.color !== "violet" || session.can("wallets"),
  ),
);
const points = computed(() => {
  const trend: { date: string; value: number | null }[] =
    data.value?.trend?.[isClient.value ? "trafficTrend" : "orderTrend"] ?? [];
  const max = Math.max(1, ...trend.map(({ value }) => value ?? 0));
  return trend.map((day, index) => ({
    ...day,
    x: 24 + index * 78,
    y: 140 - ((day.value ?? 0) / max) * 115,
  }));
});
const hasPoints = computed(() =>
  points.value.some((point) => point.value != null),
);
const completeTrend = computed(() =>
  points.value.every((point) => point.value != null),
);
const path = computed(() =>
  points.value
    .map((point, index) => {
      if (point.value == null) return "";
      const command = points.value[index - 1]?.value == null ? "M" : "L";
      return `${command}${point.x},${point.y}`;
    })
    .join(" "),
);
const totalDist = computed(() =>
  (data.value?.simCardDistribution || []).reduce(
    (sum: number, d: any) => sum + Number(d.count),
    0,
  ),
);
const colors = [
  "#0fa89a",
  "#609aff",
  "#a68ae9",
  "#f6b65b",
  "#f0858b",
  "#b0c2cb",
];
const ring = computed(() => {
  let total = 0;
  const parts = (data.value?.simCardDistribution || []).map(
    (d: any, i: number) => {
      const start = total;
      total += (Number(d.count) / Math.max(totalDist.value, 1)) * 100;
      return `${colors[i % colors.length]} ${start}% ${total}%`;
    },
  );
  return parts.length ? `conic-gradient(${parts.join(",")})` : "#edf2f4";
});
</script>
<template>
  <section class="dashboard">
    <div v-if="!isClient" class="page-heading">
      <div>
        <span class="eyebrow">OVERVIEW</span>
        <h1>工作台<span class="heading-dot">.</span></h1>
        <p>把繁杂交给平台，把时间留给业务。</p>
      </div>
      <button class="button" :disabled="busy" @click="load">
        <RefreshCw :size="16" :class="{ spinning: busy }" />刷新数据
      </button>
    </div>
    <div v-if="error" class="alert error" role="alert">
      <AlertCircle :size="17" />{{ error }}
    </div>
    <template v-if="session.can('dashboard')">
      <section class="welcome-banner">
        <div>
          <span class="welcome-tag"
            ><span class="live-dot" />YOUR CONNECTED WORKSPACE</span
          >
          <h2>你好，{{ session.user?.name }} <span class="wave">✦</span></h2>
          <p>
            每一个连接都值得用心管理，<br
              class="mobile-only"
            />今天也让业务井然有序。
          </p>
          <RouterLink
            v-if="session.can('cards')"
            :to="`/${session.actor}/cards`"
            class="banner-link"
            >查看我的物联卡<ArrowRight :size="17"
          /></RouterLink>
        </div>
        <div class="banner-art" aria-hidden="true">
          <div class="banner-orbit"></div>
          <div class="banner-orbit second"></div>
          <div class="banner-chip"><Radio :size="48" /></div>
          <div class="float-chip chip-a">
            <CircleCheck :size="18" />连接，从容有序
          </div>
          <div class="float-chip chip-b"><span class="live-dot" />万物相联</div>
        </div>
      </section>
      <div class="stat-grid">
        <article v-for="card in cards" :key="card.label" class="stat-card">
          <div class="stat-top">
            <span>{{ card.label }}</span
            ><span class="stat-icon" :class="card.color"
              ><component :is="card.icon" :size="21"
            /></span>
          </div>
          <div class="stat-number">
            <span v-if="busy && !data" class="skeleton number-skeleton"></span
            ><template v-else
              >{{ card.value ?? "—" }}<small>{{ card.unit }}</small></template
            >
          </div>
          <p>{{ card.note }}</p>
        </article>
      </div>
      <div class="chart-grid">
        <section class="panel">
          <header class="panel-heading">
            <div>
              <h2>{{ trendTitle }}</h2>
              <p>
                {{ isClient ? "按已采集的日流量汇总" : "按日汇总新增订单" }}
              </p>
            </div>
            <span class="legend"
              ><i></i>{{ isClient ? "已用流量（MB）" : "新增订单" }}</span
            >
          </header>
          <div class="trend-chart" :aria-label="trendTitle">
            <div v-if="busy && !data" class="skeleton chart-skeleton"></div>
            <template v-else-if="hasPoints"
              ><svg viewBox="0 0 520 180" role="img" :aria-label="trendTitle">
                <defs>
                  <linearGradient id="trend-fill" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="0%" stop-color="#18b2a0" stop-opacity=".2" />
                    <stop offset="100%" stop-color="#18b2a0" stop-opacity="0" />
                  </linearGradient>
                </defs>
                <path
                  v-for="y in [25, 65, 105, 145]"
                  :key="y"
                  :d="`M24,${y} H492`"
                  stroke="#eaf0f1"
                  stroke-dasharray="4 5"
                />
                <path
                  v-if="completeTrend"
                  :d="`${path} L492,145 L24,145 Z`"
                  fill="url(#trend-fill)"
                />
                <path
                  :d="path"
                  fill="none"
                  stroke="#0fa89a"
                  stroke-width="3"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                />
                <g v-for="p in points" :key="p.date">
                  <circle
                    v-if="p.value != null"
                    :cx="p.x"
                    :cy="p.y"
                    r="4"
                    fill="white"
                    stroke="#0fa89a"
                    stroke-width="2"
                  >
                    <title>
                      {{ p.date }}：{{
                        isClient
                          ? `${formatMb.format(p.value)} MB`
                          : `${p.value} 笔`
                      }}
                    </title>
                  </circle>
                  <text
                    :x="p.x"
                    :y="Math.max(12, p.y - 12)"
                    text-anchor="middle"
                    fill="#52736d"
                    font-size="11"
                  >
                    <title v-if="p.value == null">{{ p.date }}：未采集</title>
                    {{
                      p.value == null
                        ? "—"
                        : isClient
                          ? formatMb.format(p.value)
                          : p.value
                    }}
                  </text>
                  <text
                    :x="p.x"
                    y="173"
                    text-anchor="middle"
                    fill="#8b9b9d"
                    font-size="11"
                  >
                    {{ p.date.slice(5) }}
                  </text>
                </g>
              </svg></template
            >
            <div v-else class="empty-state compact">
              {{ isClient && data ? "近七日暂无已采集流量" : "暂无可用数据" }}
            </div>
          </div>
        </section>
        <section class="panel">
          <header class="panel-heading">
            <div>
              <h2>卡片状态分布</h2>
              <p>让每一张卡的状态都有数</p>
            </div>
            <Radio :size="19" class="muted" />
          </header>
          <div class="distribution">
            <div class="donut" :style="{ background: ring }">
              <div>
                <strong>{{ data ? totalDist.toLocaleString() : "—" }}</strong
                ><span>物联卡总数</span>
              </div>
            </div>
            <div v-if="totalDist" class="distribution-legend">
              <div
                v-for="(item, i) in data.simCardDistribution"
                :key="item.status"
              >
                <i
                  :style="{ background: colors[Number(i) % colors.length] }"
                ></i
                ><StatusBadge
                  :value="item.status"
                  :label="labels[item.status] || item.status"
                />
                <strong>{{ Number(item.count).toLocaleString() }}</strong>
              </div>
            </div>
            <p v-else class="empty-note">接入卡片后即可查看状态分布</p>
          </div>
        </section>
      </div>
    </template>
    <div v-if="isClient" class="dashboard-message-cards">
      <DashboardAnnouncements />
      <DashboardNotifications v-if="session.can('notifications')" />
    </div>
    <section v-if="session.can('dashboard')" class="panel recent-panel">
      <header class="panel-heading">
        <div>
          <h2>最近订单</h2>
        </div>
        <div class="heading-actions">
          <div v-if="data?.recentOrders?.length" id="dashboard-order-tools" />
          <RouterLink
            v-if="session.can('orders')"
            :to="`/${session.actor}/orders`"
            class="text-button"
            >查看全部<ArrowUpRight :size="15"
          /></RouterLink>
        </div>
      </header>
      <div v-if="!data?.recentOrders?.length" class="empty-state">
        <PackageOpen :size="38" stroke-width="1.3" /><strong>{{
          busy ? "正在读取订单…" : "暂时还没有订单"
        }}</strong
        ><span>新的业务订单会显示在这里</span>
      </div>
      <div v-else class="list-table table-wrap">
        <ColumnTable
          list-key="Dashboard-1"
          tools-target="#dashboard-order-tools"
        >
          <thead>
            <tr>
              <th>订单编号</th>
              <th class="field-business">客户 / 套餐</th>
              <th>{{ session.actor === "admin" ? "数量" : "采购数量" }}</th>
              <th class="field-finance">订单金额</th>
              <th class="field-state">状态</th>
              <th class="field-state">创建时间</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="order in data.recentOrders" :key="order.id">
              <td class="mono">{{ order.order_no }}</td>
              <td>
                <strong>{{ order.agentName || "—" }}</strong
                ><small class="cell-sub">{{
                  order.productName || "—"
                }}</small>
              </td>
              <td>{{ order.quantity }} 张</td>
              <td class="amount">¥{{ money(order.totalAmount) }}</td>
              <td>
                <StatusBadge :value="order.status" />
              </td>
              <td class="muted">{{ date(order.createdAt) }}</td>
            </tr>
          </tbody>
        </ColumnTable>
      </div>
    </section>
    <IcpFooter />
  </section>
</template>

<style scoped>
.dashboard-message-cards {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 20px;
}
@media (max-width: 720px) {
  .dashboard-message-cards {
    grid-template-columns: minmax(0, 1fr);
  }
}

.dashboard .welcome-banner {
  min-height: 160px;
  padding-block: 14px;
}
.dashboard .banner-art {
  height: 128px;
}
.dashboard .welcome-tag,
.dashboard .banner-link {
  margin-block: 8px 0;
}
.dashboard .recent-panel .panel-heading {
  padding-block: 8px;
}
.dashboard .recent-panel .empty-state {
  min-height: 110px;
  padding: 12px;
  gap: 6px;
}
.dashboard .recent-panel .heading-actions {
  align-items: center;
  flex-wrap: wrap;
  justify-content: flex-end;
}
@media (max-width: 600px) {
  .dashboard .welcome-banner {
    min-height: 148px;
  }
  .dashboard .banner-art {
    height: 112px;
  }
}
</style>
