import { randomBytes } from 'node:crypto'
import { writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { resolve } from 'node:path'

const path = resolve(fileURLToPath(new URL('../', import.meta.url)), process.env.IOT_ENV_FILE || '.env')
const secret = () => randomBytes(24).toString('hex')
const mysqlPassword = secret()
const text = `# Generated locally. Existing files are never overwritten.
DB_URL=jdbc:mysql://127.0.0.1:3306/iot_platform?connectionTimeZone=%2B08:00&forceConnectionTimeZoneToSession=true
DB_USERNAME=iot
DB_PASSWORD=${mysqlPassword}
MYSQL_DATABASE=iot_platform
MYSQL_USER=iot
MYSQL_PASSWORD=${mysqlPassword}
MYSQL_ROOT_PASSWORD=${secret()}
JWT_SECRET=${randomBytes(48).toString('hex')}
BOOTSTRAP_ENABLED=true
BOOTSTRAP_ACCOUNT=admin
BOOTSTRAP_PASSWORD=${secret()}
SERVER_PORT=8080
FRONTEND_HOST=127.0.0.1
WEB_PORT=8088
DEBUG=false
LOGGING_LEVEL_ROOT=INFO
LOGGING_LEVEL_ORG_SPRINGFRAMEWORK=INFO
CARRIER_ALLOWED_ORIGINS=http://global.anhuiyk.cn:8006
CARRIER_WORKER_ENABLED=true
CARRIER_SCHEDULER_ENABLED=false
`
try {
  writeFileSync(path, text, { flag: 'wx', mode: 0o600 })
  console.log(`已生成 ${path}（权限600）。请在本机编辑数据库连接；首次管理员密码见 BOOTSTRAP_PASSWORD。`)
} catch (error) {
  if (error.code === 'EEXIST') { console.error(`${path} 已存在，未覆盖任何配置。`); process.exitCode = 1 }
  else throw error
}
