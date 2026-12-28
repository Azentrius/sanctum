// SPDX-License-Identifier: GPL-3.0-or-later
import fs from 'node:fs';
import path from 'node:path';
import { AxeBuilder } from '@axe-core/playwright';
import { expect, test as base } from '@playwright/test';

import { phone } from './phone.mjs';
import { NOW, sampleData } from './sample-data.mjs';

/** How long the page may take to answer after a step, and a step as a whole. */
const ANSWER_MS = 5_000;
const STEP_MS = 20_000;

/**
 * Rules of axe-core with findings from before this test. The summary of every run lists them; a finding
 * of any other rule fails the test. Take a rule out once its findings are fixed.
 */
const KNOWN_RULES = ['aria-allowed-attr', 'color-contrast', 'label-content-name-mismatch', 'role-img-alt'];

const texts = Object.fromEntries(
  ['de', 'en'].map((lang) => [
    lang,
    JSON.parse(fs.readFileSync(new URL(`../src/assets/i18n/${lang}.json`, import.meta.url), 'utf8')),
  ]),
);

/** The app in the browser, with what a user does in it. */
export class App {
  /** What must not happen: errors, and requests to anything but the web build. */
  problems = [];

  constructor(page, lang, testInfo) {
    this.page = page;
    this.lang = lang;
    this.testInfo = testInfo;
    page.on('pageerror', (error) => this.problems.push(`uncaught error: ${error.message}`));
    page.on('console', (message) => {
      if (message.type() === 'error') {
        this.problems.push(`console error: ${message.text()}`);
      }
    });
  }

  /** A text of the app, such as `t('APP.SAVE')`. */
  t(key, lang = this.lang) {
    const text = key.split('.').reduce((part, name) => part?.[name], texts[lang]);
    if (typeof text !== 'string') {
      throw new Error(`No text ${key} in ${lang}.json`);
    }
    return text;
  }

  /** Starts the app with the sample data, which `change` may alter before. */
  async open(change = () => {}) {
    const data = sampleData(this.lang);
    change(data);
    await this.page.clock.setFixedTime(NOW);
    await this.page.addInitScript(phone, data);
    await this.step('open the app', async () => {
      await this.page.goto('/');
      await expect(this.page.getByRole('heading', { level: 1 })).toBeVisible({ timeout: 15_000 });
    });
  }

  /**
   * Does something and then checks what holds after every step: the page answers, there was no error,
   * nothing was asked for elsewhere, and nothing is wider than the window.
   *
   * A stuck main thread answers nobody, so each question to the page has its own time limit here.
   */
  async step(name, action) {
    await base.step(name, async () => {
      const failure = await within(STEP_MS, action()).then(
        () => null,
        (error) => error,
      );
      const answers = await within(ANSWER_MS, this.page.evaluate(() => true)).catch(() => false);
      if (!answers) {
        throw new Error(`The page is stuck after "${name}": no answer for ${ANSWER_MS / 1000} seconds.`);
      }
      expect(this.problems, `errors after "${name}"`).toEqual([]);
      if (failure) {
        throw failure;
      }
      await this.page.waitForFunction(isStill);
      expect(await this.page.evaluate(tooWide), `wider than the window after "${name}"`).toEqual([]);
    });
  }

  /** Keeps a screenshot of the page and checks its accessibility. */
  async look(name) {
    await base.step(`look at ${name}`, async () => {
      await expect(this.page.locator('ion-spinner:visible, ion-skeleton-text:visible')).toHaveCount(0);
      const file = path.join(this.testInfo.project.outputDir, 'pages', `${name}-${this.lang}`);
      await this.page.screenshot({ path: `${file}.png` });

      const { violations } = await new AxeBuilder({ page: this.page })
        .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
        // The other mode opens a second page for the result, which only frames need
        .setLegacyMode(true)
        .analyze();
      const findings = violations.flatMap(({ id, help, nodes }) =>
        nodes.map(({ target, failureSummary }) => ({ id, help, target: target.flat().join(' '), failureSummary })),
      );
      if (findings.length > 0) {
        fs.writeFileSync(`${file}.json`, `${JSON.stringify(findings, null, 2)}\n`);
      }
      expect(findings.filter(({ id }) => !KNOWN_RULES.includes(id))).toEqual([]);
    });
  }

