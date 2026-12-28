// SPDX-License-Identifier: GPL-3.0-or-later
import fs from 'node:fs';
import path from 'node:path';
import { describe, expect, it } from 'vitest';

import { openingTags, templateFiles } from './templates.mjs';

const root = path.join(__dirname, '..', '..', 'src', 'app');

/** "file: tag" of every `<name>` in the app's templates that `isFine` rejects. */
function offenders(name: string, isFine: (tag: string) => boolean): string[] {
  return templateFiles(root).flatMap((file: string) =>
    openingTags(fs.readFileSync(file, 'utf8'), name)
      .filter((tag: string) => !isFine(tag))
      .map((tag: string) => `${path.relative(root, file)}: ${tag}`),
  );
}

describe('openingTags', () => {
  it('finds tags over several lines, with ">" inside a value', () => {
    const tags = openingTags(
      `<ion-select\n  [label]="a > b"\n  interface="popover"\n>\n<ion-select-option>x</ion-select-option></ion-select>`,
      'ion-select',
    );
    expect(tags).toEqual([`<ion-select\n  [label]="a > b"\n  interface="popover"\n>`]);
  });
});

/** Ionic's own texts are English and have no language setting, so each template passes its own. */
describe('texts Ionic brings along', () => {
  it('finds the templates at all', () => {
    expect(offenders('ion-select', () => false).length).toBeGreaterThan(5);
  });

  it('are translated on the cancel button of a choice', () => {
    // Only the popover has no cancel button
    expect(
      offenders('ion-select', (tag) => /interface="popover"|\[cancelText\]=/.test(tag)),
    ).toEqual([]);
  });

  it('are translated on the back button', () => {
    expect(offenders('ion-back-button', (tag) => tag.includes('[appAriaLabel]='))).toEqual([]);
  });

  it('are translated in the date picker', () => {
    expect(offenders('ion-datetime', (tag) => tag.includes('appDatetimeNames'))).toEqual([]);
  });

  it('are translated on the buttons below the date picker', () => {
    const translated = (tag: string) =>
      (!tag.includes('[showDefaultButtons]') || /\[cancelText\]=[^]*\[doneText\]=/.test(tag)) &&
      (!tag.includes('[showClearButton]') || tag.includes('[clearText]='));

    expect(offenders('ion-datetime', translated)).toEqual([]);
  });
});

describe('date fields', () => {
  it('decide when the dialog opens whether the date can be removed, not while it closes', () => {
    expect(
      offenders('ion-datetime', (tag) => !/\[showClearButton\]="[^"]*form\./.test(tag)),
    ).toEqual([]);
  });

  it('do not switch between a date and a date with a time, which their button would not notice', () => {
    expect(offenders('ion-datetime', (tag) => !tag.includes('[presentation]='))).toEqual([]);
  });
});

/** What screen readers need and nobody notices missing on the screen. */
describe('names and roles for screen readers', () => {
  it('make every page title a heading, which takes the focus on a new page', () => {
    expect(
      offenders('ion-title', (tag) => tag.includes('role="heading"') && tag.includes('aria-level="1"')),
    ).toEqual([]);
  });

  it('say what a date is for', () => {
    expect(
      offenders('ion-datetime-button', (tag) => tag.includes('[appDatetimeButtonLabel]=')),
    ).toEqual([]);
  });

  it('can be found by touching a choice', () => {
    expect(offenders('ion-select', (tag) => tag.includes('appTouchableSelect'))).toEqual([]);
  });

  it('say whether a calendar or list is shown', () => {
    expect(
      offenders('ion-chip', (tag) => !tag.includes('(click)=') || tag.includes('[attr.aria-checked]=')),
    ).toEqual([]);
  });
});
