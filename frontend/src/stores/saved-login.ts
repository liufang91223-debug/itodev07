type LoginArea = "admin" | "client";
interface SavedLogin {
  account: string;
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
      saved.account.length <= 100
    ) {
      const login = { account: saved.account };
      // Remove plaintext passwords saved by older versions as soon as they are read.
      saveLogin(area, login);
      return login;
    }
  } catch {
    // Ignore corrupt data or unavailable storage.
  }
  clearSavedLogin(area);
  return null;
}

export function saveLogin(area: LoginArea, saved: SavedLogin) {
  try {
    localStorage.setItem(key(area), JSON.stringify({ account: saved.account }));
  } catch {
    // Caching is optional and must not turn a successful login into a failure.
  }
}

// Migrate both login areas even if the user only visits one of them.
export function migrateSavedLogins() {
  readSavedLogin("admin");
  readSavedLogin("client");
}
