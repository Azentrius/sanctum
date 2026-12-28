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
});
