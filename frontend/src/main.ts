import { createApp } from "vue";
import { createPinia } from "pinia";
import App from "./App.vue";
import { router } from "./router";
import { useSession } from "./stores/session";
import "./style.css";
const app = createApp(App);
app.use(createPinia());
app.use(router);
app.mount("#app");
window.addEventListener("session-expired", () => {
  const session = useSession();
  const type = session.actor;
  session.clear();
  router.replace(`/${type}/login`);
});
