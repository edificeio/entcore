import http, { RefinedResponse } from "k6/http";
import { check, fail, sleep } from "k6";
import { FormData } from "https://jslib.k6.io/formdata/0.0.2/index.js";

import {
  authenticateWeb,
  switchSession,
  getHeaders,
  createEmptyStructure,
  createUserAndGetData,
  activateUsers,
  createAndSetRole,
  linkRoleToUsers,
  getTeacherRole,
  safelyModifyCommunicationToBothOrFail,
  shareFile,
  lastNotifications,
  WS_READER_SHARE,
  WS_MANAGER_SHARE,
  Session,
} from "../../../node_modules/edifice-k6-commons/dist/index.js";
import type { Shares, Group, Notification } from "../../../node_modules/edifice-k6-commons/dist/index.js";

/*
 * Helpers of the workspace non-regression suite.
 *
 * Every assertion built on them must stay true once the workspace keeps origin links, hidden shares and
 * pre-deleted items: look items up by id, never count a listing, ignore unknown fields.
 */

const rootUrl = __ENV.ROOT_URL;
const ws = `${rootUrl}/workspace`;

/** Reader rights + new version: the "contribute" level of the share panel. */
export const WS_CONTRIB_SHARE = [
  ...WS_READER_SHARE,
  "org-entcore-workspace-controllers-WorkspaceController|updateDocument",
];

/** Fields the fronts read on every listed element. */
export const CONTRACT_FIELDS = ["_id", "name", "eType", "owner", "ownerName", "created", "modified"];

export type NrUser = { id: string; login: string; name: string };
export type NrUsers = {
  owner: NrUser;
  reader: NrUser;
  contributor: NrUser;
  manager: NrUser;
  outsider: NrUser;
};
export type NrData = { structureId: string; users: NrUsers };

/** A listed document or folder. Fields added later by the backend are allowed. */
export type WsElement = {
  _id: string;
  name: string;
  eType: string;
  owner: string;
  ownerName?: string;
  eParent?: string;
  isShared?: boolean;
  inheritedShares?: { userId?: string; groupId?: string }[];
  ancestors?: string[];
  metadata?: object;
  deleted?: boolean;
  trasher?: string;
  protected?: boolean;
  [field: string]: unknown;
};

/* Setup */

/**
 * Structure (reused across runs) holding 5 fresh teachers who can see each other and use the workspace.
 * Users are new on every run, so their documents and notifications start empty.
 */
export function initWorkspaceStructure(structureName: string): NrData {
  authenticateWeb(__ENV.ADMC_LOGIN, __ENV.ADMC_PASSWORD);
  const structure = createEmptyStructure(structureName, false);
  const role = createAndSetRole("Espace documentaire");
  linkRoleToUsers(structure, role, [
    `Teachers from group ${structure.name}.`,
    `Enseignants du groupe ${structure.name}.`,
  ]);
  // Before creating the users: members added afterwards get the relation at creation
  // Typed as a role by the commons, but only its id is read
  safelyModifyCommunicationToBothOrFail(<Group>(<unknown>getTeacherRole(structure)));
  const suffix = runSuffix();
  const users = <NrUsers>{};
  const keys: (keyof NrUsers)[] = ["owner", "reader", "contributor", "manager", "outsider"];
  for (const key of keys) {
    const user = createUserAndGetData({
      firstName: key,
      lastName: `Nr${suffix}`,
      type: "Teacher",
      structureId: structure.id,
      birthDate: "1980-01-01",
      positionIds: [],
    });
    users[key] = { id: user.id, login: user.login, name: key };
  }
  activateUsers(structure);
  return { structureId: structure.id, users };
}

/** Letters only: the login generator may drop digits. */
function runSuffix(): string {
  return Date.now()
    .toString()
    .split("")
    .map((d) => String.fromCharCode(97 + parseInt(d)))
    .join("");
}

const sessions: { [userId: string]: Session } = {};

