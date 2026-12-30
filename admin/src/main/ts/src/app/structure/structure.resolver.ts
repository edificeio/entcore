import {Injectable} from '@angular/core';
import {ActivatedRouteSnapshot, Resolve, Router} from '@angular/router';
import { EMPTY, Observable } from 'rxjs';

import { StructureModel } from '../core/store/models/structure.model';
import { globalStore } from '../core/store/global.store';
import { SpinnerService } from 'ngx-ode-ui';
import { ProfilesService } from '../core/services/profiles.service';
import { ACCESS_DENIED_PATH } from '../access-denied/access-denied.component';

@Injectable()
export class StructureResolver implements Resolve<StructureModel> {

    constructor(private spinner: SpinnerService, private router: Router) {}

    resolve(route: ActivatedRouteSnapshot): Promise<StructureModel> | Observable<never> {
        const structure: StructureModel = globalStore.structures.data.find(s => s.id === route.params.structureId);
        if (!structure) {
            // The store only holds the structures that the user administrates.
            // Rejecting here would leave a blank page : keep the requested url and show an error page instead.
            this.router.navigate(['/admin', ACCESS_DENIED_PATH], { skipLocationChange: true });
            return EMPTY;
        }

        return this.spinner.perform('portal-content', sync(structure));
    }

}

export function sync(structure: StructureModel, force?: boolean): Promise<StructureModel> {
    return Promise.all<any>([
        structure.syncClasses(force),
        structure.syncGroups(force),
        structure.syncSources(force),
        structure.syncAafFunctions(force),
        ProfilesService.getProfiles().then(p => structure.profiles = p),
        structure.syncPositions(force),
        structure.syncAuthMode(force),
        /* COCO-3782 this sync is too eager for high-level structures. 
         * Instead, it is synced where required => in BroadcastGroup tab for now.
        structure.syncLevels(force),
        */
    ]).then(() => Promise.resolve(structure));
}
