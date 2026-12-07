import { readdirSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../', import.meta.url))
const ignored = new Set(['.git', 'node_modules', 'target', 'dist', 'test-results', 'test-artifacts', 'playwright-report', 'coverage', '__pycache__'])
const textExtensions = /\.(?:java|sql|vue|[cm]?tsx?|[cm]?jsx?|json|yml|yaml|xml|html|css|md|conf|properties|example|py|sh|bash|zsh|toml|ini|txt)$/i
// Web-root URLs and paths inside containers are valid. Host-specific file references are not.
const hostPath = /(?:\/(?:Users|home|workspace|Volumes|mnt|tmp)\/[^\s"'<>`]+|(?:^|[\s"'=])[a-zA-Z]:[\\/][^\s"'<>`]+|file:\/\/)/
let files = 0
const failures = []
function visit(directory, relative = '') {
  for (const entry of readdirSync(directory, { withFileTypes: true })) {
    const name = relative ? `${relative}/${entry.name}` : entry.name
    if (entry.isSymbolicLink()) { failures.push(`${name}：请替换为项目内文件，避免部署依赖宿主机软链接`); continue }
    if (entry.isDirectory()) { if (!ignored.has(entry.name)) visit(resolve(directory, entry.name), name); continue }
    if (entry.name.startsWith('.env') && entry.name !== '.env.example') continue
    if (!(textExtensions.test(entry.name) || ['Dockerfile', '.dockerignore', '.gitignore'].includes(entry.name))) continue
    files++
    readFileSync(resolve(directory, entry.name), 'utf8').split(/\r?\n/).forEach((line, index) => {
      // The checker necessarily describes forbidden prefixes in its own implementation.
      if (name !== 'scripts/check-paths.mjs' && hostPath.test(line)) failures.push(`${name}:${index + 1}：存在宿主机绝对路径引用`)
    })
  }
}
visit(root)
console.log(`已扫描${files}个源码、配置和文档文件（排除依赖、构建产物和私有环境文件）。`)
if (failures.length) { failures.forEach(f => console.error(f)); process.exitCode = 1 }
else console.log('通过：未发现宿主机绝对路径引用或项目软链接。')
