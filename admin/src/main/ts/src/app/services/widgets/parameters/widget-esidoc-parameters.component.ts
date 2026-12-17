import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, Injector, OnInit } from '@angular/core';
import { Data } from '@angular/router';
import { OdeComponent } from 'ngx-ode-core';
import { SpinnerService } from 'ngx-ode-ui';
import { catchError, tap } from 'rxjs/operators';
import { NotifyService } from 'src/app/core/services/notify.service';
import { routing } from 'src/app/core/services/routing.service';

/** "Paramétrage spécifique" of the e-sidoc widget: URL of the RSS feed of the books selection shown to the students. */
@Component({
    selector: 'ode-widget-esidoc-parameters',
    templateUrl: './widget-esidoc-parameters.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class WidgetEsidocParametersComponent extends OdeComponent implements OnInit {

    // Always set by the route resolver before the tab is displayed
    structureId!: string;
    url = '';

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
                this.structureId = data.structure.id;
                this.load();
            }
        }));
    }

    save(): void {
        this.spinner.perform('portal-content',
            this.httpClient.put(this.selectionUrlPath, {url: this.url})
                .pipe(
                    tap(() => this.notifyService.success('esidoc.selection.saved', 'esidoc.selection.saved.title')),
                    catchError(error => {
                        const key = error.error && error.error.error;
                        this.notifyService.error(
                            key === 'esidoc.selection.url.invalid' ? key : 'esidoc.selection.save.error',
                            'esidoc.selection.save.error.title');
                        throw error;
                    })
                ).toPromise());
    }

    private load(): void {
        this.spinner.perform('portal-content',
            this.httpClient.get<{ url: string | null }>(this.selectionUrlPath)
                .pipe(tap(res => {
                    this.url = res.url || '';
                    this.changeDetector.markForCheck();
                })).toPromise());
    }

    private get selectionUrlPath(): string {
        return `/appregistry/esidoc/structures/${this.structureId}/selection-url`;
    }
}
