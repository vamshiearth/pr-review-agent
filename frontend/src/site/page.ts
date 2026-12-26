/** What is printed on the sheets: pull request 4 of CloudPilot, the way GitHub shows it. */

/** Decimetres on the page. */
export const LINE = { height: 0.098, char: 0.0312 }
export const LEFT = 0.32
export const FIRST = 0.8

type Row = [number: string, kind: '+' | ' ' | '…', text: string]
export type Page = { title: string; push: string; rows: Row[] }

/** The real lines. The long one is wrapped, as a printer would do it. */
export const BEFORE: Page = {
  title: 'Demo: PR Review Agent test #4',
  push: 'commit 1',
  rows: [
    ['3', ' ', 'public enum CostSource {'],
    ['4', ' ', '    SIMULATED,'],
    ['5', '+', '    AWS_COST_EXPLORER;'],
    ['', '…', ''],
    ['9', '+', '    public static CostSource parseLeniently('],
    ['', '+', '        String raw, String fallback, String region,'],
    ['', '+', '        String tenant, String service, String account,'],
    ['', '+', '        String env, String version) {'],
    ['10', '+', '        try {'],
    ['11', '+', '            return valueOf(raw);'],
    ['12', '+', '        } catch (IllegalArgumentException e) {'],
    ['13', '+', '        }'],
    ['14', '+', '        return SIMULATED;'],
    ['15', '+', '    }'],
    ['16', '+', '}'],
  ],
}

export const AFTER: Page = {
  title: 'Demo: PR Review Agent test #4',
  push: 'commit 2',
  rows: [
    ['4', ' ', '    SIMULATED,'],
    ['5', '+', '    AWS_COST_EXPLORER;'],
    ['', '…', ''],
    ['9', '+', '    public static CostSource parse(String raw) {'],
    ['10', '+', '        if (raw == null) return SIMULATED;'],
    ['11', '+', '        try {'],
    ['12', '+', '            return valueOf(raw);'],
    ['13', '+', '        } catch (IllegalArgumentException e) {'],
    ['14', '+', '            return SIMULATED;'],
    ['15', '+', '        }'],
    ['16', '+', '    }'],
    ['17', '+', '}'],
  ],
}

/** @param page null for the sheets below, of which only the edges show */
export function drawPage(canvas: HTMLCanvasElement, page: Page | null) {
  const g = canvas.getContext('2d')!
  const unit = canvas.width / 2.1
  g.scale(unit, unit)
  g.fillStyle = '#fdfdfc'
  g.fillRect(0, 0, 2.1, 2.97)
  const print = (text: string, x: number, y: number, size: number, color = '#17191d', weight = 500) => {
    // Canvas text is set in whole pixels, so it is drawn large and scaled down.
    g.save()
    g.translate(x, y)
    g.scale(size / 100, size / 100)
    g.font = `${weight} 100px "Martian Mono"`
    g.fillStyle = color
    g.fillText(text, 0, 0)
    g.restore()
  }
  if (!page) {
    for (let i = 0; i < 26; i++) print('· '.repeat(8 + ((i * 7) % 15)), 0.32, 0.4 + i * 0.09, 0.046, '#9aa1a8')
    return
  }
  print('vamshiearth/CloudPilot', 0.14, 0.2, 0.046, '#5c646d')
  print('Pull request', 0.14, 0.29, 0.046, '#5c646d')
  print(page.title, 0.14, 0.42, 0.066, '#17191d', 700)
  g.fillStyle = '#eceff1'
  g.beginPath()
  g.roundRect(0.1, 0.5, 1.9, 0.16, 0.025)
  g.fill()
  print('CostSource.java', 0.16, 0.6, 0.05, '#17191d', 700)
  print(page.push, 1.62, 0.6, 0.044, '#5c646d')

  page.rows.forEach(([number, kind, text], i) => {
    const y = FIRST + i * LINE.height
    if (kind === '+') {
      g.fillStyle = '#e4f4e6'
      g.fillRect(0.1, y - LINE.height * 0.7, 1.9, LINE.height + 0.001)
    }
    if (kind === '…') {
      g.fillStyle = '#eceff1'
      g.fillRect(0.1, y - LINE.height * 0.62, 1.9, LINE.height * 0.84)
      print('...', LEFT, y - 0.01, 0.046, '#8a929a')
      return
    }
    print(number.padStart(2), 0.13, y, 0.046, '#8a929a')
    if (kind === '+') print('+', LEFT - 0.055, y, 0.05, '#2b7a3d')
    letters(print, text, y)
  })
  print('1', 1.03, 2.86, 0.04, '#8a929a')
}

const WORDS = /\b(public|static|enum|return|try|catch|if|null|String)\b/g

/** Every letter has its place in the grid, so the reviewer's marks land on the right words. */
function letters(print: (text: string, x: number, y: number, size: number, color?: string, weight?: number) => void, text: string, y: number) {
  const strong = new Set<number>()
  for (const match of text.matchAll(WORDS)) for (let i = 0; i < match[0].length; i++) strong.add(match.index + i)
  ;[...text].forEach((letter, i) => { if (letter !== ' ') print(letter, LEFT + i * LINE.char, y, 0.0545, strong.has(i) ? '#23479b' : '#17191d', strong.has(i) ? 600 : 500) })
}
