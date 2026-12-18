import { onDeactivated, onScopeDispose, shallowRef } from "vue";

const pending = shallowRef<{ message: string; resolve: (confirmed: boolean) => void }>();
export const warningConfirmation = pending;

export function finishWarningConfirmation(confirmed: boolean) {
  const request = pending.value;
  pending.value = undefined;
  request?.resolve(confirmed);
}

export function useWarningConfirmation() {
  let current: typeof pending.value;
  function cancel() {
    if (current && pending.value === current) finishWarningConfirmation(false);
  }
  onDeactivated(cancel);
  onScopeDispose(cancel);
  return (message: string) => new Promise<boolean>((resolve) => {
    if (pending.value) {
      resolve(false);
      return;
    }
    current = { message, resolve };
    pending.value = current;
  });
}
