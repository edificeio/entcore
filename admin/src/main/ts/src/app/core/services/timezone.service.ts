import { HttpClient } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable } from "rxjs";

export type QuietHoursPreferences = {
  timezone: string;
  quietHours: {
    enabled: boolean;
    schedule: Array<number[]>;
  };
};

const NIGHT_HOURS = [0, 1, 2, 3, 4, 5, 6, 20, 21, 22, 23];
const WHOLE_DAY = Array.from({ length: 24 }, (_, hour) => hour);

/** Default quiet hours (index 0 = Monday): 20h to 7h on weekdays, the whole weekend. */
export const DEFAULT_QUIET_HOURS_SCHEDULE: number[][] = [
  NIGHT_HOURS,
  NIGHT_HOURS,
  NIGHT_HOURS,
  NIGHT_HOURS,
  NIGHT_HOURS,
  WHOLE_DAY,
  WHOLE_DAY,
];

/** Hours of a day outside the usable range [from, to) */
const hoursOutside = (from: number, to: number): number[] => WHOLE_DAY.filter(hour => hour < from || hour >= to);

/** Ready-made quiet hours offered when creating a Chromebook schedule, same format as the default one */
export const QUIET_HOURS_TEMPLATES: { [id: string]: number[][] } = {
  /** Usable on weekdays from 8h to 17h only */
  strong: [...Array(5).fill(hoursOutside(8, 17)), WHOLE_DAY, WHOLE_DAY],
  /** Usable every day from 7h to 20h */
  moderate: Array(7).fill(hoursOutside(7, 20)),
  /** Locked every night from 22h to 6h */
  weak: Array(7).fill(hoursOutside(6, 22)),
};

@Injectable()
export class TimezoneService {
  constructor(private httpClient: HttpClient) {}

  private availableTimezones: string[] | null = null;

  getAvailableTimezones(): string[] {
    if (this.availableTimezones !== null) return this.availableTimezones;

    const availablePrefixes = ["Eur", "Pac", "Afr", "Ame", "Asi", "Aus", "Ind"];
    this.availableTimezones = (Intl as any)
      .supportedValuesOf("timeZone")
      .filter((tz: string) =>
        availablePrefixes.some((prefix) => tz.startsWith(prefix)),
      ) as string[];

    return this.availableTimezones;
  }

  getStructureQuietHours(
    structureId: string,
  ): Observable<QuietHoursPreferences> {
    return this.httpClient.get<QuietHoursPreferences>(
      `/admin/api/structures/${structureId}/quiethours-preferences`,
    );
  }

  setStructureQuietHours(
    structureId: string,
    timezone: string,
    enabled: boolean,
  ): Observable<void> {
    const payload: QuietHoursPreferences = {
      timezone,
      quietHours: {
        enabled,
        schedule: DEFAULT_QUIET_HOURS_SCHEDULE,
      },
    };

    return this.httpClient.post<void>(
      `/admin/api/structures/${structureId}/quiethours-preferences`,
      payload,
    );
  }
}
