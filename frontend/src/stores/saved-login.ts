type LoginArea = "admin" | "client";
interface SavedLogin {
  account: string;
  password: string;
}
const key = (area: LoginArea) => `iot_saved_login_${area}`;

export function clearSavedLogin(area: LoginArea) {
  try {
    localStorage.removeItem(key(area));
  } catch {
    // Browser storage may be disabled; signing in must still work.
  }
}

export function readSavedLogin(area: LoginArea): SavedLogin | null {
  try {
    const raw = localStorage.getItem(key(area));
    if (!raw) return null;
    const saved = JSON.parse(raw);
    if (
      typeof saved?.account === "string" &&
      saved.account.length > 0 &&
      saved.account.length <= 100 &&
      typeof saved?.password === "string" &&
      saved.password.length > 0 &&
      saved.password.length <= 1024
    )
      return { account: saved.account, password: saved.password };
  } catch {
    // Ignore corrupt data or unavailable storage.
  }
  clearSavedLogin(area);
  return null;
}

export function saveLogin(area: LoginArea, saved: SavedLogin) {
  try {
    localStorage.setItem(key(area), JSON.stringify(saved));
  } catch {
    // Caching is optional and must not turn a successful login into a failure.
  }
}
