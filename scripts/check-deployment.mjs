import { readFileSync, statSync } from 'node:fs'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { parseEnv } from 'node:util'
import { spawnSync } from 'node:child_process'
import { validateDeployment } from './deployment-policy.mjs'

const root = fileURLToPath(new URL('../', import.meta.url))
const args = process.argv.slice(2)
let environment = process.env.IOT_ENV_FILE || '.env'
const options = { backend: false, bootstrap: false }
try {
  for (let i = 0; i < args.length; i++) {
    if (args[i] === '--env-file' && args[i + 1]) environment = args[++i]
    else if (args[i] === '--backend') options.backend = true
    else if (args[i] === '--bootstrap') options.bootstrap = true
    else throw new Error('用法：npm run deploy:check -- [--env-file .env.compose] [--backend] [--bootstrap]')
  }
  const path = resolve(root, environment)
  let contents, mode
  try { contents = readFileSync(path, 'utf8'); mode = statSync(path).mode }
  catch { throw new Error('无法读取环境文件；请先用 npm run env:init 创建，并配置对应部署环境。') }
  let parsed
  try { parsed = parseEnv(contents) }
  catch { throw new Error('环境文件解析失败，请检查格式。') }
  const { errors, warnings } = validateDeployment({ ...parsed, ...process.env }, options)
  if (process.platform !== 'win32' && (mode & 0o077)) errors.push('环境文件不能允许其他用户读取；请将所选文件权限设为600。')
  warnings.forEach(message => console.warn(`提醒：${message}`))
  errors.forEach(message => console.error(`不通过：${message}`))
  const paths = spawnSync(process.execPath, [resolve(root, 'scripts/check-paths.mjs')], { cwd: root, stdio: 'inherit' })
  if (errors.length || paths.status !== 0) process.exitCode = 1
  else console.log('部署配置与路径检查通过。此命令不验证数据库、容器、HTTPS或业务发布门槛；还需完成 release:check 和隔离环境验收。')
} catch (error) {
  console.error(error.message)
  process.exitCode = 1
}