/** Logs in once per user, then switches between the cached sessions. */
export function loginAs(user: NrUser) {
  if (sessions[user.id]) {
    switchSession(sessions[user.id]);
  } else {
    sessions[user.id] = <Session>authenticateWeb(user.login);
  }
}

/* Documents and folders */

function jsonHeaders() {
  const headers = getHeaders();
  headers["content-type"] = "application/json";
  return headers;
}

function multipart(form: FormData) {
  const headers = getHeaders();
  headers["Content-Type"] = "multipart/form-data; boundary=" + form.boundary;
  return { headers };
}

function query(params: { [key: string]: string | boolean | number | undefined }): string {
  const parts = Object.keys(params)
    .filter((k) => params[k] !== undefined && params[k] !== null)
    .map((k) => `${k}=${encodeURIComponent(String(params[k]))}`);
  return parts.length ? `?${parts.join("&")}` : "";
}

export function createFolder(name: string, parentFolderId?: string): RefinedResponse<any> {
  const form = new FormData();
  form.append("name", name);
  if (parentFolderId) {
    form.append("parentFolderId", parentFolderId);
  }
  return http.post(`${ws}/folder`, form.body(), multipart(form));
}

/** Id of the element a creation returned. */
export function idOf(res: RefinedResponse<any>): string {
  return <string>res.json("_id");
}

/** Creates a folder and returns its id. A failed creation aborts the enclosing describe. */
export function createFolderOk(name: string, parentFolderId?: string): string {
  const res = createFolder(name, parentFolderId);
  if (!checkStatus(res, 201, `create folder ${name}`)) fail(`cannot create folder ${name}`);
  return idOf(res);
}

export function uploadFileIn(
  bytes: ArrayBuffer | string,
  name: string,
  params: { parentId?: string; application?: string; protected?: boolean; public?: boolean } = {}
): RefinedResponse<any> {
  const form = new FormData();
  form.append("file", http.file(bytes, name, "text/plain"));
  return http.post(`${ws}/document${query(params)}`, form.body(), multipart(form));
}

/** Uploads a file and returns its id. A failed upload aborts the enclosing describe. */
export function uploadOk(bytes: ArrayBuffer | string, name: string, parentId?: string): string {
  const res = uploadFileIn(bytes, name, { parentId });
  if (!checkStatus(res, 201, `upload ${name}`)) fail(`cannot upload ${name}`);
  return idOf(res);
}

/** The uploaded part's filename becomes the document name, as the front sends it. */
export function updateDocument(id: string, bytes: ArrayBuffer | string, name: string = "file.txt"): RefinedResponse<any> {
  const form = new FormData();
  form.append("file", http.file(bytes, name, "text/plain"));
  return http.put(`${ws}/document/${id}`, form.body(), multipart(form));
}

export function getDocument(id: string): RefinedResponse<any> {
  return http.get(`${ws}/document/${id}`, { headers: getHeaders() });
}

export function getPublicDocument(id: string): RefinedResponse<any> {
  return http.get(`${ws}/pub/document/${id}`, { headers: getHeaders() });
}

export function getProperties(id: string): RefinedResponse<any> {
  return http.get(`${ws}/document/properties/${id}`, { headers: getHeaders() });
}

export function listRevisions(id: string): RefinedResponse<any> {
  return http.get(`${ws}/document/${id}/revisions`, { headers: getHeaders() });
}

export function listDocuments(params: { [key: string]: string | boolean | number } = {}): WsElement[] {
  return jsonArray<WsElement>(http.get(`${ws}/documents${query(params)}`, { headers: getHeaders() }), "list documents");
}

export function listFolders(params: { [key: string]: string | boolean | number } = {}): WsElement[] {
  return jsonArray<WsElement>(http.get(`${ws}/folders/list${query(params)}`, { headers: getHeaders() }), "list folders");
}

/** GET /folders: names only. */
export function listFolderNames(params: { [key: string]: string | boolean | number } = {}): string[] {
  return jsonArray<string>(http.get(`${ws}/folders${query(params)}`, { headers: getHeaders() }), "list folder names");
}

