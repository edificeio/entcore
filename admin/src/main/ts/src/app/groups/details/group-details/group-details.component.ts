import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, Injector, OnDestroy, OnInit } from '@angular/core';
import { OdeComponent } from 'ngx-ode-core';
import { SpinnerService, trim } from 'ngx-ode-ui';
import { Observable, Subject, merge } from 'rxjs';
import { filter, first, map, mergeMap, switchMap, tap } from 'rxjs/operators';
import { GroupNameService } from 'src/app/core/services/group-name.service';
import { NotifyService } from 'src/app/core/services/notify.service';
import { Session } from "src/app/core/store/mappings/session";
import { GroupModel, InternalCommunicationRule } from 'src/app/core/store/models/group.model';
import { SessionModel } from "src/app/core/store/models/session.model";
import { CommunicationRulesService } from '../../../communication/communication-rules.service';
import { GroupsService } from '../../groups.service';
import { GroupsStore } from '../../groups.store';
import { GroupIdAndInternalCommunicationRule } from '../group-internal-communication-rule.resolver';
import { UserPositionService } from 'src/app/core/services/user-position.service';
import type { Config } from "src/app/core/resolvers/Config";

@Component({
    selector: 'ode-group-detail',
    templateUrl: './group-details.component.html',
    styleUrls: ['./group-details.component.scss'],
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class GroupDetailsComponent extends OdeComponent implements OnInit, OnDestroy {
    private config: Config;
    public internalCommunicationRule: InternalCommunicationRule | undefined;
    public showAddUsersLightBox = false;
    public $toggleCommunicationRuleClicked: Subject<GroupModel> = new Subject();
    public confirmationDisplayed = false;
    public $confirmationClicked: Subject<'confirm' | 'cancel'> = new Subject<'confirm' | 'cancel'>();

    public $deleteButtonClicked: Subject<GroupModel> = new Subject();
    public deleteConfirmationDisplayed = false;
    public $deleteConfirmationClicked: Subject<'confirm' | 'cancel'> = new Subject<'confirm' | 'cancel'>();

    public $renameButtonClicked: Subject<{}> = new Subject();
    public renameLightboxDisplayed = false;
    public renameConfirmationClicked: Subject<'confirm' | 'cancel'> = new Subject<'confirm' | 'cancel'>();

    public groupNewName: string;

    public autolinkFunctionOptions: Array<string> = [];
    public autolinkDisciplineOptions: Array<string> = [];
    public autolinkUserPositionOptions: Array<string> = [];
    public autolinkLevelOptions: Array<string> = [];

    public showActions: boolean;

    public canLockGroup: boolean = true;

    public isAdmc: boolean = false;

    constructor(public groupsStore: GroupsStore,
                private notifyService: NotifyService,
                private communicationRulesService: CommunicationRulesService,
                public groupNameService: GroupNameService,
                private groupsService: GroupsService,
                private spinnerService: SpinnerService,
                private usersPositionService: UserPositionService,
                injector: Injector) {
                super(injector);
    }

    ngOnInit(): void {
        super.ngOnInit();
        const rulesChangesObserver = merge(
            this.route.data
                .pipe(map((data: { rule: GroupIdAndInternalCommunicationRule }) => data.rule)),

            this.$toggleCommunicationRuleClicked
                .pipe(
                    switchMap(group => this.toggleCommunicationBetweenMembers(group)),
                    filter(res => res.groupId === this.groupsStore.group.id)
                ) // don't affect the UI if we changed the current group
        )
        .pipe(
            map((data: GroupIdAndInternalCommunicationRule) => data.internalCommunicationRule),
            tap(rule => this.internalCommunicationRule = rule)
        );

        this.route.data.subscribe(data => this.config = data.config as Config)

        const groupChangesObserver = this.route.params
            .pipe(
                filter(params => params.groupId),
                tap(params => {
                    this.groupsStore.group = this.groupsStore.structure.groups.data.find(g => g.id === params.groupId);
                    this.groupNewName = this.groupsStore.group.name;
                })
            );

        this.subscriptions.add(merge(rulesChangesObserver, groupChangesObserver)
            .subscribe(() => this.changeDetector.markForCheck()));

        this.subscriptions.add(this.$deleteButtonClicked
        .pipe(
            mergeMap((group: GroupModel) => this.deleteGroup(group))
        )
            .subscribe());

        this.subscriptions.add(this.$renameButtonClicked
        .pipe(
            mergeMap(() => this.renameGroup())
        )
        .subscribe());

        this.groupNewName = this.groupsStore.group.name;

        if (this.groupsStore.group.type === "ManualGroup" && !this.groupsStore.group.subType) {
            this.spinnerService.perform('portal-content',
                this.usersPositionService.searchUserPositions({
                    structureId: this.groupsStore.structure.id,
                    includeSubStruct: true
                }).then((usersPosition) => {
                    this.autolinkUserPositionOptions = Array.from(new Set(usersPosition.map(userP => userP.name)));
                    this.autolinkUserPositionOptions.sort();
                })
            )
        }


        if (this.groupsStore.group.subType === 'BroadcastGroup') {
            // Load additional options
            this.spinnerService.perform('portal-content', 
                Promise.all([
                    new Promise<void>((resolve, reject) => {
                        this.groupsService
                        .getFuncAndDisciplines(this.groupsStore.structure)
                        .subscribe((data: Array<GroupModel>) => {
                            const disciplineGroups = data.filter(group => group.labels && group.labels.includes('DisciplineGroup'));
                            if (disciplineGroups) {
                                this.autolinkDisciplineOptions = disciplineGroups.map(d => d.filter);
                                // remove duplicates values
                                this.autolinkDisciplineOptions = Array.from(new Set(this.autolinkDisciplineOptions));
                                this.autolinkDisciplineOptions.sort();
                            }

                            const funcGroups = data.filter(group => group.labels && group.labels.includes('FuncGroup'));
                            if (funcGroups) {
                                this.autolinkFunctionOptions = funcGroups.map(f => f.filter);
                                // remove duplicates values
                                this.autolinkFunctionOptions = Array.from(new Set(this.autolinkFunctionOptions));
                                this.autolinkFunctionOptions.sort();
                            }                        
                            resolve();
                        }, reject);
                    }),
                    
                    new Promise<void>((resolve, reject) => {
                        this.groupsService
                        .getLevels(this.groupsStore.structure)
                        .then(levels => {
                            // remove duplicates and sort levels
                            this.autolinkLevelOptions = Array.from(new Set(levels.map(d => d.name)));
                            this.autolinkLevelOptions.sort();
                            resolve();
                        }, reject);
                    }),

                    this.usersPositionService.searchUserPositions({
                        structureId: this.groupsStore.structure.id,
                        includeSubStruct: true
                    }).then((usersPosition) => {  
                        this.autolinkUserPositionOptions = Array.from(new Set(usersPosition.map(userP => userP.name)));
                        this.autolinkUserPositionOptions.sort();
                    })
                ])
                .then(() => this.changeDetector.markForCheck())
            );
        }

        this.setCanShowActions();
        this.setCanLockGroup();
    }

    showLightBox() {
        this.showAddUsersLightBox = true;
        document.body.style.overflowY = 'hidden';
    }

    closeLightBox() {
        this.showAddUsersLightBox = false;
        document.body.style.overflowY = 'auto';
    }

    toggleCommunicationBetweenMembers(group: GroupModel): Observable<GroupIdAndInternalCommunicationRule> {
        this.confirmationDisplayed = true;
        return this.$confirmationClicked.asObservable()
        .pipe(
            first(),
            tap(() => this.confirmationDisplayed = false),
            filter(choice => choice === 'confirm'),
            mergeMap(() => this.communicationRulesService.toggleInternalCommunicationRule({
                id: group.id,
                internalCommunicationRule: this.internalCommunicationRule
            } as GroupModel)),
            tap(
                () => this.notifyService.success({
                    key: 'group.internal-communication-rule.change.success',
                    parameters: {groupName: group.name}
                }),
                (error: HttpErrorResponse) => {
                    if (error.status === 409) {
                        this.notifyService.error({
                            key: 'group.internal-communication-rule.change.conflict.content',
                            parameters: {groupName: group.name}
                        }, 'group.internal-communication-rule.change.conflict.title');
                    } else {
                        this.notifyService.error({
                            key: 'group.internal-communication-rule.change.error.content',
                            parameters: {groupName: group.name}
                        }, 'group.internal-communication-rule.change.error.title');
                    }
                }),
            map(internalCommunicationRule => ({groupId: group.id, internalCommunicationRule}))
        );
    }

    public deleteGroup(group: GroupModel): Observable<void> {
        this.deleteConfirmationDisplayed = true;
        return this.$deleteConfirmationClicked.asObservable()
        .pipe(
            first(),
            tap(() => this.deleteConfirmationDisplayed = false),
            filter(choice => choice === 'confirm'),
            mergeMap(() => this.groupsService.delete(group)),
            tap(() => {
                this.notifyService.success({
                    key: 'group.delete.notify.success.content',
                    parameters: {groupName: group.name}
                }, 'group.delete.notify.success.title');
                this.router.navigate(['../..'], {relativeTo: this.route, replaceUrl: false});
                this.changeDetector.markForCheck();
            }, (error: HttpErrorResponse) => {
                this.notifyService.error({
                    key: 'group.delete.notify.error.content',
                    parameters: {groupName: group.name}
                }, 'group.delete.notify.error.title');
            })
        );
    }

    public openGroupCommunication(group: GroupModel) {
        this.router.navigate([group.id, 'communication'], {relativeTo: this.route.parent});
    }

    public renameGroup(): Observable<GroupModel> {
        this.renameLightboxDisplayed = true;
        return this.renameConfirmationClicked.asObservable()
        .pipe(
            first(),
            tap(() => this.renameLightboxDisplayed = false),
            filter(choice => choice === 'confirm'),
            mergeMap(() => this.groupsService.update(this.groupsStore.group.id, {name: this.groupNewName})),
            tap(() => {
                this.notifyService.success('group.rename.notify.success.content'
                    , 'group.rename.notify.success.title');
            }, (error: HttpErrorResponse) => {
                this.notifyService.error('group.rename.notify.error.content'
                    , 'group.rename.notify.error.title');
            })
        );
    }

    public onGroupNameBlur(name: string): void {
        this.groupNewName = trim(name);
    }

    async setCanShowActions() {
        const group = this.groupsStore.group;
        const session: Session = await SessionModel.getSession();
        this.showActions =
            !group.subType ||
            (group.subType === "BroadcastGroup" && session.isADMC());
    }

    async setCanLockGroup() {
        const group = this.groupsStore.group;
        const session: Session = await SessionModel.getSession();
        this.isAdmc = session.isADMC();
        this.canLockGroup = group.type === "ManualGroup" && !group.subType && this.isAdmc;
        this.changeDetector.markForCheck();
    }

    public exportGroupUsers(): void {
        const tz = encodeURIComponent(Intl.DateTimeFormat().resolvedOptions().timeZone);
        const groupId = encodeURIComponent(this.groupsStore.group.id);
        window.open(`/directory/export/users?format=csv&filterActive=&tz=${tz}&groupId=${groupId}`, '_blank');
    }

    public showManualGroupAutolink(): boolean {
        return this.config?.['enable-manual-group-autolink'] ?? false;
    }

    switchLockedStatus() {
      const currentLockStatus = this.groupsStore.group.lockCompose || false;
      const newLockStatus = !currentLockStatus;
      
      this.groupsService.update(this.groupsStore.group.id, {
        name: this.groupsStore.group.name,
        lockDelete: newLockStatus,
        lockCompose: newLockStatus
      }).subscribe(() => {
        this.notifyService.success({
          key: newLockStatus ? 'group.lock.notify.success.content' : 'group.unlock.notify.success.content',
          parameters: {groupName: this.groupsStore.group.name}
        }, newLockStatus ? 'group.lock.notify.success.title' : 'group.unlock.notify.success.title');
        this.changeDetector.markForCheck();
      }, (error: HttpErrorResponse) => {
        this.notifyService.error({
          key: newLockStatus ? 'group.lock.notify.error.content' : 'group.unlock.notify.error.content',
          parameters: {groupName: this.groupsStore.group.name}
        }, newLockStatus ? 'group.lock.notify.error.title' : 'group.unlock.notify.error.title');
      });
    }
}
