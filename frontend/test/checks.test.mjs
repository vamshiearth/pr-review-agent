import assert from 'node:assert/strict'
import { readFileSync, readdirSync, mkdtempSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
import { describe, test } from 'node:test'
import ts from 'typescript'

// The files are TypeScript, so they are translated into a folder of their own first.
const folder = mkdtempSync(join(tmpdir(), 'checks-'))
const source = new URL('../src/review/', import.meta.url)
for (const name of readdirSync(source).filter((file) => file.endsWith('.ts'))) {
  const { outputText } = ts.transpileModule(readFileSync(new URL(name, source), 'utf8'), { compilerOptions: { target: 'ES2022', module: 'ESNext', verbatimModuleSyntax: true } })
  writeFileSync(join(folder, name.replace('.ts', '.mjs')), outputText.replace(/from '\.\/([\w-]+)'/g, "from './$1.mjs'"))
}
const { checkFile, checkChange } = await import(pathToFileURL(join(folder, 'checks.mjs')))
const { fromYaml, toYaml, matches, NO_RULES } = await import(pathToFileURL(join(folder, 'rules.mjs')))
const { asNewFile, rows } = await import(pathToFileURL(join(folder, 'patch.mjs')))

describe('the same answers as the server', () => {
  const cases = JSON.parse(readFileSync(new URL('../../backend/src/test/resources/checks.json', import.meta.url), 'utf8'))
  for (const { name, path, patch, found } of cases) {
    test(name, () => assert.deepEqual(checkFile({ path, patch }).map(({ line, severity, category, suggestedFix }) => ({ line, severity, category, ...(suggestedFix === null ? {} : { fix: suggestedFix }) })), found))
  }
})

test('a missing test is one remark about the whole change', () => {
  const file = (path, lines) => ({ path, patch: asNewFile(Array(lines).fill('int a;').join('\n')) })
  const [remark, ...more] = checkChange([file('src/A.java', 6), file('src/B.java', 30)])
  assert.equal(more.length, 0)
  assert.equal(remark.filePath, 'src/B.java')
  assert.match(remark.message, /^36 lines/)
  assert.deepEqual(checkChange([file('src/A.java', 30), file('src/test/java/ATest.java', 1)]), [])
})

test('house rules change and hide findings', () => {
  const file = { path: 'src/A.java', patch: asNewFile('String password = "hunter2secret";\nSystem.out.println(1);') }
  assert.deepEqual(checkFile(file, fromYaml('disabled_checks: [security]')).map((f) => f.category), ['STYLE'])
  assert.deepEqual(checkFile(file, fromYaml('severity_overrides: { SECURITY: nit }')).map((f) => f.severity), ['NIT', 'NIT'])
  assert.equal(checkFile(file, fromYaml('min_severity: WARNING')).length, 1)
})

test('house rules survive the way to the file and back', () => {
  const rules = { ...NO_RULES, minimum: 'WARNING', disabled: ['STYLE'], overrides: { SECURITY: 'BLOCKER' }, ignored: ['docs/**', '*.md'], guidelines: ['Money: always BigDecimal', 'No new dependencies'], learn: true }
  assert.deepEqual(fromYaml(toYaml(rules)), rules)
  assert.deepEqual(fromYaml(toYaml(NO_RULES)), NO_RULES)
})

test('globs match like on the server', () => {
  for (const [glob, path, expected] of [['docs/**', 'docs/a/b.md', true], ['**/generated/**', 'generated/X.java', true], ['**/generated/**', 'src/generated/X.java', true], ['*.md', 'docs/a.md', false], ['src/(old)/*', 'src/(old)/A.java', true], ['docs/', 'docs/x/y', true]])
    assert.equal(matches(glob, path), expected, `${glob} ${path}`)
})

test('a diff becomes rows with numbers', () => {
  assert.deepEqual(rows('@@ -4,3 +4,3 @@\n a\n-b\n+c\n d\n\\ No newline at end of file').map((r) => `${r.kind} ${r.number}`), ['gap null', 'same 4', 'gone null', 'added 5', 'same 6'])
})