  /** The page with this title is there, and no other. */
  async expectTitle(key, lang) {
    await expect(this.page.getByRole('heading', { level: 1 })).toHaveText([this.t(key, lang)]);
  }

  button(key, scope = this.page) {
    return scope.getByRole('button', { name: this.t(key), exact: true });
  }

  /** Picks an option of the `ion-select` with this label, in the sheet or list it opens. */
  async choose(scope, labelKey, optionKey) {
    // The name of the button is the label and the value
    const button = this.page.getByRole('button', { name: new RegExp(`^${this.t(labelKey)}`) });
    await scope.locator('ion-select').filter({ has: button }).click();
    const options = this.page.locator('ion-action-sheet, ion-select-popover');
    await options.getByText(this.t(optionKey), { exact: true }).click();
    await expect(options).toHaveCount(0);
  }

  /** The button of a date field. */
  dateButton(id) {
    return this.page.locator(`ion-datetime-button[datetime="${id}"] #date-button`);
  }

  /** Opens the date dialog of a field and goes one month ahead and back. */
  async openDate(id) {
    await this.dateButton(id).click();
    const dialog = this.page.locator(`ion-datetime#${id}.datetime-ready`);
    const month = dialog.locator('.calendar-month-year');
    await expect(month).toBeVisible();
    const before = (await month.innerText()).trim();
    await this.button('DATETIME.NEXT_MONTH', dialog).click();
    await expect(month).not.toHaveText(before);
    await this.button('DATETIME.PREVIOUS_MONTH', dialog).click();
    await expect(month).toHaveText(before);
    return dialog;
  }

  /** A day of May in the date dialog. */
  day(dialog, day) {
    return dialog.locator(`.calendar-day[data-month="5"][data-day="${day}"]`);
  }

  /** Leaves a dialog without buttons by a tap next to it. */
  async closeDialog(dialog) {
    await this.page
      .locator('ion-modal:not(.overlay-hidden) ion-backdrop')
      .click({ position: { x: 10, y: 10 } });
    await expect(dialog).toBeHidden();
  }

  /** The options of the last call of a native method, such as `SanctumSync.createEvent`. */
  async lastNativeCall(call) {
    const calls = await this.page.evaluate(() => window.nativeCalls);
    return calls.findLast((entry) => entry.call === call)?.options;
  }
}

export const test = base.extend({
  lang: ['en', { option: true }],
  app: async ({ page, baseURL, lang }, use, testInfo) => {
    const app = new App(page, lang, testInfo);
    await page.route(
      (url) => url.origin !== baseURL,
      (route) => {
        app.problems.push(`request to ${route.request().url()}`);
        return route.abort();
      },
    );
    await use(app);
    expect(app.problems, 'errors at the end of the test').toEqual([]);
  },
});

export { expect };

/** Fails when `promise` takes longer. Playwright's own limits do not cover every question to a page. */
async function within(ms, promise) {
  let timer;
  const limit = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error(`Not done after ${ms / 1000} seconds.`)), ms);
  });
  try {
    return await Promise.race([promise, limit]);
  } finally {
    clearTimeout(timer);
  }
}

/** Runs in the page: whether the change of page and every animation that ends is over. */
function isStill() {
  // The components of Ionic animate inside their shadow roots, which `document` leaves out
  const animations = (root) => [
    ...root.getAnimations(),
    ...[...root.querySelectorAll('*')].flatMap(({ shadowRoot }) => (shadowRoot ? animations(shadowRoot) : [])),
  ];
  return (
    !document.querySelector('.ion-page-invisible') &&
    animations(document).every(
      ({ playState, effect }) => playState !== 'running' || effect?.getComputedTiming().iterations === Infinity,
    )
  );
}

/** Runs in the page: what is wider than its place, so that the page moves sideways or is cut off. */
function tooWide() {
  const contents = [...document.querySelectorAll('ion-content')].map((content) => [
    content.closest('.ion-page, ion-menu')?.localName ?? 'ion-content',
    content.shadowRoot?.querySelector('.inner-scroll'),
  ]);
  return [['window', document.scrollingElement], ...contents]
    .filter(([, element]) => element && element.clientWidth > 0 && element.scrollWidth > element.clientWidth + 1)
    .map(([name, element]) => `${name}: ${element.scrollWidth} instead of ${element.clientWidth} pixels`);
}
