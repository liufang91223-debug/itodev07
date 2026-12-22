<script setup lang="ts">
import { onMounted, ref } from "vue";
import { request, type Row } from "../api/http";
import Modal from "./Modal.vue";
const props = defineProps<{ agentId: number }>();
const emit = defineEmits<{ close: [] }>();
const settings = ref<Row>({api_enabled:0,whitelist_exempt:0,query_rate_limit:"20次/秒",batch_limit:1000});
const interfaces = ref<Row[]>([]);
const bot = ref<Row>({});
const busy = ref(true), error = ref(""), saved = ref(false);
const path = `/agents/${props.agentId}/development`;
function apply(data: Row) {
  settings.value = {...settings.value,...data.settings};
  interfaces.value = data.interfaces;
  bot.value = {enabled:0,...data.feishu};
}
onMounted(async () => {
  try { apply((await request(path)).data); }
  catch(e) { error.value = String((e as Error).message); }
  finally { busy.value = false; }
});
async function save() {
  busy.value = true; error.value = ""; saved.value = false;
  try {
    apply((await request(path,{method:"PUT",body:JSON.stringify({...settings.value,interfaces:interfaces.value.filter(i=>Number(i.enabled)===1).map(i=>i.code),feishu:bot.value})})).data);
    saved.value = true;
  } catch(e) { error.value = (e as Error).message; }
  finally { busy.value = false; }
}
</script>
<template>
  <Modal open wide configuration title="客户开发信息" @close="emit('close')">
    <template #actions>
      <button class="button modal-dismiss" @click="emit('close')">关闭</button>
      <button class="button primary" :disabled="busy" @click="save">保存配置</button>
    </template>
    <div v-if="error" role="alert" class="dev-error">{{error}}</div>
    <p v-if="saved" role="status">配置已保存</p>
    <section class="dev-section">
      <h3>开放查询 API</h3>
      <p>首次保存生成 API ID 和密钥。客户仅能查询本单位及授权下级单位的数据。</p>
      <label><input type="checkbox" v-model="settings.api_enabled" :true-value="1" :false-value="0"> 启用开放 API</label>
      <div class="dev-grid">
        <label>API ID<input readonly :value="settings.api_id || '保存后生成'"></label>
        <label>API Secret<input readonly :value="settings.api_secret || '保存后生成'"></label>
        <label>查询频率<input v-model="settings.query_rate_limit"></label>
        <label>批量上限<input type="number" min="1" max="5000" v-model.number="settings.batch_limit"></label>
      </div>
      <a href="/open-api.md" target="_blank" rel="noreferrer">下载开放 API 接口文档</a>
    </section>
    <section class="dev-section">
      <h3>IP 白名单</h3>
      <label><input type="checkbox" v-model="settings.whitelist_exempt" :true-value="1" :false-value="0"> 免除 IP 白名单校验</label>
      <div class="dev-grid"><label v-for="i in 10" :key="i">IP {{i}}<input v-model="settings['ip_whitelist_'+i]" placeholder="IP 地址或 CIDR"></label></div>
    </section>
    <section class="dev-section">
      <h3>接口授权</h3>
      <div class="dev-grid"><label v-for="item in interfaces" :key="item.code"><input type="checkbox" v-model="item.enabled" :true-value="1" :false-value="0"> {{item.name}}</label></div>
    </section>
    <section class="dev-section">
      <h3>飞书机器人</h3>
      <p>绑定客户专属飞书应用和群聊，群内 @机器人 并输入 ICCID 即可查询卡片及流量。</p>
      <label><input type="checkbox" v-model="bot.enabled" :true-value="1" :false-value="0"> 启用飞书机器人</label>
      <p>事件回调地址：{{ `/api/open/v1/feishu/events/${agentId}` }}</p>
      <div class="dev-grid">
        <label>App ID<input v-model="bot.app_id"></label>
        <label>App Secret<input type="password" autocomplete="new-password" v-model="bot.app_secret"></label>
        <label>Verification Token<input type="password" autocomplete="new-password" v-model="bot.verification_token"></label>
        <label>群 Chat ID<input v-model="bot.chat_id"></label>
        <label>机器人 Open ID<input v-model="bot.bot_open_id"></label>
      </div>
    </section>
  </Modal>
</template>
<style scoped>
.dev-section {padding:16px; border:1px solid #dce6e5; border-radius:10px; margin-bottom:12px;}
.dev-section h3 {margin:0 0 12px; font-size:16px;}
.dev-section p {color:#576d70; margin:0 0 12px;}
.dev-grid {display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:12px;margin:12px 0;}
.dev-grid label {display:flex;gap:8px;align-items:center;flex-wrap:wrap;}
.dev-grid input:not([type=checkbox]) {width:100%;}
.dev-error {padding:12px;color:#a32121;background:#fff0ef;}
</style>
