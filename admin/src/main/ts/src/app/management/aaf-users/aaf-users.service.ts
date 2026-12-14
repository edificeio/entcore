import { HttpClient } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';

export interface AafUser {
  id: string;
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
   * @param lastName optional beginning of the last name
   * @param firstName optional beginning of the first name
   */
  public list(structureId: string, date: string, offset: number, limit: number,
              lastName?: string, firstName?: string): Observable<AafUsersPage> {
    const params: { [param: string]: string } = { date, offset: String(offset), limit: String(limit) };
    if (lastName) {
      params.lastName = lastName;
    }
    if (firstName) {
      params.firstName = firstName;
    }
    return this.httpClient.get<AafUsersPage>(`/directory/structure/${structureId}/date/users`, { params });
  }
}
