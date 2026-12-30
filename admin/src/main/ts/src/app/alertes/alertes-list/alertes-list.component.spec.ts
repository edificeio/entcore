import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { Component, Injectable, NgZone, NO_ERRORS_SCHEMA } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { By } from '@angular/platform-browser';
import { ActivatedRouteSnapshot, Resolve, Router } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { COMPONENT_LIFECYCLE_DEBUG_MODE } from 'ngx-ode-core';
import { NotifyService } from '../../core/services/notify.service';
import { AlertesListComponent } from './alertes-list.component';

@Component({ template: '<router-outlet></router-outlet>' })
class OutletComponent {}

@Injectable()
class StructureStubResolver implements Resolve<{ id: string }> {
    resolve(route: ActivatedRouteSnapshot) {
        return { id: route.params.structureId };
    }
}

const reportedUrl = (structureId: string) => `/timeline/reported?structure=${structureId}&page=0&pending=true`;

describe('AlertesListComponent', () => {
    let fixture: ComponentFixture<OutletComponent>;
    let http: HttpTestingController;
    let notify: jasmine.SpyObj<NotifyService>;

    const navigate = async (structureId: string) => {
        await TestBed.inject(NgZone).run(() =>
            TestBed.inject(Router).navigateByUrl(`/admin/${structureId}/alertes/signalements`));
        fixture.detectChanges();
    };
    const respond = (structureId: string, alertes: { _id: string }[]) => {
        http.expectOne(reportedUrl(structureId)).flush(alertes);
        fixture.detectChanges();
    };
    const alertesCount = () => fixture.nativeElement.querySelectorAll('ode-alerte').length;
    const emptyText = () => fixture.nativeElement.querySelector('.no-alert-text');

    beforeEach(() => {
        notify = jasmine.createSpyObj('NotifyService', ['error']);
        TestBed.configureTestingModule({
            declarations: [OutletComponent, AlertesListComponent],
            imports: [
                HttpClientTestingModule,
                // Same nesting as the console: the structure is resolved by an ancestor route.
                RouterTestingModule.withRoutes([{
                    path: 'admin/:structureId',
                    children: [{
                        path: '', component: OutletComponent, resolve: { structure: StructureStubResolver },
                        children: [{
                            path: 'alertes',
                            children: [{
                                path: '', component: OutletComponent,
                                children: [{ path: 'signalements', component: AlertesListComponent }]
                            }]
                        }]
                    }]
                }])
            ],
            providers: [
                StructureStubResolver,
                { provide: COMPONENT_LIFECYCLE_DEBUG_MODE, useValue: false },
                { provide: MatDialog, useValue: {} },
                { provide: NotifyService, useValue: notify }
            ],
            schemas: [NO_ERRORS_SCHEMA]
        });
        http = TestBed.inject(HttpTestingController);
        fixture = TestBed.createComponent(OutletComponent);
        fixture.detectChanges();
    });

    it('should list the pending alerts of the selected structure', async () => {
        await navigate('structure-a');
        respond('structure-a', [{ _id: '1' }, { _id: '2' }]);
        expect(alertesCount()).toBe(2);
    });

    it('should list the alerts of the new structure when the selected structure changes', async () => {
        await navigate('structure-a');
        respond('structure-a', [{ _id: '1' }, { _id: '2' }]);
        await navigate('structure-b');
        // The alerts of the previous structure must not be handled on behalf of the new one
        expect(alertesCount()).toBe(0);
        respond('structure-b', [{ _id: '3' }]);
        expect(alertesCount()).toBe(1);
    });

    it('should list the alerts of the new structure when the previous one had none', async () => {
        await navigate('structure-a');
        respond('structure-a', []);
        expect(emptyText()).not.toBeNull();
        await navigate('structure-b');
        respond('structure-b', [{ _id: '3' }]);
        expect(emptyText()).toBeNull();
        expect(alertesCount()).toBe(1);
    });

    it('should refresh the list after an update', async () => {
        await navigate('structure-a');
        respond('structure-a', []);
        const list: AlertesListComponent = fixture.debugElement.query(By.directive(AlertesListComponent)).componentInstance;
        list.$updateSubject.next();
        respond('structure-a', [{ _id: '1' }]);
        expect(emptyText()).toBeNull();
        expect(alertesCount()).toBe(1);
    });

    it('should drop the pending request of the previous structure', async () => {
        await navigate('structure-a');
        await navigate('structure-b');
        expect(http.expectOne(reportedUrl('structure-a')).cancelled).toBe(true);
        respond('structure-b', [{ _id: '3' }]);
        expect(alertesCount()).toBe(1);
    });

    it('should still follow the selected structure after a failed request', async () => {
        await navigate('structure-a');
        http.expectOne(reportedUrl('structure-a')).flush(null, { status: 500, statusText: 'Server Error' });
        expect(notify.error).toHaveBeenCalledTimes(1);
        await navigate('structure-b');
        respond('structure-b', [{ _id: '3' }]);
        expect(alertesCount()).toBe(1);
    });
});
