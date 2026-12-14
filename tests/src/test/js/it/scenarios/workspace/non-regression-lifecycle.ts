import { fail } from "k6";
import type { RefinedResponse } from "k6/http";
import { describe } from "https://jslib.k6.io/k6chaijs/4.3.4.0/index.js";

import {
  downloadFile,
  getShares,
  parseZip,
  getZipTree,
} from "../../../node_modules/edifice-k6-commons/dist/index.js";

import {
  NrData,
  WsElement,
  initWorkspaceStructure,
  loginAs,
  createFolderOk,
  uploadOk,
  updateDocument,
  getDocument,
  getProperties,
  listRevisions,
  listDocuments,
  listFolders,
  listTrash,
  rename,
  moveDocument,
  moveDocuments,
  moveFolder,
  trash,
  restore,
  deleteDocument,
  bulkDelete,
  emptyTrash,
  copyDocuments,
  copyDocument,
  copyFolder,
  downloadArchive,
  transfer,
  shareTo,
  findById,
  hasId,
  sharedWith,
  checkStatus,
  checkThat,
} from "./_workspace.ts";

/*
 * Life cycle of documents and folders: trash, restore, delete, copy, move, rename, revisions, archive,
 * transfer. Only the behaviour the backend rework must keep is asserted.
 */

const maxDuration = __ENV.MAX_DURATION || "5m";
const schoolName = __ENV.DATA_SCHOOL_NAME || "Workspace - Non-regression";
const gracefulStop = parseInt(__ENV.GRACEFUL_STOP || "2s");
const dataRootPath = __ENV.DATA_ROOT_PATH;

export const options = {
  setupTimeout: "1h",
  thresholds: {
    checks: ["rate == 1.00"],
  },
  scenarios: {
    workspaceLifecycle: {
      executor: "per-vu-iterations",
      vus: 1,
      maxDuration: maxDuration,
      gracefulStop,
    },
  },
};

let fileToUpload: ArrayBuffer;
try {
  fileToUpload = open(`${dataRootPath}/workspace/random_text_file.txt`, "b");
} catch (e) {
  fileToUpload = open(`${dataRootPath}/data/workspace/random_text_file.txt`, "b");
}

export function setup(): NrData {
  let data!: NrData;
  describe("[Workspace-NR-Init] Initialize data", () => {
    data = initWorkspaceStructure(schoolName);
  });
  return data;
}

export default (data: NrData) => {
  const ts = Date.now();
  testTrashRestoreFile(data, ts);
  testTrashRestoreFolder(data, ts);
  testRestoreOrphanAtRoot(data, ts);
  testTrashSharedItem(data, ts);
  testCopy(data, ts);
  testMove(data, ts);
  testRename(data, ts);
  testRevisions(data, ts);
  testArchive(data, ts);
  testTransfer(data, ts);
  // Empties the owner's trash: keep last
  testHardDelete(data, ts);
};

/** Elements a copy or transfer route returned: an array, or a single element. */
function elementsOf(res: RefinedResponse<any>): WsElement[] {
  try {
    const body = <WsElement | WsElement[]>res.json();
    return Array.isArray(body) ? body : [body];
  } catch (e) {
    return [];
  }
}

/** Id of the copy a copy route returned. A missing copy aborts the enclosing describe. */
function copyIdOf(res: RefinedResponse<any>, sourceId: string): string {
  const copy = elementsOf(res).find((e) => !!e && !!e._id && e._id !== sourceId);
  if (!copy) fail(`no copy of ${sourceId} returned`);
  return copy._id;
}

