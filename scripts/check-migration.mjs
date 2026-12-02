import { readFileSync, existsSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { resolve } from 'node:path'
import { createHash } from 'node:crypto'

const root = fileURLToPath(new URL('../', import.meta.url))
const read = (file) => JSON.parse(readFileSync(`${root}${file}`, 'utf8'))
const endpoints = read('migration/endpoint-inventory.json')
const tables = read('migration/schema-inventory.json')
const verification = read('migration/verification.json')
const reference = read('migration/reference.json')
const referenceRoot = resolve(root, reference.reference_root)
const archive = resolve(root, reference.archive)
const digest = file => createHash('sha256').update(readFileSync(file)).digest('hex')
const errors = []
if (existsSync(referenceRoot)) {
  for (const [file, hash] of Object.entries(reference.files)) {
    const source = resolve(referenceRoot, file)
    if (!existsSync(source) || digest(source) !== hash) errors.push(`原始参考文件缺失或已变更：${file}`)
  }
} else if (!existsSync(archive) || digest(archive) !== reference.archive_sha256) errors.push('缺少可核验的原始参考副本或归档，详见migration/README.md。')
const routes = new Set()
for (const endpoint of endpoints) {
  const key = `${endpoint.method} ${endpoint.path.replace(/\{[^}]+\}/g, '{}')}`
  if (routes.has(key)) errors.push(`重复路由：${key}`)
  routes.add(key)
  if (!reference.files[endpoint.source]) errors.push(`缺少待迁移业务参考校验信息：${endpoint.source}`)
}
for (const scenario of verification.scenarios) if (!existsSync(`${root}${scenario.test}`)) errors.push(`缺少验收用例：${scenario.test}`)
if (endpoints.length !== 626 || tables.length !== 102) errors.push('原功能基线数量发生变化，必须先重新核对基线。')
const verified = endpoints.filter(endpoint => {
  const contract = verification.legacy_contracts[`${endpoint.method} ${endpoint.path}`]
  return contract?.status === 'verified' && contract?.test && existsSync(`${root}${contract.test}`)
}).length
console.log(`原系统基线：${endpoints.length} 个已挂载接口、${tables.length} 张业务表。`)
console.log(`已有 ${verification.scenarios.length} 组新架构验收场景；不代表旧接口完整等价。`)
console.log(`旧接口完整契约验收：${verified}/${endpoints.length}；待核验 ${endpoints.length - verified}。`)
console.log(`历史数据对账：${verification.data_reconciliation.verified ? '通过' : '待完成'}；运营商联调：${verification.carrier_sandbox.verified ? '通过' : '待完成'}。`)
if (errors.length) { for (const error of new Set(errors)) console.error(error); process.exitCode = 1 }
else if (process.argv.includes('--release') && (verified !== endpoints.length || !verification.release_ready || !verification.data_reconciliation.verified || !verification.carrier_sandbox.verified)) {
  console.error('禁止按完整迁移版本发布：功能契约、运营商联调或历史数据对账尚未通过。'); process.exitCode = 2
} else console.log('基线文件检查通过。当前仅允许开发验收。')
