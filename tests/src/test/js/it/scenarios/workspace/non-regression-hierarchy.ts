import { describe } from "https://jslib.k6.io/k6chaijs/4.3.4.0/index.js";
import type { RefinedResponse } from "k6/http";

import { shareFile, WS_READER_SHARE } from "../../../node_modules/edifice-k6-commons/dist/index.js";

import {
  NrData,
  NrUser,
  WsElement,
  initWorkspaceStructure,
  loginAs,
  createFolderOk,
  uploadOk,
  updateDocument,
  getDocument,
  listDocuments,
  listFolders,
  listTrash,
  rename,
  moveDocuments,
  moveFolder,
  trash,
  restore,
  deleteDocument,
  emptyTrash,
  copyDocuments,
  copyDocument,
  shareTo,
  findById,
  hasId,
  checkStatus,
  checkThat,
} from "./_workspace.ts";

/*
 * Tree structure and ACL loopholes: inherited rights, recursive copies, file-tree loops, sub-tree deletion
 * and restoration.
 */

const maxDuration = __ENV.MAX_DURATION || "5m";
const schoolName = __ENV.DATA_SCHOOL_NAME || "Workspace - Non-regression";
const gracefulStop = parseInt(__ENV.GRACEFUL_STOP || "2s");

export const options = {
  setupTimeout: "1h",
  thresholds: {
    checks: ["rate == 1.00"],
  },
  scenarios: {
    workspaceHierarchy: {
      executor: "per-vu-iterations",
      vus: 1,
      maxDuration: maxDuration,
      gracefulStop,
    },
  },
};

const OK = 200;
const KO = 401;
const REFUSED = 400;

export function setup(): NrData {
  let data!: NrData;
  describe("[Workspace-NR-Init] Initialize data", () => {
    data = initWorkspaceStructure(schoolName);
  });
  return data;
}

export default (data: NrData) => {
  const ts = Date.now();
  testInheritedRightsOverride(data, ts);
  testRightsFollowMoves(data, ts);
  testCopyDestinationRights(data, ts);
  testRecursiveCopy(data, ts);
  testSharedTreeCopy(data, ts);
  testTreeLoops(data, ts);
  testSubTreeRestore(data, ts);
  // Empties the owner's trash: keep last
  testSubTreeDeletion(data, ts);
};

/** Status of GET /document/:id for this user. */
function readAs(user: NrUser, id: string): number {
  loginAs(user);
  return getDocument(id).status;
}

function checkRead(user: NrUser, id: string, expected: number, checkName: string) {
  checkThat(readAs(user, id), `${checkName} - HTTP ${expected}`, (s) => s === expected);
}

function names(list: WsElement[]): string[] {
  return list.map((e) => e.name);
}

/** Element of this name among the list. */
function named(list: WsElement[], name: string): WsElement | undefined {
  return list.find((e) => !!e && e.name === name);
}

