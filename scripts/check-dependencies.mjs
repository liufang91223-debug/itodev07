import { spawnSync } from 'node:child_process'
import { mkdtempSync, readFileSync, writeFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { resolve, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../', import.meta.url))
const temporary = mkdtempSync(join(tmpdir(), 'iot-dependency-audit-'))
async function osv(path, body) {
  const response = await fetch(`https://api.osv.dev/v1/${path}`, {
    ...(body ? { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) } : {}),
    signal: AbortSignal.timeout(45000)
  })
  if (!response.ok) throw new Error('OSV 查询失败，不能将本次扫描视为通过。')
  return response.json()
}
try {
  const output = join(temporary, 'dependencies.txt')
  const maven = spawnSync('mvn', ['-B', '-f', 'backend/pom.xml', 'dependency:list', '-DincludeScope=runtime', `-DoutputFile=${output}`], { cwd: root, encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 })
  if (maven.status !== 0) throw new Error('无法解析 Maven 运行时依赖，请先确认 Maven 与仓库可用。')
  const coordinates = readFileSync(output, 'utf8').split(/\r?\n/).flatMap(line => {
    const parts = line.trim().split(/\s+/)[0].split(':')
    return parts.length >= 5 && ['compile', 'runtime'].includes(parts.at(-1))
      ? [{ package: { ecosystem: 'Maven', name: `${parts[0]}:${parts[1]}` }, version: parts.at(-2) }] : []
  })
  if (!coordinates.length) throw new Error('未解析到 Maven 依赖，不能视为通过。')
  const npm = spawnSync('npm', ['audit', '--json'], { cwd: resolve(root, 'frontend'), encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 })
  let npmReport
  try { npmReport = JSON.parse(npm.stdout) } catch { throw new Error('npm 安全审计失败，请确认仓库可访问。') }
  if (npmReport.error || !npmReport.metadata?.vulnerabilities || ![0, 1].includes(npm.status)) throw new Error('npm 安全审计未完整返回，不能视为通过。')
  const batch = await osv('querybatch', { queries: coordinates })
  if (batch.results?.length !== coordinates.length) throw new Error('OSV 返回的依赖数量不完整。')
  const vulnerabilities = await Promise.all(batch.results.flatMap((result, i) => (result.vulns || []).map(async ({ id }) => {
    const detail = await osv(`vulns/${encodeURIComponent(id)}`)
    return { package: coordinates[i].package.name, version: coordinates[i].version, id,
      summary: detail.summary, severity: detail.database_specific?.severity,
      aliases: detail.aliases || [], url: `https://osv.dev/vulnerability/${id}` }
  })))
  const report = {
    checked_at: new Date().toISOString(),
    scope: 'Maven runtime dependencies via OSV; frontend production and development dependencies via npm audit. Container images and application exploitability are not assessed.',
    backend: { dependencies: coordinates.length, findings: vulnerabilities },
    frontend: { counts: npmReport.metadata.vulnerabilities, findings: npmReport.vulnerabilities || {} }
  }
  writeFileSync(resolve(root, 'deploy/dependency-audit.json'), JSON.stringify(report, null, 2) + '\n')
  console.log(`后端扫描 ${coordinates.length} 个运行时依赖，命中 ${vulnerabilities.length} 条公告；前端命中 ${report.frontend.counts.total} 项。报告：deploy/dependency-audit.json`)
  for (const v of vulnerabilities) console.error(`${v.package}@${v.version} ${v.id} ${v.severity || ''}`)
  if (vulnerabilities.length || report.frontend.counts.total) process.exitCode = 1
} catch (error) {
  console.error(error.message)
  console.error('本次依赖审计未完成；已有报告可能已过期。')
  process.exitCode = 2
} finally { rmSync(temporary, { recursive: true, force: true }) }
