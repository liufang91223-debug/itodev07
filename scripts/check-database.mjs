import { execFileSync } from 'node:child_process'
import { existsSync, readFileSync, writeFileSync, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { resolve, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { loadEnvFile } from 'node:process'
import { isDeepStrictEqual } from 'node:util'

const root = fileURLToPath(new URL('../', import.meta.url))
const envFile = resolve(root, process.env.IOT_ENV_FILE || '.env')
if (existsSync(envFile)) loadEnvFile(envFile)
const read = file => JSON.parse(readFileSync(resolve(root, file), 'utf8'))
const expected = read('migration/database-schema.json')
const legacy = read('migration/schema-inventory.json')
const queries = {
  tables: "SELECT JSON_OBJECT('name',TABLE_NAME,'comment',TABLE_COMMENT,'engine',ENGINE,'collation',TABLE_COLLATION) FROM information_schema.tables WHERE TABLE_SCHEMA=DATABASE() ORDER BY TABLE_NAME",
  columns: "SELECT JSON_OBJECT('table',TABLE_NAME,'name',COLUMN_NAME,'position',ORDINAL_POSITION,'type',COLUMN_TYPE,'nullable',IS_NULLABLE,'default',COLUMN_DEFAULT,'extra',EXTRA,'generated',GENERATION_EXPRESSION,'collation',COLLATION_NAME,'comment',COLUMN_COMMENT) FROM information_schema.columns WHERE TABLE_SCHEMA=DATABASE() ORDER BY TABLE_NAME,ORDINAL_POSITION",
  indexes: "SELECT JSON_OBJECT('table',TABLE_NAME,'name',INDEX_NAME,'position',SEQ_IN_INDEX,'column',COLUMN_NAME,'unique',1-NON_UNIQUE,'prefix',SUB_PART,'type',INDEX_TYPE) FROM information_schema.statistics WHERE TABLE_SCHEMA=DATABASE() ORDER BY TABLE_NAME,INDEX_NAME,SEQ_IN_INDEX",
  foreign_keys: "SELECT JSON_OBJECT('table',k.TABLE_NAME,'name',k.CONSTRAINT_NAME,'column',k.COLUMN_NAME,'position',k.ORDINAL_POSITION,'references_table',k.REFERENCED_TABLE_NAME,'references_column',k.REFERENCED_COLUMN_NAME,'on_update',r.UPDATE_RULE,'on_delete',r.DELETE_RULE) FROM information_schema.key_column_usage k JOIN information_schema.referential_constraints r ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME AND r.TABLE_NAME=k.TABLE_NAME WHERE k.TABLE_SCHEMA=DATABASE() AND k.REFERENCED_TABLE_NAME IS NOT NULL ORDER BY k.TABLE_NAME,k.CONSTRAINT_NAME,k.ORDINAL_POSITION",
}
let temporary
try {
  if (!process.env.DB_URL?.startsWith('jdbc:mysql://')) throw Error('请配置 MySQL DB_URL。')
  for (const key of ['DB_USERNAME', 'DB_PASSWORD']) if (!process.env[key]) throw Error(`缺少 ${key}。`)
  const connection = new URL(process.env.DB_URL.slice(5))
  const database = decodeURIComponent(connection.pathname.slice(1))
  if (!/^[a-zA-Z0-9_]+$/.test(database)) throw Error('数据库名称仅允许字母、数字和下划线。')
  const quote = value => `"${value.replaceAll('\\', '\\\\').replaceAll('"', '\\"').replaceAll('\n', '\\n').replaceAll('\r', '\\r')}"`
  temporary = mkdtempSync(join(tmpdir(), 'iot-schema-'))
  const options = join(temporary, 'client.cnf')
  writeFileSync(options, `[client]\nuser=${quote(process.env.DB_USERNAME)}\npassword=${quote(process.env.DB_PASSWORD)}\n`, { mode: 0o600 })
  const args = [`--defaults-extra-file=${options}`, '--protocol=tcp', `--host=${connection.hostname}`, `--port=${connection.port || 3306}`, '--connect-timeout=5', '--default-character-set=utf8mb4', '--batch', '--raw', '--skip-column-names', database]
  const query = sql => execFileSync(process.env.MYSQL_BIN || 'mysql', [...args, '-e', sql], { encoding: 'utf8', maxBuffer: 10 * 1024 * 1024, stdio: ['ignore', 'pipe', 'pipe'] }).trim().split('\n').filter(Boolean).map(line => JSON.parse(line))
  const actual = Object.fromEntries(Object.entries(queries).map(([key, sql]) => [key, query(sql)]))
  const errors = []
  const columns = new Map(actual.columns.map(c => [`${c.table}.${c.name}`, c]))
  const indexNames = new Set(actual.indexes.map(i => `${i.table}.${i.name}`))
  for (const table of legacy) {
    if (!actual.tables.some(t => t.name === table.table)) errors.push(`缺少原业务表：${table.table}`)
    for (const column of table.columns) {
      const name = `${table.table}.${column.name}`, actualColumn = columns.get(name)
      if (!actualColumn) { errors.push(`缺少原业务字段：${name}`); continue }
      // V5 deliberately expands the original transfer type to fit transfer_again.
      const type = name === 'card_transfer_records.transfer_type' ? 'varchar(20)' : column.type.toLowerCase().replace('boolean', 'tinyint(1)')
      if (actualColumn.type !== type || actualColumn.nullable !== (column.nullable ? 'YES' : 'NO')) errors.push(`原模型字段类型或空值约束不一致：${name}`)
    }
    for (const index of table.indexes) if (!indexNames.has(`${table.table}.${index.name}`)) errors.push(`缺少原业务索引：${table.table}.${index.name}`)
  }
  for (const [key, rows] of Object.entries(actual)) {
    const identity = row => [row.table || row.name, row.table ? row.name : '', row.position || ''].join('.')
    const wanted = new Map(expected[key].map(row => [identity(row), row]))
    for (const row of rows) {
      const name = identity(row)
      if (!wanted.has(name)) errors.push(`未登记的结构：${key} ${name}`)
      else if (!isDeepStrictEqual(row, wanted.get(name))) errors.push(`结构或备注不一致：${key} ${name}`)
      wanted.delete(name)
      if (['tables', 'columns'].includes(key) && !/[\u3400-\u9fff]/u.test(row.comment || '')) errors.push(`缺少中文备注：${key} ${name}`)
    }
    for (const name of wanted.keys()) errors.push(`缺少已登记结构：${key} ${name}`)
  }
  const versions = query('SELECT JSON_OBJECT(\'version\',version,\'success\',success) FROM flyway_schema_history ORDER BY installed_rank')
  if (versions.some(v => v.success !== 1) || versions.at(-1)?.version !== '11') errors.push('Flyway迁移未全部成功执行至V11。')
  const report = { checked_at: new Date().toISOString(), passed: errors.length === 0, legacy_business_tables: legacy.length, tables: actual.tables.length, columns: actual.columns.length, indexes: indexNames.size, foreign_keys: actual.foreign_keys.length, missing_chinese_comments: [...actual.tables, ...actual.columns].filter(r => !/[\u3400-\u9fff]/u.test(r.comment || '')).length, errors }
  writeFileSync(resolve(root, 'migration/database-audit.json'), JSON.stringify(report, null, 2) + '\n')
  console.log(`数据库核对：${legacy.length}张原业务表；共${report.tables}张表、${report.columns}个字段、${report.indexes}个索引、${report.foreign_keys}个外键；缺少中文备注${report.missing_chinese_comments}项。`)
  if (errors.length) { errors.forEach(error => console.error(error)); process.exitCode = 1 }
  else console.log('通过：结构、约束和中文备注与V11登记清单一致；本命令仅查询数据库。')
} catch (error) {
  // Child-process errors can contain command details; do not echo client configuration.
  console.error(error.status !== undefined || error.code === 'ENOENT' ? 'MySQL连接或查询失败；请检查DB配置与mysql客户端（可通过MYSQL_BIN指定）。' : error.message)
  process.exitCode = 1
} finally {
  if (temporary) rmSync(temporary, { recursive: true, force: true })
}