function testInheritedRightsOverride(data: NrData, ts: number) {
  const { owner, reader, contributor, manager, outsider } = data.users;
  describe("[Workspace-NR] Inherited rights override", () => {
    loginAs(owner);
    const s = createFolderOk(`inherit-S-${ts}`);
    const c = uploadOk(`c ${ts}`, `inherit-C-${ts}.txt`, s);
    const e = uploadOk(`e ${ts}`, `inherit-E-${ts}.txt`, s);
    const s2 = createFolderOk(`inherit-S2-${ts}`, s);
    const d = uploadOk(`d ${ts}`, `inherit-D-${ts}.txt`, s2);
    shareTo(s, { reader, contributor }, "share S to reader and contributor");
    // Grants on descendants add up with the inherited ones
    shareTo(c, { manager: reader }, "share child C as manager to reader");
    shareTo(e, { reader: contributor }, "share child E as reader to contributor");
    shareTo(s2, { manager }, "share sub-folder S2 as manager to manager");

    loginAs(reader);
    checkStatus(rename(c, `inherit-C2-${ts}.txt`), OK, "a direct grant raises the inherited right");
    checkStatus(rename(s, `inherit-S-${ts}`, true), KO, "a grant on a child does not climb to its parent");
    checkStatus(rename(d, `inherit-D-${ts}.txt`), KO, "a grant on a child does not spread to its siblings");
    checkStatus(getDocument(d), OK, "the folder's read right reaches the grand-children");
    const reshare = shareFile(d, { bookmarks: {}, groups: {}, users: { [outsider.id]: WS_READER_SHARE } });
    checkStatus(reshare, KO, "an inherited read right cannot reshare");
    checkRead(outsider, d, KO, "outsider still cannot read after the refused reshare");

    loginAs(contributor);
    checkStatus(updateDocument(e, `e2 ${ts}`, `inherit-E-${ts}.txt`), OK, "a lower direct grant does not lower the inherited right");

    loginAs(manager);
    checkStatus(rename(d, `inherit-D2-${ts}.txt`), OK, "a grant on a sub-folder reaches its children");
    checkStatus(getDocument(c), KO, "a grant on a sub-folder does not reach the parent's other children");
    checkStatus(rename(s2, `inherit-S2b-${ts}`, true), OK, "manager of the sub-folder renames it");
    checkStatus(rename(s, `inherit-S-${ts}`, true), KO, "manager of the sub-folder cannot rename its parent");

    // Revoking the folder share keeps the grants made on descendants
    loginAs(owner);
    shareTo(s, {}, "unshare S");
    checkRead(reader, d, KO, "revoking the folder share revokes the inherited read");
    checkRead(contributor, d, KO, "revoking the folder share revokes the inherited contribution");
    checkRead(reader, c, OK, "a direct grant survives the revocation of the folder share");
    checkRead(contributor, e, OK, "a lower direct grant survives the revocation of the folder share");
    checkRead(manager, d, OK, "a sub-folder grant survives the revocation of the folder share");
    loginAs(contributor);
    checkStatus(updateDocument(e, `e3 ${ts}`, `inherit-E-${ts}.txt`), KO, "only the direct grant is left after the revocation");
  });
}

function testRightsFollowMoves(data: NrData, ts: number) {
  const { owner, reader } = data.users;
  describe("[Workspace-NR] Inherited rights follow moves", () => {
    loginAs(owner);
    const p = createFolderOk(`moves-P-${ts}`);
    const x = uploadOk(`x ${ts}`, `moves-X-${ts}.txt`, p);
    const p2 = createFolderOk(`moves-P2-${ts}`, p);
    const p3 = createFolderOk(`moves-P3-${ts}`, p2);
    const y = uploadOk(`y ${ts}`, `moves-Y-${ts}.txt`, p3);
    const q = createFolderOk(`moves-Q-${ts}`);
    const z = uploadOk(`z ${ts}`, `moves-Z-${ts}.txt`, q);
    shareTo(p, { reader }, "share P to reader");
    checkRead(reader, x, OK, "reader reads a child of the shared folder");
    checkRead(reader, y, OK, "reader reads a deep descendant of the shared folder");
    checkRead(reader, z, KO, "reader cannot read a file outside the shared folder");

    loginAs(owner);
    checkStatus(moveDocuments([x], "root"), OK, "move a file out of the shared folder");
    checkRead(reader, x, KO, "a file moved out of the shared folder is no longer readable");
    loginAs(reader);
    checkThat(listDocuments({ filter: "shared" }), "a file moved out of the shared folder leaves the reader's listing", (l) => !hasId(l, x));

    loginAs(owner);
    checkStatus(moveDocuments([p2], "root"), OK, "move a sub-tree out of the shared folder");
    checkRead(reader, y, KO, "a sub-tree moved out of the shared folder is no longer readable");

    loginAs(owner);
    checkStatus(moveFolder(q, p), OK, "move a sub-tree into the shared folder");
    checkRead(reader, z, OK, "a sub-tree moved into the shared folder becomes readable");
  });
}

