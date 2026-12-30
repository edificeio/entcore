import { type Decision } from './decision.ts';
import { type Report } from './report';
import { type JsonObject, type Status } from './shared';

/** A file copied with a reported content. */
export interface CaseAttachment {
  /** UUID of the stored file. */
  id: string;
  filename: string;
  contentType: string;
  /** Whether the file is inserted in the body, rather than attached next to it. */
  embedded: boolean;
}

export interface Case {
  id: string;
  module: string;
  type: string;
  path: string;
  createdAt: string;
  modifiedAt: string;
  status: Status;
  title: string;
  /** Null when the account was already deleted, or is unknown, at the time of the report. */
  authorId: string | null;
  authorDisplayName: string | null;
  authorFirstName: string;
  authorLastName: string;
  references: string;
  body: JsonObject;
  /** Missing from older cases. */
  attachments?: CaseAttachment[];
  reports: Report[];
  decisions?: Decision[];
}
