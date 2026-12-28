// SPDX-License-Identifier: GPL-3.0-or-later
import { expect, test } from './app.mjs';

test('sign-in', async ({ app, page }) => {
  await app.open(({ preferences }) => {
    preferences.accounts = '[]';
  });
  await app.expectTitle('AUTH.TITLE');
  await expect(app.button('AUTH.LOGIN_BUTTON')).toBeDisabled();
  await app.step('enter the address', async () => {
    await page.getByRole('textbox', { name: app.t('AUTH.SERVER_LABEL') }).fill('https://example.invalid');
    await expect(app.button('AUTH.LOGIN_BUTTON')).toBeEnabled();
  });
  await app.look('sign-in');
});

test('app lock', async ({ app, page }) => {
  await app.open(({ preferences }) => {
    preferences['biometric:appLockEnabled'] = 'true';
  });
  await expect(page.getByText(app.t('APP_LOCK.UNLOCK_FAILED'))).toBeVisible();
  await app.look('app-lock');
});

for (const [name, call, message] of [
  ['storage-unavailable', 'CapacitorSQLite.open', 'The database does not open'],
  // Only writing fails. When reading fails too, the app still ends up on the sign-in page.
  ['secure-state-recovery', 'SecureStorage.internalSetItem', 'Key invalidated'],
  ['cert-pin-mismatch', 'DavHttp.request', 'Certificate pin mismatch'],
]) {
  test(`error page ${name}`, async ({ app, page }) => {
    await app.open(({ broken, cache }) => {
      broken[call] = message;
      // As if the tasks were never synced, so the app asks the server when it starts
      delete cache['db:sync:tasks:acc-1'];
    });
    await expect(page).toHaveURL(`/${name}`);
    await app.look(name);
  });
}

test('calendar views', async ({ app, page }) => {
  await app.open();
  await app.expectTitle('CALENDAR.TITLE');
  const calendar = page.locator('app-calendar');
  const range = calendar.locator('.fc-toolbar-title');

  for (const [name, view] of [
    ['MONTH', 'dayGridMonth'],
    ['WEEK', 'timeGridWeek'],
    ['DAY', 'timeGridDay'],
    ['AGENDA', 'listWeek'],
  ]) {
    await app.step(`${name} view`, async () => {
      const tab = page.getByRole('tab', { name: app.t(`CALENDAR.VIEW_${name}`), exact: true });
      await calendar.locator('ion-segment-button').filter({ has: tab }).click();
      await expect(calendar.locator(`.fc-${view}-view`)).toContainText('Dentist');
    });
    await app.look(`calendar-${name.toLowerCase()}`);
    await app.step(`${name} view, ahead and back to today`, async () => {
      const today = await range.innerText();
      await calendar.locator('.fc-next-button').click();
      await expect(range).not.toHaveText(today);
      await app.button('CALENDAR.TODAY', calendar).click();
      await expect(range).toHaveText(today);
    });
  }
});

test('new event', async ({ app, page }) => {
  await app.open();
  const form = page.locator('app-event-edit');
  await app.step('new event', async () => {
    await app.button('CALENDAR.NEW_EVENT').click();
    await app.expectTitle('EVENT.NEW_TITLE');
    await form.getByRole('textbox', { name: app.t('EVENT.FIELD_TITLE'), exact: true }).fill('Summer party');
  });
  await app.look('event-new');

  for (const id of ['dtEnd', 'dtStart']) {
    await app.step(`date dialog ${id}`, async () => {
      const dialog = await app.openDate(id);
      await app.day(dialog, 22).click();
    });
    await app.look(`event-${id}`);
    await app.step(`close ${id}`, async () => {
      await app.closeDialog(page.locator(`ion-datetime#${id}`));
      await expect(app.dateButton(id)).toHaveAccessibleName(/22/);
    });
  }

  await app.step('repetition', async () => {
    await app.choose(form, 'EVENT.FIELD_REPEAT', 'EVENT.REPEAT_WEEKLY');
    await app.choose(form, 'EVENT.FIELD_REPEAT_END', 'EVENT.REPEAT_END_COUNT');
  });
  await app.step('reminder', async () => {
    await app.choose(form, 'EVENT.REMINDER_ADD', 'EVENT.REMINDER_HOUR');
    await expect(app.button('EVENT.REMINDER_REMOVE', form)).toBeVisible();
  });
  await app.step('save', async () => {
    await app.button('APP.SAVE', form).click();
    await app.expectTitle('CALENDAR.TITLE');
    await expect(page.locator('app-calendar')).toContainText('Summer party');
  });
  expect(await app.lastNativeCall('SanctumSync.createEvent')).toMatchObject({
    title: 'Summer party',
    start: Date.parse('2026-05-22T10:00:00+02:00'),
    rrule: 'FREQ=WEEKLY;COUNT=10',
    reminders: [60],
  });
});

