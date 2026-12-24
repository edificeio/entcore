import { ChangeDetectionStrategy, Component, Injector, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { MatPaginator } from '@angular/material/paginator';
import { MatTableDataSource } from '@angular/material/table';
import { Data } from '@angular/router';
import { OdeComponent } from 'ngx-ode-core';
import { SelectOption, SpinnerService } from 'ngx-ode-ui';
import { forkJoin, Observable, of, Subscription } from 'rxjs';
import { catchError, finalize, map, switchMap, tap } from 'rxjs/operators';
import { BundlesService } from 'ngx-ode-sijil';
import { NotifyService } from 'src/app/core/services/notify.service';
import { routing } from 'src/app/core/services/routing.service';
import { DEFAULT_QUIET_HOURS_SCHEDULE } from 'src/app/core/services/timezone.service';
import { QuietHoursDraft } from './quiet-hours-editor/quiet-hours-editor.component';
import {
    isEmptySchedule,
    NO_QUIET_HOURS,
    sameSchedule,
    usableDays
} from './quiet-hours.utils';
import { Session } from 'src/app/core/store/mappings/session';
import { SessionModel } from 'src/app/core/store/models/session.model';
import { StructureModel } from 'src/app/core/store/models/structure.model';
import {
    CHROME_POLICY_RIGHT,
    CHROME_REPORTING_RIGHT,
    ChromeDevice,
    DailyUtilization,
    DeviceUtilization,
    ResourcesService,
    SubOrgUnit,
    WeekSchedule
} from './resources.service';

/** Rolling windows offered for the utilization indicator, in days (today included); the first one is the default */
const UTILIZATION_PERIODS = [10, 20, 30];
/** SpinnerService key of the utilization indicator */
const UTILIZATION_SPINNER = 'resources-utilization';
/** SpinnerService key of the enrolled devices table */
const DEVICES_SPINNER = 'resources-devices';
/** Assigning a device to a user waits for the Google module's assign / unassign endpoints */
const DEVICE_ASSIGNMENT_AVAILABLE = false;
/** Size of the trend curves drawn in the utilization tiles, in SVG units */
const TREND_WIDTH = 120;
const TREND_HEIGHT = 40;
/** Keeps the 2px stroke and the hover dots inside the drawing */
const TREND_PADDING = 4;
/** Id of the ENT default schedule, the one of the structure's own device org unit */
const DEFAULT_SCHEDULE_ID = 'default';

/** A day of a trend curve, as drawn and as shown on hover */
export interface TrendPoint {
    x: number;
    y: number;
    date: string;
    value: number;
}

/** Trend curve of a utilization tile; a day without data breaks the line */
export interface Trend {
    path: string;
    points: TrendPoint[];
}

/** Quiet hours applied to an org unit, compared to the ENT default schedule */
type QuietHoursState = 'none' | 'default' | 'custom';
/** Number of devices displayed per page */
const PAGE_SIZE = 20;
/** Device statuses having a translation, others are displayed as is */
const KNOWN_STATUSES = ['ACTIVE', 'DISABLED', 'DEPROVISIONED', 'INACTIVE'];

/**
 * A quiet hours schedule that can be assigned to devices: the ENT default one, set on the structure's
 * device org unit, or a named one, set on a sub org unit the devices are moved into.
 */
export interface QuietHoursSchedule {
    /** DEFAULT_SCHEDULE_ID, or the sub org unit's path */
    id: string;
    /** i18n key for the default schedule, the sub org unit's name otherwise */
    name: string;
    translatable: boolean;
    /** i18n key describing the default schedule */
    description?: string;
    /** Translated summary of the usable hours, for named schedules */
    summary?: string;
    schedule: WeekSchedule | null;
    /** The default schedule can be neither edited nor deleted */
    locked: boolean;
}

const DEFAULT_SCHEDULE: QuietHoursSchedule = {
    id: DEFAULT_SCHEDULE_ID,
    name: 'management.resources.quiethours.default.name',
    translatable: true,
    description: 'management.resources.quiethours.default.description',
    schedule: DEFAULT_QUIET_HOURS_SCHEDULE,
    locked: true,
};

/** A device's quiet hours, as shown in the table */
export interface DeviceQuietHours {
    label: string;
    translatable: boolean;
}

/** Schedule of an org unit, or ERROR when it could not be read */
const ERROR = 'error';
type OrgUnitSchedule = WeekSchedule | typeof ERROR;

@Component({
    selector: 'ode-resources',
    templateUrl: './resources.component.html',
    styleUrls: ['./resources.component.scss'],
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class ResourcesComponent extends OdeComponent implements OnInit, OnDestroy {

    constructor(injector: Injector,
                private resourcesService: ResourcesService,
                private ns: NotifyService,
                private bundles: BundlesService,
                private spinner: SpinnerService) {
        super(injector);
    }

    public readonly pageSize = PAGE_SIZE;
    public readonly columns = ['serialNumber', 'model', 'status', 'attribution', 'quietHours', 'actions'];
    public readonly deviceAssignmentAvailable = DEVICE_ASSIGNMENT_AVAILABLE;
    public readonly scheduleColumns = ['name', 'devices', 'actions'];
    public readonly defaultScheduleId = DEFAULT_SCHEDULE_ID;
    /** The default schedule, then the named ones */
    public schedules: QuietHoursSchedule[] = [DEFAULT_SCHEDULE];

    public structure: StructureModel;
    public canViewReporting = false;
    public canManagePolicy = false;

    public utilization: DeviceUtilization | null = null;
    public poweredOnTrend: Trend | null = null;
    public dailyTimeTrend: Trend | null = null;
    public readonly trendWidth = TREND_WIDTH;
    public readonly trendHeight = TREND_HEIGHT;
    public utilizationLoading = false;
    public readonly utilizationPeriods: SelectOption<number>[] = UTILIZATION_PERIODS.map(days => ({
        value: days,
        label: `management.resources.utilization.last${days}`,
    }));
    public utilizationDays = UTILIZATION_PERIODS[0];
    public readonly utilizationSpinner = UTILIZATION_SPINNER;
    public readonly devicesSpinner = DEVICES_SPINNER;
    /** Pending utilization request, cancelled when the period or the structure changes */
    private utilizationRequest?: Subscription;

    public devices = new MatTableDataSource<ChromeDevice>([]);
    public devicesLoading = false;
    public devicesError = false;

    /** State applied to the structure's org unit, and the one awaiting confirmation */
    public quietHoursEnabled = false;
    public pendingQuietHoursEnabled = false;
    /** Truthy when the applied schedule is not the default one (set outside the ENT) */
    public customSchedule = false;
    public scheduleLoading = false;
    public showConfirm = false;

    /** Path of the structure's device org unit, null until known */
    private structureOrgUnitPath: string | null = null;
    /** Schedule of each org unit holding devices or a named schedule, by path */
    private orgUnitSchedules: Record<string, OrgUnitSchedule> = {};
    public orgUnitsLoading = false;
    private orgUnitsRequest?: Subscription;

    /** Device whose quiet hours are being assigned in the popup, and the chosen schedule id */
    public assignedDevice: ChromeDevice | null = null;
    public assignedScheduleId: string | null = null;
    public assigning = false;

    /** Named schedule being edited in the popup; one without id is being created */
    public editedSchedule: { id?: string, name: string, schedule: WeekSchedule | null } | null = null;
    public scheduleSaving = false;
    /** Named schedule awaiting the deletion confirmation */
    public deletedSchedule: QuietHoursSchedule | null = null;

    @ViewChild(MatPaginator) set paginator(paginator: MatPaginator) {
        this.devices.paginator = paginator;
    }

    /** First day of the utilization window, formatted as yyyy-MM-dd; no "to" is sent so the window ends now */
    private static utilizationStart(days: number): string {
        const day = new Date();
        day.setDate(day.getDate() - (days - 1));
        const month = String(day.getMonth() + 1).padStart(2, '0');
        const date = String(day.getDate()).padStart(2, '0');
        return `${day.getFullYear()}-${month}-${date}`;
    }

    /** Scales the days onto the tile's drawing; null when fewer than two days have a value */
    private static trend(days: DailyUtilization[], value: (day: DailyUtilization) => number | null): Trend | null {
        const values = days.map(value);
        const known = values.filter((v): v is number => v !== null && v !== undefined);
        if (days.length < 2 || known.length < 2) {
            return null;
        }
        const min = Math.min(...known);
        const range = Math.max(...known) - min;
        const step = (TREND_WIDTH - 2 * TREND_PADDING) / (days.length - 1);
        const height = TREND_HEIGHT - 2 * TREND_PADDING;
        const points: TrendPoint[] = [];
        let path = '';
        let drawing = false;
        days.forEach((day, i) => {
            const v = values[i];
            if (v === null || v === undefined) {
                drawing = false;
                return;
            }
            const x = TREND_PADDING + i * step;
            // A flat series sits mid-height rather than on the bottom edge
            const y = TREND_PADDING + (range > 0 ? (1 - (v - min) / range) * height : height / 2);
            path += `${drawing ? 'L' : 'M'}${x.toFixed(1)},${y.toFixed(1)}`;
            drawing = true;
            points.push({ x, y, date: day.date, value: v });
        });
        return { path, points };
    }

    private static quietHoursState(schedule: WeekSchedule | null): QuietHoursState {
        if (isEmptySchedule(schedule)) {
            return 'none';
        }
        return sameSchedule(schedule, DEFAULT_QUIET_HOURS_SCHEDULE) ? 'default' : 'custom';
    }

    async ngOnInit(): Promise<void> {
        super.ngOnInit();
        const session: Session = await SessionModel.getSession();
        this.canViewReporting = session.isADMC() || session.hasRight(CHROME_REPORTING_RIGHT);
        this.canManagePolicy = session.isADMC() || session.hasRight(CHROME_POLICY_RIGHT);

        this.subscriptions.add(routing.observe(this.route, 'data').subscribe((data: Data) => {
            if (data.structure && data.structure !== this.structure) {
                this.structure = data.structure;
                this.load(this.structure.id);
            }
        }));
    }

    private load(structureId: string): void {
        // Responses of a structure no longer selected are dropped
        const isCurrent = () => this.structure && this.structure.id === structureId;
        const whenCurrent = <T>(apply: (value?: T) => void) => (value?: T) => {
            if (isCurrent()) {
                apply(value);
                this.changeDetector.markForCheck();
            }
        };
        this.devices.data = [];
        this.quietHoursEnabled = this.customSchedule = this.showConfirm = false;
        this.assignedDevice = this.editedSchedule = this.deletedSchedule = null;
        this.scheduleLoading = false;
        this.cancelOrgUnits();
        if (this.utilizationRequest) {
            this.utilizationRequest.unsubscribe();
        }
        this.utilization = null;

        if (!this.canManagePolicy) {
            this.loadUtilization();
            this.changeDetector.markForCheck();
            return;
        }

        // Devices first: without any, neither the utilization nor the quiet hours are relevant
        this.devicesLoading = true;
        this.devicesError = false;
        this.spinner.load(DEVICES_SPINNER, 0);
        this.subscriptions.add(this.resourcesService.listDevices(structureId)
            .pipe(finalize(whenCurrent(() => {
                this.devicesLoading = false;
                this.spinner.done(DEVICES_SPINNER);
            })))
            .subscribe(
                whenCurrent<ChromeDevice[]>(devices => {
                    this.devices.data = devices;
                    if (devices.length > 0) {
                        this.loadUtilization();
                        this.loadSchedules();
                    }
                }),
                err => {
                    if (isCurrent()) {
                        this.devicesError = true;
                        this.ns.error('management.resources.devices.error', 'error', err);
                    }
                }));

        this.changeDetector.markForCheck();
    }

    private cancelOrgUnits(): void {
        if (this.orgUnitsRequest) {
            this.orgUnitsRequest.unsubscribe();
        }
        this.structureOrgUnitPath = null;
        this.orgUnitSchedules = {};
        this.schedules = [DEFAULT_SCHEDULE];
        this.orgUnitsLoading = false;
    }

    /**
     * Reads the structure's schedule and the named ones (sub org units of the structure's), then the schedule of
     * the other org units holding devices, to spot the ones changed on Google's side.
     */
    private loadSchedules(): void {
        this.cancelOrgUnits();
        const structureId = this.structure.id;
        this.scheduleLoading = this.orgUnitsLoading = true;
        this.orgUnitsRequest = this.resourcesService.getStructureSchedules(structureId).pipe(
                tap(structure => {
                    const state = ResourcesComponent.quietHoursState(structure.schedule);
                    this.quietHoursEnabled = state !== 'none';
                    this.customSchedule = state === 'custom';
                    this.structureOrgUnitPath = structure.orgUnitPath;
                    this.orgUnitSchedules[structure.orgUnitPath] = structure.schedule || NO_QUIET_HOURS;
                    structure.subOrgUnits.forEach(subOrgUnit =>
                        this.orgUnitSchedules[subOrgUnit.orgUnitPath] = subOrgUnit.schedule || NO_QUIET_HOURS);
                    this.schedules = [DEFAULT_SCHEDULE, ...structure.subOrgUnits
                        .map(subOrgUnit => this.namedSchedule(subOrgUnit))
                        .sort((a, b) => a.name.localeCompare(b.name))];
                    this.scheduleLoading = false;
                    this.changeDetector.markForCheck();
                }),
                switchMap(() => this.readOtherOrgUnitSchedules()),
                finalize(() => {
                    this.scheduleLoading = this.orgUnitsLoading = false;
                    this.changeDetector.markForCheck();
                }))
            .subscribe({
                error: err => this.ns.error('management.resources.quiethours.load.error', 'error', err),
            });
        this.subscriptions.add(this.orgUnitsRequest);
        this.changeDetector.markForCheck();
    }

    /** Schedules of the org units holding devices that are neither the structure's nor a named schedule's */
    private readOtherOrgUnitSchedules(): Observable<void> {
        const paths = Array.from(new Set(this.devices.data
            .map(device => device.orgUnitPath)
            .filter(path => !!path && path !== this.structureOrgUnitPath && !this.schedules.some(schedule => schedule.id === path))));
        if (paths.length === 0) {
            return of(undefined);
        }
        return forkJoin(paths.map(path => this.resourcesService.getOrgUnitRestrictionSchedule(path).pipe(
                map((schedule): OrgUnitSchedule => schedule || NO_QUIET_HOURS),
                // An unreadable org unit only blanks its own devices
                catchError(() => of<OrgUnitSchedule>(ERROR)))))
            .pipe(map(read => paths.forEach((path, i) => this.orgUnitSchedules[path] = read[i])));
    }

    private namedSchedule(subOrgUnit: SubOrgUnit): QuietHoursSchedule {
        const read = this.orgUnitSchedules[subOrgUnit.orgUnitPath];
        const schedule = read && read !== ERROR ? read : null;
        return {
            id: subOrgUnit.orgUnitPath,
            name: subOrgUnit.name,
            translatable: false,
            summary: schedule ? this.summarize(schedule) : null,
            schedule,
            locked: false,
        };
    }

    private loadUtilization(): void {
        if (this.utilizationRequest) {
            this.utilizationRequest.unsubscribe();
        }
        this.utilization = null;
        this.poweredOnTrend = this.dailyTimeTrend = null;
        if (!this.canViewReporting) {
            return;
        }
        this.utilizationLoading = true;
        this.spinner.load(UTILIZATION_SPINNER, 0);
        this.utilizationRequest = this.resourcesService
            .getUtilization(this.structure.id, ResourcesComponent.utilizationStart(this.utilizationDays))
            .pipe(finalize(() => {
                this.utilizationLoading = false;
                this.spinner.done(UTILIZATION_SPINNER);
                this.changeDetector.markForCheck();
            }))
            .subscribe(
                utilization => {
                    this.utilization = utilization;
                    const days = (utilization && utilization.days) || [];
                    this.poweredOnTrend = ResourcesComponent.trend(days, day => day.poweredOnDevicePercentage);
                    this.dailyTimeTrend = ResourcesComponent.trend(days, day => day.averagePoweredOnMinutes);
                },
                err => this.ns.error('management.resources.utilization.error', 'error', err));
        this.subscriptions.add(this.utilizationRequest);
        this.changeDetector.markForCheck();
    }

    public onUtilizationDaysChange(days: number): void {
        // The mono-select emits undefined when its placeholder is clicked
        if (days && days !== this.utilizationDays) {
            this.utilizationDays = days;
            this.loadUtilization();
        }
    }

    /** Truthy once the device list is known to be empty (not while loading, nor after an error) */
    public get noDevices(): boolean {
        if (this.canManagePolicy) {
            return !this.devicesLoading && !this.devicesError && this.devices.data.length === 0;
        }
        // Without the policy right, the device count comes from the utilization indicator
        return !!this.utilization && this.utilization.deviceCount === 0;
    }

    /** The utilization indicator waits for the device list (when readable) and needs at least one device */
    public get showUtilization(): boolean {
        if (!this.canViewReporting) {
            return false;
        }
        return this.canManagePolicy ? this.hasDevices : !this.noDevices;
    }

    /** Truthy once at least one device is known to be assigned to the structure */
    public get hasDevices(): boolean {
        return !this.devicesLoading && !this.devicesError && this.devices.data.length > 0;
    }

    /** Schedule a device follows: the default one in the structure's org unit, a named one in a sub org unit */
    private deviceScheduleId(device: ChromeDevice): string | null {
        if (!device.orgUnitPath || !this.structureOrgUnitPath || device.orgUnitPath === this.structureOrgUnitPath) {
            return DEFAULT_SCHEDULE_ID;
        }
        return this.schedules.some(schedule => schedule.id === device.orgUnitPath) ? device.orgUnitPath : null;
    }

    public deviceCount(schedule: QuietHoursSchedule): number {
        return this.devices.data.filter(device => this.deviceScheduleId(device) === schedule.id).length;
    }

    /** Schedules can only be assigned to devices once the quiet hours are enabled on the structure */
    public get canOpenQuietHoursAssignment(): boolean {
        return !this.scheduleLoading && !this.orgUnitsLoading && this.quietHoursEnabled;
    }

    public openQuietHoursAssignment(device: ChromeDevice): void {
        this.assignedDevice = device;
        this.assignedScheduleId = this.deviceScheduleId(device);
        this.changeDetector.markForCheck();
    }

    public closeQuietHoursAssignment(): void {
        if (!this.assigning) {
            this.assignedDevice = null;
            this.changeDetector.markForCheck();
        }
    }

    public get canAssignQuietHours(): boolean {
        return !this.assigning
            && !!this.assignedDevice
            && !!this.assignedScheduleId
            && this.assignedScheduleId !== this.deviceScheduleId(this.assignedDevice);
    }

    /** Moves the device into the chosen schedule's sub org unit, or back to the structure's one */
    public assignQuietHours(): void {
        const device = this.assignedDevice;
        const target = this.schedules.find(schedule => schedule.id === this.assignedScheduleId);
        if (!device || !target) {
            return;
        }
        const structureId = this.structure.id;
        const isCurrent = () => this.structure && this.structure.id === structureId;
        this.assigning = true;
        this.resourcesService
            .moveDevice(structureId, device.deviceId, target.id === DEFAULT_SCHEDULE_ID ? null : target.name)
            .pipe(finalize(() => {
                this.assigning = false;
                this.changeDetector.markForCheck();
            }))
            .subscribe({
                next: result => {
                    if (!isCurrent()) {
                        return;
                    }
                    device.orgUnitPath = (result && result.orgUnitPath)
                        || (target.id === DEFAULT_SCHEDULE_ID ? this.structureOrgUnitPath : target.id);
                    // A new array makes the OnPush table render the moved device again
                    this.devices.data = [...this.devices.data];
                    this.assignedDevice = null;
                    this.ns.success('management.resources.quiethours.assign.success.content',
                        'management.resources.quiethours.assign.success.title');
                },
                error: err => isCurrent() && this.ns.error('management.resources.quiethours.assign.error.content',
                    'management.resources.quiethours.assign.error.title', err),
            });
    }

    /** Names of the named schedules other than the edited one: a sub org unit's name must be unique */
    public get usedScheduleNames(): string[] {
        const editedId = this.editedSchedule && this.editedSchedule.id;
        return this.schedules.filter(schedule => !schedule.locked && schedule.id !== editedId).map(schedule => schedule.name);
    }

    /** A new schedule starts with the editor's single default row */
    public openScheduleCreation(): void {
        this.editedSchedule = { name: '', schedule: null };
        this.changeDetector.markForCheck();
    }

    public openScheduleEdition(schedule: QuietHoursSchedule): void {
        this.editedSchedule = { id: schedule.id, name: schedule.name, schedule: schedule.schedule };
        this.changeDetector.markForCheck();
    }

    public closeScheduleEditor(): void {
        if (!this.scheduleSaving) {
            this.editedSchedule = null;
            this.changeDetector.markForCheck();
        }
    }

    public saveSchedule(draft: QuietHoursDraft): void {
        const edited = this.editedSchedule;
        const structureId = this.structure.id;
        const isCurrent = () => this.structure && this.structure.id === structureId;
        const creating = !edited.id;
        const request: Observable<SubOrgUnit | void> = creating
            ? this.resourcesService.createSchedule(structureId, draft.name, draft.schedule)
            : this.resourcesService.updateSchedule(structureId, edited.name, draft.schedule);
        const action = creating ? 'create' : 'update';
        this.scheduleSaving = true;
        request
            .pipe(finalize(() => {
                this.scheduleSaving = false;
                this.changeDetector.markForCheck();
            }))
            .subscribe({
                next: (created: SubOrgUnit | void) => {
                    if (!isCurrent()) {
                        return;
                    }
                    const path = creating
                        ? (created && created.orgUnitPath) || `${this.structureOrgUnitPath}/${draft.name}`
                        : edited.id;
                    this.orgUnitSchedules[path] = draft.schedule;
                    const schedule = this.namedSchedule({ name: creating ? draft.name : edited.name, orgUnitPath: path });
                    this.schedules = creating
                        ? [DEFAULT_SCHEDULE, ...[...this.schedules.slice(1), schedule].sort((a, b) => a.name.localeCompare(b.name))]
                        : this.schedules.map(existing => existing.id === path ? schedule : existing);
                    this.editedSchedule = null;
                    this.ns.success(`management.resources.quiethours.${action}.success.content`,
                        `management.resources.quiethours.${action}.success.title`);
                },
                error: err => isCurrent() && this.ns.error(`management.resources.quiethours.${action}.error.content`,
                    `management.resources.quiethours.${action}.error.title`, err),
            });
    }

    public askScheduleDeletion(schedule: QuietHoursSchedule): void {
        this.deletedSchedule = schedule;
        this.changeDetector.markForCheck();
    }

    public deleteSchedule(): void {
        const schedule = this.deletedSchedule;
        const structureId = this.structure.id;
        const isCurrent = () => this.structure && this.structure.id === structureId;
        this.deletedSchedule = null;
        this.resourcesService.deleteSchedule(structureId, schedule.name).subscribe({
            next: () => {
                if (!isCurrent()) {
                    return;
                }
                this.schedules = this.schedules.filter(existing => existing.id !== schedule.id);
                delete this.orgUnitSchedules[schedule.id];
                this.ns.success('management.resources.quiethours.delete.success.content',
                    'management.resources.quiethours.delete.success.title');
                this.changeDetector.markForCheck();
            },
            error: err => isCurrent() && this.ns.error('management.resources.quiethours.delete.error.content',
                'management.resources.quiethours.delete.error.title', err),
        });
        this.changeDetector.markForCheck();
    }

    public get deleteConfirmText(): string {
        return this.deletedSchedule ? this.deletedSchedule.name : '';
    }

    /** The checkbox only changes once the confirmation popup is accepted */
    public onQuietHoursToggle(event: Event): void {
        event.preventDefault();
        if (this.scheduleLoading) {
            return;
        }
        this.pendingQuietHoursEnabled = !this.quietHoursEnabled;
        this.showConfirm = true;
        this.changeDetector.markForCheck();
    }

    public get confirmText(): string {
        return `management.resources.quiethours.confirm.${this.pendingQuietHoursEnabled ? 'on' : 'off'}`;
    }

    /** Applies the default schedule to the structure's org unit, or lifts it */
    public save(): void {
        this.showConfirm = false;
        const enabled = this.pendingQuietHoursEnabled;
        const structureId = this.structure.id;
        const isCurrent = () => this.structure && this.structure.id === structureId;
        this.scheduleLoading = true;
        this.resourcesService
            .setRestrictionSchedule(structureId, enabled ? DEFAULT_QUIET_HOURS_SCHEDULE : NO_QUIET_HOURS)
            .pipe(finalize(() => {
                if (isCurrent()) {
                    this.scheduleLoading = false;
                    this.changeDetector.markForCheck();
                }
            }))
            .subscribe({
                next: () => {
                    if (!isCurrent()) {
                        return;
                    }
                    this.quietHoursEnabled = enabled;
                    this.customSchedule = false;
                    if (this.structureOrgUnitPath) {
                        this.orgUnitSchedules[this.structureOrgUnitPath] = enabled ? DEFAULT_QUIET_HOURS_SCHEDULE : NO_QUIET_HOURS;
                    }
                    // Other org units may inherit the structure's schedule
                    this.orgUnitsLoading = true;
                    this.subscriptions.add(this.readOtherOrgUnitSchedules()
                        .pipe(finalize(() => {
                            this.orgUnitsLoading = false;
                            this.changeDetector.markForCheck();
                        }))
                        .subscribe());
                    this.ns.success('management.resources.quiethours.save.success.content',
                        'management.resources.quiethours.save.success.title');
                },
                error: err => {
                    if (!isCurrent()) {
                        return;
                    }
                    this.ns.error('management.resources.quiethours.save.error.content',
                        'management.resources.quiethours.save.error.title', err);
                },
            });
    }

    /**
     * Quiet hours of a device: the named schedule of its sub org unit, otherwise how its org unit's schedule
     * compares to the ENT default one (it may have been changed on Google's side).
     */
    public deviceQuietHours(device: ChromeDevice): DeviceQuietHours | null {
        if (this.orgUnitsLoading || this.scheduleLoading) {
            return null;
        }
        const scheduleId = this.deviceScheduleId(device);
        const named = scheduleId !== DEFAULT_SCHEDULE_ID && this.schedules.find(schedule => schedule.id === scheduleId);
        if (named) {
            return { label: named.name, translatable: false };
        }
        const read = device.orgUnitPath ? this.orgUnitSchedules[device.orgUnitPath] : undefined;
        if (read === ERROR) {
            return null;
        }
        const state: QuietHoursState = read
            ? ResourcesComponent.quietHoursState(read as WeekSchedule)
            : (this.customSchedule ? 'custom' : (this.quietHoursEnabled ? 'default' : 'none'));
        if (state === 'default') {
            // Same wording as the schedules list
            return { label: DEFAULT_SCHEDULE.name, translatable: true };
        }
        return { label: `management.resources.devices.quiethours.${state}`, translatable: true };
    }

    public statusLabel(status: string): string {
        return KNOWN_STATUSES.includes(status) ? `management.resources.devices.status.${status}` : status;
    }

    /** Hover text of a trend point, e.g. "17/12/2026 : 80 %"; arrow functions as they go through a template context */
    public readonly formatPercentPoint = (point: TrendPoint): string =>
        `${this.formatDay(point.date)} : ${Math.round(point.value * 10) / 10} %`

    public readonly formatDurationPoint = (point: TrendPoint): string =>
        `${this.formatDay(point.date)} : ${this.formatDuration(point.value)}`

    /** One sentence for the list, e.g. "Utilisables du lundi au vendredi de 08h00 à 17h00." */
    private summarize(schedule: WeekSchedule): string {
        const t = (key: string, params?: object) => this.bundles.translate(`management.resources.quiethours.summary.${key}`, params);
        if (isEmptySchedule(schedule)) {
            return t('none');
        }
        const groups = usableDays(schedule);
        if (groups.length === 0) {
            return t('locked');
        }
        const day = (index: number) => t(`day.${index}`);
        const hour = (value: number) => value === 24 ? t('midnight') : t('hour', { hour: String(value).padStart(2, '0') });
        const parts = groups.map(group => {
            const days = group.fromDay === 0 && group.toDay === 6 ? t('everyday')
                : group.fromDay === group.toDay ? t('day', { day: day(group.fromDay) })
                : t('days', { from: day(group.fromDay), to: day(group.toDay) });
            const hours = group.ranges.length === 1 && group.ranges[0][0] === 0 && group.ranges[0][1] === 24 ? t('allday')
                : group.ranges.map(([from, to]) => t('range', { from: hour(from), to: hour(to) })).join(t('and'));
            return `${days} ${hours}`;
        });
        return t('usable', { parts: parts.join(', ') });
    }

    /** Minutes formatted as "2 h 23 min" */
    public formatDuration(minutes: number): string {
        const total = Math.round(minutes || 0);
        const hours = Math.floor(total / 60);
        return hours > 0 ? `${hours} h ${String(total % 60).padStart(2, '0')} min` : `${total} min`;
    }

    /** yyyy-MM-dd formatted as dd/MM/yyyy, without going through a Date (no time zone shift) */
    public formatDay(day: string): string {
        return day ? day.split('-').reverse().join('/') : '';
    }
}
