import { describe } from "https://jslib.k6.io/k6chaijs/4.3.4.0/index.js";

import {
  NrData,
  initWorkspaceStructure,
  loginAs,
  idOf,
  createFolderOk,
  uploadOk,
  uploadFileIn,
  listDocuments,
  listFolders,
  listFolderNames,
  shareTo,
  findById,
  hasId,
  sharedWith,
  checkStatus,
  checkThat,
  checkContract,
} from "./_workspace.ts";

/*
 * Listing contract of the workspace, as the fronts read it. Pinned before the backend rework
 * (pre-delete, hidden shares, share-by-link): items are looked up by id, never counted, so origin links
 * and extra fields added later do not break it.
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
    workspaceListing: {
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
  testOwnerTree(data, ts);
  testVisibilities(data, ts);
  testSharedFile(data, ts);
  testSharedFolder(data, ts);
  testDirectShared(data, ts);
  testPaging(data, ts);
  testSearch(data, ts);
};

/** Root, children of a folder, folder tree, filter=all, ancestorId, includeall, GET /folders. */
function testOwnerTree(data: NrData, ts: number) {
  const { owner } = data.users;
  describe("[Workspace-NR] Owner tree", () => {
    loginAs(owner);
    const f = createFolderOk(`F-${ts}`);
    const fs = createFolderOk(`FS-${ts}`, f);
    const rootFile = uploadOk(fileToUpload, `root-${ts}.txt`);
    const inF = uploadOk(fileToUpload, `inF-${ts}.txt`, f);
    const inFs = uploadOk(fileToUpload, `inFS-${ts}.txt`, fs);

    const root = listDocuments();
    checkThat(root, "GET /documents lists a root file", (l) => hasId(l, rootFile));
    checkThat(root, "GET /documents does not list a file of a folder", (l) => !hasId(l, inF));
    checkContract(root, "GET /documents");

    const children = listDocuments({ parentId: f });
    checkThat(children, "parentId lists the folder's files", (l) => hasId(l, inF));
    checkThat(children, "parentId does not list root files", (l) => !hasId(l, rootFile));
    checkThat(children, "parentId does not list grand-children", (l) => !hasId(l, inFs));
    checkThat(findById(children, inF), "child file has its parent as eParent", (e) => e?.eParent === f);
    checkContract(children, "GET /documents?parentId");

    const rootFolders = listFolders({ filter: "owner" });
    checkThat(rootFolders, "folders/list lists root folders", (l) => hasId(l, f));
    checkThat(rootFolders, "folders/list does not list sub-folders", (l) => !hasId(l, fs));
    checkContract(rootFolders, "GET /folders/list");

    const subFolders = listFolders({ filter: "owner", parentId: f });
    checkThat(subFolders, "folders/list parentId lists sub-folders", (l) => hasId(l, fs));
    checkThat(findById(subFolders, fs), "sub-folder has its ancestors", (e) => (e?.ancestors || []).includes(f));

    const tree = listFolders({ filter: "owner", hierarchical: true });
    checkThat(tree, "folders/list hierarchical lists the whole tree", (l) => hasId(l, f) && hasId(l, fs));

    const all = listDocuments({ filter: "all" });
    checkThat(all, "filter=all lists root and nested files", (l) => hasId(l, rootFile) && hasId(l, inF) && hasId(l, inFs));

    const descendants = listDocuments({ filter: "all", ancestorId: f, includeall: true });
    checkThat(descendants, "ancestorId lists every descendant", (l) => hasId(l, inF) && hasId(l, fs) && hasId(l, inFs));
    checkThat(descendants, "ancestorId does not list outside files", (l) => !hasId(l, rootFile));

    const withFolders = listDocuments({ parentId: f, includeall: true });
    checkThat(withFolders, "includeall lists folders with files", (l) => hasId(l, inF) && hasId(l, fs));
    checkThat(listDocuments({ parentId: f }), "without includeall, folders are not listed", (l) => !hasId(l, fs));

    checkThat(listFolderNames(), "GET /folders returns folder names", (l) => l.includes(`F-${ts}`));
  });
}