function testTrashRestoreFile(data: NrData, ts: number) {
  const { owner } = data.users;
  describe("[Workspace-NR] Trash and restore a file", () => {
    loginAs(owner);
    const f = createFolderOk(`trash-F-${ts}`);
    const x = uploadOk(fileToUpload, `trash-X-${ts}.txt`, f);

    checkStatus(trash([x]), 200, "trash file");
    checkThat(listDocuments({ parentId: f }), "trashed file leaves its folder", (l) => !hasId(l, x));
    const trashed = findById(listDocuments({ filter: "trash" }), x);
    checkThat(trashed, "trashed file listed in filter=trash", (e) => !!e);
    checkThat(trashed, "trashed file has deleted=true", (e) => e?.deleted === true);
    checkThat(trashed, "trashed file has trasher=owner", (e) => e?.trasher === owner.id);
    checkThat(listTrash(), "trashed file listed by GET /trash", (l) => hasId(l, x));

    checkStatus(restore([x]), 200, "restore file");
    const back = findById(listDocuments({ parentId: f }), x);
    checkThat(back, "restored file is back in its folder", (e) => !!e);
    checkThat(back, "restored file is no longer deleted", (e) => e?.deleted !== true);
    checkThat(listDocuments({ filter: "trash" }), "restored file left the trash", (l) => !hasId(l, x));
  });
}

function testTrashRestoreFolder(data: NrData, ts: number) {
  const { owner } = data.users;
  describe("[Workspace-NR] Trash and restore a folder tree", () => {
    loginAs(owner);
    const g = createFolderOk(`trash-G-${ts}`);
    const y = uploadOk(fileToUpload, `trash-Y-${ts}.txt`, g);
    const g2 = createFolderOk(`trash-G2-${ts}`, g);
    const z = uploadOk(fileToUpload, `trash-Z-${ts}.txt`, g2);

    checkStatus(trash([g], true), 200, "trash folder");
    checkThat(listFolders({ filter: "owner" }), "trashed folder leaves the root", (l) => !hasId(l, g));
    checkThat(listFolders({ filter: "trash" }), "trashed folder listed in filter=trash", (l) => hasId(l, g));
    const all = listTrash();
    checkThat(all, "the whole subtree is in the trash", (l) => [g, y, g2, z].every((id) => hasId(l, id)));

    checkStatus(restore([g], true), 200, "restore folder");
    checkThat(listFolders({ filter: "owner" }), "restored folder back at the root", (l) => hasId(l, g));
    checkThat(listDocuments({ parentId: g }), "children restored in place", (l) => hasId(l, y));
    checkThat(listFolders({ filter: "owner", parentId: g }), "sub-folder restored in place", (l) => hasId(l, g2));
    checkThat(listDocuments({ parentId: g2 }), "grand-children restored in place", (l) => hasId(l, z));
  });
}

/** Spec §6.8 case 2: restoring a child whose former parent no longer exists puts it at the root. */
function testRestoreOrphanAtRoot(data: NrData, ts: number) {
  const { owner } = data.users;
  describe("[Workspace-NR] Restore a child whose parent was deleted", () => {
    loginAs(owner);
    const h = createFolderOk(`orphan-H-${ts}`);
    const w = uploadOk(fileToUpload, `orphan-W-${ts}.txt`, h);
    checkStatus(trash([w]), 200, "trash child");
    checkStatus(trash([h], true), 200, "trash parent");
    checkStatus(deleteDocument(h, true), 200, "delete parent");
    checkThat(listTrash(), "child trashed apart survives its parent's deletion", (t) => hasId(t, w));
    checkStatus(restore([w]), 200, "restore child");
    checkThat(listDocuments(), "orphan child restored at the root", (l) => hasId(l, w));
  });
}

function testTrashSharedItem(data: NrData, ts: number) {
  const { owner, reader } = data.users;
  describe("[Workspace-NR] Trash and restore a shared file", () => {
    loginAs(owner);
    const k = uploadOk(fileToUpload, `shared-K-${ts}.txt`);
    shareTo(k, { reader }, "share file to reader");
    loginAs(reader);
    checkThat(listDocuments({ filter: "shared" }), "reader sees the shared file", (l) => hasId(l, k));

    loginAs(owner);
    checkStatus(trash([k]), 200, "owner trashes the shared file");
    loginAs(reader);
    checkThat(listDocuments({ filter: "shared" }), "trashed file disappears for the reader", (l) => !hasId(l, k));

    loginAs(owner);
    checkStatus(restore([k]), 200, "owner restores the shared file");
    loginAs(reader);
    const back = findById(listDocuments({ filter: "shared" }), k);
    checkThat(back, "restored file reappears for the reader", (e) => !!e);
    checkThat(back, "restored file keeps its shares", (e) => sharedWith(e, reader));
    loginAs(owner);
    const shares = getShares(k);
    const checkedUsers = (<{ checked?: Record<string, string[]> }>shares.users).checked || {};
    checkThat(checkedUsers, "share panel still lists the reader", (c) => !!c[reader.id]);
  });
}

