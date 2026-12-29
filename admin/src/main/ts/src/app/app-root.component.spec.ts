import { Component, EventEmitter, Input, Output } from '@angular/core';
import { ComponentFixture, fakeAsync, flush, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Router } from '@angular/router';
import { COMPONENT_LIFECYCLE_DEBUG_MODE } from 'ngx-ode-core';
import { AppRootComponent } from './app-root.component';
import { ScreebService } from './core/services/screeb.service';
import { ZendeskGuideService } from './core/services/zendesk-guide.service';
import { globalStore } from './core/store/global.store';
import { StructureModel } from './core/store/models/structure.model';

/** As the real navbar, shows the selected structure by itself, before the navigation. */
@Component({ selector: 'ode-navbar', template: '<button (click)="select()"></button>{{ currentStructure?.id }}' })
class NavbarStubComponent {
    @Input() currentStructure: StructureModel;
    @Output() selectStructure = new EventEmitter<StructureModel>();
    select() {
        this.currentStructure = globalStore.structures.data[1];
        this.selectStructure.emit(this.currentStructure);
    }
}

describe('AppRootComponent', () => {
    const structureA = { id: 'structure-a' } as StructureModel;
    const structureB = { id: 'structure-b' } as StructureModel;
    const router = { url: '', navigateByUrl: jasmine.createSpy('navigateByUrl') };
    let fixture: ComponentFixture<AppRootComponent>;

    /** Selects the structure B ; the changes are only detected afterwards, once the navigation is settled. */
    const selectStructureB = () => {
        fixture.debugElement.query(By.css('button')).triggerEventHandler('click', null);
        flush();
        fixture.detectChanges();
    };
    const shownStructure = () => fixture.nativeElement.textContent;

    beforeEach(() => {
        globalStore.structures.data = [structureA, structureB];
        router.url = '/admin/structure-a/alertes/contenus';
        TestBed.configureTestingModule({
            declarations: [AppRootComponent, NavbarStubComponent],
            providers: [
                { provide: COMPONENT_LIFECYCLE_DEBUG_MODE, useValue: false },
                { provide: ActivatedRoute, useValue: {} },
                { provide: Router, useValue: router },
                { provide: ScreebService, useValue: {} },
                { provide: ZendeskGuideService, useValue: {} }
            ]
        });
        TestBed.overrideTemplate(AppRootComponent,
            '<ode-navbar [currentStructure]="currentStructure" (selectStructure)="onSelectStructure($event)"></ode-navbar>');
        // Only the structure selection is tested here, not the initialization of the console
        spyOn(AppRootComponent.prototype, 'ngOnInit').and.resolveTo();
        fixture = TestBed.createComponent(AppRootComponent);
        fixture.componentInstance.currentStructure = structureA;
        fixture.detectChanges();
    });

    it('should show the selected structure', fakeAsync(() => {
        router.navigateByUrl.and.resolveTo(true);
        selectStructureB();
        expect(shownStructure()).toBe('structure-b');
    }));

    it('should show the structure of the page again when the navigation is refused', fakeAsync(() => {
        router.navigateByUrl.and.resolveTo(false);
        selectStructureB();
        expect(shownStructure()).toBe('structure-a');
    }));
});
