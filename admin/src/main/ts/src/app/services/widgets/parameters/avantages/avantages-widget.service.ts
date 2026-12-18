import { HttpClient } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';

/** A benefit of the homepage "Mes avantages" widget. */
export interface AvantageItem {
  id?: string;
  title: string;
  description: string;
  url: string;
  /** Public workspace document: `/workspace/document/<id>` */
  image: string;
}

/** Configuration of the homepage "Mes avantages" widget. */
export interface AvantagesConfig {
  seeMoreUrl: string;
  items: AvantageItem[];
}

/** A tenant of the platform (SaaS). */
export interface Tenant {
  id: string;
  name: string;
  shortName?: string;
  entUrl?: string;
}

@Injectable({
  providedIn: 'root',
})
export class AvantagesWidgetService {
  constructor(private httpClient: HttpClient) {}

  getTenants(): Observable<Tenant[]> {
    return this.httpClient.get<Tenant[]>('/appregistry/avantages/widget/tenants');
  }

  /** @param tenantId the tenant, empty for the platform configuration */
  getAvantagesConfig(tenantId: string): Observable<Partial<AvantagesConfig>> {
    return this.httpClient.get<Partial<AvantagesConfig>>(
      '/appregistry/avantages/widget/config',
      { params: tenantId ? { tenantId } : {} },
    );
  }

  /** @param tenantId the tenant, empty for the platform configuration */
  saveAvantagesConfig(tenantId: string, config: AvantagesConfig): Observable<AvantagesConfig> {
    return this.httpClient.put<AvantagesConfig>(
      '/appregistry/avantages/widget/config',
      config,
      { params: tenantId ? { tenantId } : {} },
    );
  }

  /** Uploads a public image, like the connector icons. */
  uploadImage(image: File | Blob): Observable<{ _id: string }> {
    const formData = new FormData();
    formData.append('file', image);
    return this.httpClient.post<{ _id: string }>(
      '/workspace/document?public=true&application=admin&quality=0.7',
      formData,
    );
  }
}
