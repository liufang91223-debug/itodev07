// Explicit live, read-only probe through the platform. Credentials arrive on stdin, never argv/files.
import { loadEnvFile } from 'node:process'
import { readFileSync, writeFileSync, mkdirSync, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { execFileSync } from 'node:child_process'

if (!process.argv.includes('--live')) throw Error('Actual carrier calls require --live.')
loadEnvFile(process.env.IOT_ENV_FILE || '.env')
const connection = new URL(process.env.DB_URL.slice(5))
const database = connection.pathname.slice(1)
if (!/^[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+$/.test(database)) throw Error('Use a verification database.')
const config = JSON.parse(readFileSync(0, 'utf8'))
if (!config.appid || !config.password || !Array.isArray(config.iccids)
    || config.iccids.length < 1 || config.iccids.length > 10
    || config.iccids.some(v => typeof v !== 'string' || !/^[0-9]{18,22}$/.test(v)))
  throw Error('Invalid probe input.')
const temporary = mkdtempSync(join(tmpdir(), 'iot-live-probe-'))
const options = join(temporary, 'client.cnf')
const quote = value => `"${value.replaceAll('\\', '\\\\').replaceAll('"', '\\"').replaceAll('\n', '\\n').replaceAll('\r', '\\r')}"`
writeFileSync(options, `[client]\nuser=${quote(process.env.DB_USERNAME)}\npassword=${quote(process.env.DB_PASSWORD)}\n`, { mode: 0o600 })
function sql(input) {
  return execFileSync(process.env.MYSQL_BIN || 'mysql', [`--defaults-extra-file=${options}`,
    '--protocol=tcp', `--host=${connection.hostname}`, `--port=${connection.port || 3306}`,
    '--default-character-set=utf8mb4', '--batch', '--raw', '--skip-column-names', database],
  { input, encoding: 'utf8', stdio: ['pipe', 'pipe', 'pipe'] }).trim()
}
const base = `http://127.0.0.1:${process.env.SERVER_PORT || 8080}/api/v1/admin`
let jwt, supplier, account
async function api(path, body, method = body ? 'POST' : 'GET') {
  const response = await fetch(base + path, { method,
    headers: { 'Content-Type': 'application/json', ...(jwt ? { Authorization: `Bearer ${jwt}` } : {}) },
    ...(body ? { body: JSON.stringify(body) } : {}), signal: AbortSignal.timeout(90000) })
  const envelope = await response.json()
  if (!response.ok || envelope.code !== 0) throw Error(`Local API failed: ${response.status}`)
  return envelope.data
}
const report = { started_at: new Date().toISOString(), mode: 'live read-only, sync=false',
  results: [], calls: [], credentials_removed: false }
let failed = false
try {
  // Verify DB access before creating fixtures, so credentials can be removed afterwards.
  sql('SELECT 1;')
  jwt = (await api('/auth/login', { login_account: process.env.BOOTSTRAP_ACCOUNT,
    password: process.env.BOOTSTRAP_PASSWORD })).token
  const marker = Date.now()
  supplier = (await api('/suppliers', { name: `接口联调临时供应商${marker}`,
    code: `probe_${marker}`, status: 1 })).id
  account = (await api('/carrier-accounts', { name: `移动接口临时联调${marker}`, supplier_id: supplier,
    carrier_type: '移动', auth_method: 'appid_password', account_type: '运营商API', status: 1,
    api_enabled: 1, api_app_code: config.appid, api_password: config.password })).id
  for (const iccid of config.iccids) {
    const started = Date.now()
    const result = await api(`/cmcc/accounts/${account}/query`, { iccid, query: 'details', sync: false })
    report.results.push({ ...result, elapsed_ms: Date.now() - started })
    console.log(JSON.stringify({ iccid, complete: result.complete, reading: result.reading, errors: result.errors }))
    const errors = Object.values(result.errors || {})
    if (!Object.keys(result.reading || {}).length && errors.length
        && errors.every(v => /Token|12021|transport_error|http_429|S00004|S10011/.test(v))) {
      report.stopped_reason = 'Authentication, transport or quota failure; stopped further cards.'
      break
    }
  }
} catch {
  failed = true
  report.local_error = 'Probe stopped due to local API or transport failure; credentials omitted.'
} finally {
  try {
    if (account) {
      const rows = sql(`SELECT JSON_OBJECT('iccid',iccid,'event',event_name,'status',status,'retry',retry_count,'metadata',event_content) FROM api_call_logs WHERE carrier_account_id=${Number(account)} ORDER BY id;`)
      report.calls = rows ? rows.split('\n').map(row => JSON.parse(row)) : []
    }
  } catch { failed = true; report.log_read_failed = true }
  if (account) {
    try { await api(`/carrier-accounts/${account}`, { api_enabled: 0 }, 'PUT') }
    catch { failed = true; report.cache_invalidation_failed = true }
  }
  try {
    // Only this invocation's newly-created fixtures are removed; live call logs remain without credentials.
    sql(`START TRANSACTION;
      ${account ? `DELETE FROM one_link_tokens WHERE carrier_account_id=${Number(account)};
        UPDATE api_call_logs SET carrier_account_id=NULL WHERE carrier_account_id=${Number(account)};
        DELETE FROM carrier_accounts WHERE id=${Number(account)};` : ''}
      ${supplier ? `DELETE FROM suppliers WHERE id=${Number(supplier)};` : ''}
      COMMIT;`)
    report.credentials_removed = true
  } catch { failed = true; report.cleanup_failed = true }
  config.password = undefined; jwt = undefined
  rmSync(temporary, { recursive: true, force: true })
  report.finished_at = new Date().toISOString()
  mkdirSync('test-artifacts', { recursive: true })
  writeFileSync('test-artifacts/cmcc-live-probe.json', JSON.stringify(report, null, 2) + '\n', { mode: 0o600 })
  console.log(JSON.stringify({ tested: report.results.length, requested: config.iccids.length,
    actual_calls: report.calls.length, credentials_removed: report.credentials_removed,
    stopped_reason: report.stopped_reason, local_error: report.local_error,
    cleanup_failed: report.cleanup_failed, report: 'test-artifacts/cmcc-live-probe.json' }))
}
if (failed) process.exitCode = 1
