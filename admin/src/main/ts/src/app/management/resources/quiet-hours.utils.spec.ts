import { DEFAULT_QUIET_HOURS_SCHEDULE, QUIET_HOURS_TEMPLATES } from 'src/app/core/services/timezone.service';
import {
    intervalsToSchedule,
    isValidInterval,
    NO_QUIET_HOURS,
    sameSchedule,
    scheduleToIntervals,
    usableDays
} from './quiet-hours.utils';

describe('quiet hours utils', () => {
    it('reads the default schedule as five night intervals, the weekend one wrapping over Sunday', () => {
        expect(scheduleToIntervals(DEFAULT_QUIET_HOURS_SCHEDULE)).toEqual([
            { fromDay: 0, fromHour: 20, toDay: 1, toHour: 7 },
            { fromDay: 1, fromHour: 20, toDay: 2, toHour: 7 },
            { fromDay: 2, fromHour: 20, toDay: 3, toHour: 7 },
            { fromDay: 3, fromHour: 20, toDay: 4, toHour: 7 },
            { fromDay: 4, fromHour: 20, toDay: 0, toHour: 7 },
        ]);
    });

    it('writes back the schedule it read', () => {
        const schedule = intervalsToSchedule(scheduleToIntervals(DEFAULT_QUIET_HOURS_SCHEDULE));
        expect(sameSchedule(schedule, DEFAULT_QUIET_HOURS_SCHEDULE)).toBe(true);
    });

    it('merges overlapping intervals', () => {
        const schedule = intervalsToSchedule([
            { fromDay: 2, fromHour: 12, toDay: 2, toHour: 15 },
            { fromDay: 2, fromHour: 14, toDay: 2, toHour: 18 },
        ]);
        expect(schedule[2]).toEqual([12, 13, 14, 15, 16, 17]);
        expect(scheduleToIntervals(schedule)).toEqual([{ fromDay: 2, fromHour: 12, toDay: 2, toHour: 18 }]);
    });

    it('ignores an interval starting and ending at the same time', () => {
        const interval = { fromDay: 1, fromHour: 8, toDay: 1, toHour: 8 };
        expect(isValidInterval(interval)).toBe(false);
        expect(sameSchedule(intervalsToSchedule([interval]), NO_QUIET_HOURS)).toBe(true);
    });

    it('reads an empty schedule as no interval', () => {
        expect(scheduleToIntervals(NO_QUIET_HOURS)).toEqual([]);
        expect(scheduleToIntervals(null)).toEqual([]);
    });

    it('reads the templates as rows and writes them back unchanged', () => {
        const usable = (id: string) => {
            const schedule = intervalsToSchedule(scheduleToIntervals(QUIET_HOURS_TEMPLATES[id]));
            expect(sameSchedule(schedule, QUIET_HOURS_TEMPLATES[id])).toBe(true);
            return schedule.map(locked => Array.from({ length: 24 }, (_, hour) => hour).filter(hour => !locked.includes(hour)));
        };
        const range = (from: number, to: number) => Array.from({ length: to - from }, (_, i) => from + i);
        expect(usable('strong')).toEqual([range(8, 17), range(8, 17), range(8, 17), range(8, 17), range(8, 17), [], []]);
        expect(usable('moderate')).toEqual(Array(7).fill(range(7, 20)));
        expect(usable('weak')).toEqual(Array(7).fill(range(6, 22)));
    });

    it('groups the consecutive days sharing the same usable hours', () => {
        expect(usableDays(DEFAULT_QUIET_HOURS_SCHEDULE)).toEqual([{ fromDay: 0, toDay: 4, ranges: [[7, 20]] }]);
        expect(usableDays(QUIET_HOURS_TEMPLATES.weak)).toEqual([{ fromDay: 0, toDay: 6, ranges: [[6, 22]] }]);
        expect(usableDays(NO_QUIET_HOURS)).toEqual([{ fromDay: 0, toDay: 6, ranges: [[0, 24]] }]);
    });
});