/** Protected and public files live outside the owner tree. */
function testVisibilities(data: NrData, ts: number) {
  const { owner } = data.users;
  describe("[Workspace-NR] Protected and public files", () => {
    loginAs(owner);
    const protectedRes = uploadFileIn(fileToUpload, `protected-${ts}.txt`, { application: "nr", protected: true });
    const publicRes = uploadFileIn(fileToUpload, `public-${ts}.txt`, { application: "nr", public: true });
    if (!checkStatus(protectedRes, 201, "upload protected") || !checkStatus(publicRes, 201, "upload public")) return;
    const protectedId = idOf(protectedRes);
    const publicId = idOf(publicRes);

    const mine = listDocuments({ filter: "owner" });
    checkThat(mine, "protected file not listed in filter=owner", (l) => !hasId(l, protectedId));
    checkThat(mine, "public file not listed in filter=owner", (l) => !hasId(l, publicId));
    checkThat(listDocuments({ filter: "protected" }), "protected file listed in filter=protected", (l) => hasId(l, protectedId));
    checkThat(listDocuments({ filter: "public" }), "public file listed in filter=public", (l) => hasId(l, publicId));
  });
}

function testSharedFile(data: NrData, ts: number) {
  const { owner, reader, outsider } = data.users;
  describe("[Workspace-NR] Shared file", () => {
    loginAs(owner);
    const a = uploadOk(fileToUpload, `A-${ts}.txt`);
    checkThat(listDocuments(), "file listed in filter=owner before share", (l) => hasId(l, a));
    shareTo(a, { reader }, "share file to reader");

    checkThat(listDocuments(), "shared file no longer at its place in filter=owner", (l) => !hasId(l, a));
    const ownerShared = listDocuments({ filter: "shared" });
    checkThat(ownerShared, "owner sees the shared file in filter=shared", (l) => hasId(l, a));
    checkThat(findById(ownerShared, a), "shared file isShared=true for the owner", (e) => e?.isShared === true);
    checkThat(findById(ownerShared, a), "shared file inheritedShares holds the reader", (e) => sharedWith(e, reader));
    checkContract(ownerShared, "owner filter=shared");

    const ownerAll = listDocuments({ filter: "all" });
    checkThat(ownerAll, "filter=all lists the shared file for the owner", (l) => hasId(l, a));

    loginAs(reader);
    const readerShared = listDocuments({ filter: "shared" });
    checkThat(readerShared, "reader sees the shared file in filter=shared", (l) => hasId(l, a));
    const e = findById(readerShared, a);
    checkThat(e, "reader sees isShared=true", (x) => x?.isShared === true);
    checkThat(e, "reader sees the owner", (x) => x?.owner === owner.id);
    checkContract(readerShared, "reader filter=shared");
    checkThat(listDocuments({ filter: "all" }), "filter=all lists the shared file for the reader", (l) => hasId(l, a));
    checkThat(listDocuments(), "shared file not in the reader's filter=owner", (l) => !hasId(l, a));

    loginAs(outsider);
    checkThat(listDocuments({ filter: "shared" }), "outsider does not see the shared file", (l) => !hasId(l, a));
    checkThat(listDocuments({ filter: "all" }), "outsider filter=all does not list it", (l) => !hasId(l, a));
  });
}

