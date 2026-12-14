import { describe } from "https://jslib.k6.io/k6chaijs/4.3.4.0/index.js";

import {
  NrData,
  NrUser,
  initWorkspaceStructure,
  loginAs,
  idOf,
  createFolderOk,
  uploadOk,
  uploadFileIn,
  updateDocument,
  getDocument,
  getPublicDocument,
  getProperties,
  listRevisions,
  listDocuments,
  rename,
  moveDocument,
  trash,
  deleteDocument,
  copyDocuments,
  comment,
  getShareJson,
  shareTo,
  findById,
  hasId,
  sharedWith,
  checkStatus,
  checkThat,
} from "./_workspace.ts";

/*
 * Rights per share level, through every route family. Shares: reader (read + comment), contributor
 * (reader + new version), manager (everything), outsider (nothing).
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
    workspaceRights: {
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

const OK = 200;
const KO = 401;

type Principal = { user: NrUser; read: boolean; contrib: boolean; manage: boolean };

export function setup(): NrData {
  let data!: NrData;
  describe("[Workspace-NR-Init] Initialize data", () => {
    data = initWorkspaceStructure(schoolName);
  });
  return data;
}

export default (data: NrData) => {
  const { owner, reader, contributor, manager, outsider } = data.users;
  const principals: Principal[] = [
    { user: owner, read: true, contrib: true, manage: true },
    { user: manager, read: true, contrib: true, manage: true },
    { user: contributor, read: true, contrib: true, manage: false },
    { user: reader, read: true, contrib: false, manage: false },
    { user: outsider, read: false, contrib: false, manage: false },
  ];
  const ts = Date.now();
  testReadAndContribRoutes(data, principals, ts);
  testManagerRoutes(data, principals, ts);
  testUploadInSharedFolder(data, principals, ts);
  testPublicDocument(data, ts);
};

function shareToAll(data: NrData, id: string, checkName: string) {
  const { reader, contributor, manager } = data.users;
  shareTo(id, { reader, contributor, manager }, checkName);
}

/** Non destructive routes, on one shared file and one shared folder. */
function testReadAndContribRoutes(data: NrData, principals: Principal[], ts: number) {
  describe("[Workspace-NR] Read, comment, copy and new version rights", () => {
    loginAs(data.users.owner);
    const file = uploadOk(fileToUpload, `rights-file-${ts}.txt`);
    const folder = createFolderOk(`rights-folder-${ts}`);
    shareToAll(data, file, "share file to every level");
    shareToAll(data, folder, "share folder to every level");

    for (const p of principals) {
      const who = p.user.name;
      const read = p.read ? OK : KO;
      loginAs(p.user);
      checkStatus(getDocument(file), read, `${who} GET /document/:id`);
      checkStatus(getProperties(file), read, `${who} GET /document/properties/:id`);
      checkStatus(listRevisions(file), read, `${who} GET /document/:id/revisions`);
      checkStatus(comment(file, `comment by ${who}`), read, `${who} POST /document/:id/comment`);
      checkStatus(comment(folder, `comment by ${who}`, true), read, `${who} POST /folder/:id/comment`);
      checkStatus(copyDocuments([file], "root"), read, `${who} POST /documents/copy/root of the file`);
      checkStatus(copyDocuments([folder], "root"), read, `${who} POST /documents/copy/root of the folder`);
      checkStatus(updateDocument(file, `version by ${who}`), p.contrib ? OK : KO, `${who} PUT /document/:id`);
    }
  });
}

/**
 * Manager-only routes. Each principal gets its own shared file and folder, so a granted destructive
 * call never hides the result of the next principal. Delete comes last.
 */
