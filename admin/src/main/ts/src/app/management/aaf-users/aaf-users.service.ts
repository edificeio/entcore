import { HttpClient } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';

export interface AafUser {
  id: string;
  displayName: string;
  firstName: string;
  lastName: string;
  type: string;
  structures: Array<{ id: string; name: string }>;
}

export interface AafUsersPage {
  total: number;
  offset: number;
  limit: number;
  users: AafUser[];
}

@Injectable({
  providedIn: 'root',
})
export class AafUsersService {
  constructor(private httpClient: HttpClient) {}

  /**
   * List, page by page, the users created by an AAF import on the given day,
   * in the structure and all its sub-structures.
   *
   * @param date creation day, formatted as yyyy-MM-dd
   */
  public list(structureId: string, date: string, offset: number, limit: number): Observable<AafUsersPage> {
    return this.httpClient.get<AafUsersPage>(`/directory/structure/${structureId}/date/users`, {
      params: { date, offset: String(offset), limit: String(limit) },
    });
  }
}
