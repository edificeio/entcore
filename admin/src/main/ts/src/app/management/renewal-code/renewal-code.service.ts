import { HttpClient } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { MassMailService } from '../../imports-exports/mailing/mass-mail.service';

export interface RenewalCodeLevel {
  name: string;
  classes: Array<{ id: string; name: string }>;
}

@Injectable({
  providedIn: 'root',
})
export class RenewalCodeService {
  constructor(private httpClient: HttpClient) {}

  /**
   * Get the value of the configuration key "displayRenewalCode" for the current host
   */
  public getRenewalCodeConfKey(): Observable<{ displayRenewalCode: boolean }> {
    return this.httpClient.get<{ displayRenewalCode: boolean }>(`/admin/api/config/mass/student/renewalcode`);
  }

  /**
   * Get the levels of the structure, with their classes
   */
  public getLevels(structureId: string): Observable<RenewalCodeLevel[]> {
    return this.httpClient.get<RenewalCodeLevel[]>(`/directory/structure/${structureId}/levels`);
  }

  /**
   * Generate renewal codes for the students of the given levels, optionally restricted to one class
   */
  public generate(structureId: string, levels: string[], classId?: string): Observable<{ count: number }> {
    const body: { levels: string[]; classId?: string } = { levels };
    if (classId) {
      body.classId = classId;
    }
    return this.httpClient.post<{ count: number }>(`/auth/mass/student/generate/renewalcode/${structureId}`, body);
  }

  /**
   * Build the PDF of the codes sorted by class: renewal code if activated, activation code otherwise
   */
  public getPdf(structureId: string, levels: string[], classId?: string, includeInactive = true): Promise<Blob> {
    return MassMailService.massMailProcess(structureId, 'simplePdf', {
      p: ['Student'],
      l: levels,
      c: classId ? [classId] : [],
      a: includeInactive ? 'both' : 'true',
      s: ['classname'],
      returnResetCode: true,
    });
  }
}
