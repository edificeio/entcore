import { ChangeDetectionStrategy, Component, Injector, OnDestroy, OnInit } from '@angular/core';
import { PageEvent } from '@angular/material/paginator';
import { Data } from '@angular/router';
import { OdeComponent } from 'ngx-ode-core';
import { of, Subject } from 'rxjs';
import { catchError, switchMap, tap } from 'rxjs/operators';
import { UserSearchTerms } from 'src/app/_shared/user-search-input/user-search-input.component';
import { NotifyService } from 'src/app/core/services/notify.service';
import { routing } from 'src/app/core/services/routing.service';
import { StructureModel } from 'src/app/core/store/models/structure.model';
import { AafUser, AafUsersPage, AafUsersService } from './aaf-users.service';

/** Number of users fetched per page */
const PAGE_SIZE = 100;

@Component({
    selector: 'ode-aaf-users',
    templateUrl: './aaf-users.component.html',
    styleUrls: ['./aaf-users.component.scss'],
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class AafUsersComponent extends OdeComponent implements OnInit, OnDestroy {

    constructor(injector: Injector,
                private aafUsersService: AafUsersService,
                private ns: NotifyService) {
        super(injector);
    }

    public readonly pageSize = PAGE_SIZE;
    public readonly columns = ['lastName', 'firstName', 'type', 'structures'];

    public structure: StructureModel;
    /** Creation day, formatted as yyyy-MM-dd */
    public date: string = AafUsersComponent.today();
    public pageIndex = 0;
    public total = 0;
    public users: AafUser[] = [];
    public loading = false;

    /** Name fields, as typed in admin-user-search-input */
    private lastName = '';
    private firstName = '';
    /** Name filters of the last search, sent with every reload (date change, pagination) */
    private appliedLastName = '';
    private appliedFirstName = '';

    /** Emits each time the list must be (re)loaded; switchMap drops the responses of outdated requests */
    private readonly reload$ = new Subject<void>();

    /**
     * Normalize a date emitted by ode-date-picker to yyyy-MM-dd.
     * @returns the date, or null if the value is neither yyyy-MM-dd nor dd/MM/yyyy
     */
    private static toIsoDate(value: string): string | null {
        if (!value) {
            return null;
        }
        if (/^\d{4}-\d{2}-\d{2}$/.test(value)) {
            return value;
        }
        const match = /^(\d{2})\/(\d{2})\/(\d{4})$/.exec(value);
        return match ? `${match[3]}-${match[2]}-${match[1]}` : null;
    }

    /** Today in the local time zone, formatted as yyyy-MM-dd */
    private static today(): string {
        const now = new Date();
        const month = String(now.getMonth() + 1).padStart(2, '0');
        const day = String(now.getDate()).padStart(2, '0');
        return `${now.getFullYear()}-${month}-${day}`;
    }

    ngOnInit(): void {
        super.ngOnInit();
        this.subscriptions.add(this.reload$.pipe(
            tap(() => {
                this.loading = true;
                this.changeDetector.markForCheck();
            }),
            switchMap(() => this.aafUsersService
                .list(this.structure.id, this.date, this.pageIndex * PAGE_SIZE, PAGE_SIZE,
                    this.appliedLastName, this.appliedFirstName)
                .pipe(catchError(err => {
                    // Caught inside switchMap: an error must not end the reload stream
                    this.ns.error('management.aaf.users.error', 'error', err);
                    return of({ total: 0, offset: 0, limit: PAGE_SIZE, users: [] } as AafUsersPage);
                })))
        ).subscribe((page: AafUsersPage) => {
            this.users = page.users || [];
            this.total = page.total || 0;
            this.loading = false;
            this.changeDetector.markForCheck();
        }));

        this.subscriptions.add(routing.observe(this.route, 'data').subscribe((data: Data) => {
            if (data.structure && data.structure !== this.structure) {
                this.structure = data.structure;
                this.pageIndex = 0;
                this.reload$.next();
            }
        }));
    }

    onDateChange(value: string): void {
        // ode-date-picker emits each selection twice with flatpickr 2.6.1: first the displayed
        // value (dd/MM/yyyy), then the model value (yyyy-MM-dd). Both are normalized, so the
        // second one equals the current date and is ignored: a single request is sent.
        const date = AafUsersComponent.toIsoDate(value);
        if (!date || date === this.date) {
            return;
        }
        this.date = date;
        this.pageIndex = 0;
        this.reload$.next();
    }

    /** Keeps the typed names: the backend is only called by the search button */
    onSearchTermsChange(terms: UserSearchTerms): void {
        this.firstName = terms[0] || '';
        this.lastName = terms[1] || '';
    }

    /** Applies the typed names, each one optional; with both empty, the whole list of the day is shown again */
    search(): void {
        this.appliedLastName = this.lastName.trim();
        this.appliedFirstName = this.firstName.trim();
        this.pageIndex = 0;
        this.reload$.next();
    }

    onPage(event: PageEvent): void {
        this.pageIndex = event.pageIndex;
        this.reload$.next();
    }

    structureNames(user: AafUser): string {
        return (user.structures || []).map(s => s.name).join(', ');
    }

    openUser(user: AafUser): void {
        const structures = user.structures || [];
        // Prefer the current structure, so that the user stays in the structure tree being browsed
        const target = structures.find(s => s.id === this.structure.id) || structures[0] || this.structure;
        this.router.navigate(['/admin', target.id, 'users', 'list', user.id, 'details']);
    }
}