function testCopyDestinationRights(data: NrData, ts: number) {
  const { owner, reader, contributor, outsider } = data.users;
  describe("[Workspace-NR] Copy destinations need a write right", () => {
    loginAs(owner);
    const shared = createFolderOk(`dest-shared-${ts}`);
    const source = uploadOk(`source ${ts}`, `dest-source-${ts}.txt`, shared);
    const privateFolder = createFolderOk(`dest-private-${ts}`);
    shareTo(shared, { reader, contributor }, "share destination to reader and contributor");

    loginAs(reader);
    checkStatus(copyDocument(source, shared), KO, "reader cannot copy into a folder it only reads");
    checkStatus(copyDocuments([source], privateFolder), KO, "reader cannot copy into a folder it cannot see");
    checkStatus(copyDocuments([source], "root"), OK, "reader copies into its own root");
    loginAs(contributor);
    checkStatus(copyDocuments([source], shared), OK, "contributor copies into a folder it contributes to");

    loginAs(outsider);
    const own = uploadOk(`own ${ts}`, `dest-own-${ts}.txt`);
    checkStatus(copyDocuments([own], privateFolder), KO, "outsider cannot copy its own file into another user's folder");
    checkStatus(copyDocuments([source], "root"), KO, "outsider cannot copy a file it cannot read");
  });
}

function testRecursiveCopy(data: NrData, ts: number) {
  const { owner, reader } = data.users;
  describe("[Workspace-NR] Recursive copy", () => {
    loginAs(owner);
    const a = createFolderOk(`rcopy-A-${ts}`);
    uploadOk(`a1 ${ts}`, `rcopy-a1-${ts}.txt`, a);
    const gone = uploadOk(`gone ${ts}`, `rcopy-gone-${ts}.txt`, a);
    const b = createFolderOk(`rcopy-B-${ts}`, a);
    uploadOk(`b1 ${ts}`, `rcopy-b1-${ts}.txt`, b);
    const c = createFolderOk(`rcopy-C-${ts}`, b);
    const c1 = uploadOk(`c1 ${ts}`, `rcopy-c1-${ts}.txt`, c);
    checkStatus(trash([gone]), OK, "trash a child before the copy");

    checkStatus(copyDocuments([a], a), REFUSED, "a folder cannot be copied into itself");
    checkStatus(copyDocuments([a], c), REFUSED, "a folder cannot be copied into its descendant");
    checkStatus(copyDocument(a, b), REFUSED, "a folder cannot be copied into its child");
    checkStatus(copyDocument(c1, c1), REFUSED, "a file is not a copy destination");

    const dest = createFolderOk(`rcopy-dest-${ts}`);
    checkStatus(copyDocuments([a], dest), OK, "copy a 3-level tree");
    const aCopy = named(listFolders({ filter: "owner", parentId: dest }), `rcopy-A-${ts}`);
    checkThat(aCopy, "root of the copy is a new folder", (e) => !!e && e._id !== a);
    const aCopyId = aCopy ? aCopy._id : "";
    const aChildren = listDocuments({ parentId: aCopyId });
    checkThat(names(aChildren), "the copy holds the children", (n) => n.includes(`rcopy-a1-${ts}.txt`));
    checkThat(names(aChildren), "the copy leaves the trashed children out", (n) => !n.includes(`rcopy-gone-${ts}.txt`));
    const bCopy = named(listFolders({ filter: "owner", parentId: aCopyId }), `rcopy-B-${ts}`);
    checkThat(bCopy, "sub-folder copied under the new root", (e) => !!e && e._id !== b);
    const bCopyId = bCopy ? bCopy._id : "";
    checkThat(names(listDocuments({ parentId: bCopyId })), "the sub-folder copy holds its children", (n) => n.includes(`rcopy-b1-${ts}.txt`));
    const cCopy = named(listFolders({ filter: "owner", parentId: bCopyId }), `rcopy-C-${ts}`);
    checkThat(cCopy, "deepest folder copied", (e) => !!e && e._id !== c);
    const c1Copy = named(listDocuments({ parentId: cCopy ? cCopy._id : "" }), `rcopy-c1-${ts}.txt`);
    checkThat(c1Copy, "deepest file copied", (e) => !!e && e._id !== c1);
    checkThat(c1Copy, "copied ancestors point to the copies", (e) =>
      !!e && [dest, aCopyId, bCopyId].every((id) => (e.ancestors || []).includes(id)) &&
      ![a, b, c].some((id) => (e.ancestors || []).includes(id)));
    checkThat(listDocuments({ parentId: c }), "the original tree is untouched", (l) => hasId(l, c1));

    // A copy into a shared folder takes the shares of its new parent
    const shared = createFolderOk(`rcopy-shared-${ts}`);
    shareTo(shared, { reader }, "share copy destination to reader");
    checkStatus(copyDocuments([a], shared), OK, "copy the tree into a shared folder");
    loginAs(reader);
    const sharedCopy = named(listFolders({ filter: "shared", parentId: shared }), `rcopy-A-${ts}`);
    checkThat(sharedCopy, "reader sees the tree copied into the shared folder", (e) => !!e);
    const sharedB = named(listFolders({ filter: "shared", parentId: sharedCopy ? sharedCopy._id : "" }), `rcopy-B-${ts}`);
    checkThat(sharedB, "reader sees the copied sub-folders", (e) => !!e);
    checkRead(reader, c1, KO, "reader still cannot read the original tree");
  });
}

