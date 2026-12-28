// SPDX-License-Identifier: GPL-3.0-or-later
import { describe, expect, it } from 'vitest';

import { AccountCalendar, Task } from '../../../core/accounts/account.model';
import { flattenTaskGroups, neighbourTaskId } from './tasks-list.helpers';

const task = (id: string, listId: string): Task => ({
  id,
  uid: id,
  accountId: 'acc-1',
  listId,
  url: `/tasks/${id}`,
  title: `Task ${id}`,
  completed: false,
});

const list = (id: string): AccountCalendar => ({
  id,
  accountId: 'acc-1',
  url: `/calendars/${id}`,
  displayName: 'Personal',
  color: '#0082c9',
  enabled: true,
  supportedComponents: ['VTODO'],
  readOnly: false,
});

describe('flattenTaskGroups', () => {
  it('interleaves group headers and tasks for virtual scrolling', () => {
    const rows = flattenTaskGroups([
      {
        list: list('list-a'),
        tasks: [
          { task: task('t1', 'list-a'), depth: 0 },
          { task: task('t2', 'list-a'), depth: 1 },
        ],
      },
    ]);

    expect(rows).toHaveLength(3);
    expect(rows[0]).toMatchObject({ kind: 'header', id: 'header-list-a' });
    expect(rows[1]).toMatchObject({ kind: 'task', id: 't1' });
    expect(rows[2]).toMatchObject({ kind: 'task', id: 't2' });
  });

  it('skips empty groups', () => {
    const rows = flattenTaskGroups([
      {
        list: list('list-empty'),
        tasks: [],
      },
    ]);

    expect(rows).toHaveLength(0);
  });
});

describe('neighbourTaskId', () => {
  const rows = (...lists: string[][]) =>
    flattenTaskGroups(
      lists.map((ids, index) => ({
        list: list(`list-${index}`),
        tasks: ids.map((id) => ({ task: task(id, `list-${index}`), depth: 0 })),
      })),
    );

  it('goes on with the next task', () => {
    expect(neighbourTaskId(rows(['t1', 't2', 't3']), 't2', rows(['t1', 't3']))).toBe('t3');
  });

  it('skips the header of the next list', () => {
    expect(neighbourTaskId(rows(['t1'], ['t2']), 't1', rows([], ['t2']))).toBe('t2');
  });

  it('goes back when the last task is done', () => {
    expect(neighbourTaskId(rows(['t1', 't2', 't3']), 't3', rows(['t1', 't2']))).toBe('t2');
  });

  it('leaves out tasks that disappeared at the same time', () => {
    expect(neighbourTaskId(rows(['t1', 't2', 't3']), 't1', rows(['t3']))).toBe('t3');
  });

  it('finds nothing in an empty list', () => {
    expect(neighbourTaskId(rows(['t1']), 't1', rows([]))).toBeUndefined();
  });
});
