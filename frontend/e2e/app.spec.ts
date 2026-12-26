import { expect, test } from '@playwright/test'
import { play } from './server'

test('a visitor sees the public reviews and opens one with its code', async ({ page }) => {
  await play(page)
  await page.goto('/#/reviews')
  await expect(page.getByText('You’re looking at the public reviews of acme.')).toBeVisible()
  await expect(page.getByText('1 open pull request has a blocker.')).toBeVisible()
  await page.getByRole('link', { name: /Change number 1/ }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Change number 1')
  await expect(page.getByText('1 blocker in 1 file.')).toBeVisible()
  await expect(page.locator('.pencilled')).toContainText('jdbc.query')
  await expect(page.locator('.remark')).toContainText('This SQL is glued together from text.')
  await expect(page.getByRole('link', { name: 'Open on GitHub' })).toHaveAttribute('href', 'https://github.com/acme/shop/pull/1')
  await expect(page.getByRole('button', { name: 'Review again', exact: true })).toHaveCount(0)
})

test('searching and filtering change the address, and can be undone', async ({ page }) => {
  const { asked } = await play(page)
  await page.goto('/#/reviews')
  await page.getByRole('searchbox').fill('clean')
  await expect(page.locator('.review-row')).toHaveCount(1)
  await expect(page).toHaveURL(/q=clean/)
  await page.getByLabel('What was found').selectOption('BLOCKER')
  await expect(page.getByRole('heading', { name: 'Nothing matches.' })).toBeVisible()
  await page.getByRole('button', { name: 'Show all reviews' }).click()
  await expect(page.locator('.review-row')).toHaveCount(3)
  await page.getByLabel('Every push').check()
  await expect.poll(() => asked.filter((line) => line.startsWith('GET /api/reviews?')).at(-1)).toMatch(/latest=false/)
})

test('a sleeping server is waited for, and says so', async ({ page }) => {
  const { answer } = await play(page)
  let calls = 0
  answer('/api/reviews', (route) => (++calls < 4 ? route.fulfill({ status: 503, contentType: 'text/html', body: '<h1>Asleep</h1>' })
    : route.fulfill({ status: 200, contentType: 'application/json', body: '[]' })))
  await page.goto('/#/reviews')
  await expect(page.getByText('The server was asleep')).toBeVisible()
  await expect.poll(() => calls).toBeGreaterThanOrEqual(4)
  await expect(page.getByText('The server was asleep')).toBeHidden()
})

test('nothing to see yet leads visitors to the examples', async ({ page }) => {
  await play(page, { empty: true })
  await page.goto('/#/reviews')
  await expect(page).toHaveURL(/#\/example\/reviews/)
  await expect(page.getByText('These pull requests are made up')).toBeVisible()
})

test('members without a review see their next step', async ({ page }) => {
  await play(page, { empty: true, signedIn: true })
  await page.goto('/#/reviews')
  await expect(page.getByRole('heading', { name: 'No review yet.' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Choose repositories' })).toBeVisible()
})

test('coming back from GitHub signs in, and the key does not stay in the address', async ({ page }) => {
  const { asked } = await play(page)
  await page.goto('/#auth=fresh-token')
  await expect(page).toHaveURL(/#\/reviews$/)
  await expect(page.getByLabel('Your account')).toBeVisible()
  expect(asked.some((line) => line.includes('/api/me Bearer fresh-token'))).toBe(true)
  await page.getByLabel('Your account').click()
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page.getByRole('button', { name: 'Sign in with GitHub' })).toBeVisible()
  expect(asked.some((line) => line.startsWith('POST /api/auth/logout'))).toBe(true)
  expect(await page.evaluate(() => localStorage.getItem('pr-review-agent.session'))).toBeNull()
})

test('signing in starts at the address that GitHub sends people back to', async ({ page }) => {
  await play(page)
  await page.route('http://server.test/**', (route) => route.fulfill({ status: 200, contentType: 'text/html', body: '<h1>GitHub</h1>' }))
  await page.goto('/#/reviews')
  await page.getByRole('button', { name: 'Sign in with GitHub' }).click()
  await expect(page).toHaveURL('http://server.test/auth/github')
})

test('a sign-in that did not work explains itself', async ({ page }) => {
  await play(page)
  await page.goto('/#auth-error=expired')
  await expect(page.getByRole('alert')).toContainText('the sign-in ran out')
})

test('an old session ends quietly, and the public reviews stay', async ({ page }) => {
  const { answer, asked } = await play(page, { signedIn: true })
  answer('/api/reviews', (route) => (route.request().headers().authorization ? route.fulfill({ status: 401, contentType: 'application/problem+json', body: '{}' })
    : route.fulfill({ status: 200, contentType: 'application/json', body: '[]' })))
  await page.goto('/#/reviews')
  await expect(page.getByRole('button', { name: 'Sign in with GitHub' })).toBeVisible()
  expect(asked.some((line) => line.startsWith('GET /api/reviews') && !line.includes('Bearer'))).toBe(true)
})

test('members can ask for another review and watch it', async ({ page }) => {
  const { asked } = await play(page, { signedIn: true })
  await page.goto('/#/reviews/1')
  await page.getByRole('button', { name: 'Review again', exact: true }).click()
  await expect(page).toHaveURL(/#\/reviews\/4$/)
  await expect(page.getByText('It’s reading the changes now.')).toBeVisible()
  expect(asked).toContain('POST /api/reviews/1/rerun Bearer token-1')
})

test('a review without its code still shows the remarks', async ({ page }) => {
  const { answer } = await play(page)
  answer('/api/reviews/1/code', (route) => route.fulfill({ status: 502, contentType: 'application/problem+json', body: JSON.stringify({ detail: 'GitHub did not give us the code' }) }))
  await page.goto('/#/reviews/1')
  await expect(page.getByText('here are the remarks on their own')).toBeVisible()
  await expect(page.locator('.remark')).toContainText('This SQL is glued together from text.')
})

test('an address that does not exist says so, and the old address still works', async ({ page }) => {
  await play(page)
  await page.goto('/#/reviews/999')
  await expect(page.getByRole('alert')).toContainText('There is no such review')
  await page.goto('/#/dashboard')
  await expect(page.getByRole('heading', { level: 1, name: 'Reviews' })).toBeVisible()
  await page.goto('/#/somewhere')
  await expect(page.getByRole('heading', { name: 'There is no such page.' })).toBeVisible()
})

test('house rules start from the file of the repository', async ({ page }) => {
  await play(page, { signedIn: true })
  await page.goto('/#/repositories')
  await page.getByRole('main').getByRole('link', { name: 'House rules' }).click()
  await expect(page.getByLabel('Warnings and blockers')).toBeChecked()
  await page.locator('.rule').filter({ hasText: 'Security' }).getByRole('combobox').selectOption('BLOCKER')
  await expect(page.locator('.yaml pre')).toHaveText('min_severity: WARNING\nseverity_overrides:\n  SECURITY: BLOCKER\n')
  await expect(page.getByRole('link', { name: /edit it on GitHub/ })).toHaveAttribute('href', 'https://github.com/acme/shop/edit/main/.pr-agent.yaml')
  await page.getByLabel('Repository').selectOption('')
  await expect(page.locator('.yaml pre')).toContainText('Everything is on.')
})

test.describe('the examples', () => {
  test('j and k go through the remarks, and a new review runs to its end', async ({ page }) => {
    await play(page)
    await page.goto('/#/example/reviews/118')
    await expect(page.locator('.remark')).toHaveCount(5)
    await page.keyboard.press('j')
    await page.keyboard.press('j')
    await expect(page.locator('.remark[data-on]')).toContainText('SQL')
    await page.keyboard.press('k')
    await expect(page.locator('.remark[data-on]')).toContainText('no test')
    await page.getByRole('button', { name: 'Review again' }).click()
    await expect(page.getByText('It’s reading the changes now.')).toBeVisible()
    await expect(page.getByText('1 blocker, 3 warnings and 1 nit in 2 files.')).toBeVisible()
  })

  test('every dot in the chart says which review it is', async ({ page }) => {
    await play(page)
    await page.goto('/#/example/insights')
    await page.locator('.dots a').first().hover()
    await expect(page.locator('.tip')).toContainText('Risk')
    await page.getByLabel('Period').selectOption('7')
    await expect(page).toHaveURL(/days=7/)
  })
})
