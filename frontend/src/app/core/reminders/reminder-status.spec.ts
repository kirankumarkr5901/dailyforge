import { describe, expect, it } from 'vitest';

import { Reminder, reminderStatus } from './reminders.api';

const base: Reminder = {
  id: 'r1',
  title: 'Pay rent',
  notes: null,
  kind: 'MONTH_DATE',
  daysMask: null,
  everyWeeks: null,
  monthDay: 1,
  nth: null,
  weekday: null,
  yearMonth: null,
  onDate: null,
  startDate: '2026-11-01',
  remindAt: '09:00:00',
  points: 3,
  repeats: 'Every month on the 1st',
  dueOn: null,
  dueSince: null,
  overdue: false,
  doneToday: false,
  nextOn: '2027-01-01',
};

describe('reminderStatus', () => {
  it('says when it is due, overdue or next', () => {
    expect(reminderStatus({ ...base, dueOn: '2026-12-06' }, '2026-12-06')).toBe('Due today');
    expect(reminderStatus({ ...base, dueOn: '2026-12-01', overdue: true }, '2026-12-06')).toBe(
      'Overdue since Tue 1 Dec',
    );
    expect(reminderStatus({ ...base, dueOn: '2026-12-05' }, '2026-12-06')).toBe(
      'Due since Sat 5 Dec',
    );
    expect(reminderStatus(base, '2026-12-06')).toBe('Next: Fri 1 Jan');
    expect(reminderStatus({ ...base, doneToday: true }, '2026-12-06')).toBe(
      'Done · next Fri 1 Jan',
    );
  });
});