export function listTrash(): WsElement[] {
  return jsonArray<WsElement>(http.get(`${ws}/trash`, { headers: getHeaders() }), "list trash");
}

export function rename(id: string, name: string, isFolder = false): RefinedResponse<any> {
  const path = isFolder ? "folder/rename" : "rename";
  return http.put(`${ws}/${path}/${id}`, JSON.stringify({ name }), { headers: jsonHeaders() });
}

export function moveDocument(id: string, folder: string): RefinedResponse<any> {
  return http.put(`${ws}/document/move/${id}/${folder}`, null, { headers: getHeaders() });
}

export function moveDocuments(ids: string[], folder: string): RefinedResponse<any> {
  return http.put(`${ws}/documents/move/${folder}`, JSON.stringify({ ids }), { headers: jsonHeaders() });
}

export function moveFolder(id: string, parentFolderId: string): RefinedResponse<any> {
  const form = new FormData();
  form.append("parentFolderId", parentFolderId);
  return http.put(`${ws}/folder/move/${id}`, form.body(), multipart(form));
}

export function trash(ids: string[], isFolder = false): RefinedResponse<any> {
  const path = isFolder ? "folders/trash" : "documents/trash";
  return http.put(`${ws}/${path}`, JSON.stringify({ ids }), { headers: jsonHeaders() });
}

export function restore(ids: string[], isFolder = false): RefinedResponse<any> {
  const path = isFolder ? "folders/restore" : "documents/restore";
  return http.put(`${ws}/${path}`, JSON.stringify({ ids }), { headers: jsonHeaders() });
}

export function deleteDocument(id: string, isFolder = false): RefinedResponse<any> {
  const path = isFolder ? "folder" : "document";
  return http.del(`${ws}/${path}/${id}`, null, { headers: getHeaders() });
}

export function bulkDelete(ids: string[]): RefinedResponse<any> {
  return http.del(`${ws}/documents`, JSON.stringify({ ids }), { headers: jsonHeaders() });
}

export function emptyTrash(): RefinedResponse<any> {
  return http.del(`${ws}/trash`, null, { headers: getHeaders() });
}

/** POST /documents/copy/:folder, folder "root" for the caller's root. */
export function copyDocuments(ids: string[], folder: string): RefinedResponse<any> {
  return http.post(`${ws}/documents/copy/${folder}`, JSON.stringify({ ids }), { headers: jsonHeaders() });
}

export function copyDocument(id: string, folder: string): RefinedResponse<any> {
  return http.post(`${ws}/document/copy/${id}/${folder}`, null, { headers: getHeaders() });
}

/** PUT /folder/copy/:id: copy to the caller's root. */
export function copyFolder(id: string): RefinedResponse<any> {
  const form = new FormData();
  form.append("name", "unused");
  return http.put(`${ws}/folder/copy/${id}`, form.body(), multipart(form));
}

export function comment(id: string, text: string, isFolder = false): RefinedResponse<any> {
  const form = new FormData();
  form.append("comment", text);
  return http.post(`${ws}/${isFolder ? "folder" : "document"}/${id}/comment`, form.body(), multipart(form));
}

export function getShareJson(id: string): RefinedResponse<any> {
  return http.get(`${ws}/share/json/${id}?search=`, { headers: getHeaders() });
}

export function downloadArchive(ids: string[]): RefinedResponse<any> {
  return http.get(`${ws}/document/archive/${ids.join(",")}`, {
    headers: getHeaders(),
    responseType: "binary",
  });
}

export function notifyContrib(folderId: string, ids: string[], addVersion = false): RefinedResponse<any> {
  return http.post(`${ws}/folder/notify/contrib/${folderId}`, JSON.stringify({ ids, addVersion }), {
    headers: jsonHeaders(),
  });
}

