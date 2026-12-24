import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { Observable, of, throwError } from 'rxjs';
import { catchError, map } from 'rxjs/operators';

/** Workflow right of the Google module granting the Chromebook policy endpoints */
export const CHROME_POLICY_RIGHT = 'io.edifice.google.drive.controller.PolicyController|view';
/** Workflow right of the Google module granting the Chromebook reporting endpoints */
export const CHROME_REPORTING_RIGHT = 'io.edifice.google.drive.controller.ReportingController|view';

export interface ChromeDevice {
  deviceId: string;
  serialNumber: string;
  status: string;
  model: string;
  annotatedUser: string;
  annotatedAssetId: string;
  orgUnitPath: string;
}

export interface DailyUtilization {
  /** yyyy-MM-dd */
  date: string;
  poweredOnDeviceCount: number;
  poweredOnDevicePercentage: number | null;
  averageCpuUtilizationPct: number | null;
  averagePoweredOnMinutes: number | null;
}

export interface DeviceUtilization {
  deviceCount: number;
  poweredOnDeviceCount: number;
  poweredOnDevicePercentage: number;
  averageCpuUtilizationPct: number;
  averagePoweredOnMinutesPerDay: number;
  observedPeriod: { from: string; to: string; days: number };
  /** One entry per day of the requested window */
  days?: DailyUtilization[];
}

/** Quiet hours of a week (index 0 = Monday), each day listing its restricted hours in [0, 23] */
export type WeekSchedule = number[][];

/** A sub org unit of the structure's device org unit, holding its own quiet hours schedule */
export interface SubOrgUnit {
  name: string;
  orgUnitPath: string;
}

/** Schedules of the structure's device org unit and of its direct sub org units, null when none is set */
export interface StructureSchedules {
  orgUnitPath: string;
  schedule: WeekSchedule | null;
  subOrgUnits: Array<SubOrgUnit & { schedule: WeekSchedule | null }>;
}

/** Resolved schedules as the restriction-schedule GET returns them (format=ent) */
type ScheduleData = Array<{ schedule: WeekSchedule }>;

function firstSchedule(data: ScheduleData | undefined): WeekSchedule | null {
  return (data && data[0] && data[0].schedule) || null;
}

const RESTRICTION_SCHEDULE_URL = '/googledrive/policy/devices/restriction-schedule';

@Injectable({
  providedIn: 'root',
})
export class ResourcesService {
  constructor(private httpClient: HttpClient) {}

  /** Chromebooks enrolled in the device org unit of the structure; none when the structure has no device org unit (404) */
  public listDevices(structureId: string): Observable<ChromeDevice[]> {
    return this.httpClient
      .get<{ data: ChromeDevice[] }>('/googledrive/policy/devices', { params: { structureId } })
      .pipe(
        map(res => (res && res.data) || []),
        catchError((err: HttpErrorResponse) => err.status === 404 ? of([]) : throwError(err)));
  }

  /**
   * Utilization of the structure's Chromebooks from the given day until now.
   * @param from first day, formatted as yyyy-MM-dd
   */
  public getUtilization(structureId: string, from: string): Observable<DeviceUtilization | null> {
    return this.httpClient
      .get<{ data: DeviceUtilization }>('/googledrive/reporting/devices/utilization', { params: { structureId, from } })
      .pipe(map(res => (res && res.data) || null));
  }

  /** Schedule of the structure's device org unit, with its path and its sub org units (one per named schedule) */
  public getStructureSchedules(structureId: string): Observable<StructureSchedules> {
    return this.httpClient
      .get<{ data: ScheduleData, orgUnitPath: string, subOrgUnits: Array<SubOrgUnit & { data: ScheduleData }> }>(
        RESTRICTION_SCHEDULE_URL, { params: { structureId, format: 'ent', includeSubOrgUnits: 'true' } })
      .pipe(map(res => ({
        orgUnitPath: res.orgUnitPath,
        schedule: firstSchedule(res.data),
        subOrgUnits: (res.subOrgUnits || []).map(subOrgUnit => ({
          name: subOrgUnit.name,
          orgUnitPath: subOrgUnit.orgUnitPath,
          schedule: firstSchedule(subOrgUnit.data),
        })),
      })));
  }

  /** Restriction schedule resolved (inherited included) for an org unit, given by its path as devices report it */
  public getOrgUnitRestrictionSchedule(orgUnitPath: string): Observable<WeekSchedule | null> {
    return this.httpClient
      .get<{ data: ScheduleData }>(RESTRICTION_SCHEDULE_URL, { params: { orgUnitId: orgUnitPath, format: 'ent' } })
      .pipe(map(res => firstSchedule(res && res.data)));
  }

  /** Sets the restriction schedule of the structure's device org unit; seven empty days lift it */
  public setRestrictionSchedule(structureId: string, schedule: WeekSchedule): Observable<void> {
    return this.httpClient.post<void>(RESTRICTION_SCHEDULE_URL,
      { schedule }, { params: { structureId, format: 'ent' } });
  }

  /** Creates a named schedule: a sub org unit of the structure's one, holding that schedule */
  public createSchedule(structureId: string, name: string, schedule: WeekSchedule): Observable<SubOrgUnit> {
    return this.httpClient.post<SubOrgUnit>(RESTRICTION_SCHEDULE_URL,
      { name, schedule }, { params: { structureId, format: 'ent' } });
  }

  public updateSchedule(structureId: string, name: string, schedule: WeekSchedule): Observable<void> {
    return this.httpClient.put<void>(RESTRICTION_SCHEDULE_URL,
      { schedule }, { params: { structureId, name, format: 'ent' } });
  }

  public deleteSchedule(structureId: string, name: string): Observable<void> {
    return this.httpClient.delete<void>(RESTRICTION_SCHEDULE_URL, { params: { structureId, name } });
  }

  /** Moves a device into a named schedule's sub org unit, or back to the structure's own one without a name */
  public moveDevice(structureId: string, deviceId: string, name: string | null): Observable<{ orgUnitPath: string }> {
    const params: { [param: string]: string } = { structureId, deviceId };
    if (name) {
      params.name = name;
    }
    return this.httpClient.put<{ orgUnitPath: string }>('/googledrive/policy/devices/move', {}, { params });
  }
}