function testSharedFolder(data: NrData, ts: number) {
  const { owner, reader, outsider } = data.users;
  describe("[Workspace-NR] Shared folder", () => {
    loginAs(owner);
    const s = createFolderOk(`S-${ts}`);
    const c = uploadOk(fileToUpload, `C-${ts}.txt`, s);
    const s2 = createFolderOk(`S2-${ts}`, s);
    shareTo(s, { reader }, "share folder to reader");

    checkThat(listFolders({ filter: "shared" }), "owner sees the shared folder in folders/list filter=shared", (l) => hasId(l, s));
    checkThat(listDocuments({ filter: "shared", parentId: s }), "owner lists the shared folder's files", (l) => hasId(l, c));

    loginAs(reader);
    const folders = listFolders({ filter: "shared" });
    checkThat(folders, "reader sees the shared folder", (l) => hasId(l, s));
    checkThat(findById(folders, s), "shared folder isShared=true", (e) => e?.isShared === true);
    checkContract(folders, "reader folders/list filter=shared");

    const files = listDocuments({ filter: "shared", parentId: s });
    checkThat(files, "reader lists the shared folder's files", (l) => hasId(l, c));
    const child = findById(files, c);
    checkThat(child, "child inherits the reader share", (e) => sharedWith(e, reader));
    checkThat(child, "child ancestors hold the shared folder", (e) => (e?.ancestors || []).includes(s));
    checkThat(child, "child eParent is the shared folder", (e) => e?.eParent === s);
    checkContract(files, "reader filter=shared&parentId");

    const subFolders = listFolders({ filter: "shared", parentId: s });
    checkThat(subFolders, "reader lists the shared folder's sub-folders", (l) => hasId(l, s2));
    checkThat(findById(subFolders, s2), "sub-folder inherits the reader share", (e) => sharedWith(e, reader));

    const descendants = listDocuments({ filter: "all", ancestorId: s, includeall: true });
    checkThat(descendants, "reader ancestorId lists the shared descendants", (l) => hasId(l, c) && hasId(l, s2));

    loginAs(outsider);
    checkThat(listFolders({ filter: "shared" }), "outsider does not see the shared folder", (l) => !hasId(l, s));
    checkThat(listDocuments({ filter: "shared", parentId: s }), "outsider does not list its files", (l) => !hasId(l, c));
  });
}

/** A file shared alone inside an unshared folder is reachable through directShared. */
function testDirectShared(data: NrData, ts: number) {
  const { owner, reader } = data.users;
  describe("[Workspace-NR] Direct share inside a private folder", () => {
    loginAs(owner);
    const p = createFolderOk(`P-${ts}`);
    const d = uploadOk(fileToUpload, `D-${ts}.txt`, p);
    shareTo(d, { reader }, "share nested file to reader");

    loginAs(reader);
    checkThat(listFolders({ filter: "shared" }), "reader does not see the private folder", (l) => !hasId(l, p));
    checkThat(listDocuments({ filter: "shared", directShared: true }), "directShared lists the nested shared file", (l) => hasId(l, d));
  });
}

function testPaging(data: NrData, ts: number) {
  const { owner } = data.users;
  describe("[Workspace-NR] Paging", () => {
    loginAs(owner);
    const folder = createFolderOk(`Page-${ts}`);
    const ids = [1, 2, 3].map((i) => uploadOk(fileToUpload, `page-${i}-${ts}.txt`, folder));
    const page1 = listDocuments({ parentId: folder, limit: 2, skip: 0 }).map((e) => e?._id);
    const page2 = listDocuments({ parentId: folder, limit: 2, skip: 2 }).map((e) => e?._id);
    checkThat(page1, "first page holds at most limit items", (p) => p.length > 0 && p.length <= 2);
    checkThat(page2, "pages do not overlap", (p) => p.every((id) => !page1.includes(id)));
    checkThat(ids, "pages together hold every file", (all) => all.every((id) => page1.includes(id) || page2.includes(id)));
  });
}

/** Works whether the stack uses full text search or the name regex fallback. */
function testSearch(data: NrData, ts: number) {
  const { owner } = data.users;
  describe("[Workspace-NR] Search", () => {
    loginAs(owner);
    const token = `nrsearch${ts}`;
    const found = uploadOk(fileToUpload, `${token} doc.txt`);
    const other = uploadOk(fileToUpload, `other-${ts}.txt`);
    const res = listDocuments({ search: token });
    checkThat(res, "search finds the file by name", (l) => hasId(l, found));
    checkThat(res, "search does not return non-matching files", (l) => !hasId(l, other));
  });
}