export function transfer(ids: string[], application: string, visibility: string): RefinedResponse<any> {
  return http.post(`${ws}/documents/transfer`, JSON.stringify({ ids, application, visibility }), {
    headers: jsonHeaders(),
  });
}

/** Shares a resource as the logged-in user. Levels absent from the map are not granted. */
export function shareTo(
  id: string,
  levels: { reader?: NrUser; contributor?: NrUser; manager?: NrUser },
  checkName: string
): RefinedResponse<any> {
  const users: Record<string, string[]> = {};
  const shares: Shares = { bookmarks: {}, groups: {}, users };
  if (levels.reader) users[levels.reader.id] = WS_READER_SHARE;
  if (levels.contributor) users[levels.contributor.id] = WS_CONTRIB_SHARE;
  if (levels.manager) users[levels.manager.id] = WS_MANAGER_SHARE;
  const res = shareFile(id, shares);
  checkStatus(res, 200, checkName);
  return res;
}

/* Lookups and checks */

function jsonArray<T>(res: RefinedResponse<any>, name: string): T[] {
  if (res.status !== 200) {
    console.error(name, res.status, res.body);
    return [];
  }
  const body = JSON.parse(<string>res.body);
  return Array.isArray(body) ? body : [];
}

export function findById(list: WsElement[], id: string): WsElement | undefined {
  return (list || []).find((e) => e && e._id === id);
}

export function hasId(list: WsElement[], id: string): boolean {
  return !!findById(list, id);
}

/** inheritedShares holds one entry per principal: {userId|groupId, <actions>: true}. */
export function sharedWith(element: WsElement | undefined, user: NrUser): boolean {
  return !!element && (element.inheritedShares || []).some((s) => s.userId === user.id);
}

export function checkStatus(res: RefinedResponse<any>, expected: number, checkName: string): boolean {
  const checks: Record<string, (r: RefinedResponse<any>) => boolean> = {};
  checks[`${checkName} - HTTP ${expected}`] = (r) => r.status === expected;
  const ok = check(res, checks);
  if (!ok) {
    console.error(checkName, `expected ${expected}, got ${res.status}`, res.body);
  }
  return ok;
}

/** A predicate that throws (missing element) fails the check instead of aborting the test. */
export function checkThat<T>(value: T, checkName: string, predicate: (v: T) => boolean): boolean {
  const checks: Record<string, (v: T) => boolean> = {};
  checks[checkName] = (v) => {
    try {
      return predicate(v);
    } catch (e) {
      return false;
    }
  };
  const ok = check(value, checks);
  if (!ok) {
    console.error(checkName, JSON.stringify(value));
  }
  return ok;
}

/** Every element carries the fields the fronts depend on. Extra fields are allowed. */
export function checkContract(list: WsElement[], checkName: string) {
  checkThat(list, `${checkName} - elements carry the contract fields`, (l) =>
    l.every((e: WsElement) => {
      const missing = CONTRACT_FIELDS.filter((f) => e[f] === undefined || e[f] === null);
      if (e.eType === "file" && !e.metadata) missing.push("metadata");
      if (missing.length) console.error(`${e._id} misses ${missing.join(",")}`);
      return missing.length === 0;
    })
  );
}

/* Notifications */

/** Timeline anti-flood drops a sender's second notification within 3 s (antiFloodDelay). */
export function waitAntiFlood() {
  sleep(4);
}

/**
 * Polls the logged-in user's timeline until a workspace notification of this event type about this
 * resource name arrives. Returns null on timeout.
 */
export function waitForNotification(eventType: string, resourceName: string, timeoutSec = 10): Notification | null {
  for (let i = 0; i < timeoutSec; i++) {
    const found = (lastNotifications() || []).find(
      (n) =>
        n.type === "WORKSPACE" &&
        (n["event-type"] || "").toUpperCase() === eventType &&
        (<{ resourceName?: string }>n.params || {}).resourceName === resourceName
    );
    if (found) return found;
    sleep(1);
  }
  return null;
}
