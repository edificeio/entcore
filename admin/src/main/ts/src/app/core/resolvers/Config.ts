export interface Config {
    'delete-user-delay': number;
    'reset-code-delay': number;
    'teacher-pre-delete-delay': number;
    'personnel-pre-delete-delay': number;
    'student-pre-delete-delay': number;
    'relative-pre-delete-delay': number;
    'guest-pre-delete-delay': number;
    'hide-adminv1-link': boolean;
    'hide-personal-data': boolean;
    'mass-messaging-enabled': boolean;
    'allow-adml-structure-name-change': boolean;
    'enable-manual-group-autolink': boolean;
    'enable-flashmsg-user-position-field': boolean;
    'mass-renewal-code-level'?: string[];
}
