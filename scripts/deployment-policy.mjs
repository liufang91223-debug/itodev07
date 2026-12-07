// Pure validation: never connect to services or include secret values in diagnostics.
export function secretProblem(name, value, minimum) {
  const text = String(value || '')
  const lower = text.trim().toLowerCase()
  return Buffer.byteLength(text.trim()) < minimum || /change[_-]?me/.test(lower) || ['password', 'secret'].includes(lower)
    ? `${name} 必须使用至少 ${minimum} 字节的独立随机值，不能使用示例占位符。` : null
}

export function validateDeployment(env, { backend = false, bootstrap = false } = {}) {
  const errors = [], warnings = []
  const secret = (name, minimum) => {
    const problem = secretProblem(name, env[name], minimum)
    if (problem) errors.push(problem)
  }
  const bool = (name, fallback) => {
    const value = String(env[name] ?? fallback).toLowerCase()
    if (!['true', 'false'].includes(value)) errors.push(`${name} 只能填写 true 或 false。`)
    return value === 'true'
  }
  secret('JWT_SECRET', 32)
  if (backend) {
    secret('DB_PASSWORD', 12)
    if (!/^jdbc:mysql:\/\/[^\s/]+\/[a-zA-Z0-9_]+(?:\?[^\s]*)?$/.test(env.DB_URL || '')) errors.push('DB_URL 必须是有效的 MySQL JDBC 连接。')
    if (!env.DB_USERNAME || env.DB_USERNAME.toLowerCase() === 'root') errors.push('DB_USERNAME 必须使用专用非 root 账号。')
  } else {
    secret('MYSQL_PASSWORD', 12)
    secret('MYSQL_ROOT_PASSWORD', 12)
    if (env.MYSQL_PASSWORD && env.MYSQL_PASSWORD === env.MYSQL_ROOT_PASSWORD) errors.push('MYSQL_PASSWORD 与 MYSQL_ROOT_PASSWORD 必须不同。')
    if (!/^[a-zA-Z0-9_]{1,64}$/.test(env.MYSQL_DATABASE || 'iot_platform')) errors.push('MYSQL_DATABASE 只能包含字母、数字和下划线，最多64字符。')
    if (!/^[a-zA-Z0-9_]{1,32}$/.test(env.MYSQL_USER || 'iot') || (env.MYSQL_USER || '').toLowerCase() === 'root') errors.push('MYSQL_USER 必须是有效的专用非 root 账号。')
    const port = String(env.WEB_PORT || 8088)
    if (!/^\d+$/.test(port) || Number(port) < 1 || Number(port) > 65535) errors.push('WEB_PORT 必须在1～65535之间。')
  }
  if (bool('BOOTSTRAP_ENABLED', 'false')) {
    secret('BOOTSTRAP_PASSWORD', 12)
    if (!env.BOOTSTRAP_ACCOUNT?.trim()) errors.push('开启初始化时必须设置 BOOTSTRAP_ACCOUNT。')
    if (!bootstrap) errors.push('正式运行必须设置 BOOTSTRAP_ENABLED=false；仅首次建库检查可加 --bootstrap。')
    else warnings.push('当前允许首次建库；管理员创建完成后关闭 BOOTSTRAP_ENABLED，再重新检查。')
  }
  if (bool('DEBUG', 'false')) errors.push('正式运行必须设置 DEBUG=false。')
  for (const [name, value] of Object.entries(env)) {
    if (name.startsWith('LOGGING_LEVEL_') && ['DEBUG', 'TRACE', 'ALL'].includes(value.toUpperCase())) errors.push(`${name} 不应在正式环境启用详细调试日志。`)
  }
  bool('CARRIER_WORKER_ENABLED', 'true')
  if (bool('CARRIER_SCHEDULER_ENABLED', 'false')) warnings.push('自动轮询已开启，请确认导入数据、供应商额度和轮询规则已验收。')
  const origins = env.CARRIER_ALLOWED_ORIGINS ?? 'http://global.anhuiyk.cn:8006'
  for (const origin of origins.split(',').map(s => s.trim()).filter(Boolean)) {
    try {
      const url = new URL(origin)
      if (!['https:', 'http:'].includes(url.protocol) || url.username || url.password || url.pathname !== '/' || url.search || url.hash || url.port === '0') throw new Error()
      if (url.protocol === 'http:') warnings.push('供应商白名单含 HTTP 来源，请核实对方支持的 HTTPS 接口或配置受控网络出口。')
    } catch { errors.push('CARRIER_ALLOWED_ORIGINS 必须是逗号分隔的 HTTP(S) 来源，不能含账号、路径、查询参数或片段。') }
  }
  return { errors, warnings: [...new Set(warnings)] }
}