function testCopy(data: NrData, ts: number) {
  const { owner, reader } = data.users;
  describe("[Workspace-NR] Copy", () => {
    loginAs(owner);
    const original = uploadOk(fileToUpload, `copy-R-${ts}.txt`);
    const dest = createFolderOk(`copy-dest-${ts}`);
    const res = copyDocument(original, dest);
    checkStatus(res, 200, "copy file into folder");
    const copyId = copyIdOf(res, original);
    const copy = findById(listDocuments({ parentId: dest }), copyId);
    checkThat(copy, "copy listed in the destination", (e) => !!e);
    checkThat(copy, "copy owned by the copier", (e) => e?.owner === owner.id);
    checkThat(copy, "copy is not shared", (e) => e?.isShared !== true);
    const originalBytes = downloadFile(original).body;
    checkThat(downloadFile(copyId), "copy has the same content", (r) => r.status === 200 && r.body === originalBytes);
    checkThat(listDocuments(), "original stays in place", (l) => hasId(l, original));

    // A reader copies a shared file
    const shared = uploadOk(fileToUpload, `copy-shared-${ts}.txt`);
    shareTo(shared, { reader }, "share file to reader");
    loginAs(reader);
    const readerRes = copyDocuments([shared], "root");
    checkStatus(readerRes, 200, "reader copies the shared file to its root");
    const readerCopyId = copyIdOf(readerRes, shared);
    const readerCopy = findById(listDocuments(), readerCopyId);
    checkThat(readerCopy, "reader's copy listed in its root", (e) => !!e);
    checkThat(readerCopy, "reader owns the copy", (e) => e?.owner === reader.id);
    checkThat(readerCopy, "reader's copy is not shared", (e) => e?.isShared !== true && !sharedWith(e, reader));
    loginAs(owner);
    const after = findById(listDocuments({ filter: "shared" }), shared);
    checkThat(after, "original keeps its owner", (e) => e?.owner === owner.id);
    checkThat(after, "original keeps its shares", (e) => sharedWith(e, reader));

    // Folders: the children come along
    const folder = createFolderOk(`copy-folder-${ts}`);
    const child = uploadOk(fileToUpload, `copy-child-${ts}.txt`, folder);
    const folderRes = copyFolder(folder);
    checkStatus(folderRes, 200, "PUT /folder/copy/:id");
    const folderCopy = copyIdOf(folderRes, folder);
    checkThat(listDocuments({ parentId: folderCopy }), "folder copy holds a copy of the child",
      (l) => l.some((e) => e.name === `copy-child-${ts}.txt` && e._id !== child));

    const intoRes = copyDocuments([folder], dest);
    checkStatus(intoRes, 200, "POST /documents/copy/:folder of a folder");
    const intoCopy = copyIdOf(intoRes, folder);
    checkThat(listFolders({ filter: "owner", parentId: dest }), "folder copied into the destination", (l) => hasId(l, intoCopy));
    checkThat(listDocuments({ parentId: intoCopy }), "folder copied with its child",
      (l) => l.some((e) => e.name === `copy-child-${ts}.txt` && e._id !== child));
  });
}

