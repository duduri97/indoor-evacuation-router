// Browser check against a running build: `npm run build && npm run preview`, then `npm run e2e`.
// Needs a browser once: `npx playwright install chromium`.
// Covers hazards, start position, keyboard use, links that restore a situation, phones and a missing WebGL.
import { chromium } from 'playwright';

const BASE = process.env.E2E_BASE_URL || 'http://127.0.0.1:4173/';
const browser = await chromium.launch({ args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
const errors = [];

async function open(query = '', options = { viewport: { width: 1440, height: 900 } }, before) {
  const page = await browser.newPage(options);
  page.on('pageerror', (error) => errors.push(error.message));
  page.on('console', (message) => { if (message.type() === 'error') errors.push(message.text()); });
  if (before) await page.addInitScript(before);
  await page.goto(BASE + query);
  await page.waitForSelector('.plan-svg');
  return page;
}

function check(condition, name) {
  if (!condition) throw new Error(`FAIL ${name}`);
  console.log(`PASS ${name}`);
}
const route = (page) => page.locator('#route').innerText();
const space = (page, id) => page.locator(`[data-key="${id}"]`);

try {
  const page = await open();
  await page.waitForSelector('.scene canvas');
  check((await route(page)).includes('44 m') && (await route(page)).includes('서문'), 'first view: 44 m to the west gate');
  check((await route(page)).includes('16.5 m 더 멉니다'), 'counting links instead of metres is 16.5 m longer');

  await space(page, 'F2-ST1').click();
  check(!(await route(page)).includes('44 m') && (await page.locator('#blocked').innerText()).startsWith('2곳'), 'closing the west stairs changes the route');
  await space(page, 'F2-ST1').click();
  check((await route(page)).includes('44 m'), 'opening them again brings the route back');

  await page.getByRole('button', { name: '3층 계단 양쪽' }).click();
  await page.getByLabel('누르면 출발 위치').check();
  await page.locator('#floors').getByLabel('3층').check();
  await space(page, 'F3-HALL').click();
  check((await route(page)).includes('안전한 경로가 없습니다'), 'no way out is stated');
  check((await page.locator('#board').innerText()).includes('안전한 경로 없음'), 'the board says so too');

  const restored = await open(new URL(page.url()).search);
  check((await route(restored)).includes('3층 공연 연습장') && (await route(restored)).includes('안전한 경로가 없습니다'), 'the link restores hazards and start');

  const keyboard = await open('?fire=&from=F1-S1');
  await space(keyboard, 'F1-S3').focus();
  await keyboard.keyboard.press('Enter');
  check((await keyboard.locator('#blocked').innerText()).includes('1층 로비'), 'a space can be blocked with the keyboard');
  check(await keyboard.evaluate(() => document.activeElement?.getAttribute('data-key')) === 'F1-S3', 'focus stays on the same space');

  const detour = await open('?fire=F1-ST1,F2-CS-C,F2-CN-C,F2-HALL,F2-HALL&from=F2-N1');
  check(await detour.locator('.plan-svg .route').count() === 2, 'a route that leaves the floor and returns is drawn as two lines');
  check((await detour.locator('#blocked').innerText()).startsWith('4곳'), 'a space listed twice in the link counts once');

  // Click the middle of the canvas: whatever space is there must react.
  const model = await open('?fire=&from=F1-S1');
  await model.waitForSelector('.label.exit');
  await model.waitForTimeout(500);
  const before = await model.locator('#blocked').innerText();
  await model.mouse.click(680, 480);
  const after = await model.locator('#blocked').innerText();
  check(after !== before, 'a click on the 3D model blocks a space');
  await model.mouse.click(680, 480, { button: 'right' });
  check(await model.locator('#blocked').innerText() === after, 'a right click does not');

  const phone = await open('', { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });
  check(await phone.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'no sideways scrolling on a phone');
  const sign = await phone.locator('[data-key="F2-CS-2"] .hit').boundingBox();
  check(sign.width >= 24 && sign.height >= 24, `signs are large enough to tap (${sign.width.toFixed(0)} px)`);
  await phone.locator('[data-key="F2-CS-2"]').scrollIntoViewIfNeeded();
  const box = await phone.locator('[data-key="F2-CS-2"] .face').boundingBox();
  await phone.touchscreen.tap(box.x + box.width / 2, box.y + box.height + 3);
  check((await phone.locator('#blocked').innerText()).startsWith('1곳') && (await phone.locator('.sign.selected').getAttribute('data-key')) === 'F2-CS-2', 'a tap just beside a sign selects the sign');

  const plain = await open('', undefined, () => { HTMLCanvasElement.prototype.getContext = () => null; });
  await plain.waitForSelector('.scene-fallback');
  await space(plain, 'F2-ST1').click();
  check(!(await route(plain)).includes('44 m'), 'without WebGL the floor plan still works');

  const unexpected = errors.filter((text) => !text.includes('WebGL')); // Three.js reports the WebGL case above
  check(unexpected.length === 0, `no page errors ${unexpected.join(' | ')}`);
} finally {
  await browser.close();
}
