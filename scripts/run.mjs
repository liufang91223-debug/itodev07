import { spawn } from 'node:child_process'
import { existsSync } from 'node:fs'
import { loadEnvFile } from 'node:process'
import { fileURLToPath } from 'node:url'
import { secretProblem } from './deployment-policy.mjs'

const root = fileURLToPath(new URL('../', import.meta.url))
process.chdir(root)
const environment = process.env.IOT_ENV_FILE || '.env'
if (existsSync(environment)) loadEnvFile(environment)
const env = { ...process.env, DEBUG: 'false', LOGGING_LEVEL_ROOT: process.env.LOGGING_LEVEL_ROOT || 'INFO', LOGGING_LEVEL_ORG_SPRINGFRAMEWORK: process.env.LOGGING_LEVEL_ORG_SPRINGFRAMEWORK || 'INFO' }
const command = process.argv[2]
const children = new Set()
let stopping = false
function stop(code = 0) {
  if (stopping) return
  stopping = true
  for (const child of children) {
    try { process.kill(process.platform === 'win32' ? child.pid : -child.pid, 'SIGTERM') } catch (error) { if (error.code !== 'ESRCH') console.error(error.message) }
  }
  process.exitCode = code
}
process.on('SIGINT', () => stop(130))
process.on('SIGTERM', () => stop(143))
function run(binary, args, cwd = root, extra = {}) {
  return new Promise((resolve, reject) => {
    const child = spawn(binary, args, { cwd, env: { ...env, ...extra }, stdio: 'inherit', detached: process.platform !== 'win32' })
    children.add(child)
    child.on('error', error => { children.delete(child); reject(error) })
    child.on('exit', (code, signal) => { children.delete(child); code === 0 || stopping ? resolve() : reject(new Error(`${binary} 退出：${code ?? signal}`)) })
  })
}
function requireDatabase() {
  for (const key of ['DB_URL', 'DB_USERNAME', 'DB_PASSWORD', 'JWT_SECRET']) if (!env[key]) throw new Error(`缺少 ${key}，先运行 npm run env:init 并配置数据库。`)
  const problem = secretProblem('JWT_SECRET', env.JWT_SECRET, 32)
  if (problem) throw new Error(problem)
}
const frontend = () => run('npm', ['run', 'dev'], `${root}frontend`, { API_PROXY_TARGET: env.API_PROXY_TARGET || `http://127.0.0.1:${env.SERVER_PORT || 8080}` })
const backend = () => run('mvn', ['-f', 'backend/pom.xml', 'spring-boot:run'])
try {
  switch (command) {
    case 'frontend': await frontend(); break
    case 'backend': requireDatabase(); await backend(); break
    case 'dev': requireDatabase(); await Promise.all([backend(), frontend()]); break
    case 'start': requireDatabase(); await run('java', ['-jar', 'backend/target/iot-platform-2.0.0-SNAPSHOT.jar']); break
    case 'build': await run('mvn', ['-B', '-f', 'backend/pom.xml', 'package', '-DskipTests']); await run('npm', ['run', 'build'], `${root}frontend`); break
    case 'test': requireDatabase(); await run('mvn', ['-B', '-f', 'backend/pom.xml', 'verify'], root, {
      IOT_MYSQL_TESTS: 'true', IOT_CMCC_DB_TESTS: 'true', IOT_POOL_DB_TESTS: 'true',
      IOT_INBOUND_DB_TESTS: 'true', IOT_CARRIER_PRODUCT_DB_TESTS: 'true',
      IOT_CARRIER_JOB_DB_TESTS: 'true', CARRIER_WORKER_ENABLED: 'false', CARRIER_SCHEDULER_ENABLED: 'false'
    }); break
    case 'dictionary':
      for (const key of ['DB_URL', 'DB_USERNAME', 'DB_PASSWORD']) if (!env[key]) throw new Error(`缺少 ${key}，请配置独立空验证库。`)
      if (!/^jdbc:mysql:\/\/[^/]+\/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\?.*)?$/.test(env.DB_URL)) throw new Error('字典迁移验收仅允许 *_verify_* 独立空数据库。')
      await run('mvn', ['-B', '-f', 'backend/pom.xml', 'test', '-Dtest=DictionaryMigrationDatabaseTest'], root, { IOT_DICTIONARY_DB_TESTS: 'true' }); break
    case 'e2e':
      requireDatabase()
      if (!/jdbc:mysql:\/\/[^/]+\/[a-zA-Z0-9_]*_verify_[a-zA-Z0-9_]+(?:\?.*)?$/.test(env.DB_URL)) throw new Error('浏览器验收仅允许 *_verify_* 隔离数据库，且必须连接对应测试后端。')
      await run('npm', ['run', 'test:e2e'], `${root}frontend`, { E2E_API_URL: env.E2E_API_URL || `http://127.0.0.1:${env.SERVER_PORT || 8080}` }); break
    default: throw new Error('支持命令：dev、backend、frontend、start、build、test、dictionary、e2e')
  }
} catch (error) { console.error(error.message); stop(1) }
