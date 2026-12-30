import {AppRoutingModule} from './app-routing.module';
import {NgModule} from '@angular/core';
import {BrowserModule} from '@angular/platform-browser';
import {ScreebModule} from '@screeb/sdk-angular';
import {NgxOdeSijilModule} from 'ngx-ode-sijil';

import {CoreModule} from './core/core.module';
import {AppComponent} from './app.component';
import { AccessDeniedComponent } from './access-denied/access-denied.component';
import {AdmlHomeComponent} from './adml-home.component';
import { NavbarComponent } from "./navbar/navbar.component";
import { AppRootComponent } from "./app-root.component";
import { HelpZoneComponent } from "./help-zone/help-zone.component";
import {HttpClientModule} from '@angular/common/http';
import { COMPONENT_LIFECYCLE_DEBUG_MODE } from 'ngx-ode-core';

import { APP_BASE_HREF, registerLocaleData } from '@angular/common';
import localeDe from '@angular/common/locales/de';
import localeEs from '@angular/common/locales/es';
import localeFr from '@angular/common/locales/fr';
import localeIt from '@angular/common/locales/it';
import localePt from '@angular/common/locales/pt';
import { BrowserAnimationsModule } from '@angular/platform-browser/animations';
import { LabelsService, NgxOdeUiModule } from 'ngx-ode-ui';
import { SijilLabelsService } from './core/services/sijil.labels.service';

registerLocaleData(localeDe);
registerLocaleData(localeEs);
registerLocaleData(localeFr);
registerLocaleData(localeIt);
registerLocaleData(localePt);

@NgModule({
    imports: [
        BrowserModule,
        AppRoutingModule,
        CoreModule,
        HttpClientModule,
        NgxOdeSijilModule.forRoot(),
        NgxOdeUiModule.forRoot({
            provide: LabelsService,
            useExisting: SijilLabelsService
        }),
        BrowserAnimationsModule,
        // Screeb is loaded and initialized manually (see ScreebService): the app id is
        // only known at runtime, from the platform publicConf, and no script must be
        // loaded at all when Screeb is not enabled for the platform.
        ScreebModule.forRoot({
            autoInit: false,
            shouldLoad: false
        })
    ],
    declarations: [
        AppComponent,
        AdmlHomeComponent,
        AccessDeniedComponent,
        NavbarComponent,
        AppRootComponent,
        HelpZoneComponent
    ],
    bootstrap: [AppComponent],
    providers: [
        { provide: COMPONENT_LIFECYCLE_DEBUG_MODE, useValue: 0 },
        { provide: APP_BASE_HREF, useValue: '/' }
    ]
})
export class AppModule {
}
