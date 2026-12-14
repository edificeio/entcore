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
  comment,
  notifyContrib,
  shareTo,
  checkStatus,
  checkThat,
  waitAntiFlood,
  waitForNotification,
} from "./_workspace.ts";

/*
 * Timeline recipients of the workspace notifications. Only who must be notified is asserted: who is not
 * notified on a share may change with the rework.
 *
 * The timeline drops a sender's notification sent less than 3 s after the previous one (anti-flood):
 * every action of a sender that notifies waits for it first.
 */

const maxDuration = __ENV.MAX_DURATION || "5m";
const schoolName = __ENV.DATA_SCHOOL_NAME || "Workspace - Non-regression";
const gracefulStop = parseInt(__ENV.GRACEFUL_STOP || "2s");
const dataRootPath = __ENV.DATA_ROOT_PATH;
const notificationTimeout = parseInt(__ENV.WORKSPACE_NOTIFICATION_TIMEOUT || "10");

export const options = {
  setupTimeout: "1h",
  thresholds: {
    checks: ["rate == 1.00"],
  },
  scenarios: {
    workspaceNotifications: {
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
  testShare(data, ts);
  testComment(data, ts);
  testContrib(data, ts);
};

function expectNotification(user: NrUser, eventType: string, resourceName: string) {
  loginAs(user);
  const notification = waitForNotification(eventType, resourceName, notificationTimeout);
  checkThat(notification, `${user.name} gets ${eventType} about ${resourceName}`, (n) => !!n);
}

function testShare(data: NrData, ts: number) {
  const { owner, reader } = data.users;
  describe("[Workspace-NR] Share notifications", () => {
    loginAs(owner);
    const fileName = `notif-share-${ts}.txt`;
    const file = uploadOk(fileToUpload, fileName);
    shareTo(file, { reader }, "share file to reader");
    expectNotification(reader, "SHARE", fileName);

    loginAs(owner);
    const folderName = `notif-share-folder-${ts}`;
    const folder = createFolderOk(folderName);
    waitAntiFlood();
    shareTo(folder, { reader }, "share folder to reader");
    expectNotification(reader, "SHARE-FOLDER", folderName);
  });
}

/** The owner hears from any commenter, managers through the share; both through the same event. */
function testComment(data: NrData, ts: number) {
  const { owner, reader, manager } = data.users;
  describe("[Workspace-NR] Comment notifications", () => {
    loginAs(owner);
    const fileName = `notif-comment-${ts}.txt`;
    const folderName = `notif-comment-folder-${ts}`;
    const file = uploadOk(fileToUpload, fileName);
    const folder = createFolderOk(folderName);
    waitAntiFlood();
    shareTo(file, { reader, manager }, "share file to reader and manager");
    waitAntiFlood();
    shareTo(folder, { reader, manager }, "share folder to reader and manager");

    loginAs(reader);
    checkStatus(comment(file, "reader's comment"), 200, "reader comments the file");
    expectNotification(owner, "COMMENT", fileName);
    expectNotification(manager, "COMMENT", fileName);

    loginAs(reader);
    waitAntiFlood();
    checkStatus(comment(folder, "reader's comment", true), 200, "reader comments the folder");
    expectNotification(owner, "COMMENT-FOLDER", folderName);
    expectNotification(manager, "COMMENT-FOLDER", folderName);
  });
}

/** Contributions are notified on demand by the front, through /folder/notify/contrib. */
function testContrib(data: NrData, ts: number) {
  const { owner, reader, contributor } = data.users;
  describe("[Workspace-NR] Contribution notifications", () => {
    loginAs(owner);
    const folderName = `notif-contrib-${ts}`;
    const folder = createFolderOk(folderName);
    waitAntiFlood();
    shareTo(folder, { reader, contributor }, "share folder to reader and contributor");

    loginAs(contributor);
    const fileName = `notif-contrib-${ts}.txt`;
    const res = uploadFileIn(fileToUpload, fileName, { parentId: folder });
    if (!checkStatus(res, 201, "contributor uploads into the shared folder")) return;
    const file = idOf(res);
    checkStatus(notifyContrib(folder, [file]), 201, "POST /folder/notify/contrib/:id");
    expectNotification(reader, "CONTRIB-FOLDER", folderName);

    loginAs(contributor);
    checkStatus(updateDocument(file, `contributor's version ${ts}`, fileName), 200, "contributor uploads a new version");
    waitAntiFlood();
    checkStatus(notifyContrib(folder, [file], true), 201, "POST /folder/notify/contrib/:id with addVersion");
    expectNotification(reader, "CONTRIB-VERSION", fileName);
  });
}