function testSharedTreeCopy(data: NrData, ts: number) {
  const { owner, reader, manager } = data.users;
  describe("[Workspace-NR] Copy of a shared tree", () => {
    loginAs(owner);
    const s = createFolderOk(`scopy-S-${ts}`);
    const s2 = createFolderOk(`scopy-S2-${ts}`, s);
    uploadOk(`deep ${ts}`, `scopy-deep-${ts}.txt`, s2);
    shareTo(s, { reader, manager }, "share tree to reader and manager");

    loginAs(reader);
    const res: RefinedResponse<any> = copyDocuments([s], "root");
    checkStatus(res, OK, "reader copies the shared tree to its root");
    const copies = <WsElement[]>res.json();
    const deep = (copies || []).find((e) => e && e.name === `scopy-deep-${ts}.txt`);
    checkThat(copies, "every copy is owned by the reader", (l) => l.length >= 3 && l.every((e) => e.owner === reader.id));
    checkThat(deep, "the deep file is copied", (e) => !!e);
    const deepId = deep ? deep._id : "";
    const s2Copy = (copies || []).find((e) => e && e.name === `scopy-S2-${ts}`);
    checkThat(findById(listDocuments({ parentId: s2Copy ? s2Copy._id : "" }), deepId), "the deep copy is not shared",
      (e) => !!e && e.isShared !== true);
    checkRead(owner, deepId, KO, "the original owner cannot read the reader's copy");
    checkRead(manager, deepId, KO, "the original audience cannot read the reader's copy");
  });
}

