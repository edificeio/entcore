import { ChangeDetectionStrategy, Component, EventEmitter, Input, OnChanges, Output, SimpleChanges } from '@angular/core';
import { WeekSchedule } from '../resources.service';
import { QUIET_HOURS_TEMPLATES } from 'src/app/core/services/timezone.service';
import { intervalsToSchedule, isValidInterval, QuietHoursInterval, scheduleToIntervals } from '../quiet-hours.utils';

/** What the editor saves: the schedule's name and its locked hours */
export interface QuietHoursDraft {
    name: string;
    schedule: WeekSchedule;
}

/** Choice starting from a single row, like before templates existed */
const CUSTOM_TEMPLATE = 'custom';

/** Interval offered when adding a row: one weekday night */
const NEW_INTERVAL: QuietHoursInterval = { fromDay: 0, fromHour: 20, toDay: 1, toHour: 7 };

/** Popup editing a named quiet hours schedule as a list of "from day/hour until day/hour" rows */
@Component({
    selector: 'ode-quiet-hours-editor',
    templateUrl: './quiet-hours-editor.component.html',
    styleUrls: ['./quiet-hours-editor.component.scss'],
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class QuietHoursEditorComponent implements OnChanges {
    /** Name and schedule to edit; an empty name creates a new schedule, a null schedule starts with one row */
    @Input() name = '';
    @Input() schedule: WeekSchedule | null = null;
    /** A schedule is identified by its name on Google's side, so it cannot be renamed */
    @Input() editing = false;
    /** Names already used by the other schedules */
    @Input() usedNames: string[] = [];
    @Input() saving = false;
    @Output() save = new EventEmitter<QuietHoursDraft>();
    @Output() cancel = new EventEmitter<void>();

    /** Choices of the template list: the templates, then the custom schedule */
    public readonly templateIds: string[] = [...Object.keys(QUIET_HOURS_TEMPLATES), CUSTOM_TEMPLATE];
    public readonly days = [0, 1, 2, 3, 4, 5, 6];
    public readonly hours = Array.from({ length: 24 }, (_, hour) => hour);

    public draftName = '';
    /** Template the rows come from; editing a row turns it into a custom schedule */
    public templateId: string = CUSTOM_TEMPLATE;
    public intervals: QuietHoursInterval[] = [];
    /** Errors are only shown once a save was attempted */
    public submitted = false;

    ngOnChanges(changes: SimpleChanges): void {
        // Toggling "saving" must not discard the rows being edited
        if (!changes.name && !changes.schedule) {
            return;
        }
        this.draftName = this.name || '';
        this.intervals = this.schedule ? scheduleToIntervals(this.schedule) : [{ ...NEW_INTERVAL }];
        this.templateId = CUSTOM_TEMPLATE;
        this.submitted = false;
    }

    public formatHour(hour: number): string {
        return `${String(hour).padStart(2, '0')}:00`;
    }

    public templateName(id: string): string {
        return `management.resources.quiethours.editor.template.${id}.name`;
    }

    public templateDescription(id: string): string {
        return `management.resources.quiethours.editor.template.${id}.description`;
    }

    /** Fills the rows from the template; the custom choice goes back to a single row */
    public selectTemplate(id: string): void {
        if (id === this.templateId) {
            return;
        }
        const template = QUIET_HOURS_TEMPLATES[id];
        this.templateId = id;
        this.intervals = template ? scheduleToIntervals(template) : [{ ...NEW_INTERVAL }];
    }

    /** The rows no longer match the chosen template */
    public onIntervalsEdited(): void {
        this.templateId = CUSTOM_TEMPLATE;
    }

    public addInterval(): void {
        this.intervals = [...this.intervals, { ...NEW_INTERVAL }];
        this.onIntervalsEdited();
    }

    public removeInterval(index: number): void {
        this.intervals = this.intervals.filter((_, i) => i !== index);
        this.onIntervalsEdited();
    }

    public isValidInterval(interval: QuietHoursInterval): boolean {
        return isValidInterval(interval);
    }

    /** i18n key of the name error, null when the name is valid */
    public get nameError(): string | null {
        const name = this.draftName.trim();
        if (this.editing) {
            return null;
        }
        if (!name) {
            return 'management.resources.quiethours.editor.error.name.required';
        }
        if (name.includes('/')) {
            return 'management.resources.quiethours.editor.error.name.slash';
        }
        if (this.usedNames.some(used => used.toLowerCase() === name.toLowerCase())) {
            return 'management.resources.quiethours.editor.error.name.duplicate';
        }
        return null;
    }

    public get intervalsError(): string | null {
        if (this.intervals.length === 0) {
            return 'management.resources.quiethours.editor.error.empty';
        }
        return this.intervals.every(isValidInterval) ? null : 'management.resources.quiethours.editor.error.interval';
    }

    public submit(): void {
        this.submitted = true;
        if (this.nameError || this.intervalsError) {
            return;
        }
        this.save.emit({ name: this.draftName.trim(), schedule: intervalsToSchedule(this.intervals) });
    }

    public trackByIndex(index: number): number {
        return index;
    }
}
