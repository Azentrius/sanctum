// SPDX-License-Identifier: GPL-3.0-or-later
import { describe, expect, it } from 'vitest';

import { dueOn } from './task-edit.helpers';

describe('dueOn', () => {
  it('has no due date without a chosen day', () => {
    expect(dueOn(null)).toBeUndefined();
    expect(dueOn(undefined, new Date(2026, 11, 28, 14, 30))).toBeUndefined();
    expect(dueOn('')).toBeUndefined();
  });

  it('takes the day only, not the time the picker adds', () => {
    expect(dueOn('2026-12-31T17:45:00')).toEqual(new Date(2026, 11, 31));
    expect(dueOn('2026-12-31')).toEqual(new Date(2026, 11, 31));
  });

  it('keeps the time the task was due at before', () => {
    const before = new Date(2026, 11, 28, 14, 30, 15);

    expect(dueOn('2026-12-31T14:30', before)).toEqual(new Date(2026, 11, 31, 14, 30, 15));
    expect(dueOn('2026-12-31T17:45:00', before)).toEqual(new Date(2026, 11, 31, 14, 30, 15));
  });
});
