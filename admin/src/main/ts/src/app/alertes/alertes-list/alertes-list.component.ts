import { OdeComponent } from 'ngx-ode-core';
import { Component, OnInit, Injector } from '@angular/core';
import {HttpClient} from '@angular/common/http';
import { Data } from '@angular/router';
import {NotifyService} from '../../core/services/notify.service';
import {routing} from '../../core/services/routing.service';
import {catchError, distinctUntilChanged, filter, map, startWith, switchMap, tap} from 'rxjs/operators';
import {EMPTY, Observable, ReplaySubject, Subject} from 'rxjs';
import {AlerteModel} from '../../core/store/models/AlerteModel';
import { MatDialog } from '@angular/material/dialog';
import {AlertesTraiteesListModalComponent} from '../alertes-traitees-list-modal/alertes-traitees-list-modal.component';
import { StructureModel } from 'src/app/core/store/models/structure.model';


@Component({
  selector: 'ode-alertes-list',
  templateUrl: './alertes-list.component.html',
  styleUrls: ['./alertes-list.component.scss']
})
export class AlertesListComponent extends OdeComponent implements OnInit {
    structure: StructureModel;
    // Replayed : the template subscribes again each time it switches between the list and the empty message.
    $pendingAlertes = new ReplaySubject<AlerteModel[] | null>(1);
    $updateSubject = new Subject<void>();

    constructor(injector: Injector,
                private httpClient: HttpClient,
                public dialog: MatDialog,
                private notify: NotifyService) {
      super(injector);
    }

    ngOnInit() {
      super.ngOnInit();
      // The component is reused when the selected structure changes : follow the resolved structure.
      const structure$ = (routing.observe(this.route, 'data') as Observable<Data>).pipe(
          map(data => data.structure as StructureModel | undefined),
          filter(structure => !!structure),
          distinctUntilChanged()
      );
      this.subscriptions.add(
          structure$.pipe(
              tap(structure => {
                  this.structure = structure;
                  // Hide the alerts of the previous structure until those of the new one are loaded
                  this.$pendingAlertes.next(null);
              }),
              // switchMap : a late response for the previous structure must not replace the new list
              switchMap(() => this.$updateSubject.pipe(startWith(undefined as void))),
              switchMap(() => this.getPendingAlertes().pipe(
                  // Keep following the structure and the updates after a failed request
                  catchError(err => {
                      this.notify.error('alerts.list.notify.error.content', 'alerts.list.notify.error.title', err);
                      return EMPTY;
                  })
              ))
          ).subscribe()
      );
    }

    getPendingAlertes(): Observable<AlerteModel[]> {
      return this.httpClient.get(`/timeline/reported?structure=${this.structure.id}&page=0&pending=true`)
          .pipe(
              tap( (data: AlerteModel[]) => {
                  this.$pendingAlertes.next(data) ;
              })
          );
    }

    openDialog() {
        const dialogRef = this.dialog.open(AlertesTraiteesListModalComponent, {
            width: '80%',
            height: '70%',
            data: { structure: this.structure },
            disableClose: true
        });

        this.subscriptions.add(dialogRef.afterClosed().subscribe(() => this.$updateSubject.next()));
    }

}
