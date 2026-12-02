import { createRouter, createWebHistory } from "vue-router";
import { useSession } from "./stores/session";
import Shell from "./layouts/Shell.vue";
import Login from "./pages/Login.vue";
import Dashboard from "./pages/Dashboard.vue";
import DataPage from "./pages/DataPage.vue";
import Settings from "./pages/Settings.vue";
import NotFound from "./pages/NotFound.vue";
import WalletPage from "./pages/Wallet.vue";
import Purchasing from "./pages/Purchasing.vue";
import PollingRules from "./pages/PollingRules.vue";
import CarrierAccounts from "./pages/CarrierAccounts.vue";
import { resources } from "./resources";
export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/login", component: Login },
    { path: "/:area(admin|client)/login", component: Login },
    {
      path: "/:area(admin|client)",
      component: Shell,
      children: [
        { path: "", component: Dashboard },
        { path: "settings", component: Settings },
        {
          path: ":resource(carrier-accounts)",
          component: CarrierAccounts,
          beforeEnter: (to) => (to.params.area === "admin" ? true : "/client"),
        },
        {
          path: ":resource(api-call-rules)",
          component: PollingRules,
          beforeEnter: (to) => (to.params.area === "admin" ? true : "/client"),
        },
        { path: ":resource(wallets)", component: WalletPage },
        {
          path: ":resource(products|shopping-cart|addresses)",
          component: Purchasing,
        },
        {
          path: ":resource",
          component: DataPage,
          beforeEnter: (to) =>
            resources[String(to.params.resource)] ? true : "/404",
        },
      ],
    },
    {
      path: "/",
      redirect: () => `/${sessionStorage.getItem("iot_area") || "admin"}`,
    },
    { path: "/:pathMatch(.*)*", component: NotFound },
  ],
});
router.beforeEach(async (to) => {
  if (to.path.endsWith("/login") || to.path === "/login" || !to.params.area)
    return true;
  const session = useSession();
  if (!sessionStorage.getItem("iot_token"))
    return { path: `/${to.params.area}/login` };
  try {
    await session.restore();
  } catch {
    session.clear();
    return `/${to.params.area}/login`;
  }
  if (to.params.area !== session.actor) return `/${session.actor}`;
  if (to.path === "/admin" && !session.can("dashboard")) {
    const first = Object.entries(resources).find(
      ([key, item]) =>
        !item.clientOnly &&
        (!item.superOnly || session.isSuper) &&
        session.can(key),
    );
    return first ? `/admin/${first[0]}` : "/admin/settings";
  }
  return true;
});
