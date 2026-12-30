import { Component, ElementRef, Injector, OnInit, ViewChild } from '@angular/core';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { Params } from '@angular/router';
import { OdeComponent } from 'ngx-ode-core';
import { combineLatest, Observable } from 'rxjs';
import { filter, map } from 'rxjs/operators';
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
    @ViewChild('frame') private frame: ElementRef<HTMLIFrameElement> | undefined;
    private structureId: string;
    private caseId: string | undefined;

    constructor(injector: Injector, private readonly sanitizer: DomSanitizer) {
        super(injector);
    }

    ngOnInit() {
        super.ngOnInit();
        // The component may be reused when the selected structure or the linked case changes :
        // follow the route params and the query params.
        // Use the emitted values, not this.route.snapshot : the structureId belongs to an ancestor route, which
        // emits before the snapshot of this route is updated (it still holds the previous structure).
        const structureId$ = (routing.observe(this.route, 'params') as Observable<Params>).pipe(
            map(params => params.structureId as string | undefined),
            filter(structureId => !!structureId)
        );
        this.subscriptions.add(
            combineLatest([structureId$, this.route.queryParamMap]).subscribe(([structureId, queryParamMap]) => {
                const caseId = queryParamMap.get(CASE_PARAM) || undefined;
                if (structureId !== this.structureId || caseId !== this.caseId) {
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

    /**
     * Whether the React app holds a decision that would be lost with the iframe.
     * Browsers do not fire beforeunload when an iframe is removed : fire it, as the React app cancels it in this case.
     */
    hasUnsavedDecision(): boolean {
        const beforeUnload = new Event('beforeunload', { cancelable: true });
        try {
            this.frame?.nativeElement.contentWindow?.dispatchEvent(beforeUnload);
        } catch {
            // Cross-origin page (e.g. the React dev server, or an external login page) : nothing can be known
        }
        return beforeUnload.defaultPrevented;
    }
}
