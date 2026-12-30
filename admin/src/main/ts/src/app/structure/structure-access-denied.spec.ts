import { Location } from '@angular/common';
import { Component, NgZone } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { RouterTestingModule } from '@angular/router/testing';
import { COMPONENT_LIFECYCLE_DEBUG_MODE } from 'ngx-ode-core';
import { SpinnerService } from 'ngx-ode-ui';
import { AccessDeniedComponent, ACCESS_DENIED_PATH } from '../access-denied/access-denied.component';
import { AppRootComponent } from '../app-root.component';
import { ProfilesService } from '../core/services/profiles.service';
import { ScreebService } from '../core/services/screeb.service';
import { ZendeskGuideService } from '../core/services/zendesk-guide.service';
import { globalStore } from '../core/store/global.store';
import { Session } from '../core/store/mappings/session';
import { SessionModel } from '../core/store/models/session.model';
import { StructureModel } from '../core/store/models/structure.model';
import { StructureResolver } from './structure.resolver';

@Component({ template: '<router-outlet></router-outlet>' })
class TestAppComponent {}

@Component({ template: 'structure page' })
class TestStructureComponent {}

describe('Direct link to a structure of the console', () => {
    let fixture: ComponentFixture<TestAppComponent>;
    let router: Router;
    let location: Location;
    let previousStructures: StructureModel[];

    const synced = () => Promise.resolve();
    const structure = (id: string) => ({
        id,
        syncClasses: synced,
        syncGroups: synced,
        syncSources: synced,
        syncAafFunctions: synced,
        syncPositions: synced,
        syncAuthMode: synced
    } as unknown as StructureModel);

    const open = async (url: string) => {
        await TestBed.inject(NgZone).run(() => router.navigateByUrl(url));
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
    };

    beforeEach(() => {
        previousStructures = globalStore.structures.data;
        spyOn(ProfilesService, 'getProfiles').and.resolveTo([]);
        spyOn(SessionModel, 'getSession').and.resolveTo(new Session());

        TestBed.configureTestingModule({
            imports: [
                RouterTestingModule.withRoutes([{
                    path: 'admin',
                    component: AppRootComponent,
                    children: [
                        { path: ACCESS_DENIED_PATH, component: AccessDeniedComponent },
                        {
                            path: ':structureId',
                            children: [{
                                path: '',
                                resolve: { structure: StructureResolver },
                                children: [{ path: '**', component: TestStructureComponent }]
                            }]
                        }
                    ]
                }])
            ],
            declarations: [TestAppComponent, TestStructureComponent, AppRootComponent, AccessDeniedComponent],
            providers: [
                StructureResolver,
                { provide: COMPONENT_LIFECYCLE_DEBUG_MODE, useValue: 0 },
                { provide: SpinnerService, useValue: { perform: () => Promise.resolve(structure('mine')) } },
                { provide: ScreebService, useValue: { initFromPlatformConf: () => Promise.resolve() } },
                { provide: ZendeskGuideService, useValue: { init: () => null } }
            ]
        });
        TestBed.overrideComponent(AppRootComponent, { set: { template: '<router-outlet></router-outlet>' } });
        TestBed.overrideComponent(AccessDeniedComponent, { set: { template: 'access denied' } });

        fixture = TestBed.createComponent(TestAppComponent);
        router = TestBed.inject(Router);
        location = TestBed.inject(Location);
    });

    afterEach(() => {
        globalStore.structures.data = previousStructures;
    });

    it('should show the access denied page to an administrator of a single other structure', async () => {
        globalStore.structures.data = [structure('mine')];
        await open('/admin/other/alertes/contenus?case=1');
        expect(router.url).toBe(`/admin/${ACCESS_DENIED_PATH}`);
        expect(fixture.nativeElement.textContent).toContain('access denied');
    });

    it('should show the access denied page to an administrator of several other structures', async () => {
        globalStore.structures.data = [structure('mine'), structure('mine-too')];
        await open('/admin/other/users');
        expect(fixture.nativeElement.textContent).toContain('access denied');
    });

    it('should not write the access denied path in the address bar', async () => {
        globalStore.structures.data = [structure('mine')];
        await open('/admin/other/users');
        expect(location.path()).not.toContain(ACCESS_DENIED_PATH);
    });

    it('should open a structure the user administrates', async () => {
        globalStore.structures.data = [structure('mine'), structure('mine-too')];
        // AppRootComponent rebuilds the url from window.location, which is the karma page here
        spyOn<any>(AppRootComponent.prototype, 'getNewPath').and.returnValue('/admin/mine/users');
        await open('/admin/mine/users');
        expect(router.url).toBe('/admin/mine/users');
        expect(fixture.nativeElement.textContent).toContain('structure page');
    });
});