function testTreeLoops(data: NrData, ts: number) {
  const { owner, manager } = data.users;
  describe("[Workspace-NR] File-tree loops are refused", () => {
    loginAs(owner);
    const l1 = createFolderOk(`loop-L1-${ts}`);
    const l2 = createFolderOk(`loop-L2-${ts}`, l1);
    const l3 = createFolderOk(`loop-L3-${ts}`, l2);
    const file = uploadOk(`loop ${ts}`, `loop-file-${ts}.txt`, l3);

    checkStatus(moveFolder(l1, l1), REFUSED, "a folder cannot move into itself");
    checkStatus(moveFolder(l1, l3), REFUSED, "a folder cannot move into its descendant");
    checkStatus(moveDocuments([l1], l2), REFUSED, "a folder cannot move into its child (bulk)");
    checkStatus(moveDocuments([file, l2], l3), REFUSED, "a bulk move fails when one source is an ancestor of the destination");
    checkStatus(moveDocuments([l2], file), REFUSED, "a file is not a move destination");
    checkThat(listFolders({ filter: "owner" }), "refused moves leave the root in place", (l) => hasId(l, l1));
    checkThat(findById(listFolders({ filter: "owner", parentId: l2 }), l3), "refused moves leave the tree in place",
      (e) => !!e && e.eParent === l2 && (e.ancestors || []).includes(l1));
    checkThat(findById(listDocuments({ parentId: l3 }), file), "a refused bulk move moves nothing", (e) => !!e);

    // The ancestors a move writes are the ones the next move checks
    const m = createFolderOk(`loop-M-${ts}`);
    checkStatus(moveFolder(m, l3), OK, "move a folder under the deepest one");
    checkStatus(moveFolder(l1, m), REFUSED, "a folder cannot move under a folder moved into its tree");
    // L1/{L2, L3/{M}}, then L1/{L3/{M/{L2}}}: a former descendant becomes an ancestor
    checkStatus(moveFolder(l3, l1), OK, "move a sub-tree up");
    checkStatus(moveFolder(l2, m), OK, "a former ancestor moves under its former descendant");
    checkStatus(moveFolder(l3, l2), REFUSED, "the ancestors written by the moves are checked");

    // A loop through a trashed folder: its restoration would close the cycle
    checkStatus(trash([l3], true), OK, "trash the middle folder");
    checkStatus(moveFolder(l1, l2), REFUSED, "a folder cannot move into a descendant of its trashed child");
    checkStatus(restore([l3], true), OK, "restore the middle folder");
    checkThat(listFolders({ filter: "owner" }), "the root is still at the root", (l) => hasId(l, l1));
    checkThat(findById(listFolders({ filter: "owner", parentId: l1 }), l3), "the middle folder is back under the root", (e) => !!e);
    checkThat(findById(listFolders({ filter: "owner", parentId: m }), l2), "the deepest folder is still in place",
      (e) => !!e && [l1, l3, m].every((id) => (e.ancestors || []).includes(id)));

    // A manager of the shared tree cannot hang it below itself either
    shareTo(l1, { manager }, "share the tree as manager");
    loginAs(manager);
    checkStatus(moveFolder(l1, l2), REFUSED, "a manager cannot move a folder into its descendant");
  });
}

function testSubTreeRestore(data: NrData, ts: number) {
  const { owner, reader } = data.users;
  describe("[Workspace-NR] Sub-tree trash and restoration", () => {
    loginAs(owner);
    const d = createFolderOk(`rtree-D-${ts}`);
    const d1 = uploadOk(`d1 ${ts}`, `rtree-d1-${ts}.txt`, d);
    const d2 = createFolderOk(`rtree-D2-${ts}`, d);
    const d2f = uploadOk(`d2 ${ts}`, `rtree-d2-${ts}.txt`, d2);
    const d3 = createFolderOk(`rtree-D3-${ts}`, d2);
    const d3f = uploadOk(`d3 ${ts}`, `rtree-d3-${ts}.txt`, d3);
    shareTo(d, { reader }, "share the tree to reader");

    // Sub-folder trashed before its parent: two separate trash entries
    checkStatus(trash([d2], true), OK, "trash the sub-folder");
    checkStatus(trash([d], true), OK, "trash the parent folder");
    const trashed = listTrash();
    checkThat(trashed, "the whole tree is in the trash", (l) => [d, d1, d2, d2f, d3, d3f].every((id) => hasId(l, id)));
    loginAs(reader);
    checkThat(listDocuments({ filter: "shared" }), "a trashed tree leaves the reader's listing", (l) => !hasId(l, d1));
    checkStatus(restore([d], true), KO, "reader cannot restore the owner's tree");

    loginAs(owner);
    checkStatus(restore([d], true), OK, "restore the parent folder");
    checkThat(listDocuments({ filter: "shared", parentId: d }), "the parent's own children come back", (l) => hasId(l, d1));
    checkThat(listTrash(), "the sub-folder trashed apart stays in the trash", (l) => hasId(l, d2) && hasId(l, d3f));
    checkThat(listFolders({ filter: "shared", parentId: d }), "the sub-folder trashed apart is not restored with its parent", (l) => !hasId(l, d2));

    checkStatus(restore([d2], true), OK, "restore the sub-folder");
    checkThat(findById(listFolders({ filter: "shared", parentId: d }), d2), "the sub-folder goes back under its restored parent", (e) => !!e && e.deleted !== true);
    checkThat(findById(listFolders({ filter: "shared", parentId: d2 }), d3), "its own sub-folder comes back in place", (e) => !!e);
    checkThat(findById(listDocuments({ filter: "shared", parentId: d3 }), d3f), "the deepest file comes back in place", (e) => !!e && e.deleted !== true);
    checkThat(listTrash(), "the trash holds nothing of the tree", (l) => ![d, d1, d2, d2f, d3, d3f].some((id) => hasId(l, id)));
    checkRead(reader, d3f, OK, "the restored tree keeps its shares");

    // A descendant restored alone from a trashed tree goes to the root
    loginAs(owner);
    checkStatus(trash([d], true), OK, "trash the tree again");
    checkStatus(restore([d3f]), OK, "restore the deepest file alone");
    checkThat(findById(listDocuments({ filter: "shared" }), d3f), "the file restored alone goes to the root", (e) => !!e && !e.eParent);
    checkThat(listTrash(), "its trashed ancestors stay in the trash", (l) => hasId(l, d) && hasId(l, d3));
    checkStatus(restore([d], true), OK, "restore the rest of the tree");
    checkThat(listDocuments({ filter: "shared", parentId: d3 }), "the file restored alone does not go back under its old folder", (l) => !hasId(l, d3f));
  });
}

