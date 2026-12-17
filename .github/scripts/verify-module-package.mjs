import { execFileSync } from 'node:child_process'
import { existsSync, realpathSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

export function releaseIdentity(tag, count) {
  if (!/^v\d+\.\d+\.\d+$/.test(tag ?? '')) throw new Error('正式发布仅接受正式版本 tag')
  if (!/^[1-9]\d*$/.test(String(count)) || Number(count) > 2147483647) {
    throw new Error('构建号必须是有效的正 int32')
  }
  return {
    tag,
    count: String(count),
    sourceName: `NetProxy_${tag}_${count}.zip`,
  }
}

export function verifyPackage(content, identity) {
  for (const [key, value] of Object.entries({ id: 'netproxy', version: identity.tag, versionCode: identity.count })) {
    const fields = content.split(/\r?\n/).filter((line) => line.startsWith(`${key}=`))
    if (fields.length !== 1 || fields[0] !== `${key}=${value}`) {
      throw new Error(`模块包 ${key} 与发布身份不一致`)
    }
  }
}

function run(command, args) {
  return execFileSync(command, args, { encoding: 'utf8', timeout: 120_000, stdio: ['ignore', 'pipe', 'pipe'] }).trim()
}

function main() {
  const [operation, tag, path, count] = process.argv.slice(2)
  if (operation === 'check') {
    verifyPackage(run('7z', ['x', '-so', path, 'module.prop']), releaseIdentity(tag, count))
    console.log('模块包与发布身份验证通过')
    return
  }
  throw new Error('用法：verify-module-package.mjs check <tag> <模块包> <构建号>')
}

const entry = process.argv[1]
if (entry && existsSync(entry) && realpathSync(entry) === realpathSync(fileURLToPath(import.meta.url))) {
  try {
    main()
  } catch (error) {
    console.error(error.message)
    process.exitCode = 1
  }
}
