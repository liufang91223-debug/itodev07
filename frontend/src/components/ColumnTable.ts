import {
  computed,
  defineComponent,
  getCurrentInstance,
  h,
  onBeforeUnmount,
  onMounted,
  ref,
  shallowRef,
  Teleport,
  watch,
  type PropType,
} from "vue";
import { useRoute } from "vue-router";
import { SlidersHorizontal } from "lucide-vue-next";
import { request } from "../api/http";
import { useSession } from "../stores/session";
import {
  mergeColumnLayout,
  type ColumnChoice,
  type ListColumn,
} from "../columnLayout";
import { flatNodes, layoutTable, tableColumns } from "../columnTableNodes";
import ColumnSettings from "./ColumnSettings.vue";

export default defineComponent({
  name: "ColumnTable",
  inheritAttrs: false,
  props: {
    listKey: { type: String, required: true },
    toolsTarget: { type: String, default: "" },
    newColumnsAfter: Object as PropType<{ anchor: string; keys: string[] }>,
  },
  emits: ["layout-change"],
  setup(props, { slots, attrs, emit }) {
    const instance = getCurrentInstance();
    const route = useRoute();
    const session = useSession();
    const columns = shallowRef<ListColumn[]>([]);
    const saved = ref<ColumnChoice[]>([]);
    const open = ref(false),
      loading = ref(false),
      busy = ref(false),
      ready = ref(false),
      error = ref("");
    const target = shallowRef<Element | null>(null);
    const tableElement = ref<HTMLTableElement | null>(null);
    let ownedToolsHost: HTMLElement | null = null;
    const listKey = computed(
      () => `${route.path.replace(/\/\d+(?=\/|$)/g, "/:id")}|${props.listKey}`,
    );
    watch(
      () =>
        mergeColumnLayout(columns.value, saved.value)
          .filter((item) => item.visible)
          .map((item) => item.key),
      (keys) => emit("layout-change", keys),
      { flush: "post" },
    );
    let generation = 0;
    let mounted = false;
    async function load() {
      const version = ++generation;
      loading.value = true;
      ready.value = false;
      error.value = "";
      saved.value = [];
      try {
        const result = await request<{ columns: ColumnChoice[] }>(
          `/list-preferences?list_key=${encodeURIComponent(listKey.value)}`,
        );
        if (version !== generation) return;
        const choices = Array.isArray(result.data?.columns) ? result.data.columns : [];
        // Preserve saved placement and visibility while inserting newly introduced columns.
        const placement = props.newColumnsAfter;
        const anchorIndex = placement
          ? choices.findIndex((choice) => choice?.key === placement.anchor)
          : -1;
        if (placement && anchorIndex >= 0) {
          const added = placement.keys
            .filter((key) => !choices.some((choice) => choice?.key === key))
            .map((key) => ({ key, visible: true }));
          choices.splice(anchorIndex + 1, 0, ...added);
        }
        saved.value = choices;
        ready.value = true;
      } catch (e) {
        if (version === generation) error.value = (e as Error).message;
      } finally {
        if (version === generation) loading.value = false;
      }
    }
    async function save(value: ColumnChoice[]) {
      if (busy.value || !ready.value) return;
      const version = generation;
      busy.value = true;
      error.value = "";
      try {
        await request(
          `/list-preferences?list_key=${encodeURIComponent(listKey.value)}`,
          { method: "PUT", body: JSON.stringify({ columns: value }) },
        );
        if (version !== generation) return;
        saved.value = value;
        open.value = false;
      } catch (e) {
        if (version === generation) error.value = (e as Error).message;
      } finally {
        busy.value = false;
      }
    }
    watch([listKey, () => session.actor, () => session.user?.id], () => {
      if (mounted) {
        open.value = false;
        void load();
      }
    });
    onMounted(() => {
      mounted = true;
      target.value = props.toolsTarget
        ? document.querySelector(props.toolsTarget)
        : null;
      // Keep the toolbar outside the scrolling region so sticky headers stay aligned.
      const wrapper = tableElement.value?.parentElement;
      if (
        !target.value &&
        wrapper?.matches(".list-table, .table-wrap, .card-table") &&
        wrapper.parentElement
      ) {
        ownedToolsHost = document.createElement("div");
        ownedToolsHost.className = "column-table-tools-host";
        wrapper.parentElement.insertBefore(ownedToolsHost, wrapper);
        target.value = ownedToolsHost;
      }
      void load();
    });
    onBeforeUnmount(() => {
      generation++;
      ownedToolsHost?.remove();
    });
    return () => {
      const nodes = flatNodes(slots.default?.());
      const schema = tableColumns(nodes);
      const editable = schema
        .filter((column) => !column.fixed)
        .map(({ key, label }) => ({ key, label }));
      if (JSON.stringify(editable) !== JSON.stringify(columns.value))
        columns.value = editable;
      const trigger = h("div", { class: "column-table-tools" }, [
        h(
          "button",
          {
            type: "button",
            class: "button column-settings-trigger",
            disabled: loading.value,
            title: error.value || undefined,
            onClick: () => {
              open.value = true;
            },
          },
          [h(SlidersHorizontal, { size: 15 }), "列设置"],
        ),
      ]);
      const table = h(
        "table",
        { ...attrs, ref: tableElement },
        layoutTable(nodes, schema, saved.value),
      );
      table.scopeId = instance?.vnode.scopeId || null;
      return [
        editable.length
          ? target.value
            ? h(Teleport, { to: target.value }, trigger)
            : trigger
          : null,
        table,
        h(
          Teleport,
          { to: "body" },
          h(ColumnSettings, {
            open: open.value,
            columns: columns.value,
            value: mergeColumnLayout(columns.value, saved.value),
            busy: busy.value,
            loading: loading.value,
            ready: ready.value,
            error: error.value,
            onClose: () => {
              if (!busy.value) open.value = false;
            },
            onSave: save,
            onRetry: load,
          }),
        ),
      ];
    };
  },
});
