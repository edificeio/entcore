import { WeekSchedule } from './resources.service';

const DAYS_PER_WEEK = 7;
const HOURS_PER_DAY = 24;
const HOURS_PER_WEEK = DAYS_PER_WEEK * HOURS_PER_DAY;

/** Devices are locked from (fromDay, fromHour) until (toDay, toHour) excluded; days from 0 = Monday, wrapping over the week */
export interface QuietHoursInterval {
    fromDay: number;
    fromHour: number;
    toDay: number;
    toHour: number;
}

/** Seven days without quiet hours: lifts the restriction */
export const NO_QUIET_HOURS: WeekSchedule = [[], [], [], [], [], [], []];

export function isEmptySchedule(schedule: WeekSchedule | null): boolean {
    return !schedule || schedule.every(day => !day || day.length === 0);
}

export function sameSchedule(a: WeekSchedule, b: WeekSchedule): boolean {
    const normalize = (s: WeekSchedule) => JSON.stringify(s.map(day => [...(day || [])].sort((x, y) => x - y)));
    return normalize(a) === normalize(b);
}

/** An interval starting and ending at the same time is ambiguous (nothing or the whole week), so it is refused */
export function isValidInterval(interval: QuietHoursInterval): boolean {
    return interval.fromDay * HOURS_PER_DAY + interval.fromHour !== interval.toDay * HOURS_PER_DAY + interval.toHour;
}

/** Union of the hours covered by the intervals, as the ENT format expects */
export function intervalsToSchedule(intervals: QuietHoursInterval[]): WeekSchedule {
    const locked = new Array<boolean>(HOURS_PER_WEEK).fill(false);
    intervals.filter(isValidInterval).forEach(interval => {
        const start = interval.fromDay * HOURS_PER_DAY + interval.fromHour;
        let end = interval.toDay * HOURS_PER_DAY + interval.toHour;
        if (end <= start) {
            end += HOURS_PER_WEEK;
        }
        for (let hour = start; hour < end; hour++) {
            locked[hour % HOURS_PER_WEEK] = true;
        }
    });
    return Array.from({ length: DAYS_PER_WEEK }, (_, day) =>
        Array.from({ length: HOURS_PER_DAY }, (__, hour) => hour).filter(hour => locked[day * HOURS_PER_DAY + hour]));
}

/** Contiguous runs of locked hours, a run crossing Sunday night included, as edited in the popup */
export function scheduleToIntervals(schedule: WeekSchedule | null): QuietHoursInterval[] {
    const locked = new Array<boolean>(HOURS_PER_WEEK).fill(false);
    (schedule || []).forEach((hours, day) => (hours || []).forEach(hour => {
        if (day < DAYS_PER_WEEK && hour >= 0 && hour < HOURS_PER_DAY) {
            locked[day * HOURS_PER_DAY + hour] = true;
        }
    }));
    const firstFree = locked.indexOf(false);
    if (firstFree < 0) {
        // The whole week: cannot be told apart from an empty interval, kept as a full-week one
        return [{ fromDay: 0, fromHour: 0, toDay: 0, toHour: 0 }];
    }
    const intervals: QuietHoursInterval[] = [];
    let start: number | null = null;
    // Starts on a free hour so that a run wrapping over the week end is read in one piece
    for (let offset = 1; offset <= HOURS_PER_WEEK; offset++) {
        const hour = (firstFree + offset) % HOURS_PER_WEEK;
        if (locked[hour] && start === null) {
            start = hour;
        } else if (!locked[hour] && start !== null) {
            intervals.push({
                fromDay: Math.floor(start / HOURS_PER_DAY),
                fromHour: start % HOURS_PER_DAY,
                toDay: Math.floor(hour / HOURS_PER_DAY),
                toHour: hour % HOURS_PER_DAY,
            });
            start = null;
        }
    }
    return intervals.sort((a, b) => (a.fromDay * HOURS_PER_DAY + a.fromHour) - (b.fromDay * HOURS_PER_DAY + b.fromHour));
}


/** Days sharing the same usable hours, each range being [from, to) in hours, to = 24 for midnight */
export interface UsableDays {
    fromDay: number;
    toDay: number;
    ranges: Array<[number, number]>;
}

/** Usable hours of each day, consecutive days with the same ones grouped; days without any are left out */
export function usableDays(schedule: WeekSchedule): UsableDays[] {
    const groups: UsableDays[] = [];
    for (let day = 0; day < DAYS_PER_WEEK; day++) {
        const locked = new Set((schedule[day] || []));
        const ranges: Array<[number, number]> = [];
        for (let hour = 0; hour < HOURS_PER_DAY; hour++) {
            if (locked.has(hour)) {
                continue;
            }
            const last = ranges[ranges.length - 1];
            if (last && last[1] === hour) {
                last[1] = hour + 1;
            } else {
                ranges.push([hour, hour + 1]);
            }
        }
        if (ranges.length === 0) {
            continue;
        }
        const previous = groups[groups.length - 1];
        if (previous && previous.toDay === day - 1 && JSON.stringify(previous.ranges) === JSON.stringify(ranges)) {
            previous.toDay = day;
        } else {
            groups.push({ fromDay: day, toDay: day, ranges });
        }
    }
    return groups;
}
