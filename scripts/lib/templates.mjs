// SPDX-License-Identifier: GPL-3.0-or-later
import fs from 'node:fs';
import path from 'node:path';

/** Every template file below `root`, and every component source, which may hold one inline. */
export function templateFiles(root) {
  return fs
    .readdirSync(root, { recursive: true, encoding: 'utf8' })
    .filter((file) => /\.(html|component\.ts|page\.ts)$/.test(file))
    .map((file) => path.join(root, file));
}

/**
 * The opening tags `<name …>` in a template, attribute values with `>` included.
 * Good enough for our own templates; it does not parse HTML.
 */
export function openingTags(template, name) {
  const attributes = String.raw`(?:\s+[^\s"'>/=]+(?:\s*=\s*(?:"[^"]*"|'[^']*'))?)*`;
  return template.match(new RegExp(String.raw`<${name}${attributes}\s*/?>`, 'g')) ?? [];
}
