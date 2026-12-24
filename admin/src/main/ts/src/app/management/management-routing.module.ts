import {Routes} from '@angular/router';
import {ManagementRootComponent} from './management-root/management-root.component';
import {StructureInformationsComponent} from './structure-informations/structure-informations.component';
import {MessageFlashComponent} from './message-flash/message-flash.component';
import {MessageFlashListComponent} from './message-flash/message-flash-list/message-flash-list.component';
import {EditMessageFlashComponent} from './message-flash/form/edit-message-flash.component';
import {DuplicateMessageFlashComponent} from './message-flash/form/duplicate-message-flash.component';
import {CreateMessageFlashComponent} from './message-flash/form/create-message-flash.component';
import {MessageFlashResolver} from './message-flash/message-flash.resolver';
import { BlockProfilesComponent } from './block-profile/block-profiles.component';
import { ZimbraComponent } from './zimbra/zimbra.component';
import { ImportEDTComponent } from './import-edt/import-edt.component';
import { NotificationSchedulesComponent } from './notification-schedules/notification-schedules.component';
import {CalendarComponent} from './calendar/calendar.component';
import { SubjectsComponent} from './subjects/subjects.component';
import {SubjectsResolver} from './subjects/subjects.resolver';
import {SubjectCreate} from './subjects/create/subject-create.component';
import {SubjectDetails} from './subjects/details/subject-details.component';
import {StructureGarComponent} from './structure-gar/structure-gar.component';
import { StructureUserPositionsComponent } from './structure-user-positions/structure-user-positions.component';
import { ConfigResolver } from '../core/resolvers/config.resolver';
import { RenewalCodeComponent } from './renewal-code/renewal-code.component';
import { AafUsersComponent } from './aaf-users/aaf-users.component';
import { ResourcesComponent } from './resources/resources.component';

export let routes: Routes = [
     {
        path: '', component: ManagementRootComponent,
        children: [
            {
                path: '',
                redirectTo: 'infos',
                pathMatch: 'full'
            },
            {
                path: 'infos',
                component: StructureInformationsComponent
            },
            {
                path: 'message-flash',
                component: MessageFlashComponent,
                children: [
                    {
                        path: 'list',
                        component: MessageFlashListComponent,
                        resolve: {
                            messages: MessageFlashResolver
                        }
                    },
                    {
                        path: 'edit/:messageId',
                        component: EditMessageFlashComponent,
                        resolve: {
                            config: ConfigResolver,
                            messages: MessageFlashResolver
                        }
                    },
                    {
                        path: 'duplicate/:messageId',
                        component: DuplicateMessageFlashComponent,
                        resolve: {
                            config: ConfigResolver,
                            messages: MessageFlashResolver
                        }
                    },
                    {
                        path: 'create',
                        component: CreateMessageFlashComponent,
                        resolve: {
                            config: ConfigResolver
                        }
                    }
                ]
            },
            {
                path: 'block-profiles',
                component: BlockProfilesComponent
            },
            {
                path: 'zimbra',
                //canActivate : [ZimbraGuardService],
                component: ZimbraComponent
            },
            {
                path: 'import-edt',
                //canActivate : [ImportEdtGuardService],
                component: ImportEDTComponent
            },
            {
                path: 'notification-schedules',
                component: NotificationSchedulesComponent
            },
            {
                path: 'calendar',
                //canActivate : [CalendarGuardService],
                component: CalendarComponent
            },
            {
                path: 'subjects',
                component: SubjectsComponent,
                //canActivateChild : [SubjectsGuardService],
                resolve: {
                    subjectLit: SubjectsResolver
                },
                children: [
                    {
                        path: 'create',
                        component: SubjectCreate
                    },
                    {
                        path: ':subjectId/details',
                        component: SubjectDetails
                    },
                ]
            },
            {
                path: 'gar',
                component: StructureGarComponent
            },
            {
                path: 'renewal-code',
                component: RenewalCodeComponent,
                resolve: {
                    config: ConfigResolver
                }
            },
            {
                path: 'aaf-users',
                component: AafUsersComponent
            },
            {
                path: 'resources',
                component: ResourcesComponent
            },
            {
                path: 'positions',
                children: [
                    {
                        path: 'create',
                        component: StructureUserPositionsComponent
                    },
                    {
                        path: ':userPositionId',
                        component: StructureUserPositionsComponent
                    },
                    {
                        path: '',
                        component: StructureUserPositionsComponent
                    }
                ]
            }
        ]
     }
];
