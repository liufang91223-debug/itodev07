import test from 'node:test'
import assert from 'node:assert/strict'
import { validateDeployment, secretProblem } from './deployment-policy.mjs'

const valid = () => ({ JWT_SECRET: 'a'.repeat(64), MYSQL_PASSWORD: 'b'.repeat(32), MYSQL_ROOT_PASSWORD: 'c'.repeat(32), BOOTSTRAP_ENABLED: 'false', CARRIER_ALLOWED_ORIGINS: 'https://supplier.invalid' })
test('accept dedicated secrets, empty deny-all origins and backend configuration', () => {
  assert.deepEqual(validateDeployment(valid()), { errors: [], warnings: [] })
  assert.equal(validateDeployment({ ...valid(), CARRIER_ALLOWED_ORIGINS: '' }).errors.length, 0)
  assert.equal(validateDeployment({ ...valid(), DB_PASSWORD: 'd'.repeat(32), DB_USERNAME: 'iot', DB_URL: 'jdbc:mysql://db:3306/iot?connectionTimeZone=%2B08:00' }, { backend: true }).errors.length, 0)
})
test('reject placeholders, shared root credentials and open bootstrap without leaking secrets', () => {
  assert.ok(secretProblem('JWT_SECRET', ' '.repeat(64), 32))
  assert.ok(secretProblem('JWT_SECRET', ' '.repeat(64) + 'weak', 32))
  const env = { ...valid(), JWT_SECRET: 'CHANGE_ME_GENERATE_AT_LEAST_32_RANDOM_BYTES', MYSQL_ROOT_PASSWORD: 'b'.repeat(32), BOOTSTRAP_ENABLED: 'true', BOOTSTRAP_ACCOUNT: 'admin', BOOTSTRAP_PASSWORD: 'CHANGE_ME_AT_LEAST_12_CHARACTERS' }
  const { errors } = validateDeployment(env)
  assert.equal(errors.length, 4)
  assert.ok(!errors.join('\n').includes(env.JWT_SECRET))
  assert.ok(!errors.join('\n').includes(env.MYSQL_ROOT_PASSWORD))
  assert.equal(validateDeployment({ ...valid(), BOOTSTRAP_ENABLED: 'true', BOOTSTRAP_ACCOUNT: 'admin', BOOTSTRAP_PASSWORD: 'd'.repeat(32) }, { bootstrap: true }).errors.length, 0)
})
test('reject invalid origins, ports, booleans and debug settings; warn about scheduler and HTTP', () => {
  for (const origin of ['file:' + '///etc/passwd', 'https://user:pass@supplier.invalid', 'https://supplier.invalid/api', 'https://supplier.invalid?q=1', 'https://supplier.invalid#fragment']) {
    assert.ok(validateDeployment({ ...valid(), CARRIER_ALLOWED_ORIGINS: origin }).errors.length)
  }
  const result = validateDeployment({ ...valid(), MYSQL_USER: 'root', WEB_PORT: 'bad', DEBUG: 'true', LOGGING_LEVEL_ROOT: 'TRACE', CARRIER_WORKER_ENABLED: 'yes', CARRIER_SCHEDULER_ENABLED: 'true', CARRIER_ALLOWED_ORIGINS: 'http://supplier.invalid' })
  assert.equal(result.errors.length, 5)
  assert.equal(result.warnings.length, 2)
})
