// SPDX-License-Identifier: GPL-3.0-or-later
import fs from 'node:fs';
import path from 'node:path';

/** After the tests: sums up the accessibility findings, in the CI on the summary page of the run. */
export default function report({ projects }) {
  const folder = path.join(projects[0].outputDir, 'pages');
  const files = fs.existsSync(folder) ? fs.readdirSync(folder).filter((file) => file.endsWith('.json')) : [];
  const rules = new Map();
  for (const file of files) {
    for (const { id, help } of JSON.parse(fs.readFileSync(path.join(folder, file), 'utf8'))) {
      const rule = rules.get(id) ?? { help, places: 0, pages: new Set() };
      rule.places += 1;
      rule.pages.add(file.replace(/-(de|en)\.json$/, ''));
      rules.set(id, rule);
    }
  }
  const rows = [...rules].map(
    ([id, { help, places, pages }]) => `| ${id} | ${help} | ${places} | ${[...pages].sort().join(', ')} |`,
  );
  const text = [
    '### Accessibility findings of axe-core',
    '',
    ...(rows.length > 0 ? ['| Rule | What | Places | Pages |', '|---|---|---|---|', ...rows.sort()] : ['None.']),
    '',
  ].join('\n');
  console.log(text);
  if (process.env.GITHUB_STEP_SUMMARY) {
    fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, `${text}\n`);
  }
}
