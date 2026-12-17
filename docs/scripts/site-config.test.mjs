import { existsSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import config from '../.vitepress/config.mts'

function pageHead(relativePath, title, description = '') {
  const pageData = { relativePath, title, description, frontmatter: {} }
  config.transformPageData(pageData, { siteConfig: { site: config } })
  return pageData.frontmatter.head
}

describe('页面元数据', () => {
  it.each([
    ['index.md', 'https://huhao0208.github.io/NetProxy-Magisk/'],
    ['config/module.md', 'https://huhao0208.github.io/NetProxy-Magisk/config/module'],
    ['config/tun.md', 'https://huhao0208.github.io/NetProxy-Magisk/config/tun'],
    ['guide/cli.md', 'https://huhao0208.github.io/NetProxy-Magisk/guide/cli']
  ])('%s 使用独立规范地址', (path, url) => {
    const head = pageHead(path, '页面标题')
    expect(head).toContainEqual(['link', { rel: 'canonical', href: url }])
    expect(head).toContainEqual(['meta', { property: 'og:url', content: url }])
  })

  it('分享信息使用页面标题与描述', () => {
    const head = pageHead('guide/cli.md', 'CLI', '命令行管理接口')
    expect(head).toContainEqual(['meta', { property: 'og:title', content: 'CLI' }])
    expect(head).toContainEqual(['meta', { property: 'og:description', content: '命令行管理接口' }])
  })

  it('首页缺省分享标题使用站点名', () => {
    expect(pageHead('index.md', '')).toContainEqual(['meta', { property: 'og:title', content: 'NetProxy' }])
  })

  it('缺省描述使用站点介绍，并保留页面其他 head 项', () => {
    const existing = ['meta', { name: 'robots', content: 'noindex' }]
    const pageData = { relativePath: 'guide/cli.md', title: 'CLI', description: '', frontmatter: { head: [existing] } }
    config.transformPageData(pageData, { siteConfig: { site: config } })
    expect(pageData.frontmatter.head).toContainEqual(existing)
    expect(pageData.frontmatter.head).toContainEqual(['meta', { property: 'og:description', content: config.description }])
  })
})

describe('文档导航', () => {
  it('顶部保留四个文字入口与一个 GitHub 图标', () => {
    expect(config.themeConfig.nav.map(item => item.text)).toEqual(['开始使用', '配置参考', '更新日志', '更多'])
    expect(config.themeConfig.socialLinks).toEqual([{ icon: 'github', link: 'https://github.com/huhao0208/NetProxy-Magisk' }])
  })

  it('不加载第三方广告或统计脚本', () => {
    expect(JSON.stringify(config.head)).not.toMatch(/googlesyndication|adsbygoogle|google-analytics|posthog/i)
  })

  it('源码编辑入口和版权信息使用本分支并保留上游署名', () => {
    expect(config.themeConfig.editLink.pattern).toBe('https://github.com/huhao0208/NetProxy-Magisk/edit/main/docs/:path')
    expect(config.themeConfig.footer.copyright).toContain('huhao0208')
    expect(config.themeConfig.footer.copyright).toContain('Fanju')
  })

  it('更多菜单保留项目分组，所有导航指向已有页面', () => {
    expect(config.themeConfig.nav.at(-1).items.map(item => item.text)).toEqual(['项目'])
    function check(items) {
      for (const item of items) {
        if (item.items) check(item.items)
        if (!item.link) continue
        const path = resolve(import.meta.dirname, '..', item.link.slice(1))
        expect(existsSync(`${path}.md`) || existsSync(resolve(path, 'index.md')), item.link).toBe(true)
      }
    }
    check(config.themeConfig.nav)
  })

  it('不再包含上游社区内容和互动工具入口', () => {
    const navigation = JSON.stringify(config.themeConfig.nav)
    expect(navigation).not.toMatch(/mascot|statistics|tools\/(monet|gacha)/)
    expect(config.themeConfig.sidebar['/mascot/']).toBeUndefined()
    expect(config.themeConfig.sidebar['/tools/']).toBeUndefined()
  })

  it('静态下载页入口绕过 VitePress SPA 路由', () => {
    const index = readFileSync(resolve(import.meta.dirname, '../index.md'), 'utf8')
    expect(index).toMatch(/text: 下载模块\s+link: \/download\.html\s+target: _blank/)
    const installation = readFileSync(resolve(import.meta.dirname, '../guide/installation.md'), 'utf8')
    const links = [...installation.matchAll(/\]\(\/download\.html\)(\{[^}]*\})?/g)]
    expect(links.length).toBeGreaterThan(0)
    for (const link of links) expect(link[1]).toContain('target="_blank"')
  })
})
