import { Component, Injector } from '@angular/core';
import { Data } from '@angular/router';
import { OdeComponent } from 'ngx-ode-core';
import { ScreebService } from './core/services/screeb.service';
import { ZendeskGuideService } from './core/services/zendesk-guide.service';
import { globalStore } from './core/store/global.store';
import { Session } from './core/store/mappings/session';
import { SessionModel } from './core/store/models/session.model';
import { StructureModel } from './core/store/models/structure.model';


@Component({
    selector: 'ode-admin-root',
    template: `
        <ode-navbar
            [structures]="structures"
            [currentStructure]="currentStructure"
            [hideAdminV1Link]="hideAdminV1Link"
            [isAdmc]="isAdmc"
            (selectStructure)="onSelectStructure($event)"
        >
        </ode-navbar>

        <ode-spinner-cube 
            waitingFor="portal-content" 
            class="portal-spinner"
        >
        </ode-spinner-cube>

        <section class="body">
            <router-outlet></router-outlet>
        </section>

        <section class="footer">
        </section>

        <ode-help-zone
            *ngIf="zendeskGuideService.isEdificeHelpZone$ | async"
            [isOpen]="zendeskGuideService.isOpen$ | async"
            (widgetToggle)="zendeskGuideService.toggle()"
        >
        </ode-help-zone>
    `,
    styles: [`
        .body {
            padding: 50px 5% 0 5%;
            max-width: 1600px;
            margin: 0 auto;
        }
    `],
})
export class AppRootComponent extends OdeComponent {
    public structures: Array<StructureModel>;
    public currentStructure: StructureModel;
    public hideAdminV1Link: boolean;
    public isAdmc: boolean;
    public enableMassMessaging: boolean;
    private hasSubscribeChildRoute: boolean = false;

    constructor(injector: Injector,
                private readonly screebService: ScreebService,
                public readonly zendeskGuideService: ZendeskGuideService) {
        super(injector);
    }

    async ngOnInit() {
        super.ngOnInit();

        this.structures = globalStore.structures.asTree();

        if (this.structures.length === 1 && !this.structures[0].children) {
            this.currentStructure = this.structures[0];
            this.router.navigateByUrl(this.getNewPath(this.currentStructure.id));
        }

        this.subscriptions.add(this.route.data.subscribe((data: Data) => {
            if (data && data.config) {
                this.hideAdminV1Link = data.config['hide-adminv1-link'];
                this.enableMassMessaging = data.config['mass-messaging-enabled'];
            }
        }));

        this.subscriptions.add(this.route.url.subscribe(url =>{
            if (!this.hasSubscribeChildRoute && this.route.children[0].routeConfig.path == ":structureId") {
                this.subscriptions.add(this.route.children[0].params.subscribe(params => {
                    if (params) {
                        const structureId = params.structureId;
                        if (structureId) {
                            this.currentStructure = globalStore.structures.data.find(s => s.id === structureId);
                            this.currentStructure.enableMassMessaging = this.enableMassMessaging;
                            this.router.navigateByUrl(this.getNewPath(this.currentStructure.id));
                        }
                    }
                }));
                this.hasSubscribeChildRoute = true;
            }
        }));

        const session = await SessionModel.getSession();
        this.isAdmc = session.isADMC();

        if (this.isAdmc && this.router.url === '/admin') {
            this.router.navigateByUrl('/admin/admc/dashboard');
        }
        // Add Zendesk Guide Widget
        this.zendeskGuideService.init(session);
        // Initialize Screeb (user feedback tool), enabled per platform via publicConf
        this.screebService.initFromPlatformConf(session).catch(err => {
            console.error('Failed to initialize Screeb:', err);
        });
    }
    public async onSelectStructure(structure: StructureModel) {
        const path = this.getNewPath(structure.id);
        // The navbar already shows this structure : update its input right now, as a refused navigation may settle
        // before the next change detection. The input would not change then, and the navbar would not be restored below.
        this.currentStructure = structure;
        this.changeDetector.detectChanges();
        const navigated = await this.router.navigateByUrl(path);
        // Navigation refused by a guard : show the structure of the page again, unless another one was selected since
        if (navigated === false && this.currentStructure === structure) {
            const structureId = this.router.url.split(/[/?#]/)[2];
            this.currentStructure = globalStore.structures.data.find(s => s.id === structureId);
        }
    }

    private getNewPath(structureId): string {
        if (this.router.url.startsWith('/admin/admc')) {
            return `/admin/${structureId}`;
        }

        const replacerRegex = /^\/{0,1}admin(\/[^\/]+){0,1}/;
        const currentPath = window.location.pathname;
        const newPath = currentPath.replace(replacerRegex, `/admin/${structureId}`);
        // Same structure (e.g. loading a direct link): keep the query params, they belong to the page
        // (such as ?case= on the reported contents tab). They are dropped when the structure changes.
        return newPath === currentPath ? newPath + window.location.search : newPath;
    }
}
