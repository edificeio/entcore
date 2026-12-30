import { Component, NgZone, Pipe, PipeTransform } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { COMPONENT_LIFECYCLE_DEBUG_MODE } from 'ngx-ode-core';
import { BundlesService } from 'ngx-ode-sijil';
import { Session } from '../../core/store/mappings/session';
import { SessionModel } from '../../core/store/models/session.model';
import { routes } from '../alertes-routing.module';
import { ReportedContentsComponent } from './reported-contents.component';

@Component({ template: '<router-outlet></router-outlet>' })
class OutletComponent {}

@Pipe({ name: 'translate' })
class TranslateStubPipe implements PipeTransform {
    transform(key: string): string {
        return key;
    }
}

describe('ReportedContentsComponent', () => {
    let fixture: ComponentFixture<OutletComponent>;

    const navigate = async (url: string) => {
        await TestBed.inject(NgZone).run(() => TestBed.inject(Router).navigateByUrl(url));
        fixture.detectChanges();
    };
    const iframe = (): HTMLIFrameElement => fixture.nativeElement.querySelector('iframe');
    const iframeSrc = () => iframe().getAttribute('src');

    beforeEach(() => {
        const session = new Session();
        spyOn(session, 'isADMC').and.returnValue(true);
        spyOn(SessionModel, 'getSession').and.resolveTo(session);
        TestBed.configureTestingModule({
            declarations: [OutletComponent, ReportedContentsComponent, TranslateStubPipe],
            imports: [
                // Same nesting as the console: the structureId param is held by an ancestor route,
                // and is not inherited by the route of the tested component. The tabs are the real routes.
                RouterTestingModule.withRoutes([{
                    path: 'admin/:structureId',
                    children: [{
                        path: '', component: OutletComponent,
                        children: [{
                            path: 'alertes',
                            children: [{
                                path: '', component: OutletComponent,
                                children: routes[0].children
                            }]
                        }]
                    }]
                }])
            ],
            providers: [
                { provide: COMPONENT_LIFECYCLE_DEBUG_MODE, useValue: false },
                { provide: BundlesService, useValue: { translate: (key: string) => key } }
            ]
        });
        fixture = TestBed.createComponent(OutletComponent);
        fixture.detectChanges();
    });

    it('should embed the reports of the selected structure', async () => {
        await navigate('/admin/structure-a/alertes/contenus');
        expect(iframeSrc()).toBe('/admin/reports/structure-a');
    });

    it('should embed the reports of the new structure when the selected structure changes', async () => {
        await navigate('/admin/structure-a/alertes/contenus');
        await navigate('/admin/structure-b/alertes/contenus');
        expect(iframeSrc()).toBe('/admin/reports/structure-b');
        await navigate('/admin/structure-a/alertes/contenus');
        expect(iframeSrc()).toBe('/admin/reports/structure-a');
    });

    it('should forward the linked case, and drop it when the selected structure changes', async () => {
        await navigate('/admin/structure-a/alertes/contenus?case=case-1');
        expect(iframeSrc()).toBe('/admin/reports/structure-a?case=case-1');
        await navigate('/admin/structure-b/alertes/contenus');
        expect(iframeSrc()).toBe('/admin/reports/structure-b');
    });

    it('should use a new iframe for each url, so that the browser history gets no extra entry', async () => {
        await navigate('/admin/structure-a/alertes/contenus');
        const previousIframe = iframe();
        await navigate('/admin/structure-b/alertes/contenus');
        expect(iframe()).not.toBe(previousIframe);
        expect(fixture.nativeElement.querySelectorAll('iframe').length).toBe(1);
    });

    describe('when leaving', () => {
        /** Same as the guard of the React app, see useLeaveGuard.ts */
        const holdUnsavedDecision = () => iframe().contentWindow.addEventListener('beforeunload', event => {
            event.preventDefault();
            event.returnValue = '';
        });

        const openAndWaitForLoad = async (url: string) => {
            await navigate(url);
            await new Promise(resolve => iframe().addEventListener('load', resolve, { once: true }));
        };

        beforeEach(async () => {
            document.body.appendChild(fixture.nativeElement);
            await openAndWaitForLoad('/admin/structure-a/alertes/contenus');
        });

        it('should not ask for a confirmation without any unsaved decision', async () => {
            const confirm = spyOn(window, 'confirm');
            await navigate('/admin/structure-b/alertes/contenus');
            expect(confirm).not.toHaveBeenCalled();
            expect(iframeSrc()).toBe('/admin/reports/structure-b');
        });

        it('should keep the unsaved decision when the user refuses to leave', async () => {
            const confirm = spyOn(window, 'confirm').and.returnValue(false);
            holdUnsavedDecision();
            const currentIframe = iframe();
            await navigate('/admin/structure-b/alertes/contenus');
            expect(confirm).toHaveBeenCalledTimes(1);
            expect(iframe()).toBe(currentIframe);
            await navigate('/admin/structure-a/alertes/signalements');
            expect(confirm).toHaveBeenCalledTimes(2);
            expect(iframe()).toBe(currentIframe);
        });

        it('should change the structure when the user accepts to leave', async () => {
            const confirm = spyOn(window, 'confirm').and.returnValue(true);
            holdUnsavedDecision();
            await navigate('/admin/structure-b/alertes/contenus');
            expect(confirm).toHaveBeenCalledTimes(1);
            expect(iframeSrc()).toBe('/admin/reports/structure-b');
        });

        it('should ask for a confirmation when only the linked case changes', async () => {
            await openAndWaitForLoad('/admin/structure-a/alertes/contenus?case=case-1');
            const confirm = spyOn(window, 'confirm').and.returnValue(false);
            holdUnsavedDecision();
            const currentIframe = iframe();
            await navigate('/admin/structure-a/alertes/contenus');
            expect(confirm).toHaveBeenCalledTimes(1);
            expect(iframe()).toBe(currentIframe);
        });

        it('should not ask for a confirmation when /alertes redirects to the current page', async () => {
            const confirm = spyOn(window, 'confirm').and.returnValue(true);
            holdUnsavedDecision();
            const currentIframe = iframe();
            await navigate('/admin/structure-a/alertes');
            expect(TestBed.inject(Router).url).toBe('/admin/structure-a/alertes/contenus');
            expect(confirm).not.toHaveBeenCalled();
            expect(iframe()).toBe(currentIframe);
        });

        it('should ask for a single confirmation when /alertes redirects to another page', async () => {
            await openAndWaitForLoad('/admin/structure-a/alertes/contenus?case=case-1');
            const confirm = spyOn(window, 'confirm').and.returnValue(true);
            holdUnsavedDecision();
            await navigate('/admin/structure-a/alertes');
            expect(confirm).toHaveBeenCalledTimes(1);
            expect(iframeSrc()).toBe('/admin/reports/structure-a');
        });
    });
});