function testMove(data: NrData, ts: number) {
  const { owner, reader } = data.users;
  describe("[Workspace-NR] Move", () => {
    loginAs(owner);
    const target = createFolderOk(`move-target-${ts}`);
    const one = uploadOk(fileToUpload, `move-one-${ts}.txt`);
    checkStatus(moveDocument(one, target), 200, "PUT /document/move/:id/:folder");
    checkThat(findById(listDocuments({ parentId: target }), one), "moved file listed under its new folder", (e) => !!e && e.eParent === target);
    checkThat(listDocuments(), "moved file left the root", (l) => !hasId(l, one));

    const sharedFolder = createFolderOk(`move-shared-${ts}`);
    shareTo(sharedFolder, { reader }, "share move target to reader");
    const two = uploadOk(fileToUpload, `move-two-${ts}.txt`);
    checkStatus(moveDocuments([two], sharedFolder), 200, "PUT /documents/move/:folder into a shared folder");
    loginAs(reader);
    const inherited = findById(listDocuments({ filter: "shared", parentId: sharedFolder }), two);
    checkThat(inherited, "file moved into a shared folder is visible to the reader", (e) => !!e);
    checkThat(inherited, "file moved into a shared folder inherits its shares", (e) => sharedWith(e, reader));

    loginAs(owner);
    const t = createFolderOk(`move-T-${ts}`);
    const t2 = createFolderOk(`move-T2-${ts}`, t);
    const inT2 = uploadOk(fileToUpload, `move-inT2-${ts}.txt`, t2);
    checkStatus(moveFolder(t, target), 200, "PUT /folder/move/:id");
    checkThat(findById(listFolders({ filter: "owner", parentId: target }), t), "moved folder listed under its new parent", (e) => !!e);
    checkThat(findById(listFolders({ filter: "owner", parentId: t }), t2), "moved sub-folder ancestors updated",
      (e) => !!e && (e.ancestors || []).includes(target) && (e.ancestors || []).includes(t));
    checkThat(findById(listDocuments({ parentId: t2 }), inT2), "moved descendant ancestors updated",
      (e) => !!e && (e.ancestors || []).includes(target));
  });
}

function testRename(data: NrData, ts: number) {
  const { owner, reader } = data.users;
  describe("[Workspace-NR] Rename", () => {
    loginAs(owner);
    const file = uploadOk(fileToUpload, `rename-${ts}.txt`);
    const folder = createFolderOk(`rename-${ts}`);
    checkStatus(rename(file, `renamed-${ts}.txt`), 200, "PUT /rename/:id");
    checkStatus(rename(folder, `renamed-${ts}`, true), 200, "PUT /folder/rename/:id");
    checkThat(findById(listDocuments(), file), "renamed file listed with its new name", (e) => !!e && e.name === `renamed-${ts}.txt`);
    checkThat(<WsElement>getProperties(file).json(), "renamed file properties carry the new name", (e) => e?.name === `renamed-${ts}.txt`);
    checkThat(findById(listFolders({ filter: "owner" }), folder), "renamed folder listed with its new name", (e) => !!e && e.name === `renamed-${ts}`);

    const shared = uploadOk(fileToUpload, `rename-shared-${ts}.txt`);
    shareTo(shared, { reader }, "share file to reader");
    checkStatus(rename(shared, `renamed-shared-${ts}.txt`), 200, "rename the shared file");
    loginAs(reader);
    checkThat(findById(listDocuments({ filter: "shared" }), shared), "reader sees the new name", (e) => !!e && e.name === `renamed-shared-${ts}.txt`);
  });
}

function testRevisions(data: NrData, ts: number) {
  const { owner } = data.users;
  describe("[Workspace-NR] Revisions", () => {
    loginAs(owner);
    const file = uploadOk(fileToUpload, `revision-${ts}.txt`);
    const newContent = `new version ${ts}`;
    checkStatus(updateDocument(file, newContent, `revision-${ts}.txt`), 200, "PUT /document/:id");
    const revisions = listRevisions(file);
    checkStatus(revisions, 200, "GET /document/:id/revisions");
    checkThat(revisions, "both versions are kept", (r) => (<unknown[]>r.json()).length >= 2);
    checkThat(getDocument(file), "GET /document/:id serves the new version", (r) => r.status === 200 && r.body === newContent);
  });
}

