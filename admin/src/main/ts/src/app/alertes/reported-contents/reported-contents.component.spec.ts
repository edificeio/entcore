import { Component, NgZone, Pipe, PipeTransform } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { COMPONENT_LIFECYCLE_DEBUG_MODE } from 'ngx-ode-core';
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
        TestBed.configureTestingModule({
            declarations: [OutletComponent, ReportedContentsComponent, TranslateStubPipe],
            imports: [
                // Same nesting as the console: the structureId param is held by an ancestor route,
                // and is not inherited by the route of the tested component.
                RouterTestingModule.withRoutes([{
                    path: 'admin/:structureId',
                    children: [{
                        path: '', component: OutletComponent,
                        children: [{
                            path: 'alertes',
                            children: [{
                                path: '', component: OutletComponent,
                                children: [{ path: 'contenus', component: ReportedContentsComponent }]
                            }]
                        }]
                    }]
                }])
            ],
            providers: [{ provide: COMPONENT_LIFECYCLE_DEBUG_MODE, useValue: false }]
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
});
