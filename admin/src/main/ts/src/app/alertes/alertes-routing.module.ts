import { AlertesComponent } from './alertes.component';
import { NgModule } from '@angular/core';
import { Routes, RouterModule } from '@angular/router';
import { AlertesListComponent } from './alertes-list/alertes-list.component';
import { ReportedContentsComponent } from './reported-contents/reported-contents.component';
import { AlertesDefaultTabGuardService, ReportedContentsGuardService, UnsavedReportGuardService } from './reported-contents/reported-contents.guards';
import { CONTENTS_TAB_PATH, NOTIFICATIONS_TAB_PATH } from './reported-contents/reported-contents.access';


const routes: Routes = [
  {
    path: '', component: AlertesComponent,
    children: [
      {
          // Redirects to the default tab, depending on the user's rights
          path: '', pathMatch: 'full', canActivate: [AlertesDefaultTabGuardService], children: []
      },
      {
          path: CONTENTS_TAB_PATH, component: ReportedContentsComponent,
          canActivate: [ReportedContentsGuardService], canDeactivate: [UnsavedReportGuardService]
      },
      {
          path: NOTIFICATIONS_TAB_PATH, component: AlertesListComponent
      }]
  }
];

@NgModule({
  imports: [RouterModule.forChild(routes)],
  exports: [RouterModule]
})
export class AlertesRoutingModule { }