function testSubTreeDeletion(data: NrData, ts: number) {
  const { owner, manager } = data.users;
  describe("[Workspace-NR] Sub-tree deletion", () => {
    loginAs(owner);
    const t = createFolderOk(`dtree-T-${ts}`);
    const t1 = uploadOk(`t1 ${ts}`, `dtree-t1-${ts}.txt`, t);
    const t2 = createFolderOk(`dtree-T2-${ts}`, t);
    const t3 = createFolderOk(`dtree-T3-${ts}`, t2);
    const t3f = uploadOk(`t3 ${ts}`, `dtree-t3-${ts}.txt`, t3);
    checkStatus(deleteDocument(t, true), OK, "DELETE /folder/:id on a 3-level tree");
    checkThat([t1, t3f].map((id) => getDocument(id).status), "every file of the tree is deleted", (s) => s.every((st) => st !== OK));
    checkThat(listFolders({ filter: "owner" }), "the tree leaves the root", (l) => !hasId(l, t));
    checkThat(listTrash(), "a deleted tree does not go to the trash", (l) => ![t, t1, t2, t3, t3f].some((id) => hasId(l, id)));

    // A manager deletes a shared tree: the owner's files go with it
    const u = createFolderOk(`dtree-U-${ts}`);
    const u2 = createFolderOk(`dtree-U2-${ts}`, u);
    const u2f = uploadOk(`u2 ${ts}`, `dtree-u2-${ts}.txt`, u2);
    shareTo(u, { manager }, "share the tree as manager");
    loginAs(manager);
    checkStatus(deleteDocument(u2, true), OK, "manager deletes a shared sub-tree");
    checkRead(owner, u2f, KO, "the shared sub-tree is deleted for its owner too");
    checkThat(listFolders({ filter: "owner", parentId: u }), "the deleted sub-tree leaves its parent", (l) => !hasId(l, u2));

    // Emptying the trash deletes nested trees
    loginAs(owner);
    const v = createFolderOk(`dtree-V-${ts}`);
    const v2 = createFolderOk(`dtree-V2-${ts}`, v);
    const v2f = uploadOk(`v2 ${ts}`, `dtree-v2-${ts}.txt`, v2);
    checkStatus(trash([v], true), OK, "trash a nested tree");
    checkStatus(emptyTrash(), OK, "empty the trash");
    checkThat(getDocument(v2f), "emptying the trash deletes the nested files", (r) => r.status !== OK);
    checkThat(listTrash(), "the emptied trash holds nothing of the tree", (l) => ![v, v2, v2f].some((id) => hasId(l, id)));
  });
}
