import { Component, Injector, OnInit } from '@angular/core';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { OdeComponent } from 'ngx-ode-core';
import { merge } from 'rxjs';
import { routing } from '../../core/services/routing.service';

/** Query parameter of a direct link to a case, forwarded as is to the embedded React app. */
const CASE_PARAM = 'case';

/** "Contenus signalés" tab : embeds the moderation React app served by GET /admin/reports. */
@Component({
    selector: 'ode-reported-contents',
    templateUrl: './reported-contents.component.html',
    styleUrls: ['./reported-contents.component.scss']
})
export class ReportedContentsComponent extends OdeComponent implements OnInit {
    iframeUrl: SafeResourceUrl;
    private structureId: string;
    private caseId: string | undefined;

    constructor(injector: Injector, private readonly sanitizer: DomSanitizer) {
        super(injector);
    }

    ngOnInit() {
        super.ngOnInit();
        // The component may be reused when the selected structure or the linked case changes :
        // follow the route params and the query params.
        this.subscriptions.add(
            merge(routing.observe(this.route, 'params'), this.route.queryParamMap).subscribe(() => {
                const structureId = routing.getParam(this.route.snapshot, 'structureId');
                const caseId = this.route.snapshot.queryParamMap.get(CASE_PARAM) || undefined;
                if (structureId && (structureId !== this.structureId || caseId !== this.caseId)) {
                    this.structureId = structureId;
                    this.caseId = caseId;
                    // Direct link to a case : the React app opens its detail page when it gets this parameter
                    const query = caseId ? `?${CASE_PARAM}=${encodeURIComponent(caseId)}` : '';
                    // Sonar typescript:S6268 — reviewed, false positive: the URL is a constant same-origin
                    // prefix plus encodeURIComponent values, so no external value reaches the src raw.
                    // The bypass is required because an iframe [src] only accepts a SafeResourceUrl.
                    this.iframeUrl = this.sanitizer.bypassSecurityTrustResourceUrl(
                        `/admin/reports/${encodeURIComponent(structureId)}${query}`);
                }
            })
        );
    }
}