function testManagerRoutes(data: NrData, principals: Principal[], ts: number) {
  describe("[Workspace-NR] Manager rights", () => {
    loginAs(data.users.owner);
    const destination = createFolderOk(`rights-destination-${ts}`);
    shareToAll(data, destination, "share move destination to every level");
    const targets = principals.map((p) => {
      const file = uploadOk(fileToUpload, `manage-${p.user.name}-${ts}.txt`);
      const folder = createFolderOk(`manage-${p.user.name}-${ts}`);
      shareToAll(data, file, `share ${p.user.name}'s target file`);
      shareToAll(data, folder, `share ${p.user.name}'s target folder`);
      return { file, folder };
    });

    principals.forEach((p, i) => {
      const who = p.user.name;
      const expected = p.manage ? OK : KO;
      const { file, folder } = targets[i];
      loginAs(p.user);
      checkStatus(getShareJson(file), expected, `${who} GET /share/json/:id`);
      checkStatus(rename(file, `renamed-${who}-${ts}.txt`), expected, `${who} PUT /rename/:id`);
      checkStatus(rename(folder, `renamed-${who}-${ts}`, true), expected, `${who} PUT /folder/rename/:id`);
      checkStatus(moveDocument(file, destination), expected, `${who} PUT /document/move/:id/:folder`);
      checkStatus(trash([file]), expected, `${who} PUT /documents/trash`);
      checkStatus(trash([folder], true), expected, `${who} PUT /folders/trash`);
      checkStatus(deleteDocument(file), expected, `${who} DELETE /document/:id`);
      checkStatus(deleteDocument(folder, true), expected, `${who} DELETE /folder/:id`);
    });

    // Refused calls changed nothing
    loginAs(data.users.owner);
    principals.forEach((p, i) => {
      if (p.manage) return;
      checkStatus(getProperties(targets[i].file), OK, `${p.user.name}'s refused calls left the file in place`);
    });
  });
}

function testUploadInSharedFolder(data: NrData, principals: Principal[], ts: number) {
  const { owner, reader, contributor } = data.users;
  describe("[Workspace-NR] Upload into a shared folder", () => {
    loginAs(owner);
    const folder = createFolderOk(`upload-target-${ts}`);
    shareToAll(data, folder, "share upload target to every level");

    let contributorFile: string | null = null;
    for (const p of principals) {
      const who = p.user.name;
      loginAs(p.user);
      const res = uploadFileIn(fileToUpload, `upload-${who}-${ts}.txt`, { parentId: folder });
      if (p.contrib) {
        checkStatus(res, 201, `${who} POST /document?parentId=<shared folder>`);
        if (p.user.id === contributor.id && res.status === 201) contributorFile = idOf(res);
      } else {
        checkStatus(res, 400, `${who} POST /document?parentId=<shared folder> refused`);
        checkThat(res, `${who} upload refusal says workspace.upload.forbidden`, (r) => {
          try {
            return JSON.parse(<string>r.body).error === "workspace.upload.forbidden";
          } catch (e) {
            return false;
          }
        });
      }
    }
    if (!contributorFile) return;

    loginAs(owner);
    const listed = findById(listDocuments({ filter: "shared", parentId: folder }), contributorFile);
    checkThat(listed, "owner sees the contributor's file in the shared folder", (e) => !!e);
    checkThat(listed, "contributor owns the file it uploaded", (e) => e?.owner === contributor.id);
    checkThat(listed, "contributor's file inherits the folder shares", (e) => sharedWith(e, reader));

    loginAs(reader);
    checkThat(listDocuments({ filter: "shared", parentId: folder }), "reader sees the contributor's file", (l) => hasId(l, contributorFile));
  });
}

function testPublicDocument(data: NrData, ts: number) {
  const { owner, outsider } = data.users;
  describe("[Workspace-NR] Public document", () => {
    loginAs(owner);
    const res = uploadFileIn(fileToUpload, `public-${ts}.txt`, { application: "nr", public: true });
    if (!checkStatus(res, 201, "upload public file")) return;
    const id = idOf(res);
    loginAs(outsider);
    checkStatus(getPublicDocument(id), OK, "outsider GET /pub/document/:id");
    checkStatus(getDocument(id), OK, "outsider GET /document/:id of a public file");
  });
}