function testArchive(data: NrData, ts: number) {
  const { owner, reader } = data.users;
  describe("[Workspace-NR] Archive download", () => {
    loginAs(owner);
    const za = createFolderOk(`zip-A-${ts}`);
    uploadOk(fileToUpload, `zip-a1-${ts}.txt`, za);
    const zb = createFolderOk(`zip-B-${ts}`, za);
    uploadOk(fileToUpload, `zip-b1-${ts}.txt`, zb);
    const expected = [`zip-A-${ts}`, `zip-a1-${ts}.txt`, `zip-B-${ts}`, `zip-b1-${ts}.txt`];

    checkArchive(downloadArchive([za]), expected, "owner");
    shareTo(za, { reader }, "share zipped folder to reader");
    loginAs(reader);
    checkArchive(downloadArchive([za]), expected, "reader");
  });
}

function checkArchive(res: RefinedResponse<any>, expected: string[], who: string) {
  if (!checkStatus(res, 200, `${who} GET /document/archive/:ids`)) return;
  let tree: string[] = [];
  try {
    tree = getZipTree(parseZip(res.body));
  } catch (e) {
    console.error("Cannot parse archive", e);
  }
  checkThat(tree, `${who}'s archive holds every nested name`, (t) => expected.every((name) => t.some((path) => path.includes(name))));
}

function testTransfer(data: NrData, ts: number) {
  const { owner } = data.users;
  describe("[Workspace-NR] Transfer to protected", () => {
    loginAs(owner);
    const file = uploadOk(fileToUpload, `transfer-${ts}.txt`);
    const res = transfer([file], "nr", "protected");
    checkStatus(res, 200, "POST /documents/transfer");
    const transferred = elementsOf(res)[0];
    checkThat(transferred, "transfer returns a protected document", (e) => !!e && e.protected === true);
    checkThat(listDocuments({ filter: "protected" }), "transferred document listed in filter=protected", (l) => !!transferred && hasId(l, transferred._id));
  });
}

function testHardDelete(data: NrData, ts: number) {
  const { owner, manager } = data.users;
  describe("[Workspace-NR] Hard delete", () => {
    loginAs(owner);
    const l = uploadOk(fileToUpload, `delete-L-${ts}.txt`);
    checkStatus(deleteDocument(l), 200, "DELETE /document/:id");
    checkThat(getDocument(l), "deleted file is no longer served", (r) => r.status !== 200);

    const m = createFolderOk(`delete-M-${ts}`);
    const n = uploadOk(fileToUpload, `delete-N-${ts}.txt`, m);
    checkStatus(deleteDocument(m, true), 200, "DELETE /folder/:id");
    checkThat(getDocument(n), "deleting a folder deletes its children", (r) => r.status !== 200);

    // Another user's trash must survive the owner's bulk delete and empty trash
    loginAs(manager);
    const q = uploadOk(fileToUpload, `delete-Q-${ts}.txt`);
    checkStatus(trash([q]), 200, "manager trashes its own file");

    loginAs(owner);
    const o1 = uploadOk(fileToUpload, `delete-O1-${ts}.txt`);
    const o2 = uploadOk(fileToUpload, `delete-O2-${ts}.txt`);
    checkStatus(trash([o1, o2]), 200, "owner trashes two files");
    checkStatus(bulkDelete([o2]), 200, "DELETE /documents");
    checkThat(getDocument(o2), "bulk deleted file is no longer served", (r) => r.status !== 200);
    checkThat(listTrash(), "bulk delete leaves the other trashed file", (t) => hasId(t, o1));
    checkStatus(emptyTrash(), 200, "DELETE /trash");
    checkThat(getDocument(o1), "emptied trash file is no longer served", (r) => r.status !== 200);

    loginAs(manager);
    checkThat(listTrash(), "another user's trash survives", (t) => hasId(t, q));
  });
}
