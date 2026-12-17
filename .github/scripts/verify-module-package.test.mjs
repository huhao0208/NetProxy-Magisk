import assert from 'node:assert/strict'
import { existsSync, readFileSync } from 'node:fs'
import test from 'node:test'
import { releaseIdentity, verifyPackage } from './verify-module-package.mjs'

const identity = releaseIdentity('v8.6.0', '1200')
const prop = `id=netproxy\nversion=${identity.tag}\nversionCode=${identity.count}\n`

test('正式 tag 与正 int32 构建号决定模块包命名', () => {
  assert.equal(identity.sourceName, 'NetProxy_v8.6.0_1200.zip')
  for (const tag of ['nightly', 'v8.6.0-beta.1', '--help', '', undefined]) {
    assert.throws(() => releaseIdentity(tag, 1200))
  }
  for (const count of [0, -1, 1.5, '01', 'abc', 2147483648]) {
    assert.throws(() => releaseIdentity(identity.tag, count))
  }
})

test('ZIP 的 ID、版本、构建号不得缺失、重复或与 tag 不同', () => {
  verifyPackage(prop, identity)
  verifyPackage(prop.replaceAll('\n', '\r\n'), identity)
  for (const content of [prop.replace('netproxy', 'other'), prop.replace('v8.6.0', 'v8.5.1'),
    prop.replace('1200', '1199'), prop + 'versionCode=1200\n', prop.replace('id=netproxy\n', ''),
  ]) assert.throws(() => verifyPackage(content, identity))
})

test('正式发布只校验包身份并通过本仓库发布，不向上游分发', () => {
  const main = readFileSync(new URL('../workflows/release.yml', import.meta.url), 'utf8')
  assert.match(main, /verify-module-package\.mjs check/)
  assert.doesNotMatch(main, /NetProxy-Releases|publish-kernelsu|module-release@|DIST_REPO_TOKEN|Fanju6/)
  assert.equal(existsSync(new URL('../workflows/publish-kernelsu.yml', import.meta.url)), false)
})
