import {
  defineComponent,
  h,
  inject,
  onActivated,
  onBeforeUnmount,
  onDeactivated,
  provide,
  shallowReactive,
  watch,
  type Component,
  type InjectionKey,
  type Ref,
} from "vue";
import { routeLocationKey, type RouteLocationNormalizedLoaded } from "vue-router";

export interface WorkspacePage {
  path: string;
  route: RouteLocationNormalizedLoaded;
  title: string;
  view: Component;
  name: string;
  state: Map<string, unknown>;
  dirty: () => boolean;
  capture: boolean;
  scroll: number;
  tableScroll: number[][];
}

const pageKey: InjectionKey<WorkspacePage> = Symbol("workspace page");
const editKey: InjectionKey<Set<Readonly<Ref<boolean>>>> = Symbol("workspace edits");

export function keepListState(fields: Record<string, Ref>) {
  const page = inject(pageKey, null);
  if (!page) return;
  for (const [key, field] of Object.entries(fields)) {
    if (page.state.has(key)) {
      field.value = page.state.get(key);
      page.state.delete(key);
    }
  }
  // Read refs on eviction so successful requests completed while hidden are retained.
  onBeforeUnmount(() => {
    if (page.capture) {
      for (const [key, field] of Object.entries(fields)) page.state.set(key, field.value);
    }
  });
}

export function trackWorkspaceEdit(dirty: Readonly<Ref<boolean>>) {
  const edits = inject(editKey, null);
  edits?.add(dirty);
  onBeforeUnmount(() => edits?.delete(dirty));
}

export function workspaceView(page: WorkspacePage) {
  return defineComponent({
    name: page.name,
    props: { component: { type: Object, required: true } },
    setup(props) {
      const scopedRoute = shallowReactive({ ...page.route });
      watch(() => page.route, (next) => Object.assign(scopedRoute, next), { flush: "sync" });
      const edits = new Set<Readonly<Ref<boolean>>>();
      provide(routeLocationKey, scopedRoute);
      provide(pageKey, page);
      provide(editKey, edits);
      let root: HTMLElement | null = null;
      page.dirty = () => [...edits].some((edit) => edit.value) ||
        !!root?.querySelector("dialog[data-workspace-edited]");
      onBeforeUnmount(() => { page.dirty = () => false; });
      function tables() {
        return [...(root?.querySelectorAll<HTMLElement>(".list-table, .table-wrap, .card-table") ?? [])];
      }
      onDeactivated(() => {
        page.tableScroll = tables().map((table) => [table.scrollLeft, table.scrollTop]);
      });
      onActivated(() => {
        tables().forEach((table, index) => {
          const position = page.tableScroll[index];
          if (position) table.scrollTo(position[0], position[1]);
        });
      });
      return () => {
        return h("div", {
          ref: (element) => { root = element as HTMLElement | null; },
          onInputCapture: (event: Event) => {
            const field = event.target as HTMLElement;
            if (field.matches("input:not([type=search]), textarea, select, [contenteditable=true]")) {
              field.closest("dialog[open]")?.setAttribute("data-workspace-edited", "");
            }
          },
        }, [h(props.component)]);
      };
    },
  });
}
