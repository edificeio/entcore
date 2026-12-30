import { Component } from '@angular/core';

/** Child route of /admin. Must be declared before ':structureId', which would match it otherwise. */
export const ACCESS_DENIED_PATH = 'access-denied';

/** Shown when the url targets a structure that the user does not administrate (or that does not exist). */
@Component({
    selector: 'ode-access-denied',
    template: `
        <div>
            <h1>
                <i class="fa fa-exclamation-triangle" aria-hidden="true"></i><s5l>access.denied.title</s5l>
            </h1>
            <p><s5l>access.denied.message</s5l></p>
            <!-- Full page load : the console then opens on the user's own home page -->
            <p><a href="/admin"><s5l>access.denied.back</s5l></a></p>
        </div>
    `
})
export class AccessDeniedComponent {}
