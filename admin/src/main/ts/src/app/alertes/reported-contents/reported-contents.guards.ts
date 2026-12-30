import { Injectable } from '@angular/core';
import { ActivatedRouteSnapshot, CanActivate, CanDeactivate, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { BundlesService } from 'ngx-ode-sijil';
import { routing } from '../../core/services/routing.service';
import { ReportedContentsComponent } from './reported-contents.component';
import { canAccessReportedContents, CONTENTS_TAB_PATH, NOTIFICATIONS_TAB_PATH } from './reported-contents.access';

function tabUrl(router: Router, route: ActivatedRouteSnapshot, tab: string): UrlTree {
    const structureId = routing.getParam(route, 'structureId');
    return router.createUrlTree(['/admin', structureId, 'alertes', tab]);
}

/** On /alertes : opens "Contenus signalés" for users having the right, "Notifications signalées" otherwise. */
@Injectable({
    providedIn: 'root'
})
export class AlertesDefaultTabGuardService implements CanActivate {

    constructor(private readonly router: Router) {}

    public async canActivate(route: ActivatedRouteSnapshot): Promise<UrlTree> {
        const tab = await canAccessReportedContents() ? CONTENTS_TAB_PATH : NOTIFICATIONS_TAB_PATH;
        return tabUrl(this.router, route, tab);
    }
}

/** On /alertes/contenus : falls back to "Notifications signalées" for users without the right. */
@Injectable({
    providedIn: 'root'
})
export class ReportedContentsGuardService implements CanActivate {

    constructor(private readonly router: Router) {}

    public async canActivate(route: ActivatedRouteSnapshot): Promise<boolean | UrlTree> {
        return await canAccessReportedContents() || tabUrl(this.router, route, NOTIFICATIONS_TAB_PATH);
    }
}

/** On leaving /alertes/contenus : asks for a confirmation when a decision is being entered in the React app. */
@Injectable({
    providedIn: 'root'
})
export class UnsavedReportGuardService implements CanDeactivate<ReportedContentsComponent> {

    constructor(private readonly bundles: BundlesService) {}

    public canDeactivate(component: ReportedContentsComponent, _route: ActivatedRouteSnapshot,
                         _state: RouterStateSnapshot, nextState?: RouterStateSnapshot): boolean {
        // /alertes only redirects to a tab : this guard runs again, if needed, with the final url
        if (nextState?.url.split('?')[0].endsWith('/alertes')) {
            return true;
        }
        return !component.hasUnsavedDecision() || window.confirm(
            `${this.bundles.translate('reports.process.leave.title')}\n\n${this.bundles.translate('reports.process.leave.text')}`);
    }
}