test('existing event', async ({ app, page }) => {
  await app.open();
  const form = page.locator('app-event-edit');
  const title = form.getByRole('textbox', { name: app.t('EVENT.FIELD_TITLE'), exact: true });
  await app.step('open the event', async () => {
    await page.locator('app-calendar').getByRole('button', { name: /^Team meeting/ }).first().click();
    await app.expectTitle('EVENT.EDIT_TITLE');
    await expect(title).toHaveValue('Team meeting');
    await expect(app.button('EVENT.REMINDER_REMOVE', form)).toBeVisible();
  });
  await app.look('event-edit');

  await app.step('end of the repetition', async () => {
    await app.closeDialog(await app.openDate('dtUntil'));
  });
  const allDay = form.getByRole('switch', { name: app.t('EVENT.FIELD_ALL_DAY') });
  await app.step('all day', async () => {
    await allDay.click();
    await app.closeDialog(await app.openDate('dtStartDay'));
  });
  await app.step('not all day', async () => {
    await allDay.click();
    await expect(app.dateButton('dtStart')).toBeVisible();
  });
  await app.step('save only this date', async () => {
    await title.fill('Team lunch');
    await app.button('APP.SAVE', form).click();
    await page.locator('ion-action-sheet').getByText(app.t('CALENDAR.SERIES_SCOPE_THIS'), { exact: true }).click();
    await app.expectTitle('CALENDAR.TITLE');
    await expect(page.locator('app-calendar')).toContainText('Team lunch');
  });
  expect(await app.lastNativeCall('SanctumSync.updateEvent')).toMatchObject({
    eventId: 2,
    scope: 'single',
    title: 'Team lunch',
  });
});

test('tasks', async ({ app, page }) => {
  await app.open();
  const form = page.locator('app-task-edit');
  const notSet = `${app.t('TASK.FIELD_DUE')}, ${app.t('DATETIME.NOT_SET')}`;
  const due = app.dateButton('dtDue');

  await app.step('open the tasks', async () => {
    await app.button('TASKS.TITLE', page.locator('app-calendar')).click();
    await app.expectTitle('TASKS.TITLE');
    await expect(page.locator('app-tasks')).toContainText('Buy milk');
  });
  await app.look('tasks');

  await app.step('new task', async () => {
    await app.button('TASKS.NEW').click();
    await app.expectTitle('TASK.NEW_TITLE');
    await form.getByRole('textbox', { name: app.t('TASK.FIELD_TITLE'), exact: true }).fill('Water the plants');
    await expect(due).toHaveAccessibleName(notSet);
  });
  await app.look('task-new');
  await app.step('due date', async () => {
    const dialog = await app.openDate('dtDue');
    await app.day(dialog, 20).click();
    await app.button('APP.OK', dialog).click();
    await expect(dialog).toBeHidden();
    await expect(due).toHaveAccessibleName(/20/);
  });
  await app.step('save the new task', async () => {
    await app.button('APP.SAVE', form).click();
    await app.expectTitle('TASKS.TITLE');
    await expect(page.locator('app-tasks')).toContainText('Water the plants');
  });
  expect((await app.lastNativeCall('DavHttp.request')).data).toContain('DUE;VALUE=DATE:20260520');

  await app.step('existing task', async () => {
    await page.locator('app-tasks').getByRole('button', { name: /^Buy milk/ }).click();
    await app.expectTitle('TASK.EDIT_TITLE');
    await expect(due).toHaveAccessibleName(/15/);
  });
  await app.look('task-edit');
  await app.step('open the due date', () => app.openDate('dtDue'));
  await app.look('task-due');
  await app.step('remove the due date', async () => {
    const dialog = page.locator('ion-datetime#dtDue');
    await app.button('DATETIME.REMOVE', dialog).click();
    await expect(dialog).toBeHidden();
    await expect(due).toHaveAccessibleName(notSet);
  });
  await app.step('save the existing task', async () => {
    await app.button('APP.SAVE', form).click();
    await app.expectTitle('TASKS.TITLE');
  });
  expect((await app.lastNativeCall('DavHttp.request')).data).not.toContain('DUE');
});

test('settings', async ({ app, page }) => {
  await app.open();
  const menu = page.locator('ion-menu');
  const entries = menu.locator('ion-item[routerlink]');
  const openMenu = async () => {
    await app.button('SETTINGS.TITLE', page.locator('app-calendar')).click();
    await expect(menu.getByRole('heading', { level: 1 })).toBeVisible();
  };
  await app.step('open the menu', openMenu);
  await app.look('settings');

  // Whatever the menu offers, so a new page is covered without a change here
  const links = new Set(await entries.evaluateAll((items) => items.map((item) => item.getAttribute('routerlink'))));
  expect(links).toContain('/tabs/settings/sync');
  for (const link of links) {
    await app.step(`open ${link}`, async () => {
      if (await menu.isHidden()) {
        await openMenu();
      }
      await menu.locator(`ion-item[routerlink="${link}"]`).first().click();
      await expect(page).toHaveURL(link);
      await expect(menu).toBeHidden();
      await expect(page.getByRole('heading', { level: 1 })).toHaveCount(1);
    });
    await app.look(link.replace('/tabs/', '').replaceAll('/', '-'));
    await app.step(`leave ${link}`, async () => {
      await page.goBack();
      await app.expectTitle('CALENDAR.TITLE');
    });
  }

  await app.step('change the language', async () => {
    await openMenu();
    await menu.locator('ion-item[routerlink="/tabs/settings/language"]').click();
    await app.expectTitle('SETTINGS.SECTION_LANGUAGE');
    const [name, other] = app.lang === 'de' ? ['English', 'en'] : ['Deutsch', 'de'];
    await page.locator('app-language').getByText(name, { exact: true }).first().click();
    await app.expectTitle('SETTINGS.SECTION_LANGUAGE', other);
  });
});
