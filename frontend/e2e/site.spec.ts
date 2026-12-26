import { expect, test } from '@playwright/test'
import { play } from './server'

test('the page opens, the 3D scene plays, and the pencil follows the scrolling', async ({ page }) => {
  const problems: string[] = []
  page.on('pageerror', (error) => problems.push(error.message))
  await play(page)
  await page.setViewportSize({ width: 960, height: 600 })
  await page.goto('/')
  await expect(page.getByRole('heading', { level: 1 })).toContainText('is not a review.')
  await expect(page.locator('.stage[data-live] canvas')).toBeVisible({ timeout: 50_000 })
  await page.evaluate(() => { const film = document.querySelector<HTMLElement>('.film')!; window.scrollTo(0, (film.offsetHeight - window.innerHeight * 1.3) * 0.4) })
  await expect(page.getByRole('heading', { name: 'It writes next to the line, not somewhere below.' })).toBeVisible()
  expect(problems).toEqual([])
})

test('without 3D a picture takes its place, and leaving early breaks nothing', async ({ page }) => {
  const problems: string[] = []
  page.on('pageerror', (error) => problems.push(error.message))
  await play(page)
  await page.route('**/desk-*.js', (route) => route.abort())
  await page.goto('/')
  await expect(page.locator('.stage[data-still]')).toBeVisible()
  await page.goto('/#/example/reviews')
  await expect(page.getByRole('heading', { level: 1, name: 'Reviews' })).toBeVisible()
  await page.goBack()
  await expect(page.getByRole('heading', { level: 1 })).toContainText('is not a review.')
  expect(problems).toEqual([])
})

test.describe('trying it', () => {
  test.beforeEach(async ({ page }) => {
    await play(page)
    await page.emulateMedia({ reducedMotion: 'reduce' })
    await page.route('**/desk-*.js', (route) => route.abort())
    await page.goto('/')
    await page.locator('#try').scrollIntoViewIfNeeded()
  })

  test('it marks what you type, and using its line lowers the risk', async ({ page }) => {
    const part = page.locator('#try')
    await part.getByRole('button', { name: 'Your own code' }).click()
    await part.getByRole('textbox').fill('String password = "winter-storm-2026";')
    await expect(part.locator('.remark')).toContainText('A secret in the code')
    await expect(part.locator('.score')).toContainText('Look closely')
    await part.getByRole('button', { name: 'Use this line' }).click()
    await expect(part.getByRole('textbox')).toHaveValue('String password = System.getenv("PASSWORD");')
    await expect(part.locator('.remark')).toContainText('Nothing to report')
    await part.getByLabel('Language').selectOption('.py')
    await part.getByRole('textbox').fill('try:\n    send()\nexcept Exception:\n    pass')
    await expect(part.locator('.remark')).toContainText('The error disappears here')
  })

  test('the lines you type sit exactly on the lines you see', async ({ page }) => {
    for (const width of [1440, 390]) {
      await page.setViewportSize({ width, height: 900 })
      const sizes = await page.locator('.editor-code').evaluate((code) => {
        const area = code.querySelector('textarea')!
        return { text: area.scrollHeight, print: code.querySelector('.editor-print')!.getBoundingClientRect().height }
      })
      expect(Math.abs(sizes.text - sizes.print)).toBeLessThan(3)
    }
  })

  test('house rules change the review next to them', async ({ page }) => {
    const part = page.locator('#rules')
    await part.scrollIntoViewIfNeeded()
    await expect(part.locator('.effect li[data-off]')).toHaveCount(1)
    await part.getByLabel('Only blockers').check()
    await expect(part.locator('.effect li:not([data-off])')).toHaveCount(1)
    await expect(part.locator('.yaml pre')).toContainText('min_severity: BLOCKER')
  })
})

test('nothing is wider than the screen', async ({ page }) => {
  await play(page)
  await page.route('**/desk-*.js', (route) => route.abort())
  for (const width of [360, 768, 1100, 1920]) {
    await page.setViewportSize({ width, height: 800 })
    for (const address of ['/', '/#/example/reviews', '/#/example/reviews/118', '/#/example/reviews/114', '/#/example/repositories', '/#/example/rules', '/#/example/insights']) {
      await page.goto(address)
      await page.waitForTimeout(250)
      expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth), `${address} at ${width}`).toBeLessThanOrEqual(0)
    }
  }
})
