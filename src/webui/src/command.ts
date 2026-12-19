export interface CommandToken {
  value: string
  start: number
  end: number
}

// 只解析终端传给 netproxyctl 的参数，不执行 Shell 展开或环境变量替换。
export function parseCommandTokens(input: string): CommandToken[] {
  const tokens: CommandToken[] = []
  let value = ''
  let start = -1
  let quote = ''
  let escaped = false

  const flush = (end: number) => {
    if (start < 0) return
    tokens.push({ value, start, end })
    value = ''
    start = -1
  }

  for (let index = 0; index < input.length; index += 1) {
    const char = input[index]
    if (quote === "'") {
      // 单引号内所有字符（含反斜杠）按字面保留，与 POSIX Shell 一致。
      if (char === "'") {
        quote = ''
      } else {
        value += char
      }
      continue
    }
    if (escaped) {
      value += char
      escaped = false
      continue
    }
    if (char === '\\') {
      if (start < 0) start = index
      escaped = true
      continue
    }
    if (quote) {
      if (char === quote) {
        quote = ''
      } else {
        value += char
      }
      continue
    }
    if (char === '"' || char === "'") {
      if (start < 0) start = index
      quote = char
    } else if (/\s/.test(char)) {
      flush(index)
    } else {
      if (start < 0) start = index
      value += char
    }
  }

  if (escaped) value += '\\'
  flush(input.length)
  return tokens
}

export function parseCommandLine(input: string): string[] {
  return parseCommandTokens(input).map(token => token.value)
}

// 剥离前置全局选项（--json、--timeout），避免凭据脱敏与命令分类被全局参数绕过。
export function stripGlobalFlags(args: string[]): string[] {
  const rest: string[] = []
  for (let index = 0; index < args.length; index += 1) {
    const token = args[index]
    if (token === '--json') continue
    if (token === '--timeout') {
      index += 1
      continue
    }
    if (token.startsWith('--timeout=')) continue
    rest.push(...args.slice(index))
    break
  }
  return rest
}

// 使用执行时相同的分词规则，避免通过引号、转义或前置全局选项把凭据留在历史中。
export function canRememberCommand(args: string[]): boolean {
  if (args.some(value => value.includes('://') || value.startsWith('!'))) return false
  const [group, action] = stripGlobalFlags(args)
  if (group === 'api' && action === 'access') return false
  if (group === 'node' || group === 'sub') return action !== 'add' && action !== 'edit' && action !== 'import'
  return true
}

export function quoteCommandToken(value: string): string {
  if (!/[\s"'\\]/.test(value)) return value
  return `"${value.replace(/["\\]/g, char => `\\${char}`)}"`
}
