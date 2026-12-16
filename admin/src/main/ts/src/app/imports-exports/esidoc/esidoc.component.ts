import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, Injector, OnInit } from '@angular/core';
import { Data } from '@angular/router';
import { OdeComponent } from 'ngx-ode-core';
import { SelectOption, SpinnerService } from 'ngx-ode-ui';
import { catchError, tap } from 'rxjs/operators';
import { NotifyService } from '../../core/services/notify.service';
import { routing } from '../../core/services/routing.service';
import { StructureModel } from '../../core/store/models/structure.model';

@Component({
    selector: 'ode-esidoc',
    templateUrl: './esidoc.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class EsidocComponent extends OdeComponent implements OnInit {

    // Always set by the route resolver before the tab is displayed
    structure!: StructureModel;
    // Parents are never sent to e-sidoc (D5)
    profile = 'Student';
    profileOptions: SelectOption<string>[] = ['Student', 'Teacher', 'Personnel'].map(p => ({value: p, label: p}));
    showPushConfirmation = false;
    pushMessage: string | null = null;

    constructor(injector: Injector,
                private httpClient: HttpClient,
                private spinner: SpinnerService,
                private notifyService: NotifyService) {
        super(injector);
    }

    ngOnInit(): void {
        super.ngOnInit();
        this.subscriptions.add(routing.observe(this.route, 'data').subscribe((data: Data) => {
            if (data.structure) {
                this.structure = data.structure;
                this.changeDetector.markForCheck();
            }
        }));
    }

    download(): void {
        window.open(`/directory/export/users?format=xml&type=Esidoc&structureId=${this.structure._id}&profile=${this.profile}`, '_blank');
    }

    push(): void {
        this.showPushConfirmation = false;
        this.spinner.perform('portal-content',
            this.httpClient.post<{ message: string }>(
                `/directory/export/users/esidoc?structureId=${this.structure._id}&profile=${this.profile}`, {})
                .pipe(
                    tap(res => {
                        this.pushMessage = res.message;
                        this.changeDetector.markForCheck();
                    }),
                    catchError(error => {
                        // The server answers an i18n key; anything else (e.g. a proxy error page) is shown as unavailable
                        const key = error.error && error.error.error;
                        this.notifyService.error(
                            typeof key === 'string' && key.startsWith('esidoc.push.') ? key : 'esidoc.push.unavailable',
                            'esidoc.push.error.title');
                        throw error;
                    })
                ).toPromise());
    }
}
