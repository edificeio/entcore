import { ChangeDetectionStrategy, Component, Injector, OnDestroy, OnInit } from '@angular/core';
import { Data, NavigationEnd } from '@angular/router';
import { http } from 'entcore-toolkit';
import { OdeComponent } from 'ngx-ode-core';
import { routing } from '../../core/services/routing.service';

/** Name of the e-sidoc homepage widget, whose assignment enables e-sidoc in a structure. */
const ESIDOC_WIDGET_NAME = 'e-sidoc-widget';

@Component({
    selector: 'ode-imports-exports-root',
    templateUrl: './imports-exports-root.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class ImportsExportsRootComponent extends OdeComponent implements OnInit, OnDestroy {


    // Tabs
    tabs = [
        { label: 'import.users', view: 'import-csv', testId: 'imports-exports-tabs-import-users-button' },
        { label: 'export.accounts', view: 'export', testId: 'imports-exports-tabs-export-accounts-button' },
        { label: 'massmail.accounts', view: 'massmail', testId: 'imports-exports-tabs-massmail-accounts-button' }, // Meld MassMail into export ?
        { label: 'massmessage.accounts', view: 'massmessage', testId: 'imports-exports-tabs-massmessage-accounts-button' }, // to be enabled and disabled via flag
        { label: 'esidoc.tab', view: 'esidoc', testId: 'imports-exports-tabs-esidoc-button' } // only when e-sidoc is enabled in the structure
    ];

    showMassMessage:Boolean = false;
    showEsidoc = false;

    constructor(injector: Injector) {
        super(injector);
    }

    ngOnInit(): void {
        super.ngOnInit();
        // Watch selected structure
        this.subscriptions.add(routing.observe(this.route, 'data').subscribe((data: Data) => {
            if (data.structure) {
                this.checkEsidocEnabled(data.structure._id);
                this.changeDetector.markForCheck();
            }
        }));

        this.subscriptions.add(this.router.events.subscribe(e => {
            if (e instanceof NavigationEnd) {
                this.changeDetector.markForCheck();
            }
        }));

        this.subscriptions.add(routing.observe(this.route, 'data').subscribe((data: Data) => {
            if (data && data.config) {
                this.showMassMessage = data.config['mass-messaging-enabled'];
            }
        }));
    }

    /** e-sidoc is enabled in a structure when its widget is assigned to at least one of the structure's groups. */
    private checkEsidocEnabled(structureId: string): void {
        this.showEsidoc = false;
        http.get<{ widgets: { id: string, name: string }[] }>('/appregistry/widgets')
            .then(res => {
                const widget = (res.data.widgets || []).find(w => w.name === ESIDOC_WIDGET_NAME);
                return widget
                    ? http.get<{ groups: { id: string }[] }>(`/appregistry/widget/${widget.id}?structureId=${structureId}`)
                    : null;
            })
            .then(res => {
                // Without any assignment the route answers a single group whose id is null
                this.showEsidoc = !!res && (res.data.groups || []).some(g => !!g.id);
                this.changeDetector.markForCheck();
            })
            .catch(() => {
                this.showEsidoc = false;
                this.changeDetector.markForCheck();
            });
    }

    onError(error: Error) {
        console.error(error);
    }
}
